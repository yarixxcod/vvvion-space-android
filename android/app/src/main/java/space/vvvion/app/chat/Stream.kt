package space.vvvion.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.ConcurrentHashMap

/** How a file goes. [speed]: bytes a second, 0 until it is known. */
internal data class Going(val sent: Long, val total: Long, val waiting: Boolean = false, val speed: Long = 0) { val part get() = if (total > 0) (sent.toFloat() / total).coerceIn(0f, 1f) else 1f }
internal const val STREAM_PIECE = 8L * 1024 * 1024
private val RESTS = longArrayOf(600, 1_500, 3_000, 6_000, 12_000, 20_000, 30_000, 30_000)
/** The same piece may be accepted a little later. A full disk (507) or a refusal is final. */
internal val WireError.passing get() = (offline && status != 507) || status == 408 || status == 409 || status == 429

/** Speed over the last seconds: one slow moment does not shake the number. */
internal class StreamPace(private val window: Long = 4_000) {
    private val marks = ArrayDeque<Pair<Long, Long>>()
    fun at(now: Long, sent: Long): Long {
        marks.addLast(now to sent)
        while (marks.size > 2 && now - marks.first().first > window) marks.removeFirst()
        val (first, began) = marks.first()
        return if (now - first < 400) 0 else ((sent - began).coerceAtLeast(0) * 1_000 / (now - first))
    }
    fun rest() = marks.clear()
}

/** Sends a file without stops: while one piece waits for its answer, the next one is already on the way.
 *  [carry] sends bytes from an offset, tells how many have left, and calls "left" when all of them have. [have] asks how much the server holds. */
internal suspend fun streamOut(
    size: Long, from: Long = 0, piece: Long = STREAM_PIECE, ahead: Int = 3, rests: LongArray = RESTS, have: suspend () -> Long?,
    carry: suspend (offset: Long, length: Long, onBytes: (Long) -> Unit, left: () -> Unit) -> Unit, onGoing: (Going) -> Unit,
) {
    var done = from
    var shown = from
    var fails = 0
    val pace = StreamPace()
    onGoing(Going(shown, size))
    while (done < size) {
        val began = done
        val wires = ConcurrentHashMap<Long, Long>()
        val problem = try {
            coroutineScope {
                val eye = launch { while (true) { delay(200); val now = began + wires.values.sum(); shown = maxOf(shown, now).coerceAtMost(size); onGoing(Going(shown, size, speed = pace.at(System.nanoTime() / 1_000_000, now))) } }
                coroutineScope {
                    val room = Semaphore(ahead)
                    var next = began
                    while (next < size) {
                        room.acquire()
                        val at = next
                        val length = minOf(piece, size - at)
                        next += length
                        val left = CompletableDeferred<Unit>()
                        launch {
                            try { carry(at, length, { wires[at] = it.coerceAtMost(length) }, { left.complete(Unit) }); wires[at] = length; fails = 0 }
                            finally { left.complete(Unit); room.release() }
                        }
                        // Only one piece is on the wire at a time, so the connection is never shared and never idle.
                        left.await()
                    }
                }
                eye.cancel()
            }
            null
        } catch (error: WireError) { error }
        if (problem == null) { done = size; break }
        if (!problem.passing || fails >= rests.size) throw problem
        pace.rest()
        onGoing(Going(shown, size, waiting = true))
        delay(rests[fails])
        fails++
        have()?.let { got -> if (got > done) fails = 0; done = got.coerceIn(0, size); shown = done }
    }
    onGoing(Going(size, size))
}
