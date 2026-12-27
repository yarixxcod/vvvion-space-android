package space.vvvion.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/*
 * How things move in the native screens. Springs for everything a finger does (buttons, sheets, swipes), short eased curves for what
 * changes by itself. With animations turned off in Android every one of them ends at once: Compose follows the system scale.
 */
internal object Motion {
    /** Follows a finger or a place: quick and without a bounce. */
    fun <T> firm() = spring<T>(dampingRatio = .86f, stiffness = 520f)
    /** Something small that should feel alive. */
    fun <T> lively() = spring<T>(dampingRatio = .52f, stiffness = 620f)
    /** The standard curve of Material: starts at once, lands softly. */
    val ease: Easing = CubicBezierEasing(.2f, 0f, 0f, 1f)
}

/** The button gives way under the finger and springs back. */
@Composable
internal fun Modifier.springy(source: InteractionSource, down: Float = .92f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) down else 1f, if (pressed) Motion.firm() else Motion.lively(), label = "press")
    return graphicsLayer { scaleX = size; scaleY = size }
}

/** One of the places of the native part. [depth] tells which way it slides: deeper goes in from the right. */
internal data class Stage(val key: String, val depth: Int, val order: Int = 0, val room: RoomStore? = null)

private fun AnimatedContentTransitionScope<Stage>.between(): ContentTransform {
    val from = initialState
    val to = targetState
    val way = if (to.depth != from.depth) to.depth.compareTo(from.depth) else to.order.compareTo(from.order)
    return if (to.depth != from.depth) {
        // A page over a page: the new one comes from the side, the old one moves a third of the way and dims.
        (slideInHorizontally(tween(320, easing = Motion.ease)) { if (way > 0) it else -it / 3 } + fadeIn(tween(200), if (way > 0) 1f else .4f))
            .togetherWith(slideOutHorizontally(tween(320, easing = Motion.ease)) { if (way > 0) -it / 3 else it } + fadeOut(tween(260), if (way > 0) .3f else 1f))
            .apply { targetContentZIndex = to.depth.toFloat() }
    } else (fadeIn(tween(210, 60, Motion.ease)) + slideInHorizontally(tween(270, easing = Motion.ease)) { it / 12 * way }).togetherWith(fadeOut(tween(90)))
}

/** Changes one place for another. Every place keeps its scroll and what was typed in it. */
@Composable
internal fun Stages(now: Stage, /** The native part has just come over a page: only that is seen, not its own change of place. */ calm: Boolean = false, content: @Composable (Stage) -> Unit) {
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    AnimatedContent(now, Modifier.fillMaxSize(), { if (calm) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None else between() using SizeTransform(clip = false) }, label = "place", contentKey = { it.key }) { stage ->
        Box(Modifier.fillMaxSize()) { holder.SaveableStateProvider(stage.key) { content(stage) } }
    }
}

/** A pull down asks for everything again; the mark of the system turns until the answer is here. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun Refreshable(onRefresh: suspend () -> Unit, modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val pull = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(busy, { if (!busy) { busy = true; Buzz.tap(context); scope.launch { try { kotlinx.coroutines.coroutineScope { val least = launch { kotlinx.coroutines.delay(450) }; onRefresh(); least.join() } } finally { busy = false } } } }, modifier, pull, indicator = { PullMark(pull, busy) }, content = content)
}
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.foundation.layout.BoxScope.PullMark(pull: androidx.compose.material3.pulltorefresh.PullToRefreshState, busy: Boolean) {
    // Only whether it is there is read here; where it is, is read while drawing.
    val there by remember(pull) { derivedStateOf { pull.distanceFraction > .02f } }
    if (there || busy) Box(Modifier.align(Alignment.TopCenter).graphicsLayer { val part = pull.distanceFraction.coerceIn(0f, 1.3f); translationY = (part * 58 - 46) * density; alpha = part.coerceIn(0f, 1f); scaleX = .6f + .4f * part.coerceAtMost(1f); scaleY = scaleX }.size(44.dp).isle(LocalPalette.current), Alignment.Center) { Spinner(26.dp) }
}

/** A number that rolls to the next one: up when it grows, down when it falls. */
@Composable
internal fun Rolling(value: Int, color: Color, size: TextUnit = 13.sp) = AnimatedContent(value, transitionSpec = {
    val up = if (targetState > initialState) 1 else -1
    (slideInVertically(Motion.firm()) { it * up } + fadeIn()).togetherWith(slideOutVertically(Motion.firm()) { -it * up } + fadeOut())
}, label = "count") { Text("$it", color = color, fontSize = size, lineHeight = size * 1.3f) }

/** One icon turns into another. */
@Composable
internal fun MorphGlyph(icon: ImageVector, size: Dp, tint: Color) = AnimatedContent(icon, transitionSpec = {
    (scaleIn(Motion.lively(), .3f) + fadeIn(tween(120))).togetherWith(scaleOut(tween(110), .3f) + fadeOut(tween(90)))
}, contentAlignment = Alignment.Center, label = "icon") { Glyph(it, size, tint) }

/** A soft light that runs over a place while its content is on the way. */
@Composable
internal fun Modifier.shimmer(): Modifier {
    val p = LocalPalette.current
    val at by rememberInfiniteTransition(label = "shimmer").animateFloat(-1f, 2f, infiniteRepeatable(tween(1_300, easing = LinearEasing)), label = "light")
    return drawWithContent {
        drawContent()
        drawRect(Brush.linearGradient(listOf(Color.Transparent, p.fg.copy(alpha = .07f), Color.Transparent), Offset(size.width * at, 0f), Offset(size.width * (at + .7f), size.height)))
    }
}

/** A heart that jumps out and flies up after a double tap. */
@Composable
internal fun Heart(beat: Int, modifier: Modifier = Modifier) {
    val size = remember { Animatable(0f) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(beat) {
        if (beat == 0) return@LaunchedEffect
        size.snapTo(.3f); fade.snapTo(1f)
        size.animateTo(1f, spring(.42f, 420f))
        fade.animateTo(0f, tween(220))
        size.snapTo(0f)
    }
    if (size.value > 0f) Glyph(Icons.Heart, androidx.compose.ui.unit.Dp(92f), Color.White, modifier.graphicsLayer { scaleX = size.value; scaleY = size.value; alpha = fade.value; translationY = -(1f - fade.value) * 60f })
}
