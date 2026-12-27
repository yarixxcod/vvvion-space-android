package space.vvvion.app

import androidx.compose.runtime.*
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/*
 * An answer as the eye sees it. The network brings text in uneven pieces: nothing for half a second, then forty words at once. The screen
 * does not follow the pieces. It writes at an even pace that depends on how much is waiting, and the vibration follows the written words.
 */

/** How fast the waiting text is written. Pure arithmetic: tested without a screen. */
internal class Pace(start: Int = 0) {
    private var at = start.toFloat()
    private var speed = 0f
    val shown get() = at.toInt()
    fun jump(to: Int) { if (to > at) at = to.toFloat() }
    /** [seconds] have passed, [total] signs are here. [ended]: nothing more will come, the rest should not take long. */
    fun step(total: Int, seconds: Float, ended: Boolean): Int {
        if (at >= total) { at = total.toFloat(); speed *= .8f; return total }
        // While more may come the last signs are not hurried: the pause between two pieces is written over.
        val wanted = maxOf(if (ended) 60f else 13f, (total - at) / if (ended) .32f else .55f)
        // The speed itself changes softly, so a big piece does not make a jerk.
        speed += (wanted - speed) * (1f - kotlin.math.exp(-seconds / .15f))
        at = minOf(total.toFloat(), at + speed * seconds)
        return at.toInt()
    }
}

/** Blocks of an answer that grows. What stands above the last empty line does not change any more, so only the tail is read again. */
internal class GrowingMarkdown {
    private var solid = ""
    private val done = ArrayList<ChatBlock>()
    fun read(text: String, live: Boolean): List<ChatBlock> {
        if (text.contains("<Step", true)) { solid = ""; done.clear(); return parseChatMarkdown(text) }
        if (!text.startsWith(solid)) { solid = ""; done.clear() }
        val edge = lastEdge(text, solid.length)
        if (edge > solid.length) { done += parseChatMarkdown(text.substring(solid.length, edge)); solid = text.substring(0, edge) }
        val tail = text.substring(solid.length)
        val out = done + parseChatMarkdown(if (live) soften(tail) else tail)
        // Four cards in one answer are enough, as on the site.
        var cards = 0
        return if (out.count { it is ChatBlock.Card } <= 4) out else out.map { if (it is ChatBlock.Card && ++cards > 4) it.copy(overflow = true) else it }
    }
    /** Where the last finished part ends: after an empty line outside of code and formulas. */
    private fun lastEdge(text: String, from: Int): Int {
        var fence = ""
        var best = from
        var at = from
        while (at < text.length) {
            val end = text.indexOf('\n', at)
            if (end < 0) break
            val line = text.substring(at, end).trim()
            val mark = line.takeWhile { it == '`' || it == '~' }.takeIf { it.length >= 3 && it.all { sign -> sign == it[0] } }
            if (fence.isEmpty()) { if (mark != null) fence = mark else if (line.isEmpty() && whole(text, best, at)) best = end + 1 }
            else if (mark != null && mark[0] == fence[0] && mark.length >= fence.length && mark.length == line.length) fence = ""
            at = end + 1
        }
        return best
    }
    private fun whole(text: String, from: Int, to: Int): Boolean {
        val part = text.substring(from, to)
        return part.windowed(2).count { it == "$$" } % 2 == 0 && part.split("\\[").size == part.split("\\]").size
    }
}

private val HALF_MARK = Regex("^\\s*(?:#{1,6}|[-+*]|\\d{1,6}[.)]?|>|`{1,3}\\w*|~{1,3}\\w*|\\*{1,3}|_{1,3}|\\[ ?x?\\]?|[-+*]\\s+\\[?[ x]?\\]?)\\s*$")
/** The last line of a text that is still being written, without half of a sign: no bare asterisks, no tail of a link, no half of a table. */
internal fun soften(tail: String): String {
    val lines = tail.split('\n').toMutableList()
    var fence = ""
    for ((index, line) in lines.withIndex()) {
        val clean = line.trim()
        val mark = clean.takeWhile { it == '`' || it == '~' }.takeIf { it.length >= 3 }
        if (fence.isEmpty()) { if (mark != null) { if (index == lines.lastIndex) return lines.dropLast(1).joinToString("\n"); fence = mark } }
        else if (mark != null && mark[0] == fence[0] && mark.length >= fence.length && mark.length == clean.length) fence = ""
    }
    val last = lines.last()
    // Inside of code only a half of its closing mark is hidden.
    if (fence.isNotEmpty()) return if (last.isNotBlank() && last.trim().all { it == fence[0] }) lines.dropLast(1).joinToString("\n") else tail
    // A formula appears when it is whole.
    for ((open, close) in listOf("\\[" to "\\]", "\\(" to "\\)")) { val from = tail.lastIndexOf(open); if (from >= 0 && tail.indexOf(close, from) < 0) return soften(tail.substring(0, from).trimEnd()) }
    if ((tail.split("$$").size - 1) % 2 == 1) return soften(tail.substring(0, tail.lastIndexOf("$$")).trimEnd())
    if (HALF_MARK.matches(last)) return lines.dropLast(1).joinToString("\n")
    if (last.trimStart().startsWith("|")) {
        val rows = lines.takeLastWhile { it.trimStart().startsWith("|") }
        val ruled = rows.size >= 2 && Regex("^\\|?[\\s:|-]*-{3,}[\\s:|-]*\\|?$").matches(rows[1].trim())
        val wide = rows[0].count { it == '|' }
        // The names of the columns wait for the line under them.
        if (!ruled || rows.size == 2 && rows[1].count { it == '|' } < wide) return lines.dropLast(rows.size).joinToString("\n")
        if (rows.size > 2) lines[lines.lastIndex] = last + " |".repeat((wide - last.count { it == '|' }).coerceAtLeast(0))
        return lines.joinToString("\n")
    }
    lines[lines.lastIndex] = softLine(last)
    return lines.joinToString("\n")
}
private fun softLine(raw: String): String {
    var line = raw.replace(Regex("\\[\\[[^\\]\\n]*]?$"), "").replace(Regex("!\\[[^\\]\\n]*(?:](?:\\([^)\\s]*)?)?$"), "")
        .replace(Regex("(?<!\\\\)\\[([^\\[\\]\\n]{1,256})](?:\\([^)\\s]*)?$"), "$1").replace(Regex("(?<!\\\\)\\[([^\\[\\]\\n]*)$"), "$1")
    val dollar = line.lastIndexOf('$')
    if (dollar >= 0 && line.count { it == '$' } % 2 == 1 && line.getOrNull(dollar + 1)?.let { !it.isDigit() && !it.isWhitespace() } != false) line = line.substring(0, dollar).trimEnd()
    // Code first: signs inside of it are not marks.
    if (line.count { it == '`' } % 2 == 1) return if (line.endsWith("`")) line.dropLast(1) else "$line`"
    for (mark in listOf("**", "__", "~~")) {
        val count = line.split(mark).size - 1
        if (count % 2 == 1) line = if (line.endsWith(mark)) line.dropLast(2) else line.trimEnd(mark[0]).trimEnd() + mark
    }
    val alone = line.replace("**", "")
    if (alone.count { it == '*' } % 2 == 1 && Regex("(?<![\\w*])\\*\\S").containsMatchIn(alone)) line = if (line.endsWith("*") && !line.endsWith("**")) line.dropLast(1) else "$line*"
    return line
}

/** A card with a question or a drawing of the model is not read sign by sign: the text jumps over it. */
internal fun leap(text: String, at: Int): Int {
    val open = text.lastIndexOf("```vvvion-", at)
    if (open < 0) return at
    val close = text.indexOf("\n```", open + 3)
    return if (close < 0) text.length else if (at < close + 4) minOf(text.length, close + 4) else at
}

/** Blocks that were already read once: scrolling back to an answer does not read it again. */
internal object ReadBlocks {
    private val kept = object : LinkedHashMap<String, List<ChatBlock>>(64, .75f, true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<ChatBlock>>?) = size > 80 }
    @Synchronized fun get(text: String): List<ChatBlock>? = kept[text]
    @Synchronized fun put(text: String, blocks: List<ChatBlock>) { kept[text] = blocks }
    fun read(text: String) = get(text) ?: parseChatMarkdown(text).also { put(text, it) }
}

/** A part of an answer ready to be drawn. */
@Immutable internal class LivePart(val piece: AnswerPiece, val blocks: List<ChatBlock> = emptyList())
internal class LiveReader {
    private val books = ArrayList<GrowingMarkdown>()
    fun read(text: String, live: Boolean): List<LivePart> {
        val pieces = answerPieces(text)
        return pieces.mapIndexed { index, piece ->
            while (books.size <= index) books += GrowingMarkdown()
            if (piece is AnswerPiece.Words) LivePart(piece, books[index].read(piece.text, live && index == pieces.lastIndex).also { if (!live) ReadBlocks.put(piece.text, it) }) else LivePart(piece)
        }
    }
}
internal fun readyParts(text: String): List<LivePart> = answerPieces(text).map { if (it is AnswerPiece.Words) LivePart(it, ReadBlocks.read(it.text)) else LivePart(it) }

@Stable
internal class Reveal(turn: AiTurn) {
    internal val pace = Pace(turn.text.length)
    internal val reader = LiveReader()
    /** The text is still being written on the screen; the network may have finished long ago. */
    var writing by mutableStateOf(turn.live)
    var parts by mutableStateOf<List<LivePart>>(emptyList())
    /** The text the last [parts] were made of. */
    var whole = ""
    /** How many of the last signs are still coming out of the background. */
    var edge by mutableIntStateOf(0)
}
internal const val SOFT_EDGE = 16

/** Writes the text of a turn. A turn that came whole is shown whole. */
@Composable
internal fun rememberReveal(turn: AiTurn): Reveal {
    val reveal = remember(turn.id) { Reveal(turn) }
    val now by rememberUpdatedState(turn)
    val context = LocalContext.current
    if (turn.live) SideEffect { if (!reveal.writing) reveal.writing = true }
    LaunchedEffect(reveal, reveal.writing) {
        if (!reveal.writing) return@LaunchedEffect
        val still = currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f
        var last = 0L
        var drawn = -1
        while (true) {
            val here = now
            if (reveal.pace.shown >= here.text.length && drawn == here.text.length) {
                if (!here.live && reveal.edge == 0) break
                // Everything is written: the last signs settle, then the next piece is waited for.
                if (reveal.edge > 0) { withFrameNanos { }; withFrameNanos { }; reveal.edge = (reveal.edge - 2).coerceAtLeast(0) } else { snapshotFlow { now }.first { !it.live || it.text.length != drawn }; last = 0L }
                continue
            }
            val time = withFrameNanos { it }
            if (last == 0L) { last = time; if (drawn >= 0) continue }
            val passed = (time - last) / 1_000_000_000f
            // Some forty steps a second are smooth for the eye and leave time for scrolling.
            if (drawn >= 0 && passed < .02f) continue
            last = time
            val text = here.text
            if (still) reveal.pace.jump(text.length)
            var shown = reveal.pace.step(text.length, passed.coerceIn(0f, .06f), !here.live)
            val far = leap(text, shown)
            if (far > shown) { reveal.pace.jump(far); shown = far }
            if (shown in 1 until text.length && text[shown - 1].isHighSurrogate()) shown--
            if (shown == drawn) continue
            val whole = shown == text.length && !here.live
            val parts = withContext(Dispatchers.Default) { reveal.reader.read(text.substring(0, shown), !whole) }
            // A word has just appeared: that is what the finger feels.
            if (drawn in 0 until shown && shown - drawn < 400 && (drawn until shown).any { text[it].isWhitespace() && it > 0 && !text[it - 1].isWhitespace() }) Buzz.typing(context)
            drawn = shown
            reveal.parts = parts
            reveal.edge = if (still) 0 else SOFT_EDGE
        }
        val text = now.text
        reveal.parts = withContext(Dispatchers.Default) { reveal.reader.read(text, false) }
        reveal.whole = text
        reveal.writing = false
    }
    return reveal
}
