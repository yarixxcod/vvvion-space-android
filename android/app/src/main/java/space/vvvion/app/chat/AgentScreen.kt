package space.vvvion.app

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class AgentNews(val id: String, val title: String, val text: String, val at: Long)
internal data class Ticket(val id: String, val subject: String, val status: String, val category: String, val at: Long)
internal data class TicketWord(val id: String, val mine: Boolean, val text: String, val at: Long, val pictures: List<String>)

/** VVVion Agent: what the service writes to the person, and the talks with the support. */
internal class AgentStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    var news by mutableStateOf<List<AgentNews>?>(null); private set
    var tickets by mutableStateOf<List<Ticket>>(emptyList()); private set
    var kinds by mutableStateOf<List<Pair<String, String>>>(emptyList()); private set
    private val memory = context.getSharedPreferences("nativeChats", Context.MODE_PRIVATE)
    /** The picture of the agent is known from the last time, so the list shows it at once. */
    var face by mutableStateOf(memory.getString("agentFace", null)); private set
    var problem by mutableStateOf<String?>(null); private set
    /** The talk with the support that is open. */
    var open by mutableStateOf<Ticket?>(null); private set
    var words by mutableStateOf<List<TicketWord>?>(null); private set
    var busy by mutableStateOf(false); private set
    var tab by mutableStateOf("news")
    /** The data of the app that goes along with the next question. Not empty: the question opens by itself. */
    var facts by mutableStateOf("")

    fun refresh() = scope.launch {
        try {
            val row = wire.get("/support")
            news = row.optJSONArray("news").each { AgentNews(it.optString("id"), it.optString("title"), it.optString("text"), it.optLong("at")) }
            tickets = row.optJSONArray("tickets").each(::ticket)
            kinds = row.optJSONArray("categories").each { it.optString("id") to it.optString("name") }
            face = row.optJSONObject("agent")?.text("image")
            memory.edit().putString("agentFace", face).apply()
            problem = null
        } catch (error: WireError) { problem = if (error.status == 404) tr("Сервер ещё не обновлён", "The server is not updated yet", "Сервер әлі жаңартылмаған") else error.message }
    }
    private fun ticket(row: JSONObject) = Ticket(row.optString("id"), row.optString("subject"), row.optString("status"), row.optString("category"), row.optLong("at"))
    fun show(ticket: Ticket) { open = ticket; words = null; scope.launch { load(ticket.id) } }
    suspend fun load(id: String) { try {
        val row = wire.get("/support?id=" + escape(id))
        if (open?.id != id) return
        row.optJSONObject("ticket")?.let { open = ticket(it) }
        words = row.optJSONArray("messages").each { TicketWord(it.optString("id"), it.optBoolean("mine"), it.optString("text"), it.optLong("at"), it.optJSONArray("pictures").words()) }
    } catch (error: WireError) { if (words == null) problem = error.message } }
    fun close() { open = null; words = null; refresh() }
    private suspend fun shots(files: List<Picked>) = withContext(Dispatchers.IO) { JSONArray(files.take(5).mapNotNull { file -> AiStore.smallPicture(file.file, 260_000)?.let { JSONObject().put("mime", "image/jpeg").put("data", it.substringAfter(',')) } }) }
    fun ask(kind: String, subject: String, text: String, files: List<Picked>, done: () -> Unit) = act({ body("action" to "open", "category" to kind, "subject" to subject, "body" to text, "images" to shots(files)) }) { row -> done(); refresh().join(); tab = "support"; tickets.firstOrNull { it.id == row.optString("id") }?.let(::show) }
    fun reply(text: String, files: List<Picked>, done: () -> Unit) { val id = open?.id ?: return; act({ body("action" to "reply", "id" to id, "body" to text.ifBlank { tr("Скриншот", "A screenshot", "Скриншот") }, "images" to shots(files)) }) { done(); load(id) } }
    fun settle(again: Boolean) { val id = open?.id ?: return; act({ body("action" to "state", "id" to id, "reopen" to again) }) { load(id) } }
    private fun act(request: suspend () -> JSONObject, done: suspend (JSONObject) -> Unit) { if (!busy) { busy = true; scope.launch { try { done(wire.post("/support", request())) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = false } } } }
}
private fun statusName(status: String) = when (status) { "new" -> tr("Новое", "New", "Жаңа"); "open" -> tr("В работе", "In progress", "Жұмыста"); "waiting", "answered" -> tr("Есть ответ", "Answered", "Жауап бар"); "solved" -> tr("Решено", "Solved", "Шешілді"); "closed" -> tr("Закрыто", "Closed", "Жабық"); else -> status }

@Composable
internal fun AgentScreen(store: AgentStore, onBack: () -> Unit) {
    val p = LocalPalette.current
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(store.facts) { if (store.facts.isNotEmpty()) asking = true }
    val shown = LocalShown.current
    LaunchedEffect(shown, store.open?.id) { if (shown) { val id = store.open?.id; if (id == null) store.refresh() else while (true) { delay(9_000); store.load(id) } } }
    val talk = store.open
    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IsleButton(Lucide.Left, tr("Назад", "Back", "Артқа"), onBack)
            Row(Modifier.weight(1f).height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(start = 6.dp, end = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                AgentFace(store.face, 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(talk?.subject ?: "VVVion Agent", Modifier.semantics { heading() }, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (talk != null) talk.category + " · " + statusName(talk.status) else tr("Новости сервиса и поддержка", "News of the service and support", "Қызмет жаңалықтары және қолдау"), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (talk == null) IsleButton(Icons.Plus, tr("Написать в поддержку", "Write to the support", "Қолдауға жазу"), { asking = true })
            else if (talk.status == "closed" || talk.status == "solved") IsleButton(Icons.Again, tr("Открыть снова", "Open again", "Қайта ашу"), { store.settle(true) }) else IsleButton(Icons.Check, tr("Вопрос решён", "Solved", "Сұрақ шешілді"), { store.settle(false) })
        }
        if (talk != null) TicketTalk(store, talk) else {
            Box(Modifier.padding(horizontal = 12.dp).padding(top = 2.dp)) { SlidingTabs(listOf("news" to tr("Уведомления", "Notifications", "Хабарландырулар"), "support" to tr("Поддержка", "Support", "Қолдау")), store.tab) { store.tab = it } }
            if (store.news == null) Box(Modifier.fillMaxSize(), Alignment.Center) { if (store.problem != null) Hint(null, store.problem, action = tr("Повторить", "Try again", "Қайталау")) { store.refresh() } else Spinner() }
            else if (store.tab == "support") LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp, 10.dp, 12.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { MainButton(tr("Написать в поддержку", "Write to the support", "Қолдауға жазу"), Modifier.fillMaxWidth()) { asking = true } }
                if (store.tickets.isEmpty()) item { Hint(tr("Обращений нет", "No requests", "Өтініш жоқ"), tr("Опишите, что случилось, и приложите скриншоты. Ответ придёт сюда и уведомлением.", "Tell what happened and attach screenshots. The answer comes here and as a notification.", "Не болғанын жазып, скриншот тіркеңіз. Жауап осында және хабарландырумен келеді.")) }
                items(store.tickets, key = { it.id }) { row -> Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { store.show(row) }.padding(horizontal = 8.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(p.tint), Alignment.Center) { Glyph(Lucide.Ticket, 19.dp, p.accentText) }
                    Column(Modifier.weight(1f)) { Text(row.subject, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(row.category, color = p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Column(horizontalAlignment = Alignment.End) { Text(listTime(row.at), color = p.faint, fontSize = 12.sp, lineHeight = 16.sp); Text(statusName(row.status), color = if (row.status in setOf("waiting", "answered")) p.accentText else p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
                } }
            } else {
                val list = rememberLazyListState()
                val news = store.news.orEmpty().sortedByDescending { it.at }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(12.dp, 10.dp, 12.dp, 16.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (news.isEmpty()) item { Hint(tr("Пока тихо", "Nothing yet", "Әзірге тыныш"), tr("Здесь появятся новости сервиса и важные уведомления.", "News of the service and important notices will appear here.", "Мұнда қызмет жаңалықтары мен маңызды хабарлар шығады.")) }
                    items(news.size, key = { news[it].id }) { at ->
                        val row = news[at]
                        val day = at == news.lastIndex || dayKey(news[at + 1].at) != dayKey(row.at)
                        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp)) {
                            if (day) Box(Modifier.fillMaxWidth(), Alignment.Center) { Text(dayName(row.at), Modifier.clip(CircleShape).background(p.soft).padding(horizontal = 12.dp, vertical = 4.dp), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
                            Bubble(false, row.at, listOf(row.title, row.text).filter { it.isNotEmpty() }.joinToString("\n\n")) { if (row.title.isNotEmpty()) Text(row.title, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp); Text(rich(row.text, true), fontSize = 15.sp, lineHeight = 22.sp) }
                        }
                    }
                }
            }
        }
    }
    if (asking) AskSupport(store) { asking = false; store.facts = "" }
}
@Composable
internal fun AgentFace(image: String?, size: androidx.compose.ui.unit.Dp) {
    val pictures = LocalPictures.current
    Box { BrandFace(size); if (image != null && pictures != null) AsyncImage(LocalWire.current.picture(image), null, pictures, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop) }
}
@Composable
private fun Bubble(mine: Boolean, at: Long, text: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val shape = if (mine) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
    Box(Modifier.fillMaxWidth(), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(.88f).wrapContentWidth(if (mine) Alignment.End else Alignment.Start).clip(shape).then(if (mine) Modifier.background(p.outgoing) else Modifier.background(p.incoming)).border(1.dp, if (mine) p.edge else p.hair, shape).holds(if (text.isBlank()) null else ({ HoldMenu(plainText(text).take(90), clock(at), deeds = listOf(Deed(Icons.Copy, tr("Копировать текст", "Copy the text", "Мәтінді көшіру")) { copyText(context, plainText(text)) }, Deed(Icons.Share, tr("Поделиться", "Share", "Бөлісу")) { ChatFiles.shareText(context, plainText(text)) })) }), sink = false) { }.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(4.dp)) {
            content()
            Text(clock(at), Modifier.align(Alignment.End), color = p.faint, fontSize = 11.sp, lineHeight = 14.sp)
        }
    }
}
@Composable
private fun ColumnScope.TicketTalk(store: AgentStore, talk: Ticket) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pictures = LocalPictures.current
    var text by remember(talk.id) { mutableStateOf("") }
    var files by remember(talk.id) { mutableStateOf<List<Picked>>(emptyList()) }
    var full by remember { mutableStateOf<Pair<List<Any>, Int>?>(null) }
    val words = store.words
    if (words == null) { Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Spinner() }; return }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp, 10.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        items(words.asReversed(), key = { it.id }) { row -> Bubble(row.mine, row.at, row.text) {
            if (!row.mine) Text(tr("Поддержка", "Support", "Қолдау"), color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
            if (row.text.isNotEmpty()) Text(rich(row.text, true), fontSize = 16.sp, lineHeight = 22.sp)
            if (row.pictures.isNotEmpty() && pictures != null) { val shots = remember(row.id) { row.pictures.map(::decodeData) }; FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { shots.forEachIndexed { at, shot -> AsyncImage(shot, null, pictures, Modifier.size(112.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Image) { full = shots to at }, contentScale = ContentScale.Crop) } } }
        } }
    }
    if (talk.status == "closed") Text(tr("Обращение закрыто. Его можно открыть снова кнопкой сверху.", "The request is closed. Open it again with the button above.", "Өтініш жабық. Оны жоғарыдағы түймемен қайта ашуға болады."), Modifier.fillMaxWidth().padding(20.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    else Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        PickedRow(files, { old, new -> files = files.map { if (it == old) new else it } }) { files = files - it }
        Row(Modifier.fillMaxWidth().isle(p, RoundedCornerShape(26.dp)).padding(5.dp), verticalAlignment = Alignment.Bottom) {
            RoundButton(Lucide.Photo, tr("Приложить скриншот", "Attach a screenshot", "Скриншот тіркеу"), { host.pickPhotos { uris -> scope.launch { files = (files + uris.mapNotNull { ChatFiles.take(context, it) }.filter { it.mime.startsWith("image/") }).take(5) } } })
            Field(text, { text = it.take(4_000) }, tr("Сообщение", "Message", "Хабарлама"), Modifier.weight(1f).padding(vertical = 11.dp), lines = 6)
            AccentButton(Icons.Up, tr("Отправить", "Send", "Жіберу"), { store.reply(text.trim(), files) { text = ""; files = emptyList() } }, enabled = !store.busy && (text.trim().length >= 2 || files.isNotEmpty()))
        }
    }
    full?.let { (all, at) -> FullPicture(all, at, null) { full = null } }
}
@Composable
private fun AskSupport(store: AgentStore, onClose: () -> Unit) = Sheet(tr("Обращение в поддержку", "A request to the support", "Қолдауға өтініш"), onClose) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(store.kinds.firstOrNull()?.first ?: "tech") }
    var subject by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<Picked>>(emptyList()) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((id, name) in store.kinds) { val on = kind == id
        Box(Modifier.heightIn(min = 40.dp).clip(CircleShape).background(if (on) p.tint else p.soft).border(1.dp, if (on) p.accent else p.hair, CircleShape).clickable(role = Role.RadioButton) { kind = id }.semantics { selected = on }.padding(horizontal = 14.dp, vertical = 9.dp), Alignment.Center) { Text(name, color = if (on) p.fg else p.muted, fontSize = 14.sp, lineHeight = 18.sp) } } }
    Spacer(Modifier.height(12.dp))
    val box = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(16.dp)).padding(14.dp, 13.dp)
    Box(box) { Field(subject, { subject = it.take(120) }, tr("Коротко: что случилось", "In short: what happened", "Қысқаша: не болды"), Modifier.fillMaxWidth()) }
    Spacer(Modifier.height(8.dp))
    Box(box.heightIn(min = 110.dp)) { Field(text, { text = it.take(4_000) }, tr("Подробности: что делали и что увидели", "Details: what you did and what you saw", "Толығырақ: не істедіңіз, не көрдіңіз"), Modifier.fillMaxWidth(), lines = 10) }
    Spacer(Modifier.height(8.dp))
    if (store.facts.isNotEmpty()) { var whole by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.tint).border(1.dp, p.edge, RoundedCornerShape(16.dp)).clickable(role = Role.Button) { whole = !whole }.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Glyph(Lucide.Device, 18.dp, p.accentText); Text(tr("Данные приложения приложены", "The data of the app is attached", "Қолданба деректері тіркелді"), Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp); RoundButton(Icons.Close, tr("Не прикладывать", "Do not attach", "Тіркемеу"), { store.facts = "" }) }
            if (whole) Text(store.facts, Modifier.padding(end = 10.dp, bottom = 8.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.height(8.dp))
    }
    PickedRow(files, { old, new -> files = files.map { if (it == old) new else it } }) { files = files - it }
    ActionRow(Lucide.Photo, tr("Приложить скриншоты", "Attach screenshots", "Скриншоттар тіркеу")) { host.pickPhotos { uris: List<Uri> -> scope.launch { files = (files + uris.mapNotNull { ChatFiles.take(context, it) }.filter { it.mime.startsWith("image/") }).take(5) } } }
    Spacer(Modifier.height(8.dp))
    MainButton(if (store.busy) tr("Отправляю…", "Sending…", "Жіберудемін…") else tr("Отправить", "Send", "Жіберу"), Modifier.fillMaxWidth(), !store.busy && subject.trim().length >= 3 && text.trim().length >= 2) { store.ask(kind, subject.trim(), withFacts(text.trim(), store.facts), files, onClose) }
}
