package space.vvvion.app

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One thing to do with what is held. [sure]: the words of the second tap; without them the first tap does it. */
internal class Deed(val icon: ImageVector, val name: String, val danger: Boolean = false, val sure: String? = null, val note: String? = null, val run: () -> Unit)

/**
 * The same everywhere: a tap opens, a hold shows what can be done. The first deeds of a menu are its main ones and stand in a row of big
 * buttons, the rest are a list below. TalkBack reads the hold as "Действия".
 */
internal class HoldMenu(val title: String, val note: String = "", val face: (@Composable () -> Unit)? = null, val main: Int = 0, val deeds: List<Deed>)

@Composable
internal fun HoldSheet(menu: HoldMenu, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var asked by remember { mutableStateOf<Deed?>(null) }
    // The deeds are read anew while the sheet is open: a tap asks about the one that was seen.
    fun press(deed: Deed) { if (deed.sure != null && asked?.name != deed.name) { asked = deed; Buzz.fail(context) } else { onClose(); deed.run() } }
    Sheet(null, onClose) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 14.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            menu.face?.invoke()
            Column(Modifier.weight(1f)) {
                Text(menu.title, Modifier.semantics { heading() }, fontSize = 17.5.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (menu.note.isNotEmpty()) Text(menu.note, color = p.muted, fontSize = 13.5.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val main = menu.deeds.take(menu.main)
        if (main.size > 1) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            for (deed in main) Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 76.dp).clip(RoundedCornerShape(20.dp)).background(p.soft).clickable(role = Role.Button) { press(deed) }.padding(horizontal = 4.dp, vertical = 12.dp), Arrangement.spacedBy(7.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Glyph(deed.icon, 23.dp, p.accentText)
                Text(deed.name, fontSize = 12.5.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        for (deed in if (main.size > 1) menu.deeds.drop(main.size) else menu.deeds) ActionRow(deed.icon, if (asked?.name == deed.name) deed.sure ?: deed.name else deed.name, deed.danger, deed.note) { press(deed) }
    }
}

/** A tap and a hold on one thing. While the finger waits, the thing sinks a little; then the phone answers and the menu comes. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.holds(menu: (() -> HoldMenu?)?, enabled: Boolean = true, role: Role = Role.Button, sink: Boolean = true, onClick: () -> Unit): Modifier {
    val context = LocalContext.current
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val size by androidx.compose.animation.core.animateFloatAsState(if (pressed && sink && menu != null) .975f else 1f, if (pressed) androidx.compose.animation.core.tween(320, 90) else androidx.compose.animation.core.tween(140), label = "hold")
    var open by remember { mutableStateOf(false) }
    if (open) menu?.invoke()?.let { HoldSheet(it) { open = false } } ?: SideEffect { open = false }
    return this.graphicsLayer { scaleX = size; scaleY = size }.combinedClickable(touch, ripple(), enabled, role = role, onLongClickLabel = if (menu == null) null else tr("Действия", "Actions", "Әрекеттер"), onLongClick = if (menu == null) null else ({ if (menu() != null) { Buzz.heavy(context); open = true } }), onClick = onClick)
}

/** A row that a finger moves aside: to the right it does [right], to the left [left]. The deed is named under the row while it moves. */
@Composable
internal fun Slides(right: Deed?, left: Deed?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (right == null && left == null) { Box(modifier) { content() }; return }
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shift = remember { androidx.compose.animation.core.Animatable(0f) }
    val far = with(LocalDensity.current) { 92.dp.toPx() }
    val now by rememberUpdatedState(right to left)
    var ready by remember { mutableStateOf(false) }
    Box(modifier.pointerInput(Unit) {
        fun rest() { ready = false; scope.launch { shift.animateTo(0f, Motion.firm()) } }
        detectHorizontalDragGestures(onDragEnd = { val deed = if (shift.value > 0) now.first else now.second; if (ready) deed?.run?.invoke(); rest() }, onDragCancel = ::rest) { change, by ->
            val next = (shift.value + by * if (abs(shift.value) > far) .35f else 1f).coerceIn(if (now.second == null) 0f else -far * 1.6f, if (now.first == null) 0f else far * 1.6f)
            change.consume()
            val over = abs(next) >= far
            if (over != ready) { ready = over; if (over) Buzz.tap(context) else Buzz.tick(context) }
            scope.launch { shift.snapTo(next) }
        }
    }) {
        val side = if (shift.value > 0) right else if (shift.value < 0) left else null
        if (side != null) Row(Modifier.matchParentSize().padding(horizontal = 4.dp, vertical = 3.dp).clip(RoundedCornerShape(18.dp)).background(if (ready) p.accent else p.tint).padding(horizontal = 4.dp), if (shift.value > 0) Arrangement.Start else Arrangement.End, Alignment.CenterVertically) {
            Column(Modifier.width(88.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Glyph(side.icon, 20.dp, if (ready) p.accentFg else p.accentText)
                Text(side.name, color = if (ready) p.accentFg else p.accentText, fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.graphicsLayer { translationX = shift.value }.then(if (side != null) Modifier.clip(RoundedCornerShape(18.dp)).background(p.bg) else Modifier)) { content() }
    }
}

/** A small mark over the end of a row: pinned, silent. */
@Composable
internal fun RowMark(icon: ImageVector) = Box(Modifier.padding(start = 6.dp).size(18.dp).clip(CircleShape), Alignment.Center) { Glyph(icon, 14.dp, LocalPalette.current.faint) }

// ---------- what many menus share ----------

internal const val SITE = "https://vvvion.space"
internal fun shareDeed(context: Context, address: String) = Deed(Icons.Share, tr("Поделиться ссылкой", "Share the link", "Сілтемемен бөлісу")) { ChatFiles.shareText(context, address) }
internal fun copyDeed(context: Context, address: String) = Deed(Icons.Copy, tr("Скопировать ссылку", "Copy the link", "Сілтемені көшіру")) { copyText(context, address) }

/** Whether the home screen of this phone takes icons from apps. */
internal fun pinsAllowed(context: Context) = Build.VERSION.SDK_INT >= 26 && try { context.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true } catch (_: RuntimeException) { false }
/** An icon on the home screen that opens a chat, a service or a section at once. */
internal fun homeDeed(context: Context, name: String, address: String, picture: String? = null): Deed? = if (!pinsAllowed(context)) null else Deed(Lucide.Screens, tr("На экран телефона", "Add to the home screen", "Телефон экранына")) {
    if (Build.VERSION.SDK_INT >= 26) {
        fun ask(icon: Icon) = try {
            val open = Intent(Intent.ACTION_VIEW, Uri.parse(address)).setClass(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            context.getSystemService(ShortcutManager::class.java)?.requestPinShortcut(ShortcutInfo.Builder(context, "pin:" + address.hashCode()).setShortLabel(name.take(24).ifEmpty { "VVVion" }).setIcon(icon).setIntent(open).build(), null)
        } catch (_: RuntimeException) { context.toast(tr("Телефон не дал добавить значок", "The phone did not allow the icon", "Телефон белгішені қоспады")) }
        val plain = Icon.createWithResource(context, R.mipmap.ic_launcher)
        if (picture != null && NotifySpec.iconAllowed(picture)) NotifyIcon.loadAsync(picture) { face -> MainActivity.ui { ask(if (face != null) Icon.createWithBitmap(face) else plain) } } else ask(plain)
    }
}
