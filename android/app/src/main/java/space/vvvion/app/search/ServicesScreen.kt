package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** A section of the app or a service of the site: one icon in "Сервисы". */
internal class ServiceDoor(val id: String, val icon: ImageVector, val title: String, val hue: Hue, val note: String = "", /** The address on the site, for a link and the home screen. */ val path: String = "", val cover: String = "", val fresh: Boolean = false, val run: () -> Unit)
/** The colours that tell the kinds of services apart. */
internal enum class Hue(private val dark: Long, private val light: Long) {
    Violet(0xFFC4B5E8, 0xFF6548A8), Blue(0xFF9CC3F0, 0xFF24629F), Green(0xFF9DCCB6, 0xFF2B6F52), Rose(0xFFF0A8B8, 0xFFA83255), Amber(0xFFF0C987, 0xFF82560B);
    fun ink(p: ChatPalette) = Color(if (p.light) light else dark)
}
/** The sections that live in "Сервисы". The first two make things and stand above the rest. */
internal fun serviceDoors(menus: Menus): List<ServiceDoor> {
    fun door(id: String, icon: ImageVector, hue: Hue, path: String, note: String = "") = ServiceDoor(id, icon, sectionTitle(id), hue, note, path) { menus.go(id) }
    return listOf(
        door("projects", Lucide.Projects, Hue.Violet, "/projects", tr("Сайты и документы", "Sites and documents", "Сайттар мен құжаттар")), door("studio", Lucide.Clapper, Hue.Rose, "/studio", tr("Видео и ролики", "Videos and clips", "Бейнелер мен роликтер")),
        door("disk", Lucide.Drive, Hue.Blue, "/disk"), door("play", Lucide.Music, Hue.Rose, "/?place=play"), door("bank", Lucide.Bank, Hue.Green, "/?place=bank"), door("shop", Lucide.Bag, Hue.Amber, "/?place=shop"),
        ServiceDoor("connect", Lucide.Shield, "Connect", Hue.Violet, run = menus.connect),
    )
}
internal const val MAKERS = 2
private fun look(id: String): Pair<ImageVector, Hue> = when (id) {
    "voice" -> Icons.Mic to Hue.Rose; "calendar" -> Lucide.Days to Hue.Blue; "weather" -> Lucide.CloudSun to Hue.Amber; "news" -> Icons.News to Hue.Blue; "fx" -> Lucide.Swap to Hue.Green; "bench" -> Lucide.Robot to Hue.Violet
    "vpn" -> Lucide.Key to Hue.Violet; "grab" -> Lucide.Fetch to Hue.Rose; "speed" -> Lucide.Gauge to Hue.Amber; "api" -> Lucide.Plug to Hue.Green; else -> Lucide.Compass to Hue.Violet
}
/** What the site sends becomes an icon too; one this app has not heard of gets a compass. */
internal fun siteDoor(service: Service, open: (Service) -> Unit): ServiceDoor { val (icon, hue) = look(service.id); return ServiceDoor("svc:" + service.id, icon, service.title, hue, service.text, service.path, service.cover, service.fresh) { open(service) } }

/** Everything that is not a talk, on one screen: what makes things, the day, then all the services as icons. */
@Composable
internal fun ServicesScreen(desk: ChatDesk, menus: Menus, low: Dp) {
    val store = desk.search
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val host = LocalHost.current
    val home = desk.account.account?.city.orEmpty()
    LaunchedEffect(shown) { if (shown) store.load() }
    LaunchedEffect(shown, home) { if (shown) desk.day.load(home) }
    val doors = serviceDoors(menus)
    val sites = store.services.orEmpty().map { siteDoor(it) { service -> host.open(SITE + service.path) } }
    val pinned = store.pins.mapNotNull { id -> (doors + sites).firstOrNull { it.id == id } }
    @Composable fun tile(door: ServiceDoor) = Tile(door, listOfNotNull(
        Deed(Lucide.Tack, if (door.id in store.pins) tr("Открепить", "Unpin", "Босату") else tr("Закрепить наверху", "Pin to the top", "Жоғарыға бекіту")) { store.pin(door.id) },
    ))
    Refreshable({ store.load(); desk.day.load(home) }, Modifier.fillMaxSize()) {
        val wide: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        LazyVerticalGrid(GridCells.Adaptive(78.dp), Modifier.fillMaxSize().softTop(), rememberLazyGridState(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "makers", span = wide) { Makers(doors.take(MAKERS)) { if (it.id == "projects") listOf(Deed(Icons.Plus, tr("Новый проект в Forge", "New project in Forge", "Forge жаңа жобасы")) { menus.go("forge") }) else emptyList() } }
            if (!desk.day.missing) item(key = "today", span = wide) { TodayStrip(desk.day) { host.open("$SITE/?place=services&svc=$it") } }
            if (pinned.isNotEmpty()) {
                item(key = "head-pins", span = wide) { Head(tr("Закреплённые", "Pinned", "Бекітілген")) }
                items(pinned, key = { "pin:" + it.id }) { tile(it) }
            }
            item(key = "head-all", span = wide) { Head(tr("Разделы", "Sections", "Бөлімдер")) }
            items(doors.drop(MAKERS).filter { it.id != "connect" }, key = { it.id }) { tile(it) }
            item(key = "head-day", span = wide) { Head(tr("На каждый день", "Everyday essentials", "Күн сайын")) }
            items(doors.filter { it.id == "connect" }, key = { it.id }) { tile(it) }
            when {
                sites.isNotEmpty() -> items(sites, key = { it.id }) { tile(it) }
                store.trouble != null || store.missing -> item(key = "trouble", span = wide) { Hint(tr("Сервисы не загрузились", "The services did not load", "Қызметтер жүктелмеді"), store.trouble, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } }
                else -> item(key = "wait", span = wide) { Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) { Spinner(30.dp) } }
            }
            if (store.pins.isEmpty()) item(key = "tip", span = wide) { Text(tr("Удерживайте значок, чтобы закрепить его наверху.", "Hold an icon to pin it to the top.", "Белгішені жоғарыға бекіту үшін басып тұрыңыз."), Modifier.padding(horizontal = 4.dp, vertical = 8.dp), color = LocalPalette.current.muted, fontSize = 13.sp, lineHeight = 18.sp) }
        }
    }
}
@Composable
private fun Head(text: String) = Text(text, Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() }, color = LocalPalette.current.muted, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)

private fun doorMenu(context: android.content.Context, wire: ChatWire, p: ChatPalette, door: ServiceDoor, deeds: List<Deed>) = HoldMenu(door.title, door.note, { Badge(door.icon, 48.dp, listOf(p.subtle, p.line), door.hue.ink(p)) }, deeds = listOf(Deed(Lucide.Next, tr("Открыть", "Open", "Ашу"), run = door.run)) + deeds +
    if (door.path.isEmpty()) emptyList() else listOfNotNull(homeDeed(context, door.title, SITE + door.path, door.cover.ifEmpty { null }?.let(wire::picture)), shareDeed(context, SITE + door.path), copyDeed(context, SITE + door.path)))

/** "Проекты" and "Studio" side by side: here and on the first screen of the AI. */
@Composable
internal fun Makers(doors: List<ServiceDoor>, deeds: (ServiceDoor) -> List<Deed> = { emptyList() }) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val wire = LocalWire.current
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) { for (door in doors) {
        val ink = door.hue.ink(p)
        Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 104.dp).clip(shape).background(p.elev).background(ink.copy(alpha = .1f)).border(1.dp, p.hair, shape).holds({ doorMenu(context, wire, p, door, deeds(door)) }, sink = false, onClick = door.run).padding(14.dp), Arrangement.SpaceBetween) {
            Glyph(door.icon, 26.dp, ink)
            Column(Modifier.padding(top = 12.dp)) { Text(door.title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(door.note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    } }
}
@Composable
private fun Tile(door: ServiceDoor, deeds: List<Deed>) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val wire = LocalWire.current
    val ink = door.hue.ink(p)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).holds({ doorMenu(context, wire, p, door, deeds) }, role = Role.Button, onClick = door.run).padding(horizontal = 2.dp, vertical = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) {
        Box {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(ink.copy(alpha = .15f)), Alignment.Center) { Glyph(door.icon, 25.dp, ink) }
            if (door.fresh) Box(Modifier.align(Alignment.TopEnd).offset(3.dp, (-3).dp).size(12.dp).clip(CircleShape).background(p.bg).padding(2.dp).clip(CircleShape).background(p.accent))
        }
        Text(door.title, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
