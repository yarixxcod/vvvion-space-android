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

private val TRAVELS = Regex("^/api/(?:mega|disk|circle-file|post-file|podcast|music)/[A-Za-z0-9_-]{1,120}(?:\\?.*)?$")
/** What another device can play too (listSrc and isLive of the site). */
internal fun travels(src: String) = TRAVELS.matches(src) || src.startsWith("https://") && stationOf(src) != null
/** One short word for the whole queue: the server asks for the songs again only when it changes. */
internal fun queueMark(all: List<String>): String {
    var hash = -2_128_831_035
    for (src in all) { for (letter in src) hash = (hash xor letter.code) * 16_777_619; hash *= 31 }
    return "${all.size}-${hash.toUInt().toString(36)}"
}
/** The wave asks for more when so few songs are left. */
internal fun waveHungry(index: Int, count: Int) = index >= count - 3

/**
 * One player on every device: the phone tells the server what plays, and goes on from the second another device has reached (src/lib/player/sync.ts).
 * It lives as long as the process, because the music plays without the window too. Main thread only.
 */
internal object MusicSync {
    private const val BEAT = 10_000L
    private const val LOOK = 5_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    private var wire: ChatWire? = null
    private val prefs get() = app?.getSharedPreferences("music-sync", Context.MODE_PRIVATE)
    private var told: String? = null
    private var begin = false
    private var mark = ""
    private var feeding = false
    private var looked = 0L
    private var beat: Job? = null
    private var later: Job? = null
    private var worn: Map<String, Clothes> = emptyMap()
    /** The queue grows by itself. */
    var wave by mutableStateOf(false); private set
    /** The device where the music plays now, when that is not this phone. */
    var elsewhere by mutableStateOf(""); private set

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
    @JvmStatic fun queued() { if (wave) ride(false); elsewhere = "" }
    @JvmStatic fun heard() {
        val player = NativePlayer.controller()
        if (player == null || player.mediaItemCount == 0) { told = null; beat?.cancel(); beat = null; return }
        val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
        if (playing && elsewhere.isNotEmpty()) elsewhere = ""
        if (!ready) return
        if (wave && playing && !feeding && waveHungry(player.currentMediaItemIndex, player.mediaItemCount)) feed()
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
        else if (beat?.isActive != true) beat = scope.launch { while (true) { delay(BEAT); tell() } }
    }
    fun closed() {
        ride(false); told = null; begin = false; elsewhere = ""
        later?.cancel(); beat?.cancel(); beat = null
        if (ready) scope.launch { try { wire?.post("/music", JSONObject().put("action", "now-close").put("device", device())) } catch (_: WireError) { } }
    }
    /** Another person is here: nothing of the previous one is told or shown. */
    fun forget() { told = null; begin = false; mark = ""; looked = 0; elsewhere = ""; prefs?.edit()?.remove("seen")?.apply(); look() }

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
            if (answer.isNull("taken")) { mark = now; return }
            val still = NativePlayer.controller() ?: return
            if (!still.playWhenReady || begin) return
            told = null
            still.pause()
            elsewhere = answer.optString("taken")
            app?.toast(tr("Музыка играет на другом устройстве: ", "Music plays on another device: ", "Музыка басқа құрылғыда ойнап тұр: ") + elsewhere)
        } catch (_: WireError) { begin = begin || pressed }
    }

    // ---------- from another device ----------

    /** The queue of another device appears here paused, at the second it has reached. */
    @JvmStatic fun look() {
        val by = wire ?: return
        val time = SystemClock.elapsedRealtime()
        if (!ready || NativePlayer.controller()?.playWhenReady == true || looked != 0L && time - looked < LOOK) return
        looked = time
        scope.launch {
            try {
                val now = by.get("/music?what=now").optJSONObject("now")
                if (NativePlayer.controller()?.playWhenReady == true) return@launch
                if (now == null || now.optString("device") == device()) { elsewhere = ""; return@launch }
                if (prefs?.getString("seen", "") != now.optString("stamp")) adopt(now)
            } catch (_: WireError) { }
        }
    }
    private fun adopt(now: JSONObject) {
        val context = app ?: return
        val songs = readSongs(now.optJSONArray("items"))
        if (songs.isEmpty()) return
        prefs?.edit()?.putString("seen", now.optString("stamp"))?.apply()
        // Two places of one song in a queue are one here, so the song is looked up by its address.
        val src = now.optJSONArray("items")?.optJSONObject(now.optInt("index"))?.optString("src")
        val kept = PlayerStore.Saved().apply {
            songs.take(NativePlayer.MAX_ITEMS).forEach { items.add(PlayerStore.Entry(it.src, it.url, it.title, it.artist, "", "")) }
            index = songs.indexOfFirst { it.src == src }.coerceIn(0, items.size - 1); positionMs = now.optLong("at"); savedAt = System.currentTimeMillis()
        }
        dress(songs)
        val player = NativePlayer.controller()
        if (player == null && NativePlayer.active()) return
        told = null
        if (player != null) NativePlayer.playQueue(player, NativePlayerService.items(kept), kept.index, kept.positionMs, false, null, null)
        else { PlayerStore.save(context, kept); NativePlayer.watcher?.accept("queue") }
        ride(now.optBoolean("wave"))
        elsewhere = if (now.optBoolean("playing")) now.optString("name") else ""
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
            } catch (_: WireError) { delay(5_000) } finally { feeding = false }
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
