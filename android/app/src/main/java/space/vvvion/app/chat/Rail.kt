package space.vvvion.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A big screen has one menu for the whole app, at its left edge. Then there are no menus at the bottom and no second face in the headers. */
internal val LocalRail = compositionLocalOf { false }
/** The list of chats is beside the talk, so there is no step back. */
internal val LocalPanes = compositionLocalOf { false }
internal const val RAIL_DP = 88
/** A tablet with a window wide enough; half of its screen is a phone again. */
internal fun railFits(tablet: Boolean, widthDp: Int) = tablet && widthDp >= 600
/** List and talk stand side by side only when both stay comfortable. */
internal fun twoPanes(rail: Boolean, widthDp: Float) = rail && widthDp >= 640

/** The same five places as in the menu of a phone. */
@Composable
internal fun Rail(section: String, unread: Int, guest: Boolean, onSearch: () -> Unit, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(lerp(p.bg, p.elev, .6f)).drawBehind { drawLine(p.hair, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx()) }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!guest) IsleButton(Lucide.Find, tr("Поиск", "Search", "Іздеу"), onSearch)
        Column(Modifier.weight(1f).padding(top = 12.dp).verticalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            for (tab in TABS) RailTab(tabIcon(tab), tabName(tab), section.isNotEmpty() && tabOf(section) == tab, if (tab == "chat") unread else 0) { onPick(tab) }
        }
    }
}

@Composable
private fun RailTab(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, on: Boolean, count: Int, onClick: () -> Unit) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val mark by animateColorAsState(if (on) lerp(p.isle, p.wash, if (p.light) .3f else .25f) else Color.Transparent, tween(180), label = "rail")
    Column(Modifier.width(80.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Tab) { Buzz.tap(context); onClick() }.semantics { selected = on }.padding(vertical = 5.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp, 32.dp).clip(CircleShape).background(mark), Alignment.Center) {
            Glyph(icon, 22.dp, if (on) p.fg else p.muted)
            if (count > 0) Box(Modifier.align(Alignment.TopEnd).padding(end = 4.dp).heightIn(min = 16.dp).widthIn(min = 16.dp).clip(CircleShape).background(p.accent).padding(horizontal = 4.dp), Alignment.Center) { Text(if (count > 99) "99+" else "$count", color = p.accentFg, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
        Text(name, color = if (on) p.fg else p.muted, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
