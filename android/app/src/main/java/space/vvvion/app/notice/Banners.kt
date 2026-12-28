package space.vvvion.app

import android.graphics.PixelFormat
import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs

/** One notice on top of the app. [ms] 0: it stays until it is taken away. */
internal data class Banner(val id: String, val title: String, val text: String, val icon: ImageVector, val face: String? = null, val name: String = "", val kind: String = "info", val action: String? = null, val ms: Long = 4_500, val stamp: Long = SystemClock.elapsedRealtime(), /** Called with true for a tap on the action or the card, with false when it went away. */ val done: (Boolean) -> Unit = {})

/**
 * What pops up while the app is open: messages, answers of the models, notices of the page and of the app itself. A window of its own, so
 * that it stands over sheets and players too and leaves everything below it touchable.
 */
internal object Banners {
    private var home: MainActivity? = null
    private var desk: (() -> ChatDesk)? = null
    private var view: ComposeView? = null
    private var now by mutableStateOf<Banner?>(null)
    private var leaving by mutableStateOf(false)
    private var shape by mutableStateOf(PaddingValues(0.dp))

    fun attach(activity: MainActivity, look: () -> ChatDesk) { home = activity; desk = look }
    fun detach(activity: MainActivity) { if (home === activity) { drop(); now = null; home = null; desk = null } }
    val ready get() = home?.resumed == true && home?.loaderVisible == false

    fun show(banner: Banner) {
        val activity = home ?: return
        if (!activity.resumed) return
        now?.takeIf { it.id != banner.id }?.done?.invoke(false)
        now = banner
        leaving = false
        raise(activity)
    }
    fun gone(id: String) { if (now?.id == id) leaving = true }

    /** A message, a finished answer, a call that was missed. Returns false when the person looks at that very chat. */
    fun notice(spec: NotifySpec): Boolean {
        val activity = home ?: return false
        if (activity.nativeChats?.sees(spec.url) == true) return false
        val key = PushDedupe.key(spec.id, spec.title, spec.body + "\u0002" + spec.preview, spec.url)
        val at = SystemClock.elapsedRealtime()
        synchronized(this) { if (PushDedupe.INSTANCE.isDuplicate(key, at)) return false; PushDedupe.INSTANCE.remember(key, at) }
        val icon = when (spec.channel) { "ai" -> Icons.Spark; "money" -> Lucide.Bank; "calendar" -> Icons.Bell; "security" -> Lucide.Shield; "messages" -> Lucide.Bubble; else -> Icons.Bell }
        val title = if (spec.kind == "ai_ready" && spec.model.isNotEmpty()) spec.title.ifEmpty { tr("Ответ готов", "The answer is ready", "Жауап дайын") } + " · " + spec.model else spec.title
        show(Banner("n:" + spec.id, title, plainText(spec.preview.ifEmpty { spec.body }).replace(Regex("\\s+"), " ").trim().take(240), icon, spec.icon.ifEmpty { null }, spec.title, "notice", ms = 5_000) { tap -> if (tap) { AppNotifier.cancel(activity, spec.id); activity.nativeChats?.follow(spec.url) ?: activity.navigateTo(MainActivity.safeUrl(Uri.parse(spec.url))) } })
        activity.haptic("light")
        return true
    }
    /** A word of the app itself: "Скопировано", "Нет связи". */
    fun word(text: String) { if (text.isNotBlank()) show(Banner("w", text, "", Lucide.Info, ms = (1_800L + text.length * 45L).coerceAtMost(6_000))) }

    fun fromPage(json: String) {
        val row = try { JSONObject(json) } catch (_: JSONException) { return }
        val id = "p:" + row.optString("id")
        if (row.optBoolean("gone")) { gone(id); return }
        val kind = row.optString("type")
        val icon = when (kind) { "success" -> Icons.Check; "error", "warning" -> Lucide.Info; "loading" -> Lucide.Ring; else -> Lucide.Info }
        val told = JSONObject().put("id", row.optString("id"))
        show(Banner(id, row.optString("title"), row.optString("text"), icon, kind = kind, action = row.optString("action").ifEmpty { null }, ms = row.optLong("ms", 4_500).coerceIn(0, 30_000)) { tap ->
            val detail = told.put("act", tap)
            home?.web?.evaluateJavascript("window.dispatchEvent(new CustomEvent('vv-toast',{detail:$detail}))", null)
        })
        if (kind == "error") home?.haptic("error") else if (kind == "success") home?.haptic("success")
    }

    // ---------- its window ----------

    private fun raise(activity: MainActivity) {
        val pads = activity.lastPad
        val d = activity.resources.displayMetrics.density
        shape = PaddingValues((pads[0] / d + 10).dp, (pads[1] / d + 8).dp, (pads[2] / d + 10).dp, 18.dp)
        val old = view
        // A sheet that opened later stands above: the notice goes over it again.
        if (old != null && activity.hasWindowFocus()) return
        if (old != null) drop()
        val next = ComposeView(activity).apply { setViewTreeLifecycleOwner(activity); setViewTreeViewModelStoreOwner(activity); setViewTreeSavedStateRegistryOwner(activity); setContent { Look(activity) } }
        val place = WindowManager.LayoutParams(-1, -2, WindowManager.LayoutParams.TYPE_APPLICATION, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP
            title = "VVVion notice"
            if (android.os.Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try { activity.windowManager.addView(next, place); view = next } catch (_: RuntimeException) { view = null }
    }
    private fun drop() { view?.let { old -> try { home?.windowManager?.removeViewImmediate(old) } catch (_: RuntimeException) { }; old.disposeComposition() }; view = null }

    /** A picture of the notice for the device preview. */
    @Composable internal fun Sample(banner: Banner) { LaunchedEffect(Unit) { now = banner; shape = PaddingValues(10.dp, 34.dp, 10.dp, 18.dp) }; Card { } }
    @Composable
    private fun Look(activity: MainActivity) {
        val desk = desk?.invoke() ?: return
        ChatTheme(desk.palette, desk.pictures, desk.wire) { Card(::drop) }
    }
    @Composable
    private fun Card(drop: () -> Unit) {
        run {
            val banner = now
            val fall = remember { Animatable(-1f) }
            val side = remember { Animatable(0f) }
            val scope = rememberCoroutineScope()
            LaunchedEffect(banner?.stamp, leaving) {
                if (banner == null) return@LaunchedEffect
                if (!leaving) {
                    if (abs(side.value) > 1f) { side.snapTo(0f); fall.snapTo(-1f) }
                    fall.animateTo(0f, androidx.compose.animation.core.spring(.74f, 420f))
                    if (banner.ms <= 0) return@LaunchedEffect
                    delay(banner.ms)
                    leaving = true
                } else {
                    fall.animateTo(-1f, tween(220, easing = Motion.ease))
                    val last = now
                    now = null; leaving = false
                    drop()
                    last?.done?.invoke(false)
                }
            }
            fun take(tap: Boolean) { val last = now ?: return; now = last.copy(done = { }); leaving = true; last.done(tap) }
            if (banner != null) Box(Modifier.fillMaxWidth().padding(shape), Alignment.TopCenter) {
                val p = LocalPalette.current
                val form = RoundedCornerShape(22.dp)
                Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().graphicsLayer { translationY = fall.value * (size.height + 60.dp.toPx()); translationX = side.value; alpha = 1f - (abs(side.value) / size.width).coerceIn(0f, .8f) }
                    .shadow(16.dp, form, clip = false).background(p.isle, form).border(1.dp, p.isleLine, form).clip(form)
                    .pointerInput(Unit) {
                        var axis = 0
                        detectDragGestures({ axis = 0 }, {
                            if (axis == 1 && abs(side.value) > 80.dp.toPx()) scope.launch { side.animateTo(if (side.value > 0) size.width.toFloat() else -size.width.toFloat(), tween(150)); take(false) }
                            else if (axis == 2 && fall.value < -.12f) take(false)
                            else scope.launch { launch { side.animateTo(0f, Motion.firm()) }; fall.animateTo(0f, Motion.firm()) }
                        }, { scope.launch { side.animateTo(0f, Motion.firm()) } }) { change, by ->
                            change.consume()
                            if (axis == 0) axis = if (abs(by.x) > abs(by.y)) 1 else 2
                            scope.launch { if (axis == 1) side.snapTo(side.value + by.x) else fall.snapTo((fall.value + by.y / (size.height + 60.dp.toPx())).coerceIn(-1f, .06f)) }
                        }
                    }
                    .clickable(role = Role.Button) { take(banner.kind == "notice") }
                    .semantics { liveRegion = LiveRegionMode.Polite }.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val ink = when (banner.kind) { "error" -> p.danger; "warning" -> Color(0xFFE0A84B); "success" -> p.ok; else -> p.accentText }
                    if (banner.kind == "loading") Box(Modifier.size(40.dp), Alignment.Center) { Spinner(24.dp) }
                    else if (banner.face != null || banner.kind == "notice" && banner.icon == Lucide.Bubble) Face(banner.name.ifEmpty { "V" }, banner.face, 42.dp)
                    else Box(Modifier.size(40.dp).clip(CircleShape).background(ink.copy(alpha = .16f)), Alignment.Center) { Glyph(banner.icon, 20.dp, ink) }
                    AnimatedContent(banner.title to banner.text, Modifier.weight(1f), { fadeIn(tween(180)).togetherWith(fadeOut(tween(90))) }, label = "words") { (title, text) ->
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(title, color = p.fg, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = if (text.isEmpty()) FontWeight.Medium else FontWeight.SemiBold, maxLines = if (text.isEmpty()) 4 else 1, overflow = TextOverflow.Ellipsis)
                            if (text.isNotEmpty()) Text(text, color = p.muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    banner.action?.let { Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(13.dp)).background(p.accent.copy(alpha = .18f)).clickable(role = Role.Button) { take(true) }.padding(horizontal = 14.dp), Alignment.Center) { Text(it, color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) } }
                }
            }
        }
    }
}
