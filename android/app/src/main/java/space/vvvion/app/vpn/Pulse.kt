package space.vvvion.app.vpn

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import space.vvvion.app.LocalPalette
import space.vvvion.app.tr

internal const val PULSE = 61
/** The top of the scale: a round number a little over the fastest second, so that the line neither touches the edge nor lies on the floor. */
internal fun pulseTop(fastest: Long): Long {
    var step = 1_000L
    while (true) { for (part in longArrayOf(1, 2, 5)) if (step * part * 8 >= fastest * 9) return maxOf(20_000L, step * part); step *= 10 }
}

/** The traffic of the last minute as it goes: the filled one is what comes, the thin one what is sent. It slides to the left all the time. */
@Composable
internal fun Pulse(all: List<Pair<Long, Long>>, say: (Long) -> String) {
    val p = LocalPalette.current
    val fastest = all.maxOfOrNull { maxOf(it.first, it.second) } ?: 0L
    val top by animateFloatAsState(pulseTop(fastest).toFloat(), tween(500), label = "top")
    val slide = remember { Animatable(0f) }
    // A new second comes in from the right edge within that second.
    LaunchedEffect(all.lastOrNull(), all.size, all.firstOrNull()) { slide.snapTo(1f); slide.animateTo(0f, tween(980, easing = LinearEasing)) }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = tr("Скорость за последнюю минуту, наибольшая ", "Speed of the last minute, at most ", "Соңғы минуттағы жылдамдық, ең жоғарысы ") + say(fastest) }, Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(92.dp)) {
            val step = size.width / (PULSE - 2); val low = size.height - 2.dp.toPx(); val high = 4.dp.toPx()
            for (part in 0..2) { val y = high + (low - high) * part / 2f; drawLine(p.fg.copy(alpha = if (part == 2) .16f else .08f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = if (part == 2) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))) }
            if (all.isEmpty()) return@Canvas
            fun place(at: Int, bytes: Long) = Offset(size.width + slide.value * step - (all.lastIndex - at) * step, low - (low - high) * (bytes / top).coerceIn(0f, 1f))
            fun line(read: (Pair<Long, Long>) -> Long) = Path().apply {
                // Through the middles between the seconds, so that a slope is a slope and not a staircase.
                var old = place(0, read(all[0])); moveTo(old.x, old.y)
                for (at in 1..all.lastIndex) { val next = place(at, read(all[at])); quadraticTo(old.x, old.y, (old.x + next.x) / 2, (old.y + next.y) / 2); old = next }
                lineTo(old.x, old.y)
            }
            clipRect {
                val down = line { it.first }
                drawPath(Path().apply { addPath(down); lineTo(place(all.lastIndex, 0).x, low); lineTo(place(0, 0).x, low); close() }, Brush.verticalGradient(listOf(p.accent.copy(alpha = .42f), Color.Transparent), 0f, low))
                drawPath(line { it.second }, p.ok, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(down, p.accent, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(tr("минуту назад", "a minute ago", "бір минут бұрын"), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp); Text(tr("шкала до ", "scale to ", "шкала ") + say(pulseTop(fastest)), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp) }
    }
}
