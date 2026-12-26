package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The small HTML cards a model puts into its answer (```vvvion-card). The same short vocabulary as on the site (src/lib/ai/chat-cards.ts):
 * known tags, known classes, nothing else. The phone draws them itself, no page is involved.
 */
internal sealed interface CardNode {
    data class Words(val text: String) : CardNode
    data class Box(val tag: String, val looks: Set<String>, val children: List<CardNode>) : CardNode
}
private val CARD_TAGS = setOf("div", "section", "header", "footer", "h3", "h4", "p", "strong", "em", "small", "span", "ul", "ol", "li", "dl", "dt", "dd", "table", "caption", "thead", "tbody", "tfoot", "tr", "th", "td")
private val CARD_LOOKS = setOf("summary", "grid", "metric", "label", "value", "badge", "accent", "muted", "positive", "warning")
private val INLINE_TAGS = setOf("strong", "em", "small", "span")
private val ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0", "mdash" to "—", "ndash" to "–", "laquo" to "«", "raquo" to "»", "hellip" to "…", "middot" to "·", "bull" to "•", "times" to "×", "minus" to "−", "deg" to "°", "euro" to "€", "rarr" to "→", "larr" to "←", "uarr" to "↑", "darr" to "↓", "check" to "✓", "le" to "≤", "ge" to "≥", "ne" to "≠", "asymp" to "≈", "copy" to "©", "thinsp" to "\u2009", "ensp" to "\u2002")
private val ENTITY = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});")
private fun unescape(text: String) = ENTITY.replace(text) { m ->
    val name = m.groupValues[1]
    val code = if (name.startsWith("#x") || name.startsWith("#X")) name.drop(2).toIntOrNull(16) else if (name.startsWith("#")) name.drop(1).toIntOrNull() else null
    if (code != null) { if (code > 0 && Character.isValidCodePoint(code) && code !in 0xD800..0xDFFF) String(Character.toChars(code)) else "\uFFFD" } else ENTITIES[name] ?: m.value
}
private val CARD_TAG = Regex("<(/?)([A-Za-z][A-Za-z0-9]*)((?:[^<>\"']|\"[^\"]*\"|'[^']*')*?)(/?)>")
private val CARD_CLASS = Regex("^\\s*class\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'=<>`]+))\\s*$", RegexOption.IGNORE_CASE)

/** Null: the card asks for something outside of the vocabulary and is not shown. */
internal fun readCard(source: String): List<CardNode>? {
    if (source.isBlank() || source.length > 12_000 || source.toByteArray().size > 12_000) return null
    class Open(val tag: String, val looks: Set<String>) { val children = ArrayList<CardNode>() }
    val stack = ArrayList<Open>().apply { add(Open("", emptySet())) }
    var left = 160
    var words = false
    var boxes = false
    fun close() { val last = stack.removeAt(stack.size - 1); stack.last().children += CardNode.Box(last.tag, last.looks, last.children) }
    /** A new row or cell ends the one before it, as in every browser. */
    fun implied(tag: String) {
        fun shut(tags: Set<String>, stop: Set<String>) { while (stack.size > 1 && stack.indexOfLast { it.tag in tags } > stack.indexOfLast { it.tag in stop }) close() }
        when (tag) {
            "li" -> shut(setOf("li"), setOf("ul", "ol"))
            "dt", "dd" -> shut(setOf("dt", "dd"), setOf("dl"))
            "td", "th" -> shut(setOf("td", "th"), setOf("tr", "table"))
            "tr" -> shut(setOf("tr"), setOf("table", "thead", "tbody", "tfoot"))
            "thead", "tbody", "tfoot" -> shut(setOf("thead", "tbody", "tfoot", "caption"), setOf("table"))
        }
        if (tag !in INLINE_TAGS && stack.last().tag == "p") close()
    }
    val text = source.replace(Regex("<!--[\\s\\S]*?(-->|$)"), "")
    fun say(raw: String) {
        if (raw.isEmpty()) return
        val value = unescape(raw)
        if (value.isNotBlank()) words = true
        if (--left < 0) throw IllegalArgumentException()
        stack.last().children += CardNode.Words(value)
    }
    try {
        var at = 0
        while (at < text.length) {
            val open = text.indexOf('<', at)
            if (open < 0) { say(text.substring(at)); break }
            val next = text.getOrNull(open + 1)
            // "< 5" is a sign and not a tag.
            if (next == null || !(next.isLetter() || next == '/' || next == '!')) { say(text.substring(at, open + 1)); at = open + 1; continue }
            say(text.substring(at, open))
            val tag = CARD_TAG.matchAt(text, open) ?: return null
            at = tag.range.last + 1
            val name = tag.groupValues[2].lowercase()
            if (name == "br") { say("\n"); continue }
            if (name !in CARD_TAGS) return null
            if (tag.groupValues[1] == "/") { val from = stack.indexOfLast { it.tag == name }; if (from > 0) while (stack.size > from) close(); continue }
            val looks = tag.groupValues[3].trim().let { raw -> if (raw.isEmpty()) emptySet() else CARD_CLASS.matchEntire(raw)?.let { m -> (m.groupValues[1] + m.groupValues[2] + m.groupValues[3]).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet() } ?: return null }
            if (looks.size > 4 || looks.any { it !in CARD_LOOKS }) return null
            implied(name)
            if (--left < 0 || stack.size > 11) return null
            boxes = true
            stack += Open(name, looks)
        }
    } catch (_: IllegalArgumentException) { return null }
    while (stack.size > 1) close()
    return if (words && boxes) stack[0].children else null
}

@Composable
internal fun InlineCard(html: String, closed: Boolean, overflow: Boolean, live: Boolean) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(16.dp)
    val nodes = remember(html, closed, overflow) { if (closed && !overflow) readCard(html) else null }
    if (nodes == null) {
        Row(Modifier.fillMaxWidth().clip(shape).background(p.elev).border(1.dp, p.line, shape).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (!closed && live && !overflow) { Spinner(18.dp); Text(tr("Готовлю карточку…", "Preparing the visual…", "Көрнекі блок дайындалып жатыр…"), color = p.muted, fontSize = 14.sp) }
            else Text(tr("Карточка недоступна", "Inline visual unavailable", "Көрнекі блок қолжетімсіз"), color = p.muted, fontSize = 14.sp)
        }
        return
    }
    Column(Modifier.fillMaxWidth().clip(shape).background(p.elev).border(1.dp, p.line, shape).padding(15.dp), Arrangement.spacedBy(9.dp)) { Flow(nodes, TextStyle(color = p.fg, fontSize = 15.sp, lineHeight = 22.5.sp)) }
}

private fun inline(node: CardNode): Boolean = node is CardNode.Words || node is CardNode.Box && node.tag in INLINE_TAGS && "metric" !in node.looks && "grid" !in node.looks && "summary" !in node.looks && node.children.all(::inline)
/** Blocks one under another; words and small marks between them make a line of text together. */
@Composable
private fun Flow(nodes: List<CardNode>, style: TextStyle) {
    val run = ArrayList<CardNode>()
    val parts = ArrayList<Any>()
    fun end() { if (run.any { it !is CardNode.Words || it.text.isNotBlank() }) parts.add(run.toList()); run.clear() }
    for (node in nodes) if (inline(node) && !(node is CardNode.Box && ("label" in node.looks || "value" in node.looks))) run += node else { end(); parts.add(node) }
    end()
    for (part in parts) if (part is List<*>) { @Suppress("UNCHECKED_CAST") Line(part as List<CardNode>, style) } else Block(part as CardNode.Box, style)
}
@Composable
private fun tone(looks: Set<String>, style: TextStyle): TextStyle {
    val p = LocalPalette.current
    val color = when { "accent" in looks -> p.accentText; "positive" in looks -> p.ok; "warning" in looks -> p.danger; "muted" in looks || "label" in looks -> p.muted; else -> style.color }
    return when {
        "value" in looks -> style.copy(color = color, fontSize = 18.7.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
        "label" in looks -> style.copy(color = color, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
        else -> style.copy(color = color)
    }
}
@Composable
private fun Line(nodes: List<CardNode>, style: TextStyle, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    // A mark on its own is a small plate, inside of a text it is a tinted word.
    val lonely = nodes.filter { it !is CardNode.Words || it.text.isNotBlank() }
    if (lonely.isNotEmpty() && lonely.all { it is CardNode.Box && "badge" in it.looks }) {
        FlowRow(modifier, Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { for (badge in lonely) Text(words((badge as CardNode.Box).children, p), Modifier.clip(RoundedCornerShape(8.dp)).background(p.subtle).padding(horizontal = 9.dp, vertical = 3.dp), style = tone(badge.looks, style.copy(fontSize = 12.5.sp, lineHeight = 17.sp))) }
        return
    }
    val text = remember(nodes, p) { trim(words(nodes, p)) }
    if (text.isNotEmpty()) Text(text, modifier, style = style)
}
private fun trim(text: AnnotatedString): AnnotatedString { val from = text.indexOfFirst { !it.isWhitespace() }; return if (from < 0) AnnotatedString("") else text.subSequence(from, text.indexOfLast { !it.isWhitespace() } + 1) }
private fun words(nodes: List<CardNode>, p: ChatPalette): AnnotatedString = buildAnnotatedString {
    fun put(node: CardNode) {
        when (node) {
            is CardNode.Words -> { val text = node.text.replace(Regex("[ \\t\\r]*\\n[ \\t\\r]*"), if (node.text == "\n") "\n" else " ").replace(Regex(" {2,}"), " "); append(if (text.startsWith(" ") && (length == 0 || toAnnotatedString().last().isWhitespace())) text.drop(1) else text) }
            is CardNode.Box -> {
                val looks = node.looks
                val color = when { "accent" in looks -> p.accentText; "positive" in looks -> p.ok; "warning" in looks -> p.danger; "muted" in looks || "label" in looks -> p.muted; else -> Color.Unspecified }
                val style = SpanStyle(color = color, fontWeight = if (node.tag == "strong" || "value" in looks) FontWeight.SemiBold else null, fontStyle = if (node.tag == "em") FontStyle.Italic else null, fontSize = if (node.tag == "small" || "badge" in looks) .84.em2 else TextUnit.Unspecified, background = if ("badge" in looks) p.subtle else Color.Unspecified)
                withStyle(style) { if ("badge" in looks) append("\u00A0"); node.children.forEach(::put); if ("badge" in looks) append("\u00A0") }
            }
        }
    }
    nodes.forEach(::put)
}
private val Double.em2 get() = TextUnit(toFloat(), androidx.compose.ui.unit.TextUnitType.Em)

@Composable
private fun Block(node: CardNode.Box, base: TextStyle) {
    val p = LocalPalette.current
    val style = tone(node.looks, base)
    val content = node.children
    val boxes = content.filterIsInstance<CardNode.Box>()
    @Composable fun body() = when (node.tag) {
        "h3" -> Line(content, style.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold), Modifier.semantics { heading() })
        "h4" -> Line(content, style.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold), Modifier.semantics { heading() })
        "strong" -> Flow(content, style.copy(fontWeight = FontWeight.SemiBold))
        "small" -> Flow(content, style.copy(fontSize = 13.sp, lineHeight = 18.sp))
        "ul", "ol" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { boxes.filter { it.tag == "li" }.forEachIndexed { at, item -> Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(if (node.tag == "ol") "${at + 1}." else "•", style = style.copy(color = p.accentText, fontWeight = FontWeight.SemiBold))
            Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) { Flow(item.children, tone(item.looks, style)) }
        } } }
        "dl" -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { for (item in boxes) if (item.tag == "dt") Line(item.children, tone(item.looks, style).let { if ("label" in item.looks) it else it.copy(fontWeight = FontWeight.SemiBold) }) else Box(Modifier.padding(start = 14.dp, bottom = 4.dp)) { Column { Flow(item.children, tone(item.looks, style)) } } }
        "table" -> CardTable(node, style)
        else -> Flow(content, style)
    }
    when {
        "summary" in node.looks -> Column(Modifier.fillMaxWidth().drawBehind { drawRect(p.accent, Offset.Zero, Size(2.dp.toPx(), size.height)) }.padding(start = 13.dp), Arrangement.spacedBy(9.dp)) { body() }
        "grid" in node.looks -> CardGrid(boxes, style)
        "metric" in node.looks -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(p.bg).border(1.dp, p.line, RoundedCornerShape(11.dp)).padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(2.dp)) { body() }
        else -> Column(verticalArrangement = Arrangement.spacedBy(if (node.tag == "div" || node.tag == "section") 9.dp else 3.dp)) { body() }
    }
}
/** As many columns as fit, each at least 128 dp wide. */
@Composable
private fun CardGrid(items: List<CardNode.Box>, style: TextStyle) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val columns = ((maxWidth + 9.dp) / 137.dp).toInt().coerceIn(1, maxOf(1, items.size))
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) { for (row in items.chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(9.dp)) {
        for (item in row) Box(Modifier.weight(1f).fillMaxHeight()) { Block(item, style) }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    } }
}
@Composable
private fun CardTable(table: CardNode.Box, style: TextStyle) {
    val p = LocalPalette.current
    fun rows(node: CardNode.Box): List<CardNode.Box> = node.children.filterIsInstance<CardNode.Box>().flatMap { if (it.tag == "tr") listOf(it) else if (it.tag == "caption") emptyList() else rows(it) }
    val all = rows(table).map { row -> row.children.filterIsInstance<CardNode.Box>().filter { it.tag == "td" || it.tag == "th" } }.filter { it.isNotEmpty() }
    val count = all.maxOfOrNull { it.size } ?: return
    // The width of a column follows its longest cell, within the bounds of the site: 4 to 20 rem.
    val widths = List(count) { at -> (all.maxOf { row -> row.getOrNull(at)?.let { words(it.children, p).trim().length } ?: 0 } * 8 + 26).coerceIn(64, 240) }
    val shape = RoundedCornerShape(12.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spare = maxOf(1f, (maxWidth.value - 2) / widths.sum())
        Column(Modifier.clip(shape).border(1.dp, p.line, shape).horizontalScroll(rememberScrollState())) {
            table.children.filterIsInstance<CardNode.Box>().firstOrNull { it.tag == "caption" }?.let { Line(it.children, style.copy(color = p.muted, fontSize = 13.sp), Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) }
            for (row in all) Row(Modifier.height(IntrinsicSize.Min).drawBehind { drawLine(p.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }) {
                for (at in 0 until count) { val cell = row.getOrNull(at); val head = cell?.tag == "th"
                    Box(Modifier.width((widths[at] * spare).dp).fillMaxHeight().background(if (head) p.subtle else Color.Transparent).padding(horizontal = 10.dp, vertical = 8.dp)) { if (cell != null) Column { Flow(cell.children, tone(cell.looks, style.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = if (head) FontWeight.SemiBold else FontWeight.Normal))) } } }
            }
        }
    }
}
