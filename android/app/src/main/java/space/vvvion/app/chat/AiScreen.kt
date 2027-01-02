package space.vvvion.app

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class AiDoors { /** The list of dialogs is over the talk. */ var listOpen by mutableStateOf(false); /** Set by the screen so that Back closes the list first. */ var closeList: (() -> Boolean)? = null; /** The same the other way. */ var openList: (() -> Unit)? = null }

/** The conversation with a model. Everything here is drawn by the phone; the account keeps the text. */
@Composable
internal fun AiScreen(store: AiStore, doors: AiDoors, menus: Menus, dock: @Composable () -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    /** The sheet over the talk: "add" (files and the way to answer), "model" or none. */
    var settings by remember { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    var calling by remember { mutableStateOf(false) }
    var jobs by remember { mutableStateOf(false) }
    var spending by remember { mutableStateOf(false) }
    var rules by remember { mutableStateOf(false) }
    var face by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<AiChatRow?>(null) }
    LaunchedEffect(Unit) { store.setup.wake() }
    LaunchedEffect(store.wanted) { if (store.wanted == "call") { store.wanted = ""; if (store.guest) menus.account() else host.askMicrophone { if (it) calling = true } } }
    val context = LocalContext.current
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 400
    val opened by remember { derivedStateOf { store.turns.isNotEmpty() || store.chatId != null } }
    DisposableEffect(drawer) { doors.openList = { scope.launch { drawer.open() } }; doors.closeList = { if (drawer.isOpen) { scope.launch { drawer.close() }; true } else false }; onDispose { doors.closeList = null; doors.openList = null; doors.listOpen = false } }
    LaunchedEffect(drawer.targetValue) { doors.listOpen = drawer.targetValue == DrawerValue.Open }
    LaunchedEffect(drawer.isOpen) { if (drawer.isOpen) store.refreshChats() }
    // A wide tablet has room for the list of the dialogs beside the talk; the same button folds it.
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 1000 && !store.guest
    var pane by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val side = wide && pane
    val busy by remember { derivedStateOf { store.turns.lastOrNull()?.live == true } }
    LaunchedEffect(wide) { if (wide) drawer.close() }
    LaunchedEffect(side, busy, store.chatId) { if (side) store.refreshChats() }
    fun list() { if (wide) pane = !pane else scope.launch { drawer.open() } }
    // The list of models may have changed on the site a minute ago.
    LaunchedEffect(settings) { if (settings.isNotEmpty()) store.refreshChoices(4_000) }
    val talk by remember { derivedStateOf { store.turns.isNotEmpty() } }
    fun ask() = menus.account()
    val wire = LocalWire.current
    var giving by remember { mutableStateOf<ToShare?>(null) }
    val sharer = remember(store, wire) { if (store.guest) null else Sharer(wire, { store.chatId }) { giving = it } }
    giving?.let { ShareSheet(it) { giving = null } }
    ModalNavigationDrawer({ ModalDrawerSheet(Modifier.widthIn(max = 330.dp).fillMaxWidth(.86f), drawerContainerColor = p.elev, drawerContentColor = p.fg, windowInsets = WindowInsets(0)) { ChatList(store, { scope.launch { drawer.close() }; menus.page("search") }, serviceDoors(menus).take(MAKERS)) { scope.launch { drawer.close() } } } }, drawerState = drawer, gesturesEnabled = !wide, scrimColor = Color.Black.copy(alpha = .5f)) { Row(Modifier.fillMaxSize().background(p.bg)) {
        if (side) {
            Box(Modifier.width(300.dp).fillMaxHeight()) { ChatList(store, { menus.page("search") }, emptyList()) { } }
            Box(Modifier.width(1.dp).fillMaxHeight().background(p.hair))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(if (narrow) 6.dp else 8.dp), Alignment.CenterVertically) {
                if (!store.guest) IsleButton(Lucide.Side, tr("Диалоги", "Chats", "Чаттар"), ::list) { if (!side && store.chats.orEmpty().any { it.unread && it.id != store.chatId }) Dot() }
                Box(Modifier.weight(1f)) { Column(Modifier.height(48.dp).isle(p, RoundedCornerShape(24.dp)).clickable(!store.guest, role = Role.Button) {
                    val id = store.chatId
                    // A talk that has a name is renamed here; an empty one has only the list to show.
                    if (id == null || store.title.isEmpty()) list() else renaming = store.chats.orEmpty().firstOrNull { it.id == id } ?: AiChatRow(id, store.title, "", 0L, unread = false, live = false)
                }.padding(horizontal = 16.dp), Arrangement.Center) {
                    Text("VVVion", fontSize = if (store.title.isEmpty()) 17.sp else 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (store.title.isNotEmpty()) Text(store.title, color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } }
                if (opened && !side) IsleButton(Icons.Edit, tr("Новый диалог", "New chat", "Жаңа чат"), { store.fresh() })
                if (store.guest) Box(Modifier.height(44.dp).clip(CircleShape).background(p.accent).clickable(role = Role.Button, onClick = ::ask).padding(horizontal = 18.dp), Alignment.Center) { Text(tr("Войти", "Sign in", "Кіру"), color = p.accentFg, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
                if (!store.guest && !LocalRail.current) IsleButton(Lucide.Find, tr("Поиск", "Search", "Іздеу"), { menus.page("search") })
                IsleButton(Lucide.Dots, tr("Ещё", "More", "Тағы"), { more = true })
            }
            Box(Modifier.weight(1f).widthIn(max = 860.dp).fillMaxWidth().align(Alignment.CenterHorizontally)) {
                when {
                    talk -> CompositionLocalProvider(LocalSharer provides sharer) { Turns(store) { if (store.guest) face = true else menus.go("pet") } }
                    store.loading -> Box(Modifier.align(Alignment.Center)) { Spinner() }
                    store.problem != null && store.chatId != null -> Hint(tr("Диалог не загрузился", "The chat did not load", "Чат жүктелмеді"), store.problem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { store.reload() }
                    else -> Welcome(store, menus) { if (store.guest) face = true else menus.go("pet") }
                }
                Box(Modifier.fillMaxWidth().height(14.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(p.bg, p.bg.copy(alpha = 0f)))))
            }
            Box(Modifier.widthIn(max = 860.dp).align(Alignment.CenterHorizontally)) { AiComposer(store, { if (store.guest) ask() else host.askMicrophone { if (it) calling = true } }) { if (store.guest) ask() else if (it == "limits") spending = true else settings = it } }
            dock()
        }
    } }
    if (settings.isNotEmpty() && !store.guest) {
        fun add(uris: List<Uri>) { scope.launch { store.attach(context, uris) } }
        if (settings == "model") ModelSheet(store, { settings = ""; menus.go("shop") }) { settings = "" }
        else AddSheet(store, { host.pickFiles(::add) }, { host.pickPhotos(::add) }, { settings = ""; host.askMicrophone { if (it) calling = true } }) { settings = "" }
    }
    renaming?.let { row -> RenameSheet(store, row) { renaming = null } }
    if (spending) LimitsSheet(store, { spending = false; menus.go("shop") }) { spending = false }
    if (jobs) JobsSheet(store) { jobs = false }
    if (rules) AiSettingsScreen(store, { rules = false; menus.go("pet") }) { rules = false }
    if (face) FaceStage(store.setup, !store.guest) { face = false }
    if (calling) AiCallScreen(store) { calling = false }
    if (store.asking) Sheet(tr("Начать новый диалог?", "Start a new chat?", "Жаңа диалог бастау керек пе?"), { store.asking = false }) {
        Text(tr("Без аккаунта диалог хранится только в этом телефоне. Новый сотрёт текущий, вернуть его не получится.", "Without an account the chat is kept only in this phone. A new one erases it for good.", "Аккаунтсыз диалог тек осы телефонда сақталады. Жаңасы ағымдағысын біржола өшіреді."), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        MainButton(tr("Войти и сохранять диалоги", "Sign in and keep the chats", "Кіріп, диалогтарды сақтау"), Modifier.padding(top = 16.dp).fillMaxWidth()) { store.asking = false; ask() }
        MainButton(tr("Стереть и начать новый", "Erase and start a new one", "Өшіріп, жаңасын бастау"), Modifier.padding(top = 8.dp).fillMaxWidth(), quiet = true) { store.begin() }
    }
    if (more) Sheet(tr("Ещё", "More", "Тағы"), { more = false }) {
        fun then(run: () -> Unit): () -> Unit = { more = false; run() }
        val empty = store.turns.none { it.text.isNotBlank() }
        ActionRow(Icons.Edit, tr("Новый диалог", "New chat", "Жаңа чат"), onClick = then { store.fresh() })
        if (!store.guest) ActionRow(Lucide.Find, tr("Поиск", "Search", "Іздеу"), onClick = then { menus.page("search") })
        if (!empty) {
            ActionRow(Lucide.ShareAll, tr("Поделиться диалогом", "Share the chat", "Диалогпен бөлісу"), onClick = then { giving = ToShare(store.title.ifEmpty { "VVVion" }, talkNote(), sharer?.let { { it.talk() } }, { store.markdown() }) })
            ActionRow(Lucide.Fetch, tr("Скачать Markdown", "Download Markdown", "Markdown жүктеу"), onClick = then { scope.launch {
                val file = File(ChatFiles.folder(context, "export"), "chat.md").apply { writeText(store.markdown()) }
                context.toast(if (ChatFiles.save(context, file, ChatFile("", store.title.ifEmpty { "VVVion" }.take(60) + ".md", "text/markdown", file.length()))) tr("Файл в папке «Загрузки»", "Saved to Downloads", "Файл «Жүктеулер» қалтасында") else tr("Не удалось сохранить", "Could not save", "Сақтау мүмкін болмады"))
            } })
        }
        if (store.guest) { ActionRow(Lucide.Person, tr("Войти или создать аккаунт", "Sign in or sign up", "Кіру немесе тіркелу"), onClick = then { ask() }); return@Sheet }
        ActionRow(Lucide.Robot, tr("Задания агента", "Agent jobs", "Агент тапсырмалары"), onClick = then { jobs = true })
        ActionRow(Lucide.Cog, tr("Настройки ИИ", "AI settings", "ЖИ баптаулары"), onClick = then { rules = true })
    }
}

@Composable
private fun Welcome(store: AiStore, menus: Menus, onFace: () -> Unit) {
    val p = LocalPalette.current
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    Refreshable({ store.renew() }, Modifier.fillMaxSize()) { BoxWithConstraints(Modifier.fillMaxSize()) { val room = maxHeight; val wide = maxWidth >= 600.dp; val turn = if (wide) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start; Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = room).padding(horizontal = 22.dp), Arrangement.Center, if (wide) Alignment.CenterHorizontally else Alignment.Start) {
        AiFace(store.setup.skin, FaceMood.CALM, 84.dp, Modifier.clip(RoundedCornerShape(30.dp)).clickable(role = Role.Button, onClick = onFace).semantics { contentDescription = tr("Ассистент: ", "Assistant: ", "Көмекші: ") + store.setup.title }, alive = true)
        Text(when (hour) { in 5..11 -> tr("Доброе утро", "Good morning", "Қайырлы таң"); in 12..17 -> tr("Добрый день", "Good afternoon", "Қайырлы күн"); in 18..22 -> tr("Добрый вечер", "Good evening", "Қайырлы кеш"); else -> tr("Доброй ночи", "Good night", "Қайырлы түн") }, Modifier.padding(top = 18.dp).semantics { heading() }, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, textAlign = turn)
        Text(if (store.guest) tr("Спрашивайте без аккаунта. Со входом появятся файлы, картинки, история и друзья.", "Ask without an account. Sign in for files, pictures, history and friends.", "Аккаунтсыз сұраңыз. Кірсеңіз, файлдар, суреттер, тарих және достар ашылады.") else tr("Спросите, приложите фото или файл. ИИ сам решит, нужен ли поиск.", "Ask, attach a photo or a file. The AI decides whether it needs to search.", "Сұраңыз, фото не файл тіркеңіз. ЖИ іздеу керек пе, өзі шешеді."), Modifier.padding(top = 6.dp, bottom = 20.dp), color = p.muted, textAlign = turn)
        if (!store.guest) Box(Modifier.padding(bottom = 12.dp)) { Makers(serviceDoors(menus).take(MAKERS)) }
        val ideas = listOf(tr("Собери план на неделю из моих дел", "Make a week plan from my tasks", "Істерімнен апталық жоспар құр"), tr("Найди свежие новости по моей теме", "Find fresh news on my topic", "Тақырыбым бойынша жаңалық тап"), tr("Сделай таблицу расходов в Excel", "Make an Excel table of expenses", "Шығындар кестесін Excel-де жаса"))
        if (wide) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { for (idea in ideas)
            Row(Modifier.weight(1f).fillMaxHeight().heightIn(min = 60.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, p.hair, RoundedCornerShape(20.dp)).clickable(role = Role.Button) { store.draft = "$idea: " }.padding(14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(Icons.Send, 17.dp, p.accentText); Text(idea, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 19.sp) }
        } else for (idea in ideas)
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(15.dp)).clickable(role = Role.Button) { store.draft = "$idea: " }.padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(Icons.Send, 17.dp, p.accentText); Text(idea, Modifier.weight(1f)) }
    } } }
}

/**
 * The list is taller than its place by this much, and the extra part is above, out of sight. While a new line lifts the talk, the list stands lower for a
 * moment; without the extra part an empty strip opened and closed under the header at every line, which looked like a flickering shadow.
 */
private const val LIFT = 320
private fun Modifier.above(extra: androidx.compose.ui.unit.Dp) = layout { part, limits ->
    val more = extra.roundToPx()
    val tall = if (limits.hasBoundedHeight) limits.copy(minHeight = limits.minHeight + more, maxHeight = limits.maxHeight + more) else limits
    val placed = part.measure(tall)
    layout(placed.width, placed.height - more) { placed.place(0, -more) }
}
@Composable
private fun Turns(store: AiStore, onFace: () -> Unit) {
    val p = LocalPalette.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val shown = remember(store.turns) { store.turns.asReversed() }
    LaunchedEffect(shown.firstOrNull()?.id) { list.scrollToItem(0) }
    // A new line of the answer does not push the talk up by a jump: the talk rises after it. Who reads above stays at the same words.
    val lift = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(lift) { while (true) {
        snapshotFlow { lift.floatValue }.first { it != 0f }
        var last = withFrameNanos { it }
        while (lift.floatValue != 0f) {
            val now = withFrameNanos { it }
            val rest = lift.floatValue
            if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 6) lift.floatValue = (rest * kotlin.math.exp(-(now - last) / 85_000_000f)).let { if (it < .6f) 0f else it }
            else { lift.floatValue = 0f; list.dispatchRawDelta(rest) }
            last = now
        }
    } }
    // A short talk stands at the top and grows down: there is nothing to lift.
    val moves = remember { booleanArrayOf(true) }
    LaunchedEffect(Unit) { moves[0] = kotlinx.coroutines.currentCoroutineContext()[androidx.compose.ui.MotionDurationScale]?.scaleFactor != 0f }
    val most = with(androidx.compose.ui.platform.LocalDensity.current) { LIFT.dp.toPx() }
    val grew = remember(list, most) { { by: Int -> androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
        if (list.canScrollForward || list.canScrollBackward) { if (moves[0] || list.firstVisibleItemScrollOffset >= 6) lift.floatValue = (lift.floatValue + by).coerceAtMost(most) }
    } } }
    Refreshable({ store.renew() }, Modifier.fillMaxSize().clipToBounds()) { LazyColumn(Modifier.fillMaxSize().above(LIFT.dp).graphicsLayer { translationY = lift.floatValue }, list, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = LIFT.dp + 16.dp, bottom = 16.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        itemsIndexed(shown, key = { _, turn -> turn.id }) { index, turn -> PullToReply(!turn.live && turn.text.isNotBlank(), { store.quote(turn) }) { if (turn.question) Asked(store, turn) else Answered(store, turn, index == 0, grew, onFace) } }
    } }
    val far by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 900 } }
    if (far) Box(Modifier.fillMaxSize().padding(14.dp), Alignment.BottomEnd) { Box(Modifier.size(46.dp).clip(CircleShape).background(p.elev).border(1.dp, p.line, CircleShape).clickable(role = Role.Button) { scope.launch { list.animateScrollToItem(0) } }.semantics { contentDescription = tr("К последним", "To the latest", "Соңғыларға") }, Alignment.Center) { Glyph(Icons.Down, 20.dp, p.accentText) } }
}

/** A pull to the left answers a message, as between people. */
@Composable
private fun PullToReply(on: Boolean, onReply: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val shift = remember { androidx.compose.animation.core.Animatable(0f) }
    val reply by rememberUpdatedState(onReply)
    Box(if (!on) Modifier else Modifier.pointerInput(Unit) {
        val far = 58.dp.toPx()
        detectHorizontalDragGestures(onDragEnd = { if (shift.value <= -far) reply(); scope.launch { shift.animateTo(0f, Motion.firm()) } }, onDragCancel = { scope.launch { shift.animateTo(0f, Motion.firm()) } }) { change, by ->
            val next = (shift.value + by * .7f).coerceIn(-far * 1.3f, 0f)
            if (next != shift.value) change.consume()
            if (shift.value > -far && next <= -far) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch { shift.snapTo(next) }
        }
    }) {
        if (shift.value < -4f) Box(Modifier.matchParentSize(), Alignment.CenterEnd) { Glyph(Icons.Reply, 22.dp, p.accentText.copy(alpha = (-shift.value / 160f).coerceIn(0f, 1f))) }
        Box(Modifier.graphicsLayer { translationX = shift.value }) { content() }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Asked(store: AiStore, turn: AiTurn) {
    var menu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val wire = LocalWire.current
    val p = LocalPalette.current
    val pictures = LocalPictures.current
    Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
        Column(Modifier.fillMaxWidth(.88f).wrapContentWidth(Alignment.End), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (turn.files.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (file in turn.files) {
                if (file.picture && file.local != null && pictures != null) AsyncImage(remember(file.local) { file.local.let { if (it.startsWith("data:")) decodeData(it) else if (it.startsWith("/api/")) DesktopQrProtocol.ORIGIN + it else File(it) } }, file.name, pictures, Modifier.size(112.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
                else if (isSound(file) && file.local != null) VoiceCard(remember(file) { if (file.local.startsWith("/api/")) file.copy(local = null, url = file.local) else file }, false, null, Modifier.width(290.dp))
                else {
                    // The eye: a document of the question opens right here, from the phone or from the site.
                    val address = file.local.orEmpty()
                    val look: (() -> Unit)? = if (docKind(file.name) == null) null else if (address.startsWith("/api/")) ({ host.look(wire.picture(address), file.name) }) else if (address.startsWith("/") && File(address).isFile) ({ scope.launch { Viewer.open(context, file.name, listOf(file.name to File(address))) } }) else null
                    Row(Modifier.widthIn(max = 250.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(14.dp)).clickable(look != null, role = Role.Button) { look?.invoke() }.padding(start = 12.dp, end = if (look != null) 0.dp else 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(Icons.File, 18.dp, p.accentText); Text(file.name, Modifier.weight(1f, false), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); if (look != null) RoundButton(Icons.Eye, tr("Посмотреть", "View", "Қарау") + ": " + file.name, look, tint = p.accentText) }
                }
            } }
            val hold = Modifier.combinedClickable(null, null, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }, onClick = { })
            val sticker = stickerOnly(turn.text)
            if (sticker != null) StickerArt(stickerAddress(sticker), "", 128.dp, hold)
            else Text(rich(turn.text), Modifier.clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(p.outgoing).border(1.dp, p.edge, RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).then(hold).padding(horizontal = 14.dp, vertical = 10.dp), lineHeight = 23.sp)
            Reactions(store, turn)
        }
    }
    if (menu) TurnMenu(store, turn, false) { menu = false }
}
internal fun decodeData(address: String): ByteArray = try { android.util.Base64.decode(address.substringAfter(','), android.util.Base64.DEFAULT) } catch (_: IllegalArgumentException) { ByteArray(0) }

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Answered(store: AiStore, turn: AiTurn, last: Boolean, onGrow: (Int) -> Unit, onFace: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var smile by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    var picture by remember { mutableStateOf(false) }
    // The answer is felt while it is written, and once more when it is ready.
    val reveal = rememberReveal(turn)
    val writing = turn.live || reveal.writing
    var wrote by remember { mutableStateOf(false) }
    val tall = remember { intArrayOf(0) }
    // It is glad for a moment when the answer is ready.
    var glad by remember { mutableStateOf(false) }
    LaunchedEffect(glad) { if (glad) { kotlinx.coroutines.delay(2_600); glad = false } }
    LaunchedEffect(writing) { if (writing) wrote = true else if (wrote) { wrote = false; if (turn.error == null) { Buzz.done(context); glad = true } else Buzz.fail(context) } }
    Column(Modifier.fillMaxWidth().onSizeChanged { val by = it.height - tall[0]; if (last && tall[0] > 0 && by > 0) onGrow(by); tall[0] = it.height }.then(if (writing) Modifier else Modifier.combinedClickable(null, null, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }, onClick = { })), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val mood = if (turn.error != null) FaceMood.OOPS else if (writing) (if (turn.text.isEmpty()) FaceMood.THINK else FaceMood.TALK) else if (glad) FaceMood.JOY else FaceMood.CALM
            AiFace(store.setup.skin, mood, 34.dp, Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onFace).semantics { contentDescription = store.setup.title + ", " + mood.title }, alive = writing || glad)
            Text(turn.model.ifEmpty { "VVVion AI" }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (turn.steps.isNotEmpty() && turn.taskId == null) StepTrace(turn)
        if (turn.reasoning.isNotBlank()) Thoughts(turn)
        if (turn.live && turn.text.isEmpty() && turn.image == null && turn.taskId == null) { if (turn.voicing) Voicing() else Waiting(turn, store.preparing) }
        val placeholder = turn.taskId != null && turn.text.length < 90
        // A spoken answer is one card: its words are inside, under "Аа".
        val voiced = turn.error == null && turn.made.any(::isSound) && turn.made.size == turn.made.count(::isSound)
        if (turn.text.isNotEmpty() && !placeholder && !voiced) CompositionLocalProvider(LocalTurnId provides turn.id) { AnswerWords(store, turn, reveal, writing, last) }
        if (!writing) {
            // Links of the text to the disk and files that came beside it are the same cards.
            val linked = remember(turn.text, turn.made) { answerFiles(turn.text).filter { (_, url) -> turn.made.none { it.url?.substringBefore('?') == url.substringBefore('?') } }.map { (name, url) -> ChatFile("ai" + url.hashCode().toUInt(), name, "", 0, url = url) } }
            CompositionLocalProvider(LocalTurnId provides turn.id) { MadeFiles(turn.made + linked, if (voiced) plainText(turn.text).trim() else "") }
        }
        if (turn.taskId != null) CompositionLocalProvider(LocalTurnId provides turn.id) { TaskCard(store, turn.taskId, placeholder || turn.text.isEmpty()) }
        turn.image?.let { address ->
            if (pictures != null) AsyncImage(wire.picture(address), tr("Готовая картинка", "The finished picture", "Дайын сурет"), pictures, Modifier.fillMaxWidth().heightIn(max = 460.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Image) { picture = true }, contentScale = ContentScale.FillWidth)
            if (picture) FullPicture(listOf(wire.picture(address)), 0, { host.open(wire.picture(address)) }) { picture = false }
        }
        if (turn.sources.isNotEmpty() || turn.search != null && !writing) SourcesPanel(turn.sources, turn.search)
        turn.error?.let { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.danger.copy(alpha = .1f)).border(1.dp, p.danger.copy(alpha = .3f), RoundedCornerShape(15.dp)).padding(13.dp)) { Text(it, fontSize = 15.sp, lineHeight = 21.sp) } }
        if (turn.stopped && turn.text.isNotEmpty()) Text(tr("Остановлено", "Stopped", "Тоқтатылды"), color = p.muted, fontSize = 13.sp)
        if (turn.error != null && last && !store.running) MainButton(tr("Повторить ответ", "Try again", "Қайталап көру"), quiet = true) { store.again() }
        if (turn.cut && last && !writing && turn.error == null && !turn.stopped) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Ответ обрезан по лимиту длины.", "The reply reached the length limit.", "Жауап ұзындық шегіне жетті."), Modifier.weight(1f), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
            MainButton(tr("Продолжить", "Continue", "Жалғастыру"), quiet = true) { store.goOn() }
        }
        if (!writing) Row(Modifier.offset(x = (-10).dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Lucide.Face, tr("Поставить реакцию", "Add a reaction", "Реакция қою"), { smile = !smile }, on = smile)
            if (turn.text.isNotEmpty()) RoundButton(Icons.Copy, tr("Скопировать", "Copy", "Көшіру"), { copyText(context, plainText(turn.text)) })
            LocalSharer.current?.let { sharer -> if (turn.error == null) RoundButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), { sharer.show(ToShare(plainText(turn.text).take(80).ifEmpty { store.title }, talkNote(), { sharer.talk(turn.id) }, if (turn.text.isEmpty()) null else ({ plainText(turn.text) }))) }) }
            RoundButton(Lucide.Dots, tr("Действия", "Actions", "Әрекеттер"), { menu = true })
            val speaker = LocalSpeaker.current
            if (speaker?.on == turn.id) { if (speaker.loading) Box(Modifier.size(44.dp), Alignment.Center) { Spinner(18.dp) }; RoundButton(Icons.Stop, tr("Остановить озвучку", "Stop reading", "Оқуды тоқтату"), { speaker.stop() }, tint = p.accentText) }
        }
        if (smile) ReactionBar(turn) { store.react(turn, it); smile = false }
        Reactions(store, turn)
    }
    if (menu) TurnMenu(store, turn, last) { menu = false }
}

/** Only this part is composed again while the text is written: the steps, the buttons and the other answers stay as they are. */
@Composable
private fun AnswerWords(store: AiStore, turn: AiTurn, reveal: Reveal, writing: Boolean, last: Boolean) {
    val p = LocalPalette.current
    val parts = if (writing) reveal.parts else rememberParts(turn.text, reveal)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { parts.forEachIndexed { at, part -> when (val piece = part.piece) {
            is AnswerPiece.Words -> Blocks(part.blocks, writing && at == parts.lastIndex, if (writing && at == parts.lastIndex) reveal.edge else 0)
            is AnswerPiece.Sticker -> StickerArt(stickerAddress(piece.code), "", 136.dp)
            is AnswerPiece.Ask -> if (piece.question != null) QuestionCard(piece.question, last && !store.running && !writing) { store.say(it) } else if (writing) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.elev).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Spinner(18.dp); Text(tr("Готовлю вопрос", "Preparing a question", "Сұрақ дайындаудамын"), color = p.muted) }
    } } }
}
/** The parts of an answer that is not being written: kept from the last time, or read beside the screen when it is long. */
@Composable
private fun rememberParts(text: String, reveal: Reveal): List<LivePart> {
    if (reveal.parts.isNotEmpty() && reveal.whole == text) return reveal.parts
    val quick = remember(text) { if (text.length < 3_000 || ReadBlocks.get(text.trim('\n')) != null) readyParts(text) else null }
    if (quick != null) return quick
    val parts by produceState<List<LivePart>>(emptyList(), text) { value = withContext(Dispatchers.Default) { readyParts(text) } }
    return parts
}

internal val LocalSpeaker = staticCompositionLocalOf<Speaker?> { null }
@Composable
private fun ReactionBar(turn: AiTurn, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.isle(p, RoundedCornerShape(28.dp)).padding(4.dp)) { for ((kind, emoji) in REACTIONS) Box(Modifier.size(48.dp).clip(CircleShape).background(if (kind in turn.reactions) p.tint else Color.Transparent).clickable(role = Role.Button) { onPick(kind) }, Alignment.Center) { Text(emoji, fontSize = 22.sp) } }
}
@Composable
private fun Reactions(store: AiStore, turn: AiTurn) {
    val p = LocalPalette.current
    if (turn.reactions.isEmpty() && turn.given == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { for ((kind, emoji) in REACTIONS) {
        val mine = kind in turn.reactions
        if (mine || turn.given == kind) Row(Modifier.heightIn(min = 36.dp).clip(CircleShape).background(if (mine) p.tint else p.elev).border(1.dp, if (mine) p.accent else p.hair, CircleShape).clickable(role = Role.Button) { store.react(turn, kind) }.padding(horizontal = 10.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Text(emoji, fontSize = 14.sp); if (turn.given == kind) Glyph(Icons.Spark, 12.dp, p.accentText) }
    } }
}
/** The same actions as on the site: read aloud, select, copy, reply, answer again, delete. */
@Composable
private fun TurnMenu(store: AiStore, turn: AiTurn, last: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val speaker = LocalSpeaker.current
    var select by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    val words = remember(turn.text) { plainText(turn.text) }
    val sharer = LocalSharer.current
    if (select) { Sheet(tr("Выделить", "Select text", "Мәтінді таңдау"), onClose) {
        SelectionContainer { Text(words, lineHeight = 24.sp) }
        MainButton(tr("Скопировать всё", "Copy everything", "Бәрін көшіру"), Modifier.padding(top = 14.dp).fillMaxWidth()) { copyText(context, words); onClose() }
    }; return }
    Sheet(null, onClose) {
        ReactionBar(turn) { store.react(turn, it); onClose() }
        Spacer(Modifier.height(8.dp))
        if (words.isNotEmpty()) {
            if (!turn.question && speaker != null) ActionRow(Lucide.Waves, if (speaker.on == turn.id) tr("Остановить", "Stop", "Тоқтату") else tr("Озвучить", "Read aloud", "Дауыстап оқу")) { speaker.toggle(turn.id, turn.text); onClose() }
            ActionRow(Lucide.Lines, tr("Выделить", "Select text", "Мәтінді таңдау")) { select = true }
            ActionRow(Icons.Copy, tr("Скопировать", "Copy", "Көшіру")) { copyText(context, words); onClose() }
            ActionRow(Icons.Reply, tr("Ответить", "Reply", "Жауап беру")) { store.quote(turn); onClose() }
            ActionRow(Icons.Share, tr("Поделиться", "Share", "Бөлісу")) { if (sharer == null) ChatFiles.shareText(context, words) else sharer.show(ToShare(words.take(80), talkNote(), { sharer.talk(turn.id) }, { words })); onClose() }
        }
        if (turn.question && !store.running) ActionRow(Icons.Edit, tr("Изменить вопрос", "Edit the question", "Сұрақты өзгерту"), note = tr("Ответ и всё после него заменятся", "The answer and everything after it are replaced", "Жауап пен одан кейінгілері ауысады")) { store.edit(turn); onClose() }
        if (!store.running) ActionRow(Icons.Again, tr("Ответить заново", "Answer again", "Қайта жауап беру"), note = if (last) null else tr("Диалог продолжится с этого места", "The talk goes on from here", "Диалог осы жерден жалғасады")) { store.again(turn); onClose() }
        usageText(turn)?.let { Text(tr("Токены: ", "Tokens: ", "Токендер: ") + it, Modifier.padding(12.dp, 6.dp), color = LocalPalette.current.faint, fontSize = 13.sp) }
        ActionRow(Icons.Trash, if (sure) tr("Нажмите ещё раз, чтобы удалить", "Tap again to delete", "Өшіру үшін тағы басыңыз") else tr("Удалить", "Delete", "Жою"), true) { if (sure) { store.remove(turn); onClose() } else sure = true }
    }
}
/** How the model thought: folded, as on the site. */
@Composable
private fun Thoughts(turn: AiTurn) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { open = !open }.padding(horizontal = 13.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Glyph(Lucide.Brain, 17.dp, p.accentText)
            Text(if (turn.live && turn.text.isEmpty()) tr("Рассуждает", "Reasoning", "Ойлануда") else tr("Ход рассуждения", "How it reasoned", "Ойлау барысы"), Modifier.weight(1f), fontSize = 14.sp)
            Glyph(Icons.ArrowDown, 16.dp, p.muted, Modifier.rotate(if (open) 180f else 0f))
        }
        if (open) Text(turn.reasoning.trim(), Modifier.padding(start = 13.dp, end = 13.dp, bottom = 12.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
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
        Text(if (preparing != null) tr("Отправляю файлы", "Sending the files", "Файлдарды жіберудемін") + " · ${(preparing * 100).toInt()}%" else tr("Думаю", "Thinking", "Ойланудамын") + if (seconds > 2) " · $seconds ${tr("с", "s", "с")}" else "", color = p.muted, fontSize = 15.sp)
    }
}
@Composable
private fun AiComposer(store: AiStore, onCall: () -> Unit, /** "add", "model" or "limits". */ onSheet: (String) -> Unit) {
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
    var stickers by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    val focus = remember { FocusRequester() }
    val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(store.wanted) { if (store.wanted == "type") { store.wanted = ""; delay(260); try { focus.requestFocus() } catch (_: IllegalStateException) { }; keys?.show() } }
    fun dictate() {
        if (listening) {
            listening = false
            val spoken = recorder.finish() ?: return
            reading = true
            scope.launch { try { val words = wire.transcribe(spoken.file, spoken.mime); if (words.isEmpty()) context.toast(tr("Слова не разобрать", "No words could be made out", "Сөздер анықталмады")) else store.draft = listOf(store.draft.trim(), words).filter { it.isNotEmpty() }.joinToString(" ") } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { reading = false; spoken.file.delete() } }
        } else host.askMicrophone { if (it) { voice.stop(); listening = recorder.start(); if (listening) haptic.performHapticFeedback(HapticFeedbackType.LongPress) } }
    }
    LaunchedEffect(listening) { if (listening) { delay(120_000); if (listening) dictate() } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 4.dp)) {
        store.editing?.let { old -> Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Glyph(Icons.Edit, 16.dp, p.accentText)
            Column(Modifier.weight(1f)) { Text(tr("Изменяете вопрос", "Editing the question", "Сұрақты өзгертудесіз"), color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold); Text(plainText(old.text), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            RoundButton(Icons.Close, tr("Не менять", "Cancel", "Болдырмау"), { store.keep() })
        } }
        PickedRow(store.picked, { old, new -> store.picked = store.picked.map { if (it == old) new else it } }) { store.picked = store.picked - it }
        TextLeft(store.draft.length, QUESTION_MAX)
        Column(Modifier.fillMaxWidth().isle(p, RoundedCornerShape(26.dp)).then(if (listening) Modifier.border(1.5.dp, p.danger, RoundedCornerShape(26.dp)) else Modifier).padding(6.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                @Composable fun mode(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, off: () -> Unit) = Row(Modifier.padding(start = 2.dp, top = 2.dp, bottom = 2.dp).height(40.dp).clip(CircleShape).background(p.tint).border(1.dp, p.accent, CircleShape).clickable(role = Role.Button, onClick = off).semantics { contentDescription = text + ". " + tr("Выключить", "Turn off", "Өшіру") }.padding(horizontal = 11.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Glyph(icon, 14.dp, p.fg); Text(text, fontSize = 13.sp, lineHeight = 16.sp); Glyph(Icons.Close, 12.dp, p.muted) }
                if (store.agent) mode(Lucide.Robot, tr("Агент: сделает в фоне", "Agent: works in the background", "Агент: фонда орындайды")) { store.agent = false }
                if (store.format == "image") mode(Lucide.Photo, tr("Картинка", "Image", "Сурет")) { store.format = "" }
                if (store.format == "scenario") mode(Lucide.Clapper, tr("Сценарий", "Script", "Сценарий")) { store.format = "" }
                if (store.web) mode(Lucide.Web, tr("Поиск", "Search", "Іздеу")) { store.web = false }
            }
            Field(store.draft, { store.draft = it.take(200_000) }, if (listening) tr("Говорите…", "Speak…", "Сөйлеңіз…") else if (reading) tr("Разбираю речь…", "Listening back…", "Сөзді танудамын…") else if (store.agent) tr("Опишите задание", "Describe the job", "Тапсырманы сипаттаңыз") else if (store.format == "image") tr("Опишите картинку", "Describe the picture", "Суретті сипаттаңыз") else tr("Напишите сообщение", "Write a message", "Хабарлама жазыңыз"), Modifier.fillMaxWidth().focusRequester(focus).padding(horizontal = 14.dp, vertical = 11.dp), lines = 8)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(p.soft).clickable(role = Role.Button) { onSheet("add") }.semantics { contentDescription = tr("Добавить", "Add", "Қосу") }, Alignment.Center) { Glyph(Icons.Plus, 21.dp, p.fg) }
                RoundButton(Lucide.Face, tr("Стикеры", "Stickers", "Стикерлер"), { stickers = true })
                Row(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClickLabel = tr("Выбрать модель", "Choose a model", "Модельді таңдау")) { onSheet("model") }.padding(horizontal = 8.dp), Arrangement.spacedBy(4.dp, Alignment.End), Alignment.CenterVertically) {
                    Text(if (store.format == "image") store.images.firstOrNull { it.id == store.imageModel }?.name ?: store.modelName else store.modelName, Modifier.weight(1f, false), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Glyph(Lucide.Chevron, 14.dp, p.muted)
                }
                store.limits?.let { LimitButton(it) { onSheet("limits") } }
                if (reading) Box(Modifier.size(44.dp), Alignment.Center) { Spinner(20.dp) } else RoundButton(if (listening) Icons.Stop else Icons.Mic, if (listening) tr("Закончить", "Finish", "Аяқтау") else tr("Надиктовать", "Dictate", "Айтып жазу"), ::dictate, tint = if (listening) p.danger else p.muted)
                Spacer(Modifier.width(4.dp))
                if (store.running || store.writingElsewhere) AccentButton(Icons.Stop, tr("Остановить ответ", "Stop the answer", "Жауапты тоқтату"), { store.stop() })
                else if (store.draft.isBlank() && store.picked.isEmpty() && !listening && !reading) Box(Modifier.size(48.dp).clip(CircleShape).background(p.fg).clickable(role = Role.Button, onClick = onCall).semantics { contentDescription = tr("Звонок", "Call", "Қоңырау") }, Alignment.Center) { Glyph(Lucide.Waves, 20.dp, p.bg) }
                else AccentButton(Icons.Up, tr("Отправить", "Send", "Жіберу"), { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); store.submit() }, enabled = store.draft.isNotBlank() || store.picked.isNotEmpty())
            }
        }
    }
    if (stickers) StickerSheet({ stickers = false }, ai = true) { code, _ -> stickers = false; store.say("[[sticker:$code]]") }
}

private fun chatMenu(store: AiStore, row: AiChatRow, context: android.content.Context, onShare: () -> Unit, onName: () -> Unit) = HoldMenu(row.title, row.preview, { BrandFace(48.dp) }, 3, listOfNotNull(
    Deed(Lucide.Tack, if (row.pinned) tr("Открепить", "Unpin", "Босату") else tr("Закрепить", "Pin", "Бекіту")) { store.pin(row, !row.pinned) },
    if (row.unread) Deed(Icons.Check, tr("Прочитано", "Mark as read", "Оқылды")) { store.unread(row, false) } else Deed(Lucide.Bubble, tr("Непрочитано", "Mark as unread", "Оқылмаған")) { store.unread(row, true) },
    Deed(Icons.Edit, tr("Название", "Rename", "Атауы"), run = onName),
    Deed(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), run = onShare),
    homeDeed(context, row.title, "$SITE/?chat=${row.id}"),
    Deed(Icons.Trash, tr("Удалить диалог", "Delete the chat", "Чатты өшіру"), true, tr("Точно? Нажмите ещё раз", "Sure? Tap again", "Шынымен бе? Тағы басыңыз"), tr("Исчезнет в приложении и на сайте", "It leaves the app and the site", "Қолданбадан да, сайттан да жоғалады")) { store.delete(row) },
))

@Composable
private fun ChatList(store: AiStore, onSearch: () -> Unit, doors: List<ServiceDoor>, onClose: () -> Unit) {
    val p = LocalPalette.current
    var giving by remember { mutableStateOf<AiChatRow?>(null) }
    var query by remember { mutableStateOf("") }
    val context = LocalContext.current
    /** Whose name is being changed, and whose actions are open. */
    var menu by remember { mutableStateOf<AiChatRow?>(null) }
    var acts by remember { mutableStateOf<AiChatRow?>(null) }
    Column(Modifier.fillMaxHeight().padding(top = 12.dp)) {
        Row(Modifier.padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(tr("Диалоги", "Chats", "Чаттар"), Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, fontWeight = FontWeight.Bold); RoundButton(Lucide.Find, tr("Поиск", "Search", "Іздеу"), onSearch) }
        Row(Modifier.padding(horizontal = 12.dp).padding(top = 6.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(p.accent).clickable(role = Role.Button) { store.fresh(); onClose() }, Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Glyph(Icons.Plus, 19.dp, p.accentFg); Text(tr("Новый диалог", "New chat", "Жаңа чат"), color = p.accentFg, fontWeight = FontWeight.SemiBold) }
        if (doors.isNotEmpty()) Row(Modifier.padding(horizontal = 12.dp).padding(top = 10.dp, bottom = 2.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (door in doors) Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button) { onClose(); door.run() }.semantics(mergeDescendants = true) { contentDescription = door.title }.padding(vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(18.dp)).background(p.haze(door.hue.ink(p))), Alignment.Center) { Glyph(door.icon, 24.dp, door.hue.ink(p)) }
            Text(door.title.removeSuffix(" Studio"), Modifier.clearAndSetSemantics { }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } }
        SearchField(query, { query = it }, tr("Найти диалог", "Find a chat", "Чат табу"), Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        val rows = store.chats.orEmpty().filter { query.isBlank() || query.trim().lowercase() in (it.title + " " + it.preview).lowercase() }
        Refreshable({ store.renew() }, Modifier.weight(1f)) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp, 4.dp, 8.dp, 16.dp)) {
            items(rows, key = { it.id }) { row ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(if (row.id == store.chatId) p.tint else Color.Transparent).holds({ chatMenu(store, row, context, { giving = row }) { menu = row } }) { store.open(row.id); onClose() }.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) { if (row.live) CircularProgressIndicator(Modifier.size(12.dp), p.accent, 1.5.dp) else if (row.unread) Box(Modifier.size(8.dp).clip(CircleShape).background(p.accent)); Text(row.title, Modifier.weight(1f), fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); if (row.pinned) Glyph(Lucide.Tack, 13.dp, p.faint); Text(listTime(row.at), color = p.faint, fontSize = 12.sp, lineHeight = 16.sp) }
                        if (row.preview.isNotEmpty()) Text(row.preview, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    RoundButton(Icons.More, tr("Действия", "Actions", "Әрекеттер") + ": " + row.title, { acts = row })
                }
            }
            if (rows.isEmpty()) item { if (store.chats == null && store.problem == null) Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { Spinner() } else Hint(null, store.problem.takeIf { store.chats == null } ?: if (query.isBlank()) tr("Здесь появятся ваши диалоги", "Your chats will appear here", "Чаттарыңыз осы жерде көрінеді") else tr("Ничего не найдено", "Nothing found", "Ештеңе табылмады")) }
        } }
    }
    giving?.let { row -> ShareSheet(remember(row.id) { store.sharing(row) }) { giving = null } }
    acts?.let { row -> HoldSheet(chatMenu(store, row, context, { giving = row }) { menu = row }) { acts = null } }
    menu?.let { row -> RenameSheet(store, row) { menu = null } }
}

/** One form for the name: from the list of the dialogs and from the plate at the top of the talk. */
@Composable
internal fun RenameSheet(store: AiStore, row: AiChatRow, onClose: () -> Unit) {
    val p = LocalPalette.current
    var name by remember(row.id) { mutableStateOf(row.title) }
    val ready = name.isNotBlank() && name.trim() != row.title
    Sheet(tr("Переименовать диалог", "Rename the chat", "Чаттың атын өзгерту"), onClose) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp)).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(name, { name = it.take(80) }, tr("Название", "Name", "Атауы"), Modifier.weight(1f))
            RoundButton(Icons.Check, tr("Сохранить название", "Save the name", "Атауын сақтау"), { store.rename(row, name.trim()); onClose() }, enabled = ready, tint = if (ready) p.accentText else p.faint)
        }
    }
}
