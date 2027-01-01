package space.vvvion.app

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The room the small player takes above a menu; lists leave it free at their end. */
internal val LocalDock = compositionLocalOf<Dp> { 0.dp }
internal const val MINI_DP = 76

/**
 * The player over everything the app shows: a small bar in its own view, so that all around it stays touchable, and the whole screen above.
 * It needs neither the page nor the chats: the sound and the queue live in NativePlayerService.
 */
internal class MusicLayer(private val activity: MainActivity, private val root: FrameLayout, private val look: () -> ChatDesk, private val moved: () -> Unit) {
    private val desk get() = look()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + androidx.compose.ui.platform.AndroidUiDispatcher.Main)
    val store = MusicStore(activity, scope, desk.wire)
    private val part = Animatable(0f)
    private val stage = MusicStage(part, ::open, { fold() }, ::drag, ::drop, { fold(); openAddress(activity, it) }, ::place)
    private val mini = ComposeView(activity)
    private val full = ComposeView(activity)
    private val content = activity.findViewById<ViewGroup>(android.R.id.content)
    private var pulled = false
    private var wasFull = false
    private var wanted = 0L
    /** The whole screen is open or on its way there. */
    var opened = false; private set
    var shown = false; private set

    init {
        mini.visibility = View.GONE
        full.visibility = View.GONE
        mini.setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { Box(Modifier.tapBuzz(activity)) { MiniPlayer(store, stage) } } }
        full.setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { Box(Modifier.tapBuzz(activity)) { FullPlayer(store, stage) } } }
        root.addView(mini, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        content.addView(full, FrameLayout.LayoutParams(-1, -1))
    }
    /** After the owner is ready: it is told about the queue at once. */
    fun start() {
        // Whatever changes the place of the bar moves it at once: a queue that came or went, the menu under it, the keyboard.
        scope.launch { androidx.compose.runtime.snapshotFlow { listOf(store.songs.isNotEmpty(), desk.menu, desk.keyboard, desk.place, desk.shown, desk.doors.listOpen) }.collect { moved() } }
        store.attach { moved(); if (store.songs.isEmpty()) hide() else if (System.currentTimeMillis() < wanted) { wanted = 0; open() } }
    }
    private fun place(at: LayoutCoordinates) { val from = at.positionInWindow(); stage.bar = Rect(from.x, from.y, from.x + at.size.width, from.y + at.size.height) }
    fun insets(left: Int, top: Int, right: Int, bottom: Int) { val d = activity.resources.displayMetrics.density; stage.pads = PaddingValues((left / d).dp, (top / d).dp, (right / d).dp, (bottom / d).dp) }

    /** [low]: the free place from the bottom edge in dp, or null when nothing may be shown. */
    fun settle(low: Int?, left: Int) {
        shown = low != null && store.songs.isNotEmpty()
        mini.visibility = if (shown) View.VISIBLE else View.GONE
        if (low == null) return
        // A pull that was cut off in the middle leaves the bar invisible: it comes back.
        if (shown && !opened && !pulled && part.value > 0f && !part.isRunning) { scope.launch { part.snapTo(0f) }; rest() }
        val margin = (low * activity.resources.displayMetrics.density).toInt()
        val box = mini.layoutParams as FrameLayout.LayoutParams
        if (box.bottomMargin != margin || box.leftMargin != left) { box.bottomMargin = margin; box.leftMargin = left; mini.layoutParams = box }
    }
    fun raise() = mini.bringToFront()

    fun open() {
        // A queue the page has just handed over arrives a moment later.
        if (store.songs.isEmpty()) { wanted = System.currentTimeMillis() + 5_000; return }
        reveal()
        wasFull = true
        scope.launch { part.animateTo(1f, androidx.compose.animation.core.spring(.9f, 340f)) }
    }
    private fun reveal() {
        if (opened) return
        opened = true
        full.visibility = View.VISIBLE
        full.bringToFront()
        androidx.core.view.WindowCompat.getInsetsController(activity.window, full).hide(androidx.core.view.WindowInsetsCompat.Type.ime())
        activity.applyBarColors()
    }
    fun fold() {
        if (!opened) return
        opened = false; wasFull = false
        activity.applyBarColors()
        scope.launch { part.animateTo(0f, androidx.compose.animation.core.spring(.92f, 420f)); if (!opened) rest() }
    }
    private fun rest() { full.visibility = View.GONE; stage.panel = "cover"; stage.adding = null; stage.artist = null; full.requestApplyInsets() }
    private fun hide() { if (opened || part.value > 0f) { opened = false; scope.launch { part.snapTo(0f) }; rest(); activity.applyBarColors() } }

    private fun drag(by: Float) {
        if (!pulled) { pulled = true; reveal() }
        val far = (stage.bar.top.takeIf { it > 0 } ?: root.height.toFloat()).coerceAtLeast(1f)
        scope.launch { part.snapTo((part.value - by / far).coerceIn(0f, 1f)) }
    }
    private fun drop(speed: Float) {
        if (!pulled) return
        pulled = false
        // A short pull is enough both ways, as on the site; a quick one always wins.
        val up = when { speed < -700 -> true; speed > 700 -> false; else -> part.value > (if (wasFull) .84f else .16f) }
        wasFull = up
        if (up) scope.launch { part.animateTo(1f, androidx.compose.animation.core.spring(.9f, 380f)) } else fold()
    }

    fun back(): Boolean {
        if (!opened) return false
        when { stage.artist != null -> stage.artist = null; stage.adding != null -> stage.adding = null; stage.panel != "cover" && !activity.isTablet -> stage.panel = "cover"; else -> fold() }
        return true
    }
    fun signed() { store.forget(); store.load() }
    fun close() { store.detach(); mini.disposeComposition(); full.disposeComposition(); root.removeView(mini); content.removeView(full); scope.coroutineContext[kotlinx.coroutines.Job]?.cancel() }
}
