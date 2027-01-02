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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One track of the queue. [title] and [artist] are what the page or the saved queue knew; the tags of the file add the rest. */
internal data class Song(val id: String, val url: String, val title: String, val artist: String, val album: String, /** The cover of the album or the playlist around it: a picture of the site or a song whose cover is worn. */ val art: String = "", /** The same, only for a file without its own. */ val spare: String = "", val year: Int = 0, val seconds: Int = 0) {
    /** The address without tokens and marks: lists and likes know a file by it. */
    val src: String get() = Uri.parse(url).let { uri ->
        if (uri.host != "vvvion.space") url
        else uri.path.orEmpty() + listOf("view", "room").filter { uri.getQueryParameter(it) == "1" }.joinToString("&") { "$it=1" }.let { if (it.isEmpty()) "" else "?$it" }
    }
}
internal data class SongList(val id: String, val liked: Boolean, val name: String, val count: Int, /** The song whose cover the playlist wears. */ val art: String = "") {
    val face get() = if (art.isEmpty()) null else Song(art, SITE + art, name, "", "")
}
/** The cover shown: that of the album or the playlist, then its own, then the spare one. */
internal fun wornBy(song: Song, tags: Map<String, SongTags>): SongTags? {
    fun of(address: String) = if (address.isEmpty()) null else tags[SITE + address]?.takeIf { it.cover != null }
    val own = tags[song.url]
    return of(song.art) ?: own?.takeIf { it.cover != null } ?: of(song.spare) ?: own
}
internal data class ArtistCard(val title: String, val text: String, val url: String, val image: String, val genres: List<String>, val songs: List<Song>, val fans: Int = 0, val albums: Int = 0, /** The heart. Null: the server does not know hearts yet. */ val liked: Boolean? = null,
    /** Dry facts when nobody has written a story. */ val line: String = "", /** In the register of foreign agents of the Ministry of Justice of Russia. */ val agent: Boolean = false)
/** What the model put together for a mood. */
internal data class SongMix(val name: String, val songs: List<Song>)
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
    private val reader = MusicTags(context) { address, file -> wire.fetch(address, file) }
    /** Which cover the lock screen has got for a song of the queue. */
    private val shownBy = HashMap<String, String>()
    /** The queue from before: it is shown and starts only when the person says so. */
    private var saved: PlayerStore.Saved? = null
    private var from = 0L
    private var since = 0L
    private var buffer = 0L
    /** The music goes on another device, and this player only shows and steers it. */
    var away by mutableStateOf(false); private set

    val song get() = songs.getOrNull(index)
    val live get() = song?.let { stationOf(it.url) } != null
    fun title(item: Song) = tags[item.url]?.title?.ifEmpty { null } ?: item.title.ifEmpty { tr("Без названия", "Untitled", "Атаусыз") }.let { name -> name.replace(Regex("\\.(mp3|m4a|flac|ogg|opus|wav|aac)$", RegexOption.IGNORE_CASE), "") }
    fun artist(item: Song) = item.artist.ifEmpty { tags[item.url]?.artist.orEmpty() }
    fun album(item: Song) = item.album.ifEmpty { tags[item.url]?.album.orEmpty() }

    fun position(): Long { val at = if (playing && !waiting) from + ((SystemClock.elapsedRealtime() - since) * if (away) 1f else speed).toLong() else from; return if (length > 0) at.coerceIn(0, length) else at.coerceAtLeast(0) }
    fun buffered() = buffer

    /** [changed]: a queue appeared or went away. */
    fun attach(changed: () -> Unit) {
        var had: Boolean? = null
        fun tell() { val has = songs.isNotEmpty(); if (has != had) { had = has; changed() } }
        NativePlayer.watcher = java.util.function.Consumer { pull(it); if (it == "resume") refresh(); tell() }
        pull("queue"); tell()
        MusicSync.start(context, wire)
    }
    fun detach() { NativePlayer.watcher = null }

    /** Called on the main thread after every change of the player, and once a second while it plays. */
    private fun pull(event: String?) {
        val player = NativePlayer.controller()
        MusicSync.far?.takeIf { player?.playWhenReady != true }?.let { far ->
            saved = null; away = true; waiting = false; trouble = false
            if (songs != far.songs) { shownBy.clear(); songs = far.songs }
            if (index != far.index || event == "queue") { index = far.index; near() }
            playing = far.playing; length = far.length; from = far.at; since = far.since; buffer = 0
            return
        }
        if (away) { away = false; buffer = 0 }
        if (player == null) {
            if (NativePlayer.active()) return
            playing = false; waiting = false
            val kept = PlayerStore.load(context)
            saved = kept.takeIf { it.usable() }
            songs = kept.items.map { dressed(it.id, it.url, it.title, it.artist, it.album) }
            index = kept.index; from = kept.positionMs; since = SystemClock.elapsedRealtime(); length = kept.lengthMs
            if (songs.isEmpty()) trouble = false
            near()
            return
        }
        saved = null
        val count = player.mediaItemCount
        if (event != "progress" || songs.size != count) {
            val next = (0 until count).map { at -> player.getMediaItemAt(at).let { item -> dressed(item.mediaId, item.localConfiguration?.uri?.toString() ?: item.mediaId, item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty(), item.mediaMetadata.albumTitle?.toString().orEmpty()) } }
            // A controller does not always get the addresses back; then the ones known before stay.
            val known = songs.associateBy { it.id }
            val whole = next.map { item -> if (item.url.startsWith("https")) item else known[item.id]?.copy(title = item.title, artist = item.artist, album = item.album) ?: item.copy(url = NativePlayer.resolve(item.id)?.toString() ?: item.url) }
            if (whole.size != songs.size || whole.indices.any { whole[it].id != songs[it].id }) shownBy.clear()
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

    private fun dressed(id: String, url: String, title: String, artist: String, album: String): Song { val worn = MusicSync.clothes(id); return Song(id, url, title, artist, album, worn?.art.orEmpty(), worn?.spare.orEmpty()) }
    fun face(item: Song): SongTags? = wornBy(item, tags)
    private fun near() { for (at in listOf(index, index + 1, index + 2)) songs.getOrNull(at)?.let { describe(it); lock(it) } }
    fun describe(item: Song) {
        learn(item.url) { lock(item); if (tags[item.url]?.cover == null) spare(item) }
        if (item.art.isNotEmpty()) learn(SITE + item.art) { lock(item) }
        if (tags[item.url]?.cover == null && tags[item.url] != null) spare(item)
    }
    private fun spare(item: Song) { if (item.spare.isNotEmpty()) learn(SITE + item.spare) { lock(item) } }
    private fun learn(url: String, then: () -> Unit) {
        if (!asked.add(url)) return
        scope.launch {
            val found = reader.of(url)
            if (found == null) { asked.remove(url); return@launch }
            tags[url] = found
            then()
        }
    }
    /** The lock screen and the headphones show the same names and the same cover. */
    private fun lock(item: Song) {
        val at = songs.indexOfFirst { it.url == item.url }
        val player = NativePlayer.controller() ?: return
        if (at < 0 || at >= player.mediaItemCount || player.getMediaItemAt(at).mediaId != item.id) return
        val found = tags[item.url]
        val picture = face(songs[at])?.cover
        val look = "${found != null}|${picture?.path}"
        if (shownBy[item.id] == look) return
        val first = shownBy.put(item.id, look) == null
        val meta = player.getMediaItemAt(at).mediaMetadata
        val next = meta.buildUpon()
        if (found != null) {
            if (found.title.isNotEmpty()) next.setTitle(found.title)
            if (found.artist.isNotEmpty() && meta.artist.isNullOrEmpty()) next.setArtist(found.artist)
            if (found.album.isNotEmpty() && meta.albumTitle.isNullOrEmpty()) next.setAlbumTitle(found.album)
        }
        if (picture != null && !(first && meta.artworkData != null)) NativePlayer.smallJpeg(picture)?.let { next.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
        val ready = next.build()
        if (ready != meta) player.replaceMediaItem(at, player.getMediaItemAt(at).buildUpon().setMediaMetadata(ready).build())
    }

    // ---------- what the buttons do ----------

    private fun act(work: (androidx.media3.session.MediaController) -> Unit) = NativePlayer.exec(context) { work(it) }
    fun toggle() {
        if (away) { if (playing) MusicSync.press("pause") else MusicSync.here(); return }
        saved?.let { kept -> wake(kept, kept.index, true); return }
        trouble = false
        if (playing) act { it.pause() } else act { if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition(0); if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() }
    }
    private fun wake(kept: PlayerStore.Saved, at: Int, go: Boolean) {
        NativePlayer.provisional(kept)
        val place = if (at == kept.index) kept.positionMs else 0
        val wave = MusicSync.wave
        shownBy.clear()
        act { NativePlayer.playQueue(it, NativePlayerService.items(kept), at, place, go, kept.repeat, kept.shuffle); MusicSync.ride(wave) }
    }
    fun next() { if (away) { MusicSync.press("next"); return }; saved?.let { kept -> wake(kept, (kept.index + 1) % kept.items.size, true); return }; act { it.seekToNextMediaItem(); it.play() } }
    fun back() { if (away) { MusicSync.press("back"); return }; saved?.let { kept -> wake(kept, kept.index, true); return }; act { it.seekToPrevious() } }
    fun jump(at: Int) { if (away) { if (at == index) toggle() else MusicSync.press("jump", at.toLong()); return }; saved?.let { kept -> wake(kept, at, true); return }; if (at == index && !playing) toggle() else act { NativePlayer.jump(it, at) } }
    fun seek(ms: Long) { if (away) { MusicSync.press("seek", ms); return }; from = ms; since = SystemClock.elapsedRealtime(); act { it.seekTo(ms) } }
    fun mix() { val on = !shuffle; shuffle = on; act { it.shuffleModeEnabled = on } }
    fun turn() { val now = when (repeat) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }; repeat = now; act { it.repeatMode = now } }
    fun move(at: Int, to: Int) { if (!away && saved == null && at != to) { songs = songs.toMutableList().also { it.add(to, it.removeAt(at)) }; act { NativePlayer.move(it, at, to) } } }
    fun drop(at: Int) { if (away) return; if (songs.size == 1) close() else if (saved == null) act { NativePlayer.remove(it, at) } }
    /** Right after the track that plays now; without a queue it simply plays. */
    fun playNext(item: Song) {
        if (away) { MusicSync.send(listOf(item), true); context.toast(tr("Сыграет следующим", "Plays next", "Келесі болып ойнайды")); return }
        if (songs.isEmpty() || saved != null) { play(listOf(item), 0); return }
        val ready = mediaOf(item) ?: return
        MusicSync.dress(listOf(item), true)
        act { NativePlayer.insert(it, listOf(ready), it.currentMediaItemIndex + 1) }
        context.toast(tr("Сыграет следующим", "Plays next", "Келесі болып ойнайды"))
    }
    fun clearNext() { if (!away && saved == null) act { if (it.currentMediaItemIndex + 1 < it.mediaItemCount) it.removeMediaItems(it.currentMediaItemIndex + 1, it.mediaItemCount) } }
    fun close() { if (away && MusicSync.dismiss()) return; MusicSync.closed(); PlayerStore.clear(context); if (saved != null || NativePlayer.controller() == null) { saved = null; songs = emptyList() }; NativePlayer.stopIfAny(context) }
    fun play(list: List<Song>, at: Int, from: Long = 0, wave: Boolean = false) {
        if (Net.on) { begin(list, at, from, wave); return }
        // Without a network only what lies on the phone plays, from the chosen song on.
        scope.launch {
            val here = withContext(Dispatchers.IO) { list.indices.filter { PlayerCache.whole(context, list[it].url) } }
            if (here.isEmpty()) context.toast(tr("Нет связи", "No connection", "Байланыс жоқ")) else begin(here.map { list[it] }, here.indexOfFirst { it >= at }.coerceAtLeast(0), if (at in here) from else 0, false)
        }
    }
    private fun begin(list: List<Song>, at: Int, from: Long, wave: Boolean) {
        // A long list is cut around the song that was asked for.
        val cut = if (list.size > NativePlayer.MAX_ITEMS) (at - 50).coerceIn(0, list.size - NativePlayer.MAX_ITEMS) else 0
        val songs = list.drop(cut).take(NativePlayer.MAX_ITEMS)
        val items = songs.mapNotNull(::mediaOf)
        if (items.isEmpty()) return
        MusicSync.dress(songs)
        shownBy.clear()
        act { NativePlayer.playQueue(it, items, at - cut, from, true, null, if (wave) false else null); MusicSync.ride(wave) }
    }
    fun forget() { reader.forget(); tags.clear(); asked.clear(); shownBy.clear(); hearts.clear(); later.edit().clear().apply(); filled = 0; lists = emptyList(); liked = emptySet(); recent = emptyList(); hearted = null; kept = null; unfolded = emptySet(); ready = false; MusicSync.forget() }

    // ---------- the wave and what was heard ----------

    var starting by mutableStateOf(false); private set
    /** The endless music close to what the person likes; pressed again it pauses. */
    fun ride() {
        if (MusicSync.wave && songs.isNotEmpty()) { toggle(); return }
        if (starting) return
        starting = true
        scope.launch {
            try {
                if (!Net.on) { val here = onPhone(); starting = false; if (here.isEmpty()) context.toast(tr("Нет связи", "No connection", "Байланыс жоқ")) else begin(here.shuffled(), 0, 0, false); return@launch }
                val rows = readSongs(wire.get("/music?what=wave").optJSONArray("songs"))
                if (rows.isEmpty()) context.toast(tr("Волне пока не из чего выбирать. Загрузите музыку на Мегадиск", "The wave has nothing to pick from yet. Upload music to the Megadisk", "Толқынға таңдайтын ештеңе жоқ. Мегадискіге музыка жүктеңіз")) else play(rows, 0, wave = true)
            } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { starting = false }
        }
    }
    var recent by mutableStateOf<List<Song>>(emptyList()); private set
    /** Songs with a heart; null while they are asked for. */
    var hearted by mutableStateOf<List<Song>?>(null); private set
    /** Whole songs on this phone. */
    var kept by mutableStateOf<List<Song>?>(null); private set
    /** Shelves of "My music" shown whole. */
    var unfolded by mutableStateOf<Set<String>>(emptySet()); private set
    fun unfold(id: String) { unfolded = if (id in unfolded) unfolded - id else unfolded + id }
    suspend fun loadOwn() {
        if (!wire.signedIn()) { hearted = emptyList(); kept = emptyList(); return }
        val list = lists.firstOrNull { it.liked }
        try { hearted = if (list == null) emptyList() else songsOf(list).filter { ready.not() || it.src in liked } } catch (_: WireError) { if (hearted == null) hearted = emptyList() }
        kept = onPhone()
    }
    /** Songs of the shelves and the playlists that lie on the phone whole. */
    private suspend fun onPhone(): List<Song> {
        suspend fun ask(path: String) = try { readSongs(wire.get(path).optJSONArray("songs")) } catch (_: WireError) { emptyList() }
        val all = recent + lists.flatMap { ask("/music?what=list&id=" + escape(it.id)) } + ask("/music?what=tracks") + ask("/music?what=songs") + ask("/music?what=recent")
        return withContext(Dispatchers.IO) { all.distinctBy { it.src }.filter { PlayerCache.whole(context, it.url) } }
    }
    private var filled = 0L
    /** On a free network the songs with a heart, their covers and their words come to the phone beforehand. */
    private fun fill() {
        if (filled != 0L && SystemClock.elapsedRealtime() - filled < 6 * 3_600_000L || !free()) return
        filled = SystemClock.elapsedRealtime()
        scope.launch {
            delay(15_000)
            // The whole shelf is asked for once, so that it opens later without a network.
            for (path in listOf("/music?what=tracks", "/music?what=songs")) try { wire.get(path) } catch (_: WireError) { }
            val hearts = try { lists.sortedByDescending { it.liked }.take(12).flatMap { songsOf(it) }.distinctBy { it.src }.take(400) } catch (_: WireError) { return@launch }
            for (song in hearts) {
                if (!free()) return@launch
                if (stationOf(song.url) != null) continue
                if (withContext(Dispatchers.IO) { !PlayerCache.whole(context, song.url) && PlayerCache.fetch(context, NativePlayerService.raw(context), song.url) }) delay(400)
                describe(song)
            }
        }
    }
    private fun free() = Net.on && context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == false
    suspend fun loadRecent() { if (wire.signedIn()) try { recent = readSongs(wire.get("/music?what=recent").optJSONArray("songs")) } catch (_: WireError) { } }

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
    private fun readLists(row: JSONObject) { lists = row.optJSONArray("lists").each { SongList(it.optString("id"), it.optString("kind") == "liked", it.optString("name"), it.optInt("count"), it.text("art").orEmpty()) } }
    private var loaded = 0L
    /** Hearts given without a network: they go to the server when it is back. */
    private val later = context.getSharedPreferences("music-hearts", Context.MODE_PRIVATE)
    private val hearts = HashMap<String, JSONObject>().also { all -> for ((src, row) in later.all) try { all[src] = JSONObject(row.toString()) } catch (_: org.json.JSONException) { } }
    private suspend fun sendHearts() { for ((src, row) in hearts.toMap()) try { wire.post("/music", JSONObject(row.toString()).put("action", "like")); forgetHeart(src) } catch (error: WireError) { if (error.offline) return; forgetHeart(src) } }
    private fun forgetHeart(src: String) { hearts.remove(src); later.edit().remove(src).apply() }
    /** Likes and playlists made on the site meanwhile are here as well. */
    private fun refresh() { if (SystemClock.elapsedRealtime() - loaded > 20_000) load() }
    fun load() { loaded = SystemClock.elapsedRealtime(); if (wire.signedIn()) scope.launch { sendHearts(); try { val row = wire.get("/music"); readLists(row); liked = row.optJSONArray("liked").let { all -> (0 until (all?.length() ?: 0)).map { all!!.optString(it) }.toSet() } + hearts.keys.filter { hearts[it]!!.optBoolean("on") } - hearts.keys.filter { !hearts[it]!!.optBoolean("on") }; ready = true; fill() } catch (_: WireError) { } } }
    private fun rowOf(item: Song) = JSONObject().put("src", item.src).put("file", item.title.ifEmpty { title(item) }).put("title", title(item)).put("artist", artist(item))
    fun like(item: Song) {
        val on = item.src !in liked
        liked = if (on) liked + item.src else liked - item.src
        scope.launch { try { wire.post("/music", JSONObject().put("action", "like").put("song", rowOf(item)).put("on", on)); load() } catch (error: WireError) {
            if (error.status == 0) { val row = JSONObject().put("song", rowOf(item)).put("on", on); hearts[item.src] = row; later.edit().putString(item.src, row.toString()).apply(); return@launch }
            liked = if (on) liked - item.src else liked + item.src; context.toast(error.message.orEmpty())
        } }
    }
    fun create(name: String, items: List<Song>, done: () -> Unit = {}) = change(JSONObject().put("action", "create").put("name", name).put("songs", rows(items)), done)
    fun edit(list: SongList, op: String, name: String = "", items: List<Song> = emptyList(), done: () -> Unit = {}) = change(JSONObject().put("action", "change").put("id", list.id).put("op", op).put("name", name).put("songs", rows(items)), done)
    private fun rows(items: List<Song>) = JSONArray().also { all -> items.filter { stationOf(it.url) == null }.forEach { all.put(rowOf(it)) } }
    private fun change(body: JSONObject, done: () -> Unit) { scope.launch { try { readLists(wire.post("/music", body)); done() } catch (error: WireError) { context.toast(error.message.orEmpty()) } } }
    suspend fun songsOf(list: SongList): List<Song> = readSongs(wire.get("/music?what=list&id=" + escape(list.id)).optJSONArray("songs"))
    suspend fun words(item: Song): SongText {
        val row = wire.get("/music?what=lyrics&track=${escape(title(item))}&artist=${escape(artist(item))}&album=${escape(album(item))}&duration=${length / 1000}")
        val lines = parseLrc(row.optString("synced"))
        return SongText(lines, if (lines.isEmpty()) row.optString("plain").trim() else "", row.optBoolean("instrumental"))
    }
    suspend fun card(name: String): ArtistCard {
        val row = wire.get("/music?what=artist&lang=${chatLang()}&name=" + escape(name))
        return ArtistCard(row.optString("title").ifEmpty { name }, row.optString("text"), row.optString("url"), row.text("photo") ?: row.text("image")?.let { "/api/link-preview?image=" + escape(it) }.orEmpty(), row.optJSONArray("genres").let { all -> (0 until (all?.length() ?: 0)).map { all!!.optString(it) } }, readSongs(row.optJSONArray("songs")), row.optInt("fans"), row.optInt("albums"), if (row.has("liked")) row.optBoolean("liked") else null, row.optString("line"), row.optBoolean("agent"))
    }
    /** Any words about a mood, and a model chooses from what is here. */
    suspend fun mix(wish: String): SongMix { val row = wire.post("/music", JSONObject().put("action", "mix").put("wish", wish).put("lang", chatLang())); return SongMix(row.optString("name"), readSongs(row.optJSONArray("songs"))) }
    suspend fun meaning(item: Song): String = wire.post("/music", JSONObject().put("action", "meaning").put("track", title(item)).put("artist", artist(item)).put("album", album(item)).put("duration", length / 1000).put("lang", chatLang())).optString("text")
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
