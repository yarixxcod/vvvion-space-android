package space.vvvion.app

import android.content.Context
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import org.json.JSONObject
import java.util.Locale

/** The language chosen in the settings of the app; empty: the one of the phone. */
internal var ownLang by androidx.compose.runtime.mutableStateOf("")
internal fun chatLang(): String = ownLang.ifEmpty { Locale.getDefault().language.let { if (it == "kk" || it == "en") it else if (it in setOf("ru", "uk", "be", "ky", "uz", "tg")) "ru" else "en" } }
internal fun tr(ru: String, en: String, kk: String): String = when (chatLang()) { "ru" -> ru; "kk" -> kk; else -> en }

/** The colours of the theme chosen on the site. The page hands over its own values, so every theme fits. */
internal data class ChatPalette(
    val light: Boolean, val bg: Color, val elev: Color, val subtle: Color, val fg: Color, val muted: Color, val faint: Color,
    val line: Color, val accent: Color, val accentFg: Color, val danger: Color, val ok: Color,
) {
    val soft = fg.copy(alpha = .06f)
    val hair = fg.copy(alpha = .09f)
    /** For light, tints and soft fills. The accent of a day theme is dark ink, and a thin layer of it on paper is only grey. */
    val wash = if (light) vivid(accent) else accent
    val tint = wash.copy(alpha = if (light) .18f else .14f)
    val edge = wash.copy(alpha = if (light) .42f else .30f)
    val well = bg.copy(alpha = .62f)
    val accentText = lerp(accent, fg, .12f)
    val incoming = fg.copy(alpha = .03f).compositeOver(elev)
    val outgoing = Brush.linearGradient(listOf(wash.copy(alpha = .24f).compositeOver(elev), wash.copy(alpha = .14f).compositeOver(elev)))

    companion object {
        val Dark = ChatPalette(false, Color(0xFF0C0C0E), Color(0xFF141417), Color(0xFF1C1C21), Color(0xFFF4F2EE), Color(0xFFB0ADA6), Color(0xFF9A958C), Color(0xFF2E2E34), Color(0xFFC4B5E8), Color(0xFF1B1526), Color(0xFFE7A19C), Color(0xFF9DCCB6))
        val Light = ChatPalette(true, Color(0xFFF4F2EE), Color(0xFFFFFCF8), Color(0xFFEBE6DF), Color(0xFF1C1B19), Color(0xFF5C5852), Color(0xFF69645D), Color(0xFFDDD6CC), Color(0xFF534477), Color(0xFFF7F4FF), Color(0xFF9D3330), Color(0xFF1D6A46))

        /** Reads the tokens of the open page. Colours mixed by the browser come back as rgb(). */
        const val READ = "(function(){try{if(location.origin!=='https://vvvion.space')return null;var r=document.documentElement,b=document.createElement('i'),o={light:r.classList.contains('light')};" +
            "b.style.display='none';r.appendChild(b);['bg','elev','subtle','fg','muted','faint','line','accent','accent-fg','danger','ok'].forEach(function(n){b.style.color='var(--'+n+')';o[n]=getComputedStyle(b).color});b.remove();return JSON.stringify(o)}catch(e){return null}})()"

        fun parse(text: String?, light: Boolean): ChatPalette {
            val base = if (light) Light else Dark
            val row = try { JSONObject(text ?: return base) } catch (_: org.json.JSONException) { return base }
            if (row.optBoolean("light") != light) return base
            // A page without the tokens answers with the same colour for all of them.
            if (row.optString("bg") == row.optString("fg")) return base
            fun pick(name: String, fallback: Color) = cssColor(row.optString(name))?.let(::Color) ?: fallback
            return ChatPalette(light, pick("bg", base.bg), pick("elev", base.elev), pick("subtle", base.subtle), pick("fg", base.fg), pick("muted", base.muted), pick("faint", base.faint),
                pick("line", base.line), pick("accent", base.accent), pick("accent-fg", base.accentFg), pick("danger", base.danger), pick("ok", base.ok))
        }
    }
}
private val RGB = Regex("^rgba?\\(\\s*(\\d{1,3})[,\\s]+(\\d{1,3})[,\\s]+(\\d{1,3})(?:[,/\\s]+([\\d.]+))?\\s*\\)$")
internal fun cssColor(value: String): Int? {
    val m = RGB.matchEntire(value.trim()) ?: return null
    val (r, g, b, a) = m.destructured
    if (a.isNotEmpty() && (a.toFloatOrNull() ?: 0f) < .99f) return null
    val parts = listOf(r, g, b).map { it.toInt() }
    return if (parts.any { it > 255 }) null else (0xFF shl 24) or (parts[0] shl 16) or (parts[1] shl 8) or parts[2]
}

internal val LocalPalette = staticCompositionLocalOf { ChatPalette.Dark }
internal val LocalPictures = staticCompositionLocalOf<ImageLoader?> { null }
internal val LocalWire = staticCompositionLocalOf<ChatWire> { error("no wire") }

@Composable
internal fun ChatTheme(palette: ChatPalette, pictures: ImageLoader?, wire: ChatWire?, content: @Composable () -> Unit) {
    val scheme = (if (palette.light) lightColorScheme() else darkColorScheme()).copy(
        primary = palette.accent, onPrimary = palette.accentFg, background = palette.bg, onBackground = palette.fg, surface = palette.elev, onSurface = palette.fg,
        surfaceContainerLow = palette.elev, surfaceContainer = palette.elev, surfaceContainerHigh = palette.subtle, onSurfaceVariant = palette.muted, outlineVariant = palette.line, error = palette.danger,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides rememberBuzz(), LocalPalette provides palette, LocalPictures provides pictures, LocalContentColor provides palette.fg) {
            ProvideTextStyle(TextStyle(color = palette.fg, fontSize = 16.sp, lineHeight = 23.sp)) { if (wire != null) CompositionLocalProvider(LocalWire provides wire, content = content) else content() }
        }
    }
}

internal object Icons {
    private fun of(name: String, vararg paths: String, filled: Boolean = false) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (path in paths) addPath(addPathNodes(path), fill = if (filled) SolidColor(Color.Black) else null, stroke = if (filled) null else SolidColor(Color.Black),
            strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()

    val Back by lazy { of("back", "M19 12H5M11 18l-6-6 6-6") }
    val Close by lazy { of("close", "M18 6L6 18M6 6l12 12") }
    val Search by lazy { of("search", "M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13M20 20l-4.8-4.8") }
    val Plus by lazy { of("plus", "M12 5v14M5 12h14") }
    val Clip by lazy { of("clip", "M20.5 11.5l-8.6 8.6a5.4 5.4 0 0 1-7.6-7.6l8.6-8.6a3.6 3.6 0 0 1 5.1 5.1l-8.6 8.6a1.8 1.8 0 0 1-2.6-2.6l7.9-7.9") }
    val Smile by lazy { of("smile", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M8 14.2s1.4 2 4 2s4-2 4-2M9 9.5h.01M15 9.5h.01") }
    val Send by lazy { of("send", "M5 12h14M13 6l6 6-6 6") }
    val Up by lazy { of("up", "M12 19V5M6 11l6-6 6 6") }
    val Down by lazy { of("down", "M12 5v14M6 13l6 6 6-6") }
    val Mic by lazy { of("mic", "M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21") }
    val Play by lazy { of("play", "M8 5v14l11-7z", filled = true) }
    val Pause by lazy { of("pause", "M6 5h4v14H6zM14 5h4v14h-4z", filled = true) }
    val Stop by lazy { of("stop", "M8 7h8a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1z", filled = true) }
    val Spark by lazy { of("spark", "M12 3l1.9 5.6a2 2 0 0 0 1.3 1.3L21 12l-5.8 2.1a2 2 0 0 0-1.3 1.3L12 21l-1.9-5.6a2 2 0 0 0-1.3-1.3L3 12l5.8-2.1a2 2 0 0 0 1.3-1.3z") }
    val Panel by lazy { of("panel", "M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM15 4v16") }
    val People by lazy { of("people", "M9 4.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7M2.5 20a6.5 6.5 0 0 1 13 0M16 5a3.5 3.5 0 0 1 0 6.4M18 14.2a6.5 6.5 0 0 1 3.5 5.8") }
    val Bell by lazy { of("bell", "M6 9a6 6 0 0 1 12 0c0 6 2.5 7.5 2.5 7.5h-17S6 15 6 9M10 20.5a2.2 2.2 0 0 0 4 0") }
    val Bookmark by lazy { of("bookmark", "M7 3.5h10a1.5 1.5 0 0 1 1.5 1.5v15.5L12 16l-6.5 4.5V5A1.5 1.5 0 0 1 7 3.5z") }
    val File by lazy { of("file", "M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8zM14 3v5h5M9 13h6M9 17h6") }
    val Code by lazy { of("code", "M8.5 7.5L4 12l4.5 4.5M15.5 7.5L20 12l-4.5 4.5") }
    val Save by lazy { of("save", "M12 4v11M7 10.5l5 5 5-5M5 20h14") }
    val Copy by lazy { of("copy", "M10 8h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2zM5 15.5a1.5 1.5 0 0 1-1-1.5V6a2 2 0 0 1 2-2h8a1.5 1.5 0 0 1 1.5 1") }
    val Reply by lazy { of("reply", "M9 14L4 9l5-5M4 9h10a6 6 0 0 1 6 6v4") }
    val Forward by lazy { of("forward", "M15 14l5-5-5-5M20 9H10a6 6 0 0 0-6 6v4") }
    val Edit by lazy { of("edit", "M4 20l1-4.5L16.5 4a2 2 0 0 1 2.9 0l.6.6a2 2 0 0 1 0 2.9L8.5 19zM14 6.5l3.5 3.5") }
    val Trash by lazy { of("trash", "M4 6.5h16M9 6V4.5A1.5 1.5 0 0 1 10.5 3h3A1.5 1.5 0 0 1 15 4.5V6M6 6.5l1 13a1.5 1.5 0 0 0 1.5 1.5h7a1.5 1.5 0 0 0 1.5-1.5l1-13") }
    val Hide by lazy { of("hide", "M4 4l16 16M9.5 5.4A9 9 0 0 1 21 12a14 14 0 0 1-2.4 3.2M6.3 7.3A13 13 0 0 0 3 12a9.4 9.4 0 0 0 12 5.6M10 10a2.8 2.8 0 0 0 4 4") }
    val Flag by lazy { of("flag", "M5 21V4M5 4.5h11l-2 4 2 4H5") }
    val Lock by lazy { of("lock", "M7 11h10a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2zM8 11V7.5a4 4 0 0 1 8 0V11") }
    val Share by lazy { of("share", "M12 15V4M8 7.5L12 3.5l4 4M5 13v5a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-5") }
    val Again by lazy { of("again", "M4 12a8 8 0 1 0 2.5-5.8L4 8.5M4 4v4.5h4.5") }
    val Menu by lazy { of("menu", "M4 7h16M4 12h11M4 17h16") }
    val Chat by lazy { of("chat", "M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-8l-5 4v-4H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z") }
    val News by lazy { of("news", "M5 4h11a2 2 0 0 1 2 2v14H6a2 2 0 0 1-2-2V5a1 1 0 0 1 1-1zM18 9h2a1 1 0 0 1 1 1v8a2 2 0 0 1-3 1.7M8 8.5h6M8 12.5h6M8 16h4") }
    val Grid by lazy { of("grid", "M4 4h6.5v6.5H4zM13.5 4H20v6.5h-6.5zM4 13.5h6.5V20H4zM13.5 13.5H20V20h-6.5z") }
    val More by lazy { of("more", "M5 12h.01M12 12h.01M19 12h.01") }
    val Check by lazy { of("check", "M5 12.5l4.5 4.5L19 7.5") }
    val Globe by lazy { of("globe", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M3 12h18M12 3c2.6 2.6 3.8 5.6 3.8 9s-1.2 6.4-3.8 9c-2.6-2.6-3.8-5.6-3.8-9S9.400 5.600 12 3") }
    val CameraShot by lazy { of("camera-shot", "M14.5 4.500h-5L7.500 7H5a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-2.500zM12 16.500a3.500 3.500 0 1 0 0-7 3.500 3.500 0 0 0 0 7z") }
    val Image by lazy { of("image", "M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM3.500 17l5-5 4 4 3-3 5 5M15 8.500h.01") }
    val ArrowDown by lazy { of("chevron", "M6 9.5l6 6 6-6") }
    /** A round video message. */
    val Circle by lazy { of("film", "M5.200 6.800h7.600a2.700 2.700 0 0 1 2.700 2.700v5a2.700 2.700 0 0 1-2.700 2.700H5.200a2.700 2.700 0 0 1-2.700-2.700v-5a2.700 2.700 0 0 1 2.700-2.700M15.500 11.200l4.700-2.900a.8.8 0 0 1 1.300.7v6a.8.8 0 0 1-1.300.7l-4.700-2.900") }
    val Eye by lazy { of("eye", "M2.5 12s3.5-6.5 9.5-6.5 9.500 6.500 9.500 6.500-3.500 6.500-9.500 6.500-9.500-6.500-9.500-6.500zM12 9.200a2.800 2.800 0 1 0 0 5.600a2.800 2.800 0 1 0 0-5.600") }
    val Turn by lazy { of("turn", "M4 11a8 8 0 0 1 13.700-4.700L20 8.500M20 4v4.500h-4.500M20 13a8 8 0 0 1-13.700 4.700L4 15.500M4 20v-4.500h4.500") }
    private const val HEART = "M12 20.300l-1.300-1.200C5.900 14.800 3 12.200 3 8.900A4.700 4.700 0 0 1 7.700 4.200c1.600 0 3.200.8 4.300 2 1.100-1.200 2.700-2 4.300-2A4.700 4.700 0 0 1 21 8.900c0 3.300-2.900 5.900-7.700 10.200z"
    val Heart by lazy { of("heart", HEART, filled = true) }
    val HeartLine by lazy { of("heart-line", HEART) }
    val Gear by lazy { of("gear", "M4 7h9M17 7h3M4 17h3M11 17h9M15 4.500v5M9 14.500v5") }
}

@Composable
internal fun Glyph(icon: ImageVector, size: Dp = 20.dp, tint: Color = LocalContentColor.current, modifier: Modifier = Modifier) {
    val ink = remember(icon) { Inks.of(icon) }
    androidx.compose.foundation.layout.Spacer(modifier.size(size).drawBehind {
        val by = this.size.minDimension / 24f
        scale(by, by, androidx.compose.ui.geometry.Offset.Zero) { ink.fill?.let { drawPath(it, tint) }; ink.line?.let { drawPath(it, tint, style = Inks.pen) } }
    })
}
/** The icons as plain lines, one path for all their uses. A list draws hundreds of them; the painter of Compose builds a small tree for each. */
private object Inks {
    class Ink(val line: androidx.compose.ui.graphics.Path?, val fill: androidx.compose.ui.graphics.Path?)
    val pen = androidx.compose.ui.graphics.drawscope.Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val kept = java.util.IdentityHashMap<ImageVector, Ink>()
    fun of(icon: ImageVector): Ink = kept.getOrPut(icon) {
        val line = androidx.compose.ui.graphics.Path(); val fill = androidx.compose.ui.graphics.Path()
        for (node in icon.root) if (node is androidx.compose.ui.graphics.vector.VectorPath) (if (node.fill != null) fill else line).addPath(node.pathData.toPath())
        Ink(line.takeIf { !it.isEmpty }, fill.takeIf { !it.isEmpty })
    }
}

/** A round button of 48dp with a name for screen readers. */
@Composable
internal fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, tint: Color? = null, content: @Composable BoxScope.() -> Unit = {}) {
    val p = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    Box(modifier.size(48.dp).springy(touch, .86f).clip(RoundedCornerShape(14.dp)).background(if (on) p.tint else Color.Transparent)
        .clickable(touch, ripple(), enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Glyph(icon, 21.dp, tint ?: if (on) p.accentText else p.muted)
        content()
    }
}
@Composable
internal fun AccentButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    Box(modifier.size(48.dp).springy(touch, .86f).clip(CircleShape).background(if (enabled) p.accent else p.accent.copy(alpha = .4f)).clickable(touch, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, 21.dp, p.accentFg) }
}

/** [id]: whose face it is. With it the face wears the ring and the marks of this person. [ring] = false: the face stands in a ring already. */
@Composable
internal fun Face(name: String, image: String?, size: Dp, online: Boolean = false, id: String? = null, ring: Boolean = true, /** A moving photo plays here. */ live: Boolean = size.value >= FACE_PLAYS) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    val loader = LocalPictures.current
    val admin = FaceMarks.admin(id); val premium = FaceMarks.premium(id)
    val circle = if (ring && size >= 24.dp) faceRing(admin, premium) else null
    Box(Modifier.size(size).then(if (circle == null) Modifier else Modifier.drawBehind { val line = 2.dp.toPx(); drawCircle(circle, this.size.minDimension / 2 + 1.dp.toPx() + line / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(line)) })) {
        Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(p.accent, lerp(p.accent, Color.Black, .4f)))), Alignment.Center) {
            Text(name.trim().take(1).uppercase(), color = p.accentFg, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * .4f).toSp() }, fontWeight = FontWeight.Bold)
            if (image != null && loader != null) AsyncImage(wire.picture(image), null, loader, Modifier.size(size).clip(CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            if (live) faceClip(image)?.let { MovingFace(it, size) }
        }
        // The corner of a marked face belongs to its mark.
        if (online) Box(Modifier.align(if (admin || premium) Alignment.BottomStart else Alignment.BottomEnd).size(size * .3f).clip(CircleShape).background(p.elev), Alignment.Center) { Box(Modifier.size(size * .2f).clip(CircleShape).background(p.ok)) }
        FaceBadges(admin, premium, size)
    }
}
@Composable
internal fun Badge(icon: ImageVector, size: Dp, colors: List<Color>, ink: Color) = Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(colors)), Alignment.Center) { Glyph(icon, size * .46f, ink) }

/** A short word on top of the app; outside of it the system shows it. */
internal fun Context.toast(text: String) { if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper() && Banners.ready) Banners.word(text) else android.widget.Toast.makeText(applicationContext, text, android.widget.Toast.LENGTH_SHORT).show() }
internal fun parseColor(value: String): Int = AndroidColor.parseColor(value)
