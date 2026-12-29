package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
/** The list of chats: tabs, search in chats, messages and people, friends and requests. */
@Composable
internal fun PeopleScreen(store: PeopleStore, menus: Menus, money: MoneyStore, keyboard: Boolean, agent: AgentStore, tab: String, onTab: (String) -> Unit, onAgent: () -> Unit, onNew: () -> Unit = {}, onAi: () -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    var friends by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var inviting by remember { mutableStateOf(false) }
    /** Only these chats: "unread", "groups", "online" or all. */
    var sift by remember { mutableStateOf("") }
    var sifting by remember { mutableStateOf(false) }
    var person by remember { mutableStateOf<Person?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var silent by remember { mutableStateOf(Notices.missing(context)) }
    val wire = LocalWire.current
    val live = LocalShown.current
    LaunchedEffect(live) { while (live) { silent = Notices.missing(context); kotlinx.coroutines.delay(1_500) } }
    LaunchedEffect(query) { store.search(query.trim().removePrefix("@")) }
    val needle = query.trim().lowercase()
    LaunchedEffect(Unit) { if (agent.news == null) agent.refresh() }
    val rooms = store.rooms.orEmpty()
    val shown = rooms.filter { room -> !room.saved && (tab == "all" || tab == "personal" && !room.group) && (sift.isEmpty() || sift == "unread" && room.unread > 0 || sift == "groups" && room.group || sift == "online" && room.online) && (needle.isEmpty() || needle in room.title.lowercase() || needle in room.preview.lowercase()) }
    val saved = rooms.firstOrNull { it.saved }
    val savedName = tr("Избранное", "Saved", "Таңдаулы")

    Column(Modifier.fillMaxSize()) {
        SectionHeader(sectionTitle("chat"), menus, find = false) {
            IsleButton(Icons.People, tr("Друзья", "Friends", "Достар"), { friends = !friends }, on = friends) { if (store.requests.isNotEmpty()) Dot() }
            AccentButton(Icons.Plus, tr("Новый чат", "New chat", "Жаңа чат"), { adding = true })
        }
        Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(start = 15.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Glyph(Lucide.Find, 17.dp, p.faint)
                Field(query, { query = it.take(120) }, tr("Чаты, сообщения, люди", "Chats, messages, people", "Чаттар, хабарламалар, адамдар"), Modifier.weight(1f), capital = false)
                if (query.isNotEmpty()) RoundButton(Icons.Close, tr("Очистить", "Clear", "Тазалау"), { query = "" }) else RoundButton(Lucide.Sliders, tr("Что показывать", "What to show", "Не көрсету"), { sifting = true }, on = sift.isNotEmpty())
            }
        }
        val tabs = @Composable { Box(Modifier.fillMaxWidth().background(p.bg).padding(horizontal = 12.dp, vertical = 6.dp)) { SlidingTabs(listOf("all" to tr("Все", "All", "Бәрі"), "personal" to tr("Личные", "Direct", "Жеке"), "ai" to tr("ИИ", "AI", "ЖИ"), "files" to tr("Файлы", "Files", "Файлдар")), tab, Modifier.fillMaxWidth(), onTab) } }
        if (friends) Text(tr("Друзья", "Friends", "Достар"), Modifier.padding(start = 18.dp, top = 14.dp).semantics { heading() }, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (!friends && tab == "files") { tabs(); Box(Modifier.weight(1f).fillMaxWidth()) { AllFiles(store, needle, if (keyboard) 16.dp else 96.dp + LocalDock.current) } }
        else Refreshable({ store.refresh() }, Modifier.weight(1f).fillMaxWidth()) { LazyColumn(Modifier.fillMaxSize().padding(top = 6.dp), contentPadding = PaddingValues(0.dp, 4.dp, 0.dp, if (keyboard) 16.dp else 96.dp + LocalDock.current)) {
            if (!friends && needle.isEmpty() && tab == "all") item(key = "stories") { Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp)) { StoriesRow(store.stories, store.me) } }
            if (!friends) stickyHeader(key = "tabs") { tabs() }
            if (!friends && needle.isEmpty() && silent) item(key = "silent") {
                Row(Modifier.fillMaxWidth().padding(12.dp, 4.dp, 12.dp, 4.dp).clip(RoundedCornerShape(20.dp)).background(p.tint).border(1.dp, p.edge, RoundedCornerShape(20.dp)).clickable(role = Role.Button) { host.allowNotices() }.padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Glyph(Icons.Bell, 22.dp, p.accentText)
                    Column(Modifier.weight(1f)) { Text(tr("Включите уведомления", "Turn notifications on", "Хабарландыруларды қосыңыз"), fontWeight = FontWeight.SemiBold, lineHeight = 21.sp); Text(tr("Иначе сообщения и звонки не будет видно, пока приложение закрыто.", "Otherwise messages and calls are not seen while the app is closed.", "Әйтпесе қолданба жабықта хабарлар мен қоңыраулар көрінбейді."), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp) }
                    Glyph(Lucide.Next, 18.dp, p.muted)
                }
            }
            if (store.problem != null) item { Hint(null, store.problem, action = if (store.rooms == null) tr("Повторить", "Try again", "Қайталау") else null) { store.watch(false); store.watch(true) } }
            items(store.requests, key = { "ask" + it.id }) { who ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Face(who.name, who.image, 44.dp, id = who.id)
                    Column(Modifier.weight(1f)) { Text(who.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(tr("Хочет в друзья", "Wants to be friends", "Дос болғысы келеді"), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp) }
                    AccentButton(Icons.Check, tr("Принять", "Accept", "Қабылдау") + ": " + who.name, { store.act("action" to "accept", "personId" to who.id) })
                    RoundButton(Icons.Close, tr("Отклонить", "Decline", "Қабылдамау") + ": " + who.name, { store.act("action" to "decline", "personId" to who.id) })
                }
            }
            if (friends && needle.isEmpty()) {
                itemsIndexed(store.friends, key = { _, who -> who.id }) { at, who -> Piece(at == 0, at == store.friends.lastIndex) { ChatRow({ Face(who.name, who.image, 44.dp, rooms.any { it.peerId == who.id && it.online }, who.id) }, who.name, tr("Написать", "Message", "Жазу"), "", menu = { friendMenu(store, who) { person = who } }) { store.openWith(who) } } }
                if (store.friends.isEmpty() && store.rooms != null) item { Hint(tr("Здесь будут ваши друзья", "Your friends will appear here", "Достарыңыз осы жерде көрінеді"), tr("Введите имя, @ник или почту в поиске и отправьте заявку.", "Type a name, @handle or email in the search and send a request.", "Іздеуге атын, @лақап атын не поштасын жазып, сұрау жіберіңіз.")) }
                return@LazyColumn
            }
            if (needle.isEmpty() && (tab == "all" || tab == "ai")) {
                item(key = "head-help") { Label(tr("Помощники", "Assistants", "Көмекшілер"), Lucide.Tack) }
                item(key = "help-ai") { Piece(true, false) { ChatRow({ BrandFace(46.dp) }, "VVVion AI", badge = "AI", note = tr("Спросить, найти, сделать файл", "Ask, search, make a file", "Сұрау, іздеу, файл жасау"), time = "", menu = { HoldMenu("VVVion AI", tr("Диалоги с моделями", "Chats with the models", "Модельдермен чаттар"), { BrandFace(48.dp) }, deeds = listOfNotNull(Deed(Icons.Plus, tr("Новый диалог", "New chat", "Жаңа чат"), run = onNew), Deed(Lucide.Bubbles, tr("Продолжить последний", "Go on with the last one", "Соңғысын жалғастыру"), run = onAi), homeDeed(context, "VVVion AI", "$SITE/"))) }, onClick = onAi) } }
                item(key = "help-agent") { Piece(false, true) { ChatRow({ AgentFace(agent.face, 46.dp) }, "VVVion Agent", tr("Уведомления и поддержка", "Notifications and support", "Хабарландырулар және қолдау"), "", menu = { HoldMenu("VVVion Agent", "", { AgentFace(agent.face, 48.dp) }, deeds = listOf(Deed(Icons.Bell, tr("Уведомления сервиса", "News of the service", "Қызмет хабарландырулары")) { agent.tab = "news"; onAgent() }, Deed(Lucide.Ticket, tr("Написать в поддержку", "Write to the support", "Қолдауға жазу")) { agent.tab = "support"; onAgent() })) }) { onAgent() } } }
            }
            val withSaved = sift.isEmpty() && tab != "ai" && (needle.isEmpty() || needle in savedName.lowercase() || saved != null && needle in saved.preview.lowercase()) && store.rooms != null
            if (tab != "ai" && needle.isEmpty() && store.rooms != null) item(key = "head-recent") { Label(when (sift) { "unread" -> tr("Непрочитанные", "Unread", "Оқылмаған"); "groups" -> tr("Группы", "Groups", "Топтар"); "online" -> tr("Сейчас в сети", "Online now", "Қазір желіде"); else -> tr("Недавние", "Recent", "Соңғылары") }) }
            if (withSaved) item(key = "saved") { Piece(true, shown.isEmpty()) { ChatRow({ SavedBadge(46.dp) }, savedName, saved?.preview?.takeIf { previewText(it) == it && it.isNotEmpty() } ?: tr("Заметки и файлы для себя", "Notes and files for yourself", "Өзіңізге жазбалар мен файлдар"), listTime(saved?.at ?: 0), menu = saved?.let { room -> { HoldMenu(savedName, tr("Видите только вы", "Only you can see it", "Тек сіз көресіз"), { SavedBadge(48.dp) }, deeds = listOfNotNull(Deed(Lucide.Bubble, tr("Открыть", "Open", "Ашу")) { store.show(room) }, homeDeed(context, savedName, "$SITE/messages/${room.id}"))) } }) { store.openWith(null) } } }
            if (tab != "ai") itemsIndexed(shown, key = { _, room -> room.id }) { at, room -> Piece(at == 0 && !withSaved, at == shown.lastIndex, Modifier.animateItem(fadeInSpec = null, placementSpec = Motion.firm())) { Slides(readDeed(store, room), pinDeed(store, room), Modifier) {
                ChatRow({ Face(room.title, room.image, 44.dp, room.online, room.peerId) }, room.title, if (room.mine) tr("Вы", "You", "Сіз") + ": " + previewText(room.preview) else previewText(room.preview), listTime(room.at), room.unread, room.pinned, room.muted, { roomMenu(store, room, context, host, wire) { person = it } }) { store.show(room) }
            } } }
            val found = store.found
            if (needle.isNotEmpty() && found != null) {
                val words = found.messages.filter { hit -> shown.none { it.id == hit.first } }
                if (words.isNotEmpty()) item { Label(tr("В сообщениях", "In messages", "Хабарламаларда")) }
                items(words, key = { "hit" + it.first }) { (id, title, snippet) -> ChatRow({ Badge(Icons.Search, 44.dp, listOf(p.subtle, p.line), p.muted) }, title.ifEmpty { savedName }, snippet, "") { store.show(id) } }
                if (found.people.isNotEmpty()) item { Label(tr("Люди", "People", "Адамдар")) }
                items(found.people, key = { "who" + it.id }) { who -> ChatRow({ Face(who.name, who.image, 44.dp, id = who.id) }, who.name, when (who.relation) { "friend" -> tr("Написать", "Message", "Жазу"); "pending-out" -> tr("Заявка отправлена", "Request sent", "Сұрау жіберілді"); "pending-in" -> tr("Принять заявку", "Accept the request", "Сұрауды қабылдау"); else -> tr("Добавить в друзья", "Add as a friend", "Досқа қосу") }, "") {
                    when (who.relation) { "friend" -> store.openWith(who); "pending-in" -> store.act("action" to "accept", "personId" to who.id) { store.search(query) }; "none" -> store.act("action" to "friend", "personId" to who.id) { store.search(query) } }
                } }
                if (found.problem != null) item { Hint(tr("Поиск не сработал", "The search did not work", "Іздеу орындалмады"), found.problem, action = tr("Повторить", "Try again", "Қайталау")) { store.search(query.trim().removePrefix("@")) } }
                else if (found.people.isEmpty() && words.isEmpty() && shown.isEmpty()) item { Hint(null, tr("Ничего не найдено", "Nothing found", "Ештеңе табылмады")) }
            }
            if (needle.isEmpty() && shown.isEmpty() && sift.isNotEmpty() && tab != "ai") item { Hint(null, tr("Таких чатов сейчас нет", "No such chats now", "Қазір ондай чат жоқ"), action = tr("Показать все", "Show all", "Барлығын көрсету")) { sift = "" } }
            else if (needle.isEmpty() && shown.isEmpty() && store.rooms != null && tab != "ai") item { Hint(tr("Личных чатов пока нет", "No chats yet", "Әзірге чат жоқ"), null, action = tr("Найти друга", "Find a friend", "Дос табу")) { friends = true } }
            if (needle.isEmpty() && tab != "ai" && sift.isEmpty() && store.rooms != null) item(key = "invite") { InviteCard { inviting = true } }
            if (store.rooms == null && store.problem == null) item { Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Spinner() } }
        } }
    }
    if (group) GroupSheet(store) { group = false }
    if (adding) Sheet(tr("Новый чат", "New chat", "Жаңа чат"), { adding = false }) {
        ActionRow(Icons.People, tr("Написать другу", "Write to a friend", "Досқа жазу"), note = tr("Список друзей и поиск", "Friends and the search", "Достар тізімі және іздеу")) { adding = false; friends = true }
        ActionRow(Lucide.Bubbles, tr("Новая группа", "New group", "Жаңа топ"), note = tr("Общий чат на несколько человек", "One chat for several people", "Бірнеше адамға ортақ чат")) { adding = false; group = true }
        ActionRow(Icons.Spark, tr("Спросить VVVion AI", "Ask VVVion AI", "VVVion AI-дан сұрау"), note = tr("Новый диалог с моделью", "A new chat with a model", "Модельмен жаңа диалог")) { adding = false; onNew() }
        ActionRow(Lucide.Gift, tr("Пригласить друга", "Invite a friend", "Дос шақыру"), note = tr("Код и ссылка с наградой", "A code and a link with a reward", "Сыйақысы бар код пен сілтеме")) { adding = false; inviting = true }
    }
    if (sifting) Sheet(tr("Что показывать", "What to show", "Не көрсету"), { sifting = false }) { for ((id, name, icon) in listOf(Triple("", tr("Все чаты", "All chats", "Барлық чаттар"), Lucide.Bubble), Triple("unread", tr("Только непрочитанные", "Unread only", "Тек оқылмағандар"), Lucide.Mail), Triple("groups", tr("Только группы", "Groups only", "Тек топтар"), Icons.People), Triple("online", tr("Кто сейчас в сети", "Who is online", "Қазір желідегілер"), Lucide.Ring)))
        ActionRow(if (sift == id) Icons.Check else icon, name) { sift = id; sifting = false; if (tab == "ai" || tab == "files") onTab("all") }
        if (rooms.any { it.unread > 0 }) ActionRow(Icons.Check, tr("Отметить всё прочитанным", "Mark all as read", "Бәрін оқылды деп белгілеу")) { sifting = false; store.readAll() }
    }
    if (inviting) InviteSheet(money) { inviting = false }
    person?.let { who -> PersonSheet(store, Author(who, false, false)) { person = null } }
}

@Composable
private fun Label(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) = Row(Modifier.padding(start = 18.dp, top = 12.dp, bottom = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    if (icon != null) Glyph(icon, 14.dp, LocalPalette.current.muted)
    Text(text, Modifier.semantics { heading() }, color = LocalPalette.current.muted, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
}
/** A row of a list that looks like one card: the first and the last have the round corners. */
@Composable
private fun Piece(first: Boolean, last: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(if (first) 24.dp else 0.dp, if (first) 24.dp else 0.dp, if (last) 24.dp else 0.dp, if (last) 24.dp else 0.dp)
    Box(modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(shape).background(p.elev).padding(start = 4.dp, end = 4.dp, top = if (first) 4.dp else 0.dp, bottom = if (last) 4.dp else 0.dp)) { content() }
}
/** The dashed card at the end of the list. */
@Composable
private fun InviteCard(onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.padding(horizontal = 12.dp).padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.accent.copy(alpha = .06f)).drawBehind { drawRoundRect(p.accent.copy(alpha = .5f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(24.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx())))) }.clickable(role = Role.Button, onClick = onClick).padding(16.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Mark(Icons.People, p.accentText, 46.dp)
        Column(Modifier.weight(1f)) { Text(tr("Пригласите друзей в VVVion", "Invite friends to VVVion", "Достарды VVVion-ға шақырыңыз"), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp); Text(tr("Общайтесь без ограничений по @нику", "Talk without limits by @handle", "@лақап ат арқылы шектеусіз сөйлесіңіз"), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
        Tag(tr("Пригласить", "Invite", "Шақыру"), p.accentText)
    }
}
/** The code and the link for friends, what they have brought, and the field for a code of somebody else. */
@Composable
internal fun InviteSheet(money: MoneyStore, onClose: () -> Unit) = Sheet(tr("Пригласить друзей", "Invite friends", "Достарды шақыру"), onClose) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { money.loadPurse() }
    val purse = money.purse
    val code = purse?.code
    if (code == null) { if (money.purseProblem != null) Hint(null, money.purseProblem) else Box(Modifier.fillMaxWidth().height(140.dp), Alignment.Center) { Spinner(30.dp) }; return@Sheet }
    val link = "$SITE/r/$code"
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        if (purse.reward > 0) Text(tr("Друг вводит ваш код в первые двое суток, и вы получаете ", "A friend enters your code within the first two days, and you get ", "Дос алғашқы екі тәулікте кодыңызды енгізсе, сізге ") + vubles(purse.reward) + tr(".", ".", " беріледі."), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        Row(Modifier.fillMaxWidth().plate(p, p.accent, 22.dp).clickable(role = Role.Button) { copyText(context, code) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(tr("Ваш код", "Your code", "Кодыңыз"), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp); Text(code, fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold) }; Glyph(Icons.Copy, 20.dp, p.accentText) }
        IconButton(Icons.Share, tr("Отправить приглашение", "Send an invitation", "Шақыру жіберу"), Modifier.fillMaxWidth()) { ChatFiles.shareText(context, tr("Присоединяйся ко мне в VVVion Space. Мой код: ", "Join me in VVVion Space. My code: ", "VVVion Space-ке қосыл. Менің кодым: ") + "$code\n$link") }
        if (purse.friends.isNotEmpty()) { Text(tr("Пришли по вашему коду: ", "Came with your code: ", "Кодыңызбен келгендер: ") + purse.friends.size + if (purse.earned > 0) ", +" + vubles(purse.earned) else "", color = p.muted, fontSize = 14.sp); for (who in purse.friends.take(12)) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Face(who.name.ifEmpty { "V" }, who.image, 38.dp, id = who.id); Text(who.name, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        Text(tr("Вас пригласили?", "Were you invited?", "Сізді шақырды ма?"), fontWeight = FontWeight.SemiBold)
        CodeField(money)
    }
}

@Composable
private fun ChatRow(face: @Composable () -> Unit, title: String, note: String, time: String, unread: Int = 0, pinned: Boolean = false, muted: Boolean = false, menu: (() -> HoldMenu?)? = null, badge: String = "", onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).clip(RoundedCornerShape(18.dp)).then(if (menu != null) Modifier.holds(menu, onClick = onClick) else Modifier.clickable(role = Role.Button, onClick = onClick)).padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        face()
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(1f), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Text(title, Modifier.weight(1f, false), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); if (badge.isNotEmpty()) Text(badge, Modifier.clip(RoundedCornerShape(7.dp)).background(p.accent.copy(alpha = .2f)).padding(horizontal = 6.dp, vertical = 1.dp), color = p.accentText, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold) }; if (muted) RowMark(Lucide.Hush); if (pinned) RowMark(Lucide.Tack); Text(time, Modifier.padding(start = 8.dp), color = p.faint, fontSize = 12.sp, lineHeight = 16.sp) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(note, Modifier.weight(1f), color = if (unread > 0) p.fg else p.muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (unread > 0) Box(Modifier.padding(start = 8.dp).heightIn(min = 21.dp).widthIn(min = 21.dp).clip(CircleShape).background(if (muted) p.faint else p.accent).padding(horizontal = 6.dp).semantics { contentDescription = tr("Непрочитанных", "Unread", "Оқылмаған") + ": $unread" }, Alignment.Center) { Text(if (unread > 99) "99+" else "$unread", color = p.accentFg, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ---------- what a hold on a chat offers ----------

private fun again(text: String) = tr("Точно? Нажмите ещё раз", "Sure? Tap again", "Шынымен бе? Тағы басыңыз") + ": " + text.lowercase()
private fun pinDeed(store: PeopleStore, room: Room) = Deed(Lucide.Tack, if (room.pinned) tr("Открепить", "Unpin", "Босату") else tr("Закрепить", "Pin", "Бекіту")) { store.turn(room, "pin", !room.pinned) }
private fun readDeed(store: PeopleStore, room: Room) = if (room.unread > 0) Deed(Icons.Check, tr("Прочитано", "Mark as read", "Оқылды")) { store.turn(room, "unread", false) } else Deed(Lucide.Bubble, tr("Непрочитано", "Mark as unread", "Оқылмаған")) { store.turn(room, "unread", true) }
private fun roomMenu(store: PeopleStore, room: Room, context: android.content.Context, host: ChatHost, wire: ChatWire, onPerson: (Person) -> Unit): HoldMenu {
    val who = room.peerId?.let { id -> store.friends.firstOrNull { it.id == id } }
    val leave = tr("Покинуть группу", "Leave the group", "Топтан шығу")
    val drop = tr("Удалить чат", "Delete the chat", "Чатты өшіру")
    val clear = tr("Очистить историю у себя", "Clear the history for me", "Тарихты өзімнен тазалау")
    val block = tr("Заблокировать", "Block", "Бұғаттау")
    return HoldMenu(room.title, previewText(room.preview), { Face(room.title, room.image, 48.dp, room.online, room.peerId) }, 3, listOfNotNull(
        pinDeed(store, room),
        if (room.muted) Deed(Icons.Bell, tr("Включить звук", "Unmute", "Дыбысын қосу")) { store.turn(room, "mute", false) } else Deed(Lucide.Hush, tr("Без звука", "Mute", "Дыбыссыз")) { store.turn(room, "mute", true) },
        readDeed(store, room),
        if (who != null) Deed(Lucide.Phone, tr("Позвонить", "Call", "Қоңырау шалу")) { host.call(room, false) } else null,
        if (who != null) Deed(Lucide.Person, tr("Профиль", "Profile", "Профиль")) { onPerson(who) } else null,
        homeDeed(context, room.title, "$SITE/messages/${room.id}", room.image?.let(wire::picture)),
        Deed(Icons.Hide, clear, sure = again(clear)) { store.act("action" to "clear", "roomId" to room.id) },
        if (who != null) Deed(Icons.Lock, block, true, again(block)) { store.act("action" to "block", "personId" to who.id) } else null,
        if (room.group) Deed(Lucide.Leave, leave, true, again(leave)) { store.act("action" to "leave", "roomId" to room.id) }
        else Deed(Icons.Trash, drop, true, again(drop), tr("Исчезнет на всех ваших устройствах. Новое сообщение откроет его снова", "It leaves all your devices. A new message brings it back", "Барлық құрылғыңыздан жоғалады. Жаңа хабар оны қайта ашады")) { store.turn(room, "drop") },
    ))
}
private fun friendMenu(store: PeopleStore, who: Person, onPerson: () -> Unit): HoldMenu {
    val away = tr("Убрать из друзей", "Remove from friends", "Достардан алып тастау")
    val block = tr("Заблокировать", "Block", "Бұғаттау")
    return HoldMenu(who.name, "", { Face(who.name, who.image, 48.dp, id = who.id) }, deeds = listOf(
        Deed(Lucide.Bubble, tr("Написать", "Message", "Жазу")) { store.openWith(who) }, Deed(Lucide.Person, tr("Профиль", "Profile", "Профиль"), run = onPerson),
        Deed(Lucide.Leave, away, true, again(away)) { store.act("action" to "unfriend", "personId" to who.id) }, Deed(Icons.Lock, block, true, again(block)) { store.act("action" to "block", "personId" to who.id) },
    ))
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
                Face(who.name, who.image, 40.dp, id = who.id); Text(who.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.size(24.dp).clip(CircleShape).background(if (on) p.accent else Color.Transparent).border(1.5.dp, if (on) p.accent else p.faint, CircleShape), Alignment.Center) { if (on) Glyph(Icons.Check, 15.dp, p.accentFg) }
            } }
        MainButton(tr("Создать", "Create", "Құру"), Modifier.padding(top = 14.dp).fillMaxWidth(), title.isNotBlank() && chosen.isNotEmpty() && !store.busy) { store.createGroup(title.trim(), chosen.toList(), onClose) }
    }
}
