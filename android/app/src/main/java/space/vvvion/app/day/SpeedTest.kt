package space.vvvion.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/** Null: not measured. Megabits a second and milliseconds. */
internal data class Speed(val down: Double? = null, val up: Double? = null, val ping: Double? = null, val jitter: Double? = null, /** The delay while the line is full. */ val loaded: Double? = null, /** What the test itself used, in bytes. */ val spent: Long = 0, val place: String = "")
internal class SpeedPlan(val streams: Int, val seconds: Int, val piece: Long, val down: Long, val up: Long)
internal val QUICK = SpeedPlan(2, 5, 2_000_000, 15_000_000, 8_000_000)
internal val PRECISE = SpeedPlan(6, 9, 25_000_000, 250_000_000, 120_000_000)

internal fun middle(all: List<Double>): Double { val sorted = all.sorted(); return if (sorted.isEmpty()) 0.0 else if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2 }
internal fun wobble(pings: List<Double>): Double? = if (pings.size < 2) null else pings.zipWithNext { a, b -> abs(b - a) }.average()
internal fun megabits(bytes: Long, ms: Double): Double = if (bytes > 0 && ms > 0) bytes * 8 / ms / 1_000 else 0.0
/** So many bytes by this moment. */
internal data class SpeedMark(val at: Double, val bytes: Long)
private fun List<SpeedMark>.by(until: Double) = lastOrNull { it.at <= until } ?: SpeedMark(0.0, 0)
/** The pace of a line without its first part, while it warms up. */
internal fun pace(marks: List<SpeedMark>): Double {
    val last = marks.lastOrNull()?.takeIf { it.at > 0 } ?: return 0.0
    val from = marks.by(minOf(1_500.0, last.at * .3))
    return if (last.at - from.at < 150) megabits(last.bytes, last.at) else megabits(last.bytes - from.bytes, last.at - from.at)
}
/** What the line is good for: 2 yes, 1 with breaks, 0 no. The same rules as on the site. */
internal fun goodFor(speed: Speed): Map<String, Int> {
    val down = speed.down ?: 0.0; val up = speed.up ?: 0.0; val shake = speed.jitter ?: 0.0
    val delay = maxOf(speed.ping ?: 999.0, (speed.loaded ?: speed.ping ?: 999.0) * .6)
    fun grade(yes: Boolean, almost: Boolean) = if (yes) 2 else if (almost) 1 else 0
    return linkedMapOf(
        "hd" to grade(down >= 8, down >= 4), "uhd" to grade(down >= 30, down >= 18),
        "calls" to grade(down >= 4 && up >= 3 && delay <= 150 && shake <= 40, down >= 1.5 && up >= 1 && delay <= 300),
        "games" to grade(delay <= 60 && shake <= 15 && down >= 5, delay <= 120 && down >= 2), "work" to grade(down >= 50 && up >= 10, down >= 20 && up >= 4),
    )
}

/** Measures the line to the nearest server of Cloudflare: the site is not in the way, so its own load changes nothing. */
internal class SpeedTest(private val origin: String = "https://speed.cloudflare.com") {
    // One request on a connection: several lines at once show what the network can do and not what one of them may.
    private val http = OkHttpClient.Builder().protocols(listOf(Protocol.HTTP_1_1)).connectionPool(ConnectionPool(8, 30, TimeUnit.SECONDS)).connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).writeTimeout(12, TimeUnit.SECONDS).build()
    /** Threads of its own, below the ones that draw the screen: on a small phone a full line used to leave no time for the picture. */
    private val work = java.util.concurrent.Executors.newCachedThreadPool { job -> Thread({ try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) } catch (_: RuntimeException) { }; job.run() }, "vv-speed").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val calls = ConcurrentHashMap.newKeySet<Call>()
    private var place = ""
    private fun <T> ask(request: Request, read: (okhttp3.Response) -> T): T {
        val call = http.newCall(request); calls += call
        try { return call.execute().use { if (!it.isSuccessful) throw IOException("${it.code}"); read(it) } } finally { calls -= call }
    }
    private fun once(): Double {
        val from = System.nanoTime()
        ask(Request.Builder().url("$origin/__down?bytes=0&n=$from").build()) { if (place.isEmpty()) place = listOf("cf-meta-city", "cf-meta-colo").mapNotNull { name -> it.header(name)?.trim()?.take(40)?.ifEmpty { null } }.joinToString(", "); it.body?.bytes() }
        return (System.nanoTime() - from) / 1e6
    }
    /** Stops at once, whatever is being sent. */
    fun stop() { for (call in calls) call.cancel() }

    /** [on] hears the phase ("ping", "down", "up"), what is known and the pace of this moment. */
    suspend fun run(plan: SpeedPlan, on: (String, Speed, Double?) -> Unit): Speed = withContext(work) {
        var now = Speed()
        try {
            val pings = mutableListOf<Double>()
            repeat(11) { turn ->
                currentCoroutineContext().ensureActive()
                val took = once()
                // The first one also opens the connection.
                if (turn > 0) { pings += took; now = now.copy(ping = middle(pings), jitter = wobble(pings), place = place); on("ping", now, null) }
            }
            for (phase in listOf("down", "up")) {
                now = line(phase, plan, now, on)
                on(phase, now, null)
            }
            now
        } finally { stop() }
    }
    private suspend fun line(phase: String, plan: SpeedPlan, before: Speed, on: (String, Speed, Double?) -> Unit): Speed = coroutineScope {
        val most = if (phase == "down") plan.down else plan.up
        val bytes = AtomicLong(); val asked = AtomicLong(); val over = AtomicBoolean()
        val from = System.nanoTime()
        fun at() = (System.nanoTime() - from) / 1e6
        fun took(more: Long) { if (bytes.addAndGet(more) >= most || at() >= plan.seconds * 1_000) over.set(true) }
        val marks = mutableListOf<SpeedMark>(); val delays = mutableListOf<Double>()
        fun next(): Speed { val value = pace(marks); return if (phase == "down") before.copy(down = value) else before.copy(up = value) }
        var failed: IOException? = null
        val lines = List(plan.streams) { async {
            try {
                while (isActive && !over.get()) {
                    val start = asked.getAndAdd(plan.piece); if (start >= most) break
                    val piece = minOf(plan.piece, most - start)
                    if (phase == "down") ask(Request.Builder().url("$origin/__down?bytes=$piece&n=${System.nanoTime()}").build()) { reply -> val buffer = ByteArray(64 * 1024); val stream = reply.body!!.byteStream(); while (!over.get()) { val count = stream.read(buffer); if (count < 0) break; took(count.toLong()) } }
                    else ask(Request.Builder().url("$origin/__up?n=${System.nanoTime()}").post(Noise(minOf(piece, 4_000_000), over, ::took)).build()) { it.body?.bytes() }
                }
            } catch (error: IOException) { if (!over.get()) failed = error }
        } }
        val beat = launch { while (isActive && !over.get()) { delay(450); if (!over.get()) try { delays += once() } catch (_: IOException) { } } }
        val watch = launch { while (isActive) { delay(200); val time = at(); val was = marks.by(time - 700); val count = bytes.get(); marks += SpeedMark(time, count); on(phase, next(), megabits(count - was.bytes, time - was.at)); if (time > plan.seconds * 1_000 + 400) { over.set(true); stop() } } }
        lines.awaitAll(); over.set(true)
        val end = at()
        stop(); beat.cancel(); watch.cancel(); beat.join(); watch.join()
        currentCoroutineContext().ensureActive()
        marks += SpeedMark(end, bytes.get())
        // One of the lines may be refused; the test fails only when nothing at all went through.
        if (bytes.get() == 0L) throw failed ?: IOException("nothing went through")
        next().copy(spent = before.spent + bytes.get(), loaded = if (delays.isEmpty()) before.loaded else maxOf(before.loaded ?: 0.0, middle(delays)))
    }
    private class Noise(private val size: Long, private val over: AtomicBoolean, private val took: (Long) -> Unit) : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength() = size
        override fun writeTo(sink: BufferedSink) {
            val piece = ByteArray(64 * 1024).also { java.util.Random().nextBytes(it) }
            var left = size
            while (left > 0) { if (over.get()) throw IOException("enough"); val count = minOf(left, piece.size.toLong()).toInt(); sink.write(piece, 0, count); sink.flush(); left -= count; took(count.toLong()) }
        }
    }
}

internal data class SpeedOnce(val at: Long, val down: Double, val up: Double, val ping: Double)
/** The test on the screen and the last results of this phone. */
internal class SpeedStore(private val scope: CoroutineScope, private val context: android.content.Context) {
    private val prefs = context.getSharedPreferences("speed", android.content.Context.MODE_PRIVATE)
    private val test = SpeedTest()
    private var job: kotlinx.coroutines.Job? = null
    /** "" before the first test, then "ping", "down", "up" and "done". */
    var phase by mutableStateOf(""); private set
    var speed by mutableStateOf(Speed()); private set
    var live by mutableStateOf<Double?>(null); private set
    var line by mutableStateOf<List<Pair<String, Double>>>(emptyList()); private set
    var problem by mutableStateOf<String?>(null); private set
    var precise by mutableStateOf(false)
    var past by mutableStateOf(read()); private set
    val busy get() = phase == "ping" || phase == "down" || phase == "up"
    /** The test is on the traffic of the phone: only the quick one is started without a question. */
    val metered get() = (context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
    fun start() {
        if (busy) return
        phase = "ping"; speed = Speed(); live = null; line = emptyList(); problem = null
        job = scope.launch {
            try {
                // The numbers change five times a second and only the last ones matter: a slow phone skips the ones it had no time to show.
                val news = kotlinx.coroutines.channels.Channel<Triple<String, Speed, Double?>>(kotlinx.coroutines.channels.Channel.CONFLATED)
                val show = launch { for ((now, next, pace) in news) if (busy) { phase = now; speed = next; live = pace; if (pace != null) line = line + (now to pace) } }
                speed = try { test.run(if (precise) PRECISE else QUICK) { now, next, pace -> news.trySend(Triple(now, next, pace)) } } finally { news.close(); show.cancel() }
                phase = "done"; live = null
                past = (listOf(SpeedOnce(System.currentTimeMillis(), speed.down ?: 0.0, speed.up ?: 0.0, speed.ping ?: 0.0)) + past).take(12)
                prefs.edit().putString("past", past.joinToString(";") { "${it.at},${it.down},${it.up},${it.ping}" }).apply()
                Buzz.done(context)
            } catch (_: IOException) { if (!isActive) return@launch; phase = ""; live = null; problem = tr("Сервер измерения не отвечает. Проверьте связь и попробуйте ещё раз.", "The test server does not answer. Check the connection and try again.", "Өлшеу сервері жауап бермейді. Байланысты тексеріңіз.") }
        }
    }
    fun stop() { job?.cancel(); test.stop(); phase = ""; live = null }
    /** Puts a finished test on the screen. */
    fun lay(done: Speed, trace: List<Pair<String, Double>>) { speed = done; line = trace; phase = "done" }
    fun forget() { past = emptyList(); prefs.edit().clear().apply() }
    private fun read(): List<SpeedOnce> = prefs.getString("past", "").orEmpty().split(';').mapNotNull { row -> val parts = row.split(','); if (parts.size != 4) null else SpeedOnce(parts[0].toLongOrNull() ?: return@mapNotNull null, parts[1].toDoubleOrNull() ?: 0.0, parts[2].toDoubleOrNull() ?: 0.0, parts[3].toDoubleOrNull() ?: 0.0) }
}
