package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The surface of a big card. [glow]: a soft light of this colour in the upper right corner. */
internal fun Modifier.plate(p: ChatPalette, glow: Color? = null, round: Dp = 26.dp): Modifier {
    val shape = RoundedCornerShape(round)
    val lamp = glow?.let { if (p.light) vivid(it) else it }
    return clip(shape).background(p.elev).drawBehind { if (lamp != null) drawRect(Brush.radialGradient(listOf(lamp.copy(alpha = if (p.light) .26f else .34f), Color.Transparent), Offset(size.width, 0f), maxOf(size.width * .8f, 1f))) }
        .border(1.dp, if (lamp != null) lamp.copy(alpha = if (p.light) .36f else .28f) else p.hair, shape)
}
/** A thin layer of a colour under a word or an icon of the same colour. */
internal fun ChatPalette.haze(ink: Color) = if (light) vivid(ink).copy(alpha = .2f) else ink.copy(alpha = .15f)
/** An icon on a tinted square. */
@Composable
internal fun Mark(icon: ImageVector, ink: Color, size: Dp = 44.dp, round: Boolean = false) = Box(Modifier.size(size).clip(if (round) CircleShape else RoundedCornerShape(size * .32f)).background(LocalPalette.current.haze(ink)), Alignment.Center) { Glyph(icon, size * .46f, ink) }

/** The name of a group of cards. */
@Composable
internal fun PartHead(text: String, modifier: Modifier = Modifier, side: (@Composable () -> Unit)? = null) = Row(modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp, bottom = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f).semantics { heading() }, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    side?.invoke()
}
@Composable
internal fun Tag(text: String, ink: Color, modifier: Modifier = Modifier) = CoinText(text, modifier.clip(CircleShape).background(LocalPalette.current.haze(ink)).padding(horizontal = 10.dp, vertical = 5.dp), color = ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** A button with an icon before its words. */
@Composable
internal fun IconButton(icon: ImageVector, text: String, modifier: Modifier = Modifier, quiet: Boolean = false, enabled: Boolean = true, busy: Boolean = false, round: Dp = 18.dp, onClick: () -> Unit) {
    val p = LocalPalette.current
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val shape = RoundedCornerShape(round)
    val ink = if (quiet) p.fg else p.accentFg
    Row(modifier.heightIn(min = 48.dp).springy(touch, .96f).clip(shape).background(if (quiet) Color.Transparent else if (enabled) p.accent else p.accent.copy(alpha = .4f)).then(if (quiet) Modifier.border(1.dp, p.line, shape) else Modifier)
        .clickable(touch, androidx.compose.material3.ripple(), enabled && !busy, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (busy) Spinner(20.dp, ink) else Glyph(icon, 18.dp, ink)
        Text(text, Modifier.weight(1f, false), color = ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
internal fun Bar(part: Float, ink: Color, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(LocalPalette.current.soft)) { if (part > 0f) Box(Modifier.fillMaxWidth(part.coerceIn(.015f, 1f)).fillMaxHeight().clip(CircleShape).background(ink)) }

/** One row of a list inside a card, with its icon on a tinted square. */
@Composable
internal fun PlateRow(icon: ImageVector, title: String, note: String = "", ink: Color = LocalPalette.current.accentText, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Mark(icon, ink, 44.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note.isNotEmpty()) Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing() else Glyph(Lucide.Next, 17.dp, p.faint)
    }
}
