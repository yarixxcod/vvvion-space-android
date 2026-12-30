package space.vvvion.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em

/** Stands in a string where the coin is drawn. A private character: no font has a picture for it, and no text of a person has it. */
internal const val COIN = '\uE0C0'
/** "2 500" and the coin: a price without the word. Shown with [CoinText] or on a [MainButton]. */
internal fun coins(value: Long) = grouped(value) + "\u00a0" + COIN

/** The coin of the vuble: a violet disc with a lighter rim and the letter V, the same in every place. */
@Composable
internal fun Coin(size: Dp, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) { coin() }
private fun DrawScope.coin() {
    val r = size.minDimension / 2; val middle = Offset(size.width / 2, size.height / 2)
    drawCircle(Brush.linearGradient(listOf(Color(0xFFE9DFFF), Color(0xFF8F74D6)), middle - Offset(r, r), middle + Offset(r, r)), r, middle)
    drawCircle(Brush.linearGradient(listOf(Color(0xFFB79CF2), Color(0xFF7A5CC4)), middle - Offset(r, r), middle + Offset(r, r)), r * .84f, middle)
    drawPath(Path().apply { moveTo(middle.x - r * .37f, middle.y - r * .32f); lineTo(middle.x, middle.y + r * .4f); lineTo(middle.x + r * .37f, middle.y - r * .32f) }, Color.White, style = Stroke(r * .24f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A text in which [COIN] is the coin itself, as tall as the letters. For a screen reader it is the word. */
@Composable
internal fun CoinText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, lineHeight: TextUnit = TextUnit.Unspecified, fontWeight: FontWeight? = null, maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip) {
    if (COIN !in text) { Text(text, modifier, color, fontSize = fontSize, lineHeight = lineHeight, fontWeight = fontWeight, maxLines = maxLines, overflow = overflow); return }
    val said = tr("вублей", "vubles", "вубль")
    val whole = remember(text, said) { buildAnnotatedString { for (one in text) if (one == COIN) appendInlineContent("coin", said) else append(one) } }
    val picture = remember { mapOf("coin" to InlineTextContent(Placeholder(1.12.em, 1.12.em, PlaceholderVerticalAlign.TextCenter)) { Canvas(Modifier.fillMaxSize()) { coin() } }) }
    Text(whole, modifier, color, fontSize = fontSize, lineHeight = lineHeight, fontWeight = fontWeight, maxLines = maxLines, overflow = overflow, inlineContent = picture)
}
