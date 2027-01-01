package space.vvvion.app

import android.graphics.Shader
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A post as the server cleaned it: words and marks with their look. Colours are "#aarrggbb" or a token of the theme ("@accent"). */
internal sealed interface PostNode {
    data class Words(val text: String) : PostNode
    data class Mark(val tag: String, val look: PostLook?, val kids: List<PostNode>, val href: String?, val src: String?, val alt: String, val open: Boolean) : PostNode
}
internal data class PostLook(
    val color: String?, val back: String?, val angle: Int, val stops: List<Pair<String, Float>>, val line: Float, val lineColor: String?, val round: Float,
    val pad: Float, val align: String?, val weight: Int, val italic: Boolean, val spacing: Float, val opacity: Float,
)
internal fun readNodes(rows: JSONArray?, depth: Int = 0): List<PostNode> = if (rows == null || depth > 44) emptyList() else (0 until rows.length()).mapNotNull { index ->
    when (val row = rows.opt(index)) {
        is String -> PostNode.Words(row)
        is JSONObject -> PostNode.Mark(row.optString("t"), row.optJSONObject("s")?.let(::readLook), readNodes(row.optJSONArray("k"), depth + 1), row.text("href"), row.text("src"), row.optString("alt"), row.optBoolean("open"))
        else -> null
    }
}
private fun readLook(row: JSONObject): PostLook {
    val gradient = row.optJSONObject("bg")
    val border = row.optJSONArray("b")
    val stops = gradient?.optJSONArray("stops")
    return PostLook(row.text("c"), if (gradient == null) row.text("bg") else null, gradient?.optInt("angle") ?: 0,
        (0 until (stops?.length() ?: 0)).mapNotNull { at -> stops!!.optJSONArray(at)?.let { it.optString(0) to it.optDouble(1).toFloat() } },
        border?.optDouble(0)?.toFloat() ?: 0f, border?.optString(1), row.optDouble("r", 0.0).toFloat(), row.optDouble("p", 0.0).toFloat(), row.text("a"), row.optInt("w"), row.optBoolean("i"), row.optDouble("ls", 0.0).toFloat(), row.optDouble("o", 1.0).toFloat())
}

internal fun postColor(value: String?, p: ChatPalette): Color? = when {
    value == null -> null
    value.startsWith("#") && value.length == 9 -> value.drop(1).toLongOrNull(16)?.let { Color(it.toInt()) }
    else -> when (value) { "@accent" -> p.accent; "@accent-fg" -> p.accentFg; "@fg" -> p.fg; "@muted" -> p.muted; "@faint" -> p.faint; "@bg" -> p.bg; "@elev" -> p.elev; "@subtle" -> p.subtle; "@line" -> p.line; "@danger" -> p.danger; "@ok" -> p.ok; else -> null }
}
/** The ends of a CSS gradient line: it is long enough for the corners to get the pure first and last colours. */
internal fun gradientLine(angle: Int, width: Float, height: Float): Pair<Offset, Offset> {
    val turn = Math.toRadians(angle.toDouble())
    val dx = sin(turn).toFloat()
    val dy = -cos(turn).toFloat()
    val half = (abs(width * dx) + abs(height * dy)) / 2
    val center = Offset(width / 2, height / 2)
    return Offset(center.x - dx * half, center.y - dy * half) to Offset(center.x + dx * half, center.y + dy * half)
}
private class PostGradient(private val angle: Int, private val stops: List<Pair<Color, Float>>) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val (from, to) = gradientLine(angle, size.width, size.height)
        var last = 0f
        return LinearGradientShader(from, to, stops.map { it.first }, stops.map { last = maxOf(last, it.second); last })
    }
}

private val INLINE_TAGS = setOf("b", "i", "u", "s", "mark", "small", "sub", "sup", "code", "a", "span", "br")
private fun PostNode.inline(): Boolean = this is PostNode.Words || this is PostNode.Mark && tag in INLINE_TAGS && kids.all { it.inline() }

/** How far two colours are from each other, as WCAG counts it: 1 is the same, 21 is black on white. */
internal fun contrast(one: Color, two: Color): Float { val a = one.luminance(); val b = two.luminance(); return (maxOf(a, b) + .05f) / (minOf(a, b) + .05f) }
private const val SEEN = 3.6f
internal fun worst(ink: Color, grounds: List<Color>) = grounds.minOfOrNull { contrast(ink.compositeOver(it), it) } ?: 21f
/** The colour of the author when it can be read on what lies under it, else the nearest one that can. */
internal fun readable(ink: Color, grounds: List<Color>): Color {
    if (grounds.isEmpty() || worst(ink, grounds) >= SEEN) return ink
    val end = if (worst(Color.White, grounds) >= worst(Color(0xFF17161A), grounds)) Color.White else Color(0xFF17161A)
    val solid = ink.copy(alpha = 1f)
    // White or grey words become plain words of the other theme, and a colour keeps its hue.
    val need = if (maxOf(ink.red, ink.green, ink.blue) - minOf(ink.red, ink.green, ink.blue) < .11f) 9f else SEEN
    for (step in 1..9) lerp(solid, end, step / 10f).let { if (worst(it, grounds) >= need) return it }
    return end
}
/** On a dark card of a light theme the words, links and lines are those of the night, and the other way round. */
internal fun ChatPalette.over(grounds: List<Color>): ChatPalette = if (grounds.isEmpty() || worst(fg, grounds) >= 4.5f) this else other().let { if (worst(it.fg, grounds) > worst(fg, grounds)) it else this }
/** What a word wears: a token follows the card it stands on, and a colour of the author is moved only when it cannot be read. */
internal fun inkOn(asked: String?, given: Color, outer: ChatPalette, inner: ChatPalette, grounds: List<Color>): Color {
    val own = postColor(asked, outer)
    if (own == null) return if (inner === outer || worst(given, grounds) >= SEEN) readable(given, grounds) else when (given) { outer.muted -> inner.muted; outer.faint -> inner.faint; outer.fg -> inner.fg; else -> readable(given, grounds) }
    if (worst(own, grounds) >= SEEN) return own
    return readable(postColor(asked, inner) ?: own, grounds)
}

/** What a mark hands down to the words in it. */
private data class Ink(/** What lies under the words: one colour, or all of a gradient. */ val grounds: List<Color>, val color: Color, val size: TextUnit, val line: TextUnit, val weight: Int, val italic: Boolean, val align: TextAlign, val spacing: Float)

/** The body of a post. A long one is shown to a third of the screen, as on the site. */
@Composable
internal fun PostBody(text: String?, nodes: List<PostNode>?, whole: Boolean = false) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(whole) }
    var over by remember { mutableStateOf(false) }
    val ink = Ink(listOf(p.bg), p.fg, 16.sp, 26.sp, 400, false, TextAlign.Start, 0f)
    Column(Modifier.fillMaxWidth().animateContentSize(Motion.firm())) {
        Layout({ Box(Modifier.fillMaxWidth()) { if (nodes != null) Blocks(nodes, ink) else Text(rich(text.orEmpty()), color = p.fg, fontSize = 16.sp, lineHeight = 25.sp) } }, Modifier.fillMaxWidth().clipToBounds().then(if (over && !open) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            // A long post leaves softly and is not cut by a line.
            drawContent()
            drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - 64.dp.toPx(), size.height), blendMode = BlendMode.DstIn)
        } else Modifier)) { items, limits ->
            val content = items[0].measure(limits.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            val most = 368.dp.roundToPx()
            val tall = content.height > most + 8.dp.roundToPx()
            if (over != tall) over = tall
            layout(content.width, if (open || !tall) content.height else most) { content.place(0, 0) }
        }
        if (over && !whole) Text(if (open) tr("Свернуть", "Show less", "Жию") else tr("Читать далее", "Read more", "Толығырақ"), Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open = !open }.padding(horizontal = 4.dp, vertical = 11.dp), color = p.accentText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Blocks(nodes: List<PostNode>, ink: Ink, gap: Dp = 9.dp) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) {
    // Neighbouring words and small marks are one paragraph; everything else stands on its own.
    val groups = remember(nodes) { ArrayList<Any>().apply { for (node in nodes) if (node.inline()) { @Suppress("UNCHECKED_CAST") (lastOrNull() as? ArrayList<PostNode>)?.add(node) ?: add(arrayListOf(node)) } else add(node) } }
    for (group in groups) if (group is PostNode.Mark) Block(group, ink) else @Suppress("UNCHECKED_CAST") Run(group as List<PostNode>, ink)
}

@Composable
private fun Run(nodes: List<PostNode>, ink: Ink, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val words = remember(nodes, ink, p) { inlineText(nodes, p, ink.color, ink.grounds) { host.open(if (it.startsWith("/")) "https://vvvion.space$it" else it) } }
    if (words.isBlank()) return
    Text(words, modifier.fillMaxWidth(), color = ink.color, fontSize = ink.size, lineHeight = ink.line, fontWeight = FontWeight(ink.weight), fontStyle = if (ink.italic) FontStyle.Italic else FontStyle.Normal, textAlign = ink.align, letterSpacing = if (ink.spacing == 0f) TextUnit.Unspecified else ink.spacing.em)
}

internal fun inlineText(nodes: List<PostNode>, p: ChatPalette, color: Color = Color.Unspecified, grounds: List<Color> = emptyList(), onLink: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    /** HTML knows one space between words, and none at the beginning of a line. */
    var fresh = true
    fun walk(node: PostNode, given: Color, under: List<Color>) {
        when (node) {
            is PostNode.Words -> for (char in node.text) if (char == ' ' || char == '\n' || char == '\t' || char == '\r') { if (!fresh) append(' '); fresh = true } else { append(char); fresh = false }
            is PostNode.Mark -> {
                if (node.tag == "br") { append('\n'); fresh = true; return }
                val look = node.look
                val back = postColor(look?.back, p) ?: when (node.tag) { "mark" -> Color(0xFFF6CF7C); "code" -> p.soft; else -> null }
                val grounds = if (back == null || under.isEmpty()) under else under.map { back.compositeOver(it) }
                val asked = postColor(look?.color, p) ?: if (node.tag == "mark") Color(0xFF231300) else null
                val ink = (asked ?: given).let { if (it == Color.Unspecified) it else readable(it, grounds) }
                val style = SpanStyle(
                    color = if (asked == null && ink == given) Color.Unspecified else ink,
                    background = back ?: Color.Unspecified,
                    fontWeight = look?.weight?.takeIf { it > 0 }?.let { FontWeight(it) } ?: if (node.tag == "b") FontWeight.SemiBold else null,
                    fontStyle = if (node.tag == "i" || look?.italic == true) FontStyle.Italic else null,
                    fontFamily = if (node.tag == "code") FontFamily.Monospace else null,
                    fontSize = when (node.tag) { "small" -> .86.em; "sub", "sup" -> .75.em; "code" -> .92.em; else -> TextUnit.Unspecified },
                    baselineShift = when (node.tag) { "sub" -> BaselineShift.Subscript; "sup" -> BaselineShift.Superscript; else -> null },
                    textDecoration = when (node.tag) { "u", "a" -> TextDecoration.Underline; "s" -> TextDecoration.LineThrough; else -> null },
                    letterSpacing = look?.spacing?.takeIf { it != 0f }?.em ?: TextUnit.Unspecified,
                )
                val href = node.href
                if (href != null) withLink(LinkAnnotation.Clickable(href, TextLinkStyles(style)) { onLink(href) }) { node.kids.forEach { walk(it, ink, grounds) } } else withStyle(style) { node.kids.forEach { walk(it, ink, grounds) } }
            }
        }
    }
    nodes.forEach { walk(it, color, grounds) }
}

@Composable
private fun Block(node: PostNode.Mark, given: Ink) {
    val outer = LocalPalette.current
    val look = node.look
    val stops = look?.stops.orEmpty().mapNotNull { (color, at) -> postColor(color, outer)?.let { it to at } }
    val back = postColor(look?.back, outer)
    val grounds = if (stops.size > 1) stops.flatMap { (color, _) -> given.grounds.map { color.compositeOver(it) } }.distinct().take(12) else if (back != null) given.grounds.map { back.compositeOver(it) }.distinct() else given.grounds
    val p = remember(outer, grounds) { outer.over(grounds) }
    val ink = given.copy(
        grounds = grounds,
        color = remember(look, given.color, outer, p, grounds) { if (look?.color == null && node.tag == "blockquote") readable(p.muted, grounds) else inkOn(look?.color, given.color, outer, p, grounds) },
        size = when (node.tag) { "h1", "h2" -> 21.sp; "h3", "h4" -> 18.sp; "small" -> 14.sp; else -> given.size },
        line = when (node.tag) { "h1", "h2" -> 28.sp; "h3", "h4" -> 25.sp; "small" -> 20.sp; else -> given.line },
        weight = look?.weight?.takeIf { it > 0 } ?: if (node.tag.length == 2 && node.tag[0] == 'h' && node.tag != "hr" || node.tag == "b" || node.tag == "th" || node.tag == "summary") maxOf(600, given.weight) else given.weight,
        italic = given.italic || look?.italic == true || node.tag == "i",
        align = when (look?.align) { "center" -> TextAlign.Center; "right" -> TextAlign.End; "left" -> TextAlign.Start; else -> given.align },
        spacing = look?.spacing?.takeIf { it != 0f } ?: given.spacing,
    )
    val shape = RoundedCornerShape(minOf(look?.round ?: 0f, 32f).dp)
    var box: Modifier = Modifier.fillMaxWidth()
    if (look != null && look.opacity < 1f) box = box.alpha(look.opacity)
    if (stops.size > 1) box = box.clip(shape).background(remember(look, outer) { PostGradient(look!!.angle, stops) as Brush }) else if (back != null) box = box.clip(shape).background(back)
    val edge = postColor(look?.lineColor, p)
    if (look != null && look.line > 0f && edge != null) box = box.border(look.line.dp, edge, shape)
    // One comfortable margin on a phone, whatever the author measured for a desktop.
    if (look != null && look.pad > 0f) box = box.padding(minOf(16f, maxOf(look.pad, 6f)).dp) else if (stops.size > 1 || back != null) box = box.padding(horizontal = 12.dp, vertical = 8.dp)
    CompositionLocalProvider(LocalPalette provides p) { when (node.tag) {
        "hr" -> Box(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(1.dp).background(p.line))
        "img" -> Picture(node)
        "pre" -> Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.well).border(1.dp, p.line, RoundedCornerShape(12.dp))) { CodeText(plainText(node.kids).trim('\n'), Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) }
        "ul", "ol" -> Column(box, Arrangement.spacedBy(5.dp)) {
            var number = 0
            for (item in node.kids) if (item is PostNode.Mark) {
                number++
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp)) { Text(if (node.tag == "ol") "$number." else "•", color = p.accentText, fontSize = ink.size, lineHeight = ink.line, fontWeight = FontWeight.SemiBold); Box(Modifier.weight(1f)) { if (item.tag == "li") Blocks(item.kids, ink, 5.dp) else Block(item, ink) } }
            }
        }
        "blockquote" -> Box(box.drawBehind { drawRect(p.accent.copy(alpha = .5f), size = Size(2.5.dp.toPx(), size.height)) }.padding(start = 14.dp)) { Blocks(node.kids, ink) }
        "table" -> Table(node, ink)
        "details" -> {
            var open by remember { mutableStateOf(node.open) }
            val title = node.kids.firstOrNull { it is PostNode.Mark && it.tag == "summary" } as? PostNode.Mark
            Column(box) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open = !open }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    MorphGlyph(if (open) Icons.ArrowDown else Lucide.Next, 17.dp, p.accentText)
                    Box(Modifier.weight(1f)) { if (title != null) Blocks(title.kids, ink.copy(weight = 600)) else Text(tr("Подробнее", "Details", "Толығырақ")) }
                }
                AnimatedVisibility(open) { Blocks(node.kids.filter { it !== title }, ink) }
            }
        }
        "h1", "h2", "h3", "h4" -> Box(box.padding(top = 4.dp).semantics { heading() }) { Blocks(node.kids, ink) }
        else -> Box(box) { Blocks(node.kids, ink) }
    } }
}
private fun plainText(nodes: List<PostNode>): String = nodes.joinToString("") { when (it) { is PostNode.Words -> it.text; is PostNode.Mark -> if (it.tag == "br") "\n" else plainText(it.kids) } }

@Composable
private fun Picture(node: PostNode.Mark) {
    val pictures = LocalPictures.current ?: return
    var open by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val src = node.src ?: return
    if (failed) { if (node.alt.isNotBlank()) Text(node.alt, color = LocalPalette.current.muted, fontSize = 14.sp) ; return }
    AsyncImage(src, node.alt.ifEmpty { null }, pictures, Modifier.fillMaxWidth().heightIn(min = 40.dp, max = 560.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Image) { open = true }, contentScale = ContentScale.FillWidth, onError = { failed = true })
    if (open) FullPicture(listOf(src), 0, null) { open = false }
}

@Composable
private fun Table(node: PostNode.Mark, ink: Ink) {
    val p = LocalPalette.current
    val rows = remember(node) { node.kids.filterIsInstance<PostNode.Mark>().filter { it.tag == "tr" }.take(200) }
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.clip(shape).border(1.dp, p.line, shape).horizontalScroll(rememberScrollState())) {
        Column { rows.forEachIndexed { index, row ->
            val cells = row.kids.filterIsInstance<PostNode.Mark>().take(20)
            Row(Modifier.background(if (cells.firstOrNull()?.tag == "th") p.tint else if (index % 2 == 0) p.soft else Color.Transparent)) {
                for (cell in cells) Box(Modifier.width(if (cells.size < 3) 164.dp else 138.dp).padding(horizontal = 11.dp, vertical = 9.dp)) { Blocks(cell.kids, ink.copy(size = 14.sp, line = 20.sp, weight = if (cell.tag == "th") 600 else ink.weight)) }
            }
        } }
    }
}
