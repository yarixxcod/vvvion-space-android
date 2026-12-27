package space.vvvion.app

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.UUID

internal fun escape(value: String): String = URLEncoder.encode(value, "UTF-8")
internal fun body(vararg pairs: Pair<String, Any?>) = JSONObject().apply { for ((key, value) in pairs) if (value != null) put(key, value) }

/** A file the person picked, already copied into the app's cache: other apps may take their address back at any moment. */
internal data class Picked(val file: File, val name: String, val mime: String) { val size get() = file.length() }

/** The list of chats, friends and requests. */
internal class PeopleStore(val scope: CoroutineScope, val wire: ChatWire, val context: Context) {
    val stories by lazy { StoryStore(this) }
    var me by mutableStateOf<Person?>(null); private set
    var rooms by mutableStateOf<List<Room>?>(null); private set
    var friends by mutableStateOf<List<Person>>(emptyList()); private set
    var requests by mutableStateOf<List<Person>>(emptyList()); private set
    var problem by mutableStateOf<String?>(null); private set
    var found by mutableStateOf<Found?>(null); private set
    var open by mutableStateOf<RoomStore?>(null); private set
    var busy by mutableStateOf(false); private set
    /** The server is older than this app and has no native chats yet. */
    var missing by mutableStateOf(false); private set
    /** Lives as long as the app: a heavy file keeps going when its chat is closed. */
    private val kept = HashMap<String, RoomStore>()
    private var polling: Job? = null
    private var searching: Job? = null
    /** Unread messages at the last look; -1 before the first one. */
    private var heard = -1

    internal data class Found(val people: List<Person>, val messages: List<Triple<String, String, String>>)

    suspend fun refresh() {
        val asked = turned
        try {
            val home = wire.get("/circle/rooms")
            val who = home.optJSONObject("me")?.let(::readPerson)
            if (who != null && me != null && who.id != me?.id) { kept.values.forEach { it.stop() }; kept.clear(); open = null }
            me = who
            // What was changed here while the answer was on its way is newer than the answer.
            if (asked == turned) rooms = home.optJSONArray("rooms").each(::readRoom)
            friends = home.optJSONArray("friends").each(::readPerson)
            requests = home.optJSONArray("requests").each(::readPerson)
            problem = null
            val fresh = rooms.orEmpty().associateBy { it.id }
            val waiting = fresh.values.filter { it.id != open?.room?.id && !it.muted }.sumOf { it.unread }
            if (heard in 0 until waiting && polling?.isActive == true) NotifySound.touch(context)
            heard = waiting
            for (store in kept.values) fresh[store.room.id]?.let(store::update)
        } catch (error: WireError) {
            if (error.status == 404 && rooms == null) missing = true
            problem = error.message
        }
    }

    fun watch(on: Boolean) {
        if (on == (polling?.isActive == true)) return
        polling?.cancel()
        polling = if (!on) null else scope.launch { while (isActive) { refresh(); delay(if (open == null) 8_000 else 20_000) } }
    }

    fun show(room: Room) {
        open?.watch(false)
        open = kept.getOrPut(room.id) { RoomStore(this, room) }.also { it.update(room); it.watch(true) }
    }
    /** From a notification: the list may not be here yet. */
    fun show(roomId: String) = scope.launch {
        if (rooms?.any { it.id == roomId } != true) refresh()
        rooms?.firstOrNull { it.id == roomId }?.let(::show) ?: context.toast(problem ?: tr("Чат не найден", "Chat not found", "Чат табылмады"))
    }
    fun close() {
        open?.watch(false)
        open = null
        scope.launch { refresh() }
    }

    /** One change at a time; the list is read again after it. */
    fun act(vararg pairs: Pair<String, Any?>, done: suspend (JSONObject) -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            try { val answer = wire.post("/circle/act", body(*pairs)); refresh(); done(answer) }
            catch (error: WireError) { context.toast(error.message.orEmpty()) }
            finally { busy = false }
        }
    }
    private var turned = 0
    /** The state of a chat for this person alone: "pin", "mute", "unread" or "drop". The list changes at once and is asked for again. */
    fun turn(room: Room, action: String, on: Boolean = true) {
        turned++
        val before = rooms
        rooms = rooms?.let { all -> turnedRooms(all, room.id, action, on) }
        if (action == "drop" && open?.room?.id == room.id) { open?.watch(false); open = null }
        if (action == "drop") kept.remove(room.id)?.stop()
        scope.launch {
            try { wire.post("/circle/act", body("action" to action, "roomId" to room.id, "on" to on)); turned++; refresh() }
            catch (error: WireError) { turned++; rooms = before; context.toast(if (error.status == 400) tr("Сервер ещё не обновлён", "The server is not updated yet", "Сервер әлі жаңармаған") else error.message.orEmpty()); refresh() }
        }
    }
    fun readAll() { for (room in rooms.orEmpty().filter { it.unread > 0 }) turn(room, "unread", false) }
    fun openWith(person: Person?) {
        val known = rooms?.firstOrNull { if (person == null) it.saved else !it.group && it.peerId == person.id }
        if (known != null) show(known) else act("action" to "open", "personId" to person?.id) { show(it.optString("id")) }
    }
    fun createGroup(title: String, members: List<String>, done: () -> Unit) =
        act("action" to "group", "title" to title, "members" to JSONArray(members)) { done(); show(it.optString("id")) }

    fun search(text: String) {
        searching?.cancel()
        found = null
        val query = text.trim()
        if (query.length < 2) return
        searching = scope.launch {
            delay(280)
            try {
                val answer = wire.get("/circle/find?q=${escape(query.take(120))}")
                found = Found(answer.optJSONArray("people").each(::readPerson), answer.optJSONArray("rooms").each { row -> row.text("snippet")?.let { Triple(row.optString("roomId"), row.optString("title"), it) } })
            } catch (error: WireError) { found = Found(emptyList(), emptyList()) }
        }
    }
    fun forgetFound() { searching?.cancel(); found = null }
    fun stop() { polling?.cancel(); kept.values.forEach { it.stop() } }
}

/** The list after a change made here, in the order the server keeps: the pinned ones first, then by time. */
internal fun turnedRooms(all: List<Room>, id: String, action: String, on: Boolean): List<Room> = when (action) {
    "drop" -> all.filter { it.id != id }
    else -> all.map { if (it.id != id) it else when (action) { "pin" -> it.copy(pinned = on); "mute" -> it.copy(muted = on); "unread" -> it.copy(unread = if (on) maxOf(1, it.unread) else 0); else -> it } }
        .let { rows -> if (action == "pin") rows.sortedWith(compareByDescending<Room> { it.pinned }.thenByDescending { it.at }) else rows }
}

/** One open chat: its messages, what is being sent and what the reader asked a model about it. */
internal class RoomStore(private val people: PeopleStore, first: Room) {
    val scope get() = people.scope
    val wire get() = people.wire
    var room by mutableStateOf(first); private set
    var messages by mutableStateOf<List<Message>?>(null); private set
    var more by mutableStateOf(false); private set
    var loadingMore by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    var draft by mutableStateOf("")
    var reply by mutableStateOf<Message?>(null)
    var picked by mutableStateOf<List<Picked>>(emptyList())
    var editing by mutableStateOf<Message?>(null)
    var digest by mutableStateOf<Digest?>(null); private set
    /** The message a search or a quote leads to. */
    var target by mutableStateOf<String?>(null)
    private val confirmed = HashSet<String>()
    private val uploads = HashMap<String, Job>()
    private var live: Job? = null
    private var asking: Job? = null

    val canWrite get() = room.group || room.saved || people.friends.any { it.id == room.peerId }
    val others get() = people.rooms.orEmpty().filter { it.id != room.id }
    val meId get() = people.me?.id.orEmpty()

    internal data class Digest(val question: String, val answer: String? = null, val model: String = "", val problem: String? = null)

    fun update(next: Room) { room = next }

    suspend fun refresh() {
        try {
            val page = wire.get("/circle/room?id=${escape(room.id)}")
            val fresh = page.optJSONArray("rows").each(::readMessage)
            val had = messages.orEmpty()
            messages = mergeMessages(had, fresh, confirmed)
            if (had.none { !it.local } || (fresh.isNotEmpty() && had.none { !it.local && it.at < fresh.first().at })) more = page.optBoolean("hasMore")
            problem = null
        } catch (error: WireError) { problem = error.message }
    }

    /** The server says "something changed"; when its stream is unavailable, ask now and then. */
    fun watch(on: Boolean) {
        if (on == (live?.isActive == true)) return
        live?.cancel()
        live = if (!on) null else scope.launch {
            refresh()
            while (isActive) {
                val began = System.currentTimeMillis()
                try {
                    wire.events("/circle/stream?room=${escape(room.id)}").collect { if (it.name == "invalidate" || (it.name == "ready" && System.currentTimeMillis() - began < 1_000)) refresh() }
                } catch (_: WireError) { }
                // The stream closes itself about once a minute. A quick end means it is not available here.
                if (System.currentTimeMillis() - began < 15_000) { delay(4_000); refresh() }
            }
        }
    }
    fun stop() { live?.cancel(); asking?.cancel(); uploads.values.forEach { it.cancel() } }

    fun loadMore() {
        val first = messages?.firstOrNull { !it.local } ?: return
        if (loadingMore || !more) return
        loadingMore = true
        scope.launch {
            try {
                val page = wire.get("/circle/room?id=${escape(room.id)}&before=${escape(first.id)}&beforeAt=${escape(first.stamp)}")
                val known = messages.orEmpty().mapTo(HashSet()) { it.id }
                messages = page.optJSONArray("rows").each(::readMessage).filter { it.id !in known } + messages.orEmpty()
                more = page.optBoolean("hasMore")
            } catch (error: WireError) { people.context.toast(error.message.orEmpty()) }
            finally { loadingMore = false }
        }
    }
    fun jump(id: String) = scope.launch {
        // The chat may have just been opened.
        for (step in 0 until 100) { if (messages != null) break; delay(80) }
        for (step in 0 until 9) {
            if (messages.orEmpty().any { it.id == id }) { target = id; return@launch }
            if (!more) break
            loadMore()
            while (loadingMore) delay(60)
        }
        people.context.toast(tr("Сообщение слишком старое", "The message is too old", "Хабарлама тым ескі"))
    }

    private fun change(id: String, update: (Message) -> Message?) { messages = messages?.mapNotNull { if (it.id == id) update(it) else it } }
    private fun draftMessage(text: String, files: List<ChatFile> = emptyList(), sticker: String? = null, ai: Boolean = false) = Message(
        "local-${UUID.randomUUID()}", meId, "", null, text, true, "", System.currentTimeMillis(), files = files, sticker = sticker, ai = ai, local = true,
        quote = reply?.let { Quote(it.id, it.name.ifEmpty { tr("Вы", "You", "Сіз") }, it.text) })

    fun submit() {
        val text = draft.trim()
        val files = picked
        val question = if (files.isEmpty()) aiCommand(text) else null
        if (question != null) { draft = ""; ask(question); return }
        val changed = editing
        if (changed != null) {
            if (text.isEmpty()) return
            draft = ""; editing = null
            change(changed.id) { it.copy(text = text, edited = true) }
            run(mapOf("action" to "edit", "roomId" to room.id, "messageId" to changed.id, "text" to text))
            return
        }
        if (text.isEmpty() && files.isEmpty()) return
        draft = ""; picked = emptyList()
        if (files.isEmpty()) sendText(text) else sendFiles(text, files)
    }
    fun sendText(text: String, ai: Boolean = false) = queue(draftMessage(text, ai = ai), if (ai) "$AI_NOTE\n$text" else text, null)
    fun sendSticker(code: String, address: String) = queue(draftMessage("", sticker = address), "", code)

    private fun queue(message: Message, words: String, sticker: String?) {
        val quote = reply?.id
        reply = null
        messages = messages.orEmpty() + message
        scope.launch { deliver(message, body("action" to "send", "roomId" to room.id, "text" to words.take(4000).ifEmpty { null }, "sticker" to sticker, "replyToId" to quote)) }
    }
    /** The same key on every try: the server never stores one message twice. */
    private suspend fun deliver(message: Message, request: JSONObject) {
        val key = message.id
        resend[message.id] = { scope.launch { deliver(message, request) } }
        change(message.id) { it.copy(problem = null, waiting = false) }
        for (attempt in 0..5) {
            try {
                val answer = wire.post("/circle/act", request, key)
                settle(message.id, answer.optString("id"))
                return
            } catch (error: WireError) {
                if (!error.offline && error.status != 409 || attempt == 5) { change(message.id) { it.copy(problem = error.message, waiting = false) }; return }
                change(message.id) { it.copy(waiting = true) }
                delay(PAUSES[attempt])
            }
        }
    }
    private val resend = HashMap<String, () -> Unit>()
    fun retry(message: Message) { resend[message.id]?.invoke() }
    fun discard(message: Message) { uploads.remove(message.id)?.cancel(); resend.remove(message.id); messages = messages?.filter { it.id != message.id } }

    private suspend fun settle(localId: String, realId: String) {
        confirmed += localId
        resend.remove(localId)
        change(localId) { it.copy(id = realId.ifEmpty { localId }, local = false, sending = null, waiting = false, problem = null, stamp = "", files = it.files) }
        refresh()
    }

    fun sendFiles(text: String, files: List<Picked>) {
        val message = draftMessage(text, files.map { ChatFile("local-${it.file.name}", it.name, it.mime, it.size, it.file.path) }).copy(sending = 0f)
        val quote = reply?.id
        reply = null
        messages = messages.orEmpty() + message
        val state = Batch(files, text, quote)
        resend[message.id] = { uploads[message.id] = scope.launch { push(message.id, state) } }
        resend[message.id]?.invoke()
    }
    private class Batch(val files: List<Picked>, val text: String, val quote: String?) { var index = 0; var messageId = "" }
    private suspend fun push(localId: String, batch: Batch) {
        change(localId) { it.copy(problem = null, sending = 0f, sendingFile = batch.index) }
        try {
            while (batch.index < batch.files.size) {
                val file = batch.files[batch.index]
                change(localId) { it.copy(sending = 0f, sendingFile = batch.index) }
                val id = upload(wire, file, body("roomId" to room.id), { ratio, waiting -> change(localId) { it.copy(sending = ratio, waiting = waiting) } })
                val done = patiently({ change(localId) { it.copy(waiting = true) } }) {
                    wire.post("/circle/upload", body("op" to "finish", "id" to id, "body" to if (batch.index == 0) batch.text else "", "messageId" to batch.messageId.ifEmpty { null }, "replyToId" to batch.quote))
                }
                batch.messageId = done.optString("messageId")
                batch.index++
            }
            settle(localId, batch.messageId)
        } catch (error: WireError) { change(localId) { it.copy(problem = error.message, sending = null, waiting = false) } }
    }

    private fun run(request: Map<String, Any?>, done: (JSONObject) -> Unit = {}) = scope.launch {
        try { done(wire.post("/circle/act", body(*request.map { it.key to it.value }.toTypedArray()))); refresh() }
        catch (error: WireError) { people.context.toast(error.message.orEmpty()); refresh() }
    }
    fun react(message: Message, kind: String) {
        if (kind == "heart") {
            val on = !message.liked
            change(message.id) { it.copy(liked = on, likes = maxOf(0, it.likes + if (on) 1 else -1)) }
            run(mapOf("action" to "heart", "roomId" to room.id, "messageId" to message.id, "on" to on))
            return
        }
        val on = message.reactions.none { it.kind == kind && it.mine }
        change(message.id) { row ->
            val now = row.reactions.firstOrNull { it.kind == kind } ?: Reaction(kind, 0, false)
            row.copy(reactions = (row.reactions - now + now.copy(count = now.count + if (on) 1 else -1, mine = on)).filter { it.count > 0 })
        }
        run(mapOf("action" to "react", "roomId" to room.id, "messageId" to message.id, "reaction" to kind, "on" to on))
    }
    fun remove(message: Message, everyone: Boolean) {
        change(message.id) { null }
        run(mapOf("action" to if (everyone) "delete" else "hide", "roomId" to room.id, "messageId" to message.id))
    }
    fun forward(message: Message, to: Room) = run(mapOf("action" to "forward", "roomId" to room.id, "messageId" to message.id, "toRoomId" to to.id)) { people.context.toast(tr("Текст переслан", "Text forwarded", "Мәтін жіберілді")) }
    fun report(message: Message) = run(mapOf("action" to "report", "messageId" to message.id, "reason" to "other")) { people.context.toast(tr("Жалоба отправлена", "Report sent", "Шағым жіберілді")) }
    fun clear() { messages = emptyList(); more = false; run(mapOf("action" to "clear", "roomId" to room.id)) }

    fun ask(question: String) {
        asking?.cancel()
        digest = Digest(question)
        asking = scope.launch {
            digest = try {
                val answer = wire.post("/circle/ask", body("roomId" to room.id, "question" to question, "lang" to chatLang()))
                Digest(question, answer.optString("text"), answer.optString("model"))
            } catch (error: WireError) { Digest(question, problem = error.message) }
        }
    }
    fun closeDigest() { asking?.cancel(); digest = null }

    suspend fun shelf(tab: String, before: Long = 0): List<ShelfItem> = wire.get("/circle/shelf?room=${escape(room.id)}&tab=$tab").optJSONArray("items").each(::readShelf)
    suspend fun find(query: String): List<Triple<String, Long, String>> = wire.get("/circle/find?room=${escape(room.id)}&q=${escape(query)}").optJSONArray("messages").each { Triple(it.optString("messageId"), serverTime(it.optString("at")).let { at -> if (at > 0) at else isoTime(it.optString("at")) }, it.optString("snippet")) }

    /** The first lines of a text file. Remembered, because a card asks for them on every appearance. */
    private val heads = HashMap<String, String?>()
    suspend fun head(file: ChatFile): String? {
        if (heads.containsKey(file.id)) return heads[file.id]
        return try { wire.get("/circle/peek?id=${escape(file.id)}").text("text").also { heads[file.id] = it } } catch (_: WireError) { null }
    }
    private val words = HashMap<String, String>()
    suspend fun transcript(file: ChatFile): String = words[file.id] ?: wire.post("/circle/ask", body("fileId" to file.id)).optString("text").also { words[file.id] = it }

    companion object { const val AI_NOTE = "✦ VVVion AI" }
}

private fun isoTime(value: String): Long = try {
    java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(value)?.time ?: 0
} catch (_: java.text.ParseException) { 0 }

internal val PAUSES = longArrayOf(1_500, 3_000, 6_000, 12_000, 20_000)
/** Repeats a step that the network interrupted. A refusal by the server is final. */
internal suspend fun <T> patiently(onWait: () -> Unit = {}, step: suspend () -> T): T {
    for (attempt in 0..PAUSES.size) {
        try { return step() }
        catch (error: WireError) {
            if (!error.offline || attempt == PAUSES.size) throw error
            onWait()
            delay(PAUSES[attempt])
        }
    }
    error("unreachable")
}

private const val FIRST_PIECE = 192 * 1024
private const val BIGGEST_PIECE = 1_500_000
/** Sends a file in pieces that grow on a good connection and shrink on a bad one. Returns its id; the message is made by "finish". */
internal suspend fun upload(wire: ChatWire, file: Picked, place: JSONObject, onProgress: (Float, Boolean) -> Unit): String {
    val size = file.size
    if (size <= 0) throw WireError(400, tr("Файл пустой", "The file is empty", "Файл бос"))
    if (size > 200L * 1024 * 1024) throw WireError(413, tr("Файл больше 200 МБ", "The file exceeds 200 MB", "Файл 200 МБ-тан үлкен"))
    val id = patiently({ onProgress(0f, true) }) {
        wire.post("/circle/upload", JSONObject(place.toString()).put("op", "start").put("name", file.name).put("mime", file.mime).put("size", size)).optString("id")
    }
    try {
        withContext(Dispatchers.IO) {
            java.io.RandomAccessFile(file.file, "r").use { source ->
                var sent = 0L
                var index = 0
                var piece = FIRST_PIECE
                while (sent < size) {
                    val bytes = ByteArray(minOf(piece.toLong(), size - sent).toInt())
                    source.seek(sent)
                    source.readFully(bytes)
                    val began = System.currentTimeMillis()
                    var slow = false
                    patiently({ slow = true; onProgress(sent.toFloat() / size, true) }) {
                        wire.post("/circle/upload", body("op" to "chunk", "id" to id, "index" to index, "data" to Base64.encodeToString(bytes, Base64.NO_WRAP)))
                    }
                    sent += bytes.size
                    index++
                    onProgress(sent.toFloat() / size, false)
                    val took = System.currentTimeMillis() - began
                    piece = if (slow || took > 8_000) maxOf(64 * 1024, piece / 2) else if (took < 2_000) minOf(BIGGEST_PIECE, piece * 2) else piece
                }
            }
        }
    } catch (error: CancellationException) {
        // The screen may be gone; the server also clears unfinished files on its own.
        throw error
    } catch (error: java.io.IOException) {
        throw error as? WireError ?: WireError(400, tr("Файл не читается", "The file cannot be read", "Файл оқылмайды"))
    }
    return id
}
