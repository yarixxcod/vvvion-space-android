package space.vvvion.app

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/** The cover a song wears where it stands: [art] of the album or the playlist wins, [spare] helps a file without a picture. */
internal data class Clothes(val art: String, val spare: String)

private val TRAVELS = Regex("^/api/(?:mega|disk|circle-file|post-file|podcast|music|online)/[A-Za-z0-9_-]{1,120}(?:\\?.*)?$")
/** What another device can play too (listSrc and isLive of the site). */
internal fun travels(src: String) = TRAVELS.matches(src) || src.startsWith("https://") && stationOf(src) != null
/** One short word for the whole queue: the server asks for the songs again only when it changes. */
internal fun queueMark(all: List<String>): String {
    var hash = -2_128_831_035
    for (src in all) { for (letter in src) hash = (hash xor letter.code) * 16_777_619; hash *= 31 }
    return "${all.size}-${hash.toUInt().toString(36)}"
}
/** A song on another device: where it was at the moment [since], and how long it is. */
internal data class Far(val songs: List<Song>, val index: Int, val at: Long, val since: Long, val length: Long, val playing: Boolean, val name: String, val mark: String, val whose: String, val wave: Boolean) {
    fun now(): Long { val now = at + if (playing) SystemClock.elapsedRealtime() - since else 0; return if (length > 0) now.coerceIn(0, length) else now.coerceAtLeast(0) }
}
/** The wave asks for more when so few songs are left. */
internal fun waveHungry(index: Int, count: Int) = index >= count - 3

/**
 * One player on every device: the phone tells the server what plays, and goes on from the second another device has reached (src/lib/player/sync.ts).
 * It lives as long as the process, because the music plays without the window too. Main thread only.
 */
internal object MusicSync {
    private const val BEAT = 10_000L
    /** While another screen follows this one. */
    private const val WATCHED = 2_000L
    private const val LOOK = 5_000L
    private const val FOLLOW = 2_500L
    private const val IDLE = 12_000L
    private const val HOLD = 3_500L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    private var wire: ChatWire? = null
    private val prefs get() = app?.getSharedPreferences("music-sync", Context.MODE_PRIVATE)
    private var told: String? = null
    private var begin = false
    private var mark = ""
    private var feeding = false
    /** The song more was asked for at: an empty answer is not asked for again and again while it plays. */
    private var fedAt: String? = null
    private var looked = 0L
    private var beat: Job? = null
    private var later: Job? = null
    private var worn: Map<String, Clothes> = emptyMap()
    /** The queue grows by itself. */
    var wave by mutableStateOf(false); private set
    /** What another device plays. Null: the player here is its own. */
    var far by mutableStateOf<Far?>(null); private set
    /** The device where the music plays now, when that is not this phone. */
    val elsewhere get() = far?.takeIf { it.playing }?.name.orEmpty()
    private var hold = 0L
    private var shut = ""
    private var watched = false
    private var follow: Job? = null

    fun start(context: Context, by: ChatWire) {
        if (app == null) {
            app = context.applicationContext
            wave = prefs?.getBoolean("wave", false) == true
            worn = readClothes(prefs?.getString("worn", "").orEmpty())
        }
        wire = by
        look()
    }
    private val ready get() = wire?.signedIn() == true

    // ---------- covers of the queue ----------

    fun clothes(id: String): Clothes? = worn[id]
    /** [more]: the songs join the queue instead of replacing it. */
    fun dress(songs: List<Song>, more: Boolean = false) {
        val next = songs.filter { it.art.isNotEmpty() || it.spare.isNotEmpty() }.associate { it.src to Clothes(it.art, it.spare) }
        worn = if (more) worn + next else next
        prefs?.edit()?.putString("worn", JSONObject().also { all -> worn.entries.take(600).forEach { (id, it) -> all.put(id, JSONArray().put(it.art).put(it.spare)) } }.toString())?.apply()
    }
    private fun readClothes(text: String): Map<String, Clothes> = try { if (text.isEmpty()) emptyMap() else JSONObject(text).let { all -> all.keys().asSequence().associateWith { id -> all.getJSONArray(id).let { Clothes(it.optString(0), it.optString(1)) } } } } catch (_: JSONException) { emptyMap() }

    fun ride(on: Boolean) { wave = on; prefs?.edit()?.putBoolean("wave", on)?.apply() }

    // ---------- what the player says ----------

    /** Any new queue ends the wave; the wave itself is switched on right after. */
    @JvmStatic fun queued() { if (wave) ride(false); far = null }
    @JvmStatic fun heard() {
        val player = NativePlayer.controller()
        if (player == null || player.mediaItemCount == 0) { told = null; beat?.cancel(); beat = null; return }
        val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
        if (playing && far != null) { far = null; NativePlayer.watcher?.accept("queue") }
        if (!ready) return
        if (wave && playing && !feeding && fedAt != player.currentMediaItem?.mediaId && waveHungry(player.currentMediaItemIndex, player.mediaItemCount)) { fedAt = player.currentMediaItem?.mediaId; feed() }
        val next = "${player.mediaItemCount}|${player.currentMediaItem?.mediaId}|${player.currentMediaItemIndex}|$playing"
        if (next == told) return
        val before = told
        told = next
        // A queue that was only restored or taken over says nothing until somebody presses play.
        if (before == null && !playing) return
        if (playing && before?.endsWith("|true") != true) begin = true
        later?.cancel()
        later = scope.launch { delay(350); later = null; tell() }
        if (!playing) { beat?.cancel(); beat = null }
        else if (beat?.isActive != true) beat = scope.launch { while (true) { delay(if (watched) WATCHED else BEAT); tell() } }
    }
    fun closed() {
        ride(false); told = null; begin = false; far = null; watched = false
        later?.cancel(); beat?.cancel(); beat = null
        if (ready) scope.launch { try { wire?.post("/music", JSONObject().put("action", "now-close").put("device", device())) } catch (_: WireError) { } }
    }
    /** Another person is here: nothing of the previous one is told or shown. */
    fun forget() { told = null; begin = false; mark = ""; looked = 0; far = null; hold = 0; shut = ""; prefs?.edit()?.remove("seen")?.apply(); look() }

    private fun device(): String { val store = prefs ?: return ""; return store.getString("device", null) ?: ("app-" + UUID.randomUUID()).also { store.edit().putString("device", it).apply() } }
    private fun name(): String { val maker = Build.MANUFACTURER.orEmpty(); val model = Build.MODEL.orEmpty(); return (if (model.startsWith(maker, true)) model else "$maker $model").trim().replaceFirstChar { it.uppercase() }.take(60) }

    private fun songOf(item: MediaItem): Song {
        val meta = item.mediaMetadata; val clothes = worn[item.mediaId]
        val url = item.localConfiguration?.uri?.toString() ?: NativePlayer.resolve(item.mediaId)?.toString() ?: item.mediaId
        return Song(item.mediaId, url, meta.title?.toString().orEmpty(), meta.artist?.toString().orEmpty(), "", clothes?.art.orEmpty(), clothes?.spare.orEmpty())
    }
    private suspend fun tell(again: Boolean = false) {
        val by = wire ?: return
        val player = NativePlayer.controller() ?: return
        if (!ready) return
        val at = player.currentMediaItemIndex
        val all = (0 until player.mediaItemCount).map { it to songOf(player.getMediaItemAt(it)) }.filter { travels(it.second.src) }
        val index = all.indexOfFirst { it.first == at }
        if (index < 0) return
        val now = queueMark(all.map { it.second.src })
        val pressed = begin
        begin = false
        val body = JSONObject().put("action", "now").put("device", device()).put("name", name()).put("playing", player.playWhenReady && player.playbackState != Player.STATE_ENDED).put("wave", wave).put("begin", pressed)
            .put("index", index).put("at", player.currentPosition.coerceAtLeast(0)).put("length", player.duration.let { if (it == C.TIME_UNSET) 0 else it.coerceAtLeast(0) }).put("mark", now)
        if (again || now != mark) body.put("items", JSONArray().also { rows -> for ((_, song) in all) rows.put(JSONObject().put("src", song.src).put("file", song.title.ifEmpty { "audio" }).put("title", song.title).put("artist", song.artist).put("art", song.art).put("spare", song.spare)) })
        try {
            val answer = by.post("/music", body)
            if (answer.optBoolean("need") && !again) { begin = begin || pressed; tell(true); return }
            if (answer.isNull("taken")) { mark = now; watched = answer.optBoolean("watched"); answer.optJSONObject("ask")?.let { carryOut(it, all.map { row -> row.first }) }; return }
            val still = NativePlayer.controller() ?: return
            if (!still.playWhenReady || begin) return
            told = null
            still.pause()
            looked = 0
            app?.toast(tr("Музыка играет на другом устройстве: ", "Music plays on another device: ", "Музыка басқа құрылғыда ойнап тұр: ") + answer.optString("taken"))
            ask(true)
        } catch (_: WireError) { begin = begin || pressed }
    }

    // ---------- from another device ----------

    /** The app is on the screen. Only then it asks what plays elsewhere. */
    fun front(on: Boolean) {
        follow?.cancel(); follow = null
        if (!on) return
        follow = scope.launch { while (true) { delay(if (far?.playing == true) FOLLOW else IDLE); ask(true) } }
    }
    @JvmStatic fun look() { scope.launch { ask(false) } }
    private val silent get() = NativePlayer.controller()?.playWhenReady != true
    /** What plays on another device goes on here as it goes there; what stands there paused appears paused, at the second it has reached. */
    private suspend fun ask(soon: Boolean) {
        val by = wire ?: return
        val time = SystemClock.elapsedRealtime()
        if (!ready || !silent || !Net.on || time < hold || !soon && looked != 0L && time - looked < LOOK) return
        looked = time
        val before = far
        val now = try { by.get("/music?what=now&by=${escape(device())}&mark=${escape(before?.mark.orEmpty())}").optJSONObject("now") } catch (_: WireError) { return }
        if (!silent || SystemClock.elapsedRealtime() < hold) return
        if (now == null || now.optString("device") == device()) { rest(before); return }
        if (now.optBoolean("playing")) {
            val whose = now.optString("device") + "|" + now.optString("mark")
            if (shut == whose) return
            shut = ""
            val same = now.optBoolean("same") && before != null
            val songs = if (same) before!!.songs else readSongs(now.optJSONArray("items"))
            if (songs.isEmpty()) return
            val index = (if (same) now.optInt("index") else placeOf(now, songs)).coerceIn(0, songs.size - 1)
            val length = now.optLong("length").takeIf { it > 0 } ?: before?.takeIf { it.songs.getOrNull(it.index)?.src == songs[index].src }?.length ?: 0
            if (!same) dress(songs)
            // A second of difference between two clocks would only make the line jump.
            val near = before?.takeIf { it.playing && it.songs.getOrNull(it.index)?.src == songs[index].src && kotlin.math.abs(it.now() - now.optLong("at")) < 1_200 }
            show(Far(songs, index, near?.at ?: now.optLong("at"), near?.since ?: SystemClock.elapsedRealtime(), length, true, now.optString("name"), now.optString("mark"), whose, now.optBoolean("wave")))
            return
        }
        shut = ""
        if (before != null) { prefs?.edit()?.putString("seen", now.optString("stamp"))?.apply(); rest(before.copy(index = now.optInt("index").coerceIn(0, before.songs.size - 1), at = now.optLong("at"), playing = false, length = now.optLong("length").takeIf { it > 0 } ?: before.length)); return }
        if (prefs?.getString("seen", "") != now.optString("stamp")) adopt(now)
    }
    /** Two places of one song in a queue are one here, so the song is looked up by its address. */
    private fun placeOf(now: JSONObject, songs: List<Song>): Int { val src = now.optJSONArray("items")?.optJSONObject(now.optInt("index"))?.optString("src"); return songs.indexOfFirst { it.src == src }.coerceAtLeast(0) }
    /** For the pictures of the screens in the tests. */
    internal fun pretend(next: Far) { hold = SystemClock.elapsedRealtime() + 60_000; show(next) }
    private fun show(next: Far?) { if (far != next) { far = next; NativePlayer.watcher?.accept("queue") } }
    /** The other device has stopped: the same song stands here at the same second. */
    private fun rest(was: Far?) { if (was == null) return; far = null; settle(was, false) }
    /** Goes on here from the second the other device has reached. */
    fun here(at: Int = far?.index ?: 0) { val was = far ?: return; far = null; settle(if (at == was.index) was else was.copy(index = at, at = 0, since = SystemClock.elapsedRealtime(), length = 0), true) }
    private fun settle(was: Far, go: Boolean) {
        val context = app ?: return
        val kept = PlayerStore.Saved().apply {
            was.songs.take(NativePlayer.MAX_ITEMS).forEach { items.add(PlayerStore.Entry(it.src, it.url, it.title, it.artist, "", "")) }
            index = was.index.coerceIn(0, items.size - 1); positionMs = was.now(); lengthMs = was.length; savedAt = System.currentTimeMillis()
        }
        told = null
        val player = NativePlayer.controller()
        if (go || player != null) NativePlayer.exec(context) { NativePlayer.playQueue(it, NativePlayerService.items(kept), kept.index, kept.positionMs, go, null, null); ride(was.wave) }
        else { PlayerStore.save(context, kept); NativePlayer.watcher?.accept("queue"); ride(was.wave) }
    }
    /** A press here for the device that plays. The screen answers at once, and the next look confirms it. */
    fun press(what: String, at: Long = 0) {
        val by = wire ?: return
        val now = far ?: return
        hold = SystemClock.elapsedRealtime() + HOLD
        val time = SystemClock.elapsedRealtime()
        fun to(index: Int) = now.copy(index = index.coerceIn(0, now.songs.size - 1), at = 0, since = time, length = if (index == now.index) now.length else 0)
        show(when (what) { "pause" -> now.copy(at = now.now(), since = time, playing = false); "next" -> if (now.index + 1 < now.songs.size) to(now.index + 1) else now; "back" -> to(if (now.now() > 3_000) now.index else now.index - 1); "jump" -> to(at.toInt()); else -> now.copy(at = at, since = time) })
        scope.launch { try { if (!by.post("/music", JSONObject().put("action", "now-ask").put("do", what).put("at", at)).optBoolean("ok")) { hold = 0; ask(true) } } catch (_: WireError) { hold = 0 } }
    }
    /** Songs for the queue of the other device. */
    fun send(songs: List<Song>, next: Boolean) {
        val by = wire ?: return
        scope.launch { try { by.post("/music", JSONObject().put("action", "now-ask").put("do", "add").put("at", if (next) 1 else 0).put("items", JSONArray().also { all -> for (song in songs) all.put(JSONObject().put("src", song.src).put("file", song.title.ifEmpty { "audio" }).put("title", song.title).put("artist", song.artist)) })) } catch (_: WireError) { } }
    }
    /** Closed here while it goes on there: it does not come back by itself. */
    fun dismiss(): Boolean { val now = far ?: return false; shut = now.whose; far = null; PlayerStore.clear(app ?: return true); NativePlayer.watcher?.accept("queue"); return true }
    private fun carryOut(ask: JSONObject, places: List<Int>) {
        val player = NativePlayer.controller() ?: return
        if (!player.playWhenReady) return
        when (ask.optString("do")) {
            "pause" -> player.pause()
            "next" -> player.seekToNextMediaItem()
            "back" -> { player.seekToPrevious(); beatSoon() }
            "seek" -> { player.seekTo(ask.optLong("at")); beatSoon() }
            "jump" -> places.getOrNull(ask.optInt("at"))?.let { NativePlayer.jump(player, it) }
            "add" -> readSongs(ask.optJSONArray("items")).takeIf { it.isNotEmpty() }?.let { songs -> dress(songs, true); NativePlayer.insert(player, songs.mapNotNull(::mediaOf), if (ask.optInt("at") == 1) player.currentMediaItemIndex + 1 else player.mediaItemCount) }
        }
    }
    private fun beatSoon() { scope.launch { delay(250); tell() } }
    private fun adopt(now: JSONObject) {
        val context = app ?: return
        val songs = readSongs(now.optJSONArray("items"))
        if (songs.isEmpty()) return
        prefs?.edit()?.putString("seen", now.optString("stamp"))?.apply()
        // Two places of one song in a queue are one here, so the song is looked up by its address.
        val src = now.optJSONArray("items")?.optJSONObject(now.optInt("index"))?.optString("src")
        val kept = PlayerStore.Saved().apply {
            songs.take(NativePlayer.MAX_ITEMS).forEach { items.add(PlayerStore.Entry(it.src, it.url, it.title, it.artist, "", "")) }
            index = songs.indexOfFirst { it.src == src }.coerceIn(0, items.size - 1); positionMs = now.optLong("at"); lengthMs = now.optLong("length"); savedAt = System.currentTimeMillis()
        }
        dress(songs)
        val player = NativePlayer.controller()
        if (player == null && NativePlayer.active()) return
        told = null
        if (player != null) NativePlayer.playQueue(player, NativePlayerService.items(kept), kept.index, kept.positionMs, false, null, null)
        else { PlayerStore.save(context, kept); NativePlayer.watcher?.accept("queue") }
        ride(now.optBoolean("wave"))
    }

    // ---------- the wave ----------

    private fun feed() {
        val by = wire ?: return
        feeding = true
        scope.launch {
            try {
                val more = readSongs(by.get("/music?what=wave").optJSONArray("songs"))
                val player = NativePlayer.controller()
                if (wave && player != null && more.isNotEmpty()) join(player, more)
            } catch (_: WireError) { delay(8_000); fedAt = null } finally { feeding = false }
        }
    }
    private fun join(player: MediaController, more: List<Song>) {
        // A wave has no end, but a queue has: what was heard long ago leaves it.
        val old = player.currentMediaItemIndex - 100
        if (player.mediaItemCount + more.size > NativePlayer.MAX_ITEMS && old > 0) player.removeMediaItems(0, old)
        dress(more, true)
        NativePlayer.insert(player, more.mapNotNull(::mediaOf), player.mediaItemCount)
    }
}
internal fun mediaOf(song: Song): MediaItem? = NativePlayer.item(JSONObject().put("id", song.src).put("url", song.url).put("title", song.title).put("artist", song.artist), false)
