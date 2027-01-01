package space.vvvion.app

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

internal val REACTIONS = listOf("heart" to "❤️", "thumbs" to "👍", "laugh" to "😂", "sparkles" to "✨", "wow" to "😮")

/** An open chat, as in the prototype: glass bars, soft bubbles, file cards with code, voice with text, a digest. */
@Composable
internal fun RoomScreen(people: PeopleStore, store: RoomStore, onBack: () -> Unit) {
    val p = LocalPalette.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val rows = store.messages
    var menu by remember { mutableStateOf<Message?>(null) }
    var about by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf(false) }
    var pack by remember { mutableStateOf<String?>(null) }
    var lit by remember { mutableStateOf<String?>(null) }
    val take = remember { RoundTake() }
    // One row has one key: a list with the same key twice would not open.
    val shown = remember(rows) { rows.orEmpty().distinctBy { it.id }.asReversed() }
    LaunchedEffect(store.target, shown) {
        val id = store.target ?: return@LaunchedEffect
        val at = shown.indexOfFirst { it.id == id }
        if (at >= 0) { store.target = null; list.animateScrollToItem(at, -300); lit = id; delay(1_600); lit = null }
    }
    // A new message brings the reader down only if they are already there, or wrote it.
    LaunchedEffect(shown.firstOrNull()?.id) { if (list.firstVisibleItemIndex <= 2 || shown.firstOrNull()?.mine == true) list.scrollToItem(0) }
    val nearEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 6 } == true } }
    LaunchedEffect(nearEnd, shown.size) { if (nearEnd && shown.isNotEmpty()) store.loadMore() }

    Column(Modifier.fillMaxSize().background(p.bg).drawBehind {
        drawRect(Brush.radialGradient(listOf(p.accent.copy(alpha = .08f), Color.Transparent), Offset(size.width * .78f, size.height * .12f), size.width * .8f))
        drawRect(Brush.radialGradient(listOf(p.ok.copy(alpha = .06f), Color.Transparent), Offset(size.width * .12f, size.height * .88f), size.width * .7f))
    }) {
        Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            if (LocalPanes.current) Unit else IsleButton(Icons.Back, tr("К списку", "Back to chats", "Чаттарға оралу"), onBack)
            Row(Modifier.weight(1f).height(48.dp).isle(p, RoundedCornerShape(24.dp)).clickable(role = Role.Button) { about = true }.padding(start = 4.dp, end = 13.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                if (store.room.saved) SavedBadge(39.dp) else Face(store.room.title, store.room.image, 39.dp, store.room.online, store.room.peerId, live = true)
                Column(Modifier.weight(1f)) {
                    Text(roomTitle(store.room), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(when { store.room.saved -> tr("Видите только вы", "Only you can see it", "Тек сіз көресіз"); store.room.group -> tr("Группа", "Group", "Топ"); store.room.online -> tr("В сети", "Online", "Желіде"); else -> tr("Личный диалог", "Direct message", "Жеке чат") },
                        color = if (store.room.online) p.ok else p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val friend = !store.room.group && !store.room.saved && store.canWrite
            val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= if (LocalPanes.current) 1_000 else 460
            val host = LocalHost.current
            if (friend) IsleButton(Lucide.Phone, tr("Позвонить", "Call", "Қоңырау шалу"), { host.call(store.room, false) })
            if (friend) IsleButton(Lucide.Cam, tr("Видеозвонок", "Video call", "Бейнеқоңырау"), { host.call(store.room, true) })
            if (!friend || wide) IsleButton(Icons.Spark, tr("AI-выжимка диалога", "AI digest of the chat", "Чаттың AI түйіні"), { store.ask("") }, on = true)
            if (!friend || wide) IsleButton(Lucide.Find, tr("Поиск в чате", "Search the chat", "Чаттан іздеу"), { search = true })
            IsleButton(Icons.Panel, tr("О чате и файлы", "Chat info and files", "Чат және файлдар"), { about = true })
        }
        Box(Modifier.weight(1f).fillMaxWidth().softTop()) {
            when {
                rows == null && store.problem != null -> Hint(tr("Переписка не загрузилась", "The chat did not load", "Чат жүктелмеді"), store.problem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.refresh() } }
                rows == null -> Box(Modifier.align(Alignment.Center)) { Spinner() }
                rows.isEmpty() -> Hint(null, if (store.room.saved) tr("Пишите сюда заметки и отправляйте файлы: они откроются на всех ваших устройствах.", "Write notes and send files here: they open on all your devices.", "Мұнда жазба жазып, файл жіберіңіз: олар барлық құрылғыда ашылады.") else tr("Напишите первое сообщение, отправьте стикер или голосовое.", "Send the first message, a sticker or a voice note.", "Алғашқы хабарламаны, стикерді не дауысты жіберіңіз."), Modifier.align(Alignment.Center))
                else -> LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    itemsIndexed(shown, key = { _, row -> row.id }) { index, row ->
                        Column(Modifier.animateItem(androidx.compose.animation.core.tween(180), Motion.firm(), androidx.compose.animation.core.tween(120))) {
                            if (index == shown.lastIndex || dayKey(shown[index + 1].at) != dayKey(row.at)) DayPill(row.at)
                            MessageRow(people, store, row, lit == row.id, { menu = row }, { store.reply = row }) { pack = it }
                        }
                    }
                    if (store.loadingMore) item { Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) { Spinner(20.dp) } }
                }
            }
            val far by remember { derivedStateOf { list.firstVisibleItemIndex > 6 } }
            if (far) Box(Modifier.align(Alignment.BottomEnd).padding(14.dp).size(46.dp).clip(CircleShape).background(p.elev).border(1.dp, p.line, CircleShape).clickable(role = Role.Button) { scope.launch { list.animateScrollToItem(0) } }.semantics { contentDescription = tr("К последним", "To the latest", "Соңғыларға") }, Alignment.Center) { Glyph(Icons.Down, 20.dp, p.accentText) }
            if (take.on) (LocalContext.current as? androidx.lifecycle.LifecycleOwner)?.let { owner -> RoundStage(take, owner) { store.sendFiles("", listOf(it)) } }
            // A heavy file scrolled out of sight still shows how far it is.
            val going = rows?.lastOrNull { it.local && it.sending != null }
            if (going != null && far) SendingStrip(going, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 72.dp, bottom = 14.dp)) { store.discard(going) }
        }
        if (store.canWrite) Composer(people, store, take) else Text(tr("Писать сюда могут только друзья. История остаётся.", "Only friends can write here. The history stays.", "Мұнда тек достар жаза алады. Тарих сақталады."), Modifier.padding(10.dp).fillMaxWidth().isle(p, RoundedCornerShape(22.dp)).padding(15.dp), color = p.muted, fontSize = 14.sp)
    }
    pack?.let { PackSheet(people, it) { pack = null } }
    menu?.let { MessageMenu(people, store, it) { menu = null } }
    store.digest?.let { DigestSheet(store, it) }
    if (search) RoomSearch(store) { search = false }
    if (about) AboutSheet(people, store, onBack, { about = false; search = true }) { about = false }
}

internal fun roomTitle(room: Room) = if (room.saved) tr("Избранное", "Saved", "Таңдаулы") else room.title
@Composable internal fun SavedBadge(size: androidx.compose.ui.unit.Dp) = Badge(Icons.Bookmark, size, listOf(Color(0xFFF6CF7C), Color(0xFFE48A35)), Color(0xFF231300))
@Composable internal fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(LocalPalette.current.hair))

@Composable
private fun DayPill(at: Long) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), Alignment.Center) { Text(dayName(at), Modifier.clip(CircleShape).background(p.elev).border(1.dp, p.hair, CircleShape).padding(horizontal = 13.dp, vertical = 4.dp), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium) }
}
@Composable
private fun SendingStrip(row: Message, modifier: Modifier, onStop: () -> Unit) {
    val p = LocalPalette.current
    val file = row.files.getOrNull(row.sendingFile) ?: return
    Row(modifier.clip(RoundedCornerShape(18.dp)).background(p.elev).border(1.dp, p.edge, RoundedCornerShape(18.dp)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row { Text(file.name, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (row.waiting) tr("Ждёт сеть", "No network", "Желі күтуде") else "${((row.sending ?: 0f) * 100).toInt()}%", color = p.accentText, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(p.soft)) { Box(Modifier.fillMaxWidth((row.sending ?: 0f).coerceIn(.03f, 1f)).fillMaxHeight().clip(CircleShape).background(Brush.horizontalGradient(listOf(p.accent, p.ok)))) }
        }
        RoundButton(Icons.Close, tr("Остановить загрузку", "Stop the upload", "Жүктеуді тоқтату"), onStop)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(people: PeopleStore, store: RoomStore, row: Message, lit: Boolean, onMenu: () -> Unit, onReply: () -> Unit, onPack: (String) -> Unit) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    val limit = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
    val images = row.files.filter { it.picture || it.video }
    val voices = row.files.filter { it.voice && !it.picture && !it.video }
    val others = row.files - images.toSet() - voices.toSet()
    val circle = row.files.singleOrNull()?.takeIf { it.round && row.text.isEmpty() && row.cards.isEmpty() }
    /** Only pictures: no bubble around them, the time stands on the picture. */
    val bare = images.isNotEmpty() && voices.isEmpty() && others.isEmpty() && row.text.isEmpty() && row.quote == null && row.cards.isEmpty() && row.problem == null && (row.mine || !store.room.group)
    val shape = if (row.mine) RoundedCornerShape(19.dp, 19.dp, 6.dp, 19.dp) else RoundedCornerShape(19.dp, 19.dp, 19.dp, 6.dp)
    Row(Modifier.fillMaxWidth().offset { IntOffset(shift.value.roundToInt(), 0) }.then(if (row.local || !store.canWrite) Modifier else Modifier.pointerInput(row.id) {
        detectHorizontalDragGestures(onDragEnd = { if (shift.value <= -limit * .8f) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onReply() }; scope.launch { shift.animateTo(0f) } }, onDragCancel = { scope.launch { shift.animateTo(0f) } }) { change, dx ->
            if (shift.value + dx < 0) { change.consume(); scope.launch { shift.snapTo((shift.value + dx).coerceIn(-limit, 0f)) } }
        }
    }), if (row.mine) Arrangement.End else Arrangement.Start, Alignment.Bottom) {
        if (!row.mine && store.room.group) { Face(row.name, row.image, 30.dp, id = row.userId); Spacer(Modifier.width(7.dp)) }
        Column(Modifier.fillMaxWidth(if (voices.isNotEmpty() || others.isNotEmpty()) .92f else .86f), horizontalAlignment = if (row.mine) Alignment.End else Alignment.Start) {
            val hold = Modifier.combinedClickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onLongClickLabel = tr("Действия", "Actions", "Әрекеттер"), onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onMenu() }, onClick = { if (row.problem != null) store.retry(row) else row.sticker?.let { Regex("/api/sticker/([0-9a-f]{24})$").find(it) }?.let { onPack("u-" + it.groupValues[1]) } })
            if (row.sticker != null) Column(hold, horizontalAlignment = Alignment.End) {
                StickerArt(row.sticker, row.stickerLabel, 136.dp)
                Meta(store, row)
            } else if (circle != null) Column(Modifier.then(if (lit) Modifier.border(2.dp, p.accent, RoundedCornerShape(18.dp)) else Modifier), horizontalAlignment = if (row.mine) Alignment.End else Alignment.Start) {
                if (!row.mine && store.room.group) Text(row.name, Modifier.padding(bottom = 4.dp), color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
                row.quote?.let { quote -> Text(quote.name + ": " + quote.text.ifEmpty { tr("Вложение", "Attachment", "Тіркеме") }, Modifier.padding(bottom = 6.dp).widthIn(max = 240.dp).clip(RoundedCornerShape(12.dp)).background(p.elev).clickable { store.jump(quote.id) }.padding(horizontal = 12.dp, vertical = 7.dp), color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                RoundNote(store, circle, row, { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onMenu() }) { if (row.problem == null) Meta(store, row) }
                if (row.problem != null) Meta(store, row)
            } else if (bare) Box(Modifier.then(if (lit) Modifier.border(2.dp, p.accent, RoundedCornerShape(18.dp)) else Modifier).then(hold)) { Shots(store, row, images, true) { Meta(store, row, Modifier.padding(bottom = 2.dp), Color.White) } }
            else Column(Modifier.clip(shape).then(if (row.mine) Modifier.background(p.outgoing) else Modifier.background(p.incoming)).border(if (lit) 2.dp else 1.dp, if (lit) p.accent else if (row.mine) p.edge else p.hair, shape).then(hold)
                .padding(if (images.isNotEmpty()) PaddingValues(5.dp) else PaddingValues(start = 13.dp, end = 13.dp, top = 9.dp, bottom = 7.dp))
                // Answers of a model, maps and cards measure themselves by the width they get: a bubble around them must not ask how wide they would like to be.
                .then(if (voices.isNotEmpty() || others.isNotEmpty() || row.ai) Modifier.fillMaxWidth() else if (row.cards.isNotEmpty()) Modifier.width(286.dp) else if (images.isNotEmpty()) Modifier.widthIn(max = 290.dp) else Modifier.width(IntrinsicSize.Max).widthIn(min = 64.dp))) {
                val inner = Modifier.padding(horizontal = if (images.isNotEmpty()) 7.dp else 0.dp)
                if (!row.mine && store.room.group) Text(row.name, inner.padding(bottom = 2.dp), color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
                row.quote?.let { quote -> Row(inner.padding(bottom = 6.dp).fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(9.dp)).background(p.well).clickable { store.jump(quote.id) }) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(p.accent))
                    Column(Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) { Text(quote.name, color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1); Text(quote.text.ifEmpty { tr("Вложение", "Attachment", "Тіркеме") }, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                } }
                if (row.ai) Row(inner.padding(bottom = 6.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(p.accent.copy(alpha = .2f), p.ok.copy(alpha = .2f)))).border(1.dp, p.edge, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Glyph(Icons.Spark, 13.dp, p.accentText); Text("VVVion AI", color = p.accentText, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold) }
                if (images.isNotEmpty()) Shots(store, row, images, false) { }
                voices.forEach { VoiceNote(store, it, row) }
                if (row.text.isNotEmpty()) Box(inner.padding(top = if (images.isNotEmpty()) 6.dp else if (voices.isNotEmpty()) 8.dp else 0.dp)) { if (row.ai) Markdown(row.text, false) else Text(rich(row.text, chips = true), lineHeight = 22.sp) }
                if (!row.ai) links(row.text).firstOrNull()?.let { LinkCard(it) }
                row.cards.forEach { PlaceView(people, row, it) }
                others.forEachIndexed { index, file -> if (index > 0) Spacer(Modifier.height(12.dp)); if (file.music) MusicCard(store, file, row) else FileCard(store, file, row) }
                Meta(store, row, inner.align(Alignment.End))
            }
            if (row.likes > 0 || row.reactions.isNotEmpty()) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(5.dp)) {
                for ((kind, emoji) in REACTIONS) {
                    val count = if (kind == "heart") row.likes else row.reactions.firstOrNull { it.kind == kind }?.count ?: 0
                    val mine = if (kind == "heart") row.liked else row.reactions.any { it.kind == kind && it.mine }
                    if (count > 0) Row(Modifier.heightIn(min = 36.dp).clip(CircleShape).background(if (mine) p.tint else p.elev).border(1.dp, if (mine) p.accent else p.hair, CircleShape).clickable(store.canWrite, role = Role.Button) { store.react(row, kind) }.padding(horizontal = 9.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Text(emoji, fontSize = 13.sp); Text("$count", fontSize = 12.sp, color = p.muted) }
                }
            }
        }
    }
}

@Composable
private fun Meta(store: RoomStore, row: Message, modifier: Modifier = Modifier, ink: Color? = null) {
    val p = LocalPalette.current
    val faint = ink ?: p.muted
    Row(modifier.padding(top = 3.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        if (row.problem != null) { Text(tr("Не отправлено. Нажмите, чтобы повторить", "Not sent. Tap to try again", "Жіберілмеді. Қайталау үшін басыңыз"), color = p.danger, fontSize = 12.sp, lineHeight = 16.sp); return@Row }
        if (row.waiting && row.sending == null) Text(tr("ждёт сеть", "no network", "желі күтуде"), color = faint, fontSize = 12.sp, lineHeight = 14.sp)
        if (row.edited) Text(tr("изменено", "edited", "өңделген"), color = faint, fontSize = 12.sp, lineHeight = 14.sp)
        Text(clock(row.at), color = faint, fontSize = 12.sp, lineHeight = 14.sp)
        if (row.mine && !store.room.saved) {
            if (row.local) CircularProgressIndicator(Modifier.size(10.dp), faint, 1.4.dp)
            else androidx.compose.foundation.Canvas(Modifier.size(16.dp, 11.dp).semantics { contentDescription = if (row.read) tr("Прочитано", "Read", "Оқылды") else tr("Отправлено", "Sent", "Жіберілді") }) {
                val unit = size.width / 16f
                val tint = ink ?: if (row.read) p.ok else p.muted
                fun line(a: Offset, b: Offset) = drawLine(tint, a * unit, b * unit, 1.5f * unit, androidx.compose.ui.graphics.StrokeCap.Round)
                line(Offset(1.2f, 5.6f), Offset(3.4f, 7.9f)); line(Offset(3.4f, 7.9f), Offset(8.2f, 2.4f))
                if (row.read) { line(Offset(5.8f, 6.4f), Offset(7.3f, 7.9f)); line(Offset(7.3f, 7.9f), Offset(12.1f, 2.4f)) }
            }
        }
    }
}

/** A file: its type, size, first lines and what can be done with it. */
@Composable
internal fun FileCard(store: RoomStore, file: ChatFile, row: Message) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val local = file.local != null
    val sending = if (row.local && row.sending != null) if (row.files.indexOf(file) == row.sendingFile) row.sending else if (row.files.indexOf(file) > row.sendingFile) 0f else null else null
    var progress by remember { mutableStateOf<Float?>(null) }
    var text by remember { mutableStateOf<File?>(null) }
    val head by produceState<String?>(null, file.id) { if (file.readable && !local) value = store.head(file) }
    fun fetch(then: suspend (File) -> Unit) { if (progress == null) store.scope.launch { progress = 0f; try { then(ChatFiles.get(context, wire, file) { progress = it }) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { progress = null } } }
    fun open() = fetch { ready ->
        when {
            // A page comes with what was sent beside it: its styles, scripts and pictures.
            Viewer.can(file.name) -> Viewer.open(context, file.name, listOf(file.name to ready) + if (docKind(file.name) != DocKind.SITE) emptyList() else row.files.filter { it.id != file.id && it.size < 8_000_000 }.mapNotNull { near -> try { near.name to ChatFiles.get(context, wire, near) } catch (_: WireError) { null } })
            file.readable -> text = ready
            else -> ChatFiles.hand(context, ready, file, false)
        }
    }
    val tone = when (file.extension.lowercase()) { "pdf" -> p.danger; "xlsx", "xls", "csv", "zip", "rar", "7z", "apk" -> p.ok; else -> p.accentText }
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Column(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(tone.copy(alpha = .15f)).border(1.dp, tone.copy(alpha = .32f), RoundedCornerShape(14.dp)), Arrangement.Center, Alignment.CenterHorizontally) {
                Glyph(if (file.readable && file.extension.lowercase() !in setOf("txt", "md")) Icons.Code else Icons.File, 17.dp, tone)
                if (file.extension.isNotEmpty()) Text(file.extension.uppercase(), color = tone, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).clickable(sending == null, role = Role.Button, onClickLabel = tr("Открыть", "Open", "Ашу")) { open() }.padding(vertical = 3.dp)) {
                Text(file.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(if (sending != null) if (row.waiting) tr("Ждёт сеть", "No network", "Желі күтуде") else "${(sending * 100).toInt()}% · ${sizeText(file.size)}" else listOf(sizeText(file.size), file.extension.uppercase()).filter { it.isNotEmpty() }.joinToString(" · "), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace)
            }
            if (sending == null && docKind(file.name) != null) Box(Modifier.size(44.dp).clip(CircleShape).background(p.tint).clickable(role = Role.Button) { open() }.semantics { contentDescription = tr("Посмотреть", "View", "Қарау") + ": " + file.name }, Alignment.Center) { Glyph(Icons.Eye, 20.dp, p.accentText) }
            if (sending != null) Ring(sending, row.waiting) { store.discard(row) }
            else Box(Modifier.size(44.dp).clip(CircleShape).background(p.soft).clickable(role = Role.Button) { fetch { ChatFiles.save(context, it, file); context.toast(tr("Файл в папке «Загрузки»", "Saved to Downloads", "Файл «Жүктеулер» қалтасында")) } }.semantics { contentDescription = tr("Скачать", "Download", "Жүктеу") + ": " + file.name }, Alignment.Center) {
                progress?.let { if (it > 0f) CircularProgressIndicator({ it }, Modifier.fillMaxSize(), p.accent, 2.dp, p.hair) else CircularProgressIndicator(Modifier.fillMaxSize(), p.accent, 2.dp) }
                Glyph(Icons.Save, 19.dp, p.accentText)
            }
        }
        head?.let { lines ->
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(p.well).border(1.dp, p.hair, RoundedCornerShape(13.dp))) { CodeText(lines, Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) }
            Row { Tap(tr("Копировать", "Copy", "Көшіру"), p.accentText) { fetch { copyText(context, it.readText()) } }; Tap(tr("Открыть", "Open", "Ашу"), p.muted) { open() } }
        }
    }
    text?.let { TextFileSheet(file.name, it, { store.scope.launch { save(context, wire, file) } }) { text = null } }
}
@Composable
private fun Tap(text: String, tint: Color, onClick: () -> Unit) = Text(text, Modifier.clip(RoundedCornerShape(9.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 11.dp), color = tint, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun VoiceNote(store: RoomStore, file: ChatFile, row: Message) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val voice = LocalVoice.current
    val scope = rememberCoroutineScope()
    var ready by remember(file.id) { mutableStateOf<File?>(null) }
    var busy by remember(file.id) { mutableStateOf(false) }
    var wave by remember(file.id) { mutableStateOf<Pair<FloatArray, Float>?>(null) }
    var words by remember(file.id) { mutableStateOf<String?>(null) }
    var openText by remember(file.id) { mutableStateOf(false) }
    // Short recordings show their real shape at once.
    LaunchedEffect(file.id) { if (file.size < 1_500_000) try { ready = ChatFiles.get(context, wire, file).also { wave = readWave(it) } } catch (_: WireError) { } }
    val on = voice.playing == file.id
    val total = if (on && voice.total > 0) voice.total else wave?.second ?: 0f
    fun play(from: Float = 0f) = scope.launch {
        val here = ready ?: run { busy = true; try { ChatFiles.get(context, wire, file).also { ready = it } } catch (error: WireError) { context.toast(error.message.orEmpty()); null } finally { busy = false } } ?: return@launch
        voice.toggle(file.id, here, from)
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(p.accent).clickable(!row.local || file.local != null, role = Role.Button) { play() }.semantics { contentDescription = if (on && !voice.paused) tr("Пауза", "Pause", "Кідірту") else tr("Слушать голосовое", "Play the voice message", "Дауысты тыңдау") }, Alignment.Center) {
                if (busy) Spinner(22.dp, p.accentFg) else Glyph(if (on && !voice.paused) Icons.Pause else Icons.Play, 22.dp, p.accentFg)
            }
            Column(Modifier.weight(1f)) {
                Wave(wave?.first, if (on && total > 0) voice.at / total else 0f, Modifier.fillMaxWidth().height(30.dp), tr("Перемотка", "Seek", "Айналдыру")) { part -> if (on) voice.seek(file.id, part * total) else if (total > 0) play(part * total) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (total > 0) "${duration(if (on) voice.at.toInt() else 0)} / ${duration(total.roundToInt())}" else sizeText(file.size), Modifier.weight(1f), color = p.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Chip(if (voice.speed == 1.5f) "1.5×" else "${voice.speed.toInt()}×", tr("Скорость", "Speed", "Жылдамдық")) { voice.nextSpeed() }
                    if (!row.local) Chip("Аа", tr("Показать текст", "Show the text", "Мәтінді көрсету")) {
                        openText = !openText
                        if (openText && words == null) scope.launch { words = try { store.transcript(file) } catch (error: WireError) { openText = false; context.toast(error.message.orEmpty()); null } }
                    }
                }
            }
        }
        if (openText) Column(Modifier.padding(top = 9.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(p.well).border(1.dp, p.edge, RoundedCornerShape(13.dp)).padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(tr("AI-расшифровка", "AI transcript", "AI мәтіні"), color = p.accentText, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(words ?: tr("Расшифровываю…", "Transcribing…", "Мәтінге айналдырылуда…"), fontSize = 15.sp, lineHeight = 21.sp)
        }
    }
}
@Composable
private fun Chip(text: String, label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "$label: $text" }, Alignment.Center) { Text(text, Modifier.clip(RoundedCornerShape(8.dp)).background(p.tint).padding(horizontal = 9.dp, vertical = 4.dp), color = p.accentText, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold) }
}

private data class LinkInfo(val title: String, val note: String, val image: String?)
private val linkCache = HashMap<String, LinkInfo?>()
@Composable
private fun LinkCard(url: String) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    val info by produceState(linkCache[url], url) {
        if (!url.startsWith("https://") || linkCache.containsKey(url)) return@produceState
        value = try { wire.get("/circle/link?url=${escape(url)}").let { row -> row.text("title")?.let { LinkInfo(it, row.optString("description"), row.text("image")) } } } catch (_: WireError) { null }
        linkCache[url] = value
    }
    val card = info ?: return
    Row(Modifier.padding(top = 8.dp).fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp)).background(p.well).border(1.dp, p.hair, RoundedCornerShape(14.dp)).clickable(role = Role.Button) { host.open(url) }) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(p.accent))
        Column(Modifier.weight(1f).padding(horizontal = 11.dp, vertical = 9.dp)) {
            Text(Uri.parse(url).host.orEmpty().removePrefix("www."), color = p.accentText, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(card.title, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (card.note.isNotEmpty()) Text(card.note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (card.image != null && pictures != null) AsyncImage(wire.picture("/api/mobile/v1/circle/link?image=${escape(card.image)}"), null, pictures, Modifier.padding(9.dp).size(60.dp).clip(RoundedCornerShape(11.dp)), contentScale = ContentScale.Crop)
    }
}
@Composable
private fun PlaceView(people: PeopleStore, row: Message, card: PlaceCard) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    var meet by remember { mutableStateOf(false) }
    val plate = Modifier.padding(top = 7.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.well)
    when (card.kind) {
        "geo" -> Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(168.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = tr("Открыть карту", "Open the map", "Картаны ашу")) { openMap(context, card.lat, card.lon) }) { MapView(remember(card.id) { MapSpot(card.lat, card.lon, 15.4f) }, false, Modifier.fillMaxSize()) }
        "pay" -> Row(plate.clickable(role = Role.Button) { host.open("https://vvvion.space" + card.path) }.padding(13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(p.tint), Alignment.Center) { CoinText("$COIN", fontSize = 25.sp) }
            Column(Modifier.weight(1f)) {
                Text(grouped(card.title.toLongOrNull() ?: 0), fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
                Text(if (row.mine) tr("Вы перевели вубли", "You sent vubles", "Сіз вубль аудардыңыз") else tr("Вам перевели вубли", "Vubles for you", "Сізге вубль аударылды"), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
                if (card.note.isNotEmpty()) Text(card.note, Modifier.padding(top = 3.dp), fontSize = 15.sp, lineHeight = 20.sp)
            }
        }
        "person" -> Row(plate.clickable(role = Role.Button) { meet = true }.padding(11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Face(card.title, card.image, 46.dp, id = card.id)
            Column(Modifier.weight(1f)) { Text(card.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(card.note.ifEmpty { tr("Контакт", "Contact", "Контакт") }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1) }
        }
        else -> Row(plate.clickable(role = Role.Button) { host.open("https://vvvion.space" + card.path) }.padding(11.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            Glyph(when (card.kind) { "book" -> Icons.Bookmark; "post" -> Icons.News; "video" -> Icons.Play; else -> Icons.File }, 22.dp, p.accentText)
            Column { Text(card.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = if (card.kind == "post") 4 else 2, overflow = TextOverflow.Ellipsis); if (card.note.isNotEmpty()) Text(card.note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1) }
        }
    }
    if (meet) Sheet(null, { meet = false }) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Face(card.title, card.image, 92.dp, id = card.id)
            Text(card.title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
            if (card.note.isNotEmpty()) Text(card.note, color = p.muted)
            val friend = people.friends.any { it.id == card.id }
            when {
                card.id == people.me?.id -> Text(tr("Это вы", "This is you", "Бұл сіз"), Modifier.padding(top = 6.dp), color = p.muted)
                friend -> MainButton(tr("Написать", "Write", "Жазу"), Modifier.fillMaxWidth().padding(top = 8.dp)) { meet = false; people.openWith(Person(card.id, card.title, card.image, "friend")) }
                else -> MainButton(tr("Добавить в друзья", "Add to friends", "Досқа қосу"), Modifier.fillMaxWidth().padding(top = 8.dp)) { people.act("action" to "friend", "personId" to card.id) { context.toast(tr("Заявка отправлена", "The request is sent", "Өтінім жіберілді")) }; meet = false }
            }
        }
    }
}

// ---------- writing ----------

/** The last choice between a voice and a video stays for the next time. */
private object RecordMode {
    fun film(context: android.content.Context) = context.getSharedPreferences("app", android.content.Context.MODE_PRIVATE).getBoolean("recordVideo", false)
    fun set(context: android.content.Context, film: Boolean) = context.getSharedPreferences("app", android.content.Context.MODE_PRIVATE).edit().putBoolean("recordVideo", film).apply()
}

@Composable
private fun Composer(people: PeopleStore, store: RoomStore, take: RoundTake) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var plus by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf<List<Picked>?>(null) }
    var timing by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    // Asked again when a message of one's own appears: it may be the one that has just gone by itself.
    LaunchedEffect(store.messages?.lastOrNull { it.mine && !it.local }?.id) { store.readLater() }
    var stickers by remember { mutableStateOf(false) }
    /** What the button at the end records: a voice or a round video. A tap changes it, a hold records. */
    var filmMode by remember { mutableStateOf(RecordMode.film(context)) }
    var locked by remember { mutableStateOf(false) }
    var pull by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    val voice = LocalVoice.current
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    fun finish(send: Boolean) { locked = false; if (!recording) return; recording = false; if (send) recorder.finish()?.let { store.sendFiles("", listOf(it)) } ?: context.toast(tr("Удерживайте, чтобы записать", "Hold to record", "Жазу үшін басып тұрыңыз")) else recorder.cancel() }
    LaunchedEffect(recording) { seconds = 0; while (recording) { delay(250); seconds = recorder.seconds; if (seconds >= 300) finish(true) } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 4.dp, bottom = 10.dp)) {
        val about = store.editing ?: store.reply
        if (about != null) Row(Modifier.padding(horizontal = 6.dp).padding(bottom = 7.dp).fillMaxWidth().height(IntrinsicSize.Min).isle(p, RoundedCornerShape(18.dp)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(p.accent))
            Column(Modifier.weight(1f).padding(horizontal = 11.dp, vertical = 6.dp)) { Text(if (store.editing != null) tr("Изменить сообщение", "Edit the message", "Хабарламаны өзгерту") else tr("Ответ", "Reply", "Жауап") + ": " + about.name.ifEmpty { tr("Вы", "You", "Сіз") }, color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold); Text(about.text.ifEmpty { tr("Вложение", "Attachment", "Тіркеме") }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            RoundButton(Icons.Close, tr("Отменить", "Cancel", "Бас тарту"), { if (store.editing != null) store.keep() else store.reply = null })
        }
        LaterBar(store.later, Modifier.padding(bottom = 7.dp)) { waiting = true }
        // Files wait for the next message while an old one is being changed.
        if (store.editing == null) PickedRow(store.picked, { old, new -> store.picked = store.picked.map { if (it == old) new else it } }) { store.picked = store.picked - it }
        TextLeft(store.draft.length, TEXT_MAX)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val filming = take.on
            if (recording || filming) {
                val free = if (filming) take.locked else locked
                val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "recording").animateFloat(1f, .25f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween<Float>(620, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "dot")
                if (free) IsleButton(Icons.Trash, tr("Удалить запись", "Discard the recording", "Жазбаны жою"), { if (filming) take.cancel() else finish(false) })
                Row(Modifier.weight(1f).height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).graphicsLayer { alpha = pulse }.clip(CircleShape).background(p.danger))
                    Text(duration(if (filming) take.seconds.toInt() else seconds), fontFamily = FontFamily.Monospace)
                    // The words follow the finger and fade: it is clear how far is left to the bin.
                    Text(if (free) tr("Идёт запись", "Recording", "Жазылып жатыр") else tr("Влево: отмена, вверх: без рук", "Left: cancel, up: hands free", "Солға: бас тарту, жоғары: қолсыз"),
                        Modifier.weight(1f).graphicsLayer { if (!free) { translationX = pull.x.coerceAtMost(0f) * .5f; alpha = (1f + pull.x / 90.dp.toPx()).coerceIn(.15f, 1f) } }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (filming && take.both && take.filming) IsleButton(Icons.Turn, tr("Другая камера", "The other camera", "Басқа камера"), { take.front = !take.front })
            } else {
                if (store.editing == null) IsleButton(Lucide.Clip, tr("Добавить", "Add", "Қосу"), { plus = true })
                Row(Modifier.weight(1f).heightIn(min = 48.dp).isle(p, RoundedCornerShape(24.dp)).padding(start = 16.dp), verticalAlignment = Alignment.Bottom) {
                    Field(store.draft, { store.draft = it.take(100_000) }, tr("Сообщение", "Message", "Хабарлама"), Modifier.weight(1f).padding(vertical = 12.dp), lines = 6)
                    RoundButton(Lucide.Face, tr("Стикеры", "Stickers", "Стикерлер"), { stickers = true })
                }
            }
            if (!recording && (store.editing != null || store.draft.isNotBlank() || store.picked.isNotEmpty())) SendButton(if (store.editing != null) Icons.Check else Icons.Send, tr("Отправить", "Send", "Жіберу"), if (store.editing != null || aiCommand(store.draft.trim()) != null) null else ({ haptic.performHapticFeedback(HapticFeedbackType.LongPress); timing = true })) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); store.submit() }
            else if (if (filming) take.locked else recording && locked) AccentButton(Icons.Send, tr("Отправить", "Send", "Жіберу"), { if (filming) take.finish { store.sendFiles("", listOf(it)) } else finish(true) })
            else {
                val busy = recording || filming
                val size by androidx.compose.animation.core.animateFloatAsState(if (busy) 1.42f else 1f, Motion.lively(), label = "hold")
                val tint by androidx.compose.animation.animateColorAsState(if (busy) p.danger else p.accent, label = "hold colour")
                fun release() { if (take.on) { if (!take.finish { store.sendFiles("", listOf(it)) }) context.toast(tr("Удерживайте, чтобы снять видео", "Hold to film a video", "Бейне түсіру үшін басып тұрыңыз")) } else finish(true) }
                // The place that feels the finger stands still; only the circle inside it grows and moves.
                Box(Modifier.size(48.dp)
                    .semantics {
                        contentDescription = if (filmMode) tr("Видеосообщение. Удерживайте для записи, нажмите для голосового", "Video message. Hold to record, tap for voice", "Бейнехабар. Жазу үшін басып тұрыңыз, дауысқа ауысу үшін басыңыз") else tr("Голосовое. Удерживайте для записи, нажмите для видео", "Voice message. Hold to record, tap for video", "Дауыстық. Жазу үшін басып тұрыңыз, бейнеге ауысу үшін басыңыз")
                        onClick { filmMode = !filmMode; RecordMode.set(context, filmMode); true }
                    }.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        pull = androidx.compose.ui.geometry.Offset.Zero
                        val tapped = withTimeoutOrNull(230) { while (true) { val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; change.consume(); if (!change.pressed) break }; true } ?: false
                        if (tapped) { filmMode = !filmMode; RecordMode.set(context, filmMode); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); return@awaitEachGesture }
                        var held = true
                        val film = filmMode
                        if (film) host.askCamera { allowed -> if (allowed && held) { voice.stop(); haptic.performHapticFeedback(HapticFeedbackType.LongPress); take.start() } }
                        else host.askMicrophone { allowed -> if (allowed && held) { voice.stop(); if (recorder.start()) { recording = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress) } else context.toast(tr("Микрофон занят", "The microphone is busy", "Микрофон бос емес")) } }
                        var over = false
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!over) {
                                val moved = change.position - down.position
                                pull = androidx.compose.ui.geometry.Offset(moved.x.coerceIn(-140.dp.toPx(), 0f), moved.y.coerceIn(-90.dp.toPx(), 0f))
                                if (moved.x < -90.dp.toPx()) { over = true; if (film) take.cancel() else finish(false); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                else if (moved.y < -70.dp.toPx() && (take.on || recording)) { over = true; if (film) take.locked = true else locked = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                            }
                            if (!change.pressed) break
                        }
                        held = false
                        pull = androidx.compose.ui.geometry.Offset.Zero
                        if (!over) release()
                    }
                }, Alignment.Center) { Box(Modifier.size(48.dp).graphicsLayer { scaleX = size; scaleY = size; if (busy) { translationX = pull.x * .5f; translationY = pull.y * .5f } }.clip(CircleShape).background(tint), Alignment.Center) { MorphGlyph(if (filmMode) Icons.Circle else Icons.Mic, 21.dp, if (busy) p.onDanger else p.accentFg) } }
            }
        }
    }
    if (plus) AttachPanel(people, store, onClose = { plus = false }, onAsk = { plus = false; store.draft = "/ai " }) { files -> plus = false; stage = files }
    stage?.let { files -> SendStage(files, store.draft, { store.draft = it }, { for (file in files) file.file.delete(); stage = null }, { ready, at, tell -> store.sendLater(store.draft.trim(), ready, at, tell).also { if (it) store.draft = "" } }) { ready -> stage = null; val words = store.draft.trim(); store.draft = ""; store.sendFiles(words, ready) } }
    if (timing) TimeSheet(tr("Отправить позже", "Send later", "Кейін жіберу"), tr("Отправить", "Send", "Жіберу:"), null, { timing = false }) { at -> store.sendLater(store.draft.trim(), store.picked, at).also { if (it) { store.draft = ""; store.picked = emptyList() } } }
    if (waiting) LaterSheet(tr("Отложенные", "Scheduled", "Кейінге қалдырылған"), tr("Отправить сейчас", "Send now", "Қазір жіберу"), store.later, { waiting = false }, { id, text -> store.changeLater(id, "text", text = text) }) { id, what, at -> store.changeLater(id, what, at) }
    if (stickers) StickerSheet({ stickers = false }) { code, address -> stickers = false; store.sendSticker(code, address) }
}

// ---------- sheets of a chat ----------

@Composable
private fun MessageMenu(people: PeopleStore, store: RoomStore, row: Message, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var forward by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    Sheet(if (forward) tr("Куда переслать", "Forward to", "Қайда жіберу") else null, onClose) {
        if (forward) { for (room in store.others) ActionRow(if (room.saved) Icons.Bookmark else Icons.Chat, roomTitle(room)) { store.forward(row, room); onClose() }; return@Sheet }
        if (row.local) {
            if (row.problem != null) { Text(row.problem, Modifier.padding(12.dp), color = p.muted); ActionRow(Icons.Again, tr("Повторить", "Try again", "Қайталау")) { store.retry(row); onClose() } }
            ActionRow(Icons.Trash, tr("Не отправлять", "Do not send", "Жібермеу"), true) { store.discard(row); onClose() }
            return@Sheet
        }
        if (store.canWrite) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.SpaceBetween) { for ((kind, emoji) in REACTIONS) {
            val on = if (kind == "heart") row.liked else row.reactions.any { it.kind == kind && it.mine }
            Box(Modifier.size(52.dp).clip(CircleShape).background(if (on) p.tint else p.soft).clickable(role = Role.Button) { store.react(row, kind); onClose() }, Alignment.Center) { Text(emoji, fontSize = 24.sp) }
        } }
        if (store.canWrite) ActionRow(Icons.Reply, tr("Ответить", "Reply", "Жауап беру")) { store.reply = row; onClose() }
        if (row.text.isNotEmpty()) {
            ActionRow(Icons.Copy, tr("Копировать текст", "Copy the text", "Мәтінді көшіру")) { copyText(context, row.text); onClose() }
            if (store.others.isNotEmpty()) ActionRow(Icons.Forward, tr("Переслать текст", "Forward the text", "Мәтінді жіберу")) { forward = true }
            if (row.mine && row.cards.isEmpty() && !row.ai) ActionRow(Icons.Edit, tr("Изменить", "Edit", "Өзгерту")) { store.edit(row); onClose() }
        }
        if (!row.mine) ActionRow(Icons.Flag, tr("Пожаловаться", "Report", "Шағымдану")) { store.report(row); onClose() }
        var mine by remember { mutableStateOf(false) }
        ActionRow(Icons.Hide, if (mine) tr("Нажмите ещё раз: вернуть будет нельзя", "Tap again: it cannot be brought back", "Тағы басыңыз: қайтару мүмкін емес") else tr("Удалить у себя", "Remove for me", "Өзімнен өшіру"), danger = mine) { if (mine) { store.remove(row, false); onClose() } else mine = true }
        if (row.mine) ActionRow(Icons.Trash, if (sure) tr("Нажмите ещё раз: удалится у всех", "Tap again: deleted for everyone", "Тағы басыңыз: барлығынан өшеді") else tr("Удалить у всех", "Delete for everyone", "Барлығынан өшіру"), true) { if (sure) { store.remove(row, true); onClose() } else sure = true }
    }
}

@Composable
private fun DigestSheet(store: RoomStore, digest: RoomStore.Digest) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    Sheet(if (digest.question.isEmpty()) tr("AI-выжимка диалога", "AI digest of the chat", "Чаттың AI түйіні") else tr("Вопрос о переписке", "Question about the chat", "Чат туралы сұрақ"), store::closeDigest) {
        if (digest.question.isNotEmpty()) Text(digest.question, Modifier.padding(bottom = 10.dp), color = p.muted)
        when {
            digest.answer != null -> Markdown(digest.answer, false)
            digest.problem != null -> Text(digest.problem)
            else -> Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Spinner(20.dp); Text(tr("Читаю переписку…", "Reading the chat…", "Чатты оқып жатырмын…"), color = p.muted) }
        }
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
            val answer = digest.answer
            if (answer != null) {
                if (store.canWrite) MainButton(tr("Отправить в чат", "Send to the chat", "Чатқа жіберу")) { store.sendText(answer.take(3900), ai = true); store.closeDigest() }
                MainButton(tr("Копировать", "Copy", "Көшіру"), quiet = true) { copyText(context, answer.replace("**", "")) }
            } else if (digest.problem != null) MainButton(tr("Повторить", "Try again", "Қайталау")) { store.ask(digest.question) }
        }
        Row(Modifier.padding(top = 14.dp).fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(23.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(23.dp)).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(text, { text = it.take(1500) }, tr("Спросить о переписке", "Ask about the chat", "Чат туралы сұрау"), Modifier.weight(1f).padding(vertical = 12.dp), lines = 4)
            RoundButton(Icons.Up, tr("Спросить", "Ask", "Сұрау"), { store.ask(text.trim()); text = "" }, enabled = text.isNotBlank(), tint = if (text.isNotBlank()) p.accentText else p.faint)
        }
        Text(tr("Ответ видите только вы. Последние сообщения переписки отправляются модели, чтобы она ответила.", "Only you see the answer. The latest messages are sent to the model so it can reply.", "Жауапты тек сіз көресіз. Модель жауап беруі үшін соңғы хабарламалар оған жіберіледі.") + if (digest.model.isNotEmpty()) " ${digest.model}." else "", Modifier.padding(top = 12.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun RoomSearch(store: RoomStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<Triple<String, Long, String>>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, again) { hits = null; problem = null; if (query.trim().length >= 2) { delay(280); try { hits = store.find(query.trim()) } catch (error: WireError) { problem = error.message.orEmpty() } } }
    Sheet(tr("Поиск в чате", "Search the chat", "Чаттан іздеу"), onClose) {
        SearchField(query, { query = it.take(120) }, tr("Слово или фраза", "A word or phrase", "Сөз не тіркес"))
        Spacer(Modifier.height(10.dp))
        for ((id, at, snippet) in hits.orEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).clickable(role = Role.Button) { store.jump(id); onClose() }.padding(12.dp)) { Text(snippet, maxLines = 3, overflow = TextOverflow.Ellipsis); Text(listTime(at), color = p.muted, fontSize = 13.sp) }
        problem?.let { Hint(tr("Поиск не сработал", "The search did not work", "Іздеу орындалмады"), it, action = tr("Повторить", "Try again", "Қайталау")) { again++ } }
        if (hits?.isEmpty() == true) Hint(null, tr("Ничего не найдено", "Nothing found", "Ештеңе табылмады"))
    }
}

@Composable
private fun AboutSheet(people: PeopleStore, store: RoomStore, onLeft: () -> Unit, onSearch: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    val room = store.room
    var tab by remember { mutableStateOf("files") }
    var failed by remember { mutableStateOf(false) }
    val items by produceState<List<ShelfItem>?>(null, tab) { value = null; failed = false; value = try { store.shelf(tab) } catch (_: WireError) { failed = true; null } }
    var sure by remember { mutableStateOf("") }
    var members by remember { mutableStateOf<List<Pair<Person, Boolean>>?>(null) }
    fun twice(name: String, run: () -> Unit) { if (sure == name) { run(); onClose() } else sure = name }
    val again = tr("Нажмите ещё раз", "Tap again", "Тағы басыңыз")
    Sheet(tr("О чате и файлы", "Chat info and files", "Чат және файлдар"), onClose) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(p.ok.copy(alpha = .08f)).border(1.dp, p.ok.copy(alpha = .26f), RoundedCornerShape(17.dp)).padding(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Glyph(Icons.Lock, 17.dp, p.ok); Text(if (room.saved) tr("Видите только вы", "Only you can see it", "Тек сіз көресіз") else tr("Личная переписка", "Private chat", "Жабық чат"), color = p.ok, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
            Text(if (room.saved) tr("Заметки и файлы для себя. Открываются на всех ваших устройствах.", "Notes and files for yourself, on all your devices.", "Өзіңізге арналған жазбалар мен файлдар, барлық құрылғыда ашылады.") else tr("Сообщения и файлы открываются только участникам и передаются по защищённому соединению.", "Messages and files open only to the members and travel over a secure connection.", "Хабарламалар мен файлдар тек қатысушыларға ашылады және қорғалған байланыспен жіберіледі."), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        }
        if (!room.group && !room.saved && store.canWrite) {
            Spacer(Modifier.height(6.dp))
            ActionRow(Icons.Spark, tr("AI-выжимка диалога", "AI digest of the chat", "Чаттың AI түйіні")) { onClose(); store.ask("") }
            ActionRow(Lucide.Find, tr("Поиск в чате", "Search the chat", "Чаттан іздеу"), onClick = onSearch)
        }
        Row(Modifier.padding(vertical = 12.dp).horizontalScroll(rememberScrollState())) {
            for ((id, name) in listOf("files" to tr("Файлы", "Files", "Файлдар"), "code" to tr("Код", "Code", "Код"), "links" to tr("Ссылки", "Links", "Сілтемелер"), "voice" to tr("Голосовые", "Voice", "Дауыстық"), "media" to tr("Медиа", "Media", "Медиа"))) Pill(name, tab == id) { tab = id }
        }
        val ready = items
        when {
            failed -> Hint(null, tr("Список не загрузился", "The list did not load", "Тізім жүктелмеді"))
            ready == null -> Box(Modifier.fillMaxWidth().height(110.dp), Alignment.Center) { Spinner() }
            ready.isEmpty() -> Hint(null, tr("Здесь пока пусто", "Nothing here yet", "Мұнда әзірге бос"))
            tab == "media" -> Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { ready.chunked(3).forEach { line -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (item in line) { val file = ChatFile(item.id, item.name, item.mime, item.size)
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(if (file.round) CircleShape else RoundedCornerShape(12.dp)).background(p.soft).clickable(role = Role.Button) { store.jump(item.messageId); onClose() }, Alignment.Center) {
                        if (pictures != null) AsyncImage(wire.picture(if (file.video) "/api/circle-file/${item.id}?small=1" else "/api/mobile/v1/circle/file?id=${item.id}"), item.name, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (file.video) FilmMark(file)
                    }
                }
                repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
            } } }
            else -> Column(verticalArrangement = Arrangement.spacedBy(7.dp)) { for (item in ready) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp)).clickable(role = Role.Button) { if (item.url != null) host.open(item.url) else { store.jump(item.messageId); onClose() } }.padding(start = 13.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f).padding(end = 13.dp)) {
                Text(if (tab == "voice") tr("Голосовое сообщение", "Voice message", "Дауыстық хабарлама") else if (ChatFile("", item.name, item.mime, 0).round) tr("Видеосообщение", "Video message", "Бейнехабар") else item.name, color = p.accentText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(item.from, if (item.size > 0) sizeText(item.size) else "", listTime(item.at)).filter { it.isNotEmpty() }.joinToString(" · "), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
            }
                if (item.url == null && (tab == "files" || tab == "code") && docKind(item.name) != null) RoundButton(Icons.Eye, tr("Посмотреть", "View", "Қарау") + ": " + item.name, { store.scope.launch {
                    try { Viewer.open(context, item.name, listOf(item.name to ChatFiles.get(context, wire, ChatFile(item.id, item.name, item.mime, item.size)))) } catch (error: WireError) { context.toast(error.message.orEmpty()) }
                } }, tint = p.accentText)
            } }
        }
        Spacer(Modifier.height(14.dp)); Line(); Spacer(Modifier.height(6.dp))
        if (room.group) {
            LaunchedEffect(Unit) { try { members = wire.post("/circle/act", body("action" to "members", "roomId" to room.id)).optJSONArray("members").each { readPerson(it) to it.optBoolean("owner") } } catch (_: WireError) { } }
            val owner = members?.any { it.second && it.first.id == store.meId } == true
            members?.forEach { (person, first) -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 8.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
                Face(person.name, person.image, 38.dp, id = person.id)
                Column(Modifier.weight(1f)) { Text(person.name, maxLines = 1, overflow = TextOverflow.Ellipsis); if (first) Text(tr("Владелец", "Owner", "Иесі"), color = p.muted, fontSize = 13.sp, lineHeight = 16.sp) }
                if (owner && !first) RoundButton(if (sure == person.id) Icons.Check else Icons.Trash, tr("Удалить из группы", "Remove from the group", "Топтан шығару") + ": " + person.name, { if (sure == person.id) { people.act("action" to "remove", "roomId" to room.id, "personId" to person.id) { members = members?.filter { it.first.id != person.id } }; sure = "" } else sure = person.id }, tint = if (sure == person.id) p.danger else p.muted)
            } }
            val free = people.friends.filter { friend -> members?.none { it.first.id == friend.id } == true }
            if (owner) for (friend in free.take(20)) ActionRow(Icons.Plus, friend.name, note = tr("Добавить в группу", "Add to the group", "Топқа қосу")) { people.act("action" to "add", "roomId" to room.id, "personId" to friend.id) { members = members.orEmpty().filter { it.first.id != friend.id } + (friend to false) } }
            ActionRow(Icons.Forward, if (sure == "leave") again else tr("Покинуть группу", "Leave the group", "Топтан шығу"), true) { twice("leave") { people.act("action" to "leave", "roomId" to room.id) { onLeft() } } }
        } else if (room.peerId != null) {
            ActionRow(Icons.People, if (sure == "unfriend") again else tr("Удалить из друзей", "Remove from friends", "Достардан өшіру"), true) { twice("unfriend") { people.act("action" to "unfriend", "personId" to room.peerId) } }
            ActionRow(Icons.Hide, if (sure == "block") again else tr("Заблокировать", "Block", "Бұғаттау"), true) { twice("block") { people.act("action" to "block", "personId" to room.peerId) { onLeft() } } }
        }
        ActionRow(Icons.Trash, if (sure == "clear") tr("Нажмите ещё раз: история скроется только у вас", "Tap again: hidden only for you", "Тағы басыңыз: тек сізден жасырылады") else tr("Очистить свою историю", "Clear my history", "Өз тарихымды тазалау"), true) { twice("clear") { store.clear() } }
    }
}
