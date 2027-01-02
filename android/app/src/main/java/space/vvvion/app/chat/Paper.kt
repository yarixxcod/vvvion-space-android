package space.vvvion.app

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.hypot
import kotlin.math.max

/** The colours of every palette of the site (src/styles.css), so that the app changes its look at once and without the page. */
private val NEUTRAL = listOf(listOf(0xF4F2EE, 0xB0ADA6, 0x9A958C, 0xE7A19C, 0x9DCCB6), listOf(0x1C1B19, 0x5C5852, 0x69645D, 0x9D3330, 0x1D6A46))
/** bg, elev, subtle, line, accent, accent-fg: first at night, then by day. */
private val PAPER_INK = mapOf(
    "plain" to (listOf(0x0C0C0E, 0x141417, 0x1C1C21, 0x2E2E34, 0xC4B5E8, 0x1B1526) to listOf(0xF4F2EE, 0xFFFCF8, 0xEBE6DF, 0xDDD6CC, 0x534477, 0xF7F4FF)),
    "warm" to (listOf(0x12100D, 0x1B1814, 0x26211B, 0x3A332A, 0xE9C48F, 0x2A1C08) to listOf(0xF7F0E4, 0xFFFAF1, 0xEEE3D1, 0xDFD0B8, 0x7A4B12, 0xFFF8EC)),
    "edge" to (listOf(0x0D0F12, 0x15181D, 0x1E232A, 0x2F363F, 0xB4C9E0, 0x122030) to listOf(0xF1F4F7, 0xFBFDFF, 0xE4E9EF, 0xD0D8E1, 0x35506E, 0xF4F9FF)),
    "mesh" to (listOf(0x0E0F12, 0x17181C, 0x212328, 0x33363D, 0xC6CCDC, 0x1A1E29) to listOf(0xF1F2F4, 0xFCFCFD, 0xE5E7EB, 0xD3D6DC, 0x474E62, 0xF7F8FC)),
    "cosmos" to (listOf(0x0C0D20, 0x16172E, 0x20223F, 0x333659, 0xB9A9FF, 0x1A1240) to listOf(0xF2F0FA, 0xFDFCFF, 0xE6E2F4, 0xD5CFE9, 0x5236A6, 0xF8F5FF)),
    "aurora" to (listOf(0x071A22, 0x0E252E, 0x16323C, 0x25454F, 0x7FDCC4, 0x05281F) to listOf(0xEEF7F5, 0xFAFFFD, 0xDCECE8, 0xC5DCD6, 0x0D6654, 0xEFFFFA)),
    "ocean" to (listOf(0x061726, 0x0D2235, 0x153048, 0x24435D, 0x8CCBF2, 0x06253A) to listOf(0xEFF6FA, 0xFAFDFF, 0xDDE9F1, 0xC6D8E4, 0x0F5A86, 0xF1FAFF)),
    "dusk" to (listOf(0x1E1729, 0x2A2037, 0x342742, 0x4B3B5D, 0xF3A9C0, 0x3A1122) to listOf(0xFAF1F4, 0xFFFAFB, 0xF1E2E8, 0xE3CDD6, 0x953258, 0xFFF3F7)),
    "graphite" to (listOf(0x121216, 0x1A1A20, 0x25252C, 0x36363F, 0xD3D0DE, 0x1F1D28) to listOf(0xF2F3F6, 0xFCFCFE, 0xE6E7EC, 0xD3D5DC, 0x3B3B46, 0xF8F8FB)),
)
/** The same hue in full light: a dark violet becomes a clear one. A colour that is almost grey stays so. */
internal fun vivid(color: Color): Color {
    val high = maxOf(color.red, color.green, color.blue)
    val low = minOf(color.red, color.green, color.blue)
    val rich = if (high <= 0f) 0f else (high - low) / high
    if (rich < .2f) return androidx.compose.ui.graphics.lerp(color, Color.White, .4f)
    val next = rich.coerceIn(.45f, .66f)
    fun part(value: Float) = .93f * (1f - next * (high - value) / (high - low))
    return Color(part(color.red), part(color.green), part(color.blue), color.alpha)
}
/** The same paper at the other time of the day. */
internal fun ChatPalette.other(): ChatPalette = paperPalette(PAPER_INK.keys.firstOrNull { paperPalette(it, light).let { one -> one.bg == bg && one.accent == accent } } ?: "plain", !light)
private fun ink(value: Int) = Color(0xFF000000.toInt() or value)
internal fun paperPalette(paper: String, light: Boolean): ChatPalette {
    val (night, day) = PAPER_INK[paper] ?: PAPER_INK.getValue("plain")
    val (bg, elev, subtle, line, accent) = if (light) day else night
    val (fg, muted, faint, danger, ok) = NEUTRAL[if (light) 1 else 0]
    return ChatPalette(light, ink(bg), ink(elev), ink(subtle), ink(fg), ink(muted), ink(faint), ink(line), ink(accent), ink((if (light) day else night)[5]), ink(danger), ink(ok))
}
/** The same record the page used to hand over: other windows of the app read it. */
internal fun ChatPalette.record(): String {
    fun css(color: Color) = color.toArgb().let { "rgb(${it shr 16 and 255}, ${it shr 8 and 255}, ${it and 255})" }
    return org.json.JSONObject().put("light", light).apply {
        for ((name, color) in listOf("bg" to bg, "elev" to elev, "subtle" to subtle, "fg" to fg, "muted" to muted, "faint" to faint, "line" to line, "accent" to accent, "accent-fg" to accentFg, "danger" to danger, "ok" to ok)) put(name, css(color))
    }.toString()
}
/** What the chosen mode means now: the phone decides only when it was asked to. */
internal fun lightNow(mode: String, phoneLight: Boolean) = if (mode == "system") phoneLight else mode == "light"
internal fun hexOf(color: Color) = "#%06x".format(java.util.Locale.ROOT, color.toArgb() and 0xFFFFFF)

/** Tells the open page about the look. It changes nothing when the page is dressed so already. */
internal fun pageDress(light: Boolean, paper: String): String {
    val color = hexOf(paperPalette(paper, light).bg)
    return "(function(){try{if(location.origin!=='https://vvvion.space')return;var r=document.documentElement,l=$light,p='$paper',t=l?'light':'dark';" +
        "localStorage.removeItem('yaronetic.theme.auto');localStorage.setItem('yaronetic.theme',t);localStorage.setItem('yaronetic.paper',p);" +
        "if(r.classList.contains('light')===l&&(r.dataset.paper||'plain')===p)return;r.classList.toggle('light',l);if(p==='plain')delete r.dataset.paper;else r.dataset.paper=p;" +
        "r.style.backgroundColor='$color';document.querySelectorAll('meta[name=\"theme-color\"]').forEach(function(m){m.setAttribute('content','$color')});" +
        "window.dispatchEvent(new CustomEvent('vv-appearance',{detail:{theme:t,paper:p}}))}catch(e){}})()"
}

/** The old look stays as a picture over the window, and the new one opens in it from under the finger. */
internal class LookChange private constructor(activity: Activity, private val old: Bitmap, private val x: Float, private val y: Float) : View(activity) {
    private val hole = Path()
    private var radius = 0f
    init { isClickable = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(canvas: Canvas) {
        if (Build.VERSION.SDK_INT >= 26 && radius > 0) { hole.reset(); hole.addCircle(x, y, radius, Path.Direction.CW); canvas.clipOutPath(hole) }
        canvas.drawBitmap(old, 0f, 0f, null)
    }
    private fun run(root: ViewGroup) {
        val end = hypot(max(x, root.width - x), max(y, root.height - y))
        ValueAnimator.ofFloat(0f, end).apply {
            duration = 520; interpolator = PathInterpolator(.4f, 0f, .2f, 1f)
            addUpdateListener { radius = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(animation: android.animation.Animator) { root.removeView(this@LookChange); old.recycle() } })
            start()
        }
    }
    companion object {
        /** The settings are a window of their own over the app: the new look opens in the window the person sees. */
        private var over: java.lang.ref.WeakReference<android.view.Window>? = null
        private var at = 0f to 0f
        private var until = 0L
        fun stand(window: android.view.Window?) { over = window?.let { java.lang.ref.WeakReference(it) } }
        fun touched(x: Float, y: Float) { at = x to y }
        /** [change] always runs, with the animation or without it. */
        fun play(activity: Activity, hitX: Float, hitY: Float, change: () -> Unit) {
            // A second press while the first look still opens changes the colours under the same picture.
            val now = android.os.SystemClock.uptimeMillis()
            if (now < until) { change(); return }
            val front = over?.get()?.takeIf { it.decorView.isAttachedToWindow }
            val window = front ?: activity.window
            val (x, y) = if (front != null) at else hitX to hitY
            val root = window.decorView as? ViewGroup
            val secret = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
            if (Build.VERSION.SDK_INT < 26 || root == null || secret || root.width <= 0 || root.height <= 0 || !activity.hasWindowFocus() && !root.isShown || !ValueAnimator.areAnimatorsEnabled()) { change(); return }
            until = now + 750
            val picture = try { Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888) } catch (_: OutOfMemoryError) { change(); return }
            try {
                PixelCopy.request(window, picture, { result ->
                    if (result != PixelCopy.SUCCESS || activity.isFinishing || activity.isDestroyed) { picture.recycle(); change(); return@request }
                    val cover = LookChange(activity, picture, x, y)
                    root.addView(cover, ViewGroup.LayoutParams(-1, -1))
                    change()
                    // The new look needs a frame or two to be drawn under the picture.
                    cover.postDelayed({ if (cover.parent != null) cover.run(root) }, 90)
                }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) { picture.recycle(); change() }
        }
    }
}
