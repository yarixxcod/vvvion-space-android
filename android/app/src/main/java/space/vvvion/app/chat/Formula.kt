package space.vvvion.app

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable

/*
 * Formulas between $ $, $$ $$, \( \) and \[ \]. They are taken out before the text is read as Markdown, by the rules of the site
 * (src/lib/ai/math.ts), and kept inside of it between marks nobody types.
 */
internal const val MATH_IN = '\uE000'
internal const val MATH_END = '\uE001'
internal const val MATH_ROW = '\uE002'
private const val LINE = '\uE003'
private const val BAR = '\uE004'
private fun hide(tex: String) = tex.replace('\n', LINE).replace('|', BAR)
internal fun showTex(kept: String) = kept.replace(LINE, '\n').replace(BAR, '|')
internal val MATH_MARK = Regex("$MATH_IN([^$MATH_END]*)$MATH_END")

private val COMMAND = Regex("\\\\[a-zA-Z!,:;/%&#]|[\\^_]|\\{[.,]\\}")
private val LETTER = Regex("^(?:[A-Za-z]|[\u0370-\u03ff])$")
private val SIGN = Regex("[=≠≈+×÷*/<≤>≥−-]")
private val ALGEBRA = Regex("^(?:\\s*(?:[A-Za-z\u0370-\u03ff]{1,3}|\\d+(?:[.,]\\d+)?|[=≠≈+×÷*/<≤>≥−-]|[()\\[\\]])\\s*)+$")
private fun looksLikeMath(body: String): Boolean {
    val tex = body.trim()
    if (tex.isEmpty() || tex.length > 500) return false
    if (COMMAND.containsMatchIn(tex) || LETTER.matches(tex)) return true
    // Prices are prose: algebra has a letter, a sign and does not end with the sign.
    return tex.any { it in 'A'..'Z' || it in 'a'..'z' || it in '\u0370'..'\u03ff' } && SIGN.containsMatchIn(tex) && ALGEBRA.matches(tex) && !SIGN.matches(tex.takeLast(1))
}
private val SCRIPT = Regex("([_^])\\s*(\\\\(?:text|textrm|textnormal|mathrm|mathbf|mathit|operatorname)\\s*\\{[^{}]*\\})")
private fun tidy(raw: String, row: Boolean): String {
    val body = SCRIPT.replace(raw.trim()) { it.groupValues[1] + "{" + it.groupValues[2] + "}" }
    if (!row || "\\begin" in body) return body
    val lines = body.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    val rows = if (lines.size > 1 && "\\\\" !in body) lines.joinToString(" \\\\\n") else body
    return if ("\\\\" !in rows) body else "\\begin{aligned}\n$rows\n\\end{aligned}"
}
private fun escaped(text: String, at: Int): Boolean { var from = at; while (from > 0 && text[from - 1] == '\\') from--; return (at - from) % 2 != 0 }

private fun takeOutside(source: String, out: StringBuilder) {
    var last = 0
    var at = 0
    while (at < source.length) {
        val c = source[at]
        val next = source.getOrNull(at + 1)
        val dollar = c == '$'
        if (!(dollar || c == '\\' && (next == '(' || next == '[')) || escaped(source, at)) { at++; continue }
        val row = if (dollar) next == '$' else next == '['
        val open = if (dollar && !row) 1 else 2
        val close = if (dollar) (if (row) "$$" else "$") else if (row) "\\]" else "\\)"
        val from = at + open
        val bound = minOf(source.length, from + if (row) 16_000 else 500)
        var end = source.indexOf(close, from)
        while (end in 0 until bound && escaped(source, end)) end = source.indexOf(close, end + close.length)
        if (end < 0 || end > bound) { at += open; continue }
        val body = source.substring(from, end)
        val after = source.getOrNull(end + close.length)
        if (body.none { it.isLetterOrDigit() || it == '\\' } || dollar && !row && ('\n' in body || after?.isDigit() == true || after == '$' || !looksLikeMath(body))) { at += open; continue }
        out.append(source, last, at)
        if (row) out.append("\n\n").append(MATH_ROW).append(hide(tidy(body, true))).append(MATH_END).append("\n\n") else out.append(MATH_IN).append(hide(tidy(body, false))).append(MATH_END)
        last = end + close.length
        at = last
    }
    out.append(source, last, source.length)
}
private val TICKS = Regex("`+")
private fun takeInline(source: String, out: StringBuilder) {
    val marks = TICKS.findAll(source).toList()
    var from = 0
    var at = 0
    while (at < marks.size) {
        val open = marks[at]
        val pair = (at + 1 until marks.size).firstOrNull { marks[it].value.length == open.value.length }
        if (pair == null || escaped(source, open.range.first)) { at++; continue }
        takeOutside(source.substring(from, open.range.first), out)
        out.append(source, open.range.first, marks[pair].range.last + 1)
        from = marks[pair].range.last + 1
        at = pair + 1
    }
    takeOutside(source.substring(from), out)
}
private val FENCE = Regex("^[ \\t]*(?:(?:[-+*]|\\d+[.)])[ \\t]+)?(`{3,}|~{3,})([^\\n]*)")
/** Code stays as it is, also a fence that is still being written. */
internal fun prepareMath(source: String): String {
    if ('$' !in source && "\\(" !in source && "\\[" !in source) return source
    val out = StringBuilder(source.length + 64)
    val buffer = StringBuilder()
    var fence = ""
    for (line in source.splitToSequence('\n').map { it + "\n" }) {
        val mark = FENCE.find(line)
        if (fence.isNotEmpty()) {
            out.append(line)
            if (mark != null && mark.groupValues[1][0] == fence[0] && mark.groupValues[1].length >= fence.length && mark.groupValues[2].isBlank()) fence = ""
        } else if (mark != null && !(mark.groupValues[1][0] == '`' && '`' in mark.groupValues[2])) {
            takeInline(buffer.toString(), out); buffer.clear()
            out.append(line); fence = mark.groupValues[1]
        } else buffer.append(line)
    }
    takeInline(buffer.toString(), out)
    return out.toString().removeSuffix("\n")
}

/** Drawn formulas, kept: a long answer is laid out many times while it is written. */
internal object Formulas {
    private class Made(val art: JLatexMathDrawable?)
    private val made = LruCache<String, Made>(220)
    @Volatile private var ready = false
    @Synchronized fun of(context: Context, tex: String, size: Float, color: Int): JLatexMathDrawable? {
        val key = "$size:$color:$tex"
        made.get(key)?.let { return it.art }
        // A formula with a mistake, or a command the drawing does not know: its text is shown instead.
        val art = try { if (!ready) { JLatexMathAndroid.init(context.applicationContext); ready = true }; JLatexMathDrawable.builder(tex).textSize(size).color(color).build() } catch (_: RuntimeException) { null } catch (_: LinkageError) { null }
        made.put(key, Made(art))
        return art
    }
}
@Composable
internal fun FormulaRow(tex: String) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val size = with(LocalDensity.current) { 18.sp.toPx() }
    val art = remember(tex, size, p.fg) { Formulas.of(context, tex, size, p.fg.toArgb()) }
    if (art == null) { Text(tex, fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, lineHeight = 20.sp, color = p.muted); return }
    Box(Modifier.fillMaxWidth(), Alignment.Center) { Box(Modifier.horizontalScroll(rememberScrollState())) { Drawing(art, tex) } }
}
@Composable
private fun Drawing(art: JLatexMathDrawable, tex: String) = with(LocalDensity.current) {
    Canvas(Modifier.size(art.intrinsicWidth.toDp(), art.intrinsicHeight.toDp()).semantics { contentDescription = tex }) { drawIntoCanvas { art.setBounds(0, 0, art.intrinsicWidth, art.intrinsicHeight); art.draw(it.nativeCanvas) } }
}
/** The formulas inside of a line of text, by their TeX. */
@Composable
internal fun inlineFormulas(raw: String, size: Float): Map<String, InlineTextContent> {
    if (MATH_IN !in raw) return emptyMap()
    val p = LocalPalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    return remember(raw, size, p.fg, density) {
        MATH_MARK.findAll(raw).map { it.groupValues[1] }.distinct().mapNotNull { kept ->
            val tex = showTex(kept)
            val art = Formulas.of(context, tex, with(density) { (size * 1.05f).sp.toPx() }, p.fg.toArgb()) ?: return@mapNotNull null
            with(density) { ("f:$kept") to InlineTextContent(Placeholder(art.intrinsicWidth.toSp(), art.intrinsicHeight.toSp(), PlaceholderVerticalAlign.TextCenter)) { Drawing(art, tex) } }
        }.toMap()
    }
}
