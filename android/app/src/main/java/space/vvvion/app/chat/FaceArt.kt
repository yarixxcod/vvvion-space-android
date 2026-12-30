package space.vvvion.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.currentCoroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The six assistants of the site (model-face.tsx), drawn by the phone itself: the same shapes in the same field of 120 by 120. */
internal enum class AiFaceKind(val id: String, val light: Color, val middle: Color, val shade: Color) {
    Pebble("pebble", Color(0xFFB8ADD4), Color(0xFF8778AD), Color(0xFF534675)), Moon("moon", Color(0xFF89A6C4), Color(0xFF567291), Color(0xFF2E4159)),
    Spark("spark", Color(0xFFFFD97D), Color(0xFFF0A83C), Color(0xFFB86B18)), Visor("visor", Color(0xFF96BA97), Color(0xFF6C946E), Color(0xFF48694A)),
    Bloom("bloom", Color(0xFFA8899F), Color(0xFF7C5D73), Color(0xFF4E3647)), Pixel("pixel", Color(0xFFB8785C), Color(0xFF8F543B), Color(0xFF5C3221));

    val title get() = when (this) {
        Pebble -> tr("Камешек", "Pebble", "Малтатас"); Moon -> tr("Луна", "Moon", "Ай"); Spark -> tr("Искра", "Spark", "Ұшқын")
        Visor -> tr("Визор", "Visor", "Қалқанша"); Bloom -> tr("Бутон", "Bud", "Бүршік"); Pixel -> tr("Пиксель", "Pixel", "Пиксель")
    }
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Pebble }
}
internal enum class FaceMood { CALM, THINK, TALK, JOY, OOPS }

/** How the whole body stands at a moment: up and down in parts of its height, its squash and its lean. */
internal data class Pose(val up: Float = 0f, val wide: Float = 1f, val tall: Float = 1f, val lean: Float = 0f)
private fun wave(t: Float, seconds: Float) = sin(2 * PI.toFloat() * t / seconds)
/** [strong] is for the big one on its floor; beside an answer the same moves are smaller. */
internal fun poseOf(mood: FaceMood, t: Float, strong: Boolean = true): Pose {
    val k = if (strong) 1f else .55f
    return when (mood) {
        FaceMood.CALM -> { val b = (wave(t, 3.6f) + 1) / 2; Pose(.014f * b * k, 1 - .012f * b * k, 1 + .018f * b * k) }
        FaceMood.THINK -> { val b = wave(t, 3.2f); Pose(.012f * (b + 1) * k, lean = 4f * b * k) }
        FaceMood.TALK -> { val b = (wave(t, 1.2f) + 1) / 2; val c = wave(t, .52f); Pose(.014f * b * k, 1 - .012f * c * k, 1 + .02f * c * k, 1.6f * wave(t, 2.3f) * k) }
        FaceMood.JOY -> {
            val part = (t % 1.05f) / 1.05f
            // A crouch, a flight along a curve and a soft landing.
            if (part < .16f || part > .84f) { val c = sin(PI.toFloat() * (if (part < .16f) part / .16f else (part - .84f) / .16f)); Pose(0f, 1 + .09f * c * k, 1 - .1f * c * k) }
            else { val f = (part - .16f) / .68f; val h = 4 * f * (1 - f); Pose(.2f * h * k, 1 - .03f * h * k, 1 + .05f * h * k, 5f * sin(2 * PI.toFloat() * f) * k) }
        }
        FaceMood.OOPS -> { val b = wave(t, 2.6f); Pose(-.006f * k, 1 + .025f * k + .01f * b * k, 1 - .04f * k - .012f * b * k, 1.5f * b * k) }
    }
}
/** 1: open eyes, near 0: closed for a moment. Two blinks in a row now and then. */
internal fun blinkAt(t: Float): Float { val at = t % 6.7f; val near = minOf(abs(at - 3f), abs(at - 3.35f).let { if ((t / 6.7f).toInt() % 3 == 0) it else 9f }); return if (near < .09f) .1f + near / .09f * .9f else 1f }

/** Seconds that go only while something looks at them, and stand still when a person has turned animations off. */
@Composable
internal fun rememberClock(on: Boolean): State<Float> {
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(on) {
        if (!on) { clock.floatValue = 0f; return@LaunchedEffect }
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        val from = withFrameNanos { it } - (clock.floatValue * 1e9f).toLong()
        while (true) withFrameNanos { clock.floatValue = (it - from) / 1e9f }
    }
    return clock
}

private val paths = HashMap<String, Path>()
private fun shape(d: String): Path = paths.getOrPut(d) { PathParser().parsePathString(d).toPath() }
private val Ink = Color(0xFF1E1828)
private val Mouth = Color(0xFF23192D)
private fun line(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
private fun DrawScope.disc(color: Color, x: Float, y: Float, r: Float, alpha: Float = 1f) = drawCircle(color, r, Offset(x, y), alpha)
private fun DrawScope.oval(color: Color, x: Float, y: Float, rx: Float, ry: Float, alpha: Float = 1f) = drawOval(color, Offset(x - rx, y - ry), Size(rx * 2, ry * 2), alpha)
private fun DrawScope.box(brush: Brush, x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(brush, Offset(x, y), Size(w, h), CornerRadius(r))

/** The body without the face. With [flat] it is one dark shape: the side of the figure when it is turned. The field is 120 by 120. */
internal fun DrawScope.shell(kind: AiFaceKind, flat: Color? = null) {
    fun ink(color: Color) = flat ?: color
    fun round(x: Float, y: Float, r: Float, mid: Float) = if (flat != null) SolidColor(flat) else Brush.radialGradient(0f to kind.light, mid to kind.middle, 1f to kind.shade, center = Offset(x, y), radius = r)
    fun fall(top: Float, bottom: Float, right: Float) = if (flat != null) SolidColor(flat) else Brush.linearGradient(0f to kind.light, .57f to kind.middle, 1f to kind.shade, start = Offset(24f, top), end = Offset(right, bottom))
    when (kind) {
        AiFaceKind.Pebble -> {
            drawPath(shape("M62 18C84 18 103 44 103 69C103 93 85 102 60 102C35 102 17 92 17 69C17 45 39 18 62 18Z"), round(48f, 41f, 62f, .55f))
            if (flat == null) rotate(-18f, Offset(47f, 31f)) { oval(Color.White, 47f, 31f, 14f, 6f, .16f) }
        }
        AiFaceKind.Moon -> {
            drawCircle(round(47f, 41f, 61f, .58f), 42f, Offset(60f, 60f))
            if (flat == null) {
                for ((x, y, r) in listOf(Triple(31f, 46f, 5.5f), Triple(27f, 65f, 4f), Triple(38f, 83f, 6f), Triple(88f, 73f, 5f), Triple(85f, 54f, 3f))) disc(Color(0xFF3B516B), x, y, r, .52f)
                drawPath(shape("M77 27A8.5 8.5 0 1 0 85 41A6.5 6.5 0 1 1 77 27Z"), Color(0xFFF7EFC8))
            }
        }
        AiFaceKind.Spark -> {
            drawPath(shape("M26 50L20 20 48 33ZM94 50L100 20 72 33Z"), ink(Color(0xFFE0942B)))
            if (flat == null) drawPath(shape("M28 45L24 26 42 35ZM92 45L96 26 78 35Z"), Color(0xFFB86820))
            drawPath(shape("M22 63C14 66 15 74 25 77C30 92 44 99 60 99C76 99 90 92 95 77C105 74 106 66 98 63C98 42 82 29 60 29C57 22 53 22 50 28C46 25 43 26 42 32C29 37 22 48 22 63Z"), round(52f, 48f, 60f, .55f))
            if (flat == null) drawPath(shape("M31 74C36 89 48 95 60 95C72 95 84 89 89 74C82 70 72 72 60 72C48 72 38 70 31 74Z"), Color(0xFFFFE8B0), .55f)
        }
        AiFaceKind.Bloom -> {
            drawPath(shape("M58 31C52 21 44 19 42 23C45 28 52 32 58 33Z"), ink(Color(0xFF8F6C84)))
            drawPath(shape("M60 31C67 19 76 18 78 22C74 28 67 32 60 33Z"), ink(Color(0xFF9E7A93)))
            drawPath(shape("M23 58C12 52 12 45 19 45C25 46 28 51 28 56ZM97 58C108 52 108 45 101 45C95 46 92 51 92 56Z"), ink(Color(0xFF7C5D73)))
            drawPath(shape("M60 28C76 28 97 46 97 70C97 91 81 101 60 101C39 101 23 91 23 70C23 46 44 28 60 28Z"), round(51f, 51f, 52f, .58f))
        }
        AiFaceKind.Visor -> {
            drawLine(ink(Color(0xFF6C946E)), Offset(60f, 22f), Offset(60f, 33f), 4f, StrokeCap.Round); disc(ink(Color(0xFF96BA97)), 60f, 19f, 4.5f)
            box(SolidColor(ink(Color(0xFF5B805D))), 17f, 54f, 9f, 20f, 4.5f); box(SolidColor(ink(Color(0xFF5B805D))), 94f, 54f, 9f, 20f, 4.5f)
            box(fall(32f, 94f, 24f), 24f, 32f, 72f, 62f, 18f)
            if (flat == null) { screen(33f, Color(0xFF182219), Color(0xFF3C573E), 11f); for (x in listOf(73f, 79f, 85f)) disc(Color(0xFF436145), x, 87f, 2f) }
        }
        AiFaceKind.Pixel -> {
            drawLine(ink(Color(0xFF9E6046)), Offset(76f, 34f), Offset(84f, 20f), 3.5f, StrokeCap.Round); disc(ink(Color(0xFFB8785C)), 85f, 19f, 3.5f)
            box(fall(34f, 94f, 98f), 22f, 34f, 76f, 60f, 15f)
            if (flat == null) { screen(30f, Color(0xFF211612), Color(0xFF5E3626), 9f); for (x in listOf(33f, 38f, 43f)) box(SolidColor(Color(0xFF5C3221)), x, 85f, 3f, 5f, 1f); disc(Color(0xFFB8785C), 77f, 87f, 2.2f) }
        }
    }
}
private fun DrawScope.screen(x: Float, fill: Color, edge: Color, r: Float) { drawRoundRect(fill, Offset(x, 42f), Size(54f, 39f), CornerRadius(r)); drawRoundRect(edge, Offset(x, 42f), Size(54f, 39f), CornerRadius(r), Stroke(2.5f)) }

/** Eyes, brows and the mouth. [t] moves the lids and the lips. */
internal fun DrawScope.looks(kind: AiFaceKind, mood: FaceMood, t: Float) {
    val lips = .72f + .44f * (wave(t, 1.1f) + 1) / 2
    when (kind) { AiFaceKind.Pixel -> pixels(mood); AiFaceKind.Visor -> lamps(mood, lips); else -> soft(kind, mood, blinkAt(t), lips) }
}
private fun DrawScope.soft(kind: AiFaceKind, mood: FaceMood, open: Float, lips: Float) {
    val cat = kind == AiFaceKind.Spark
    val eye = when (kind) { AiFaceKind.Moon, AiFaceKind.Spark -> 62f; AiFaceKind.Bloom -> 64f; else -> 63f }
    val mouth = when (kind) { AiFaceKind.Spark -> 78f; AiFaceKind.Bloom -> 77f; else -> 75f }
    val cheek = when (kind) { AiFaceKind.Moon -> 70f; AiFaceKind.Pebble -> 71f; else -> 72f }
    val r = if (cat) 6.4f else 6.2f
    val joy = mood == FaceMood.JOY; val think = mood == FaceMood.THINK
    for (x in listOf(38f, 82f)) oval(Color(0xFFE88AA6), x, cheek, 6.5f, 3.8f, if (joy) .45f else if (mood == FaceMood.CALM) .25f else .18f)
    for ((at, x) in listOf(44f, 76f).withIndex()) {
        if (joy) drawPath(Path().apply { moveTo(x - 6, eye + 1); quadraticTo(x, eye - 7, x + 6, eye + 1) }, Ink, style = line(3.2f))
        else scale(1f, if (think) 1f else open, Offset(x, eye)) {
            if (think) disc(Color(0xFFF5F3FA), x, eye, r + .8f)
            disc(Color(0xFF1B1526), x + if (think) 1.8f else 0f, eye - if (think) 1.6f else 0f, r - if (think) 1.4f else 0f)
            disc(Color.White, x + if (think) 3f else -1.8f, eye - if (think) 2.8f else 2f, if (think) 1.7f else 2.1f)
            if (!think) disc(Color.White, x + 1.8f, eye + 2, .9f, .65f)
        }
        val top = if (think) (if (at == 1) 11f else 16f) else if (joy) 14f else 13f
        val sad = if (mood == FaceMood.OOPS) (if (at == 0) 2.5f else -2.5f) else 0f
        drawPath(Path().apply { moveTo(x - 5, eye - 11 + sad); quadraticTo(x, eye - top, x + 5, eye - (if (think && at == 1) 9f else 11f) - sad) }, Color(0xFF2C243B), if (think) 1f else .8f, line(if (think) 2.4f else 2.2f))
    }
    if (cat) oval(Color(0xFF2D1C16), 60f, mouth - 6, 3.2f, 2.2f)
    when {
        joy -> {
            if (cat) drawPath(shape("M51 70Q55.5 74 60 70Q64.5 74 69 70"), Mouth, style = line(2.6f))
            val lip = shape(if (cat) "M54 72Q60 82 66 72Z" else "M51 72Q60 83 69 72Z")
            drawPath(lip, Color(0xFF3A1D2E)); if (!cat) drawPath(lip, Mouth, style = line(2f))
            drawPath(shape(if (cat) "M56.5 76.5Q60 79.5 63.5 76.5Z" else "M54.5 76.5Q60 80.5 65.5 76.5Z"), Color(0xFFEF7A96))
        }
        mood == FaceMood.TALK -> scale(1f, lips, Offset(60f, mouth + 1)) {
            oval(Color(0xFF3A1D2E), 60f, mouth + 1, 5.5f, 4.5f); drawOval(Mouth, Offset(54.5f, mouth - 3.5f), Size(11f, 9f), style = Stroke(1.8f)); oval(Color(0xFFEF7A96), 60f, mouth + 3.2f, 3f, 1.8f)
        }
        else -> drawPath(Path().apply { when {
            think || mood == FaceMood.OOPS -> { moveTo(55f, mouth + 1); quadraticTo(60f, mouth - if (think) 2 else 5, 65f, mouth + 1) }
            cat -> { moveTo(52f, mouth - 2); quadraticTo(56f, mouth + 2, 60f, mouth - 1.5f); quadraticTo(64f, mouth + 2, 68f, mouth - 2) }
            else -> { moveTo(53f, mouth - 1); quadraticTo(60f, mouth + 4, 67f, mouth - 1) }
        } }, Mouth, style = line(2.6f))
    }
}
private fun DrawScope.lamps(mood: FaceMood, lips: Float) {
    val color = Color(0xFFF5E6A8)
    when (mood) {
        FaceMood.THINK -> { drawPath(shape("M40 53H49M71 55H80M51 70Q57 67 62 70"), color, style = line(2.6f)); disc(color, 45f, 58f, 2.8f); disc(color, 76f, 59f, 2.8f); for (x in listOf(67f, 72f, 77f)) disc(color, x, 72f, 1.6f) }
        FaceMood.TALK -> { disc(color, 45f, 56f, 4f); disc(color, 75f, 56f, 4f); scale(1f, lips, Offset(60f, 70f)) { drawPath(shape("M49 69Q54 66 60 69Q66 66 71 69Q66 75 60 73Q54 75 49 69Z"), color) } }
        else -> {
            drawPath(shape(if (mood == FaceMood.JOY) "M39 58Q44 51 49 58M71 58Q76 51 81 58" else if (mood == FaceMood.OOPS) "M40 54Q44.5 60 49 54M71 54Q75.5 60 80 54" else "M40 58Q44.5 52 49 58M71 58Q75.5 52 80 58"), color, style = line(3.2f))
            if (mood == FaceMood.JOY) drawPath(shape("M50 67Q60 78 70 67Z"), color) else drawPath(shape(if (mood == FaceMood.OOPS) "M51 69Q60 62 69 69" else "M51 67Q60 74 69 67"), color, style = line(3.2f))
        }
    }
}
private val EYES = listOf(39 to 52, 67 to 52)
private fun DrawScope.pixels(mood: FaceMood) {
    val color = Color(0xFFF7C594)
    fun dot(x: Int, y: Int, w: Int, h: Int, ink: Color = color) = drawRect(ink, Offset(x.toFloat(), y.toFloat()), Size(w.toFloat(), h.toFloat()))
    if (mood != FaceMood.JOY && mood != FaceMood.THINK) for ((x, y) in EYES) { drawRoundRect(color, Offset(x.toFloat(), y.toFloat()), Size(8f, 9f), CornerRadius(2f)); dot(x + 2, y + 2, 3, 3, Color(0xFF2A1C17)) }
    when (mood) {
        FaceMood.CALM -> { dot(51, 69, 14, 3); dot(48, 67, 3, 3); dot(65, 67, 3, 3) }
        FaceMood.TALK -> { dot(50, 67, 16, 4); dot(53, 71, 10, 4) }
        FaceMood.JOY -> { for (x in listOf(38, 66)) { dot(x, 54, 4, 4); dot(x + 4, 50, 4, 4); dot(x + 8, 54, 4, 4) }; dot(48, 68, 20, 4); dot(52, 72, 12, 4) }
        FaceMood.THINK -> { dot(38, 54, 10, 3); dot(41, 57, 4, 3); dot(64, 54, 10, 3); dot(67, 57, 4, 3); dot(52, 70, 10, 3); dot(77, 46, 5, 3); dot(80, 49, 3, 4); dot(77, 53, 4, 3); dot(77, 58, 3, 3) }
        FaceMood.OOPS -> { dot(51, 67, 14, 3); dot(48, 69, 3, 3); dot(65, 69, 3, 3) }
    }
}
/** Draws in the field of 120 by 120, whatever the size of the place. */
internal fun DrawScope.field(draw: DrawScope.() -> Unit) = scale(size.minDimension / 120f, size.minDimension / 120f, Offset.Zero) { draw() }

/** The assistant beside its words. Only the one that is busy moves: a long talk does not wake the screen for every old answer. */
@Composable
internal fun AiFace(kind: AiFaceKind, mood: FaceMood, size: Dp, modifier: Modifier = Modifier, alive: Boolean = false) = AiFace(remember(kind) { Skin(kind) }, mood, size, modifier, alive)
@Composable
internal fun AiFace(skin: Skin, mood: FaceMood, size: Dp, modifier: Modifier = Modifier, alive: Boolean = false) {
    val kind = skin.kind
    val clock = rememberClock(alive)
    Canvas(modifier.size(size).graphicsLayer {
        val pose = if (alive) poseOf(mood, clock.value, false) else Pose()
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, .86f)
        translationY = -pose.up * this.size.height; scaleX = pose.wide; scaleY = pose.tall; rotationZ = pose.lean
    }) { field { skin.look?.let { lookFigure(skin, it, mood, if (alive) clock.value else 1f, deep = false); return@field }; shell(kind); translate { looks(kind, mood, if (alive) clock.value else 1f) } } }
}
