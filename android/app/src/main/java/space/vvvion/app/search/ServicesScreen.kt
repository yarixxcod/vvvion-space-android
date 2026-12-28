package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** A section of the app or of the site that lives in "Сервисы". */
internal class ServiceDoor(val id: String, val group: String, val icon: ImageVector, val title: String, val run: () -> Unit)
internal fun serviceDoors(menus: Menus): List<ServiceDoor> {
    val make = tr("Создание", "Create", "Жасау"); val rest = tr("Отдых", "Leisure time", "Демалу"); val money = tr("Деньги", "Money", "Ақша"); val tools = tr("Инструменты", "Tools", "Құралдар")
    fun door(id: String, group: String, icon: ImageVector) = ServiceDoor(id, group, icon, sectionTitle(id)) { menus.go(id) }
    return listOf(door("projects", make, Lucide.Projects), door("studio", make, Lucide.Clapper), door("disk", make, Lucide.Drive), door("play", rest, Lucide.Book), door("apps", rest, Lucide.Screens),
        door("bank", money, Lucide.Bank), door("shop", money, Lucide.Bag), ServiceDoor("connect", tools, Lucide.Shield, "Connect VPN", menus.connect))
}
/** Whether every word that was typed is in the name or in the description. */
internal fun fits(words: List<String>, vararg texts: String): Boolean { val all = texts.joinToString(" ").lowercase().replace('ё', 'е'); return words.all { it in all } }

/** Everything that is not a talk, in one place: what the person pinned, then the groups, then the services of the site. */
@Composable
internal fun ServicesScreen(store: SearchStore, menus: Menus, low: Dp, onOpen: (Service) -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val host = LocalHost.current
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(shown) { if (shown) store.load() }
    val doors = serviceDoors(menus)
    Refreshable({ store.load() }, Modifier.fillMaxSize()) {
        val all = store.services
        val words = plainWords(query)
        val wide: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        fun turn(id: String) = Deed(Lucide.Tack, if (id in store.pins) tr("Открепить", "Unpin", "Босату") else tr("Закрепить наверху", "Pin to the top", "Жоғарыға бекіту")) { store.pin(id) }
        fun more(door: ServiceDoor) = listOfNotNull(turn(door.id), if (door.id == "projects") Deed(Icons.Plus, tr("Новый проект в Forge", "New project in Forge", "Forge жаңа жобасы")) { menus.go("forge") } else null)
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize().softTop(), rememberLazyGridState(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "find", span = wide) { SearchField(query, { query = it.take(80) }, tr("Найти сервис", "Find a service", "Қызмет іздеу")) }
            if (words.isNotEmpty()) {
                val here = doors.filter { fits(words, it.title, it.group) }
                val there = all.orEmpty().filter { fits(words, it.title, it.text) }
                items(here, key = { it.id }) { Door(it, more(it)) }
                items(there, key = { "svc:" + it.id }) { service -> Tile(service, turn("svc:" + service.id)) { onOpen(service) } }
                if (here.isEmpty() && there.isEmpty()) item(key = "none", span = wide) { Hint(tr("Ничего не найдено", "Nothing found", "Ештеңе табылмады"), tr("Попробуйте другое слово.", "Try another word.", "Басқа сөзді байқаңыз.")) }
                return@LazyVerticalGrid
            }
            val pinnedDoors = store.pins.mapNotNull { id -> doors.firstOrNull { it.id == id } }
            val pinned = store.pins.mapNotNull { id -> all?.firstOrNull { "svc:" + it.id == id } }
            if (pinnedDoors.isNotEmpty() || pinned.isNotEmpty()) {
                item(key = "head-pins", span = wide) { Head(tr("Закреплённые", "Pinned", "Бекітілген")) }
                items(pinnedDoors, key = { "pin:" + it.id }) { Door(it, more(it)) }
                items(pinned, key = { "pin:svc:" + it.id }) { service -> Tile(service, turn("svc:" + service.id)) { onOpen(service) } }
            }
            for ((group, some) in doors.groupBy { it.group }) {
                item(key = "head-$group", span = wide) { Head(group) }
                items(some, key = { it.id }) { Door(it, more(it)) }
            }
            item(key = "head-day", span = wide) { Head(tr("На каждый день", "Everyday essentials", "Күн сайын")) }
            when {
                store.missing -> item(key = "site", span = wide) { ActionRow(Lucide.Compass, tr("Открыть остальные сервисы", "Open the other services", "Басқа қызметтерді ашу"), note = tr("Они на странице сайта", "They are on the page of the site", "Олар сайт бетінде")) { host.open("$SITE/?place=services&web=1") } }
                all != null -> items(all, key = { "svc:" + it.id }) { service -> Tile(service, turn("svc:" + service.id)) { onOpen(service) } }
                store.trouble != null -> item(key = "trouble", span = wide) { Hint(tr("Сервисы не загрузились", "The services did not load", "Қызметтер жүктелмеді"), store.trouble, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } }
                else -> item(key = "wait", span = wide) { Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) { Spinner(30.dp) } }
            }
            if (store.pins.isEmpty()) item(key = "tip", span = wide) { Text(tr("Удерживайте сервис, чтобы закрепить его наверху.", "Hold a service to pin it to the top.", "Қызметті жоғарыға бекіту үшін басып тұрыңыз."), Modifier.padding(horizontal = 4.dp, vertical = 8.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
        }
    }
}
@Composable
private fun Head(text: String) = Text(text, Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() }, color = LocalPalette.current.muted, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
@Composable
private fun Door(door: ServiceDoor, deeds: List<Deed>) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape).background(p.elev).border(1.dp, p.hair, shape).holds({ HoldMenu(door.title, door.group, { Badge(door.icon, 48.dp, listOf(p.subtle, p.line), p.accentText) }, deeds = deeds) }, sink = false, onClick = door.run).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.tint), Alignment.Center) { Glyph(door.icon, 20.dp, p.accentText) }
        Text(door.title, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Tile(service: Service, pin: Deed, onClick: () -> Unit) {
    val p = LocalPalette.current
    val loader = LocalPictures.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val wire = LocalWire.current
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(lerp(p.elev, p.accent, .42f), lerp(p.elev, p.accent, .12f)))).holds({ HoldMenu(service.title, service.text, { Badge(Lucide.Compass, 48.dp, listOf(p.subtle, p.line), p.accentText) }, deeds = listOfNotNull(Deed(Lucide.Next, tr("Открыть", "Open", "Ашу"), run = onClick), pin, homeDeed(context, service.title, SITE + service.path, wire.picture(service.cover)), shareDeed(context, SITE + service.path), copyDeed(context, SITE + service.path))) }, sink = false, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = service.title }) {
        if (loader != null) AsyncImage(LocalWire.current.picture(service.cover), null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.45f to Color.Transparent, 1f to Color.Black.copy(alpha = .78f))))
        if (service.fresh) Text(tr("Новое", "New", "Жаңа"), Modifier.padding(11.dp).clip(CircleShape).background(Color(0xFFD6F4E9)).padding(horizontal = 9.dp, vertical = 3.dp), color = Color(0xFF153B2E), fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
        Column(Modifier.align(Alignment.BottomStart).padding(13.dp)) {
            Text(service.title, color = Color.White, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(service.text, Modifier.padding(top = 2.dp), color = Color.White.copy(alpha = .78f), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
