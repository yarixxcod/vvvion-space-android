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

internal data class AiModel(val id: String, val name: String, val contextKb: Int, val premium: Boolean, val icon: String = "", /** The levels of thinking the model knows; empty: it cannot be asked. */ val reasoning: List<String> = emptyList())
internal data class AiRole(val id: String, val name: String, val role: String, val face: String, val open: Boolean, val price: Int)
internal data class AiChatRow(val id: String, val title: String, val preview: String, val at: Long, val unread: Boolean, val live: Boolean, val pinned: Boolean = false)
internal data class AiTurn(
    val id: String, val question: Boolean, val text: String, val at: Long, val model: String = "", val error: String? = null, val live: Boolean = false, val stopped: Boolean = false,
    val image: String? = null, val sources: List<AiSource> = emptyList(), val steps: List<AiStep> = emptyList(), val files: List<ChatFile> = emptyList(), val taskId: String? = null, val reasoning: String = "",
    val reactions: List<String> = emptyList(), /** What the model put on a question. */ val given: String? = null,
    val search: AiSearch? = null, /** Tokens: sent, received, spent on thinking. */ val usage: Triple<Int, Int, Int>? = null, /** The answer reached the limit of length. */ val cut: Boolean = false, /** What the model made. */ val made: List<ChatFile> = emptyList(),
    /** The answer is being recorded as a voice message. */ val voicing: Boolean = false,
)

internal fun readTurn(row: JSONObject) = AiTurn(
    row.optString("id"), row.optString("role") == "user", row.optString("text"), row.optLong("at"), row.text("modelLabel") ?: row.optString("model"), row.text("error"),
    row.optBoolean("live"), row.optBoolean("stopped"), row.text("imageUrl"),
    row.optJSONArray("sources").each(::readSource), row.optJSONArray("steps").let { all -> (0 until (all?.length() ?: 0)).mapNotNull { at -> all!!.optJSONObject(at)?.let { readStep(it, at) } } },
    if (row.optString("role") != "user") emptyList() else row.optJSONArray("files").each { ChatFile(it.optString("id"), it.optString("name"), it.optString("mime"), it.optLong("size"), it.text("thumb") ?: it.text("url")) }, row.text("taskId"), row.text("reasoning").orEmpty(),
    row.optJSONArray("reactions").let { list -> (0 until (list?.length() ?: 0)).map { list!!.optString(it) } }, row.text("modelReaction"),
    readSearch(row.optJSONObject("search")), row.optJSONObject("usage")?.let { Triple(it.optInt("in"), it.optInt("out"), it.optInt("think")) }, row.optBoolean("truncated"),
    if (row.optString("role") == "user") emptyList() else row.optJSONArray("files").each(::madeFile),
)
/** A file of an answer, by its address on the site. */
internal fun madeFile(row: JSONObject): ChatFile? = row.text("url")?.takeIf { it.startsWith("/api/") }?.let { ChatFile(row.optString("id").ifEmpty { "ai" + it.hashCode().toUInt() }, row.optString("name"), row.optString("mime"), row.optLong("size"), url = it) }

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

/** What the server has, and after it the last question of this phone that never reached it: the words are not lost with a failed answer. */
internal fun keepUnsent(local: List<AiTurn>, server: List<AiTurn>): List<AiTurn> {
    val answer = local.lastOrNull() ?: return server
    if (answer.question || answer.error == null || server.any { it.id == answer.id }) return server
    val question = local.getOrNull(local.size - 2)?.takeIf { it.question } ?: return server
    return if (server.lastOrNull()?.let { it.question && it.text == question.text } == true) server + answer else server + question + answer
}

/** As long as the server writes one answer: thinking for minutes is usual. */
internal const val ANSWER_LIMIT_MS = 16 * 60_000L
/** Answers that nobody writes any more do not go on "thinking" above a newer question. The one that may still be written is [live]. */
internal fun closeLive(turns: List<AiTurn>, live: String? = null, reason: String = tr("Ответ прервался. Спросите ещё раз", "The answer broke off. Ask again", "Жауап үзілді. Қайта сұраңыз")): List<AiTurn> =
    turns.map { if (!it.live || it.id == live) it else it.copy(live = false, voicing = false, cut = it.text.isNotEmpty(), error = it.error ?: if (it.text.isEmpty() && it.image == null && it.taskId == null) reason else null) }

private val UPLOADED = Regex("^[0-9a-fA-F-]{36}$")
/** Files of a question that never reached the account but are still in this phone: they go again together with the question. */
internal fun filesToRepeat(files: List<ChatFile>, there: (String) -> Boolean = { File(it).isFile }): List<Picked> =
    files.filter { file -> !UPLOADED.matches(file.id) && file.local != null && file.local.startsWith("/") && !file.local.startsWith("/api/") && there(file.local) }.map { Picked(File(it.local!!), it.name, it.mime) }
/** The server takes four pictures and six other files with one question. What does not fit is told about at once, not left behind in silence. */
internal const val PICTURES_MAX = 4
internal const val FILES_MAX = 6
internal fun fitPicked(have: List<Picked>, more: List<Picked>): Pair<List<Picked>, List<Picked>> {
    val kept = have.toMutableList()
    val left = more.filter { file -> val picture = file.mime.startsWith("image/"); val room = if (picture) PICTURES_MAX else FILES_MAX; if (kept.count { it.mime.startsWith("image/") == picture } < room) { kept += file; false } else true }
    return kept to left
}

/** One event of the answer applied to the answer on the screen. Null: the stream said it is done. */
internal fun applyEvent(turn: AiTurn, event: ServerEvent): AiTurn? {
    val row = try { JSONObject(event.data.ifEmpty { "{}" }) } catch (_: JSONException) { return turn }
    return when (event.name) {
        "step" -> {
            val step = readStep(row)
            val at = turn.steps.indexOfFirst { it.id == step.id }
            turn.copy(steps = if (at < 0) turn.steps + step else turn.steps.toMutableList().also { it[at] = step })
        }
        "sources" -> turn.copy(sources = row.optJSONArray("sources").each(::readSource), search = readSearch(row.optJSONObject("search")) ?: turn.search)
        "meta" -> turn.copy(cut = turn.cut || row.optBoolean("truncated"))
        "voicing" -> turn.copy(voicing = true)
        "file" -> madeFile(row)?.let { file -> turn.copy(made = turn.made.filter { it.url != file.url } + file) } ?: turn
        "image" -> turn.copy(image = row.text("url") ?: turn.image)
        "error" -> turn.copy(error = row.text("message") ?: tr("Модель не ответила", "The model did not answer", "Модель жауап бермеді"))
        "reason" -> turn.copy(reasoning = (turn.reasoning + row.optString("text")).take(40_000))
        "task" -> turn.copy(taskId = row.text("id") ?: turn.taskId)
        "" , "message" -> when {
            row.optBoolean("done") -> null
            row.has("usage") -> row.getJSONObject("usage").let { turn.copy(usage = Triple(it.optInt("in"), it.optInt("out"), 0)) }
            row.has("delta") -> turn.copy(text = turn.text + row.optString("delta"))
            else -> turn
        }
        else -> turn
    }
}

/** Songs that came with an answer, and whether they go on as the wave. Only addresses of the site itself. */
internal fun readPlayed(data: String): Pair<List<Song>, Boolean>? = try { JSONObject(data).let { row -> readSongs(row.optJSONArray("songs")).filter { it.id.startsWith("/api/") }.takeIf { it.isNotEmpty() }?.let { it to row.optBoolean("wave") } } } catch (_: JSONException) { null }

/** The conversation with a model and the list of earlier ones, all kept in the account. */
internal class AiStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("nativeChats", Context.MODE_PRIVATE)
    /** The player of the app: the assistant puts music on by a request. */
    var playing: ((List<Song>, Boolean) -> Unit)? = null
    /** No account: one conversation that lives in this phone, without files, pictures and agent jobs. */
    val guest = !wire.signedIn()
    /** The face, the name, the memory and the connections of the assistant. */
    val setup = SetupStore(scope, wire, context)
    private val kept = File(context.filesDir, "guest-chat.json")
    var chats by mutableStateOf<List<AiChatRow>?>(null); private set
    var models by mutableStateOf<List<AiModel>>(emptyList()); private set
    var model by mutableStateOf(prefs.getString("model", "").orEmpty()); private set
    var chatId by mutableStateOf<String?>(null); private set
    var title by mutableStateOf(""); private set
    var turns by mutableStateOf<List<AiTurn>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    var draft by mutableStateOf("")
    /** From a widget: "type" opens the keyboard, "call" begins a talk by voice. */
    var wanted by mutableStateOf("")
    var picked by mutableStateOf<List<Picked>>(emptyList())
    var preparing by mutableStateOf<Float?>(null); private set
    var running by mutableStateOf(false); private set
    /** The settings of the chat, the same as on the site. */
    var images by mutableStateOf<List<AiModel>>(emptyList()); private set
    var imageModel by mutableStateOf(prefs.getString("imageModel", "").orEmpty()); private set
    var roles by mutableStateOf<List<AiRole>>(emptyList()); private set
    var role by mutableStateOf(""); private set
    /** "", "image" or "scenario". */
    var format by mutableStateOf("")
    var agent by mutableStateOf(false)
    var web by mutableStateOf(false)
    var questions by mutableStateOf(prefs.getBoolean("questions", true)); private set
    private var reasoningChoice by mutableStateOf(prefs.getString("reasoning", "auto").orEmpty())
    private var job: Job? = null
    private var opening: Job? = null
    private var stopping = false

    val modelName get() = models.firstOrNull { it.id == model }?.name ?: if (models.isEmpty()) "" else tr("Выбрать модель", "Choose a model", "Модельді таңдау")

    val levels get() = models.firstOrNull { it.id == model }?.reasoning.orEmpty()
    /** The chosen level, if this model has it. */
    val reasoning get() = if (reasoningChoice in levels) reasoningChoice else "auto"
    var rules by mutableStateOf(AiRules(prefs.getString("engine", "duck").orEmpty(), prefs.getBoolean("ruleWeb", true), prefs.getBoolean("ruleImage", true), prefs.getBoolean("ruleFiles", true), prefs.getBoolean("ruleFallback", true), prefs.getBoolean("ruleAuto", true))); private set
    fun rule(next: AiRules) { rules = next; prefs.edit().putString("engine", next.engine).putBoolean("ruleWeb", next.web).putBoolean("ruleImage", next.image).putBoolean("ruleFiles", next.files).putBoolean("ruleFallback", next.fallback).putBoolean("ruleAuto", next.auto).apply() }
    suspend fun jobs(): List<AiJob> = wire.get("/ai/task?list=1").optJSONArray("tasks").each { AiJob(it.optString("id"), it.optString("chatId"), it.optString("title"), it.optString("status"), it.optLong("createdAt"), it.optInt("done"), it.optInt("total"), it.optString("tool")) }
    /** A question that is being written anew. */
    var editing by mutableStateOf<AiTurn?>(null); private set
    /** What was being written when the change of an old question began. */
    private var held = ""
    fun edit(turn: AiTurn) { if (editing == null) held = draft; editing = turn; draft = turn.text }
    fun keep() { if (editing == null) return; editing = null; draft = held; held = "" }
    fun think(level: String) { reasoningChoice = level; prefs.edit().putString("reasoning", level).apply() }
    fun askBack(on: Boolean) { questions = on; prefs.edit().putBoolean("questions", on).apply() }
    fun chooseImage(next: AiModel) { imageModel = next.id; prefs.edit().putString("imageModel", next.id).apply() }
    fun play(next: AiRole) {
        val before = role
        role = next.id
        scope.launch { try { role = wire.post("/ai/act", body("action" to "persona", "id" to next.id)).text("active") ?: next.id } catch (error: WireError) { role = before; context.toast(error.message.orEmpty()) } }
    }

    fun start() {
        if (guest) recall() else scope.launch { refreshChats() }
        refreshChoices(if (models.isEmpty()) 0 else 15_000)
        // The open talk may have gone on in the browser.
        chatId?.takeIf { !guest && !running && turns.isNotEmpty() && turns.last().live.not() }?.let { id -> scope.launch { load(id) } }
    }
    private var chosenAt = 0L
    /** Models, pictures and roles as they are on the site now. Not more often than once in [rest]; the old list stays until the new one is here. */
    fun refreshChoices(rest: Long = 0) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (chosenAt > 0 && now - chosenAt < rest) return
        chosenAt = now
        scope.launch { readChoices() }
    }
    private suspend fun readChoices() {
        if (!guest) readOptions()
        try {
            val answer = wire.get("/models")
            models = answer.optJSONArray("models").each { if (it.optString("type") != "chat") null else AiModel(it.optString("id"), it.text("displayName") ?: it.optString("id"), it.optDouble("contextKb", 0.0).toInt(), it.optBoolean("premium")) }.let(::withOptions)
            if (models.none { it.id == model }) model = answer.text("default") ?: models.firstOrNull()?.id.orEmpty()
        } catch (_: WireError) { chosenAt = 0 }
    }
    /** A pull down: everything on this screen is asked for again. */
    suspend fun renew() = kotlinx.coroutines.coroutineScope {
        launch { chosenAt = android.os.SystemClock.elapsedRealtime(); readChoices() }
        launch { refreshChats() }
        chatId?.takeIf { !guest && !running }?.let { id -> launch { load(id) } }
        Unit
    }
    private var extra: Map<String, AiModel> = emptyMap()
    private fun withOptions(list: List<AiModel>) = list.map { model -> extra[model.id]?.let { model.copy(icon = it.icon, reasoning = it.reasoning, premium = it.premium) } ?: model }
    /** An older server has no such answer; then the chat has only the model to choose. */
    private suspend fun readOptions() {
        try {
            val answer = wire.get("/ai/options")
            fun read(row: JSONObject) = AiModel(row.optString("id"), row.text("name") ?: row.optString("id"), 0, row.optBoolean("premium"), row.optString("icon"), row.optJSONArray("reasoning").let { list -> (0 until (list?.length() ?: 0)).map { list!!.optString(it) } })
            extra = answer.optJSONArray("models").each(::read).associateBy { it.id }
            models = withOptions(models)
            images = answer.optJSONArray("images").each(::read)
            if (images.none { it.id == imageModel }) imageModel = images.firstOrNull()?.id.orEmpty()
            roles = answer.optJSONArray("personas").each { AiRole(it.optString("id"), it.optString("name"), it.optString("role"), it.optString("face"), it.optBoolean("open"), it.optInt("price")) }
            role = answer.optString("persona")
            readLimitsOf(answer.optJSONObject("usage"))?.let { limits = it }
        } catch (_: WireError) { }
    }
    private fun recall() {
        if (turns.isNotEmpty() || !kept.isFile) return
        try {
            val rows = JSONArray(kept.readText())
            turns = (0 until rows.length()).map { rows.getJSONObject(it) }.map { AiTurn(it.optString("id"), it.optBoolean("q"), it.optString("text"), it.optLong("at"), it.optString("model")) }
            title = turns.firstOrNull()?.text.orEmpty().replace(Regex("\\s+"), " ").take(60)
        } catch (_: Exception) { kept.delete() }
    }
    private fun remember() {
        val rows = JSONArray()
        for (turn in turns.filter { it.text.isNotBlank() && !it.live }.takeLast(40)) rows.put(JSONObject().put("id", turn.id).put("q", turn.question).put("text", turn.text.take(24_000)).put("at", turn.at).put("model", turn.model))
        scope.launch(Dispatchers.IO) { try { kept.writeText(rows.toString()) } catch (_: java.io.IOException) { } }
    }
    /** The mark of the list the server gave last: with the same mark it answers "nothing changed". */
    private var mark = ""
    /** Grows with every change made here: an answer asked for before it is older than the screen. */
    private var edits = 0
    /** Deleted here a moment ago; a late answer does not bring them back. */
    private val gone = HashSet<String>()
    suspend fun refreshChats() {
        if (guest) return
        val asked = edits
        if (chats == null) ChatShelf.read(context, "ai")?.let { text -> try { if (chats == null) chats = readChats(JSONObject(text)).map { it.copy(live = false) } } catch (_: JSONException) { } }
        try {
            val answer = wire.get("/ai/chats" + if (mark.isEmpty() || chats == null) "" else "?stamp=" + escape(mark))
            if (answer.optBoolean("same") || asked != edits) return
            chats = readChats(answer).filter { it.id !in gone }
            scope.launch { ChatShelf.keep(context, "ai", answer.toString()) }
            mark = answer.optString("stamp")
        } catch (error: WireError) { if (chats == null) problem = error.message }
    }
    private fun readChats(answer: JSONObject) = answer.optJSONArray("chats").each { AiChatRow(it.optString("id"), it.optString("title"), it.optString("preview"), it.optLong("at"), it.optBoolean("unread"), it.optBoolean("live"), it.optBoolean("pinned")) }
    private var beating: Job? = null
    /** When the open talk was changed last, as the list says; what is older has been read already. */
    private var readAt = 0L
    /** While the app is on the screen, the talks follow what happens in the browser and on other devices. */
    fun watch(on: Boolean) {
        if (on == (beating?.isActive == true) || guest) return
        beating?.cancel()
        beating = if (!on) null else scope.launch { while (true) { delay(5_000); beat() } }
    }
    internal suspend fun beat() {
        val id = chatId
        val known = chats?.firstOrNull { it.id == id }
        refreshChats()
        if (id == null || id != chatId || running || loading) return
        val now = chats?.firstOrNull { it.id == id }
        if (now == null) {
            // The list has the latest talks only: whether this one still exists, the talk itself tells.
            if (known != null) load(id)
            return
        }
        if (turns.lastOrNull()?.live == true || now.at != readAt) { load(id); if (chatId == id) readAt = now.at }
    }
    /** The limits of the AI for the ring beside the question. Null: a guest, no limits, or an older server. */
    var limits by mutableStateOf<AiLimits?>(null); private set
    suspend fun readLimits() { if (guest) return; try { limits = readLimitsOf(wire.get("/ai/options?only=usage").optJSONObject("usage")) ?: limits } catch (_: WireError) { } }
    fun choose(next: AiModel) { model = next.id; prefs.edit().putString("model", next.id).apply() }

    /** A guest has one talk, and only in this phone: a new one would erase it, so the person is asked first. */
    var asking by mutableStateOf(false)
    fun fresh() { if (guest && turns.isNotEmpty()) asking = true else begin() }
    /** Something came from outside for a new talk. A guest goes on in the only one. */
    fun freshIfKept() { if (!guest) begin() }
    fun begin() {
        asking = false
        detach()
        if (guest) kept.delete()
        editing = null; chatId = null; title = ""; turns = emptyList(); problem = null; loading = false
    }
    /** Leaving an answer does not stop it: the server finishes and saves it. */
    private fun detach() { redoing = null; opening?.cancel(); job?.cancel(); job = null; running = false; preparing = null }

    fun open(id: String) {
        if (id == chatId && turns.isNotEmpty()) { if (!running) scope.launch { load(id) }; return }
        detach()
        readAt = chats?.firstOrNull { it.id == id }?.at ?: 0L
        chats = chats?.map { if (it.id == id && it.unread) it.copy(unread = false) else it }
        chatId = id; turns = emptyList(); problem = null; loading = true
        title = chats?.firstOrNull { it.id == id }?.title.orEmpty()
        opening = scope.launch {
            load(id)
            // An answer started elsewhere, or before the chat was left: its text appears as the server saves it.
            while (chatId == id && turns.lastOrNull()?.live == true && !running) { delay(2_500); load(id) }
        }
    }
    /** [mine]: asked by the answer that is being written here; anyone else must not touch the talk then. */
    private suspend fun load(id: String, mine: Boolean = false) {
        val asked = edits
        if (turns.isEmpty() && !mine) ChatShelf.read(context, "ai:$id")?.let { text ->
            val read = withContext(Dispatchers.Default) { try { JSONObject(text).optJSONArray("messages").each(::readTurn).filter { !it.live } } catch (_: JSONException) { emptyList() } }
            if (chatId == id && turns.isEmpty() && read.isNotEmpty() && asked == edits) { turns = read; loading = false }
        }
        try {
            val answer = wire.get("/ai/chat?id=${escape(id)}")
            if (chatId != id) return
            scope.launch { ChatShelf.keep(context, "ai:$id", answer.toString()) }
            title = answer.optString("title")
            // The answers are read beside the screen first: then the talk opens and scrolls without jumps.
            val read = withContext(Dispatchers.Default) { answer.optJSONArray("messages").each(::readTurn).also { all -> for (turn in all.takeLast(40)) if (!turn.question && !turn.live && turn.text.length < 60_000) for (piece in answerPieces(turn.text)) if (piece is AnswerPiece.Words) ReadBlocks.read(piece.text) } }
            if (chatId != id || running && !mine || asked != edits) return
            turns = closeLive(read, read.lastOrNull()?.takeIf { System.currentTimeMillis() - it.at < ANSWER_LIMIT_MS }?.id).let { keepUnsent(turns, it) }
            problem = null
            giveBack(id)
        } catch (error: WireError) {
            if (chatId != id) return
            // Deleted on another device: the talk leaves this screen too.
            if (error.status == 404 && !running && !mine && turns.isNotEmpty()) { fresh(); context.toast(tr("Диалог удалён на другом устройстве", "The chat was deleted on another device", "Чат басқа құрылғыда өшірілді")) }
            else if (turns.isEmpty()) problem = error.message
        }
        finally { if (chatId == id) loading = false }
    }
    fun reload() { chatId?.let { id -> loading = true; problem = null; scope.launch { load(id) } } }

    fun rename(row: AiChatRow, name: String) = change(body("action" to "rename", "chatId" to row.id, "title" to name)) { if (chatId == row.id) title = name }
    fun pin(row: AiChatRow, on: Boolean) = turn(row, body("action" to "pin", "chatId" to row.id, "on" to on)) { all -> all.map { if (it.id == row.id) it.copy(pinned = on) else it }.sortedWith(compareByDescending<AiChatRow> { it.pinned }.thenByDescending { it.at }) }
    fun unread(row: AiChatRow, on: Boolean) = turn(row, body("action" to "unread", "chatId" to row.id, "on" to on)) { all -> all.map { if (it.id == row.id) it.copy(unread = on) else it } }
    /** The talk leaves at once here, and the server tells the browser and the other devices. */
    fun delete(row: AiChatRow) { gone += row.id; ChatShelf.drop(context, "ai:" + row.id); if (chatId == row.id) fresh(); turn(row, body("action" to "delete", "chatId" to row.id)) { all -> all.filter { it.id != row.id } } }
    private fun turn(row: AiChatRow, request: JSONObject, look: (List<AiChatRow>) -> List<AiChatRow>) {
        val before = chats
        edits++
        chats = before?.let(look)
        scope.launch {
            try { wire.post("/ai/act", request) }
            catch (error: WireError) { if (error.status != 404) { gone -= row.id; chats = before; context.toast(error.message.orEmpty()) } }
            edits++; mark = ""
            refreshChats()
        }
    }
    /** Any talk of the list as Markdown, to share it. */
    suspend fun words(row: AiChatRow) = asMarkdown(row.title, wire.get("/ai/chat?id=${escape(row.id)}").optJSONArray("messages").each(::readTurn))
    fun sharing(row: AiChatRow) = ToShare(row.title.ifEmpty { "VVVion" }, talkNote(), { Sharer(wire, { row.id }) { }.talk() }, { words(row) })
    private fun change(request: JSONObject, done: () -> Unit) = scope.launch {
        try { wire.post("/ai/act", request); done(); mark = ""; refreshChats() } catch (error: WireError) { context.toast(error.message.orEmpty()) }
    }

    fun submit() {
        val text = draft.trim()
        val files = picked
        if (running || (text.isEmpty() && files.isEmpty())) return
        if (writingElsewhere) { context.toast(tr("Предыдущий ответ ещё пишется. Дождитесь его или остановите", "The last answer is still being written. Wait for it or stop it", "Алдыңғы жауап әлі жазылуда. Күтіңіз не тоқтатыңыз")); return }
        if (text.length > QUESTION_MAX) { context.toast(tr("Вопрос длиннее $QUESTION_MAX знаков. Сократите его или приложите файлом", "The question is over $QUESTION_MAX characters. Shorten it or attach a file", "Сұрақ $QUESTION_MAX таңбадан ұзын. Қысқартыңыз не файл етіп тіркеңіз")); return }
        val old = editing
        if (old != null) { keep(); picked = emptyList(); redo(old, text.ifEmpty { old.text }, files); return }
        draft = ""; picked = emptyList()
        ask(text.ifEmpty { tr("Посмотри файл", "Look at the file", "Файлды қара") }, files)
    }
    fun react(turn: AiTurn, kind: String) {
        val id = chatId ?: return
        val on = kind !in turn.reactions
        settle(turn.id) { it.copy(reactions = if (on) it.reactions + kind else it.reactions - kind) }
        scope.launch { try { wire.post("/ai/act", body("action" to "react", "chatId" to id, "messageId" to turn.id, "reaction" to kind, "on" to on)) } catch (error: WireError) { settle(turn.id) { it.copy(reactions = turn.reactions) }; context.toast(error.message.orEmpty()) } }
    }
    fun remove(turn: AiTurn) {
        val id = chatId ?: return
        val before = turns
        edits++
        turns = turns.filter { it.id != turn.id }
        scope.launch { try { wire.post("/ai/act", body("action" to "delete-message", "chatId" to id, "messageId" to turn.id)); edits++ } catch (error: WireError) { if (chatId == id && error.status != 404) { turns = before; context.toast(error.message.orEmpty()) } } }
    }
    fun quote(turn: AiTurn) { val line = "> " + plainText(turn.text).replace(Regex("\\s+"), " ").trim().take(240) + "\n\n"; draft = line + draft }

    /** An answer to a question card, an idea or a sticker: goes at once, the draft stays. */
    fun say(text: String, voice: Boolean = false) { if (!running && !writingElsewhere && text.isNotBlank()) ask(text, emptyList(), voice) }
    suspend fun attach(context: Context, uris: List<android.net.Uri>) { add(uris.take(PICTURES_MAX + FILES_MAX).mapNotNull { uri -> ChatFiles.take(context, uri).also { if (it == null) context.toast(tr("Файл не читается", "The file cannot be read", "Файл оқылмайды")) } }, uris.size > PICTURES_MAX + FILES_MAX) }
    /** Files join the question while there is room for them. */
    fun add(files: List<Picked>, more: Boolean = false) {
        val (kept, left) = fitPicked(picked, files)
        picked = kept
        if (left.isNotEmpty() || more) context.toast(tr("К вопросу можно приложить до $PICTURES_MAX картинок и $FILES_MAX других файлов. Остальные не добавлены", "A question takes up to $PICTURES_MAX pictures and $FILES_MAX other files. The rest were not added", "Сұраққа $PICTURES_MAX суретке және $FILES_MAX басқа файлға дейін тіркеледі. Қалғандары қосылмады"))
    }
    /** The conversation as Markdown, to share or to keep. */
    fun markdown(): String = asMarkdown(title, turns)
    private fun asMarkdown(title: String, turns: List<AiTurn>): String = "# ${title.ifEmpty { "VVVion" }}\n\n" + turns.filter { it.text.isNotBlank() }.joinToString("\n\n") { "**${if (it.question) tr("Вы", "You", "Сіз") else it.model.ifEmpty { "VVVion AI" }}**\n\n${it.text}" } + "\n"
    suspend fun task(id: String, rev: Int): AiTask? { val answer = wire.get("/ai/task?id=${escape(id)}" + if (rev >= 0) "&rev=$rev" else ""); return answer.optJSONObject("task")?.let(::readTask) }
    fun taskAct(done: () -> Unit, vararg pairs: Pair<String, Any?>) = scope.launch { try { wire.post("/ai/act", body(*pairs)) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { done() } }

    /** The last answer is being written, but not by this screen: it was begun before the talk was left, or on another device. */
    val writingElsewhere get() = !running && turns.lastOrNull()?.let { it.live && it.taskId == null } == true
    /** Asks the last question again; the failed answer is replaced, not repeated. */
    fun again() {
        if (running) return
        val at = turns.indexOfLast { it.question }
        if (at < 0) return
        val question = turns[at]
        redo(question, question.text, emptyList())
    }
    /** Another answer to any question of the talk, or to the question of this answer. */
    fun again(turn: AiTurn) { if (running) return; val at = turns.indexOfFirst { it.id == turn.id }; val question = turns.take(at + 1).lastOrNull { it.question } ?: return; redo(question, question.text, emptyList()) }
    /** The question and everything after it give place to the new one, here and in the account. */
    private fun redo(question: AiTurn, text: String, files: List<Picked>) {
        val at = turns.indexOfFirst { it.id == question.id }
        if (running || at < 0) return
        val id = chatId
        val again = filesToRepeat(question.files)
        val (all, left) = fitPicked(again, files)
        if (left.isNotEmpty()) context.toast(tr("Поместились не все файлы: до $PICTURES_MAX картинок и $FILES_MAX других", "Not all files fit: up to $PICTURES_MAX pictures and $FILES_MAX others", "Барлық файл сыймады: $PICTURES_MAX сурет және $FILES_MAX басқа файл"))
        val old = question.files.filter { file -> again.none { it.file.path == file.local } }
        turns = turns.take(at)
        if (guest || id == null) { ask(text, all, old = old); return }
        running = true
        val mine = Any()
        redoing = mine
        // The old question leaves the account before the new one is there: until then the words stay in this phone.
        owed.edit().putString(id, text).apply()
        scope.launch {
            // A question that never reached the account has nothing to remove there.
            try { wire.post("/ai/act", body("action" to "trim", "chatId" to id, "messageId" to question.id)) } catch (_: WireError) { }
            if (redoing === mine) { redoing = null; running = false; owed.edit().remove(id).apply(); ask(text, all, old = old) } else giveBack(id)
        }
    }
    private val owed get() = context.getSharedPreferences("ai_owed", Context.MODE_PRIVATE)
    private var redoing: Any? = null
    /** The talk was left in the middle of asking again: the question waits in its field, and nothing of it is lost. */
    private fun giveBack(id: String) {
        if (chatId != id || running || redoing != null) return
        val text = owed.getString(id, null) ?: return
        owed.edit().remove(id).apply()
        if (turns.lastOrNull { it.question }?.text == text) return
        if (draft.isBlank()) { draft = text; context.toast(tr("Вопрос вернулся в поле ввода", "The question is back in the field", "Сұрақ енгізу өрісіне қайтты")) }
    }
    fun goOn() { say(tr("Продолжи последний ответ с места обрыва. Не повторяй начало и не запускай инструменты заново.", "Go on with the last answer from where it stopped. Do not repeat the beginning and do not run the tools again.", "Соңғы жауапты үзілген жерінен жалғастыр. Басын қайталама және құралдарды қайта іске қоспа.")) }

    private fun ask(text: String, files: List<Picked>, voice: Boolean = false, old: List<ChatFile> = emptyList()) {
        val id = chatId ?: UUID.randomUUID().toString().also { chatId = it; title = text.replace(Regex("\\s+"), " ").take(60) }
        val before = closeLive(turns)
        val now = System.currentTimeMillis()
        val answerId = UUID.randomUUID().toString()
        val question = AiTurn("q-$answerId", true, text, now, files = old + files.map { ChatFile("local-${it.file.name}", it.name, it.mime, it.size, it.file.path) })
        turns = before + question + AiTurn(answerId, false, "", now + 1, modelName, live = true)
        running = true
        stopping = false
        job = scope.launch {
            try {
                val request = JSONObject().put("kind", "builtin").put("model", model).put("stream", true).put("save", !guest).put("chatId", id).put("messageId", answerId)
                    .put("messages", aiHistory(before, text)).put("timeZone", TimeZone.getDefault().id)
                    .put("agent", JSONObject().put("autonomy", if (rules.auto) "auto" else "ask").put("web", rules.web).put("image", !guest && rules.image).put("files", !guest && rules.files).put("fallback", rules.fallback))
                if (rules.engine != "duck") request.put("searchEngine", rules.engine)
                if (!guest) request.put("trace", true)
                if (voice) request.put("voice", true) else if (agent) request.put("format", "job") else if (format.isNotEmpty()) request.put("format", format)
                if (format == "image" && imageModel.isNotEmpty()) request.put("imageModel", imageModel)
                if (web) request.put("webSearch", true)
                if (questions && !voice && format != "image") request.put("ask", true)
                if (reasoning != "auto") request.put("reasoning", reasoning)
                if (role.isNotEmpty()) request.put("persona", role)
                val pictures = files.filter { it.mime.startsWith("image/") }.take(PICTURES_MAX)
                val others = files - pictures.toSet()
                if (pictures.isNotEmpty()) request.put("images", JSONArray(withContext(Dispatchers.IO) { pictures.map { smallPicture(it.file, 2_300_000 / pictures.size) ?: throw WireError(400, tr("Картинка не читается: ", "The picture cannot be read: ", "Сурет оқылмайды: ") + it.name) } }))
                if (others.isNotEmpty()) {
                    val ids = JSONArray()
                    others.take(FILES_MAX).forEachIndexed { index, file ->
                        val fileId = upload(wire, file, body("scope" to "chat")) { ratio, _ -> preparing = (index + ratio) / others.size }
                        patiently { wire.post("/circle/upload", body("op" to "finish", "id" to fileId, "scope" to "chat")) }
                        ids.put(fileId)
                    }
                    for (kept in old) if (UPLOADED.matches(kept.id) && ids.length() < FILES_MAX) ids.put(kept.id)
                    request.put("files", ids)
                } else old.filter { UPLOADED.matches(it.id) }.take(FILES_MAX).takeIf { it.isNotEmpty() }?.let { all -> request.put("files", JSONArray(all.map { it.id })) }
                preparing = null
                follow(answerId, request)
            } catch (error: WireError) { settle(answerId) { it.copy(live = false, error = error.message) } }
            finally { if (turns.any { it.id == answerId }) { running = false; preparing = null } }
            if (guest) remember() else { refreshChats(); launch { readLimits() }; enrich(id, answerId) }
        }
    }
    /** The account knows more about the answer than the stream told: times of the steps, links, files, the reaction. */
    private suspend fun enrich(id: String, answerId: String) {
        for (pause in longArrayOf(900, 3_000)) {
            delay(pause)
            if (chatId != id || running) return
            val full = try { wire.get("/ai/chat?id=${escape(id)}").optJSONArray("messages").each(::readTurn) } catch (_: WireError) { return }
            val answer = full.firstOrNull { it.id == answerId }
            if (answer == null || answer.live) continue
            if (chatId != id || running) return
            settle(answerId) { it.copy(steps = answer.steps.ifEmpty { it.steps }, sources = answer.sources.ifEmpty { it.sources }, search = answer.search ?: it.search, usage = answer.usage ?: it.usage, made = answer.made.ifEmpty { it.made }, cut = answer.cut || it.cut, taskId = answer.taskId ?: it.taskId, reasoning = answer.reasoning.ifEmpty { it.reasoning }) }
            val asked = full.getOrNull(full.indexOf(answer) - 1)
            // The question gets the name it has in the account, so that it can be changed later.
            if (asked?.question == true) turns = turns.map { if (it.id == "q-$answerId") it.copy(id = asked.id, given = asked.given ?: it.given, files = asked.files.ifEmpty { it.files }.let { files -> if (it.files.size == files.size) it.files.mapIndexed { at, file -> file.copy(id = files[at].id) } else files }) else it }
            return
        }
    }

    /** Reads the answer. A lost connection continues from the last piece with the same key; the model is not asked twice. */
    private suspend fun follow(answerId: String, request: JSONObject) {
        val key = "app-$answerId"
        var last = ""
        var done = false
        // The network brings words one by one; the screen hears of them a few times in a tenth of a second.
        var held: AiTurn? = null
        var told = 0L
        fun tell() { val next = held ?: return; held = null; told = android.os.SystemClock.uptimeMillis(); settle(answerId) { next } }
        val teller = scope.launch { while (true) { delay(45); tell() } }
        try { for (attempt in 0..PAUSES.size) {
            try {
                wire.events("/chat", request, key, last).collect { event ->
                    if (event.id.isNotEmpty()) last = event.id
                    if (done) return@collect
                    val now = held ?: turns.firstOrNull { it.id == answerId } ?: return@collect
                    val next = applyEvent(now, event)
                    if (event.name == "music") playing?.let { play -> readPlayed(event.data)?.let { (songs, wave) -> play(songs, wave) } }
                    if (next == null) done = true
                    else { held = next; if (event.name.isNotEmpty() && event.name != "message" && event.name != "reason" || android.os.SystemClock.uptimeMillis() - told > 45) tell() }
                }
                tell()
            } catch (error: WireError) {
                tell()
                // The answer goes on without this phone: take what the account has.
                if (last.isNotEmpty() && (error.status == 404 || error.status == 409)) { recover(answerId); return }
                if (!error.offline || attempt == PAUSES.size) throw error
            }
            if (done || turns.firstOrNull { it.id == answerId }?.error != null) break
            if (stopping) break
            delay(PAUSES[minOf(attempt, PAUSES.size - 1)])
        } } finally { teller.cancel(); tell() }
        settle(answerId) { it.copy(live = false, stopped = stopping, error = it.error ?: if (it.text.isEmpty() && it.image == null && it.taskId == null && !stopping) tr("Модель вернула пустой ответ", "The model returned nothing", "Модель бос жауап қайтарды") else null) }
    }
    private suspend fun recover(answerId: String) {
        val id = chatId ?: return
        val until = android.os.SystemClock.elapsedRealtime() + ANSWER_LIMIT_MS
        while (android.os.SystemClock.elapsedRealtime() < until && !stopping) {
            load(id, true)
            val now = turns.firstOrNull { it.id == answerId }
            if (now == null || !now.live) return
            delay(3_000)
        }
        turns = closeLive(turns)
    }
    private fun settle(id: String, update: (AiTurn) -> AiTurn) { turns = turns.map { if (it.id == id) update(it) else it } }

    fun stop() {
        val id = chatId ?: return
        stopping = true
        val away = writingElsewhere
        scope.launch {
            try { wire.post("/chat/stop", body("chatId" to id)) } catch (_: WireError) { }
            delay(1_500)
            if (away) { stopping = false; if (chatId == id && !running) { turns = turns.map { if (it.live && it.taskId == null) it.copy(live = false, stopped = true) else it }; load(id) }; return@launch }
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
