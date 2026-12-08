package space.vvvion.shell

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate as rotateModifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal val chatInter = FontFamily(Font(R.font.inter_chat_regular, FontWeight.Normal),
    Font(R.font.inter_chat_medium, FontWeight.Medium), Font(R.font.inter_chat_semibold, FontWeight.SemiBold))

internal data class ChatTurnDisplay(val model: String, val started: Long, val finished: Long = 0) {
    fun elapsed(now: Long): Long = (((if (finished > 0) finished else now) - started) / 1_000L).coerceIn(0L, 86_400L)
}

internal data class ChatPrototypePalette(
    val canvas: Color, val panel: Color, val active: Color, val bubble: Color,
    val line: Color, val ink: Color, val muted: Color, val accent: Color,
    val accentInk: Color, val lavender: Color, val logo: Color,
)

internal val prototypeGraphite = ChatPrototypePalette(
    Color(0xFF0B0B0E), Color(0xFF141418), Color(0xFF1C1C22), Color(0xFF1E1E26),
    Color(0x14FFFFFF), Color(0xFFF4F4F6), Color(0xFF8E8E98), Color(0xFF8B7CF6),
    Color(0xFF131021), Color(0xFFC5BAFA), Color(0xFF272136),
)

@Composable
internal fun chatPrototypePalette(): ChatPrototypePalette {
    val theme = MaterialTheme.colorScheme
    return if (theme.background.luminance() < .3f) {
        // AMOLED retains a true black canvas; other dark themes follow the prototype.
        if (theme.background == Color.Black) prototypeGraphite.copy(canvas = Color.Black) else prototypeGraphite
    } else ChatPrototypePalette(
        theme.background, theme.surface, theme.surfaceContainerHigh, theme.surfaceContainerHighest,
        theme.outlineVariant.copy(alpha = .65f), theme.onBackground, theme.onSurfaceVariant, theme.primary,
        theme.onPrimary, theme.primary, theme.primaryContainer,
    )
}

internal fun chatProvider(model: String): Int? = when {
    model.contains("deepseek", ignoreCase = true) -> R.drawable.chat_provider_deepseek
    model.contains("claude", ignoreCase = true) || model.contains("anthropic", ignoreCase = true) -> R.drawable.chat_provider_anthropic
    model.contains("openai", ignoreCase = true) || model.startsWith("gpt", ignoreCase = true) -> R.drawable.chat_provider_openai
    else -> null
}

@Composable
internal fun ChatModelLogo(model: String, modifier: Modifier, tint: Color) {
    val resource = chatProvider(model)
    if (resource != null) Image(painterResource(resource), null, modifier, colorFilter = ColorFilter.tint(tint))
    else CompositionLocalProvider(LocalContentColor provides tint) { ChatGlyph("spark", modifier) }
}

@Composable
internal fun ChatWelcomeOrbit(modifier: Modifier, palette: ChatPrototypePalette) {
    Canvas(modifier) {
        val u = size.width / 128f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        val center = p(64f,57f)
        val ring = Color(0xFFA99AEC)
        drawCircle(Brush.radialGradient(listOf(palette.accent.copy(alpha = .13f), Color.Transparent),
            center = center, radius = 64f * u), radius = 64f * u, center = center)
        drawCircle(Color(0xFF353145), 44f*u, center,
            style = Stroke(.75f*u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(u,4f*u))))
        drawCircle(Brush.radialGradient(listOf(Color(0xFF30274B), Color(0xFF111015)), center, 34f*u),
            radius = 33f*u, center = center)
        drawCircle(Color(0xFF44375D), 33f*u, center, style = Stroke(u))
        rotate(-31f, center) {
            drawOval(Brush.linearGradient(listOf(Color(0xFF33275E), palette.lavender), start = p(20f,80f), end = p(105f,37f)),
                topLeft = p(15f,42f), size = Size(98f*u,30f*u), style = Stroke(u))
        }
        drawPath(Path().apply {
            moveTo(63f*u,40f*u); cubicTo(63f*u,52f*u,59f*u,56f*u,47f*u,57f*u)
            cubicTo(59f*u,58f*u,63f*u,63f*u,63f*u,74f*u)
            cubicTo(65f*u,63f*u,69f*u,58f*u,81f*u,57f*u)
            cubicTo(69f*u,56f*u,65f*u,52f*u,63f*u,40f*u); close()
        }, Color(0xFFD9D0FF))
        for ((x,y) in listOf(102f to 24f, 27f to 90f)) {
            drawLine(ring, p(x-4,y),p(x+4,y),u, StrokeCap.Round)
            drawLine(ring, p(x,y-4),p(x,y+4),u, StrokeCap.Round)
        }
        drawCircle(Color(0xFF7162AE),1.5f*u,p(24f,29f))
        drawCircle(palette.accent,1.5f*u,p(108f,81f))
    }
}

@Composable
internal fun ChatProgress(
    display: ChatTurnDisplay, active: Boolean, stopping: Boolean, received: Boolean, failed: Boolean, reduced: Boolean,
) {
    val palette = chatPrototypePalette()
    var expanded by rememberSaveable(display.started) { mutableStateOf(false) }
    var now by remember(display.started) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    if (active) LaunchedEffect(display.started) {
        while (true) { now = SystemClock.elapsedRealtime(); delay(1_000) }
    }
    val title = when {
        stopping -> R.string.native_chat_stopping
        active && !received -> R.string.chat_proto_thinking
        else -> R.string.chat_proto_progress
    }
    val detail = when {
        stopping -> R.string.native_chat_stopping
        active && received -> R.string.chat_proto_stream
        active -> R.string.chat_proto_wait
        failed || !received -> R.string.chat_proto_ended
        else -> R.string.chat_proto_received
    }
    val state = stringResource(if (expanded) R.string.chat_proto_expanded else R.string.chat_proto_collapsed)
    val shimmer = if (active && !stopping && !received && !reduced) rememberInfiniteTransition(label = "prototype shimmer")
        .animateFloat(-1f, 2f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "prototype shimmer position")
        else null
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = palette.panel,
        contentColor = palette.ink, border = BorderStroke(1.dp, palette.line)) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = state }
                .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                CompositionLocalProvider(LocalContentColor provides palette.lavender) {
                    ChatGlyph("spark", Modifier.size(18.dp))
                }
                val style = androidx.compose.ui.text.TextStyle(fontFamily = chatInter, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                val textModifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
                if (shimmer != null) {
                    val point = shimmer.value * 155f
                    Text(stringResource(title), textModifier,
                        style = style.copy(brush = Brush.horizontalGradient(listOf(palette.lavender, palette.ink, palette.lavender), point-45f,point+45f)))
                } else Text(stringResource(title), textModifier, color = palette.ink, style = style)
                Text(stringResource(R.string.chat_redesign_elapsed, display.elapsed(now)),
                    fontSize = 12.sp, color = palette.muted)
                CompositionLocalProvider(LocalContentColor provides palette.muted) {
                    if (expanded) ChatGlyph("chevron", Modifier.size(15.dp).rotateModifier(180f))
                    else ChatGlyph("chevron", Modifier.size(15.dp))
                }
            }
            if (expanded) {
                HorizontalDivider(color = palette.line)
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(detail), color = palette.ink, fontSize = 13.sp, lineHeight = 19.sp)
                    Text(stringResource(R.string.chat_proto_not_reasoning), color = palette.muted, fontSize = 12.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}
