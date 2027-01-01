package space.vvvion.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** Which sheet is over the list, and for what. */
private sealed interface Over {
    data object Add : Over
    data object Look : Over
    data object Folder : Over
    data class Buy(val place: String) : Over
    data class Item(val item: Stored) : Over
    data class Name(val item: Stored) : Over
    data class Share(val item: Stored?) : Over
    data class Move(val items: List<Stored>) : Over
    data class Drop(val items: List<Stored>) : Over
    data class Pack(val items: List<Stored>) : Over
}
private fun nameOfPlace(place: String) = if (place == "mega") tr("Мегадиск", "Megadisk", "Мегадиск") else tr("Диск ИИ", "AI Disk", "ЖИ дискісі")

/** The Disk and the Megadisk of the person. [low]: the place taken by the menu at the bottom. */
@Composable
internal fun StorageScreen(store: StorageStore, low: Dp, onBack: () -> Unit, onSearch: () -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var over by remember { mutableStateOf<Over?>(null) }
    var film by remember { mutableStateOf<Stored?>(null) }
    var shots by remember { mutableStateOf<Pair<List<Stored>, Int>?>(null) }
    LaunchedEffect(shown) { if (shown) store.refresh() }

    fun download(item: Stored) = host.download(wire.picture(item.url.substringBefore('?') + "?dl=1"), item.name, item.file.mime)
    fun open(item: Stored, around: List<Stored>) { when {
        item.folder -> if (store.found != null) store.reveal(item) else store.enter(item)
        item.picture -> { val all = around.filter { it.picture }; shots = all to all.indexOfFirst { it.id == item.id } }
        item.file.video -> film = item
        item.sound -> { val songs = around.filter { it.sound }; host.play(songs.map { Song(it.id, wire.picture(it.url), it.name, "", "") }, songs.indexOfFirst { it.id == item.id }) }
        docKind(item.name) != null && item.size <= DOC_BYTES -> host.look(wire.picture(item.url), item.name)
        else -> over = Over.Item(item)
    } }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        // ---------- the header ----------
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                IsleButton(Lucide.Left, if (store.trail.isEmpty()) tr("Назад", "Back", "Артқа") else tr("На уровень выше", "Up one level", "Бір деңгей жоғары"), onBack)
                Box(Modifier.weight(1f)) { Box(Modifier.height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(horizontal = 17.dp), Alignment.CenterStart) {
                    Text(store.trail.lastOrNull()?.second?.ifEmpty { null } ?: tr("Хранилище", "Storage", "Қойма"), Modifier.animateContentSize().semantics { heading() }, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } }
                if (!LocalRail.current) IsleButton(Lucide.Find, tr("Поиск", "Search", "Іздеу"), onSearch)
                IsleButton(Lucide.Order, tr("Порядок и вид", "Order and view", "Рет және көрініс"), { over = Over.Look })
                val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Box(Modifier.size(48.dp).springy(touch, .86f).clip(CircleShape).background(p.accent).clickable(touch, androidx.compose.material3.ripple(), role = Role.Button) { over = Over.Add }.semantics { contentDescription = tr("Добавить", "Add", "Қосу") }, Alignment.Center) { Glyph(Icons.Plus, 21.dp, p.accentFg) }
        }
        if (store.found == null) Box(Modifier.padding(horizontal = 12.dp)) { SlidingTabs(listOf("disk" to nameOfPlace("disk"), "mega" to nameOfPlace("mega")), store.place, Modifier.fillMaxWidth()) { store.turn(it) } }
        SearchField(store.query, store::search, tr("Имя файла на обоих дисках", "File name on both disks", "Екі дискідегі файл атауы"), Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        // ---------- the list ----------
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val found = store.found
            if (found != null) {
                if (found.isEmpty()) Hint(tr("Ничего не нашлось", "Nothing found", "Ештеңе табылмады"), tr("Попробуйте другую часть имени.", "Try another part of the name.", "Атаудың басқа бөлігін байқаңыз."))
                else Grid(found, false, low, { }, { open(it, found) }, store) { over = Over.Item(it) }
            } else Stages(Stage(store.place + "/" + store.folder.orEmpty(), store.trail.size, if (store.place == "disk") 0 else 1)) { now ->
                val place = now.key.substringBefore('/')
                val shelf = store.kept(place, now.key.substringAfter('/').ifEmpty { null })
                Refreshable({ store.load() }, Modifier.fillMaxSize()) {
                    val listed = shelf?.items.orEmpty()
                    val items = remember(listed, store.order, store.filter) { inOrder(listed, store.order, store.filter) }
                    when {
                        store.missing -> Hint(tr("Обновите сервер", "The server is old", "Серверді жаңартыңыз"), tr("Пока Хранилище доступно на странице сайта.", "For now the storage is on the page of the site.", "Әзірге Қойма сайт бетінде қолжетімді."), action = tr("Открыть", "Open", "Ашу")) { host.open("https://vvvion.space/disk?web=1") }
                        shelf == null && store.problem != null -> Hint(null, store.problem, action = tr("Повторить", "Try again", "Қайталау")) { store.refresh() }
                        shelf == null -> Ghosts(store.tiles)
                        else -> Grid(items, store.tiles, low, {
                            if (store.trail.isEmpty()) Space(shelf, { over = Over.Buy(place) }, { over = Over.Share(null) }) else Crumbs(store)
                            JobCard(store)
                            if (place == "mega") Uploads(store)
                            if (listed.size > 3) Filters(store, listed)
                            if (items.isEmpty() && (place == "disk" || shelf.active)) Empty(place == "mega", store.filter != "all") { over = Over.Add }
                        }, { open(it, items) }, store) { over = Over.Item(it) }
                    }
                }
            }
            // ---------- chosen files ----------
            val chosen = store.shelf?.items.orEmpty().filter { it.id in store.chosen }
            androidx.compose.animation.AnimatedVisibility(chosen.isNotEmpty(), Modifier.align(Alignment.BottomCenter).padding(12.dp), enter = androidx.compose.animation.slideInVertically(Motion.firm()) { it } + fadeIn(), exit = androidx.compose.animation.slideOutVertically(Motion.firm()) { it } + fadeOut()) {
                Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().isle(p, RoundedCornerShape(30.dp)).padding(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(Icons.Close, tr("Снять выбор", "Clear the selection", "Таңдауды алу"), { store.chosen = emptySet() })
                    Rolling(chosen.size, p.fg, 17.sp)
                    val all = store.shelf?.items.orEmpty()
                    Text(tr("Все", "All", "Бәрі"), Modifier.padding(start = 6.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { store.chosen = if (chosen.size == all.size) emptySet() else all.map { it.id }.toSet() }.padding(horizontal = 12.dp, vertical = 11.dp), color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    RoundButton(Lucide.Archive, tr("Собрать архив", "Pack an archive", "Мұрағат жинау"), { over = Over.Pack(chosen) })
                    if (store.place == "disk") RoundButton(Lucide.Drive, tr("Скопировать на Мегадиск", "Copy to the Megadisk", "Мегадискіге көшіру"), { store.toMega(chosen) })
                    else RoundButton(Icons.Forward, tr("Переместить", "Move", "Жылжыту"), { over = Over.Move(chosen) })

                    RoundButton(Icons.Trash, tr("Удалить", "Delete", "Жою"), { over = Over.Drop(chosen) }, tint = p.danger)
                }
            }
        }
    }
    // ---------- what is opened ----------
    shots?.let { (all, at) -> FullPicture(all.map { wire.picture(it.url) }, at.coerceAtLeast(0), { download(all[it]) }) { shots = null } }
    film?.let { item -> VideoScreen(item.file, { download(item) }) { film = null } }
    fun close() { over = null }
    when (val now = over) {
        null -> { }
        Over.Add -> Sheet(tr("Добавить", "Add", "Қосу"), ::close) {
            val mega = store.place == "mega"
            if (mega && store.shelf?.active != true) Text(tr("Мегадиск откроется после подключения.", "The Megadisk opens after you connect it.", "Мегадиск қосылғаннан кейін ашылады."), color = p.muted, fontSize = 15.sp, lineHeight = 20.sp)
            else {
                if (mega) {
                    ActionRow(Icons.File, tr("Файлы", "Files", "Файлдар"), note = tr("Любые, до 2 ГБ", "Any, up to 2 GB", "Кез келген, 2 ГБ-қа дейін")) { close(); host.pickFiles(store::send) }
                    ActionRow(Lucide.Photo, tr("Фото и видео", "Photos and videos", "Фото мен бейне"), note = tr("Из галереи, в исходном качестве", "From the gallery, in full quality", "Галереядан, бастапқы сапада")) { close(); host.pickPhotos(store::send) }
                } else ActionRow(Lucide.Drive, tr("Загрузить свои файлы", "Upload my files", "Өз файлдарымды жүктеу"), note = tr("Их хранит Мегадиск", "They live on the Megadisk", "Оларды Мегадиск сақтайды")) { close(); store.turn("mega") }
                if (mega || store.trail.isEmpty()) ActionRow(Lucide.FolderAdd, tr("Новая папка", "New folder", "Жаңа қалта")) { over = Over.Folder }
                val all = store.shelf?.items.orEmpty()
                if (all.isNotEmpty()) ActionRow(Lucide.Archive, tr("Собрать архив из всего здесь", "Pack everything here", "Мұндағының бәрін мұрағаттау")) { over = Over.Pack(all) }
            }
        }
        Over.Folder -> NameSheet(tr("Новая папка", "New folder", "Жаңа қалта"), "", tr("Создать", "Create", "Құру"), ::close) { store.create(it) }
        is Over.Name -> NameSheet(tr("Переименовать", "Rename", "Атын өзгерту"), now.item.name, tr("Сохранить", "Save", "Сақтау"), ::close) { store.rename(now.item, it) }
        Over.Look -> Sheet(tr("Порядок и вид", "Order and view", "Рет және көрініс"), ::close) {
            SlidingTabs(listOf("list" to tr("Списком", "List", "Тізім"), "tiles" to tr("Плиткой", "Tiles", "Плитка")), if (store.tiles) "tiles" else "list", Modifier.fillMaxWidth()) { store.lay(it == "tiles") }
            Spacer(Modifier.height(12.dp))
            for ((id, name) in listOf("new" to tr("Сначала новые", "Newest first", "Алдымен жаңалары"), "name" to tr("По имени", "By name", "Атауы бойынша"), "size" to tr("Сначала большие", "Largest first", "Алдымен үлкендері"), "kind" to tr("По типу", "By type", "Түрі бойынша")))
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.RadioButton) { store.arrange(id) }.semantics { selected = store.order == id }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.weight(1f)); if (store.order == id) Glyph(Icons.Check, 19.dp, p.accentText) }
            if (store.place == "disk") {
                Line()
                ActionRow(Lucide.Link, tr("Общая ссылка на Диск", "A link to the whole Disk", "Бүкіл Дискіге сілтеме"), note = if (store.kept("disk", null)?.share != null) tr("Открыта", "Open", "Ашық") else null) { over = Over.Share(null) }
                ActionRow(Lucide.Fetch, tr("Скачать всё архивом", "Download all as an archive", "Бәрін мұрағатпен жүктеу")) { close(); host.download(wire.picture("/api/disk"), "vvvion-disk.zip", "application/zip") }
            }
        }
        is Over.Item -> ItemSheet(store, now.item, ::close, { over = it }, { close(); open(now.item, store.found ?: store.shelf?.items.orEmpty()) }, { close(); download(now.item) })
        is Over.Pack -> NameSheet(tr("Собрать архив", "Pack an archive", "Мұрағат жинау"), packName(now.items, store.trail.lastOrNull()?.second), tr("Собрать ZIP", "Make a ZIP", "ZIP жинау"), ::close, same = true) { store.pack(now.items, it) }
        is Over.Share -> ShareSheet(store, now.item, ::close)
        is Over.Move -> MoveSheet(store, now.items, ::close)
        is Over.Drop -> Sheet(if (now.items.size == 1) tr("Удалить «${now.items[0].name}»?", "Delete “${now.items[0].name}”?", "«${now.items[0].name}» жою керек пе?") else tr("Удалить выбранное: ${now.items.size}?", "Delete ${now.items.size} items?", "Таңдалғанды жою керек пе: ${now.items.size}?"), ::close) {
            val folders = now.items.any { it.folder }
            Text(if (folders && store.place == "mega") tr("Папки удалятся вместе со всем, что внутри. Вернуть файлы нельзя.", "Folders go with everything inside. This cannot be undone.", "Қалталар ішіндегілерімен бірге жойылады. Қайтару мүмкін емес.") else if (folders) tr("Файлы из папок останутся на Диске. Удалённые файлы вернуть нельзя.", "Files of the folders stay on the Disk. Deleted files cannot be restored.", "Қалталардағы файлдар Дискіде қалады. Жойылған файлдарды қайтару мүмкін емес.") else tr("Вернуть их не получится, ссылки перестанут работать.", "This cannot be undone, and the links stop working.", "Қайтару мүмкін емес, сілтемелер жұмысын тоқтатады."), Modifier.padding(bottom = 16.dp), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) { MainButton(tr("Отмена", "Cancel", "Бас тарту"), Modifier.weight(1f), quiet = true) { close() }; MainButton(tr("Удалить", "Delete", "Жою"), Modifier.weight(1f)) { store.remove(now.items); close() } }
        }
        is Over.Buy -> BuySheet(store, now.place, ::close)
    }
}

// ---------- the list ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Grid(items: List<Stored>, tiles: Boolean, low: Dp, head: @Composable ColumnScope.() -> Unit, onOpen: (Stored) -> Unit, store: StorageStore, onMore: (Stored) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val picking by remember(store) { derivedStateOf { store.chosen.isNotEmpty() && store.found == null } }
    fun pick(item: Stored) { store.chosen = if (item.id in store.chosen) store.chosen - item.id else store.chosen + item.id }
    LazyVerticalGrid(GridCells.Adaptive(if (tiles) 108.dp else 330.dp), Modifier.fillMaxSize(), rememberLazyGridState(), contentPadding = PaddingValues(12.dp, 10.dp, 12.dp, low + 8.dp), horizontalArrangement = Arrangement.spacedBy(if (tiles) 8.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(if (tiles) 10.dp else 2.dp)) {
        item(key = "head", span = { GridItemSpan(maxLineSpan) }) { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), content = head) }
        items(items, key = { it.id }, contentType = { if (tiles) 1 else 0 }) { item ->
            // Only the row that is chosen hears of the choice; the others stay as they are drawn.
            val on by remember(item.id) { derivedStateOf { item.id in store.chosen } }
            val press = Modifier.combinedClickable(role = Role.Button, onLongClickLabel = tr("Выбрать", "Select", "Таңдау"), onLongClick = { if (store.found == null) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); pick(item) } else onMore(item) }) { if (store.chosen.isNotEmpty() && store.found == null) pick(item) else onOpen(item) }.semantics { selected = on }
            if (tiles) Tile(item, on, press) else Entry(item, on, picking, press) { onMore(item) }
        }
    }
}
private fun about(item: Stored): String = if (item.folder) tr("Файлов: ", "Items: ", "Файл: ") + item.count else listOf(sizeText(item.size), if (item.at > 0) listTime(item.at) else "", item.parentName ?: "").filter { it.isNotEmpty() }.joinToString(" · ")

@Composable
private fun Entry(item: Stored, on: Boolean, picking: Boolean, press: Modifier, onMore: () -> Unit) {
    val p = LocalPalette.current
    val back by androidx.compose.animation.animateColorAsState(if (on) p.tint else Color.Transparent, label = "chosen")
    val tags = songTags(item)
    val note = remember(item, tags) { listOf(tags?.artist.orEmpty(), about(item)).filter { it.isNotEmpty() }.joinToString(" · ") }
    Row(press.fillMaxWidth().heightIn(min = 66.dp).clip(RoundedCornerShape(18.dp)).background(back).padding(start = 8.dp, top = 7.dp, bottom = 7.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Art(item, 48.dp, on)
        Column(Modifier.weight(1f)) {
            Text(tags?.title?.ifEmpty { null } ?: item.name, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { if (item.link != null) Glyph(Lucide.Link, 12.dp, p.accentText); Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (!picking) RoundButton(Lucide.Dots, tr("Действия", "Actions", "Әрекеттер") + ": " + item.name, onMore) else Spacer(Modifier.width(8.dp))
    }
}
@Composable
private fun Tile(item: Stored, on: Boolean, press: Modifier) = Column(press.clip(RoundedCornerShape(20.dp)).padding(3.dp), Arrangement.spacedBy(6.dp)) {
    Art(item, 100.dp, on, Modifier.fillMaxWidth().aspectRatio(1.19f))
    Text(songTags(item)?.title?.ifEmpty { null } ?: item.name, Modifier.padding(horizontal = 3.dp), fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
}
/** What a song says about itself. A row that only flies past on a quick scroll asks for nothing. */
@Composable
private fun songTags(item: Stored): SongTags? {
    if (!item.sound) return null
    val music = LocalMusic.current ?: return null
    val wire = LocalWire.current
    val url = remember(item.id) { wire.picture(item.url) }
    val known = music.tags[url]
    LaunchedEffect(url) { if (known == null) { kotlinx.coroutines.delay(220); music.describe(Song(item.id, url, item.name, "", "")) } }
    return known
}
/** The face of a file: a small picture of a photo or a video, its kind for the rest. A chosen one gets a mark. */
@Composable
private fun Art(item: Stored, wide: Dp, on: Boolean, box: Modifier = Modifier.size(wide)) {
    val p = LocalPalette.current
    val pictures = LocalPictures.current
    val shape = RoundedCornerShape(if (wide > 60.dp) 18.dp else 14.dp)
    val press by animateFloatAsState(if (on) .9f else 1f, Motion.lively(), label = "chosen")
    Box(box.graphicsLayer { scaleX = press; scaleY = press }) {
        val (icon, tone) = remember(item, p) { if (item.folder) Lucide.Folder to p.accent else fileFace(item.name, item.file.mime) }
        val ink = remember(tone, p.light) { if (p.light) lerp(tone, Color.Black, .45f) else tone }
        val picture = remember(item) { item.picture || item.file.video }
        val cover = songTags(item)?.cover
        var seen by remember(item.id) { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().clip(shape).background(tone.copy(alpha = if (p.light) .24f else .16f)), Alignment.Center) {
            if (!seen) Glyph(icon, if (wide > 60.dp) 34.dp else 22.dp, ink)
            if (picture && pictures != null) AsyncImage(LocalWire.current.picture(item.small), null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { seen = true })
            if (cover != null) AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (item.file.video && seen) Box(Modifier.size(if (wide > 60.dp) 34.dp else 22.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Glyph(Icons.Play, if (wide > 60.dp) 18.dp else 12.dp, Color.White) }
        }
        if (on) Box(Modifier.align(Alignment.BottomEnd).padding(2.dp).size(21.dp).clip(CircleShape).background(p.bg).padding(2.dp).clip(CircleShape).background(p.accent), Alignment.Center) { Glyph(Icons.Check, 12.dp, p.accentFg) }
    }
}
@Composable
private fun Ghosts(tiles: Boolean) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(24.dp)).background(p.soft).shimmer())
        if (tiles) repeat(3) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { repeat(3) { Box(Modifier.weight(1f).height(96.dp).clip(RoundedCornerShape(18.dp)).background(p.soft).shimmer()) } } }
        else repeat(6) { Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(p.soft).shimmer()); Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Box(Modifier.width((130 + it * 17 % 90).dp).height(13.dp).clip(CircleShape).background(p.soft).shimmer()); Box(Modifier.width(84.dp).height(11.dp).clip(CircleShape).background(p.soft).shimmer()) } } }
    }
}
@Composable
private fun Empty(mega: Boolean, narrow: Boolean, onAdd: () -> Unit) = if (narrow) Hint(null, tr("Файлов такого типа здесь нет.", "No files of this kind here.", "Мұнда мұндай файл жоқ."))
    else if (mega) Hint(tr("Здесь пока пусто", "Nothing here yet", "Мұнда әзірге бос"), tr("Загрузите файл, он будет под рукой на телефоне и компьютере.", "Upload a file: it will be at hand on the phone and the computer.", "Файл жүктеңіз: ол телефонда да, компьютерде де қол астында болады."), action = tr("Добавить", "Add", "Қосу"), onAction = onAdd)
    else Hint(tr("Здесь пока пусто", "Nothing here yet", "Мұнда әзірге бос"), tr("Попросите ИИ нарисовать картинку или собрать документ: результат появится здесь сам.", "Ask the AI for a picture or a document: the result lands here on its own.", "ЖИ-ден сурет не құжат сұраңыз: нәтиже осында өзі түседі."))

/** Packing and unpacking go on the server; here is how far it is. */
@Composable
private fun JobCard(store: StorageStore) {
    val p = LocalPalette.current
    val now = store.job ?: return
    val shape = RoundedCornerShape(22.dp)
    val part by animateFloatAsState(now.part, androidx.compose.animation.core.tween(800, easing = Motion.ease), label = "job")
    Row(Modifier.fillMaxWidth().clip(shape).background(p.elev).border(1.dp, p.edge, shape).heightIn(min = 62.dp).padding(start = 14.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(38.dp), Alignment.Center) {
            if (now.state == "work" && part < .02f) Spinner(34.dp) else CircularProgressIndicator({ part }, Modifier.size(36.dp), if (now.state == "failed") p.danger else p.accent, 3.dp, p.hair)
            Glyph(if (now.state == "done") Icons.Check else if (now.kind == "copy") Lucide.Drive else Lucide.Archive, 16.dp, if (now.state == "failed") p.danger else if (now.state == "done") p.ok else p.accentText)
        }
        Column(Modifier.weight(1f)) {
            Text(when (now.kind) { "pack" -> tr("Собираем архив", "Packing", "Мұрағат жиналуда"); "unpack" -> tr("Распаковываем", "Unpacking", "Мұрағат ашылуда"); else -> tr("Копируем на Мегадиск", "Copying to the Megadisk", "Мегадискіге көшірілуде") }, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
            Text(now.error ?: if (now.state == "done") tr("Готово", "Done", "Дайын") else sizeText(now.done) + " / " + sizeText(now.total), color = if (now.error != null) p.danger else p.muted, fontSize = 13.sp, lineHeight = 17.sp)
        }
        RoundButton(Icons.Close, if (now.state == "work") tr("Остановить", "Stop", "Тоқтату") else tr("Убрать", "Dismiss", "Алып тастау"), { store.leaveJob() })
    }
}

// ---------- above the list ----------

/** How full the disk is; the ring fills when the screen opens. */
@Composable
private fun Space(shelf: Shelf, onBuy: () -> Unit, onShare: () -> Unit) {
    val p = LocalPalette.current
    val mega = shelf.place == "mega"
    val shape = RoundedCornerShape(26.dp)
    val part = if (shelf.quota > 0) (shelf.used.toFloat() / shelf.quota).coerceIn(0f, 1f) else 0f
    var born by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { born = true }
    val fill by animateFloatAsState(if (born) part else 0f, androidx.compose.animation.core.tween(900, easing = Motion.ease), label = "space")
    val tone = if (part > .92f) p.danger else p.accent
    val other = lerp(tone, if (mega) p.ok else p.fg, .4f)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.elev).background(Brush.linearGradient(listOf(tone.copy(alpha = .2f), Color.Transparent, p.ok.copy(alpha = if (mega) .13f else .05f)))).border(1.dp, p.hair, shape).padding(16.dp), Arrangement.spacedBy(14.dp)) {
        if (mega && !shelf.active) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(p.tint), Alignment.Center) { Glyph(Lucide.Drive, 27.dp, p.accentText) }
                Column(Modifier.weight(1f)) { Text(sizeText(shelf.quota) + tr(" для больших файлов", " for big files", " үлкен файлдарға"), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold); Text(tr("Фильмы, архивы, музыка и папки в папках.", "Films, archives, music and folders in folders.", "Фильм, мұрағат, музыка және қалта ішіндегі қалта."), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp) }
            }
            MainButton(tr("Подключить на ${shelf.days} дней: ", "Connect for ${shelf.days} days: ", "${shelf.days} күнге қосу: ") + coins(shelf.price.toLong()), Modifier.fillMaxWidth(), shelf.ready, onClick = onBuy)
            if (!shelf.ready) Text(tr("Серверы Мегадиска сейчас не отвечают.", "The Megadisk servers do not answer now.", "Мегадиск серверлері қазір жауап бермейді."), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(76.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val line = 8.dp.toPx(); val box = Size(size.width - line, size.height - line); val at = Offset(line / 2, line / 2)
                    drawArc(p.fg.copy(alpha = .09f), 0f, 360f, false, at, box, style = Stroke(line))
                    if (fill > .001f) drawArc(Brush.sweepGradient(listOf(tone, other, tone)), -90f, 360f * fill.coerceAtLeast(.02f), false, at, box, style = Stroke(line, cap = StrokeCap.Round))
                }
                Text("${(fill * 100).toInt()}%", fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"))
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(sizeText(shelf.used) + tr(" из ", " of ", " / ") + sizeText(shelf.quota), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(if (mega) tr("Свободно ", "Free ", "Бос ") + sizeText((shelf.quota - shelf.used).coerceAtLeast(0)) else tr("Файлы для ИИ и всё, что он сделал", "Files for the AI and all it made", "ЖИ-ге арналған файлдар және ол жасағанның бәрі"), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                if (mega && shelf.until > 0) Text(tr("Действует до ", "Active until ", "Мерзімі: ") + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, java.util.Locale(chatLang())).format(java.util.Date(shelf.until)), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Soft(if (mega) tr("Продлить", "Extend", "Ұзарту") else tr("Больше места", "More space", "Көбірек орын"), if (mega) Lucide.Clock else Icons.Plus, Modifier.weight(1f), onBuy)
            if (!mega) Soft(if (shelf.share != null) tr("Ссылка открыта", "Link is open", "Сілтеме ашық") else tr("Поделиться", "Share", "Бөлісу"), Lucide.Link, Modifier.weight(1f), onShare)
        }
    }
}
@Composable
private fun Soft(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(modifier.heightIn(min = 44.dp).springy(touch, .96f).clip(RoundedCornerShape(15.dp)).background(p.fg.copy(alpha = .07f)).clickable(touch, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Glyph(icon, 17.dp, p.accentText); Text(text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
@Composable
private fun Crumbs(store: StorageStore) {
    val p = LocalPalette.current
    val scroll = rememberScrollState()
    LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        val way = listOf(nameOfPlace(store.place)) + store.trail.map { it.second }
        way.forEachIndexed { at, name ->
            val last = at == way.lastIndex
            if (at > 0) Glyph(Lucide.Next, 14.dp, p.faint)
            Text(name, Modifier.clip(RoundedCornerShape(10.dp)).clickable(!last, role = Role.Button) { store.climb(at - 1) }.padding(horizontal = 8.dp, vertical = 10.dp), color = if (last) p.fg else p.accentText, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
        }
    }
}
@Composable
private fun Filters(store: StorageStore, items: List<Stored>) {
    val kinds = remember(items) { items.map { it.sort }.toSet() }
    val mixed = remember(items) { store.place == "disk" && items.any { it.sent } && items.any { !it.folder && !it.sent } }
    val all = listOfNotNull("all" to tr("Все", "All", "Бәрі"), if (mixed) "sent" to tr("Прислал я", "Sent by me", "Мен жібердім") else null, if (mixed) "made" to tr("Сделал ИИ", "Made by AI", "ЖИ жасады") else null, "archive" to tr("Архивы", "Archives", "Мұрағаттар"), "picture" to tr("Фото", "Photos", "Фото"), "video" to tr("Видео", "Videos", "Бейне"), "sound" to tr("Музыка", "Music", "Музыка"), "paper" to tr("Документы", "Documents", "Құжаттар")).filter { it.first == "all" || it.first == "sent" || it.first == "made" || it.first in kinds }
    if (all.size > 2) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) { for ((id, name) in all) Pill(name, store.filter == id) { store.filter = id } }
}
@Composable
private fun Uploads(store: StorageStore) {
    val p = LocalPalette.current
    AnimatedVisibility(store.sending.isNotEmpty(), enter = expandVertically(Motion.firm()) + fadeIn(), exit = shrinkVertically(Motion.firm()) + fadeOut()) {
        val shape = RoundedCornerShape(22.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(p.elev).border(1.dp, p.edge, shape).animateContentSize(Motion.firm()).padding(vertical = 6.dp)) { for (one in store.sending.take(8)) key(one.id) {
            val part by animateFloatAsState(one.part, androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.LinearEasing), label = "sent")
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(start = 14.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.size(38.dp), Alignment.Center) {
                    if (one.problem == null && !one.done && part < .02f) Spinner(34.dp) else CircularProgressIndicator({ part }, Modifier.size(36.dp), if (one.problem != null) p.danger else p.accent, 3.dp, p.hair)
                    if (one.done) Glyph(Icons.Check, 17.dp, p.ok) else if (one.problem != null) Glyph(Icons.Close, 15.dp, p.danger) else if (part >= .02f) Text("${(part * 100).toInt()}", fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(Modifier.weight(1f)) {
                    Text(one.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text(one.problem ?: if (one.done) tr("Загружено", "Uploaded", "Жүктелді") else if (one.waiting) tr("Ждёт сеть, продолжит сам", "Waits for the network and goes on", "Желіні күтуде, өзі жалғастырады") else if (!one.going) tr("В очереди", "In the queue", "Кезекте") else sizeText((one.picked.size * part).toLong()) + " / " + sizeText(one.picked.size) + if (one.speed > 0) ", " + sizeText(one.speed) + tr("/с", "/s", "/с") else "", color = if (one.problem != null) p.danger else p.muted, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (one.problem != null) RoundButton(Icons.Again, tr("Повторить", "Try again", "Қайталау"), { store.again(one) })
                if (!one.done) RoundButton(Icons.Close, tr("Отменить загрузку", "Cancel the upload", "Жүктеуді тоқтату") + ": " + one.name, { store.stop(one) })
            }
        }
            if (store.sending.size > 8) Text(tr("И ещё ${store.sending.size - 8}", "And ${store.sending.size - 8} more", "Тағы ${store.sending.size - 8}"), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = p.muted, fontSize = 13.sp)
        }
    }
}

// ---------- sheets ----------

@Composable
private fun ItemSheet(store: StorageStore, item: Stored, onClose: () -> Unit, onOver: (Over) -> Unit, onOpen: () -> Unit, onSave: () -> Unit) = Sheet(null, onClose) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fetching by remember { mutableStateOf("") }
    fun copy(then: suspend (java.io.File) -> Unit) { if (fetching.isEmpty()) { fetching = "on"; scope.launch { try { then(ChatFiles.get(context, wire, item.file)); onClose() } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { fetching = "" } } } }
    Row(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Art(item, 58.dp, false)
        Column(Modifier.weight(1f)) { SelectionContainer { Text(item.name, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis) }; Text(about(item), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp) }
        if (fetching.isNotEmpty()) Spinner(24.dp)
    }
    val music = LocalMusic.current
    val known = item.picture || item.file.video || item.sound || docKind(item.name) != null
    if (item.folder || known) ActionRow(if (item.sound) Icons.Play else Icons.Eye, if (item.sound) tr("Слушать", "Play", "Тыңдау") else tr("Открыть", "Open", "Ашу"), onClick = onOpen)
    if (item.sound && music != null) ActionRow(Lucide.SkipNext, tr("Играть следующим", "Play next", "Келесі ойнату")) { onClose(); music.playNext(Song(item.id, wire.picture(item.url), item.name, "", "")) }
    if (item.zip) ActionRow(Lucide.Archive, tr("Распаковать", "Unpack", "Мұрағатты ашу"), note = tr("В новую папку рядом", "Into a new folder beside it", "Қасындағы жаңа қалтаға")) { onClose(); store.unpack(item) }
    else ActionRow(Lucide.Archive, tr("Собрать в архив", "Pack into an archive", "Мұрағатқа жинау")) { onOver(Over.Pack(listOf(item))) }
    if (item.place == "disk") ActionRow(Lucide.Drive, tr("Скопировать на Мегадиск", "Copy to the Megadisk", "Мегадискіге көшіру")) { onClose(); store.toMega(listOf(item)) }
    if (store.found != null) ActionRow(Lucide.Folder, tr("Показать в папке", "Show in its folder", "Қалтада көрсету"), note = nameOfPlace(item.place) + (item.parentName?.let { " · $it" } ?: "")) { onClose(); store.reveal(item.copy(folder = false)) }
    if (!item.folder) {
        ActionRow(Lucide.Fetch, tr("Скачать на телефон", "Download to the phone", "Телефонға жүктеу"), onClick = onSave)
        if (item.size <= DOC_BYTES) {
            ActionRow(Icons.Share, tr("Отправить в другое приложение", "Send to another app", "Басқа қолданбаға жіберу")) { copy { ChatFiles.hand(context, it, item.file, true) } }
            if (item.size <= 20L * 1024 * 1024) ActionRow(Icons.Spark, tr("Спросить ИИ об этом файле", "Ask AI about this file", "Осы файл туралы ЖИ-ден сұрау")) { copy { source ->
                val twin = java.io.File(ChatFiles.folder(context, "out"), "${System.nanoTime()}-" + source.name)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { source.copyTo(twin, true) }
                host.askAi(listOf(Picked(twin, item.name, if (item.file.readable && !item.picture) "text/plain" else item.file.mime)))
            } }
        }
    }
    if (item.place == "mega") ActionRow(Lucide.Link, tr("Доступ по ссылке", "Access by a link", "Сілтеме арқылы қолжетім"), note = if (item.link != null) tr("Открыт для всех, у кого есть ссылка", "Open to anyone with the link", "Сілтемесі барлардың бәріне ашық") else null) { onOver(Over.Share(item)) }
    ActionRow(Icons.Edit, tr("Переименовать", "Rename", "Атын өзгерту")) { onOver(Over.Name(item)) }
    if (item.place == "mega" || !item.folder) ActionRow(Icons.Forward, tr("Переместить", "Move", "Жылжыту")) { onOver(Over.Move(listOf(item))) }
    ActionRow(Icons.Trash, tr("Удалить", "Delete", "Жою"), true) { onOver(Over.Drop(listOf(item))) }
}
@Composable
private fun NameSheet(title: String, first: String, button: String, onClose: () -> Unit, /** The first name may stay. */ same: Boolean = false, onDone: (String) -> Unit) = Sheet(title, onClose) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf(first) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(260); focus.requestFocus() }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Field(name, { name = it.replace(Regex("[/\\\\\\n]"), "").take(75) }, tr("Название", "Name", "Атауы"), Modifier.weight(1f).focusRequester(focus)) }
    MainButton(button, Modifier.padding(top = 14.dp).fillMaxWidth(), name.isNotBlank() && (same || name.trim() != first)) { onDone(name); onClose() }
}
@Composable
private fun ShareSheet(store: StorageStore, item: Stored?, onClose: () -> Unit) = Sheet(if (item == null) tr("Ссылка на Диск", "A link to the Disk", "Дискіге сілтеме") else tr("Доступ по ссылке", "Access by a link", "Сілтеме арқылы қолжетім"), onClose) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var link by remember { mutableStateOf(if (item == null) store.kept("disk", null)?.share else item.link) }
    Text(if (item == null) tr("По ссылке видно всё, что сделал ИИ, без входа в аккаунт. Файлы, которые прислали вы, не видны.", "The link shows everything the AI made, without an account. Files you sent stay hidden.", "Сілтемемен ЖИ жасағанның бәрі аккаунтсыз көрінеді. Сіз жіберген файлдар көрінбейді.") else tr("Файл откроется у любого, кому вы отправите ссылку.", "Anyone you send the link to can open it.", "Сілтемені алған кез келген адам аша алады."), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
    val now = link
    androidx.compose.animation.AnimatedContent(now, label = "link") { ready -> Column(Modifier.padding(top = 14.dp).fillMaxWidth(), Arrangement.spacedBy(9.dp)) {
        if (ready == null) { if (store.busy) Box(Modifier.fillMaxWidth().height(46.dp), Alignment.Center) { Spinner(28.dp) } else MainButton(tr("Создать ссылку", "Create a link", "Сілтеме жасау"), Modifier.fillMaxWidth()) { store.share(item) { link = it } } }
        else {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.soft).padding(start = 15.dp), verticalAlignment = Alignment.CenterVertically) { Text(ready.removePrefix("https://"), Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); RoundButton(Icons.Copy, tr("Скопировать", "Copy", "Көшіру"), { copyText(context, ready) }, tint = p.accentText) }
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MainButton(tr("Закрыть доступ", "Turn off", "Қолжетімді жабу"), Modifier.weight(1f), quiet = true) { store.unshare(item) { link = null } }
                MainButton(tr("Отправить", "Send", "Жіберу"), Modifier.weight(1f)) { ChatFiles.shareText(context, ready) }
            }
        }
    } }
}
@Composable
private fun MoveSheet(store: StorageStore, items: List<Stored>, onClose: () -> Unit) = Sheet(tr("Куда переместить", "Move to", "Қайда жылжыту"), onClose) {
    val p = LocalPalette.current
    val place = items.first().place
    var problem by remember { mutableStateOf<String?>(null) }
    val folders by produceState<List<Triple<String, String, Int>>?>(null) { value = try { store.directions(place) } catch (error: WireError) { problem = error.message; null } }
    val all = folders
    if (all == null) { if (problem != null) Hint(null, problem) else Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { Spinner(30.dp) }; return@Sheet }
    val here = if (store.found == null) store.folder else items.first().parent
    // A folder does not go into itself or into what is inside it.
    val own = items.filter { it.folder }.map { it.id }.toSet()
    var closed = -1
    val open = all.filter { (id, _, depth) -> if (closed in 0 until depth) false else { closed = if (id in own) depth else -1; id !in own } }
    @Composable fun line(id: String?, name: String, depth: Int) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(15.dp)).clickable(id != here, role = Role.Button) { store.move(items, id); onClose() }.padding(start = (12 + depth.coerceAtMost(6) * 18).dp, end = 12.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Glyph(if (id == null) Lucide.Drive else Lucide.Folder, 21.dp, if (id == here) p.faint else p.accentText)
        Text(name, Modifier.weight(1f), color = if (id == here) p.faint else p.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (id == here) Text(tr("Сейчас здесь", "It is here", "Қазір осында"), color = p.faint, fontSize = 13.sp)
    }
    line(null, nameOfPlace(place), 0)
    for ((id, name, depth) in open) line(id, name, depth + 1)
    if (open.isEmpty()) Text(tr("Папок пока нет. Создайте папку кнопкой с плюсом.", "No folders yet. Create one with the plus button.", "Әзірге қалта жоқ. Плюс түймесімен жасаңыз."), Modifier.padding(12.dp), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
}
@Composable
private fun BuySheet(store: StorageStore, place: String, onClose: () -> Unit) {
    val shelf = store.kept(place, null) ?: return
    val p = LocalPalette.current
    val mega = place == "mega"
    Sheet(if (mega) tr("Мегадиск на ${shelf.days} дней", "Megadisk for ${shelf.days} days", "Мегадиск ${shelf.days} күнге") else tr("Ещё ${sizeText(shelf.step)} на Диске", "${sizeText(shelf.step)} more on the Disk", "Дискіге тағы ${sizeText(shelf.step)}"), onClose) {
        Text(when { mega && !shelf.verified -> tr("Сначала подтвердите почту в профиле.", "Confirm your email in the profile first.", "Алдымен профильде поштаны растаңыз."); mega && shelf.active -> tr("Срок прибавится к тому, что уже оплачено.", "The time is added to what is already paid.", "Мерзім төленген уақытқа қосылады."); mega -> tr("Файлы до 2 ГБ, папки внутри папок, ссылки для друзей и музыка в Слушальне.", "Files up to 2 GB, folders in folders, links for friends and music in Listening.", "2 ГБ-қа дейінгі файлдар, қалта ішіндегі қалта, достарға сілтеме және музыка."); else -> tr("Место добавляется навсегда.", "The space is added for good.", "Орын біржола қосылады.") }, color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        if (store.busy) Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(46.dp), Alignment.Center) { Spinner(28.dp) }
        else MainButton(tr("Оплатить: ", "Pay ", "Төлеу: ") + coins(shelf.price.toLong()), Modifier.padding(top = 16.dp).fillMaxWidth(), !mega || shelf.verified) { store.buy(place, onClose) }
    }
}
