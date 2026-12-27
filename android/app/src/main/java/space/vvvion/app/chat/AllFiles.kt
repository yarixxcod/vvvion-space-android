package space.vvvion.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A file from any chat, together with the chat it is in. */
internal data class AnyFile(val item: ShelfItem, val roomId: String, val room: String) { val file get() = ChatFile(item.id, item.name, item.mime, item.size) }

/** Everything people sent each other, from all chats at once: found by a name, opened here or in its place in the chat. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AllFiles(store: PeopleStore, needle: String, low: androidx.compose.ui.unit.Dp) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    val host = LocalHost.current
    val context = LocalContext.current
    val pictures = LocalPictures.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("media") }
    var rows by remember { mutableStateOf<List<AnyFile>?>(null) }
    var next by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var film by remember { mutableStateOf<ChatFile?>(null) }
    var picture by remember { mutableIntStateOf(-1) }
    suspend fun load(before: String?) {
        try {
            val page = wire.get("/circle/shelf?tab=$tab" + (if (needle.isEmpty()) "" else "&q=" + escape(needle)) + if (before == null) "" else "&before=" + escape(before))
            val fresh = page.optJSONArray("items").each { AnyFile(readShelf(it), it.optString("roomId"), it.optString("room").ifEmpty { tr("Избранное", "Saved", "Таңдаулы") }) }
            rows = if (before == null) fresh else rows.orEmpty() + fresh.filter { one -> rows.orEmpty().none { it.item.id == one.item.id } }
            next = page.text("next")
            problem = null
        } catch (error: WireError) { problem = if (error.status == 400) tr("Сервер ещё не обновлён", "The server is not updated yet", "Сервер әлі жаңартылмаған") else error.message }
    }
    LaunchedEffect(tab, needle, turn) { if (needle.isNotEmpty()) delay(280) else rows = null; load(null) }
    fun toChat(row: AnyFile) { scope.launch { store.show(row.roomId).join(); store.open?.takeIf { it.room.id == row.roomId }?.jump(row.item.messageId) } }
    fun open(row: AnyFile) { scope.launch {
        val file = row.file
        when {
            file.video -> film = file
            docKind(file.name) != null -> try { Viewer.open(context, file.name, listOf(file.name to ChatFiles.get(context, wire, file))) } catch (error: WireError) { context.toast(error.message.orEmpty()) }
            else -> save(context, wire, file)
        }
    } }
    val shots = rows.orEmpty().filter { it.file.picture }
    fun listen(all: List<AnyFile>, row: AnyFile) = host.play(all.map { Song(it.item.id, wire.picture("/api/circle-file/${it.item.id}"), it.item.name, "", "") }, all.indexOf(row))
    fun menu(row: AnyFile, look: (() -> Unit)?) = HoldMenu(row.item.name, listOf(row.room, if (row.item.size > 0) sizeText(row.item.size) else "", listTime(row.item.at)).filter { it.isNotEmpty() }.joinToString(" · "), { FileMark(row.item.name, row.item.mime) }, deeds = listOfNotNull(
        look?.let { Deed(Icons.Eye, tr("Открыть", "Open", "Ашу"), run = it) },
        Deed(Lucide.Bubble, tr("Показать в чате", "Show in the chat", "Чатта көрсету")) { toChat(row) },
        Deed(Icons.Save, tr("Сохранить в телефон", "Save to the phone", "Телефонға сақтау")) { scope.launch { save(context, wire, row.file) } },
        Deed(Icons.Share, tr("Поделиться", "Share", "Бөлісу")) { scope.launch { try { ChatFiles.hand(context, ChatFiles.get(context, wire, row.file), row.file, true) } catch (error: WireError) { context.toast(error.message.orEmpty()) } } },
    ))
    val ready = rows
    val grid = rememberLazyGridState()
    LaunchedEffect(grid, next) { snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last -> val from = next; if (from != null && !loading && last >= grid.layoutInfo.totalItemsCount - 6) { loading = true; load(from); loading = false } } }
    LazyVerticalGrid(GridCells.Adaptive(if (tab == "media") 108.dp else 320.dp), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(12.dp, 10.dp, 12.dp, low), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        item(key = "tabs", span = { GridItemSpan(maxLineSpan) }) { SlidingTabs(listOf("media" to tr("Медиа", "Media", "Медиа"), "files" to tr("Документы", "Documents", "Құжаттар"), "music" to tr("Музыка", "Music", "Музыка"), "voice" to tr("Голос", "Voice", "Дауыс")), tab, Modifier.fillMaxWidth().padding(bottom = 5.dp)) { tab = it } }
        when {
            ready == null && problem != null -> item(span = { GridItemSpan(maxLineSpan) }) { Hint(null, problem, action = tr("Повторить", "Try again", "Қайталау")) { turn++ } }
            ready == null -> items(if (tab == "media") 12 else 6) { Box((if (tab == "media") Modifier.aspectRatio(1f) else Modifier.fillMaxWidth().height(62.dp)).clip(RoundedCornerShape(16.dp)).background(p.soft).shimmer()) }
            ready.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { Hint(if (needle.isEmpty()) tr("Здесь пока пусто", "Nothing here yet", "Мұнда әзірге бос") else tr("Ничего не найдено", "Nothing found", "Ештеңе табылмады"), if (needle.isEmpty()) tr("Всё, что вам пришлют в чатах и что отправите вы, соберётся здесь.", "Everything sent to you and by you in the chats gathers here.", "Чаттарда келген және өзіңіз жіберген файлдар осында жиналады.") else null) }
            tab == "media" -> items(ready, key = { it.item.id }) { row ->
                Box(Modifier.animateItem().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(p.soft).holds({ menu(row) { if (row.file.video) film = row.file else picture = shots.indexOf(row) } }, role = Role.Image) { if (row.file.video) film = row.file else picture = shots.indexOf(row) }.semantics { contentDescription = row.item.name + ", " + row.room }, Alignment.Center) {
                    if (pictures != null) AsyncImage(wire.picture("/api/circle-file/${row.item.id}?small=1"), null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (row.file.video) Box(Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Glyph(Icons.Play, 19.dp, Color.White) }
                }
            }
            else -> items(ready, key = { it.item.id }) { row ->
                val note = listOf(row.room, if (row.item.size > 0) sizeText(row.item.size) else "", listTime(row.item.at)).filter { it.isNotEmpty() }.joinToString(" · ")
                Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(18.dp)).holds({ menu(row, if (tab == "voice") null else ({ if (tab == "music") listen(ready, row) else open(row) })) }) { if (tab == "music") listen(ready, row) else if (tab != "voice") open(row) }.padding(start = 12.dp, top = 9.dp, bottom = 9.dp, end = 3.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    if (tab == "voice") Column(Modifier.weight(1f)) { VoiceCard(row.file, false, null, frame = false, listen = { wire.post("/circle/ask", body("fileId" to row.item.id)).optString("text") }); Text(listOf(row.item.from, note).filter { it.isNotEmpty() }.joinToString(" · "), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    else {
                        FileMark(row.item.name, row.item.mime)
                        Column(Modifier.weight(1f)) { Text(row.item.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis); Text(note, color = p.muted, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    RoundButton(Lucide.Bubble, tr("Показать в чате", "Show in the chat", "Чатта көрсету") + ": " + row.item.name, { toChat(row) })
                }
            }
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(14.dp), Alignment.Center) { Spinner() } }
    }
    if (picture >= 0) FullPicture(shots.map { remoteAddress(wire, it.file) }, picture, { at -> scope.launch { save(context, wire, shots[at].file) } }) { picture = -1 }
    film?.let { file -> VideoScreen(file, { scope.launch { save(context, wire, file) } }) { film = null } }
}
