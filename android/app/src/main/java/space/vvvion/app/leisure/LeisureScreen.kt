package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** The player of the app, for the screens that start music and show what plays. */
internal val LocalMusic = staticCompositionLocalOf<MusicStore?> { null }

/** Four rooms under one row of tabs. Each keeps what it has loaded while another one is on the screen. */
@Composable
internal fun LeisureScreen(store: LeisureStore, low: Dp) {
    val shown = LocalShown.current
    LaunchedEffect(shown, store.room) { if (shown) when (store.room) { "read" -> store.loadBooks(); "watch" -> store.loadVideos(); "listen" -> store.loadSound(); else -> store.games.load() } }
    Column(Modifier.fillMaxSize()) {
        SlidingTabs(listOf("read" to tr("Читальня", "Books", "Кітаптар"), "watch" to tr("Смотрельня", "Videos", "Бейнелер"), "listen" to tr("Слушальня", "Audio", "Аудио"), "play" to tr("Игры", "Games", "Ойындар")), store.room, Modifier.padding(horizontal = 12.dp).fillMaxWidth()) { store.room = it }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) { when (store.room) { "read" -> BooksRoom(store, low); "watch" -> VideosRoom(store, low); "listen" -> SoundRoom(store, low); else -> GamesRoom(store, low) } }
    }
    store.reading?.let { book -> key(book.id) { BookReader(store, book) { store.reading = null } } }
    store.watching?.let { video -> ClipScreen(video.embed, video.title) { store.watching = null } }
    if (store.games.open.isNotEmpty()) key(store.games.open) { GameWindow(store, store.games.open) { store.games.open = "" } }
}

@Composable
internal fun Chips(all: List<Pair<String, String>>, now: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) = Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp)) { for ((id, name) in all) Chip(name, id == now) { onPick(id) } }

/** Failed for good, still loading, or nothing here: said in the same way in every room. */
@Composable
internal fun RoomWait(trouble: String?, onAgain: () -> Unit) {
    if (trouble != null) Hint(tr("Не загрузилось", "Did not load", "Жүктелмеді"), trouble, action = tr("Повторить", "Try again", "Қайталау"), onAction = onAgain)
    else Box(Modifier.fillMaxWidth().height(180.dp), Alignment.Center) { Spinner(34.dp) }
}

// ---------- the reading room ----------

@Composable
private fun BooksRoom(store: LeisureStore, low: Dp) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf("") }
    var part by remember { mutableStateOf("all") }
    val all = store.books
    val parts = listOfNotNull("all" to tr("Все", "All", "Бәрі"), ("started" to tr("Читаю", "Reading", "Оқып жатырмын")).takeIf { all.orEmpty().any { it.started } }, ("mine" to tr("Мои", "Mine", "Менікі")).takeIf { all.orEmpty().any { it.mine } }, ("others" to tr("От друзей", "From friends", "Достардан")).takeIf { all.orEmpty().any { !it.mine && it.owner.isNotEmpty() } })
    val rows = all.orEmpty().filter { book -> (when (part) { "started" -> book.started; "mine" -> book.mine; "others" -> !book.mine && book.owner.isNotEmpty(); else -> true }) && words.trim().lowercase().split(' ').all { it in (book.title + " " + book.author).lowercase() } }
    Refreshable({ store.loadBooks() }, Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Adaptive(146.dp), Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(key = "top", span = { GridItemSpan(maxLineSpan) }) { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    if (all.orEmpty().size > 6) SearchField(words, { words = it.take(80) }, tr("Название или автор", "Title or author", "Атауы не авторы"), Modifier.weight(1f))
                    else Text(tr("EPUB, FB2, TXT и PDF до 20 МБ. Книги видны всем.", "EPUB, FB2, TXT and PDF up to 20 MB. Everyone sees them.", "EPUB, FB2, TXT және PDF, 20 МБ дейін. Кітапты бәрі көреді."), Modifier.weight(1f), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                    IconButton(Icons.Plus, tr("На полку", "Add", "Сөреге"), busy = store.sending != null) { host.pickFiles { store.put(it) } }
                }
                store.sending?.let { (name, gone) -> Column(Modifier.fillMaxWidth().plate(p, round = 18.dp).padding(14.dp), Arrangement.spacedBy(9.dp)) { Text(if (gone > 0f) name else tr("Читаю файл: ", "Reading: ", "Файл оқылуда: ") + name, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Bar(gone, p.accent) } }
                if (parts.size > 1) Chips(parts, part) { part = it }
            } }
            val last = all.orEmpty().filter { it.started && it.part < .995f }.maxByOrNull { it.part }
            if (part == "all" && words.isBlank() && last != null) item(key = "last", span = { GridItemSpan(maxLineSpan) }) { Continue(last, store.opening == last.id) { store.read(last) } }
            when {
                all == null -> item(key = "wait", span = { GridItemSpan(maxLineSpan) }) { RoomWait(store.booksTrouble) { scope.launch { store.loadBooks() } } }
                rows.isEmpty() -> item(key = "none", span = { GridItemSpan(maxLineSpan) }) { if (words.isBlank()) Hint(tr("Полка пуста", "The shelf is empty", "Сөре бос"), tr("Положите сюда первую книгу: её смогут читать все.", "Put the first book here: everyone will be able to read it.", "Алғашқы кітапты қойыңыз: оны бәрі оқи алады.")) else Hint(tr("Такой книги нет", "No such book", "Мұндай кітап жоқ"), tr("Попробуйте другое слово из названия.", "Try another word from the title.", "Атаудағы басқа сөзді байқап көріңіз.")) }
                else -> items(rows, key = { it.id }) { book -> BookCard(book, store.opening == book.id, { bookMenu(store, book, host) }) { store.read(book) } }
            }
        }
    }
}
private fun bookMenu(store: LeisureStore, book: ShelfBook, host: ChatHost) = HoldMenu(book.title, listOf(book.author, if (book.owner.isNotEmpty()) tr("От: ", "From: ", "Кімнен: ") + book.owner else "").filter { it.isNotEmpty() }.joinToString(", "), deeds = listOfNotNull(
    Deed(Lucide.Open, tr("Читать", "Read", "Оқу")) { store.read(book) },
    Deed(Icons.Share, tr("Поделиться ссылкой", "Share the link", "Сілтемемен бөлісу"), note = tr("Откроется наша читалка", "It opens our reader", "Біздің оқу бөлмесі ашылады")) { store.share(book) },
    Deed(Icons.Save, tr("Скачать файл", "Download the file", "Файлды жүктеп алу")) { host.download("$SITE/api/books/${book.id}", book.file.ifEmpty { book.title + "." + book.format }, "application/octet-stream") },
    if (book.started) Deed(Lucide.Undo, tr("Начать сначала", "Start over", "Басынан бастау")) { store.place(book.id, 0, 0f) } else null,
    if (store.canDrop(book)) Deed(Icons.Trash, tr("Убрать с полки", "Remove from the shelf", "Сөреден алып тастау"), true, tr("Убрать у всех? Нажмите ещё раз", "Remove for everyone? Tap again", "Барлығынан алынсын ба? Тағы басыңыз")) { store.drop(book) } else null,
))

@Composable
private fun BookCover(book: ShelfBook, modifier: Modifier, small: Boolean = false) {
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    val hue = remember(book.title) { book.title.fold(7) { sum, c -> (sum * 31 + c.code) % 360 }.toFloat() }
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color.hsl(hue, .38f, .36f), Color.hsl((hue + 38) % 360, .42f, .2f)))), Alignment.Center) {
        if (book.cover != null && pictures != null) AsyncImage(wire.picture(book.cover), null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (small) Glyph(Lucide.Open, 26.dp, Color.White.copy(alpha = .9f))
        else Text(book.title, Modifier.padding(14.dp), color = Color.White, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 6, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun BookCard(book: ShelfBook, busy: Boolean, menu: () -> HoldMenu, onOpen: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).holds(menu, onClick = onOpen), Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.68f), Alignment.Center) {
            BookCover(book, Modifier.fillMaxSize())
            Text(book.format.uppercase(), Modifier.align(Alignment.TopStart).padding(9.dp).clip(CircleShape).background(Color.Black.copy(alpha = .58f)).padding(horizontal = 9.dp, vertical = 4.dp), color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
            if (busy) Box(Modifier.size(58.dp).clip(CircleShape).background(p.elev), Alignment.Center) { Spinner(30.dp) }
        }
        if (book.part > .005f) Bar(book.part, p.accent, Modifier.height(5.dp))
        Column(Modifier.padding(horizontal = 2.dp)) {
            Text(book.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(book.author.ifEmpty { null }, if (book.minutes > 0) timeLeft(book.minutes) else null).joinToString(", ").ifEmpty { tr("Автор не указан", "Author not listed", "Авторы көрсетілмеген") }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
internal fun timeLeft(minutes: Int) = if (minutes < 60) tr("$minutes мин", "$minutes min", "$minutes мин") else tr("${minutes / 60} ч ${minutes % 60} мин", "${minutes / 60} h ${minutes % 60} min", "${minutes / 60} сағ ${minutes % 60} мин")
@Composable
private fun Continue(book: ShelfBook, busy: Boolean, onOpen: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().plate(p, p.accent, 24.dp).clickable(role = Role.Button, onClick = onOpen).padding(12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        BookCover(book, Modifier.width(62.dp).height(92.dp), true)
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Text(tr("Продолжить чтение", "Continue reading", "Оқуды жалғастыру"), color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
            Text(book.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Bar(book.part, p.accent, Modifier.height(5.dp))
            Text("${(book.part * 100).toInt()}%" + if (book.minutes > 0) tr(", осталось ", " read, left ", ", қалды ") + timeLeft(book.minutes) else "", color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
        }
        if (busy) Spinner(24.dp) else Glyph(Lucide.Next, 18.dp, p.faint)
    }
}

// ---------- the films ----------

@Composable
private fun VideosRoom(store: LeisureStore, low: Dp) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val pictures = LocalPictures.current
    var adding by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val all = store.videos
    Refreshable({ store.loadVideos() }, Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Adaptive(300.dp), Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (store.videosAdmin) item(key = "add", span = { GridItemSpan(maxLineSpan) }) { IconButton(Icons.Plus, tr("Добавить видео", "Add a video", "Бейне қосу"), Modifier.fillMaxWidth(), quiet = true) { adding = true } }
            when {
                all == null -> item(key = "wait", span = { GridItemSpan(maxLineSpan) }) { RoomWait(store.videosTrouble) { scope.launch { store.loadVideos() } } }
                all.isEmpty() -> item(key = "none", span = { GridItemSpan(maxLineSpan) }) { Hint(tr("Пока нечего смотреть", "Nothing to watch yet", "Әзірге көретін ештеңе жоқ"), tr("Новые видео появятся здесь.", "New videos will appear here.", "Жаңа бейнелер осында шығады.")) }
                else -> items(all, key = { it.id }) { video ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).holds({ HoldMenu(video.title, video.provider, deeds = listOfNotNull(Deed(Lucide.PlayFull, tr("Смотреть", "Watch", "Көру")) { store.watching = video }, shareDeed(context, video.embed), if (store.videosAdmin) Deed(Icons.Trash, tr("Убрать с полки", "Remove", "Алып тастау"), true, tr("Точно? Нажмите ещё раз", "Sure? Tap again", "Шынымен бе? Тағы басыңыз")) { store.dropVideo(video) } else null)) }) { store.watching = video }, Arrangement.spacedBy(9.dp)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1.78f).clip(RoundedCornerShape(22.dp)).background(p.soft), Alignment.Center) {
                            if (video.thumb.isNotEmpty() && pictures != null) AsyncImage(LocalWire.current.picture(video.thumb), null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)).border(1.dp, Color.White.copy(alpha = .35f), CircleShape), Alignment.Center) { Glyph(Icons.Play, 24.dp, Color.White) }
                        }
                        Text(video.title, Modifier.padding(horizontal = 4.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (store.videosMore) item(key = "more", span = { GridItemSpan(maxLineSpan) }) { IconButton(Lucide.Chevron, tr("Показать более ранние", "Show older ones", "Бұрынғысын көрсету"), Modifier.fillMaxWidth(), quiet = true, busy = loading) { loading = true; scope.launch { store.loadVideos(true); loading = false } } }
        }
    }
    if (adding) Sheet(tr("Новое видео", "New video", "Жаңа бейне"), { adding = false }) {
        var address by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(p.soft).padding(horizontal = 15.dp, vertical = 14.dp)) { Field(address, { address = it.take(500) }, tr("Ссылка YouTube, Rutube или VK Видео", "A YouTube, Rutube or VK Video link", "YouTube, Rutube не VK Видео сілтемесі"), Modifier.fillMaxWidth(), capital = false) }
        IconButton(Icons.Plus, tr("Добавить", "Add", "Қосу"), Modifier.padding(top = 12.dp).fillMaxWidth(), enabled = address.isNotBlank(), busy = busy) { busy = true; store.addVideo(address) { ok -> busy = false; if (ok) adding = false } }
    }
}
