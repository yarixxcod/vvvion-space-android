package space.vvvion.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val inlineMarkdown = Regex(
    "!?(\\[([^\\]\\n]{1,256})])\\(([^()\\s]{1,2048})\\)|" +
        "(`([^`\\n]{1,1024})`)|" +
        "(\\*\\*([^*\\n]{1,1024})\\*\\*|__([^_\\n]{1,1024})__)|" +
        "(\\*([^*\\n]{1,1024})\\*|_([^_\\n]{1,1024})_)"
)

@Composable
internal fun NativeChatAnswer(source: String, streaming: Boolean, onWeb: () -> Unit, onCopyCode: (String) -> Unit = {}) {
    val palette = chatPrototypePalette()
    val prose = MaterialTheme.typography.bodyLarge.copy(color = palette.ink, fontFamily = chatInter, fontSize = 15.sp, lineHeight = 24.sp)
    // Don't reparse the entire response on every delta; compute its final layout away from the UI thread.
    var blocks by remember(source, streaming) { mutableStateOf<List<ChatBlock>?>(null) }
    LaunchedEffect(source, streaming) {
        if (!streaming) blocks = withContext(Dispatchers.Default) { parseChatMarkdown(source) }
    }
    val parsed = blocks
    if (parsed == null) {
        Text(source, style = prose)
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        parsed.forEach { block ->
            when (block) {
                is ChatBlock.Heading -> Text(
                    inlineText(block.text), Modifier.semantics { heading() },
                    style = prose.copy(fontSize = (if (block.level == 1) 22 else 19).sp, lineHeight = 24.sp,
                        letterSpacing = (-.3).sp), fontWeight = FontWeight.SemiBold
                )
                is ChatBlock.Paragraph -> Text(inlineText(block.text), style = prose)
                is ChatBlock.Item -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(block.marker, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Text(inlineText(block.text), Modifier.weight(1f, fill = false),
                        style = prose)
                }
                is ChatBlock.Quote -> Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(12.dp)
                ) {
                    Text(inlineText(block.text), Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is ChatBlock.Code -> Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = palette.canvas, shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.line),
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth().background(palette.panel).padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            CompositionLocalProvider(LocalContentColor provides palette.muted) {
                                ChatGlyph("code", Modifier.size(15.dp))
                            }
                            Text(block.language.ifBlank { stringResource(R.string.chat_proto_code) }, Modifier.weight(1f),
                                color = palette.muted, fontSize = 12.sp)
                            val label = stringResource(R.string.chat_proto_copy_code)
                            IconButton(onClick = { onCopyCode(block.text) }, modifier = Modifier.size(48.dp)
                                .semantics { contentDescription = label },
                                colors = IconButtonDefaults.iconButtonColors(contentColor = palette.muted)) {
                                ChatGlyph("copy", Modifier.size(17.dp))
                            }
                        }
                        HorizontalDivider(color = palette.line)
                        val styled = remember(block.text, block.language, palette) {
                            highlightPrototypeCode(block.text.ifEmpty { " " }, block.language, palette)
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(styled, fontFamily = FontFamily.Monospace, softWrap = false, color = palette.ink,
                                fontSize = 12.5.sp, lineHeight = 20.sp)
                        }
                    }
                }
                is ChatBlock.Table -> ChatTable(block)
                is ChatBlock.Unformatted -> Text(inlineText(block.text, linksOnly = true), style = MaterialTheme.typography.bodyMedium)
                ChatBlock.Rule -> HorizontalDivider()
            }
        }
        if (parsed.any { it is ChatBlock.Unformatted }) {
            Text(stringResource(R.string.native_chat_rich_fallback),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onWeb, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.native_chat_web))
            }
        }
    }
}

@Composable
private fun ChatTable(block: ChatBlock.Table) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Column {
                TableRow(block.header, true, false)
                block.rows.forEachIndexed { index, cells -> TableRow(cells, false, index % 2 == 0) }
            }
        }
    }
}

@Composable
private fun TableRow(cells: List<String>, header: Boolean, alternate: Boolean) {
    val colors = MaterialTheme.colorScheme
    val background = if (header) colors.secondaryContainer else if (alternate) colors.surfaceContainerHigh else colors.surfaceContainer
    Row(Modifier.background(background), verticalAlignment = Alignment.Top) {
        cells.forEach { cell ->
            Text(inlineText(cell), Modifier.width(145.dp).padding(horizontal = 11.dp, vertical = 9.dp)
                .then(if (header) Modifier.semantics { heading() } else Modifier),
                color = if (header) colors.onSecondaryContainer else colors.onSurface,
                fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun inlineText(raw: String, linksOnly: Boolean = false): androidx.compose.ui.text.AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHigh
    val image = stringResource(R.string.native_chat_image_link)
    return remember(raw, linksOnly, linkColor, codeBackground, image) {
        buildAnnotatedString {
            var next = 0
            for (match in inlineMarkdown.findAll(raw)) {
                append(raw.substring(next, match.range.first))
                val g = match.groupValues
                when {
                    g[1].isNotEmpty() -> {
                        val url = safeChatUrl(g[3])
                        if (url == null || linksOnly && !match.value.startsWith("!")) append(match.value)
                        else withLink(LinkAnnotation.Url(url, TextLinkStyles(style = SpanStyle(
                            color = linkColor, textDecoration = TextDecoration.Underline
                        )))) { append(if (match.value.startsWith("!")) image + ": " + g[2] else g[2]) }
                    }
                    linksOnly -> append(match.value)
                    g[4].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace,
                        background = codeBackground)) { append(g[5]) }
                    g[6].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(g[7].ifEmpty { g[8] })
                    }
                    g[9].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(g[10].ifEmpty { g[11] })
                    }
                    else -> append(match.value)
                }
                next = match.range.last + 1
            }
            append(raw.substring(next))
        }
    }
}

/** Bounded, presentation-only highlighting of common JS/TS tokens from the reference. */
private val prototypeJs = Regex("""//[^\r\n]*|"[^"\r\n]*"|'[^'\r\n]*'|\b(?:const|let|var|function|return|import|from|export|async|await|new|if|else|true|false|null)\b|\b[0-9]+(?:\.[0-9]+)?\b|\b[A-Za-z_][A-Za-z0-9_]*(?=\()""")
private fun highlightPrototypeCode(code: String, language: String, palette: ChatPrototypePalette): AnnotatedString {
    if (language.lowercase() !in setOf("js", "javascript", "jsx", "ts", "typescript", "tsx") || code.length > 16_384)
        return AnnotatedString(code)
    return buildAnnotatedString {
        var pos = 0
        for (match in prototypeJs.findAll(code)) {
            append(code.substring(pos, match.range.first))
            val tint = when {
                match.value.startsWith("//") -> palette.muted
                match.value.startsWith('"') || match.value.startsWith('\'') -> if (palette === prototypeGraphite) Color(0xFFACC99A) else palette.lavender
                match.value.first().isDigit() -> if (palette === prototypeGraphite) Color(0xFFF0B287) else palette.lavender
                else -> palette.lavender
            }
            withStyle(SpanStyle(color = tint)) { append(match.value) }
            pos = match.range.last + 1
        }
        append(code.substring(pos))
    }
}
