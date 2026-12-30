package space.vvvion.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Where a figure bends, in percent of its picture: the hip, the edges of the legs, the line between them above and below, both eyes and the mouth with half of their widths. */
internal class CareerRig(val hip: Float, val left: Float, val right: Float, val mid: Float, val foot: Float, val eyes: List<Float>, val mouth: List<Float>, val skin: Int, val lip: Int)
/** A note of Vova: [mood] is what he feels when it is read. */
internal class CareerPage(val mood: String, val text: CareerWords)

/** The sounds of the game, drawn by scripts/career-sounds.mjs of the site. They lie over the music and do not stop it. */
internal class CareerSounds(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("games", Context.MODE_PRIVATE)
    var on by mutableStateOf(prefs.getBoolean("career-sound", true)); private set
    private val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val all = mapOf(
        "tap" to R.raw.career_s_tap, "crit" to R.raw.career_s_crit, "coin" to R.raw.career_s_coin, "buy" to R.raw.career_s_buy, "step" to R.raw.career_s_step, "order" to R.raw.career_s_order,
        "rush" to R.raw.career_s_rush, "up" to R.raw.career_s_up, "page" to R.raw.career_s_page, "laugh" to R.raw.career_s_laugh, "joy" to R.raw.career_s_joy, "cry" to R.raw.career_s_cry,
    ).mapValues { pool.load(app, it.value, 1) }
    fun play(name: String, loud: Float = .5f) { if (on) all[name]?.let { pool.play(it, loud, loud, 1, 0, 1f) } }
    fun toggle() { on = !on; prefs.edit().putBoolean("career-sound", on).apply(); play("coin") }
    /** How many notes of the book were seen: the tab keeps a dot for the rest. */
    var read by mutableStateOf(prefs.getInt("career-notes", 0)); private set
    fun reads(count: Int) { if (count == read) return; read = count; prefs.edit().putInt("career-notes", count).apply() }
    fun close() = pool.release()
}

/** How high a leg is at this [part] of a step: every leg works a half of it and rests the other half. */
internal fun careerLift(part: Float): Float { val at = ((part % 1f) + 1f) % 1f; return if (at < .5f) sin(at * 2 * PI.toFloat()) else 0f }

private const val WIDE = 680f
private const val TALL = 880f
private val InkOfFace = Color(0xFF21130F)
private val Throat = Color(0xFF6B1F22)

/** The figure of the picture drawn by its bones: whole while he stands, in three parts while he walks, with another face while he feels. */
internal class CareerBones(private val rig: CareerRig) {
    private fun shape(vararg points: Float) = Path().apply { for (at in points.indices step 2) if (at == 0) moveTo(points[0] * WIDE / 100, points[1] * TALL / 100) else lineTo(points[at] * WIDE / 100, points[at + 1] * TALL / 100); close() }
    private val up = rig.hip - 2.5f
    private val body = shape(0f, 0f, 100f, 0f, 100f, 86f, rig.right, 86f, rig.right, rig.hip, rig.left, rig.hip, rig.left, 86f, 0f, 86f)
    private val legLeft = shape(rig.left, up, rig.mid + .3f, up, rig.foot + .3f, 100f, 0f, 100f, 0f, 86f, rig.left, 86f)
    private val legRight = shape(rig.mid - .3f, up, rig.right, up, rig.right, 86f, 100f, 86f, 100f, 100f, rig.foot - .3f, 100f)
    private val e = rig.eyes[4] * WIDE / 100
    private val w = rig.mouth[2] * WIDE / 100
    private val mouth = Offset(rig.mouth[0] * WIDE / 100, rig.mouth[1] * TALL / 100)
    private val pair = listOf(Offset(rig.eyes[0] * WIDE / 100, rig.eyes[1] * TALL / 100), Offset(rig.eyes[2] * WIDE / 100, rig.eyes[3] * TALL / 100))
    private fun Path.to(cx: Float, cy: Float, x: Float, y: Float) = quadraticTo(cx, cy, x, y)
    private fun eye(at: Offset, side: Float, middle: Float) = Path().apply { moveTo(at.x - e * .85f, at.y + e * side); to(at.x, at.y + e * middle, at.x + e * .85f, at.y + e * side) }
    private val glad = pair.map { eye(it, .32f, -.95f) }
    private val shut = pair.map { eye(it, -.1f, .75f) }
    private fun grin(deep: Float) = Path().apply { val (x, y) = mouth
        moveTo(x - w, y - w * .32f); to(x, y - w * .06f, x + w, y - w * .32f); to(x + w * .82f, y + w * deep, x, y + w * deep); to(x - w * .82f, y + w * deep, x - w, y - w * .32f); close() }
    private fun teeth(side: Float, low: Float, deep: Float) = Path().apply { val (x, y) = mouth
        moveTo(x - w * .78f, y - w * .2f); to(x, y, x + w * .78f, y - w * .2f); lineTo(x + w * side, y + w * low); to(x, y + w * deep, x - w * side, y + w * low); close() }
    private val joy = grin(.62f); private val joyTeeth = teeth(.66f, .08f, .24f)
    private val laugh = grin(1.12f); private val laughTeeth = teeth(.68f, .12f, .3f)
    private val sob = Path().apply { val (x, y) = mouth
        moveTo(x - w * .62f, y + w * .42f); to(x - w * .5f, y - w * .42f, x, y - w * .42f); to(x + w * .5f, y - w * .42f, x + w * .62f, y + w * .42f); to(x, y + w * .12f, x - w * .62f, y + w * .42f); close() }
    private val tears = pair.mapIndexed { at, one -> Path().apply { val x = one.x + if (at == 0) -e * .5f else e * .5f; val y = one.y + e * .5f
        moveTo(x, y); to(x + e * .42f, y + e * .62f, x, y + e * .9f); to(x - e * .42f, y + e * .62f, x, y); close() } }
    private val line = Stroke(e * .27f, cap = StrokeCap.Round, join = StrokeJoin.Round); private val thin = Stroke(e * .09f)

    private fun DrawScope.spot(color: Color, x: Float, y: Float, rx: Float, ry: Float) = drawOval(color, Offset(x - rx, y - ry), Size(rx * 2, ry * 2))
    private fun DrawScope.filled(path: Path) { drawPath(path, Throat); drawPath(path, InkOfFace, style = line) }

    /** [step] counts steps while he walks, null: he stands. [felt]: milliseconds since [mood] began. */
    fun draw(on: DrawScope, picture: Painter, light: ColorFilter?, step: Float?, mood: String, felt: Float) = with(on) {
        scale(size.width / WIDE, size.height / TALL, Offset.Zero) {
            val full = Size(WIDE, TALL)
            val rise = if (step == null) 0f else -abs(sin(step * 2 * PI.toFloat())) * TALL * .009f
            fun DrawScope.whole() = with(picture) { draw(full, colorFilter = light) }
            if (step == null) whole() else withTransform({ translate(0f, rise) }) {
                for (side in 0..1) { val lift = careerLift(step + side * .5f); val joint = Offset(rig.mid * WIDE / 100, rig.hip * TALL / 100)
                    withTransform({ translate(0f, -lift * TALL * .032f); rotate(if (side == 0) 3f * lift else -3f * lift, joint); scale(1f, 1f - .03f * lift, joint) }) { clipPath(if (side == 0) legLeft else legRight) { whole() } } }
                clipPath(body) { whole() }
            }
            if (mood.isNotEmpty()) withTransform({ translate(0f, rise) }) {
                for (one in pair) spot(Color(rig.skin), one.x, one.y, e * 1.16f, e * .82f)
                if (mood == "cry") {
                    for (one in shut) drawPath(one, InkOfFace, style = line)
                    spot(Color(rig.lip), mouth.x, mouth.y, w * 1.32f, w * .52f); filled(sob)
                    tears.forEachIndexed { at, tear -> for (drop in 0..1) { val part = ((felt - drop * 450 - at * 200) / 900f).let { it - kotlin.math.floor(it) }
                        val seen = if (part < .25f) part * 4 else (1 - part) / .75f
                        withTransform({ translate(0f, -4f + 79f * part * part); val grow = (.4f + part * 2.4f).coerceAtMost(1f); scale(grow, grow, tear.getBounds().topCenter) }) { drawPath(tear, Color(0xFF8FD4FF), seen); drawPath(tear, Color(0xFF3F8FC4), seen, thin) } } }
                } else {
                    for (one in glad) drawPath(one, InkOfFace, style = line)
                    val wide = mood == "laugh"
                    filled(if (wide) laugh else joy); drawPath(if (wide) laughTeeth else joyTeeth, Color.White)
                    if (wide) spot(Color(0xFFE4736C), mouth.x, mouth.y + w * .8f, w * .42f, w * .2f)
                }
            }
        }
    }
}
