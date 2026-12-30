package space.vvvion.app

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.sin

/**
 * The look a person has given the pet. The server keeps it as a short code (src/lib/pet/look-core.ts of the site), and the phone draws it by itself:
 * every emotion, blink, bite, turn and reflection works with it as with the figures of its own.
 */
internal class LookPiece(val at: String, val form: LookForm, val fill: Color?, val fill2: Color?, val line: Color?, val wide: Float, val alpha: Float, val turn: Float, val mirror: Boolean, val move: String, val pivot: Offset) {
    val path by lazy { form.path() }
    val box by lazy { path.getBounds() }
    val paint: Brush? by lazy { fill?.let { top -> if (fill2 == null) SolidColor(top) else Brush.verticalGradient(listOf(top, fill2), box.top, box.bottom.coerceAtLeast(box.top + .1f)) } }
    val edge by lazy { Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    /** What lies near the eyes turns together with them, or glasses would slide off. */
    val near by lazy { box.center.y in 44f..86f }
}
internal sealed class LookForm {
    abstract fun path(): Path
    class Line(val d: String) : LookForm() { override fun path(): Path = try { PathParser().parsePathString(d).toPath() } catch (_: RuntimeException) { Path() } }
    class Oval(val x: Float, val y: Float, val rx: Float, val ry: Float) : LookForm() { override fun path() = Path().apply { addOval(Rect(x - rx, y - ry, x + rx, y + ry)) } }
    class Box(val x: Float, val y: Float, val w: Float, val h: Float, val r: Float) : LookForm() { override fun path() = Path().apply { addRoundRect(RoundRect(Rect(x, y, x + w, y + h), CornerRadius(r))) } }
}
@Immutable
internal class LookCode(
    val light: Color, val middle: Color, val shade: Color, val body: String, val parts: List<LookPiece>, val size: Int,
    val eyes: String, val eyeX: Float, val eyeY: Float, val eyeR: Float, val eyeInk: Color, val iris: Color,
    val brow: Color?, val browWide: Float, val mouth: String, val mouthY: Float, val mouthSize: Float, val mouthInk: Color, val cheek: Color?, val cheekY: Float,
) {
    val skin by lazy { LookForm.Line(body).path() }
    val round by lazy { val box = skin.getBounds(); Brush.radialGradient(0f to light, .55f to middle, 1f to shade, center = Offset(box.left + box.width * .38f, box.top + box.height * .28f), radius = (maxOf(box.width, box.height) * .74f).coerceAtLeast(1f)) }
    val back = parts.filter { it.at == "back" }; val on = parts.filter { it.at == "skin" }; val front = parts.filter { it.at == "front" }
}
/** The usual body: what the drawing begins with, before the model has said its own. */
internal const val LOOK_BODY = "M 62 18 C 84 18 103 44 103 69 C 103 93 85 102 60 102 C 35 102 17 92 17 69 C 17 45 39 18 62 18 Z"

private fun ink(text: String?): Color? {
    if (text == null || text.length != 7 || text[0] != '#') return null
    return text.substring(1).toIntOrNull(16)?.let { Color(0xFF000000 or it.toLong()) }
}
private fun JSONObject.part(key: String, other: Float, least: Float = -30f, most: Float = 150f) = optDouble(key, other.toDouble()).toFloat().let { if (it.isFinite()) it.coerceIn(least, most) else other }
/** The code of the server, or null when there is nothing in it. Whatever is not known is left out. */
internal fun readLook(all: JSONArray?): LookCode? {
    if (all == null || all.length() == 0) return null
    val rows = all.each { it }
    fun one(k: String) = rows.firstOrNull { it.optString("k") == k } ?: JSONObject()
    val skin = one("skin"); val eyes = one("eyes"); val brow = one("brow"); val mouth = one("mouth"); val cheeks = one("cheeks")
    val parts = rows.filter { it.optString("k") == "part" }.take(60).mapNotNull { row ->
        val form = when (row.optString("t")) {
            "path" -> LookForm.Line(row.optString("d"))
            "oval" -> LookForm.Oval(row.part("x", 60f), row.part("y", 60f), row.part("rx", 1f, .5f, 70f), row.part("ry", 1f, .5f, 70f))
            "box" -> LookForm.Box(row.part("x", 0f), row.part("y", 0f), row.part("w", 1f, .5f, 140f), row.part("h", 1f, .5f, 140f), row.part("r", 0f, 0f, 60f))
            else -> return@mapNotNull null
        }
        LookPiece(row.optString("at"), form, ink(row.text("fill")), ink(row.text("fill2")), ink(row.text("line")), row.part("wide", 2f, .5f, 9f), row.part("a", 1f, .1f, 1f), row.part("turn", 0f, -360f, 360f), row.optBoolean("mirror"), row.optString("move"), Offset(row.part("px", 60f), row.part("py", 60f)))
    }
    return LookCode(ink(skin.text("light")) ?: Color(0xFFD9D6E3), ink(skin.text("middle")) ?: Color(0xFFACA8BD), ink(skin.text("shade")) ?: Color(0xFF6D687F), one("body").text("d") ?: LOOK_BODY, parts, rows.size,
        eyes.optString("kind", "round"), eyes.part("x", 16f, 8f, 26f), eyes.part("y", 63f, 34f, 80f), eyes.part("r", 6.2f, 3.5f, 12f), ink(eyes.text("color")) ?: Color(0xFF1B1526), ink(eyes.text("iris")) ?: Color(0xFF5B8DEF),
        // An empty colour means that there are none.
        if (brow.has("color")) ink(brow.text("color")) else Color(0xFF2C243B), brow.part("wide", 2.2f, 1f, 5f),
        mouth.optString("kind", "smile"), mouth.part("y", 75f, 48f, 94f), mouth.part("size", 1f, .6f, 1.8f), ink(mouth.text("color")) ?: Color(0xFF23192D),
        if (cheeks.has("color")) ink(cheeks.text("color")) else Color(0xFFE88AA6), if (cheeks.has("y")) cheeks.part("y", 71f, 44f, 92f) else eyes.part("y", 63f, 34f, 80f) + 8f)
}

/** Who stands on the floor: a figure of the app, or the look a person has made. [born]: 0 to 1, how far a part has grown while it is being drawn. */
@Immutable
internal class Skin(val kind: AiFaceKind, val look: LookCode? = null, val born: ((Int) -> Float)? = null) {
    val light: Color; val middle: Color; val shade: Color
    init {
        val dark = look != null && look.light.luminance() < .16f
        // Around a black one the room is lighter, or nobody would see where it ends.
        light = if (look == null) kind.light else if (dark) lerp(Color(0xFFA9A4C8), look.light, .35f) else look.light
        middle = if (look == null) kind.middle else if (dark) lerp(Color(0xFF7D78A0), look.middle, .35f) else look.middle
        shade = if (look == null) kind.shade else if (dark) lerp(Color(0xFF5B5680), look.shade, .35f) else look.shade
    }
    /** How high the lips are, in parts of the figure: the food flies there. */
    val lips get() = if (look == null) .625f else look.mouthY / 120f
}

private fun wave(t: Float, seconds: Float) = sin(2 * PI.toFloat() * t / seconds)
private fun DrawScope.alive(piece: LookPiece, mood: FaceMood, t: Float, draw: DrawScope.() -> Unit) {
    val joy = mood == FaceMood.JOY; val slow = mood == FaceMood.OOPS
    when (piece.move) {
        "sway" -> rotate(.5f + 4.5f * wave(t, if (joy) 1f else if (slow) 10f else 5.6f), piece.pivot, draw)
        "flap" -> { val k = (wave(t, if (joy) .44f else if (slow) 10f else 1.8f) + 1) / 2; withTransform({ scale(1f - .28f * k, 1f, piece.pivot); rotate(-7f * k, piece.pivot) }, draw) }
        "bob" -> translate(0f, .3f + 1.5f * wave(t, if (joy) .9f else 3.4f), draw)
        "spin" -> rotate(360f * ((t / if (joy) .7f else 2.4f) % 1f), piece.pivot, draw)
        else -> draw()
    }
}
/** Goes a little past its size and comes back, like something that has just popped out. */
private fun grown(part: Float): Float { val t = part.coerceIn(0f, 1f) - 1f; return 1f + 2.7f * t * t * t + 1.7f * t * t }
private fun DrawScope.paintPiece(piece: LookPiece, mood: FaceMood, t: Float, born: Float = 1f, flat: Color? = null) {
    if (born <= 0f) return
    val once: DrawScope.() -> Unit = {
        alive(piece, mood, t) {
            rotate(piece.turn, piece.box.center) {
                if (flat != null) { if (piece.fill != null) drawPath(piece.path, flat); if (piece.line != null) drawPath(piece.path, flat, style = piece.edge) }
                else { piece.paint?.let { drawPath(piece.path, it, piece.alpha) }; piece.line?.let { drawPath(piece.path, it, piece.alpha, piece.edge) } }
            }
        }
    }
    val both: DrawScope.() -> Unit = { once(); if (piece.mirror) scale(-1f, 1f, Offset(60f, 60f), once) }
    if (born >= 1f) both() else scale(grown(born), grown(born), piece.box.center, both)
}

/** The whole look in the field of 120 by 120. [turnX] and [turnY] are degrees: from the side it has a thickness, and its face goes further than its body. */
internal fun DrawScope.lookFigure(skin: Skin, look: LookCode, mood: FaceMood, t: Float, turnX: Float = 0f, turnY: Float = 0f, deep: Boolean = true) {
    fun born(piece: LookPiece) = skin.born?.invoke(look.parts.indexOf(piece)) ?: 1f
    val side = lerp(look.shade, Color.Black, .35f)
    if (deep) for (piece in look.back) { val dark = lerp(piece.fill ?: piece.line ?: look.shade, Color.Black, .45f); for (step in 3 downTo 1) translate(-turnX * step * .05f, turnY * step * .05f + step * .2f) { paintPiece(piece, mood, t, born(piece), dark) } }
    for (piece in look.back) paintPiece(piece, mood, t, born(piece))
    if (deep) for (step in 12 downTo 1) translate(-turnX * step * .034f, turnY * step * .034f + step * .12f) { drawPath(look.skin, lerp(side, look.shade, 1f - step / 12f)) }
    drawPath(look.skin, look.round)
    clipPath(look.skin) { for (piece in look.on) paintPiece(piece, mood, t, born(piece)) }
    translate(turnX * .2f, -turnY * .2f) { lookFace(look, mood, t) }
    for (piece in look.front) { val far = if (piece.near) .2f else .07f; translate(turnX * far, -turnY * far) { paintPiece(piece, mood, t, born(piece)) } }
    if (deep) { val shine = Offset(44f + turnX * .7f, 38f - turnY * .7f); clipPath(look.skin) { drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .24f), Color.Transparent), shine, 20f), 20f, shine) } }
}

private fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
private fun curve(vararg at: Float) = Path().apply { moveTo(at[0], at[1]); for (n in 2 until at.size step 4) quadraticTo(at[n], at[n + 1], at[n + 2], at[n + 3]) }
private fun shut(vararg at: Float) = curve(*at).apply { close() }
private fun DrawScope.lookFace(look: LookCode, mood: FaceMood, t: Float) {
    val joy = mood == FaceMood.JOY; val think = mood == FaceMood.THINK; val sad = mood == FaceMood.OOPS
    val y = look.eyeY; val r = look.eyeR; val open = blinkAt(t)
    look.cheek?.let { color -> for (one in listOf(-1, 1)) drawOval(color, Offset(60f + one * (look.eyeX + 6f) - 6.5f, look.cheekY - 3.8f), androidx.compose.ui.geometry.Size(13f, 7.6f), if (joy) .6f else .34f) }
    for (one in listOf(-1, 1)) {
        val x = 60f + one * look.eyeX
        if (joy) drawPath(curve(x - r, y + 1, x, y - r - 1.5f, x + r, y + 1), if (look.eyes == "slit") look.iris else look.eyeInk, style = stroke(3.2f))
        else scale(1f, if (think) 1f else open, Offset(x, y)) { lookEye(look, x, y, r, if (think) r * .28f else 0f, if (think) -r * .28f else if (sad) r * .2f else 0f) }
        look.brow?.let { color ->
            val top = y - r
            drawPath(when {
                sad -> curve(x - 5, top - if (one < 0) 3.4f else 6.6f, x, top - 6f, x + 5, top - if (one < 0) 6.6f else 3.4f)
                think -> curve(x - 5, top - 4.8f, x, top - if (one > 0) 4.8f else 9.8f, x + 5, top - if (one > 0) 2.8f else 4.8f)
                else -> curve(x - 5, top - 4.8f, x, top - if (joy) 7.8f else 6.8f, x + 5, top - 4.8f)
            }, color, .85f, stroke(look.browWide))
        }
    }
    translate(60f, look.mouthY) { scale(look.mouthSize, look.mouthSize, Offset.Zero) { lookMouth(look, mood, .72f + .44f * (wave(t, 1.1f) + 1) / 2) } }
}
private fun DrawScope.lookEye(look: LookCode, x: Float, y: Float, r: Float, dx: Float, dy: Float) {
    fun dot(color: Color, atX: Float, atY: Float, wide: Float, alpha: Float = 1f) = drawCircle(color, wide, Offset(atX, atY), alpha)
    fun egg(color: Color, atX: Float, atY: Float, rx: Float, ry: Float, line: Float = 0f) = drawOval(color, Offset(atX - rx, atY - ry), androidx.compose.ui.geometry.Size(rx * 2, ry * 2), style = if (line > 0f) Stroke(line) else androidx.compose.ui.graphics.drawscope.Fill)
    when (look.eyes) {
        "human" -> { egg(Color(0xFFFDFCFF), x, y, r, r * 1.08f); egg(look.eyeInk, x, y, r, r * 1.08f, 1.1f); dot(look.iris, x + dx, y + dy, r * .62f); dot(look.eyeInk, x + dx, y + dy, r * .34f); dot(Color.White, x + dx - r * .22f, y + dy - r * .26f, r * .2f) }
        "slit" -> { dot(look.iris, x, y, r); egg(look.eyeInk, x, y, r, r, 1.1f); egg(look.eyeInk, x + dx, y + dy, r * .22f, r * .74f); dot(Color.White, x - r * .34f, y - r * .36f, r * .2f) }
        "button" -> { egg(look.eyeInk, x, y, r, r, 1.8f); val k = r * .45f; for (way in listOf(-1f, 1f)) drawLine(look.eyeInk, Offset(x - k + dx, y - k * way + dy), Offset(x + k + dx, y + k * way + dy), 2.2f, StrokeCap.Round) }
        else -> { dot(look.eyeInk, x + dx * .6f, y + dy * .6f, r); dot(Color.White, x - r * .29f + dx, y - r * .32f + dy, r * .34f); dot(Color.White, x + r * .29f + dx, y + r * .32f + dy, r * .15f, .65f) }
    }
}
private val Throat = Color(0xFF3A1D2E)
private val Tongue = Color(0xFFEF7A96)
private fun DrawScope.fangs(x: Float, top: Float, tall: Float) { for (way in listOf(-1f, 1f)) drawPath(Path().apply { moveTo(way * x - 1.5f, top); lineTo(way * x + 1.5f, top); lineTo(way * x, top + tall); close() }, Color.White) }
private fun DrawScope.lookMouth(look: LookCode, mood: FaceMood, lips: Float) {
    val ink = look.mouthInk; val cat = look.mouth == "cat"; val teeth = look.mouth == "fangs"
    val joy = mood == FaceMood.JOY; val talk = mood == FaceMood.TALK; val low = mood == FaceMood.OOPS
    when {
        look.mouth == "beak" -> {
            drawPath(if (talk) shut(-6f, 1f, 0f, 1f + 10f * lips, 6f, 1f) else if (joy) shut(-6f, 1f, 0f, 9f, 6f, 1f) else shut(-5f, 1f, 0f, 5f, 5f, 1f), ink, .78f)
            drawPath(if (low) shut(-8f, 3f, 0f, -7f, 8f, 3f, 0f, 1f, -8f, 3f) else shut(-8f, 1f, 0f, -8f, 8f, 1f, 0f, 4f, -8f, 1f), ink)
        }
        joy -> {
            val wide = shut(-9f, -3f, 0f, 8f, 9f, -3f)
            drawPath(wide, Throat); drawPath(wide, ink, style = stroke(2f)); drawPath(shut(-5f, 2f, 0f, 5.4f, 5f, 2f, 0f, -.4f, -5f, 2f), Tongue)
            if (teeth) fangs(4.4f, -2.4f, 3.8f)
            if (cat) drawPath(curve(-9f, -4f, -4.5f, 0f, 0f, -4f, 4.5f, 0f, 9f, -4f), ink, style = stroke(2.6f))
        }
        talk -> scale(1f, lips, Offset.Zero) {
            drawOval(Throat, Offset(-5.5f, -3.5f), androidx.compose.ui.geometry.Size(11f, 9f)); drawOval(ink, Offset(-5.5f, -3.5f), androidx.compose.ui.geometry.Size(11f, 9f), style = Stroke(1.8f)); drawOval(Tongue, Offset(-3f, 1.4f), androidx.compose.ui.geometry.Size(6f, 3.6f))
            if (teeth) fangs(2.6f, -2.6f, 3.2f)
        }
        else -> {
            drawPath(if (mood == FaceMood.THINK) curve(-5f, 1f, 0f, -2f, 5f, 1f) else if (low) curve(-6f, 2f, 0f, -5f, 6f, 2f) else if (cat) curve(-8f, -2f, -4f, 2.4f, 0f, -1.5f, 4f, 2.4f, 8f, -2f) else curve(-7f, -1f, 0f, 4f, 7f, -1f), ink, style = stroke(2.6f))
            if (teeth && mood == FaceMood.CALM) fangs(3.4f, 1f, 3f)
        }
    }
}
