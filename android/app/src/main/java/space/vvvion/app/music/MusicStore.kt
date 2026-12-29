package space.vvvion.app

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** One track of the queue. [title] and [artist] are what the page or the saved queue knew; the tags of the file add the rest. */
internal data class Song(val id: String, val url: String, val title: String, val artist: String, val album: String) {
    /** The address without tokens and marks: lists and likes know a file by it. */
    val src: String get() = Uri.parse(url).let { uri ->
        if (uri.host != "vvvion.space") url
        else uri.path.orEmpty() + listOf("view", "room").filter { uri.getQueryParameter(it) == "1" }.joinToString("&") { "$it=1" }.let { if (it.isEmpty()) "" else "?$it" }
    }
}
internal data class SongList(val id: String, val liked: Boolean, val name: String, val count: Int)
internal data class ArtistCard(val title: String, val text: String, val url: String, val image: String, val genres: List<String>, val songs: List<Song>, val fans: Int = 0, val albums: Int = 0, /** The heart. Null: the server does not know hearts yet. */ val liked: Boolean? = null)
internal data class SongText(val lines: List<SongLine>, val plain: String, val music: Boolean)

/** The player as the screens see it. The sound and the queue live in NativePlayerService and go on without this screen, the page or the app window. */
internal class MusicStore(private val context: Context, private val scope: CoroutineScope, private val wire: ChatWire) {
    var songs by mutableStateOf<List<Song>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var waiting by mutableStateOf(false); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    var length by mutableLongStateOf(0); private set
    var trouble by mutableStateOf(false); private set
    var speed by mutableStateOf(PlayerSound.savedSpeed(context)); private set
    var preset by mutableStateOf(PlayerSound.savedPreset(context)); private set
    var even by mutableStateOf(PlayerSound.savedEven(context)); private set
    /** 0: off, -1: after this track, otherwise the moment in milliseconds of the clock. */
    var sleepAt by mutableLongStateOf(NativePlayerService.sleepAt()); private set
    val tags = mutableStateMapOf<String, SongTags>()
    private val asked = HashSet<String>()
    private val reader = MusicTags(context)
    /** The queue from before: it is shown and starts only when the person says so. */
    private var saved: PlayerStore.Saved? = null
    private var from = 0L
    private var since = 0L
    private var buffer = 0L

    val song get() = songs.getOrNull(index)
    val live get() = song?.let { stationOf(it.url) } != null
    fun title(item: Song) = tags[item.url]?.title?.ifEmpty { null } ?: item.title.ifEmpty { tr("Без названия", "Untitled", "Атаусыз") }.let { name -> name.replace(Regex("\\.(mp3|m4a|flac|ogg|opus|wav|aac)$", RegexOption.IGNORE_CASE), "") }
    fun artist(item: Song) = item.artist.ifEmpty { tags[item.url]?.artist.orEmpty() }
    fun album(item: Song) = item.album.ifEmpty { tags[item.url]?.album.orEmpty() }

    fun position(): Long { val at = if (playing && !waiting) from + ((SystemClock.elapsedRealtime() - since) * speed).toLong() else from; return if (length > 0) at.coerceIn(0, length) else at.coerceAtLeast(0) }
    fun buffered() = buffer

    /** [changed]: a queue appeared or went away. */
    fun attach(changed: () -> Unit) {
        var had: Boolean? = null
        fun tell() { val has = songs.isNotEmpty(); if (has != had) { had = has; changed() } }
        NativePlayer.watcher = java.util.function.Consumer { pull(it); tell() }
        pull("queue"); tell()
    }
    fun detach() { NativePlayer.watcher = null }

    /** Called on the main thread after every change of the player, and once a second while it plays. */
    private fun pull(event: String?) {
        val player = NativePlayer.controller()
        if (player == null) {
            if (NativePlayer.active()) return
            playing = false; waiting = false
            val kept = PlayerStore.load(context)
            saved = kept.takeIf { it.usable() }
            songs = kept.items.map { Song(it.id, it.url, it.title, it.artist, it.album) }
            index = kept.index; from = kept.positionMs; since = SystemClock.elapsedRealtime(); length = 0
            if (songs.isEmpty()) trouble = false
            near()
            return
        }
        saved = null
        val count = player.mediaItemCount
        if (event != "progress" || songs.size != count) {
            val next = (0 until count).map { at -> player.getMediaItemAt(at).let { item -> Song(item.mediaId, item.localConfiguration?.uri?.toString() ?: item.mediaId, item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty(), item.mediaMetadata.albumTitle?.toString().orEmpty()) } }
            // A controller does not always get the addresses back; then the ones known before stay.
            val known = songs.associateBy { it.id }
            val whole = next.map { item -> if (item.url.startsWith("https")) item else known[item.id]?.copy(title = item.title, artist = item.artist, album = item.album) ?: item.copy(url = NativePlayer.resolve(item.id)?.toString() ?: item.url) }
            if (whole != songs) songs = whole
        }
        val at = player.currentMediaItemIndex
        if (at != index || event == "queue" || event == "track") { index = at; near() }
        playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
        waiting = playing && player.playbackState == Player.STATE_BUFFERING
        if (event == "error") trouble = true else if (player.isPlaying) trouble = false
        shuffle = player.shuffleModeEnabled
        repeat = player.repeatMode
        speed = player.playbackParameters.speed
        length = player.duration.let { if (it == C.TIME_UNSET || live) 0 else it.coerceAtLeast(0) }
        from = player.currentPosition.coerceAtLeast(0); since = SystemClock.elapsedRealtime()
        buffer = player.bufferedPosition.coerceAtLeast(0)
        sleepAt = NativePlayerService.sleepAt()
    }

    // ---------- names and covers ----------

    private fun near() { for (at in listOf(index, index + 1, index + 2)) songs.getOrNull(at)?.let(::describe) }
    fun describe(item: Song) {
        if (!asked.add(item.url)) return
        scope.launch {
            val found = reader.of(item.url)
            if (found == null) { asked.remove(item.url); return@launch }
            tags[item.url] = found
            // The lock screen and the headphones show the same names.
            val at = songs.indexOfFirst { it.url == item.url }
            val player = NativePlayer.controller() ?: return@launch
            if (at < 0 || at >= player.mediaItemCount || player.getMediaItemAt(at).mediaId != item.id) return@launch
            val meta = player.getMediaItemAt(at).mediaMetadata
            val next = meta.buildUpon()
            if (found.title.isNotEmpty()) next.setTitle(found.title)
            if (found.artist.isNotEmpty() && meta.artist.isNullOrEmpty()) next.setArtist(found.artist)
            if (found.album.isNotEmpty() && meta.albumTitle.isNullOrEmpty()) next.setAlbumTitle(found.album)
            if (found.cover != null && meta.artworkData == null) NativePlayer.smallJpeg(found.cover)?.let { next.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
            val ready = next.build()
            if (ready != meta) player.replaceMediaItem(at, player.getMediaItemAt(at).buildUpon().setMediaMetadata(ready).build())
        }
    }

    // ---------- what the buttons do ----------

    private fun act(work: (androidx.media3.session.MediaController) -> Unit) = NativePlayer.exec(context) { work(it) }
    fun toggle() {
        saved?.let { kept -> wake(kept, kept.index, true); return }
        trouble = false
        if (playing) act { it.pause() } else act { if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition(0); if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() }
    }
    private fun wake(kept: PlayerStore.Saved, at: Int, go: Boolean) {
        NativePlayer.provisional(kept)
        val place = if (at == kept.index) kept.positionMs else 0
        act { NativePlayer.playQueue(it, NativePlayerService.items(kept), at, place, go, kept.repeat, kept.shuffle) }
    }
    fun next() { saved?.let { kept -> wake(kept, (kept.index + 1) % kept.items.size, true); return }; act { it.seekToNextMediaItem(); it.play() } }
    fun back() { saved?.let { kept -> wake(kept, kept.index, true); return }; act { it.seekToPrevious() } }
    fun jump(at: Int) { saved?.let { kept -> wake(kept, at, true); return }; if (at == index && !playing) toggle() else act { NativePlayer.jump(it, at) } }
    fun seek(ms: Long) { from = ms; since = SystemClock.elapsedRealtime(); act { it.seekTo(ms) } }
    fun mix() { val on = !shuffle; shuffle = on; act { it.shuffleModeEnabled = on } }
    fun turn() { val now = when (repeat) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }; repeat = now; act { it.repeatMode = now } }
    fun move(at: Int, to: Int) { if (saved == null && at != to) { songs = songs.toMutableList().also { it.add(to, it.removeAt(at)) }; act { NativePlayer.move(it, at, to) } } }
    fun drop(at: Int) { if (songs.size == 1) close() else if (saved == null) act { NativePlayer.remove(it, at) } }
    /** Right after the track that plays now; without a queue it simply plays. */
    fun playNext(item: Song) {
        if (songs.isEmpty() || saved != null) { play(listOf(item), 0); return }
        val ready = NativePlayer.item(JSONObject().put("id", item.src).put("url", item.url).put("title", item.title).put("artist", item.artist), false) ?: return
        act { NativePlayer.insert(it, listOf(ready), it.currentMediaItemIndex + 1) }
        context.toast(tr("Сыграет следующим", "Plays next", "Келесі болып ойнайды"))
    }
    fun clearNext() { if (saved == null) act { if (it.currentMediaItemIndex + 1 < it.mediaItemCount) it.removeMediaItems(it.currentMediaItemIndex + 1, it.mediaItemCount) } }
    fun close() { PlayerStore.clear(context); if (saved != null || NativePlayer.controller() == null) { saved = null; songs = emptyList() }; NativePlayer.stopIfAny(context) }
    fun play(list: List<Song>, at: Int, from: Long = 0) {
        val items = list.take(NativePlayer.MAX_ITEMS).mapNotNull { NativePlayer.item(JSONObject().put("id", it.src).put("url", it.url).put("title", it.title).put("artist", it.artist), false) }
        if (items.isNotEmpty()) act { NativePlayer.playQueue(it, items, at, from, true, null, null) }
    }
    fun forget() { reader.forget(); tags.clear(); asked.clear(); lists = emptyList(); liked = emptySet() }

    // ---------- sound ----------

    fun tone(name: String) { preset = name; keepSound() }
    fun level(on: Boolean) { even = on; keepSound() }
    private fun keepSound() { PlayerSound.saveSound(context, JSONObject().put("preset", preset).put("even", even)); NativePlayerService.inst?.applySound() }
    fun pace(rate: Float) { speed = rate; PlayerSound.saveSpeed(context, rate); if (NativePlayer.active()) act { it.setPlaybackSpeed(rate) } }
    /** Minutes; 0 turns the timer off, -1 stops after this track. The service keeps it, so it works with the screen off. */
    fun sleep(minutes: Int) { NativePlayerService.sleep(minutes); sleepAt = NativePlayerService.sleepAt() }

    // ---------- the account ----------

    var lists by mutableStateOf<List<SongList>>(emptyList()); private set
    var liked by mutableStateOf<Set<String>>(emptySet()); private set
    var ready by mutableStateOf(false); private set
    private fun readLists(row: JSONObject) { lists = row.optJSONArray("lists").each { SongList(it.optString("id"), it.optString("kind") == "liked", it.optString("name"), it.optInt("count")) } }
    fun load() { if (wire.signedIn()) scope.launch { try { val row = wire.get("/music"); readLists(row); liked = row.optJSONArray("liked").let { all -> (0 until (all?.length() ?: 0)).map { all!!.optString(it) }.toSet() }; ready = true } catch (_: WireError) { } } }
    private fun rowOf(item: Song) = JSONObject().put("src", item.src).put("file", item.title.ifEmpty { title(item) }).put("title", title(item)).put("artist", artist(item))
    fun like(item: Song) {
        val on = item.src !in liked
        liked = if (on) liked + item.src else liked - item.src
        scope.launch { try { wire.post("/music", JSONObject().put("action", "like").put("song", rowOf(item)).put("on", on)); load() } catch (error: WireError) { liked = if (on) liked - item.src else liked + item.src; context.toast(error.message.orEmpty()) } }
    }
    fun create(name: String, items: List<Song>, done: () -> Unit = {}) = change(JSONObject().put("action", "create").put("name", name).put("songs", rows(items)), done)
    fun edit(list: SongList, op: String, name: String = "", items: List<Song> = emptyList(), done: () -> Unit = {}) = change(JSONObject().put("action", "change").put("id", list.id).put("op", op).put("name", name).put("songs", rows(items)), done)
    private fun rows(items: List<Song>) = JSONArray().also { all -> items.filter { stationOf(it.url) == null }.forEach { all.put(rowOf(it)) } }
    private fun change(body: JSONObject, done: () -> Unit) { scope.launch { try { readLists(wire.post("/music", body)); done() } catch (error: WireError) { context.toast(error.message.orEmpty()) } } }
    private fun read(all: JSONArray?) = all.each { Song(it.optString("src"), DesktopQrProtocol.ORIGIN + it.optString("src"), it.optString("title").ifEmpty { it.optString("file") }, it.optString("artist"), "") }
    suspend fun songsOf(list: SongList): List<Song> = read(wire.get("/music?what=list&id=" + escape(list.id)).optJSONArray("songs"))
    suspend fun words(item: Song): SongText {
        val row = wire.get("/music?what=lyrics&track=${escape(title(item))}&artist=${escape(artist(item))}&album=${escape(album(item))}&duration=${length / 1000}")
        val lines = parseLrc(row.optString("synced"))
        return SongText(lines, if (lines.isEmpty()) row.optString("plain").trim() else "", row.optBoolean("instrumental"))
    }
    suspend fun card(name: String): ArtistCard {
        val row = wire.get("/music?what=artist&name=" + escape(name))
        return ArtistCard(row.optString("title").ifEmpty { name }, row.optString("text"), row.optString("url"), row.text("photo") ?: row.text("image")?.let { "/api/link-preview?image=" + escape(it) }.orEmpty(), row.optJSONArray("genres").let { all -> (0 until (all?.length() ?: 0)).map { all!!.optString(it) } }, read(row.optJSONArray("songs")), row.optInt("fans"), row.optInt("albums"), if (row.has("liked")) row.optBoolean("liked") else null)
    }
    /** The heart of a musician: first in "Моя музыка" and more often in the mix of the day. */
    suspend fun heart(name: String, on: Boolean) { wire.post("/music", JSONObject().put("action", "like-artist").put("name", name).put("on", on)) }
}

/** "A, B feat. C" are three people; "Tyler, The Creator" stays one (src/lib/music/artists.ts). */
internal fun splitArtists(line: String): List<String> {
    val article = Regex("^(the|a|an|le|la|el|los|las|der|die|das|dj)$", RegexOption.IGNORE_CASE)
    val out = LinkedHashMap<String, String>()
    for (chunk in line.replace(Regex("\\s+"), " ").trim().split(Regex("\\s+(?:feat\\.?|ft\\.?|featuring|vs\\.?)\\s+|\\s+x\\s+", RegexOption.IGNORE_CASE))) {
        val parts = chunk.split(Regex("\\s*,\\s*")).filter { it.isNotEmpty() }
        var at = 0
        while (at < parts.size) {
            val follow = parts.getOrNull(at + 1)
            val joined = ' ' !in parts[at] && follow != null && article.matches(follow.substringBefore(' '))
            val whole = if (joined) "${parts[at]}, $follow" else parts[at]
            at += if (joined) 2 else 1
            for (name in whole.split(Regex("\\s+[&/]\\s+")).map { it.trim(' ', ',', ';', '/') }) if (name.length >= 2) out.putIfAbsent(name.lowercase(), name.take(80))
        }
    }
    return out.values.take(6)
}
