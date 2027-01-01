package space.vvvion.app

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/** What a screen may ask of the app around it. */
internal class ChatHost(
    /** Opens an address of vvvion.space in the site part of the app, others in the browser. */ val open: (String) -> Unit,
    val pickFiles: (((List<Uri>) -> Unit) -> Unit), val pickPhotos: (((List<Uri>) -> Unit) -> Unit), val askMicrophone: ((Boolean) -> Unit) -> Unit,
    /** The camera together with the microphone. */ val askCamera: ((Boolean) -> Unit) -> Unit,
    /** Shows a file of the site by its address and name in the viewer. */ val look: (String, String) -> Unit,
    val settings: () -> Unit, val account: () -> Unit,
    /** The photo editor over a file of the app: for a round face or for anything else. */ val edit: (File, Boolean, (File?) -> Unit) -> Unit = { _, _, _ -> },
    /** Asks for notifications, or opens the place where they are allowed. */ val allowNotices: () -> Unit = { },
    /** A call to the person of a private chat. */ val call: (Room, Boolean) -> Unit = { _, _ -> },
    /** Songs go to the player of the app. */ val play: (List<Song>, Int) -> Unit = { _, _ -> },
    /** Saves a file of the site with a notification of its progress, however big it is. */ val download: (String, String, String) -> Unit = { _, _, _ -> },
    /** Files go into a new question to a model. */ val askAi: (List<Picked>) -> Unit = { },
    /** Words for a model wait in the field of a chat: of this one, or of a new one. */ val talk: (String, String, List<Picked>) -> Unit = { _, _, _ -> },
    /** Chooses a gift for the person with this username. */ val gift: (String) -> Unit = { },
)
internal val LocalHost = staticCompositionLocalOf<ChatHost> { error("no host") }
internal val LocalVoice = staticCompositionLocalOf<VoicePlayback> { error("no voice") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sheet(title: String?, onClose: () -> Unit, scroll: Boolean = true, /** The content reaches the edges and draws its own handle. */ edge: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Content that changes size while the sheet opens can leave it below the screen, with its window still catching every touch.
    LaunchedEffect(state) {
        while (true) {
            snapshotFlow { state.currentValue == SheetValue.Hidden && state.targetValue == SheetValue.Hidden }.first { it }
            delay(350)
            if (state.currentValue == SheetValue.Hidden && state.targetValue == SheetValue.Hidden) try { state.show() } catch (stopped: CancellationException) { currentCoroutineContext().ensureActive() }
        }
    }
    // The same for content that grew afterwards (an answer in place of the spinner): the sheet moves up to show all of it.
    var tall by remember { mutableIntStateOf(0) }
    LaunchedEffect(tall) { if (tall > 0) { delay(80); if (state.targetValue != SheetValue.Hidden) state.show() } }
    ModalBottomSheet(onClose, if (edge) Modifier.statusBarsPadding().padding(top = 14.dp) else Modifier, sheetState = state, containerColor = p.elev, contentColor = p.fg, scrimColor = Color.Black.copy(alpha = .55f),
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), dragHandle = if (edge) null else ({ androidx.compose.material3.BottomSheetDefaults.DragHandle() })) {
        Column(Modifier.fillMaxWidth().tapBuzz(LocalContext.current).onSizeChanged { tall = it.height }.then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(start = if (edge) 0.dp else 16.dp, end = if (edge) 0.dp else 16.dp, bottom = 20.dp).imePadding()) {
            if (title != null) Text(title, Modifier.padding(bottom = 12.dp).semantics { heading() }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
@Composable
internal fun ActionRow(icon: ImageVector, text: String, danger: Boolean = false, note: String? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Glyph(icon, 21.dp, if (danger) p.danger else p.accentText)
        Column(Modifier.weight(1f)) {
            Text(text, color = if (danger) p.danger else p.fg)
            if (note != null) Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
@Composable
internal fun Pill(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) p.accent.copy(alpha = .2f) else Color.Transparent).clickable(role = Role.Tab, onClick = onClick).semantics { selected = on }.padding(horizontal = 12.dp), Alignment.Center) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) p.accentText else p.muted, maxLines = 1)
    }
}
@Composable
internal fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, quiet: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(modifier.heightIn(min = 48.dp).springy(touch, .96f).clip(RoundedCornerShape(15.dp)).background(if (quiet) Color.Transparent else if (enabled) p.accent else p.accent.copy(alpha = .4f)).then(if (quiet) Modifier.border(1.dp, p.line, RoundedCornerShape(15.dp)) else Modifier)
        .clickable(touch, androidx.compose.material3.ripple(), enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp), Alignment.Center) { CoinText(text, color = if (quiet) p.fg else p.accentFg, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}
@Composable
internal fun Hint(title: String?, text: String?, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) Text(title, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (text != null) Text(text, color = p.muted, fontSize = 15.sp, lineHeight = 21.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) Text(action, Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 14.dp, vertical = 12.dp), color = p.accentText, fontWeight = FontWeight.SemiBold)
    }
}
@Composable
internal fun Spinner(size: Dp = 24.dp, tint: Color = LocalPalette.current.accent) {
    val turn by androidx.compose.animation.core.rememberInfiniteTransition(label = "loader").animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1_500, easing = androidx.compose.animation.core.LinearEasing)), label = "turn")
    // The mark of the whole system, small: one orbit and the core (page-loader.tsx).
    Canvas(Modifier.size(size)) {
        val line = this.size.minDimension * .075f
        val radius = this.size.minDimension / 2 - line * 1.4f
        val frame = Size(radius * 2, radius * 2)
        val corner = Offset(center.x - radius, center.y - radius)
        drawCircle(tint.copy(alpha = tint.alpha * .22f), radius, style = androidx.compose.ui.graphics.drawscope.Stroke(line * .7f))
        for (part in 0 until 6) drawArc(tint.copy(alpha = tint.alpha * (part + 1) / 6f), turn - 90f + part * 12f, 13f, false, corner, frame, style = androidx.compose.ui.graphics.drawscope.Stroke(line * 1.25f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        val angle = Math.toRadians((turn - 18.0))
        drawCircle(tint, line * 1.35f, Offset(center.x + radius * kotlin.math.cos(angle).toFloat(), center.y + radius * kotlin.math.sin(angle).toFloat()))
        drawCircle(tint, radius * .36f)
    }
}

/** A text field without its own frame, with a hint inside. */
@Composable
internal fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, lines: Int = 1, capital: Boolean = true) {
    val p = LocalPalette.current
    BasicTextField(value, onChange, modifier.semantics { contentDescription = hint }, textStyle = TextStyle(color = p.fg, fontSize = 16.sp, lineHeight = 22.sp), cursorBrush = SolidColor(p.accent), singleLine = lines == 1, maxLines = lines,
        keyboardOptions = KeyboardOptions(capitalization = if (capital) KeyboardCapitalization.Sentences else KeyboardCapitalization.None),
        decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (value.isEmpty()) Text(hint, color = p.faint, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } })
}
/** Nothing is cut in silence: near the limit the length is shown, over it the text stays whole and is not sent until it is shorter. */
@Composable
internal fun TextLeft(length: Int, most: Int, modifier: Modifier = Modifier) {
    if (length < most * 9 / 10) return
    val p = LocalPalette.current
    val over = length - most
    Text(if (over > 0) tr("Длиннее на $over. Предел: $most знаков", "Too long by $over. The limit is $most characters", "$over таңбаға ұзын. Шегі: $most таңба") else "$length / $most", modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 6.dp), color = if (over > 0) p.danger else p.muted, fontSize = 13.sp, lineHeight = 17.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
}
@Composable
internal fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Glyph(Icons.Search, 18.dp, p.faint)
        Field(value, onChange, hint, Modifier.weight(1f), capital = false)
        if (value.isNotEmpty()) RoundButton(Icons.Close, tr("Очистить", "Clear", "Тазалау"), { onChange("") }) else Spacer(Modifier.width(14.dp))
    }
}

// ---------- rich text ----------

private val INLINE = Regex("$MATH_IN([^$MATH_END]*)$MATH_END" +
    "|!?\\[([^\\]\\n]{1,256})]\\(([^()\\s]{1,2048}(?:\\([^()\\s]*\\)[^()\\s]*)?)\\)" +
    "|`([^`\\n]{1,1024})`" +
    "|\\*\\*\\*(?=\\S)((?:[^\\n]|\\n(?!\\n)){1,1024}?)(?<=\\S)\\*\\*\\*" +
    "|\\*\\*(?=\\S)((?:[^\\n]|\\n(?!\\n)){1,1024}?)(?<=\\S)\\*\\*(?!\\*)" +
    "|(?<![\\w_])__(?=\\S)([^\\n]{1,1024}?)(?<=\\S)__(?![\\w_])" +
    "|(?<![\\w*])\\*(?=[^\\s*])([^\\n]{0,1024}?[^\\s*])\\*(?![\\w*])" +
    "|(?<![\\w_])_(?=[^\\s_])([^_\\n]{1,1024})(?<=\\S)_(?![\\w_])" +
    "|(https?://[^\\s<>\"`]{4,2048})" +
    "|~~(?=\\S)([^\\n]{1,1024}?)(?<=\\S)~~" +
    "|(<br\\s*/?>)" +
    "|\\\\([\\\\`*_{}\\[\\]()#+.!|>~<-])", RegexOption.IGNORE_CASE)
/** Bold, italics, code, formulas and links, also one inside another. [chips]: a message of a person, where only the first plain address stays whole and nothing is unescaped. */
@Composable
internal fun rich(raw: String, chips: Boolean = false): AnnotatedString {
    val p = LocalPalette.current
    val host = LocalHost.current
    return remember(raw, chips, p) { buildAnnotatedString { inline(raw, chips, p, host.open, 0, IntArray(1)) } }
}
internal fun AnnotatedString.Builder.inline(raw: String, chips: Boolean, p: ChatPalette, open: (String) -> Unit, depth: Int, seen: IntArray) {
    if (depth > 5) { append(raw); return }
    fun into(text: String) = inline(text, chips, p, open, depth + 1, seen)
    fun link(url: String, chip: Boolean = false, words: AnnotatedString.Builder.() -> Unit) =
        withLink(LinkAnnotation.Clickable(url, TextLinkStyles(if (chip) SpanStyle(color = p.accentText, background = p.tint, fontSize = .86.em) else SpanStyle(color = p.accentText, textDecoration = TextDecoration.Underline))) { open(url) }) { words() }
    var next = 0
    for (m in INLINE.findAll(raw)) {
        if (m.range.first < next) continue
        append(raw.substring(next, m.range.first))
        next = m.range.last + 1
        if (m.value[0] == MATH_IN) { appendInlineContent("f:" + m.groupValues[1], showTex(m.groupValues[1]).ifEmpty { " " }); continue }
        val g = m.groupValues
        when {
            g[3].isNotEmpty() -> { val url = safeChatUrl(g[3]) ?: g[3].takeIf { it.startsWith("/") && !it.startsWith("//") }?.let { DesktopQrProtocol.ORIGIN + it }
                // A number is a source: a small mark after the words.
                if (url == null) append(m.value) else if (g[2].length <= 3 && g[2].all(Char::isDigit)) link(url, true) { append("\u2009${g[2]}\u2009") } else link(url) { into(g[2]) } }
            g[4].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = p.soft, fontSize = .92.em)) { append(g[4]) }
            g[5].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontStyle = FontStyle.Italic)) { into(g[5]) }
            g[6].isNotEmpty() || g[7].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { into(g[6].ifEmpty { g[7] }) }
            g[8].isNotEmpty() || g[9].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { into(g[8].ifEmpty { g[9] }) }
            g[11].isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { into(g[11]) }
            g[12].isNotEmpty() -> append(if (chips) m.value else "\n")
            g[13].isNotEmpty() -> append(if (chips) m.value else g[13])
            else -> {
                val url = g[10].trimEnd('.', ',', '!', '?', ';', ':', ')', '*')
                next -= g[10].length - url.length
                val chip = chips && seen[0] > 0
                link(url, chip) { append(if (chip) " ${shortLink(url)} " else url) }
                seen[0]++
            }
        }
    }
    append(raw.substring(minOf(next, raw.length)))
}
private val Double.em get() = androidx.compose.ui.unit.TextUnit(toFloat(), androidx.compose.ui.unit.TextUnitType.Em)

/** A line of an answer with its formulas. */
@Composable
internal fun RichText(raw: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = 16.sp, lineHeight: TextUnit = 24.sp, fontWeight: FontWeight? = null, align: androidx.compose.ui.text.style.TextAlign? = null, /** So many last signs are still coming out of the background. */ edge: Int = 0) {
    val formulas = inlineFormulas(raw, fontSize.value)
    // A formula that could not be drawn is shown as its text.
    val text = if (MATH_IN in raw) MATH_MARK.replace(raw) { if ("f:" + it.groupValues[1] in formulas) it.value else "`" + showTex(it.groupValues[1]).replace('`', ' ').replace('\n', ' ') + "`" } else raw
    val words = rich(text)
    val ink = if (color == Color.Unspecified) LocalPalette.current.fg else color
    val shown = if (edge <= 0 || words.isEmpty()) words else remember(words, edge, ink) { buildAnnotatedString {
        append(words)
        val from = maxOf(0, words.length - edge)
        for (at in from until words.length step 2) addStyle(SpanStyle(color = ink.copy(alpha = ink.alpha * (1f - (at - from + 1f) / (edge + 2f)))), at, minOf(at + 2, words.length))
    } }
    Text(shown, modifier, color = color, fontSize = fontSize, lineHeight = if (formulas.isEmpty()) lineHeight else TextUnit.Unspecified, fontWeight = fontWeight, textAlign = align, inlineContent = formulas)
}

/** An answer of a model: headings, lists, tables, code, formulas, cards and steps, all drawn by the phone. */
@Composable
internal fun Markdown(source: String, live: Boolean) {
    // Short texts and those that were read before are here at once: a list with them does not jump while it is scrolled.
    var blocks by remember { mutableStateOf(ReadBlocks.get(source) ?: if (source.length < 3_000 && !live) ReadBlocks.read(source) else emptyList()) }
    val text by rememberUpdatedState(source)
    val writing by rememberUpdatedState(live)
    LaunchedEffect(Unit) {
        val reader = GrowingMarkdown()
        snapshotFlow { text to writing }.conflate().collect { (now, still) ->
            blocks = ReadBlocks.get(now) ?: withContext(Dispatchers.Default) { reader.read(now, still).also { if (!still) ReadBlocks.put(now, it) } }
            if (still) delay(50)
        }
    }
    Blocks(blocks, live)
}
/** [edge]: the last signs of the last block are only appearing. A block that did not change is not drawn anew. */
@Composable
internal fun Blocks(blocks: List<ChatBlock>, live: Boolean, edge: Int = 0) {
    val around = rememberUpdatedState(blocks)
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        blocks.forEachIndexed { at, block -> key(at) { MdBlock(block, live && at == blocks.lastIndex, if (at == blocks.lastIndex) edge else 0, around) } }
    }
}
@Composable
internal fun MdBlock(block: ChatBlock, live: Boolean, edge: Int, around: State<List<ChatBlock>>) {
    val p = LocalPalette.current
    val context = LocalContext.current
    when (block) {
        is ChatBlock.Heading -> RichText(block.text, Modifier.semantics { heading() }.padding(top = 4.dp), edge = edge, fontSize = if (block.level == 1) 21.sp else if (block.level == 2) 19.sp else 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        is ChatBlock.Paragraph -> RichText(block.text, edge = edge)
        is ChatBlock.Item -> Row(Modifier.padding(start = (block.depth * 18).dp), Arrangement.spacedBy(9.dp)) {
            if (block.done == null) Text(block.marker, color = p.accentText, fontWeight = FontWeight.SemiBold)
            else Box(Modifier.padding(top = 3.dp).size(18.dp).clip(RoundedCornerShape(6.dp)).background(if (block.done) p.accent else Color.Transparent).border(1.5.dp, if (block.done) p.accent else p.faint, RoundedCornerShape(6.dp)), Alignment.Center) { if (block.done) Glyph(Icons.Check, 13.dp, p.accentFg) }
            RichText(block.text, Modifier.weight(1f), if (block.done == true) p.muted else Color.Unspecified, edge = edge)
        }
        is ChatBlock.Quote -> Box(Modifier.drawBehind { drawRoundRect(p.accent, size = Size(3.dp.toPx(), size.height), cornerRadius = CornerRadius(1.5.dp.toPx())) }.padding(start = 14.dp)) {
            if ('\n' !in block.text) RichText(block.text, Modifier.fillMaxWidth(), p.muted, edge = edge)
            else CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides p.muted) { Blocks(remember(block) { quoted(block.text) }, live) }
        }
        is ChatBlock.Code -> {
            val name = remember(block) { codeName(block.language, block.text) }
            if (name == null) CodeBox(block.text, block.language) { copyText(context, block.text) }
            else PageCard(block, name, live) { pageOf(around.value.filterIsInstance<ChatBlock.Code>(), block, name) }
        }
        is ChatBlock.Table -> AnswerTable(block)
        is ChatBlock.Unformatted -> Text(block.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = p.muted)
        is ChatBlock.Card -> InlineCard(block.html, block.closed, block.overflow, live)
        is ChatBlock.Formula -> FormulaRow(block.tex)
        is ChatBlock.Calc -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.bg).border(1.dp, p.line, RoundedCornerShape(16.dp))) { block.lines.forEachIndexed { at, line ->
            if (at > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
            Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp)) { Text(line, Modifier.weight(1f)); Text(evaluate(line)?.let(::formatCalc) ?: tr("не посчиталось", "could not count", "есептелмеді"), fontWeight = FontWeight.SemiBold) }
        } }
        is ChatBlock.Art -> Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.well).border(1.dp, p.line, RoundedCornerShape(16.dp)).horizontalScroll(rememberScrollState())) { Text(block.text.trimEnd('\n'), Modifier.padding(14.dp, 13.dp), softWrap = false, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 14.4.sp) }
        is ChatBlock.Picture -> LocalPictures.current?.let { coil.compose.AsyncImage(block.url, block.label, it, Modifier.fillMaxWidth().heightIn(max = 460.dp).clip(RoundedCornerShape(18.dp)), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth) }
        is ChatBlock.Steps -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { block.steps.forEachIndexed { at, step ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.elev).border(1.dp, p.line, RoundedCornerShape(18.dp)).padding(13.dp), Arrangement.spacedBy(9.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(p.accent), Alignment.Center) { Text("${at + 1}", color = p.accentFg, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold) }
                    Column(Modifier.weight(1f)) { Text(step.title.ifEmpty { tr("Шаг", "Step", "Қадам") + " ${at + 1}" }, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp); if (step.note.isNotEmpty()) Text(step.note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
                }
                if (step.body.isNotEmpty()) Markdown(step.body, live && at == block.steps.lastIndex)
            }
        } }
        ChatBlock.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
    }
}
/** How wide the columns want to be, in dp: by their longest cell, within reason. */
internal fun columnWidths(rows: List<List<String>>, room: Float): List<Float> {
    val count = rows.firstOrNull()?.size ?: return emptyList()
    val wish = List(count) { at -> rows.maxOf { row -> row.getOrElse(at) { "" }.replace(Regex("<br\\s*/?>|]\\([^)]*\\)|[*`_\\[]"), " ").let { cell -> maxOf(minOf(cell.trim().length, 26) * 8.1f, cell.split(' ').maxOf { it.length } * 8.4f) } }.plus(24f).coerceIn(62f, 240f) }
    val whole = wish.sum()
    // A small table takes the whole width; one that is a little wider is squeezed, and only a really wide one is scrolled.
    return if (whole < room) wish.map { it * room / whole } else if (whole < room * 1.25f && wish.minOf { it } * room / whole > 58f) wish.map { it * room / whole } else wish
}
@Composable
private fun AnswerTable(block: ChatBlock.Table) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val p = LocalPalette.current
    val rows = remember(block) { listOf(block.header) + block.rows }
    val widths = remember(block, maxWidth) { columnWidths(rows, maxWidth.value - 2f) }
    Box(Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp)).horizontalScroll(rememberScrollState())) {
        Column { rows.forEachIndexed { index, cells ->
            Row(Modifier.background(if (index == 0) p.tint else if (index % 2 == 0) p.soft else Color.Transparent)) { cells.forEachIndexed { at, cell ->
                RichText(cell, Modifier.width(widths.getOrElse(at) { 120f }.dp).padding(horizontal = 11.dp, vertical = 9.dp), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                    align = when (block.align.getOrNull(at)) { 'c' -> androidx.compose.ui.text.style.TextAlign.Center; 'r' -> androidx.compose.ui.text.style.TextAlign.End; else -> null })
            } }
        } }
    }
}
/** A page, a drawing or a table a model has written: it opens with a tap, its code waits folded below. */
@Composable
private fun PageCard(block: ChatBlock.Code, name: String, writing: Boolean, files: () -> List<Pair<String, String>>) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines = remember(block) { block.text.count { it == '\n' } + 1 }
    var code by remember { mutableStateOf(false) }
    val kind = when (name.substringAfterLast('.')) { "html" -> tr("Страница", "Web page", "Бет"); "svg" -> tr("Рисунок", "Drawing", "Сурет"); "csv", "tsv" -> tr("Таблица", "Table", "Кесте"); else -> tr("Документ", "Document", "Құжат") }
    val icon = when (name.substringAfterLast('.')) { "html" -> Icons.Globe; "svg" -> Icons.Image; else -> Icons.File }
    val title = remember(block) { codeTitle(name, block.text) }
    val sharer = LocalSharer.current
    val from = LocalTurnId.current
    val whole = (title.ifEmpty { kind }) + "." + name.substringAfterLast('.')
    val given = remember(block, sharer) { ToShare(title.ifEmpty { kind }, pageNote(), sharer?.let { { it.page(block.text, from) } }, file = { handText(context, whole, files().firstOrNull { it.first == name }?.second ?: block.text) }) }
    fun open() { if (!writing) scope.launch { Viewer.openText(context, title, files(), name, if (sharer != null) given else null) } }
    fun save() { scope.launch { ChatFiles.keepText(context, (title.ifEmpty { kind }) + "." + name.substringAfterLast('.'), files().firstOrNull { it.first == name }?.second ?: block.text) } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.soft).border(1.dp, p.edge, RoundedCornerShape(20.dp))) {
        Row(Modifier.fillMaxWidth().clickable(!writing, role = Role.Button) { open() }.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(p.tint), Alignment.Center) { if (writing) Spinner(24.dp) else Glyph(icon, 23.dp, p.accentText) }
            Column(Modifier.weight(1f)) {
                Text(title.ifEmpty { kind }, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text((if (writing) tr("Создаю", "Creating", "Жасалуда") else kind) + ", " + tr("строк", "lines", "жол") + ": $lines", color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
        Row(Modifier.padding(start = 12.dp, end = 6.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            MainButton(tr("Посмотреть", "Preview", "Қарау"), Modifier.weight(1f), !writing) { open() }
            RoundButton(Icons.Save, tr("Сохранить в «Загрузки»", "Save to Downloads", "«Жүктеулерге» сақтау"), ::save, enabled = !writing)
            RoundButton(Icons.Code, if (code) tr("Скрыть код", "Hide the code", "Кодты жасыру") else tr("Показать код", "Show the code", "Кодты көрсету"), { code = !code }, on = code)
            RoundButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), { if (sharer != null) sharer.show(given) else scope.launch { given.file?.invoke() } }, enabled = !writing)
        }
        AnimatedVisibility(code) { Column(Modifier.background(p.well)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { copyText(context, block.text) }.padding(horizontal = 14.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Glyph(Icons.Copy, 17.dp, p.accentText); Text(tr("Копировать код", "Copy the code", "Кодты көшіру"), color = p.accentText, fontSize = 14.sp, lineHeight = 19.sp) }
            CodeText(if (lines <= 120) block.text else block.text.lineSequence().take(100).joinToString("\n"), Modifier.padding(horizontal = 14.dp, vertical = 11.dp))
            if (lines > 120) WholeCode(lines) { scope.launch { Viewer.openText(context, title.ifEmpty { kind }, listOf("code.txt" to block.text), "code.txt") } }
        } }
    }
}
@Composable
internal fun CodeBox(code: String, language: String, onCopy: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.well).border(1.dp, p.hair, RoundedCornerShape(15.dp))) {
        Row(Modifier.fillMaxWidth().background(p.soft).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(language.ifBlank { tr("код", "code", "код") }, Modifier.weight(1f), fontSize = 13.sp, color = p.muted)
            RoundButton(Icons.Copy, tr("Копировать код", "Copy the code", "Кодты көшіру"), onCopy)
        }
        val lines = remember(code) { code.lines() }
        var whole by remember { mutableStateOf(false) }
        val shown = remember(lines, whole) { if (whole || lines.size <= 24) code else lines.take(18).joinToString("\n") }
        CodeText(shown, Modifier.padding(horizontal = 14.dp, vertical = 11.dp))
        // Thousands of lines are not laid out inside of the chat: they have a screen of their own.
        if (lines.size > 300) WholeCode(lines.size) { scope.launch { Viewer.openText(context, language.ifBlank { tr("Код", "Code", "Код") }, listOf("code.txt" to code), "code.txt") } }
        else if (lines.size > 24) Text(if (whole) tr("Свернуть", "Collapse", "Жию") else tr("Показать весь код", "Show all the code", "Бүкіл кодты көрсету") + ": ${lines.size}", Modifier.fillMaxWidth().clickable(role = Role.Button) { whole = !whole }.background(p.soft).padding(horizontal = 14.dp, vertical = 12.dp), color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
@Composable
private fun WholeCode(lines: Int, onOpen: () -> Unit) { val p = LocalPalette.current; Text(tr("Открыть весь код", "Open all the code", "Бүкіл кодты ашу") + ": $lines", Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).background(p.soft).padding(horizontal = 14.dp, vertical = 12.dp), color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
/** A line without an end cannot be measured by the system, and a text without an end cannot be laid out: both get limits here. */
internal fun tame(code: String, line: Int = 600, most: Int = 60_000): String {
    val cut = if (code.length > most) code.substring(0, most) + "\n…" else code
    return if (cut.lineSequence().none { it.length > line }) cut else cut.lineSequence().joinToString("\n") { if (it.length <= line) it else it.chunked(line).joinToString("\n") }
}
@Composable
internal fun CodeText(code: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val text = remember(code, p.light) { paintCode(tame(code), p.light) }
    Box(Modifier.horizontalScroll(rememberScrollState())) { Text(text, modifier, softWrap = false, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp) }
}
private val CODE_TOKENS = Regex("(?<note>//[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|$)|(?m:^\\s*#(?![0-9a-fA-F]{3,8}\\b)[^\\n]*)|(?m:^\\s*--[^\\n]*)|<!--[\\s\\S]*?(?:-->|$))|(?<text>\"(?:\\\\.|[^\"\\\\\\n])*\"?|'(?:\\\\.|[^'\\\\\\n])*'?|`(?:\\\\.|[^`\\\\])*`?)|(?<num>\\b(?:0x[0-9a-fA-F]+|\\d[\\d_]*(?:\\.\\d+)?)\\b)|(?<tag></?[A-Za-z][\\w:-]*)|(?<word>[A-Za-z_$][\\w$]*)(?<call>\\s*\\()?")
private val CODE_WORDS = ("abstract and as async await break case catch class const continue data def default del do elif else end enum except export extends extern final finally fn for from fun func function global goto if impl implements import in inline instanceof interface internal is lambda let match module mut namespace new not object of open operator or override package pass private protected public raise return sealed select self static struct super suspend switch template then this throw throws trait try type typedef typeof union unsafe until use using val var virtual void volatile when where while with yield " +
    "int float double bool boolean string str char long short byte unsigned list dict set tuple echo fi done local SELECT FROM WHERE INSERT INTO UPDATE DELETE CREATE TABLE JOIN LEFT INNER ON GROUP BY ORDER LIMIT VALUES AND OR NOT AS").split(' ').toSet()
private val CODE_CONSTANTS = setOf("true", "false", "null", "None", "True", "False", "undefined", "nil", "NaN", "NULL")
/** The colours of code on the site, by simple signs: enough to read it, whatever the language is. */
internal fun paintCode(code: String, light: Boolean): AnnotatedString = buildAnnotatedString {
    append(code)
    if (code.length > 60_000) return@buildAnnotatedString
    val note = if (light) Color(0xFF7D7870) else Color(0xFF8A877F); val words = if (light) Color(0xFF7A5B32) else Color(0xFFE7C89A); val number = if (light) Color(0xFF1D6A46) else Color(0xFF9DCCB6)
    val key = if (light) Color(0xFF534477) else Color(0xFFC4B5E8); val name = if (light) Color(0xFF3D5270) else Color(0xFFB7C7DE)
    // A strange text may be too deep for the colours. Then it is simply without them.
    val found = try { CODE_TOKENS.findAll(code).toList() } catch (_: StackOverflowError) { emptyList() } catch (_: RuntimeException) { emptyList() }
    for (m in found) {
        val (from, to) = m.range.first to m.range.last + 1
        val g = m.groupValues
        when {
            g[1].isNotEmpty() -> addStyle(SpanStyle(color = note, fontStyle = FontStyle.Italic), from, to)
            g[2].isNotEmpty() -> addStyle(SpanStyle(color = words), from, to)
            g[3].isNotEmpty() -> addStyle(SpanStyle(color = number), from, to)
            g[4].isNotEmpty() -> addStyle(SpanStyle(color = name), from, to)
            g[5] in CODE_WORDS -> addStyle(SpanStyle(color = key), from, from + g[5].length)
            g[5] in CODE_CONSTANTS -> addStyle(SpanStyle(color = number), from, from + g[5].length)
            g[6].isNotEmpty() -> addStyle(SpanStyle(color = name), from, from + g[5].length)
        }
    }
}
internal fun copyText(context: android.content.Context, text: String) {
    context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("VVVion", text))
    // Android 13 and newer show their own note about copying.
    if (android.os.Build.VERSION.SDK_INT < 33) context.toast(tr("Скопировано", "Copied", "Көшірілді"))
}

// ---------- voice ----------

@Composable
internal fun Wave(levels: FloatArray?, done: Float, modifier: Modifier, label: String, onSeek: (Float) -> Unit) {
    val p = LocalPalette.current
    val seek by rememberUpdatedState(onSeek)
    Canvas(modifier.semantics { contentDescription = label }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            seek((down.position.x / size.width).coerceIn(0f, 1f))
            while (true) { val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; if (!change.pressed) break; change.consume(); seek((change.position.x / size.width).coerceIn(0f, 1f)) }
        }
    }) {
        val gap = 2.5.dp.toPx()
        val width = (size.width - gap * (WAVE_BARS - 1)) / WAVE_BARS
        for (index in 0 until WAVE_BARS) {
            val tall = size.height * (levels?.getOrNull(index) ?: .22f)
            drawRoundRect(if ((index + .5f) / WAVE_BARS <= done) p.accent else p.fg.copy(alpha = .24f), Offset(index * (width + gap), (size.height - tall) / 2), Size(width, tall), CornerRadius(width / 2))
        }
    }
}

// ---------- pictures and texts over the chat ----------

@Composable
internal fun FullPicture(models: List<Any>, first: Int, onSave: ((Int) -> Unit)?, onClose: () -> Unit) {
    val pictures = LocalPictures.current
    val scope = rememberCoroutineScope()
    // The picture follows the finger up or down and flies away, or springs back.
    val pull = remember { androidx.compose.animation.core.Animatable(0f) }
    val rise = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, androidx.compose.animation.core.spring(.8f, 480f)) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val pager = androidx.compose.foundation.pager.rememberPagerState(first) { models.size }
        var zoomed by remember { mutableStateOf(false) }
        var tall by remember { mutableIntStateOf(1) }
        Box(Modifier.fillMaxSize().onSizeChanged { tall = maxOf(1, it.height) }.background(Color.Black.copy(alpha = (.94f * rise.value * (1f - kotlin.math.abs(pull.value) / tall)).coerceIn(0f, .94f)))
            .draggable(rememberDraggableState { by -> scope.launch { pull.snapTo(pull.value + by) } }, androidx.compose.foundation.gestures.Orientation.Vertical, enabled = !zoomed, onDragStopped = { speed ->
                val away = kotlin.math.abs(pull.value) > tall * .16f || kotlin.math.abs(speed) > 1_400f
                if (away) { pull.animateTo(if (pull.value + speed * .1f < 0f) -tall.toFloat() else tall.toFloat(), Motion.firm(), speed); onClose() } else pull.animateTo(0f, Motion.firm(), speed)
            })) {
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer { translationY = pull.value; val small = .9f + .1f * rise.value; scaleX = small; scaleY = small; alpha = rise.value.coerceIn(0f, 1f) }, userScrollEnabled = !zoomed) { page ->
                var scale by remember { mutableFloatStateOf(1f) }
                var move by remember { mutableStateOf(Offset.Zero) }
                val state = rememberTransformableState { zoom, pan, _ -> scale = (scale * zoom).coerceIn(1f, 5f); move = if (scale == 1f) Offset.Zero else move + pan * scale; zoomed = scale > 1f }
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; move = Offset.Zero; zoomed = scale > 1f }, onTap = { if (scale == 1f) onClose() }) }.transformable(state, canPan = { scale > 1f }), Alignment.Center) {
                    if (pictures != null) AsyncImage(models[page], null, pictures, Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = move.x; translationY = move.y }, contentScale = ContentScale.Fit)
                }
            }
            Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Close, tr("Закрыть", "Close", "Жабу"), onClose, tint = Color.White)
                Text(if (models.size > 1) "${pager.currentPage + 1} / ${models.size}" else "", Modifier.weight(1f), color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 14.sp)
                if (onSave != null) RoundButton(Icons.Save, tr("Сохранить", "Save", "Сақтау"), { onSave(pager.currentPage) }, tint = Color.White) else Spacer(Modifier.size(44.dp))
            }
        }
    }
}
@Composable
internal fun TextFileSheet(name: String, file: File, onSave: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val text by produceState<String?>(null, file) { value = withContext(Dispatchers.IO) { readWords(file) } }
    Sheet(name, onClose, scroll = false) {
        Box(Modifier.weight(1f, false)) { LongText(text ?: "…", true, PaddingValues(vertical = 4.dp)) }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton(tr("Копировать", "Copy", "Көшіру"), enabled = text != null) { text?.let { copyText(context, it) } }
            MainButton(tr("Сохранить", "Save", "Сақтау"), quiet = true, onClick = onSave)
        }
    }
}
/** The text of a file, whatever it was written in: old Russian files are not in UTF-8. */
internal fun readWords(file: File, limit: Int = 2_000_000): String {
    val bytes = file.inputStream().use { it.readNBytesCompat(limit) }
    if (bytes.size > 1 && (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() || bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())) return String(bytes, Charsets.UTF_16)
    val strict = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
    val text = try { strict.decode(java.nio.ByteBuffer.wrap(bytes)).toString() } catch (_: java.nio.charset.CharacterCodingException) {
        val loose = String(bytes, Charsets.UTF_8)
        // The limit may have cut a letter in two; then it is still UTF-8.
        if (loose.count { it == '\uFFFD' } <= 4) loose else try { String(bytes, java.nio.charset.Charset.forName("windows-1251")) } catch (_: IllegalArgumentException) { loose }
    }
    return text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "")
}
/** Parts of a long text small enough to be laid out while the finger moves. */
internal fun textParts(text: String, lines: Int = 24, most: Int = 2_400): List<String> {
    val out = ArrayList<String>()
    val part = StringBuilder()
    var count = 0
    fun end() { if (count > 0) { out += part.toString(); part.clear(); count = 0 } }
    for (line in text.lineSequence()) for (piece in if (line.length <= most) listOf(line) else line.chunked(most)) {
        if (count >= lines || part.length + piece.length > most) end()
        if (count > 0) part.append('\n')
        part.append(piece); count++
    }
    end()
    return out
}
/** A text of any length: only what is on the screen is laid out. */
@Composable
internal fun LongText(text: String, code: Boolean, pad: PaddingValues) {
    val p = LocalPalette.current
    val parts by produceState<List<String>>(emptyList(), text) { value = withContext(Dispatchers.Default) { textParts(text) } }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth(), contentPadding = pad) {
        items(parts.size, contentType = { 0 }) { at -> SelectionContainer {
            val part = parts[at]
            if (code) Text(remember(part, p.light) { paintCode(part, p.light) }, Modifier.fillMaxWidth(), fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp)
            else Text(part, Modifier.fillMaxWidth(), fontSize = 16.sp, lineHeight = 24.sp)
        } }
    }
}
/** Markdown of any length, block by block. */
@Composable
internal fun LongMarkdown(text: String, pad: PaddingValues) {
    val blocks by produceState<List<ChatBlock>?>(null, text) { value = withContext(Dispatchers.Default) { parseChatMarkdown(text).flatMap { if (it is ChatBlock.Unformatted) textParts(it.text).map(ChatBlock::Unformatted) else listOf(it) } } }
    val all = remember { derivedStateOf { blocks.orEmpty() } }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(all.value.size) { at -> SelectionContainer { MdBlock(all.value[at], false, 0, all) } }
    }
}
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < limit) { val n = read(buffer, 0, minOf(buffer.size, limit - out.size())); if (n < 0) break; out.write(buffer, 0, n) }
    return out.toByteArray()
}

/** The same photo after the editor. */
internal fun edited(before: Picked, ready: File): Picked = Picked(ready, before.name.substringBeforeLast('.') + "." + ready.extension, if (ready.extension == "png") "image/png" else "image/jpeg")
/** Files picked for the next message. */
@Composable
internal fun PickedRow(files: List<Picked>, onEdit: (Picked, Picked) -> Unit, onRemove: (Picked) -> Unit) {
    val host = LocalHost.current
    val p = LocalPalette.current
    val pictures = LocalPictures.current
    AnimatedVisibility(files.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (file in files) Row(Modifier.height(56.dp).widthIn(max = 220.dp).clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp)).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val photo = editable(file.mime)
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)).background(p.tint).then(if (photo) Modifier.clickable(role = Role.Button, onClickLabel = tr("Обрезать и украсить", "Crop and adjust", "Қию және безендіру")) { host.edit(file.file, false) { ready -> if (ready != null) onEdit(file, edited(file, ready)) } } else Modifier), Alignment.Center) {
                    if (file.mime.startsWith("image/") && pictures != null) AsyncImage(file.file, null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Glyph(Icons.File, 20.dp, p.accentText)
                    if (photo) Box(Modifier.align(Alignment.BottomEnd).padding(2.dp).size(19.dp).clip(CircleShape).background(Color.Black.copy(alpha = .62f)), Alignment.Center) { Glyph(Icons.Edit, 12.dp, Color.White) }
                }
                Column(Modifier.weight(1f, false)) { Text(file.name, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(sizeText(file.size), fontSize = 12.sp, lineHeight = 16.sp, color = p.muted) }
                RoundButton(Icons.Close, tr("Убрать файл", "Remove the file", "Файлды алып тастау") + ": " + file.name, { onRemove(file) })
            }
        }
    }
}
