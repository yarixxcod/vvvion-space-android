package space.vvvion.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Pictures and sounds of the novel lie on the site: fetched once, then read from the cache of the phone. */
internal class NovellaFiles(private val context: Context, private val wire: ChatWire) {
    var version = 1
    private val gates = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val seen = object : LruCache<String, ImageBitmap>(72 * 1024) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height / 256 }

    suspend fun file(name: String): File? = withContext(Dispatchers.IO) {
        val at = File(File(context.cacheDir, "novella-$version").apply { mkdirs() }, name)
        gates.getOrPut(name) { Mutex() }.withLock {
            if (at.length() > 0) return@withContext at
            val part = File(at.path + ".part")
            try {
                // The preview of the screens carries a few files with it; a released app has none and asks the site.
                try { context.assets.open("novella/$name").use { from -> part.outputStream().use { from.copyTo(it) } } } catch (_: java.io.FileNotFoundException) { wire.fetch(DesktopQrProtocol.ORIGIN + "/novella/$name", part) }
                if (part.length() > 0 && part.renameTo(at)) at else null
            } catch (_: IOException) { part.delete(); null }
        }
    }
    fun ready(name: String): ImageBitmap? = seen.get(name)
    suspend fun picture(name: String): ImageBitmap? = seen.get(name) ?: withContext(Dispatchers.IO) {
        val at = file("$name.webp") ?: return@withContext null
        val drawn: Bitmap? = try { BitmapFactory.decodeFile(at.path) } catch (_: OutOfMemoryError) { null }
        if (drawn == null) { at.delete(); null } else drawn.asImageBitmap().also { it.prepareToDraw(); seen.put(name, it) }
    }
}

/** Music, the noise of a place, short sounds and the murmur of voices. */
internal class NovellaSounds(context: Context, private val files: NovellaFiles) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("novella", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val game: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val pool = SoundPool.Builder().setMaxStreams(7).setAudioAttributes(game).build()
    private val known = HashMap<String, Int>()
    private val waiting = HashMap<Int, Float>()
    private val circles = HashMap<String, Circle>()
    private var asked = HashMap<String, String>()
    private var quiet = false
    var loops: Map<String, Double> = emptyMap()
    var on by mutableStateOf(prefs.getBoolean("sound", true)); private set

    init { pool.setOnLoadCompleteListener { _, id, status -> waiting.remove(id)?.let { if (status == 0 && on && !quiet) pool.play(id, it, it, 1, 0, 1f) } } }

    /** A recording a little longer than its circle: before the end the same place begins again under it, so there is no seam. */
    private inner class Circle(private val at: File, private val length: Long, private val loud: Float) {
        private var now: MediaPlayer? = null
        private var next: MediaPlayer? = null
        private var level = 0f
        private var job: Job? = null
        private fun player(): MediaPlayer? = try { MediaPlayer().apply { setAudioAttributes(game); setDataSource(at.path); setVolume(0f, 0f); prepare() } } catch (_: Exception) { null }
        fun begin() { job = scope.launch {
            now = withContext(Dispatchers.IO) { player() }?.also { if (!quiet) it.start() }
            while (true) {
                delay(60)
                if (quiet) continue
                val goal = if (on && !quiet) loud else 0f
                level += ((goal - level) * .09f).let { if (kotlin.math.abs(goal - level) < .004f) goal - level else it }
                val live = now ?: break
                try {
                    val place = live.currentPosition.toLong()
                    val over = place - length
                    if (over >= 0 && next == null) next = withContext(Dispatchers.IO) { player() }?.also { it.seekTo((live.currentPosition - length).toInt().coerceAtLeast(0)); it.start() }
                    val part = if (next == null) 0f else ((live.currentPosition - length) / 1_100f).coerceIn(0f, 1f)
                    live.setVolume(level * (1 - part), level * (1 - part)); next?.setVolume(level * part, level * part)
                    if (part >= 1f || (next != null && !live.isPlaying)) { live.release(); now = next; next = null }
                } catch (_: IllegalStateException) { break }
            }
        } }
        fun pause(stop: Boolean) { try { for (one in listOfNotNull(now, next)) if (stop) { if (one.isPlaying) one.pause() } else one.start() } catch (_: IllegalStateException) { } }
        fun end() { job?.cancel(); scope.launch { try { for (step in 12 downTo 0) { val v = level * step / 12; now?.setVolume(v, v); next?.setVolume(0f, 0f); delay(70) } } catch (_: IllegalStateException) { } finally { drop() } } }
        fun drop() { job?.cancel(); now?.release(); next?.release(); now = null; next = null }
    }
    fun circle(kind: String, name: String) {
        if (asked[kind] == name) return
        asked[kind] = name
        circles.remove(kind)?.end()
        if (name.isEmpty()) return
        scope.launch {
            val at = files.file("$name.m4a") ?: run { if (asked[kind] == name) asked[kind] = ""; return@launch }
            if (asked[kind] == name) circles[kind] = Circle(at, ((loops[name] ?: 30.0) * 1_000).toLong(), if (kind == "m") .42f else .32f).also { it.begin() }
        }
    }
    fun once(name: String, loud: Float = .6f) {
        if (!on || quiet) return
        known[name]?.let { pool.play(it, loud, loud, 1, 0, 1f); return }
        scope.launch { val at = files.file("$name.m4a") ?: return@launch; if (name in known) return@launch; val id = pool.load(at.path, 1); known[name] = id; waiting[id] = loud }
    }
    /** A short breath of a voice while the words appear: made here, one for every height. */
    private val voices = mapOf("alisa" to 232, "elena" to 214, "anna" to 196, "sasha" to 330, "dmitry" to 112, "kirill" to 126, "viktor" to 96)
    private val hums = HashMap<String, Int>()
    fun warm() = scope.launch(Dispatchers.IO) { for ((who, height) in voices) { val at = File(app.cacheDir, "nv-hum-$height.wav"); if (at.length() == 0L) at.writeBytes(hum(height)); val id = pool.load(at.path, 1); withContext(Dispatchers.Main) { hums[who] = id } } }
    fun murmur(who: String) { if (on && !quiet) hums[who]?.let { val loud = .1f + Random.nextFloat() * .05f; pool.play(it, loud, loud, 0, 0, .92f + Random.nextFloat() * .18f) } }
    fun toggle() { on = !on; prefs.edit().putBoolean("sound", on).apply() }
    /** The screen is covered or left for a while. */
    fun rest(yes: Boolean) { quiet = yes; for (one in circles.values) one.pause(yes) }
    fun close() { for (one in circles.values) one.drop(); circles.clear(); scope.cancel(); pool.release() }

    companion object {
        internal fun hum(height: Int): ByteArray {
            val rate = 22_050; val count = rate * 80 / 1_000
            val out = ByteBuffer.allocate(44 + count * 2).order(ByteOrder.LITTLE_ENDIAN)
            out.put("RIFF".toByteArray()).putInt(36 + count * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(count * 2)
            for (at in 0 until count) { val t = at.toDouble() / rate; val shape = sin(PI * at / count)
                val wave = (1..7).sumOf { sin(2 * PI * height * it * t) * (if (it in 3..5) .5 else .22) / it }
                out.putShort((wave * shape * shape * 20_000).toInt().coerceIn(-32_000, 32_000).toShort()) }
            return out.array()
        }
    }
}
