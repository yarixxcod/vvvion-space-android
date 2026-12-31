package space.vvvion.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How the light of a place lies on a person: the same numbers are on the site. */
private val LIGHT = mapOf("canal" to Color(222, 226, 246), "courtyard" to Color(178, 186, 222), "staircase" to Color(232, 234, 226), "flat" to Color(255, 243, 228), "bedroom" to Color(250, 226, 200), "dawn" to Color(255, 236, 232), "gala" to Color(255, 230, 196),
    "balcony" to Color(196, 206, 246), "shop" to Color(255, 226, 188), "vault" to Color(204, 176, 142), "morning" to Color(255, 246, 240), "roof" to Color(186, 196, 240))
internal fun bodyOf(who: String, wear: String, coat: String, look: NvLook) = when (who) { "alisa" -> "alisa-$wear-${look.hair}"; "dmitry" -> "dmitry-$coat"; else -> who }
internal fun faceOf(who: String, coat: String) = if (who == "dmitry" && coat == "bare") "bare" else who

/** Where a person stands: the shift of the middle, how large, and from which side the way in is. */
internal enum class NvPlace(val shift: Float, val size: Float, val from: Float) { One(-.5f, 1f, 0f), OneLeft(-.54f, 1f, -.34f), OneRight(-.46f, 1f, .34f), Left(-.8f, 1.05f, -.34f), Right(-.24f, 1.1f, .34f) }
internal class NvPerson(val who: String, val wear: String, val coat: String, val mood: String, val place: NvPlace, val talking: Boolean = false)

/** The picture that was asked for, and until it comes the one that stood here before. */
@Composable
internal fun novellaPicture(files: NovellaFiles, name: String): ImageBitmap? {
    var shown by remember { mutableStateOf(files.ready(name)) }
    LaunchedEffect(name) { var wait = 1_500L; while (true) { val one = files.picture(name); if (one != null) { shown = one; break }; delay(wait); wait = min(wait * 2, 20_000L) } }
    return files.ready(name) ?: shown
}

@Composable
internal fun NvActor(files: NovellaFiles, faces: Map<String, NvFace>, one: NvPerson, look: NvLook, bg: String, width: Dp, height: Dp, high: Float, lift: Float, still: Boolean) {
    // Both pictures change together, so a face never lies on another body.
    val body = bodyOf(one.who, one.wear, one.coat, look); val key = faceOf(one.who, one.coat)
    var drawn by remember { mutableStateOf<Triple<ImageBitmap, ImageBitmap, NvFace>?>(null) }
    LaunchedEffect(body, key) { val face = faces[key] ?: return@LaunchedEffect; var wait = 1_500L
        while (true) { val skin = files.picture(body); val sheet = files.picture("face-$key"); if (skin != null && sheet != null) { drawn = Triple(skin, sheet, face); break }; delay(wait); wait = min(wait * 2, 20_000L) } }
    val duo = one.place == NvPlace.Left || one.place == NvPlace.Right; val bare = key == "bare"
    val boxWide = min(height.value * high * 2 / 3, width.value * 1.18f).dp; val boxHigh = boxWide * 1.5f
    val shift by animateFloatAsState(one.place.shift, tween(700, easing = FastOutSlowInEasing), label = "place")
    val size by animateFloatAsState(one.place.size, tween(900), label = "size")
    val come = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, tween(950, easing = androidx.compose.animation.core.LinearOutSlowInEasing)) }
    val live = rememberInfiniteTransition(label = "live")
    val breath by live.animateFloat(0f, 1f, infiniteRepeatable(tween(2_100, easing = FastOutSlowInEasing), RepeatMode.Reverse), "breath")
    val sway by live.animateFloat(0f, 1f, infiniteRepeatable(tween(3_500, easing = FastOutSlowInEasing), RepeatMode.Reverse), "sway")
    var shut by remember { mutableStateOf(false) }
    var mouth by remember { mutableIntStateOf(0) }
    if (!still) LaunchedEffect(Unit) { while (true) { delay(1_800 + Random.nextLong(3_600)); shut = true; delay(130); shut = false } }
    LaunchedEffect(one.talking) { mouth = 0; if (one.talking && !still) while (true) { mouth = intArrayOf(0, 1, 2, 1, 2, 0, 1).random(); delay(95) } }
    // The body answers the feeling: a start, a shiver of anger, a step closer.
    val x = remember { Animatable(0f) }; val y = remember { Animatable(0f) }; val turn = remember { Animatable(0f) }; val near = remember { Animatable(1f) }
    LaunchedEffect(one.mood, body) { if (still) return@LaunchedEffect; coroutineScope { when (one.mood) {
        "surprise" -> launch { y.animateTo(0f, keyframes { durationMillis = 420; -.022f at 190 }) }
        "angry" -> launch { x.animateTo(0f, keyframes { durationMillis = 380; -.011f at 95; .011f at 190; -.006f at 285 }) }
        "sad" -> { launch { y.animateTo(.006f, keyframes { durationMillis = 1_100; .016f at 550 }) }; launch { turn.animateTo(0f, keyframes { durationMillis = 1_100; -.7f at 550 }) } }
        "smile", "smirk" -> { launch { y.animateTo(0f, keyframes { durationMillis = 620; -.008f at 310 }) }; launch { turn.animateTo(0f, keyframes { durationMillis = 620; .7f at 310 }) } }
        "blush" -> launch { turn.animateTo(0f, keyframes { durationMillis = 1_000; 1.1f at 500 }) }
    }; launch { near.animateTo(when (one.mood) { "passion" -> 1.045f; "tender" -> 1.025f; else -> 1f }, tween(1_250)) } } }
    val light = LIGHT[bg] ?: Color.White
    Box(Modifier.fillMaxSize(), Alignment.BottomStart) {
        Canvas(Modifier.wrapContentSize(Alignment.BottomStart, true).requiredSize(boxWide, boxHigh).graphicsLayer {
            transformOrigin = TransformOrigin(.5f, 1f)
            // The steps of the way in: closer to the place, a little up and down.
            val left = 1 - come.value; val steps = sin(come.value * 9.4f) * left
            translationX = width.toPx() / 2 + (shift + one.place.from * left + x.value + (if (duo) (if (one.place == NvPlace.Left) 1 else -1) * sway * .012f else 0f)) * this.size.width
            translationY = -lift * height.toPx() + (y.value - kotlin.math.abs(steps) * .014f + if (bare) (if (duo) .27f else .08f) else 0f) * this.size.height
            rotationZ = turn.value + steps * .6f + if (duo) sway * .5f else 0f
            val all = size * near.value * if (bare) (if (duo) 1.42f else 1.12f) else 1f
            scaleX = all * (1 + breath * .004f); scaleY = all * (1 + breath * .011f)
            alpha = (come.value * 3).coerceAtMost(1f); compositingStrategy = CompositingStrategy.Offscreen
        }) {
            val (skin, sheet, face) = drawn ?: return@Canvas
            val scale = min(this.size.width / skin.width, this.size.height / skin.height)
            val far = Offset((this.size.width - skin.width * scale) / 2, this.size.height - skin.height * scale)
            val filter = if (light == Color.White) null else ColorFilter.tint(light, BlendMode.Modulate)
            fun put(from: ImageBitmap, sx: Int, sy: Int, to: IntArray, mode: BlendMode = BlendMode.SrcOver) {
                val start = IntOffset(kotlin.math.floor(far.x + to[0] * scale).toInt(), kotlin.math.floor(far.y + to[1] * scale).toInt())
                val end = IntOffset(kotlin.math.ceil(far.x + (to[0] + to[2]) * scale).toInt(), kotlin.math.ceil(far.y + (to[1] + to[3]) * scale).toInt())
                drawImage(from, IntOffset(sx, sy), IntSize(to[2], to[3]), start, IntSize(end.x - start.x, end.y - start.y), colorFilter = if (mode == BlendMode.SrcOver) filter else null, blendMode = mode)
            }
            val whole = intArrayOf(0, 0, skin.width, skin.height)
            put(skin, 0, 0, whole)
            val row = face.moods.indexOf(one.mood).coerceAtLeast(0) * face.row; val side = face.face[2] * face.colors.size
            put(sheet, face.colors.indexOf(look.eyes).coerceAtLeast(0) * face.face[2], row, face.face)
            if (mouth > 0) put(sheet, side + (mouth - 1) * face.mouth[2], row + face.eyes[3], face.mouth)
            if (shut) put(sheet, side, row, face.eyes)
            put(skin, 0, 0, whole, BlendMode.DstIn)
        }
    }
}

/** A place: it drifts slowly, and on foot it comes closer step by step. */
@Composable
internal fun NvScene(files: NovellaFiles, bg: String, walk: Int, still: Boolean, modifier: Modifier = Modifier) = Box(modifier.clipToBounds()) {
    val live = rememberInfiniteTransition(label = "place")
    val drift by live.animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = FastOutSlowInEasing), RepeatMode.Reverse), "drift")
    key(bg, walk) {
        val picture = novellaPicture(files, "bg-$bg")
        val show = remember { Animatable(if (still) 1f else 0f) }
        val go = remember { Animatable(if (walk > 0 && !still) 0f else 1f) }
        LaunchedEffect(picture != null) { if (picture != null) show.animateTo(1f, tween(700)) }
        LaunchedEffect(Unit) { go.animateTo(1f, tween(3_400, easing = LinearEasing)) }
        if (picture != null) Image(picture, null, Modifier.fillMaxSize().graphicsLayer {
            val left = 1 - go.value; val part = if (still) 0f else drift
            val all = 1.02f + .07f * part + left * .18f; scaleX = all; scaleY = all
            translationX = -part * .01f * size.width + sin(go.value * 12.5f) * left * .008f * size.width
            translationY = -part * .006f * size.height - kotlin.math.abs(sin(go.value * 12.5f)) * left * .014f * size.height
            alpha = show.value
        }, contentScale = ContentScale.Crop)
    }
}

/** Drops in front of the scene, drawn only while it rains outside. */
@Composable
internal fun NvRain(heavy: Boolean) {
    val drops = remember(heavy) { List(if (heavy) 130 else 75) { Triple(Random.nextFloat(), Random.nextFloat(), .4f + Random.nextFloat() * .6f) } }
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(heavy) { val from = withFrameNanos { it }; while (true) withFrameNanos { time = (it - from) / 1_000_000f } }
    Canvas(Modifier.fillMaxSize()) { val speed = if (heavy) .0021f else .0014f; val wide = 1.dp.toPx()
        for ((x, y, near) in drops) { val run = y + time * near * speed; val fall = run % 1.05f; val turn = (run / 1.05f).toInt()
            val at = Offset((((x + turn * .37f) % 1f) * 1.1f - fall * .07f) * size.width, fall * size.height)
            drawLine(Color(0xFFCFDCFF).copy(alpha = near * .3f), at, at + Offset(-3 * near * wide, 26 * near * wide), wide) } }
}

/** The dusk under the words, and the warmth when two are close. */
@Composable
internal fun NvShade(hot: Boolean) {
    val warm by animateFloatAsState(if (hot) 1f else 0f, tween(1_400), label = "warm")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x990B0D15), .2f to Color.Transparent, .48f to Color.Transparent, .92f to Color(0xD90B0D15), 1f to Color(0xD90B0D15))))
    if (warm > 0f) { val candle by rememberInfiniteTransition(label = "candle").animateFloat(.82f, 1f, infiniteRepeatable(keyframes { durationMillis = 3_100; .82f at 0; 1f at 900; .78f at 1_700; .95f at 2_300; .82f at 3_100 }), "candle")
        Canvas(Modifier.fillMaxSize()) { drawRect(Brush.radialGradient(.34f to Color.Transparent, 1f to Color(0xCC3A0F1C), center = Offset(size.width / 2, size.height * .42f), radius = size.maxDimension * .62f), alpha = warm * candle, size = Size(size.width, size.height)) } }
}
@Composable
internal fun NvFlash(count: Int) {
    if (count == 0) return
    val light = remember { Animatable(0f) }
    LaunchedEffect(count) { light.snapTo(0f); light.animateTo(0f, keyframes { durationMillis = 750; .85f at 45; .1f at 165; .5f at 240 }) }
    Canvas(Modifier.fillMaxSize()) { if (light.value > 0f) drawRect(Color(0xFFEEF3FF), alpha = light.value) }
}
