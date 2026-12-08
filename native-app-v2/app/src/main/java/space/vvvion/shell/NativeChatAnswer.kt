package space.vvvion.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
internal fun NativeChatAnswer(source: String, streaming: Boolean, onWeb: () -> Unit) {
    // Don't reparse the entire response on every delta; compute its final layout away from the UI thread.
    var blocks by remember(source, streaming) { mutableStateOf<List<ChatBlock>?>(null) }
    LaunchedEffect(source, streaming) {
        if (!streaming) blocks = withContext(Dispatchers.Default) { parseChatMarkdown(source) }
    }
    val parsed = blocks
    if (parsed == null) {
        Text(source, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp))
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        parsed.forEach { block ->
            when (block) {
                is ChatBlock.Heading -> Text(
                    inlineText(block.text), Modifier.semantics { heading() },
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.headlineSmall
                        2 -> MaterialTheme.typography.titleLarge
                        else -> MaterialTheme.typography.titleMedium
                    }, fontWeight = FontWeight.SemiBold
                )
                is ChatBlock.Paragraph -> Text(inlineText(block.text), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp))
                is ChatBlock.Item -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(block.marker, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Text(inlineText(block.text), Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp))
                }
                is ChatBlock.Quote -> Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(12.dp)
                ) {
                    Text(inlineText(block.text), Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is ChatBlock.Code -> Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (block.language.isNotBlank()) {
                            Text(block.language, Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp)) {
                            Text(block.text.ifEmpty { " " }, fontFamily = FontFamily.Monospace, softWrap = false,
                                style = MaterialTheme.typography.bodySmall)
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
