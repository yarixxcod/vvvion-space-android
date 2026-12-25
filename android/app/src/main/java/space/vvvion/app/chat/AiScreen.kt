package space.vvvion.app

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

internal class AiDoors { /** Set by the screen so that Back closes the list first. */ var closeList: (() -> Boolean)? = null }

/** The conversation with a model. Everything here is drawn by the phone; the account keeps the text. */
@Composable
internal fun AiScreen(store: AiStore, doors: AiDoors) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var models by remember { mutableStateOf(false) }
    DisposableEffect(drawer) { doors.closeList = { if (drawer.isOpen) { scope.launch { drawer.close() }; true } else false }; onDispose { doors.closeList = null } }
    LaunchedEffect(drawer.isOpen) { if (drawer.isOpen) store.refreshChats() }
    ModalNavigationDrawer({ ModalDrawerSheet(Modifier.widthIn(max = 330.dp).fillMaxWidth(.86f), drawerContainerColor = p.elev, drawerContentColor = p.fg, windowInsets = WindowInsets(0)) { ChatList(store) { scope.launch { drawer.close() } } } }, drawerState = drawer, scrimColor = Color.Black.copy(alpha = .5f)) {
        Column(Modifier.fillMaxSize().background(p.bg)) {
            Row(Modifier.fillMaxWidth().background(p.elev).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Menu, tr("Диалоги", "Chats", "Чаттар"), { scope.launch { drawer.open() } }) { if (store.chats.orEmpty().any { it.unread && it.id != store.chatId }) Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(9.dp).clip(CircleShape).background(p.accent)) }
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { models = true }.padding(horizontal = 8.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(store.title.ifEmpty { "VVVion" }, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Text(store.modelName, Modifier.weight(1f, false), color = p.accentText, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Glyph(Icons.ArrowDown, 13.dp, p.accentText) }
                }
                RoundButton(Icons.Edit, tr("Новый диалог", "New chat", "Жаңа чат"), { store.fresh() })
            }
            Line()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    store.turns.isNotEmpty() -> Turns(store)
                    store.loading -> Box(Modifier.align(Alignment.Center)) { Spinner() }
                    store.problem != null && store.chatId != null -> Hint(tr("Диалог не загрузился", "The chat did not load", "Чат жүктелмеді"), store.problem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { store.reload() }
                    else -> Welcome(store)
                }
            }
            AiComposer(store)
        }
    }
    if (models) Sheet(tr("Модель", "Model", "Модель"), { models = false }) {
        if (store.models.isEmpty()) Hint(null, tr("Список моделей не загрузился", "The list of models did not load", "Модельдер тізімі жүктелмеді"), action = tr("Повторить", "Try again", "Қайталау")) { store.start() }
        for (model in store.models) Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(15.dp)).background(if (model.id == store.model) p.tint else Color.Transparent).clickable(role = Role.RadioButton) { store.choose(model); models = false }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(model.name, fontWeight = FontWeight.Medium); val note = listOfNotNull(if (model.contextKb > 0) tr("контекст ${model.contextKb}K", "${model.contextKb}K context", "контекст ${model.contextKb}K") else null, if (model.premium) "Premium" else null).joinToString(", "); if (note.isNotEmpty()) Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
            if (model.id == store.model) Glyph(Icons.Check, 20.dp, p.accentText)
        }
    }
}

@Composable
private fun Welcome(store: AiStore) {
    val p = LocalPalette.current
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp), Arrangement.Center) {
        Box(Modifier.size(58.dp).clip(CircleShape).background(p.tint).border(1.dp, p.edge, CircleShape), Alignment.Center) { Glyph(Icons.Spark, 27.dp, p.accentText) }
        Text(when (hour) { in 5..11 -> tr("Доброе утро", "Good morning", "Қайырлы таң"); in 12..17 -> tr("Добрый день", "Good afternoon", "Қайырлы күн"); in 18..22 -> tr("Добрый вечер", "Good evening", "Қайырлы кеш"); else -> tr("Доброй ночи", "Good night", "Қайырлы түн") }, Modifier.padding(top = 18.dp).semantics { heading() }, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
        Text(tr("Спросите, приложите фото или файл. ИИ сам решит, нужен ли поиск.", "Ask, attach a photo or a file. The AI decides whether it needs to search.", "Сұраңыз, фото не файл тіркеңіз. ЖИ іздеу керек пе, өзі шешеді."), Modifier.padding(top = 6.dp, bottom = 20.dp), color = p.muted)
        for (idea in listOf(tr("Собери план на неделю из моих дел", "Make a week plan from my tasks", "Істерімнен апталық жоспар құр"), tr("Найди свежие новости по моей теме", "Find fresh news on my topic", "Тақырыбым бойынша жаңалық тап"), tr("Сделай таблицу расходов в Excel", "Make an Excel table of expenses", "Шығындар кестесін Excel-де жаса")))
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(15.dp)).clickable(role = Role.Button) { store.draft = "$idea: " }.padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(Icons.Send, 17.dp, p.accentText); Text(idea, Modifier.weight(1f)) }
    }
}

@Composable
private fun Turns(store: AiStore) {
    val p = LocalPalette.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val shown = remember(store.turns) { store.turns.asReversed() }
    LaunchedEffect(shown.firstOrNull()?.id) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(14.dp, 16.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(shown, key = { _, turn -> turn.id }) { index, turn -> if (turn.question) Asked(turn) else Answered(store, turn, index == 0) }
    }
    val far by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 900 } }
    if (far) Box(Modifier.fillMaxSize().padding(14.dp), Alignment.BottomEnd) { Box(Modifier.size(46.dp).clip(CircleShape).background(p.elev).border(1.dp, p.line, CircleShape).clickable(role = Role.Button) { scope.launch { list.animateScrollToItem(0) } }.semantics { contentDescription = tr("К последним", "To the latest", "Соңғыларға") }, Alignment.Center) { Glyph(Icons.Down, 20.dp, p.accentText) } }
}

@Composable
private fun Asked(turn: AiTurn) {
    val p = LocalPalette.current
    val pictures = LocalPictures.current
    Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
        Column(Modifier.fillMaxWidth(.88f).wrapContentWidth(Alignment.End), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (turn.files.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (file in turn.files) {
                if (file.picture && file.local != null && pictures != null) AsyncImage(remember(file.local) { file.local.let { if (it.startsWith("data:")) decodeData(it) else if (it.startsWith("/api/")) DesktopQrProtocol.ORIGIN + it else File(it) } }, file.name, pictures, Modifier.size(112.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
                else Row(Modifier.widthIn(max = 230.dp).clip(RoundedCornerShape(14.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(Icons.File, 18.dp, p.accentText); Text(file.name, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            } }
            SelectionContainer { Text(turn.text, Modifier.clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(p.outgoing).border(1.dp, p.edge, RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).padding(horizontal = 14.dp, vertical = 10.dp), lineHeight = 23.sp) }
        }
    }
}
private fun decodeData(address: String): ByteArray = try { android.util.Base64.decode(address.substringAfter(','), android.util.Base64.DEFAULT) } catch (_: IllegalArgumentException) { ByteArray(0) }

@Composable
private fun Answered(store: AiStore, turn: AiTurn, last: Boolean) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    var picture by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(Icons.Spark, 17.dp, p.accentText)
            Text(turn.model.ifEmpty { "VVVion AI" }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (turn.steps.isNotEmpty()) Steps(turn)
        if (turn.live && turn.text.isEmpty() && turn.image == null) Waiting(turn, store.preparing)
        if (turn.text.isNotEmpty()) SelectionContainer { Markdown(turn.text, turn.live) { host.open("https://vvvion.space/?chat=${store.chatId}&web=1") } }
        turn.image?.let { address ->
            if (pictures != null) AsyncImage(wire.picture(address), tr("Готовая картинка", "The finished picture", "Дайын сурет"), pictures, Modifier.fillMaxWidth().heightIn(max = 460.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Image) { picture = true }, contentScale = ContentScale.FillWidth)
            if (picture) FullPicture(listOf(wire.picture(address)), 0, { host.open(wire.picture(address)) }) { picture = false }
        }
        if (turn.sources.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp)) { for (source in turn.sources) Row(Modifier.widthIn(max = 220.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(14.dp)).clickable(role = Role.Button) { host.open(source.url) }.padding(horizontal = 11.dp, vertical = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Glyph(Icons.Globe, 16.dp, p.accentText)
            Column { Text(source.title, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(Uri.parse(source.url).host.orEmpty().removePrefix("www."), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1) }
        } }
        if (turn.taskId != null) MainButton(tr("Открыть ход работы", "Open the progress", "Жұмыс барысын ашу"), quiet = true) { host.open("https://vvvion.space/?chat=${store.chatId}&web=1") }
        turn.error?.let { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.danger.copy(alpha = .1f)).border(1.dp, p.danger.copy(alpha = .3f), RoundedCornerShape(15.dp)).padding(13.dp)) { Text(it, fontSize = 15.sp, lineHeight = 21.sp) } }
        if (turn.stopped && turn.text.isNotEmpty()) Text(tr("Остановлено", "Stopped", "Тоқтатылды"), color = p.muted, fontSize = 13.sp)
        if (!turn.live) Row(Modifier.offset(x = (-10).dp)) {
            if (turn.text.isNotEmpty()) { RoundButton(Icons.Copy, tr("Копировать", "Copy", "Көшіру"), { copyText(context, turn.text) }); RoundButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), { ChatFiles.shareText(context, turn.text) }) }
            if (last && !store.running) RoundButton(Icons.Again, tr("Ответить заново", "Answer again", "Қайта жауап беру"), { store.again() })
        }
    }
}
@Composable
private fun Waiting(turn: AiTurn, preparing: Float?) {
    val p = LocalPalette.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(turn.id) { while (true) { delay(1_000); now = System.currentTimeMillis() } }
    val seconds = ((now - turn.at) / 1000).coerceAtLeast(0)
    Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Spinner(18.dp)
        Text(if (preparing != null) tr("Отправляю файлы", "Sending the files", "Файлдарды жіберудемін") + " · ${(preparing * 100).toInt()}%" else tr("Думаю", "Thinking", "Ойланудамын") + if (seconds > 2) " · $seconds ${tr("с", "s", "с")}" else "", color = p.muted, fontSize = 14.5.sp)
    }
}
@Composable
private fun Steps(turn: AiTurn) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    val now = turn.steps.lastOrNull { it.status == "running" } ?: turn.steps.last()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable(role = Role.Button) { open = !open }.padding(horizontal = 13.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (turn.live && now.status == "running") Spinner(16.dp) else Glyph(Icons.Check, 17.dp, p.ok)
            Text(if (turn.live) now.label else tr("Шаги", "Steps", "Қадамдар") + ": ${turn.steps.size}", Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Glyph(Icons.ArrowDown, 16.dp, p.muted, Modifier.rotate(if (open) 180f else 0f))
        }
        AnimatedVisibility(open) { Column(Modifier.padding(start = 13.dp, end = 13.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) { for (step in turn.steps) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Glyph(when (step.status) { "error" -> Icons.Close; "done" -> Icons.Check; else -> Icons.More }, 16.dp, if (step.status == "error") p.danger else p.ok, Modifier.padding(top = 2.dp))
            Column { Text(step.label, fontSize = 14.sp, lineHeight = 19.sp); if (step.detail.isNotEmpty()) Text(step.detail, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        } } }
    }
}

@Composable
private fun AiComposer(store: AiStore) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val haptic = LocalHapticFeedback.current
    val voice = LocalVoice.current
    val scope = rememberCoroutineScope()
    val recorder = remember { VoiceRecorder(context) }
    var listening by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var plus by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    fun add(uris: List<Uri>) = scope.launch { for (uri in uris.take(10 - store.picked.size)) ChatFiles.take(context, uri)?.let { store.picked = store.picked + it } ?: context.toast(tr("Файл не читается", "The file cannot be read", "Файл оқылмайды")) }
    fun dictate() {
        if (listening) {
            listening = false
            val spoken = recorder.finish() ?: return
            reading = true
            scope.launch { try { val words = wire.transcribe(spoken.file, spoken.mime); if (words.isEmpty()) context.toast(tr("Слова не разобрать", "No words could be made out", "Сөздер анықталмады")) else store.draft = listOf(store.draft.trim(), words).filter { it.isNotEmpty() }.joinToString(" ") } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { reading = false; spoken.file.delete() } }
        } else host.askMicrophone { if (it) { voice.stop(); listening = recorder.start(); if (listening) haptic.performHapticFeedback(HapticFeedbackType.LongPress) } }
    }
    LaunchedEffect(listening) { if (listening) { delay(120_000); if (listening) dictate() } }
    Column(Modifier.fillMaxWidth().background(p.bg).padding(horizontal = 10.dp).padding(top = 4.dp, bottom = 8.dp)) {
        PickedRow(store.picked) { store.picked = store.picked - it }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.elev).border(1.dp, if (listening) p.danger else p.line, RoundedCornerShape(24.dp)).padding(4.dp)) {
            Field(store.draft, { store.draft = it.take(24_000) }, if (listening) tr("Говорите…", "Speak…", "Сөйлеңіз…") else if (reading) tr("Разбираю речь…", "Listening back…", "Сөзді танудамын…") else tr("Спросите что угодно", "Ask anything", "Кез келген нәрсені сұраңыз"), Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), lines = 8)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Plus, tr("Приложить", "Attach", "Тіркеу"), { plus = true })
                Spacer(Modifier.weight(1f))
                if (reading) Box(Modifier.size(44.dp), Alignment.Center) { Spinner(20.dp) } else RoundButton(if (listening) Icons.Stop else Icons.Mic, if (listening) tr("Закончить", "Finish", "Аяқтау") else tr("Надиктовать", "Dictate", "Айтып жазу"), ::dictate, tint = if (listening) p.danger else p.muted)
                Spacer(Modifier.width(4.dp))
                if (store.running) AccentButton(Icons.Stop, tr("Остановить ответ", "Stop the answer", "Жауапты тоқтату"), { store.stop() })
                else AccentButton(Icons.Up, tr("Отправить", "Send", "Жіберу"), { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); store.submit() }, enabled = store.draft.isNotBlank() || store.picked.isNotEmpty())
            }
        }
    }
    if (plus) Sheet(null, { plus = false }) {
        ActionRow(Icons.Image, tr("Фото", "Photos", "Фото"), note = tr("До 4 к вопросу", "Up to 4 with a question", "Сұраққа 4-ке дейін")) { plus = false; host.pickPhotos(::add) }
        ActionRow(Icons.File, tr("Файл", "File", "Файл"), note = tr("PDF, Word, Excel, текст и код", "PDF, Word, Excel, text and code", "PDF, Word, Excel, мәтін және код")) { plus = false; host.pickFiles(::add) }
        ActionRow(Icons.Globe, tr("Открыть полную версию чата", "Open the full version of the chat", "Чаттың толық нұсқасын ашу"), note = tr("Персонажи, большие задания, режим голоса", "Personas, long jobs, voice mode", "Кейіпкерлер, үлкен тапсырмалар, дауыс режимі")) { plus = false; host.open("https://vvvion.space/" + (store.chatId?.let { "?chat=$it&web=1" } ?: "?web=1")) }
    }
}

@Composable
private fun ChatList(store: AiStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf<AiChatRow?>(null) }
    Column(Modifier.fillMaxHeight().padding(top = 12.dp)) {
        Row(Modifier.padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(tr("Диалоги", "Chats", "Чаттар"), Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, fontWeight = FontWeight.Bold); RoundButton(Icons.Edit, tr("Новый диалог", "New chat", "Жаңа чат"), { store.fresh(); onClose() }) }
        SearchField(query, { query = it }, tr("Найти диалог", "Find a chat", "Чат табу"), Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        val rows = store.chats.orEmpty().filter { query.isBlank() || query.trim().lowercase() in (it.title + " " + it.preview).lowercase() }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp, 4.dp, 8.dp, 16.dp)) {
            items(rows, key = { it.id }) { row ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(if (row.id == store.chatId) p.tint else Color.Transparent).clickable(role = Role.Button) { store.open(row.id); onClose() }.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) { if (row.live) CircularProgressIndicator(Modifier.size(12.dp), p.accent, 1.5.dp) else if (row.unread) Box(Modifier.size(8.dp).clip(CircleShape).background(p.accent)); Text(row.title, Modifier.weight(1f), fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(listTime(row.at), color = p.faint, fontSize = 12.sp, lineHeight = 16.sp) }
                        if (row.preview.isNotEmpty()) Text(row.preview, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    RoundButton(Icons.More, tr("Действия", "Actions", "Әрекеттер") + ": " + row.title, { menu = row })
                }
            }
            if (rows.isEmpty()) item { if (store.chats == null && store.problem == null) Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { Spinner() } else Hint(null, store.problem.takeIf { store.chats == null } ?: if (query.isBlank()) tr("Здесь появятся ваши диалоги", "Your chats will appear here", "Чаттарыңыз осы жерде көрінеді") else tr("Ничего не найдено", "Nothing found", "Ештеңе табылмады")) }
        }
    }
    menu?.let { row ->
        var name by remember(row.id) { mutableStateOf(row.title) }
        var sure by remember(row.id) { mutableStateOf(false) }
        Sheet(tr("Диалог", "Chat", "Чат"), { menu = null }) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp)).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(name, { name = it.take(80) }, tr("Название", "Name", "Атауы"), Modifier.weight(1f))
                RoundButton(Icons.Check, tr("Сохранить название", "Save the name", "Атауын сақтау"), { store.rename(row, name.trim()); menu = null }, enabled = name.isNotBlank() && name.trim() != row.title, tint = if (name.isNotBlank() && name.trim() != row.title) p.accentText else p.faint)
            }
            Spacer(Modifier.height(8.dp))
            ActionRow(Icons.Trash, if (sure) tr("Нажмите ещё раз, чтобы удалить", "Tap again to delete", "Өшіру үшін тағы басыңыз") else tr("Удалить диалог", "Delete the chat", "Чатты өшіру"), true) { if (sure) { store.delete(row); menu = null } else sure = true }
        }
    }
}
