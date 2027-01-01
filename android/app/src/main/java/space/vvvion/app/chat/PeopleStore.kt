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
    val outbox = Outbox(context)
    init { FaceMarks.wake(context) }
    /** Whose unsent messages are back on their places already. */
    private var restored = ""

    internal data class Found(val people: List<Person>, val messages: List<Triple<String, String, String>>, val problem: String? = null)

    suspend fun refresh() {
        val asked = turned
        // The list of the last time is here at once, also without a network.
        if (rooms == null) ChatShelf.read(context, ROOMS)?.let { text -> try { val home = JSONObject(text); if (rooms == null) { me = home.optJSONObject("me")?.let(::readPerson); rooms = home.optJSONArray("rooms").each(::readRoom); friends = home.optJSONArray("friends").each(::readPerson); back() } } catch (_: org.json.JSONException) { } }
        try {
            val home = wire.get("/circle/rooms")
            scope.launch { ChatShelf.keep(context, ROOMS, home.toString()) }
            val who = home.optJSONObject("me")?.let(::readPerson)
            FaceMarks.read(home.optJSONObject("marks")); FaceMarks.keep(context)
            if (who != null && me != null && who.id != me?.id) { kept.values.forEach { it.stop() }; kept.clear(); open = null }
            me = who
            who?.id?.let { AlarmBook.belongs(context, it) }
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
            back()
        } catch (error: WireError) {
            if (error.status == 404 && rooms == null) missing = true
            problem = error.message
        }
    }

    /** What was not sent the last time is back on its place. */
    private fun back() {
        val owner = me?.id.orEmpty()
        if (owner.isEmpty() || restored == owner) return
        restored = owner
        val all = rooms.orEmpty().associateBy { it.id }
        for ((id, items) in outbox.all(owner).groupBy { it.roomId }) all[id]?.let { room -> kept.getOrPut(id) { RoomStore(this, room) }.restore(items) }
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

    /** The network is back: what could not leave goes now. */
    fun connected() { for (store in kept.values) store.connected(); if (polling?.isActive == true) scope.launch { refresh() } }

    private val turns = kotlinx.coroutines.sync.Mutex()
    private val asked = HashSet<String>()
    /** One change at a time: the next one waits for its turn and is not lost. Only the very same one, tapped twice, is made once. */
    fun act(vararg pairs: Pair<String, Any?>, done: suspend (JSONObject) -> Unit = {}) {
        val request = body(*pairs)
        val name = request.toString()
        if (!asked.add(name)) return
        busy = true
        scope.launch {
            try { turns.lock(); try { val answer = wire.post("/circle/act", request); refresh(); done(answer) } finally { turns.unlock() } }
            catch (error: WireError) { context.toast(error.message.orEmpty()) }
            finally { asked -= name; busy = asked.isNotEmpty() }
        }
    }
    private var turned = 0
    /** The state of a chat for this person alone: "pin", "mute", "unread" or "drop". The list changes at once and is asked for again. */
    fun turn(room: Room, action: String, on: Boolean = true) {
        turned++
        val before = rooms
        rooms = rooms?.let { all -> turnedRooms(all, room.id, action, on) }
        if (action == "drop" && open?.room?.id == room.id) { open?.watch(false); open = null }
        if (action == "drop") { kept.remove(room.id)?.stop(); ChatShelf.drop(context, "room:" + room.id) }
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
            } catch (error: WireError) { found = Found(emptyList(), emptyList(), error.message ?: tr("Нет связи", "No connection", "Байланыс жоқ")) }
        }
    }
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
    private var typed by mutableStateOf(people.outbox.draft(people.me?.id.orEmpty(), first.id))
    private var keeping: Job? = null
    /** Kept in the phone too: a half-written message waits for its writer. A text being changed is not a draft. */
    var draft: String
        get() = typed
        set(value) {
            typed = value
            if (editing != null) return
            keeping?.cancel()
            keeping = scope.launch { delay(350); people.outbox.draft(meId, room.id, value) }
        }
    var reply by mutableStateOf<Message?>(null)
    var picked by mutableStateOf<List<Picked>>(emptyList())
    var editing by mutableStateOf<Message?>(null); private set
    /** What was being written when the change of an old message began. */
    private var held = ""
    fun edit(message: Message) { if (editing == null) held = draft; reply = null; editing = message; draft = message.text }
    fun keep() { if (editing == null) return; editing = null; draft = held; held = "" }
    var digest by mutableStateOf<Digest?>(null); private set
    /** The message a search or a quote leads to. */
    var target by mutableStateOf<String?>(null)
    private val confirmed = HashSet<String>()
    /** By the row that shows the progress: the message the server has already made from its first files. */
    private val begun = HashMap<String, String>()
    private val uploads = HashMap<String, Job>()
    private var live: Job? = null
    private var asking: Job? = null

    val canWrite get() = room.group || room.saved || people.friends.any { it.id == room.peerId }
    val others get() = people.rooms.orEmpty().filter { it.id != room.id }
    val meId get() = people.me?.id.orEmpty()

    internal data class Digest(val question: String, val answer: String? = null, val model: String = "", val problem: String? = null)

    fun update(next: Room) { room = next }

    suspend fun refresh() {
        val key = "room:" + room.id
        if (messages.orEmpty().none { !it.local }) ChatShelf.read(people.context, key)?.let { text -> try { val page = JSONObject(text); if (messages.orEmpty().none { !it.local }) { messages = mergeMessages(messages.orEmpty(), page.optJSONArray("rows").each(::readMessage), confirmed, begun.values.toSet()); more = page.optBoolean("hasMore") } } catch (_: org.json.JSONException) { } }
        try {
            val page = wire.get("/circle/room?id=${escape(room.id)}")
            scope.launch { ChatShelf.keep(people.context, key, page.toString()) }
            val fresh = page.optJSONArray("rows").each(::readMessage)
            val had = messages.orEmpty()
            messages = mergeMessages(had, fresh, confirmed, begun.values.toSet())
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

    // ---------- sending later ----------

    var later by mutableStateOf<List<LaterItem>>(emptyList()); private set
    private suspend fun askLater() {
        later = wire.post("/circle/act", body("action" to "later-list", "roomId" to room.id)).optJSONArray("rows").each { row ->
            LaterItem(row.optString("id"), row.optString("text"), serverTime(row.optString("dueAt")), row.text("problem"), row.optJSONObject("sticker")?.let { tr("Стикер", "Sticker", "Стикер") } ?: row.optJSONArray("files").each { it.optString("name") }.joinToString(", "), row.optJSONObject("sticker") != null)
        }
    }
    /** An older server knows nothing of it: the list stays empty. */
    fun readLater() = scope.launch { try { askLater() } catch (_: WireError) { } }
    /** True: the server keeps it, and it goes at its time also when this phone is off. */
    suspend fun sendLater(text: String, files: List<Picked>, at: Long, onProgress: (Float) -> Unit = {}): Boolean {
        if (text.length > TEXT_MAX) { people.context.toast(tr("Сообщение длиннее $TEXT_MAX знаков. Разделите его на части", "The message is over $TEXT_MAX characters. Split it into parts", "Хабарлама $TEXT_MAX таңбадан ұзын. Оны бөліктерге бөліңіз")); return false }
        val kept = ArrayList<String>()
        return try {
            files.forEachIndexed { index, file -> kept += upload(wire, file, body("roomId" to room.id)) { ratio, _ -> onProgress((index + ratio) / files.size) } }
            wire.post("/circle/act", body("action" to "later", "roomId" to room.id, "text" to text, "uploads" to org.json.JSONArray(kept), "replyToId" to reply?.id, "dueAt" to laterStamp(at)))
            reply = null
            people.context.toast(tr("Отправим ", "It will be sent ", "Жібереміз: ") + laterWhen(at))
            readLater()
            true
        } catch (error: WireError) {
            for (id in kept) scope.launch { try { wire.post("/circle/upload", body("op" to "cancel", "id" to id)) } catch (_: WireError) { } }
            people.context.toast(error.message.orEmpty()); false
        }
    }
    suspend fun changeLater(id: String, what: String, at: Long? = null, text: String? = null): Boolean = try {
        wire.post("/circle/act", body("action" to "later-change", "id" to id, "do" to what, "dueAt" to at?.let(::laterStamp), "text" to text))
        true
    } catch (error: WireError) { people.context.toast(error.message.orEmpty()); false } finally { try { askLater(); if (what == "now") refresh() } catch (_: WireError) { } }
    /** Something else than words: vubles, a place, a contact, a post or a file that is on the server already. The same [key] is never done twice. */
    suspend fun give(key: String, vararg pairs: Pair<String, Any?>): WireError? = try { wire.post("/circle/act", body("roomId" to room.id, *pairs), key); refresh(); null } catch (error: WireError) { error }
    /** What is on the server already and can be sent: "disk", "mega" or one's own posts, "mine". */
    suspend fun sources(tab: String): List<Source> = wire.get("/circle/wall?sources=$tab").optJSONArray("items").each { Source(it.optString("id"), it.optString("title"), it.optString("note"), it.optString("mime"), it.optLong("bytes"), it.text("url")) }
    suspend fun members(): List<Person> = wire.post("/circle/act", body("action" to "members", "roomId" to room.id)).optJSONArray("members").each(::readPerson)

    private fun change(id: String, update: (Message) -> Message?) { messages = messages?.mapNotNull { if (it.id == id) update(it) else it } }
    fun submit() {
        val text = draft.trim()
        if (text.length > TEXT_MAX) { people.context.toast(tr("Сообщение длиннее $TEXT_MAX знаков. Разделите его на части", "The message is over $TEXT_MAX characters. Split it into parts", "Хабарлама $TEXT_MAX таңбадан ұзын. Бөліктерге бөліңіз")); return }
        val changed = editing
        if (changed != null) {
            if (text.isEmpty()) return
            keep()
            if (text == changed.text) return
            change(changed.id) { it.copy(text = text, edited = true) }
            // Not saved: the new words come back to the field, nothing has to be typed again.
            run(mapOf("action" to "edit", "roomId" to room.id, "messageId" to changed.id, "text" to text), { if (editing == null) { edit(changed); draft = text } })
            return
        }
        val files = picked
        val question = if (files.isEmpty()) aiCommand(text) else null
        if (question != null) { draft = ""; ask(question); return }
        if (text.isEmpty() && files.isEmpty()) return
        draft = ""; picked = emptyList()
        if (files.isEmpty()) sendText(text) else sendFiles(text, files)
    }
    fun sendText(text: String, ai: Boolean = false) = queue(unsent(text).copy(words = if (ai) "$AI_NOTE\n$text" else text, ai = ai))
    fun sendSticker(code: String, address: String) = queue(unsent("").copy(sticker = code, art = address))
    fun sendFiles(text: String, files: List<Picked>) = queue(unsent(text).copy(files = files))

    private fun unsent(text: String) = Unsent("local-${UUID.randomUUID()}", room.id, System.currentTimeMillis(), text, quote = reply?.let { Quote(it.id, it.name.ifEmpty { tr("Вы", "You", "Сіз") }, it.text) })
    private fun queue(item: Unsent) {
        reply = null
        messages = messages.orEmpty() + unsentMessage(item, meId)
        people.outbox.put(meId, item)
        send(item)
    }
    /** What this phone could not send before the app was closed. */
    fun restore(items: List<Unsent>) {
        val now = System.currentTimeMillis()
        val lost = items.filter { item -> messages.orEmpty().none { it.id == item.key } }
        messages = messages.orEmpty() + lost.map { unsentMessage(it, meId, if (sendsItself(it, now)) null else tr("Не отправлено до закрытия приложения", "Not sent before the app was closed", "Қолданба жабылғанша жіберілмеді")) }
        // Its first files are there already: the row with the rest stands for that message.
        for (item in lost) if (item.messageId.isNotEmpty()) begun[item.key] = item.messageId
        for (item in lost) if (sendsItself(item, now)) send(item) else resend[item.key] = { send(item) }
    }
    private val resend = HashMap<String, () -> Unit>()
    /** Stopped only because there was no network. */
    private val stalled = LinkedHashSet<String>()
    fun connected() { for (key in stalled.toList()) resend[key]?.invoke() }
    fun retry(message: Message) { resend[message.id]?.invoke() }
    fun discard(message: Message) {
        uploads.remove(message.id)?.cancel(); resend.remove(message.id); stalled.remove(message.id); begun.remove(message.id)
        people.outbox.drop(meId, message.id)
        messages = messages?.filter { it.id != message.id }
    }
    private fun send(item: Unsent) {
        if (uploads[item.key]?.isActive == true) return
        stalled.remove(item.key)
        uploads[item.key] = scope.launch { if (item.files.isEmpty()) deliver(item) else push(item) }
    }
    private fun failed(item: Unsent, error: WireError) {
        val kept = item.copy(refused = !error.offline && error.status != 409)
        resend[item.key] = { send(item.copy(refused = false)) }
        if (error.status == 0) stalled += item.key
        people.outbox.put(meId, kept)
        change(item.key) { it.copy(problem = error.message ?: tr("Нет связи", "No connection", "Байланыс жоқ"), sending = null, waiting = false) }
    }

    /** The same key on every try: the server never stores one message twice. */
    private suspend fun deliver(item: Unsent) {
        val request = body("action" to "send", "roomId" to room.id, "text" to item.words.ifEmpty { null }, "sticker" to item.sticker, "replyToId" to item.quote?.id)
        change(item.key) { it.copy(problem = null, waiting = false) }
        for (attempt in 0..PAUSES.size) {
            try {
                val answer = wire.post("/circle/act", request, item.key)
                settle(item.key, answer.optString("id"))
                return
            } catch (error: WireError) {
                if (!error.offline && error.status != 409 || attempt == PAUSES.size) { failed(item, error); return }
                change(item.key) { it.copy(waiting = true) }
                delay(PAUSES[attempt])
            }
        }
    }

    private suspend fun settle(localId: String, realId: String) {
        confirmed += localId
        resend.remove(localId); stalled.remove(localId); begun.remove(localId)
        people.outbox.drop(meId, localId)
        messages = messages?.let { settleMessages(it, localId, realId) }
        refresh()
    }

    private suspend fun push(first: Unsent) {
        var item = first
        change(item.key) { it.copy(problem = null, sending = 0f, sendingFile = item.sent) }
        try {
            while (item.sent < item.files.size) {
                val index = item.sent
                change(item.key) { it.copy(sending = 0f, sendingFile = index) }
                val id = upload(wire, item.files[index], body("roomId" to room.id)) { ratio, waiting -> change(item.key) { it.copy(sending = ratio, waiting = waiting) } }
                val done = patiently({ change(item.key) { it.copy(waiting = true) } }) {
                    wire.post("/circle/upload", body("op" to "finish", "id" to id, "body" to if (index == 0) item.text else "", "messageId" to item.messageId.ifEmpty { null }, "replyToId" to item.quote?.id))
                }
                item = item.copy(sent = index + 1, messageId = done.optString("messageId"))
                people.outbox.put(meId, item)
                // The message is on the server with its first file. Until all the files are there, the row with the progress is shown and not both.
                begun[item.key] = item.messageId
                messages = messages?.filter { it.local || it.id != item.messageId }
            }
            settle(item.key, item.messageId)
        } catch (error: WireError) { failed(item, error) }
    }

    private fun run(request: Map<String, Any?>, lost: () -> Unit = {}, done: (JSONObject) -> Unit = {}) = scope.launch {
        try { done(wire.post("/circle/act", body(*request.map { it.key to it.value }.toTypedArray()))); refresh() }
        catch (error: WireError) { people.context.toast(error.message.orEmpty()); lost(); refresh() }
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

private const val ROOMS = "rooms"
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
    if (!file.file.isFile) throw WireError(400, tr("Файла больше нет в телефоне. Приложите его заново", "The file is no longer on this phone. Attach it again", "Файл телефонда жоқ. Оны қайта тіркеңіз"))
    if (size <= 0) throw WireError(400, tr("Файл пустой", "The file is empty", "Файл бос"))
    if (size > 200L * 1024 * 1024) throw WireError(413, tr("Файл больше 200 МБ", "The file exceeds 200 MB", "Файл 200 МБ-тан үлкен"))
    val begun = patiently({ onProgress(0f, true) }) { wire.post("/circle/upload", JSONObject(place.toString()).put("op", "start").put("name", file.name).put("mime", file.mime).put("size", size)) }
    val id = begun.optString("id")
    if (begun.optBoolean("flow")) {
        streamOut(size, have = { try { wire.post("/circle/upload", body("op" to "status", "id" to id)).optLong("received") } catch (error: WireError) { if (error.passing) null else throw error } },
            carry = { at, length, onBytes, left -> wire.piece("/circle/upload?id=$id&offset=$at", file.file, at, length, onBytes, left) }) { onProgress(it.part, it.waiting) }
        return id
    }
    // A server that is older than this app.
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
