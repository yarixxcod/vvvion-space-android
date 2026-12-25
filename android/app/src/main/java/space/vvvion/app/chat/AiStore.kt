package space.vvvion.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.TimeZone
import java.util.UUID

internal data class AiModel(val id: String, val name: String, val contextKb: Int, val premium: Boolean)
internal data class AiChatRow(val id: String, val title: String, val preview: String, val at: Long, val unread: Boolean, val live: Boolean)
internal data class AiStep(val id: String, val tool: String, val label: String, val detail: String, val status: String)
internal data class AiSource(val title: String, val url: String)
internal data class AiTurn(
    val id: String, val question: Boolean, val text: String, val at: Long, val model: String = "", val error: String? = null, val live: Boolean = false, val stopped: Boolean = false,
    val image: String? = null, val sources: List<AiSource> = emptyList(), val steps: List<AiStep> = emptyList(), val files: List<ChatFile> = emptyList(), val taskId: String? = null,
)

internal fun readTurn(row: JSONObject) = AiTurn(
    row.optString("id"), row.optString("role") == "user", row.optString("text"), row.optLong("at"), row.text("modelLabel") ?: row.optString("model"), row.text("error"),
    row.optBoolean("live"), row.optBoolean("stopped"), row.text("imageUrl"),
    row.optJSONArray("sources").each { AiSource(it.optString("title"), it.optString("url")) },
    row.optJSONArray("steps").each { AiStep(it.optString("id"), it.optString("tool"), it.optString("label"), it.optString("detail"), it.optString("status")) },
    row.optJSONArray("files").each { ChatFile(it.optString("id"), it.optString("name"), it.optString("mime"), it.optLong("size"), it.text("thumb") ?: it.text("url")) }, row.text("taskId"),
)

/** What the model is told: the latest turns that fit. The server adds files and pictures of the last question itself. */
internal fun aiHistory(turns: List<AiTurn>, question: String, budget: Int = 44_000): JSONArray {
    var left = budget - question.length
    val kept = ArrayDeque<AiTurn>()
    for (turn in turns.asReversed()) {
        if (turn.text.isBlank() || turn.error != null) continue
        left -= turn.text.length
        if (left < 0 || kept.size >= 30) break
        kept.addFirst(turn)
    }
    // A conversation starts with a question.
    while (kept.firstOrNull()?.question == false) kept.removeFirst()
    val out = JSONArray()
    for (turn in kept) out.put(JSONObject().put("role", if (turn.question) "user" else "assistant").put("content", turn.text.take(24_000)))
    return out.put(JSONObject().put("role", "user").put("content", question.take(24_000)))
}

/** One event of the answer applied to the answer on the screen. Null: the stream said it is done. */
internal fun applyEvent(turn: AiTurn, event: ServerEvent): AiTurn? {
    val row = try { JSONObject(event.data.ifEmpty { "{}" }) } catch (_: JSONException) { return turn }
    return when (event.name) {
        "step" -> {
            val step = AiStep(row.optString("id"), row.optString("tool"), row.optString("label"), row.optString("detail"), row.optString("status"))
            val at = turn.steps.indexOfFirst { it.id == step.id }
            turn.copy(steps = if (at < 0) turn.steps + step else turn.steps.toMutableList().also { it[at] = step })
        }
        "sources" -> turn.copy(sources = row.optJSONArray("sources").each { AiSource(it.optString("title"), it.optString("url")) })
        "image" -> turn.copy(image = row.text("url") ?: turn.image)
        "error" -> turn.copy(error = row.text("message") ?: tr("Модель не ответила", "The model did not answer", "Модель жауап бермеді"))
        "" , "message" -> when {
            row.optBoolean("done") -> null
            row.has("delta") -> turn.copy(text = turn.text + row.optString("delta"))
            else -> turn
        }
        else -> turn
    }
}

/** The conversation with a model and the list of earlier ones, all kept in the account. */
internal class AiStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("nativeChats", Context.MODE_PRIVATE)
    var chats by mutableStateOf<List<AiChatRow>?>(null); private set
    var models by mutableStateOf<List<AiModel>>(emptyList()); private set
    var model by mutableStateOf(prefs.getString("model", "").orEmpty()); private set
    var chatId by mutableStateOf<String?>(null); private set
    var title by mutableStateOf(""); private set
    var turns by mutableStateOf<List<AiTurn>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    var draft by mutableStateOf("")
    var picked by mutableStateOf<List<Picked>>(emptyList())
    var preparing by mutableStateOf<Float?>(null); private set
    var running by mutableStateOf(false); private set
    private var job: Job? = null
    private var opening: Job? = null
    private var stopping = false

    val modelName get() = models.firstOrNull { it.id == model }?.name ?: if (models.isEmpty()) "" else tr("Выбрать модель", "Choose a model", "Модельді таңдау")

    fun start() {
        scope.launch { refreshChats() }
        if (models.isEmpty()) scope.launch {
            try {
                val answer = wire.get("/models")
                models = answer.optJSONArray("models").each { if (it.optString("type") != "chat") null else AiModel(it.optString("id"), it.text("displayName") ?: it.optString("id"), it.optDouble("contextKb", 0.0).toInt(), it.optBoolean("premium")) }
                if (models.none { it.id == model }) model = answer.text("default") ?: models.firstOrNull()?.id.orEmpty()
            } catch (_: WireError) { }
        }
    }
    suspend fun refreshChats() {
        try {
            chats = wire.get("/ai/chats").optJSONArray("chats").each { AiChatRow(it.optString("id"), it.optString("title"), it.optString("preview"), it.optLong("at"), it.optBoolean("unread"), it.optBoolean("live")) }
        } catch (error: WireError) { if (chats == null) problem = error.message }
    }
    fun choose(next: AiModel) { model = next.id; prefs.edit().putString("model", next.id).apply() }

    fun fresh() {
        detach()
        chatId = null; title = ""; turns = emptyList(); problem = null; loading = false
    }
    /** Leaving an answer does not stop it: the server finishes and saves it. */
    private fun detach() { opening?.cancel(); job?.cancel(); job = null; running = false; preparing = null }

    fun open(id: String) {
        if (id == chatId && turns.isNotEmpty()) return
        detach()
        chatId = id; turns = emptyList(); problem = null; loading = true
        title = chats?.firstOrNull { it.id == id }?.title.orEmpty()
        opening = scope.launch {
            load(id)
            // An answer started elsewhere, or before the chat was left: its text appears as the server saves it.
            while (chatId == id && turns.lastOrNull()?.live == true && !running) { delay(2_500); load(id) }
        }
    }
    private suspend fun load(id: String) {
        try {
            val answer = wire.get("/ai/chat?id=${escape(id)}")
            if (chatId != id) return
            title = answer.optString("title")
            turns = answer.optJSONArray("messages").each(::readTurn).map { if (it.live && System.currentTimeMillis() - it.at > 5 * 60_000) it.copy(live = false, error = it.error ?: if (it.text.isEmpty()) tr("Ответ не пришёл", "No answer came", "Жауап келмеді") else null) else it }
            problem = null
        } catch (error: WireError) { if (chatId == id && turns.isEmpty()) problem = error.message }
        finally { if (chatId == id) loading = false }
    }
    fun reload() { chatId?.let { id -> loading = true; problem = null; scope.launch { load(id) } } }

    fun rename(row: AiChatRow, name: String) = change(body("action" to "rename", "chatId" to row.id, "title" to name)) { if (chatId == row.id) title = name }
    fun delete(row: AiChatRow) = change(body("action" to "delete", "chatId" to row.id)) { if (chatId == row.id) fresh() }
    private fun change(request: JSONObject, done: () -> Unit) = scope.launch {
        try { wire.post("/ai/act", request); done(); refreshChats() } catch (error: WireError) { context.toast(error.message.orEmpty()) }
    }

    fun submit() {
        val text = draft.trim()
        val files = picked
        if (running || (text.isEmpty() && files.isEmpty())) return
        draft = ""; picked = emptyList()
        ask(text.ifEmpty { tr("Посмотри файл", "Look at the file", "Файлды қара") }, files)
    }
    /** Asks the last question again; the failed answer is replaced, not repeated. */
    fun again() {
        if (running) return
        val at = turns.indexOfLast { it.question }
        if (at < 0) return
        val question = turns[at]
        turns = turns.take(at)
        ask(question.text, emptyList())
    }

    private fun ask(text: String, files: List<Picked>) {
        val id = chatId ?: UUID.randomUUID().toString().also { chatId = it; title = text.replace(Regex("\\s+"), " ").take(60) }
        val before = turns
        val now = System.currentTimeMillis()
        val answerId = UUID.randomUUID().toString()
        val question = AiTurn("q-$answerId", true, text, now, files = files.map { ChatFile("local-${it.file.name}", it.name, it.mime, it.size, it.file.path) })
        turns = before + question + AiTurn(answerId, false, "", now + 1, modelName, live = true)
        running = true
        stopping = false
        job = scope.launch {
            try {
                val request = JSONObject().put("kind", "builtin").put("model", model).put("stream", true).put("save", true).put("chatId", id).put("messageId", answerId)
                    .put("messages", aiHistory(before, text)).put("timeZone", TimeZone.getDefault().id)
                    .put("agent", JSONObject().put("autonomy", "auto").put("web", true).put("image", true).put("files", true).put("fallback", true))
                val pictures = files.filter { it.mime.startsWith("image/") }.take(4)
                val others = files - pictures.toSet()
                if (pictures.isNotEmpty()) request.put("images", JSONArray(withContext(Dispatchers.IO) { pictures.mapNotNull { smallPicture(it.file, 2_300_000 / pictures.size) } }))
                if (others.isNotEmpty()) {
                    val ids = JSONArray()
                    others.take(6).forEachIndexed { index, file ->
                        val fileId = upload(wire, file, body("scope" to "chat")) { ratio, _ -> preparing = (index + ratio) / others.size }
                        patiently { wire.post("/circle/upload", body("op" to "finish", "id" to fileId, "scope" to "chat")) }
                        ids.put(fileId)
                    }
                    request.put("files", ids)
                }
                preparing = null
                follow(answerId, request)
            } catch (error: WireError) { settle(answerId) { it.copy(live = false, error = error.message) } }
            finally { if (turns.any { it.id == answerId }) { running = false; preparing = null } }
            refreshChats()
        }
    }

    /** Reads the answer. A lost connection continues from the last piece with the same key; the model is not asked twice. */
    private suspend fun follow(answerId: String, request: JSONObject) {
        val key = "app-$answerId"
        var last = ""
        var done = false
        for (attempt in 0..PAUSES.size) {
            try {
                wire.events("/chat", request, key, last).collect { event ->
                    if (event.id.isNotEmpty()) last = event.id
                    if (done) return@collect
                    val now = turns.firstOrNull { it.id == answerId } ?: return@collect
                    val next = applyEvent(now, event)
                    if (next == null) done = true else settle(answerId) { next }
                }
            } catch (error: WireError) {
                // The answer goes on without this phone: take what the account has.
                if (last.isNotEmpty() && (error.status == 404 || error.status == 409)) { recover(answerId); return }
                if (!error.offline || attempt == PAUSES.size) throw error
            }
            if (done || turns.firstOrNull { it.id == answerId }?.error != null) break
            if (stopping) break
            delay(PAUSES[minOf(attempt, PAUSES.size - 1)])
        }
        settle(answerId) { it.copy(live = false, stopped = stopping, error = it.error ?: if (it.text.isEmpty() && it.image == null && !stopping) tr("Модель вернула пустой ответ", "The model returned nothing", "Модель бос жауап қайтарды") else null) }
    }
    private suspend fun recover(answerId: String) {
        val id = chatId ?: return
        for (step in 0 until 60) {
            load(id)
            val now = turns.firstOrNull { it.id == answerId }
            if (now == null || !now.live) return
            delay(3_000)
        }
    }
    private fun settle(id: String, update: (AiTurn) -> AiTurn) { turns = turns.map { if (it.id == id) update(it) else it } }

    fun stop() {
        val id = chatId ?: return
        stopping = true
        scope.launch {
            try { wire.post("/chat/stop", body("chatId" to id)) } catch (_: WireError) { }
            delay(1_500)
            if (running && stopping) { job?.cancel(); turns.lastOrNull()?.let { last -> settle(last.id) { it.copy(live = false, stopped = true) } }; running = false; preparing = null }
        }
    }

    companion object {
        /** A picture small enough to travel inside the question. */
        fun smallPicture(file: File, cap: Int, side: Int = 1280): String? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side) sample *= 2
            val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val turn = try { when (android.media.ExifInterface(file.path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f } } catch (_: java.io.IOException) { 0f }
            val scale = minOf(1f, side.toFloat() / maxOf(raw.width, raw.height))
            val matrix = android.graphics.Matrix().apply { postScale(scale, scale); postRotate(turn) }
            val ready = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            // JPEG has no transparency: a screenshot with it would turn black.
            val flat = Bitmap.createBitmap(ready.width, ready.height, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(ready, 0f, 0f, null) } }
            var quality = 84
            while (true) {
                val out = ByteArrayOutputStream()
                flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (out.size() <= cap || quality <= 30) return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                quality -= 14
            }
        }
    }
}
