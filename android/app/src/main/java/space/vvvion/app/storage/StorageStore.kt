package space.vvvion.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A file or a folder of one of the two disks. */
internal data class Stored(
    val id: String, val folder: Boolean, val name: String, val size: Long, val mime: String, val at: Long, val count: Int = 0, val link: String? = null,
    val place: String, /** Only in the results of a search: the folder it lies in. */ val parent: String? = null, val parentName: String? = null,
    /** The person sent it to the AI; the rest of the Disk was made by the AI. */ val sent: Boolean = false,
) {
    val url get() = if (place == "mega") "/api/mega/$id?view=1" else "/api/disk/$id"
    val small get() = if (place == "mega") "/api/mega/$id?small=1" else "/api/disk/$id?small=1"
    val file get() = ChatFile(id, name, kind(name, mime), size, url = url)
    val picture get() = file.picture && !name.endsWith(".svg", true)
    val sound get() = !folder && isSound(file)
    val zip get() = !folder && name.endsWith(".zip", true)
    /** "folder", "picture", "video", "sound", "archive" or "paper": what the filters and the colours of the bar know. */
    val sort get() = when { folder -> "folder"; file.picture -> "picture"; file.video -> "video"; sound -> "sound"; ARCHIVE.containsMatchIn(name) -> "archive"; else -> "paper" }
}
private val ARCHIVE = Regex("\\.(zip|rar|7z|gz|tar|xz)$", RegexOption.IGNORE_CASE)
/** Long work of the server with files: packing, unpacking, copying to the Megadisk. */
internal data class FileJob(val id: String, val kind: String, val place: String, val done: Long, val total: Long, val state: String, val error: String?) { val part get() = if (state == "done") 1f else if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f }
internal fun readJob(row: JSONObject) = FileJob(row.optString("id"), row.optString("kind"), row.optString("place"), row.optLong("done"), row.optLong("total"), row.optString("state"), row.text("error"))
/** A name for a new archive: of the only file, of the folder, or a plain one. */
internal fun packName(items: List<Stored>, folder: String?): String = (if (items.size == 1) items[0].let { if (it.folder) it.name else it.name.replace(Regex("\\.[^.]{1,5}$"), "") } else folder)?.ifBlank { null } ?: tr("Архив", "Archive", "Мұрағат")
/** A file saved without its type still opens by its name. */
internal fun kind(name: String, mime: String): String {
    if (mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/")) return mime
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) { "jpg", "jpeg" -> "image/jpeg"; "png", "webp", "gif", "avif", "heic", "bmp" -> "image/$ext"; "svg" -> "image/svg+xml"; "mp4", "m4v" -> "video/mp4"; "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; "mov" -> "video/quicktime"; "mp3" -> "audio/mpeg"; "m4a", "aac" -> "audio/mp4"; "ogg", "opus" -> "audio/ogg"; "wav", "flac" -> "audio/$ext"; else -> mime.ifEmpty { "application/octet-stream" } }
}
internal data class Shelf(
    val place: String, val used: Long, val quota: Long, val price: Int, val step: Long, val days: Int, val until: Long, val active: Boolean, val verified: Boolean, val ready: Boolean,
    val most: Long, val chunk: Int, val crumbs: List<Pair<String, String>>, val share: String?, val items: List<Stored>, /** The server takes a file without stops. */ val flow: Boolean = false,
)
internal fun readStored(row: JSONObject, place: String) = Stored(row.optString("id"), row.optBoolean("folder"), row.optString("name"), row.optLong("size"), row.optString("mime"), serverTime(row.optString("at")), row.optInt("count"), row.text("link"), row.optString("place").ifEmpty { place }, row.text("parent"), row.text("parentName"), row.optBoolean("sent"))
internal fun readShelfOf(row: JSONObject): Shelf { val place = row.optString("place"); return Shelf(place, row.optLong("used"), row.optLong("quota"), row.optInt("price"), row.optLong("step"), row.optInt("days", 30), serverTime(row.optString("until")), row.optBoolean("active"), row.optBoolean("verified", true), row.optBoolean("ready", true),
    row.optLong("uploadMax"), row.optInt("chunk", 1536 * 1024).coerceIn(64 * 1024, 4 * 1024 * 1024), row.optJSONArray("crumbs").each { it.optString("id") to it.optString("name") }, row.text("share"), row.optJSONArray("items").each { readStored(it, place) }, row.optBoolean("flow")) }

/** How a folder is put in order. Folders always go first. */
internal fun inOrder(items: List<Stored>, by: String, filter: String): List<Stored> {
    val shown = when (filter) { "all" -> items; "sent" -> items.filter { it.folder || it.sent }; "made" -> items.filter { it.folder || !it.sent }; else -> items.filter { it.folder || it.sort == filter } }
    val rank: Comparator<Stored> = when (by) {
        "name" -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        "size" -> compareByDescending<Stored> { it.size }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        "kind" -> compareBy<Stored> { it.sort }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        else -> compareByDescending { it.at }
    }
    return shown.filter { it.folder }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) + shown.filter { !it.folder }.sortedWith(rank)
}
/** "photo.jpg" in a folder that has one becomes "photo (2).jpg". */
internal fun freeName(name: String, taken: Set<String>): String {
    if (name !in taken) return name
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    var n = 2
    while (name.substring(0, dot) + " ($n)" + name.substring(dot) in taken) n++
    return name.substring(0, dot) + " ($n)" + name.substring(dot)
}

/** A file on its way. [part]: how much of it is on the server. */
internal data class Sending(val id: String, val picked: Picked, val name: String, val place: String, val folder: String?, val part: Float = 0f, val waiting: Boolean = false, val problem: String? = null, val done: Boolean = false, /** Bytes a second. */ val speed: Long = 0, /** Its turn has come. */ val going: Boolean = false)

/** The Disk and the Megadisk: folders are remembered, so a step back shows them at once and reads them again behind. */
internal class StorageStore(val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("nativeChats", Context.MODE_PRIVATE)
    var place by mutableStateOf(prefs.getString("storagePlace", "disk") ?: "disk"); private set
    /** The way from the top to the open folder, for each disk. */
    private val trails = mutableStateMapOf<String, List<Pair<String, String>>>()
    val trail get() = trails[place].orEmpty()
    val folder get() = trail.lastOrNull()?.first
    private val shelves = mutableStateMapOf<String, Shelf>()
    private fun key(at: String = place, inside: String? = trails[at].orEmpty().lastOrNull()?.first) = "$at/${inside.orEmpty()}"
    val shelf get() = shelves[key()]
    fun kept(at: String, inside: String?) = shelves[key(at, inside)]
    var problem by mutableStateOf<String?>(null); private set
    /** The server is older than this app: the page of the site shows the disk. */
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var reading by mutableStateOf(false); private set
    var order by mutableStateOf(prefs.getString("storageOrder", "new") ?: "new"); private set
    var tiles by mutableStateOf(prefs.getBoolean("storageTiles", false)); private set
    var filter by mutableStateOf("all")
    var chosen by mutableStateOf<Set<String>>(emptySet())
    var query by mutableStateOf("")
    var found by mutableStateOf<List<Stored>?>(null); private set
    val sending = mutableStateListOf<Sending>()

    fun arrange(by: String) { order = by; prefs.edit().putString("storageOrder", by).apply() }
    fun lay(on: Boolean) { tiles = on; prefs.edit().putBoolean("storageTiles", on).apply() }
    fun turn(to: String) { if (to == place) return; place = to; prefs.edit().putString("storagePlace", to).apply(); chosen = emptySet(); filter = "all"; refresh() }
    fun enter(item: Stored) = go(trail + (item.id to item.name))
    /** Up to one of the folders on the way; -1 is the top. */
    fun climb(at: Int) = go(trail.take(at + 1))
    private fun go(way: List<Pair<String, String>>) { trails[place] = way; chosen = emptySet(); filter = "all"; refresh() }
    /** Opens the place of a found file. */
    fun reveal(item: Stored) { place = item.place; query = ""; found = null; go(listOfNotNull(item.parent?.let { it to item.parentName.orEmpty() }) + listOfNotNull(if (item.folder) item.id to item.name else null)) }
    /** False: there is nowhere to go back to. */
    fun back(): Boolean = when {
        chosen.isNotEmpty() -> { chosen = emptySet(); true }
        query.isNotEmpty() -> { query = ""; found = null; true }
        trail.isNotEmpty() -> { climb(trail.size - 2); true }
        else -> false
    }

    private var asking: Job? = null
    fun refresh() { asking?.cancel(); asking = scope.launch { load() } }
    suspend fun load(at: String = place, inside: String? = trails[at].orEmpty().lastOrNull()?.first) {
        reading = true
        try {
            val row = wire.get("/storage?place=$at" + if (inside == null) "" else "&folder=" + escape(inside))
            val fresh = readShelfOf(row)
            shelves[key(at, inside)] = fresh
            if (inside != null && trails[at].orEmpty().lastOrNull()?.first == inside && fresh.crumbs.lastOrNull()?.first == inside) trails[at] = fresh.crumbs
            problem = null; missing = false
        } catch (error: WireError) {
            // Someone removed this folder: its parent is shown.
            if (error.status == 404 && inside != null) { shelves.remove(key(at, inside)); if (trails[at].orEmpty().lastOrNull()?.first == inside) { trails[at] = emptyList(); load(at, null) } }
            else if (error.status == 404) missing = true
            else problem = error.message
        } finally { reading = false }
    }
    /** How much is taken and how much there is, on both disks together. */
    val space: Pair<Long, Long>? get() = listOfNotNull(kept("disk", null), kept("mega", null)?.takeIf { it.active }).takeIf { it.isNotEmpty() }?.let { all -> all.sumOf { it.used } to all.sumOf { it.quota } }
    private var measured = 0L
    /** For the cards of other screens; the open folder is not touched. */
    fun measure() { if (System.currentTimeMillis() - measured < 60_000) return; measured = System.currentTimeMillis(); scope.launch { for (at in listOf("disk", "mega")) try { shelves[key(at, null)] = readShelfOf(wire.get("/storage?place=$at")) } catch (_: WireError) { } } }
    private var searching: Job? = null
    fun search(text: String) {
        query = text.take(80)
        searching?.cancel()
        if (query.trim().length < 2) { found = null; return }
        searching = scope.launch { delay(260); try { found = wire.get("/storage?place=find&q=" + escape(query.trim())).optJSONArray("items").each { readStored(it, "disk") } } catch (error: WireError) { context.toast(error.message.orEmpty()) } }
    }

    // ---------- changes ----------

    private suspend fun ask(action: String, vararg more: Pair<String, Any?>) = wire.post("/storage", body("action" to action, *more))
    /** One change at a time; both lists it could touch are read again. */
    private fun change(done: (JSONObject) -> Unit = {}, step: suspend () -> JSONObject) { if (busy) return; busy = true; scope.launch {
        try { val row = step(); Buzz.tap(context); done(row) } catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()) } finally { busy = false }
        load()
        if (query.isNotEmpty()) search(query)
    } }
    /** The screen does not wait for the server; a refusal brings the list back. */
    private fun edit(at: String, work: (Shelf) -> Shelf) { for ((id, one) in shelves.toMap()) if (one.place == at) shelves[id] = work(one) }
    fun create(name: String) { val at = place; change { ask("$at-folder", "name" to name.trim(), "folder" to folder) } }
    fun rename(item: Stored, name: String) { edit(item.place) { shelf -> shelf.copy(items = shelf.items.map { if (it.id == item.id) it.copy(name = name.trim()) else it }) }; change { ask("${item.place}-rename", "id" to item.id, "name" to name.trim(), "isFolder" to item.folder) } }
    fun move(items: List<Stored>, to: String?) { val at = items.firstOrNull()?.place ?: return; val ids = items.map { it.id }.toSet(); shelves.remove(key(at, to)); edit(at) { shelf -> shelf.copy(items = shelf.items.filter { it.id !in ids }) }; chosen = emptySet(); change({ context.toast(tr("Перемещено", "Moved", "Жылжытылды")) }) { ask("$at-move", "ids" to JSONArray(ids), "folder" to to) } }
    fun remove(items: List<Stored>) { val at = items.firstOrNull()?.place ?: return; val ids = items.map { it.id }.toSet(); val freed = items.sumOf { it.size }; edit(at) { shelf -> shelf.copy(used = (shelf.used - freed).coerceAtLeast(0), items = shelf.items.filter { it.id !in ids }) }; found = found?.filter { it.id !in ids }; chosen = emptySet(); change { ask("$at-delete", "ids" to JSONArray(ids)) } }
    suspend fun directions(at: String): List<Triple<String, String, Int>> = wire.get("/storage?place=$at&folders=1").optJSONArray("folders").each { Triple(it.optString("id"), it.optString("name"), it.optInt("depth")) }
    fun share(item: Stored?, done: (String) -> Unit) = change({ done(it.optString("url")) }) { if (item == null) ask("disk-share") else ask("mega-share", "id" to item.id) }
    fun unshare(item: Stored?, done: () -> Unit) = change({ done() }) { if (item == null) ask("disk-unshare") else ask("mega-unshare", "id" to item.id) }
    fun buy(at: String, done: () -> Unit) { val once = UUID.randomUUID().toString(); change({ Buzz.done(context); done() }) { ask("$at-buy", "once" to once) } }

    // ---------- archives ----------

    var job by mutableStateOf<FileJob?>(null); private set
    private var watching: Job? = null
    /** The server works by itself; the screen only asks how far it is, also after a lost connection. */
    private fun begin(action: String, vararg more: Pair<String, Any?>) {
        if (job?.state == "work") { context.toast(tr("Дождитесь конца прошлой работы", "Wait for the previous work to end", "Алдыңғы жұмыстың аяқталуын күтіңіз")); return }
        chosen = emptySet()
        watching?.cancel()
        watching = scope.launch {
            try {
                var now = readJob(ask(action, *more))
                job = now
                Buzz.tap(context)
                var lost = 0
                while (now.state == "work") {
                    delay(900)
                    try { now = readJob(ask("job", "id" to now.id)); job = now; lost = 0 } catch (error: WireError) { if (!error.offline || ++lost > 30) throw error; delay(2_000) }
                }
                if (now.state == "done") Buzz.done(context) else Buzz.fail(context)
                shelves.keys.filter { it.startsWith(now.place + "/") && it != key(now.place) }.forEach(shelves::remove)
                load(now.place)
                if (now.state == "done") { delay(1_600); job = null }
            } catch (error: WireError) { job = null; Buzz.fail(context); context.toast(error.message.orEmpty()) }
        }
    }
    fun pack(items: List<Stored>, name: String) { val at = items.firstOrNull()?.place ?: return; begin("$at-pack", "ids" to JSONArray(items.map { it.id }), "name" to name, "folder" to if (found == null) folder else items[0].parent) }
    fun unpack(item: Stored) = begin("${item.place}-unpack", "id" to item.id, "folder" to if (found == null) folder else item.parent)
    fun toMega(items: List<Stored>) = begin("disk-to-mega", "ids" to JSONArray(items.map { it.id }))
    fun leaveJob() { val now = job ?: return; if (now.state == "work") scope.launch { try { ask("job-stop", "id" to now.id) } catch (_: WireError) { } } else job = null }

    // ---------- sending files ----------

    private val line = Semaphore(3)
    private val jobs = HashMap<String, Job>()
    /** The person's own files live on the Megadisk; the Disk is filled by the work with the AI. */
    fun send(uris: List<Uri>) { scope.launch {
        val at = "mega"; val inside = trails[at].orEmpty().lastOrNull()?.first
        for (uri in uris) {
            val file = ChatFiles.take(context, uri) ?: run { context.toast(tr("Файл не открывается", "Could not open the file", "Файл ашылмайды")); null } ?: continue
            val taken = shelves[key(at, inside)]?.items.orEmpty().map { it.name }.toSet() + sending.filter { it.place == at && it.folder == inside }.map { it.name }
            start(Sending(UUID.randomUUID().toString(), file, freeName(file.name.replace(Regex("[/\\\\\\u0000-\\u001f]"), " ").trim().ifEmpty { "file" }.let { if (it.length > 75) it.take(60) + it.takeLast(12) else it }, taken), at, inside))
        }
    } }
    private fun start(one: Sending) {
        val at = sending.indexOfFirst { it.id == one.id }
        if (at < 0) sending.add(one) else sending[at] = one
        jobs[one.id] = scope.launch { line.withPermit { carry(one) } }
    }
    fun again(one: Sending) = start(one.copy(problem = null, waiting = false))
    fun stop(one: Sending) {
        jobs.remove(one.id)?.cancel()
        sending.removeAll { it.id == one.id }
        one.picked.file.delete()
        scope.launch { try { ask("mega-cancel", "id" to one.id) } catch (_: WireError) { } }
    }
    private fun note(id: String, work: (Sending) -> Sending) { val at = sending.indexOfFirst { it.id == id }; if (at >= 0) sending[at] = work(sending[at]) }
    /** What the server said no to is not asked twice; a lost connection is waited for. */
    private suspend fun <T> steady(id: String, step: suspend () -> T): T = patiently({ note(id) { it.copy(waiting = true) } }, step).also { note(id) { if (it.waiting) it.copy(waiting = false) else it } }
    private suspend fun carry(one: Sending) {
        try {
            val size = one.picked.size
            val chunk = shelves[key("mega", one.folder)]?.chunk ?: (1536 * 1024)
            note(one.id) { it.copy(going = true) }
            var at = steady(one.id) { ask("mega-begin", "id" to one.id, "name" to one.name, "folder" to one.folder, "mime" to one.picked.mime, "size" to size) }.optLong("received")
            if (shelves.values.none { it.place == "mega" }) load("mega", null)
            if (shelves.values.any { it.place == "mega" && it.flow }) {
                streamOut(size, at, have = { try { ask("mega-status", "id" to one.id).optLong("received") } catch (error: WireError) { if (error.passing) null else throw error } },
                    carry = { from, length, onBytes, left -> wire.piece("/storage/upload?place=mega&flow=1&id=${one.id}&offset=$from", one.picked.file, from, length, onBytes, left) }) { now -> note(one.id) { it.copy(part = now.part, waiting = now.waiting, speed = now.speed) } }
            } else withContext(Dispatchers.IO) { java.io.RandomAccessFile(one.picked.file, "r") }.use { source ->
                while (at < size) {
                    val piece = withContext(Dispatchers.IO) { ByteArray(minOf(chunk.toLong(), size - at).toInt()).also { source.seek(at); source.readFully(it) } }
                    val from = at
                    // After a break the server knows better how much of the file it has.
                    at = steady(one.id) {
                        try { wire.send("/storage/upload?place=mega&id=${one.id}&offset=$from", piece, "application/octet-stream"); from + piece.size }
                        catch (error: WireError) { val has = if (error.offline) -1L else ask("mega-status", "id" to one.id).optLong("received"); if (has > from) has else throw error }
                    }
                    note(one.id) { it.copy(part = (at.toFloat() / size).coerceIn(0f, 1f)) }
                }
            }
            steady(one.id) { ask("mega-finish", "id" to one.id) }
            note(one.id) { it.copy(part = 1f, done = true) }
            Buzz.done(context)
            one.picked.file.delete()
            load(one.place, one.folder)
            scope.launch { delay(900); sending.removeAll { it.id == one.id } }
        } catch (stopped: CancellationException) { throw stopped }
        catch (error: WireError) { Buzz.fail(context); note(one.id) { it.copy(problem = error.message.orEmpty(), waiting = false, going = false) } }
        catch (_: java.io.IOException) { note(one.id) { it.copy(problem = tr("Файл не читается", "The file cannot be read", "Файл оқылмайды")) } }
    }
}
