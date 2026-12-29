package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
/** The sections that live in "Сервисы". The first three make things and stand above the rest. */
internal fun serviceDoors(menus: Menus): List<ServiceDoor> {
    fun door(id: String, icon: ImageVector, hue: Hue, path: String, note: String = "") = ServiceDoor(id, icon, sectionTitle(id), hue, note, path) { menus.go(id) }
    return listOf(
        door("projects", Lucide.Projects, Hue.Violet, "/projects", tr("Сайты и документы", "Sites and documents", "Сайттар мен құжаттар")), door("studio", Lucide.Clapper, Hue.Rose, "/studio", tr("Видео и ролики", "Videos and clips", "Бейнелер мен роликтер")),
        door("voice", Lucide.Waves, Hue.Green, "/?place=services&svc=voice", tr("Озвучка и голоса", "Speech and voices", "Дыбыстау мен дауыстар")),
        door("disk", Lucide.Drive, Hue.Blue, "/disk"), door("play", Lucide.Gamepad, Hue.Rose, "/?place=play"), door("bank", Lucide.Bank, Hue.Green, "/?place=bank"), door("shop", Lucide.Bag, Hue.Amber, "/?place=shop"),
        ServiceDoor("connect", Lucide.Shield, "Connect", Hue.Violet, run = menus.connect),
    )
}
internal const val MAKERS = 3
/** What the app has as a section of its own: the same service of the site is not shown a second time. */
private val OWN = setOf("vpn", "voice", "studio")
private fun look(id: String): Pair<ImageVector, Hue> = when (id) {
    "voice" -> Icons.Mic to Hue.Rose; "calendar" -> Lucide.Days to Hue.Blue; "weather" -> Lucide.CloudSun to Hue.Amber; "news" -> Icons.News to Hue.Blue; "fx" -> Lucide.Swap to Hue.Green; "bench" -> Lucide.Robot to Hue.Violet
    "vpn" -> Lucide.Key to Hue.Violet; "grab" -> Lucide.Fetch to Hue.Rose; "speed" -> Lucide.Gauge to Hue.Amber; "api" -> Lucide.Plug to Hue.Green; else -> Lucide.Compass to Hue.Violet
}
/** What the site sends becomes an icon too; one this app has not heard of gets a compass. */
internal fun siteDoor(service: Service, open: (Service) -> Unit): ServiceDoor { val (icon, hue) = look(service.id); return ServiceDoor("svc:" + service.id, icon, service.title, hue, service.text, service.path, service.cover, service.fresh) { open(service) } }

/** Everything that is not a talk, on one screen: what makes things, the day, the sections, then the services for every day. */
@Composable
internal fun ServicesScreen(desk: ChatDesk, menus: Menus, low: Dp, arranging: Boolean = false, onArrange: (Boolean) -> Unit = { }) {
    val p = LocalPalette.current
    val store = desk.search
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val host = LocalHost.current
    val home = desk.account.account?.city.orEmpty()
    LaunchedEffect(shown) { if (shown) { store.load(); if (!desk.ai.guest) { desk.storage.measure(); if (desk.money.purse == null) desk.money.loadPurse() } } }
    LaunchedEffect(shown, home) { if (shown) desk.day.load(home) }
    val doors = serviceDoors(menus)
    val sites = store.services.orEmpty().filter { it.id !in OWN }.map { siteDoor(it) { service -> host.open(SITE + service.path) } }
    val every = doors.filter { it.id == "connect" } + sites
    val pinned = store.pins.mapNotNull { id -> (doors + sites).firstOrNull { it.id == id } }
    fun note(id: String) = when (id) {
        "disk" -> desk.storage.space?.let { sizeText(it.first) + tr(" из ", " of ", " / ") + sizeText(it.second) } ?: tr("Файлы и папки", "Files and folders", "Файлдар мен қалталар")
        "play" -> tr("Книги, музыка, игры", "Books, music, games", "Кітап, музыка, ойын"); "bank" -> desk.money.purse?.let { vubles(it.balance) } ?: tr("Баланс, пополнение", "Balance, top-up", "Баланс, толтыру"); else -> tr("Подписки", "Subscriptions", "Жазылымдар")
    }
    @Composable fun tile(door: ServiceDoor) = Tile(door, listOfNotNull(
        Deed(Lucide.Tack, if (door.id in store.pins) tr("Открепить", "Unpin", "Босату") else tr("Закрепить наверху", "Pin to the top", "Жоғарыға бекіту")) { store.pin(door.id) },
    ))
    /** Icons in rows of one card, as many in a row as fit. */
    @Composable fun panel(rows: List<ServiceDoor>, last: (@Composable () -> Unit)? = null) = BoxWithConstraints(Modifier.fillMaxWidth().plate(p).padding(horizontal = 6.dp, vertical = 8.dp)) {
        val line = (maxWidth / 84.dp).toInt().coerceIn(3, 8)
        val cells: List<@Composable () -> Unit> = rows.map { door -> @Composable { tile(door) } } + listOfNotNull(last)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { for (some in cells.chunked(line)) Row(Modifier.fillMaxWidth()) { for (cell in some) Box(Modifier.weight(1f)) { cell() }; repeat(line - some.size) { Spacer(Modifier.weight(1f)) } } }
    }
    Refreshable({ store.load(); desk.day.load(home) }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "makers") { Makers(doors.take(MAKERS)) { if (it.id == "projects") listOf(Deed(Icons.Plus, tr("Новый проект в Forge", "New project in Forge", "Forge жаңа жобасы")) { menus.go("forge") }) else emptyList() } }
            if (!desk.day.missing) item(key = "today") { TodayStrip(desk.day) { host.open("$SITE/?place=services&svc=$it") } }
            if (pinned.isNotEmpty()) { item(key = "head-pins") { PartHead(tr("Закреплённые", "Pinned", "Бекітілген")) }; item(key = "pins") { panel(pinned) } }
            item(key = "head-all") { PartHead(tr("Разделы", "Sections", "Бөлімдер")) }
            item(key = "all") { BoxWithConstraints { val line = if (maxWidth > 600.dp) 4 else 2; Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (some in doors.drop(MAKERS).filter { it.id != "connect" }.chunked(line)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { for (door in some) SectionCard(door, note(door.id), Modifier.weight(1f)) } } } }
            item(key = "head-day") { PartHead(tr("На каждый день", "Everyday essentials", "Күн сайын")) { if (store.pins.isEmpty()) Tag(tr("Удерживайте, чтобы закрепить", "Hold to pin", "Бекіту үшін басып тұрыңыз"), p.muted) } }
            when {
                sites.isNotEmpty() -> item(key = "day") { panel(every) { MoreTile { onArrange(true) } } }
                store.trouble != null || store.missing -> item(key = "trouble") { Hint(tr("Сервисы не загрузились", "The services did not load", "Қызметтер жүктелмеді"), store.trouble, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } }
                else -> item(key = "wait") { Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) { Spinner(30.dp) } }
            }
        }
    }
    if (arranging) Sheet(tr("Закрепить наверху", "Pin to the top", "Жоғарыға бекіту"), { onArrange(false) }, scroll = false) {
        Text(tr("Отмеченное стоит первым на этом экране.", "What is marked stands first on this screen.", "Белгіленгені осы экранда бірінші тұрады."), Modifier.padding(bottom = 8.dp), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) { items(doors + sites, key = { it.id }) { door -> val on = door.id in store.pins
            PlateRow(door.icon, door.title, "", door.hue.ink(p), trailing = { Box(Modifier.size(26.dp).clip(CircleShape).background(if (on) p.accent else p.soft).semantics { stateDescription = if (on) tr("Закреплено", "Pinned", "Бекітілген") else "" }, Alignment.Center) { if (on) Glyph(Icons.Check, 16.dp, p.accentFg) } }) { store.pin(door.id) }
        } }
    }
}
@Composable
private fun SectionCard(door: ServiceDoor, note: String, modifier: Modifier) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val wire = LocalWire.current
    Row(modifier.fillMaxHeight().heightIn(min = 72.dp).plate(p, round = 22.dp).holds({ doorMenu(context, wire, p, door, emptyList()) }, role = Role.Button, sink = false, onClick = door.run).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Mark(door.icon, door.hue.ink(p), 44.dp)
        Column(Modifier.weight(1f)) { Text(door.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}
@Composable
private fun MoreTile(onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 2.dp, vertical = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).drawBehind { drawRoundRect(p.muted, cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())))) }, Alignment.Center) { Glyph(Icons.Plus, 24.dp, p.muted) }
        Text(tr("Ещё", "More", "Тағы"), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp)
    }
}

private fun doorMenu(context: android.content.Context, wire: ChatWire, p: ChatPalette, door: ServiceDoor, deeds: List<Deed>) = HoldMenu(door.title, door.note, { Badge(door.icon, 48.dp, listOf(p.subtle, p.line), door.hue.ink(p)) }, deeds = listOf(Deed(Lucide.Next, tr("Открыть", "Open", "Ашу"), run = door.run)) + deeds +
    if (door.path.isEmpty()) emptyList() else listOfNotNull(homeDeed(context, door.title, SITE + door.path, door.cover.ifEmpty { null }?.let(wire::picture)), shareDeed(context, SITE + door.path), copyDeed(context, SITE + door.path)))

/** "Проекты", "Video Studio" and "Voice Studio" side by side, equal to each other: here and on the first screen of the AI. */
@Composable
internal fun Makers(doors: List<ServiceDoor>, deeds: (ServiceDoor) -> List<Deed> = { emptyList() }) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val wire = LocalWire.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { for (door in doors) {
        val ink = door.hue.ink(p)
        Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 132.dp).plate(p, ink, 24.dp).holds({ doorMenu(context, wire, p, door, deeds(door)) }, sink = false, onClick = door.run).padding(12.dp), Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Mark(door.icon, ink, 40.dp); Glyph(Lucide.Next, 16.dp, ink) }
            Column(Modifier.padding(top = 14.dp)) { Text(door.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(door.note, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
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
