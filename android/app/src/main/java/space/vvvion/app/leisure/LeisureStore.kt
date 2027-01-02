package space.vvvion.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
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
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

internal data class ShelfBook(val id: String, val title: String, val author: String, val format: String, val file: String, val words: Int, val chapters: Int, val chapter: Int, val ratio: Float, val owner: String, val mine: Boolean, val own: Boolean, val cover: String?) {
    val part get() = if (chapters > 0) ((chapter + ratio) / chapters).coerceIn(0f, 1f) else 0f
    val started get() = chapter > 0 || ratio > .01f
    /** A calm pace, 180 words a minute. */
    val minutes get() = if (words > 40) maxOf(1, Math.round(words * (1 - part) / 180)) else 0
}
internal data class ShowVideo(val id: String, val provider: String, val title: String, val thumb: String, val embed: String, val at: String)
internal data class PodcastShow(val id: String, val title: String, val author: String, val image: String, val episodes: Int)
internal data class Episode(val id: String, val show: String, val image: String, val title: String, val seconds: Int, val at: Long, val notes: String, val chapters: List<Pair<Int, String>>, val digest: String) { val song get() = Song("/api/podcast/$id", "$SITE/api/podcast/$id", title, show, "", if (image.isEmpty()) "" else through(image)) }
internal data class FoundShow(val feed: String, val title: String, val author: String, val image: String)
internal data class LibraryFace(val key: String, val name: String, val count: Int, val image: String, val about: String)
internal data class LibraryDisc(val key: String, val name: String, val artist: String, val song: Song)
internal data class LibraryMix(val id: String, val name: String, val count: Int)
internal data class CatalogList(val id: String, val name: String, val about: String, val cover: String, val count: Int)
internal class MusicShelf(val total: Int, val left: Int, val faces: List<LibraryFace>, val discs: List<LibraryDisc>, val mixes: List<LibraryMix>, val lists: List<CatalogList>, val fresh: List<Song>)

internal fun readBook(row: JSONObject): ShelfBook? = row.text("id")?.let { ShelfBook(it, row.optString("title"), row.optString("author"), row.optString("format"), row.optString("file"), row.optInt("words"), row.optInt("chapters"), row.optInt("chapter"), row.optDouble("ratio", 0.0).toFloat().coerceIn(0f, 1f), row.text("owner").orEmpty(), row.optBoolean("mine"), row.optBoolean("own"), row.text("cover")) }
internal fun readVideo(row: JSONObject): ShowVideo? = row.text("id")?.let { ShowVideo(it, row.optString("provider"), row.optString("title"), row.text("thumb").orEmpty(), row.optString("embedUrl"), row.optString("createdAt")) }
internal fun readEpisode(row: JSONObject): Episode? = row.text("id")?.let { Episode(it, row.optString("podcast"), row.text("image").orEmpty(), row.optString("title"), row.optInt("seconds"), row.opt("at").let { at -> (at as? Number)?.toLong() ?: serverTime(at?.toString().orEmpty()) }, row.text("notes").orEmpty(), row.optJSONArray("chapters").each { one -> one.optInt("at") to one.optString("title") }, row.text("digest").orEmpty()) }
internal fun readSongs(all: JSONArray?): List<Song> = all.each { row -> row.text("src")?.let { Song(it, if (it.startsWith("/")) SITE + it else it, row.optString("title").ifEmpty { row.optString("file") }, row.optString("artist"), row.text("album").orEmpty(), row.text("art").orEmpty(), row.text("spare").orEmpty(), row.optInt("year"), row.optInt("seconds")) } }.distinctBy { it.id }
/** A song of the chart. [move]: how far it went up since the week before; null: new here. */
internal data class ChartSong(val song: Song, val plays: Int, val move: Int?)
internal data class MusicChart(val week: List<ChartSong>, val all: List<ChartSong>)
internal fun readChart(row: JSONObject): MusicChart {
    fun part(name: String) = row.optJSONArray(name).each { one -> one.text("src")?.let { ChartSong(Song(it, SITE + it, one.optString("title").ifEmpty { one.optString("file") }, one.optString("artist"), ""), one.optInt("plays"), if (one.isNull("move")) null else one.optInt("move")) } }
    return MusicChart(part("week"), part("all"))
}
internal data class OnlineAlbum(val id: String, val name: String, val artist: String, val image: String)
internal data class OnlineShelf(val chart: List<Song>, val fresh: List<OnlineAlbum>)
internal data class OnlineFound(val songs: List<Song>, /** A name and a picture. */ val artists: List<Pair<String, String>>)
internal fun readOnline(row: JSONObject): OnlineShelf? = if (!row.optBoolean("on")) null else OnlineShelf(readSongs(row.optJSONArray("chart")), row.optJSONArray("fresh").each { one -> one.text("id")?.let { OnlineAlbum(it, one.optString("name"), one.optString("artist"), one.text("image").orEmpty()) } })
internal fun readOnlineFound(row: JSONObject) = OnlineFound(readSongs(row.optJSONArray("songs")), row.optJSONArray("artists").each { one -> one.text("name")?.let { it to one.text("image").orEmpty() } })
/** 42, 1,2 тыс., 3,4 млн. */
internal fun countText(n: Int): String {
    fun short(x: Double) = String.format(java.util.Locale.getDefault(), if (x < 10) "%.1f" else "%.0f", x).removeSuffix(",0").removeSuffix(".0")
    return if (n < 1_000) "$n" else if (n < 1_000_000) short(n / 1_000.0) + tr(" тыс.", "K", " мың") else short(n / 1_000_000.0) + tr(" млн", "M", " млн")
}
internal fun readMusicShelf(row: JSONObject) = MusicShelf(row.optInt("total"), row.optInt("left"),
    row.optJSONArray("artists").each { one -> LibraryFace(one.optString("key"), one.optString("name"), one.optInt("count"), one.text("image").orEmpty(), one.text("about") ?: one.optJSONArray("genres").let { all -> (0 until (all?.length() ?: 0)).joinToString(", ") { at -> all!!.optString(at) } }) },
    row.optJSONArray("albums").each { one -> one.text("src")?.let { src -> LibraryDisc(one.optString("key"), one.optString("name"), one.optString("artist"), Song(src, SITE + src, one.optString("name"), one.optString("artist"), one.optString("name"))) } },
    row.optJSONArray("mixes").each { one -> LibraryMix(one.optString("id"), one.optString("name"), one.optInt("count")) },
    row.optJSONArray("lists").each { one -> CatalogList(one.optString("id"), one.optString("name"), one.text("about").orEmpty(), one.text("cover").orEmpty(), one.optInt("count")) }, readSongs(row.optJSONArray("fresh")))

/** The pictures of strangers go through the site, so that nobody else learns who looks. */
internal fun through(address: String) = if (address.startsWith("http")) "/api/link-preview?image=" + escape(address) else address

/** The site knows the quiz by another name. */
internal fun siteGame(id: String) = if (id == "quiz") "trivia" else id

internal const val LEISURE = "/leisure"

/** "Досуг": the reading room, the films, the audio and the games. */
internal class LeisureStore(val scope: CoroutineScope, val wire: ChatWire, val context: Context) {
    private val prefs = context.getSharedPreferences("leisure", Context.MODE_PRIVATE)
    private var at by mutableStateOf(prefs.getString("room", "read") ?: "read")
    var room: String
        get() = at
        set(value) { at = value; prefs.edit().putString("room", value).apply() }
    /** A server without these answers: the page of the site shows them. */
    var missing by mutableStateOf(onSite); private set
    companion object { /** Set by the checks that need a section drawn by the page of the site. */ @JvmField var onSite = false }
    val games = GamesStore(this)

    suspend fun ask(what: String): JSONObject = try { wire.get("$LEISURE?what=$what") } catch (error: WireError) { if (error.status == 404) missing = true; throw error }
    suspend fun tell(action: String, vararg more: Pair<String, Any?>): JSONObject = wire.post(LEISURE, body("action" to action, *more))
    fun run(done: () -> Unit = {}, work: suspend () -> Unit) { scope.launch { try { work() } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { done() } } }

    // ---------- books ----------

    var books by mutableStateOf<List<ShelfBook>?>(null); private set
    var booksAdmin by mutableStateOf(false); private set
    var booksTrouble by mutableStateOf<String?>(null); private set
    var reading by mutableStateOf<ShelfBook?>(null)
    /** A book to open as soon as the shelf is known: a link brought here. */
    var wantedBook: String? = null
    /** What is going to the shelf now and how much of it has gone. */
    var sending by mutableStateOf<Pair<String, Float>?>(null); private set

    suspend fun loadBooks() {
        try {
            val row = ask("books")
            booksAdmin = row.optBoolean("admin")
            val known = row.optJSONArray("books").each(::readBook).map { book -> kept(book.id)?.let { (chapter, ratio) -> book.copy(chapter = chapter, ratio = ratio) } ?: book }
            books = known; booksTrouble = null
            wantedBook?.let { id -> wantedBook = null; known.firstOrNull { it.id == id }?.let(::read) ?: context.toast(tr("Книга не найдена", "The book is not found", "Кітап табылмады")) }
            for (book in known) if (kept(book.id) != null) send(book.id, book.chapter, book.ratio)
        } catch (error: WireError) { booksTrouble = error.message }
    }
    fun canDrop(book: ShelfBook) = booksAdmin || book.own
    /** A place that has not reached the server yet. */
    private fun kept(id: String): Pair<Int, Float>? = prefs.getString("place:$id", null)?.split('|')?.let { (it.getOrNull(0)?.toIntOrNull() ?: return null) to (it.getOrNull(1)?.toFloatOrNull() ?: return null) }
    private var saving: Job? = null
    fun place(id: String, chapter: Int, ratio: Float) {
        books = books?.map { if (it.id == id) it.copy(chapter = chapter, ratio = ratio) else it }
        prefs.edit().putString("place:$id", "$chapter|$ratio").apply()
        saving?.cancel()
        saving = scope.launch { delay(1_200); send(id, chapter, ratio) }
    }
    private suspend fun send(id: String, chapter: Int, ratio: Float) { try { tell("book-place", "id" to id, "chapter" to chapter, "ratio" to ratio.toDouble()); if (prefs.getString("place:$id", null) == "$chapter|$ratio") prefs.edit().remove("place:$id").apply() } catch (_: WireError) { } }
    private fun home() = File(context.cacheDir, "books").apply { mkdirs() }
    /** The file stays on the phone, so the book opens at once the next time and without a network too. */
    suspend fun file(book: ShelfBook): File {
        val file = File(home(), book.id.filter { it.isLetterOrDigit() || it == '-' })
        if (file.length() > 0) { file.setLastModified(System.currentTimeMillis()); return file }
        val part = File(home(), file.name + ".part")
        try { wire.fetch("$SITE/api/books/${book.id}", part); if (!part.renameTo(file)) throw WireError(0, tr("Нет места на телефоне", "No space on the phone", "Телефонда орын жоқ")) } finally { part.delete() }
        withContext(Dispatchers.IO) { home().listFiles()?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { it.delete() } }
        return file
    }
    /** A PDF opens in the viewer of the app, everything else in the reader. */
    fun read(book: ShelfBook) {
        if (book.format != "pdf") { reading = book; return }
        if (sending != null) return
        run { opening = book.id; try { Viewer.open(context, book.title.take(80) + ".pdf", listOf("book.pdf" to file(book)), "book.pdf"); tell("book-place", "id" to book.id, "chapter" to 0, "ratio" to 0) } finally { opening = "" } }
    }
    var opening by mutableStateOf(""); private set
    fun share(book: ShelfBook) = run { ChatFiles.shareText(context, book.title + "\n$SITE/b/" + tell("book-share", "id" to book.id).optString("token")) }
    fun drop(book: ShelfBook) = run { tell("book-drop", "id" to book.id); books = books?.filter { it.id != book.id }; File(home(), book.id).delete(); context.toast(tr("Книга убрана с полки", "Book removed from the shelf", "Кітап сөреден алынды")) }
    fun put(uris: List<Uri>) { if (sending != null) return; run({ sending = null }) {
        var saved = 0
        for (uri in uris.take(10)) {
            val picked = ChatFiles.take(context, uri) ?: throw WireError(0, tr("Файл не прочитался", "The file could not be read", "Файл оқылмады"))
            try {
                sending = picked.name to 0f
                val book = withContext(Dispatchers.IO) { try { BookText.open(picked.file, picked.name) } catch (error: IOException) { throw WireError(400, "${picked.name}: ${error.message}") } }
                val cover = withContext(Dispatchers.IO) { cover(book, picked.file) }
                val size = picked.file.length()
                val id = tell("book-part", "op" to "start", "name" to picked.name, "size" to size).optString("id")
                try {
                    withContext(Dispatchers.IO) { picked.file.inputStream().buffered().use { input ->
                        val piece = ByteArray(1_200_000); var index = 0; var gone = 0L
                        while (true) {
                            var got = 0
                            while (got < piece.size) { val more = input.read(piece, got, piece.size - got); if (more < 0) break; got += more }
                            if (got == 0) break
                            tell("book-part", "op" to "chunk", "id" to id, "index" to index++, "data" to android.util.Base64.encodeToString(piece, 0, got, android.util.Base64.NO_WRAP))
                            gone += got; sending = picked.name to gone.toFloat() / size
                        }
                    } }
                    tell("book-part", "op" to "finish", "id" to id, "name" to picked.name, "title" to book.title, "author" to book.author, "language" to book.language, "format" to book.format, "cover" to cover, "words" to book.words, "chapters" to book.chapters.size)
                } catch (error: WireError) { scope.launch { try { tell("book-part", "op" to "cancel", "id" to id) } catch (_: WireError) { } }; throw error }
                saved++
            } finally { picked.file.delete() }
        }
        loadBooks()
        if (saved > 0) context.toast(if (saved == 1) tr("Книга на общей полке", "Book added to the shared shelf", "Кітап ортақ сөреге қосылды") else tr("На общей полке новых книг: $saved", "New books on the shared shelf: $saved", "Ортақ сөредегі жаңа кітап: $saved"))
    } }
    /** The cover of the book, or the first page of a PDF, no bigger than a card needs. */
    private fun cover(book: OpenBook, file: File): String {
        val picture = try {
            if (book.format == "pdf") ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { android.graphics.pdf.PdfRenderer(it).use { pages -> pages.openPage(0).use { page -> Bitmap.createBitmap(480, (480f * page.height / page.width).toInt().coerceIn(1, 900), Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE); page.render(this, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } } }
            else book.cover?.let { shrink(it, 480) }
        } catch (_: IOException) { null } catch (_: RuntimeException) { null } ?: return ""
        for (quality in listOf(84, 70, 50)) { val out = ByteArrayOutputStream(); picture.compress(Bitmap.CompressFormat.JPEG, quality, out); if (out.size() < 330_000) return "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP) }
        return ""
    }

    // ---------- films ----------

    var videos by mutableStateOf<List<ShowVideo>?>(null); private set
    var videosAdmin by mutableStateOf(false); private set
    var videosMore by mutableStateOf(false); private set
    var videosTrouble by mutableStateOf<String?>(null); private set
    var watching by mutableStateOf<ShowVideo?>(null)
    suspend fun loadVideos(more: Boolean = false) {
        val last = videos?.lastOrNull().takeIf { more }
        try {
            val row = ask("screen" + if (last == null) "" else "&before=${last.id}&at=${escape(last.at)}")
            val next = row.optJSONArray("videos").each(::readVideo)
            videosAdmin = row.optBoolean("admin"); videosMore = row.optBoolean("more"); videosTrouble = null
            videos = if (last == null) next else (videos.orEmpty() + next).distinctBy { it.id }
        } catch (error: WireError) { if (more) context.toast(error.message.orEmpty()) else videosTrouble = error.message }
    }
    fun addVideo(address: String, done: (Boolean) -> Unit) { scope.launch { try { readVideo(tell("video-add", "url" to address.trim()).getJSONObject("video"))?.let { new -> videos = listOf(new) + videos.orEmpty().filter { it.id != new.id } }; done(true) } catch (error: WireError) { context.toast(error.message.orEmpty()); done(false) } catch (_: org.json.JSONException) { loadVideos(); done(true) } } }
    fun dropVideo(video: ShowVideo) = run { tell("video-drop", "id" to video.id); videos = videos?.filter { it.id != video.id } }

    // ---------- sound ----------

    /** The part of the sound on the screen; it stays while the app lives. */
    var sound by mutableStateOf("all")
    var shows by mutableStateOf<List<PodcastShow>>(emptyList()); private set
    var episodes by mutableStateOf<List<Episode>?>(null); private set
    var soundTrouble by mutableStateOf<String?>(null); private set
    /** The music VVVion offers to everybody, and the person's own one from the disks. */
    var catalog by mutableStateOf<MusicShelf?>(null); private set
    var mine by mutableStateOf<MusicShelf?>(null); private set
    var chart by mutableStateOf<MusicChart?>(null); private set
    var left by mutableStateOf(0); private set
    /** The big catalogue of the person who has connected it; for everybody else it is null. */
    var online by mutableStateOf<OnlineShelf?>(null); private set
    /** One search for uploaded songs and the connected catalogue. A site of an earlier version knows only the two apart. */
    suspend fun findMusic(text: String): OnlineFound = try { readOnlineFound(wire.get("/music?what=find&q=" + escape(text))) } catch (error: WireError) { if (online == null || error.offline) throw error; readOnlineFound(wire.get("/music?what=online-find&q=" + escape(text))) }
    suspend fun onlineSongs(pick: String): List<Song> = readSongs(wire.get("/music?what=online-songs&pick=" + escape(pick)).optJSONArray("songs"))
    private var scanning: Job? = null
    private fun takeShows(row: JSONObject) {
        shows = row.optJSONArray("podcasts").each { one -> PodcastShow(one.optString("id"), one.optString("title"), one.optString("author"), one.text("image").orEmpty(), one.optInt("episodes")) }
        episodes = row.optJSONArray("episodes").each(::readEpisode).distinctBy { it.id }
    }
    suspend fun loadSound() {
        try { takeShows(ask("podcasts")); soundTrouble = null } catch (error: WireError) { soundTrouble = error.message }
        try { online = readOnline(wire.get("/music?what=online")) } catch (error: WireError) { if (!error.offline) online = null }
        try { catalog = readMusicShelf(wire.get("/music?what=catalog")) } catch (_: WireError) { }
        try { chart = readChart(wire.get("/music?what=charts")) } catch (_: WireError) { }
        try { mine = readMusicShelf(wire.get("/music?what=library")); scan() } catch (_: WireError) { }
    }
    /** The server reads a few files at a time; the shelf shows what is ready. */
    private fun scan() {
        if (scanning?.isActive == true) return
        left = mine?.left ?: 0
        if (left == 0) return
        scanning = scope.launch { try {
            repeat(400) { step ->
                left = wire.post("/music", body("action" to "scan")).optInt("left")
                if (step % 3 == 2 || left == 0) mine = readMusicShelf(wire.get("/music?what=library"))
                if (left == 0) return@launch
                delay(400)
            }
        } catch (_: WireError) { left = 0 } }
    }
    /** [pick]: "artist=…", "album=…", "mix=…", "list=…" or nothing for everything. */
    suspend fun songs(own: Boolean, pick: String = ""): List<Song> = readSongs(wire.get("/music?what=" + (if (own) "songs" else "tracks") + if (pick.isEmpty()) "" else "&$pick").optJSONArray("songs"))
    suspend fun findShows(words: String): List<FoundShow> = ask("find&q=" + escape(words)).optJSONArray("found").each { FoundShow(it.optString("feed"), it.optString("title"), it.optString("author"), it.text("image").orEmpty()) }.distinctBy { it.feed }
    suspend fun episodesOf(show: PodcastShow): List<Episode> = ask("episodes&id=" + escape(show.id)).optJSONArray("episodes").each(::readEpisode).distinctBy { it.id }
    suspend fun follow(feed: String) = takeShows(tell("podcast-add", "feed" to feed))
    suspend fun unfollow(show: PodcastShow) = takeShows(tell("podcast-drop", "id" to show.id))
    suspend fun digest(episode: Episode): String { val text = tell("digest", "id" to episode.id, "lang" to chatLang()).optString("text"); episodes = episodes?.map { if (it.id == episode.id) it.copy(digest = text) else it }; return text }

    /** Another account: nothing of the previous one stays. */
    fun forget() { scanning?.cancel(); books = null; videos = null; episodes = null; shows = emptyList(); mine = null; catalog = null; online = null; chart = null; reading = null; games.forget(); missing = false; home().deleteRecursively(); prefs.edit().clear().apply() }
}
internal fun shrink(bytes: ByteArray, wide: Int): Bitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    if (size.outWidth <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(maxOf(1, size.outWidth / wide)) }
    val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    return if (raw.width <= wide) raw else Bitmap.createScaledBitmap(raw, wide, maxOf(1, raw.height * wide / raw.width), true)
}

// ---------- games ----------

internal data class DayQuest(val id: String, val now: Int, val goal: Int, val pay: Int, val done: Boolean)
internal data class Leader(val place: Int, val id: String, val name: String, val image: String?, val score: Int, val me: Boolean)
internal data class Streak(val days: Int, val freezes: Int, val doneToday: Boolean)
internal class Arena(val game: String, val endsAt: Long, val tries: Int, val best: Int?, val points: Int, val streak: Streak, val quests: List<DayQuest>, val today: List<Leader>, val week: List<Leader>, val weekEnds: Long, val prize: Pair<Int, Int>?)
internal data class RunReward(val kind: String, val amount: Int)
internal class RunEnd(val score: Int, val points: Int?, val best: Boolean, val rewards: List<RunReward>, val capped: Boolean, val place: Int?)
internal data class StallPurse(val today: Int, val cap: Int, val balance: Long)

private fun JSONObject.time(key: String): Long = opt(key).let { (it as? Number)?.toLong() ?: serverTime(it?.toString().orEmpty()) }
private fun JSONArray?.leaders() = each { Leader(it.optInt("place"), it.optString("id"), it.optString("name"), it.text("image"), it.optInt("score"), it.optBoolean("me")) }
internal fun readArena(row: JSONObject): Arena = Arena(row.optString("game"), row.time("endsAt"), row.optInt("triesLeft"), if (row.isNull("best")) null else row.optInt("best"), row.optInt("points"),
    row.optJSONObject("streak").let { Streak(it?.optInt("days") ?: 0, it?.optInt("freezes") ?: 0, it?.optBoolean("doneToday") ?: false) },
    row.optJSONArray("quests").each { DayQuest(it.optString("id"), it.optInt("now"), it.optInt("goal"), it.optInt("pay"), it.optBoolean("done")) },
    row.optJSONArray("today").leaders(), row.optJSONArray("week").leaders(), row.time("weekEndsAt"), row.optJSONObject("prize")?.let { it.optInt("place") to it.optInt("amount") })

internal class GamesStore(private val home: LeisureStore) {
    private val prefs = home.context.getSharedPreferences("games", Context.MODE_PRIVATE)
    var arena by mutableStateOf<Arena?>(null); private set
    var purse by mutableStateOf<StallPurse?>(null); private set
    var trouble by mutableStateOf<String?>(null); private set
    /** The game on the screen: one of [Run.GAMES], "daily", "stall", "memory", "lights", "quiz", "career" or "novella". */
    var open by mutableStateOf("")
    /** Something was won: the wallet has to be read again. */
    var paid: () -> Unit = {}
    /** The part of the section on the screen: "big" or "mini". */
    var part by mutableStateOf("big")
    val career = CareerStore(home) { paid() }
    val novella = NovellaStore(home) { paid() }
    /** Games that are being worked on. The server keeps them closed for everybody but the admins. */
    var hidden by mutableStateOf<Set<String>>(emptySet()); private set
    var admin by mutableStateOf(false); private set
    fun shows(id: String) = admin || siteGame(id) !in hidden
    private fun takeHidden(row: JSONObject) { hidden = row.optJSONArray("hidden").let { all -> (0 until (all?.length() ?: 0)).map { all!!.optString(it) }.toSet() } }
    fun hide(id: String, on: Boolean) = home.run { takeHidden(home.tell("game-hide", "id" to siteGame(id), "hide" to on)); home.context.toast(if (on) tr("Игра скрыта от людей", "The game is hidden from people", "Ойын адамдардан жасырылды") else tr("Игра снова видна всем", "Everyone can see the game again", "Ойын қайтадан бәріне көрінеді")) }
    suspend fun load() { try { val row = home.ask("games"); takeHidden(row); admin = row.optBoolean("admin"); arena = readArena(row); row.optJSONObject("stall")?.let { purse = readPurse(it) }; trouble = null } catch (error: WireError) { trouble = error.message } }
    private fun readPurse(row: JSONObject) = StallPurse(row.optInt("today"), row.optInt("cap"), row.optLong("balance"))
    suspend fun start(game: String): Triple<String, String, Long> = (if (game == "daily") home.tell("run-open", "daily" to true) else home.tell("run-open", "game" to game)).let { Triple(it.optString("id"), it.optString("game"), it.optLong("seed")) }
    suspend fun close(id: String, log: String): RunEnd {
        val row = home.tell("run-close", "id" to id, "log" to log)
        val rewards = row.optJSONArray("rewards").each { RunReward(it.optString("kind"), it.optInt("amount")) }
        row.optJSONObject("view")?.let { arena = readArena(it) }
        if (rewards.isNotEmpty()) paid()
        return RunEnd(row.optInt("score"), if (row.isNull("points")) null else row.optInt("points"), row.optBoolean("best"), rewards, row.optBoolean("capped"), arena?.today?.firstOrNull { it.me }?.place)
    }
    /** Leaving in the middle still counts what was scored. */
    fun leave(id: String, log: String) { home.scope.launch { try { close(id, log) } catch (_: WireError) { } } }
    fun takePrize(done: () -> Unit) = home.run(done) { val amount = arena?.prize?.second ?: 0; arena = readArena(home.tell("league")); paid(); home.context.toast(tr("Приз лиги: +", "League prize: +", "Лига жүлдесі: +") + vubles(amount.toLong())) }
    /** True: paid or counted before. */
    suspend fun sell(amount: Int, ticket: String): Boolean {
        val row = home.tell("stall", "amount" to amount, "ticket" to ticket)
        purse = readPurse(row)
        val credited = row.optBoolean("credited")
        if (credited) paid()
        return credited || row.optString("receipt") == "duplicate"
    }
    fun best(game: String) = prefs.getInt("best:$game", 0)
    fun keepBest(game: String, score: Int, low: Boolean) { val old = best(game); if (score > 0 && (old == 0 || if (low) score < old else score > old)) prefs.edit().putInt("best:$game", score).apply() }
    var table: String?
        get() = prefs.getString("stall", null)
        set(value) { prefs.edit().putString("stall", value).apply() }
    fun forget() { career.forget(); novella.forget(); arena = null; purse = null; open = ""; prefs.edit().clear().apply() }
}
