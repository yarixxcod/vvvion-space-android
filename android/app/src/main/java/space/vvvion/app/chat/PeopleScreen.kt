package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The list of chats: tabs, search in chats, messages and people, friends and requests. */
@Composable
internal fun PeopleScreen(store: PeopleStore, keyboard: Boolean, onAgent: () -> Unit, onAi: () -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    var tab by remember { mutableStateOf("all") }
    var friends by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(false) }
    var person by remember { mutableStateOf<Person?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var silent by remember { mutableStateOf(Notices.missing(context)) }
    val live = LocalShown.current
    LaunchedEffect(live) { while (live) { silent = Notices.missing(context); kotlinx.coroutines.delay(1_500) } }
    LaunchedEffect(query) { store.search(query.trim().removePrefix("@")) }
    val needle = query.trim().lowercase()
    val rooms = store.rooms.orEmpty()
    val shown = rooms.filter { room -> !room.saved && (tab == "all" || tab == "personal" && !room.group || tab == "files" && room.files) && (needle.isEmpty() || needle in room.title.lowercase() || needle in room.preview.lowercase()) }
    val saved = rooms.firstOrNull { it.saved }
    val savedName = tr("Избранное", "Saved", "Таңдаулы")

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).height(44.dp).isle(p, RoundedCornerShape(22.dp)).padding(start = 15.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Glyph(Lucide.Find, 17.dp, p.faint)
                Field(query, { query = it.take(120) }, tr("Чаты, сообщения, люди", "Chats, messages, people", "Чаттар, хабарламалар, адамдар"), Modifier.weight(1f), capital = false)
                if (query.isNotEmpty()) RoundButton(Icons.Close, tr("Очистить", "Clear", "Тазалау"), { query = "" }) else Spacer(Modifier.width(12.dp))
            }
            IsleButton(Icons.People, tr("Друзья", "Friends", "Достар"), { friends = !friends }, on = friends) { if (store.requests.isNotEmpty()) Dot() }
            IsleButton(Icons.Plus, tr("Новая группа", "New group", "Жаңа топ"), { group = true })
        }
        if (!friends) Row(Modifier.padding(horizontal = 12.dp).padding(top = 10.dp).fillMaxWidth().isle(p, RoundedCornerShape(24.dp)).padding(4.dp)) {
            for ((id, name) in listOf("all" to tr("Все", "All", "Бәрі"), "personal" to tr("Личные", "Direct", "Жеке"), "ai" to tr("ИИ", "AI", "ЖИ"), "files" to tr("Файлы", "Files", "Файлдар"))) {
                val on = tab == id
                Box(Modifier.weight(1f).height(39.dp).clip(RoundedCornerShape(20.dp)).background(if (on) androidx.compose.ui.graphics.lerp(p.isle, p.accent, .24f) else Color.Transparent).clickable(role = Role.Tab) { tab = id }.semantics { selected = on }, Alignment.Center) { Text(name, color = if (on) p.fg else p.muted, fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
            }
        } else Text(tr("Друзья", "Friends", "Достар"), Modifier.padding(start = 18.dp, top = 14.dp).semantics { heading() }, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, if (keyboard) 16.dp else 96.dp + LocalDock.current)) {
            if (!friends && needle.isEmpty() && tab == "all") item(key = "stories") { StoriesRow(store.stories, store.me) }
            if (!friends && needle.isEmpty() && silent) item(key = "silent") {
                Row(Modifier.fillMaxWidth().padding(4.dp, 2.dp, 4.dp, 8.dp).clip(RoundedCornerShape(20.dp)).background(p.tint).border(1.dp, p.edge, RoundedCornerShape(20.dp)).clickable(role = Role.Button) { host.allowNotices() }.padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Glyph(Icons.Bell, 22.dp, p.accentText)
                    Column(Modifier.weight(1f)) { Text(tr("Включите уведомления", "Turn notifications on", "Хабарландыруларды қосыңыз"), fontWeight = FontWeight.SemiBold, lineHeight = 21.sp); Text(tr("Иначе сообщения и звонки не будет видно, пока приложение закрыто.", "Otherwise messages and calls are not seen while the app is closed.", "Әйтпесе қолданба жабықта хабарлар мен қоңыраулар көрінбейді."), color = p.muted, fontSize = 13.5.sp, lineHeight = 18.sp) }
                    Glyph(Lucide.Next, 18.dp, p.muted)
                }
            }
            if (store.problem != null) item { Hint(null, store.problem, action = if (store.rooms == null) tr("Повторить", "Try again", "Қайталау") else null) { store.watch(false); store.watch(true) } }
            items(store.requests, key = { "ask" + it.id }) { who ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Face(who.name, who.image, 44.dp)
                    Column(Modifier.weight(1f)) { Text(who.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(tr("Хочет в друзья", "Wants to be friends", "Дос болғысы келеді"), color = p.muted, fontSize = 13.5.sp, lineHeight = 18.sp) }
                    AccentButton(Icons.Check, tr("Принять", "Accept", "Қабылдау") + ": " + who.name, { store.act("action" to "accept", "personId" to who.id) })
                    RoundButton(Icons.Close, tr("Отклонить", "Decline", "Қабылдамау") + ": " + who.name, { store.act("action" to "decline", "personId" to who.id) })
                }
            }
            if (friends && needle.isEmpty()) {
                items(store.friends, key = { it.id }) { who -> ChatRow({ Face(who.name, who.image, 44.dp, rooms.any { it.peerId == who.id && it.online }) }, who.name, tr("Написать", "Message", "Жазу"), "") { store.openWith(who) } }
                if (store.friends.isEmpty() && store.rooms != null) item { Hint(tr("Здесь будут ваши друзья", "Your friends will appear here", "Достарыңыз осы жерде көрінеді"), tr("Введите имя, @ник или почту в поиске и отправьте заявку.", "Type a name, @handle or email in the search and send a request.", "Іздеуге атын, @лақап атын не поштасын жазып, сұрау жіберіңіз.")) }
                return@LazyColumn
            }
            if (needle.isEmpty() && (tab == "all" || tab == "ai")) {
                item { ChatRow({ Badge(Icons.Spark, 44.dp, listOf(Color(0xFF9DCCB6), Color(0xFF4F846B)), Color(0xFF0B1310)) }, "VVVion AI", tr("Спросить, найти, сделать файл", "Ask, search, make a file", "Сұрау, іздеу, файл жасау"), "", onClick = onAi) }
                item { ChatRow({ Badge(Icons.Bell, 44.dp, listOf(p.accent, androidx.compose.ui.graphics.lerp(p.accent, Color.Black, .45f)), p.accentFg) }, "VVVion Agent", tr("Уведомления и поддержка", "Notifications and support", "Хабарландырулар және қолдау"), "") { onAgent() } }
            }
            if (tab != "ai" && (tab != "files" || saved?.files == true) && (needle.isEmpty() || needle in savedName.lowercase() || saved != null && needle in saved.preview.lowercase()) && store.rooms != null)
                item { ChatRow({ SavedBadge(44.dp) }, savedName, saved?.preview?.takeIf { it != "Нет сообщений" } ?: tr("Заметки и файлы для себя", "Notes and files for yourself", "Өзіңізге жазбалар мен файлдар"), listTime(saved?.at ?: 0)) { store.openWith(null) } }
            items(shown, key = { it.id }) { room -> ChatRow({ Face(room.title, room.image, 44.dp, room.online) }, room.title, if (room.mine) tr("Вы", "You", "Сіз") + ": " + room.preview else room.preview, listTime(room.at), room.unread) { store.show(room) } }
            val found = store.found
            if (needle.isNotEmpty() && found != null) {
                val words = found.messages.filter { hit -> shown.none { it.id == hit.first } }
                if (words.isNotEmpty()) item { Label(tr("В сообщениях", "In messages", "Хабарламаларда")) }
                items(words, key = { "hit" + it.first }) { (id, title, snippet) -> ChatRow({ Badge(Icons.Search, 44.dp, listOf(p.subtle, p.line), p.muted) }, title.ifEmpty { savedName }, snippet, "") { store.show(id) } }
                if (found.people.isNotEmpty()) item { Label(tr("Люди", "People", "Адамдар")) }
                items(found.people, key = { "who" + it.id }) { who -> ChatRow({ Face(who.name, who.image, 44.dp) }, who.name, when (who.relation) { "friend" -> tr("Написать", "Message", "Жазу"); "pending-out" -> tr("Заявка отправлена", "Request sent", "Сұрау жіберілді"); "pending-in" -> tr("Принять заявку", "Accept the request", "Сұрауды қабылдау"); else -> tr("Добавить в друзья", "Add as a friend", "Досқа қосу") }, "") {
                    when (who.relation) { "friend" -> store.openWith(who); "pending-in" -> store.act("action" to "accept", "personId" to who.id) { store.search(query) }; "none" -> store.act("action" to "friend", "personId" to who.id) { store.search(query) } }
                } }
                if (found.people.isEmpty() && words.isEmpty() && shown.isEmpty()) item { Hint(null, tr("Ничего не найдено", "Nothing found", "Ештеңе табылмады")) }
            }
            if (needle.isEmpty() && shown.isEmpty() && store.rooms != null && tab != "ai") item { Hint(if (tab == "files") tr("Файлов пока нет", "No files yet", "Әзірге файл жоқ") else tr("Личных чатов пока нет", "No chats yet", "Әзірге чат жоқ"), if (tab == "files") tr("Здесь появятся чаты, где есть файлы, фото или голосовые.", "Chats with files, photos or voice messages will appear here.", "Мұнда файлы, фотосы не дауысы бар чаттар шығады.") else null, action = if (tab == "files") null else tr("Найти друга", "Find a friend", "Дос табу")) { friends = true } }
            if (store.rooms == null && store.problem == null) item { Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Spinner() } }
        }
    }
    if (group) GroupSheet(store) { group = false }
}

@Composable
private fun Label(text: String) = Text(text, Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp).semantics { heading() }, color = LocalPalette.current.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun ChatRow(face: @Composable () -> Unit, title: String, note: String, time: String, unread: Int = 0, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        face()
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(time, Modifier.padding(start = 8.dp), color = p.faint, fontSize = 12.sp, lineHeight = 16.sp) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(note, Modifier.weight(1f), color = if (unread > 0) p.fg else p.muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (unread > 0) Box(Modifier.padding(start = 8.dp).heightIn(min = 21.dp).widthIn(min = 21.dp).clip(CircleShape).background(p.accent).padding(horizontal = 6.dp).semantics { contentDescription = tr("Непрочитанных", "Unread", "Оқылмаған") + ": $unread" }, Alignment.Center) { Text(if (unread > 99) "99+" else "$unread", color = p.accentFg, fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun GroupSheet(store: PeopleStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    var title by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    Sheet(tr("Новая группа", "New group", "Жаңа топ"), onClose) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Field(title, { title = it.take(48) }, tr("Название", "Name", "Атауы"), Modifier.weight(1f)) }
        Spacer(Modifier.height(8.dp))
        if (store.friends.isEmpty()) Hint(null, tr("Сначала добавьте друзей", "Add friends first", "Алдымен достарды қосыңыз"))
        for (who in store.friends) { val on = who.id in chosen
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(15.dp)).clickable(role = Role.Checkbox) { chosen = if (on) chosen - who.id else if (chosen.size < 11) chosen + who.id else chosen }.semantics { selected = on }.padding(horizontal = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Face(who.name, who.image, 40.dp); Text(who.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.size(24.dp).clip(CircleShape).background(if (on) p.accent else Color.Transparent).border(1.5.dp, if (on) p.accent else p.faint, CircleShape), Alignment.Center) { if (on) Glyph(Icons.Check, 15.dp, p.accentFg) }
            } }
        MainButton(tr("Создать", "Create", "Құру"), Modifier.padding(top = 14.dp).fillMaxWidth(), title.isNotBlank() && chosen.isNotEmpty() && !store.busy) { store.createGroup(title.trim(), chosen.toList(), onClose) }
    }
}
