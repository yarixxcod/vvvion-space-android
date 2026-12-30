package space.vvvion.app

import android.view.View
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private val KINDS = listOf("people", "chats", "ai", "projects", "files", "music", "posts", "books")
private const val FEW = 4
private fun kindName(kind: String) = when (kind) {
    "people" -> tr("Люди", "People", "Адамдар"); "chats" -> tr("Сообщения", "Messages", "Хабарламалар"); "ai" -> tr("ИИ-чаты", "AI chats", "ЖИ чаттары"); "projects" -> tr("Проекты", "Projects", "Жобалар")
    "files" -> tr("Файлы", "Files", "Файлдар"); "music" -> tr("Музыка", "Music", "Музыка"); "posts" -> tr("Лента", "Feed", "Таспа"); else -> tr("Книги и видео", "Books and videos", "Кітаптар мен видео")
}
private fun kindIcon(kind: String) = when (kind) { "people" -> Lucide.Person; "chats" -> Lucide.Bubble; "ai" -> Lucide.Robot; "projects" -> Lucide.Projects; "files" -> Icons.File; "music" -> Lucide.Music; "posts" -> Lucide.Paper; else -> Lucide.Book }
/** The names the site gives to the icons of its places (search-core.ts). An unknown one is a compass. */
internal fun placeIcon(name: String): ImageVector = when (name) {
    "ai" -> Lucide.Robot; "chat" -> Lucide.Bubble; "feed" -> Lucide.Paper; "projects" -> Lucide.Projects; "forge" -> Lucide.CodeTag; "studio" -> Lucide.Clapper; "disk" -> Lucide.Drive; "play", "book" -> Lucide.Book; "film" -> Lucide.Clapper
    "music" -> Lucide.Music; "game" -> Lucide.Cup; "bank" -> Lucide.Bank; "shop" -> Lucide.Bag; "settings" -> Lucide.Cog; "support" -> Lucide.Headset; "updates" -> Lucide.Info; "legal" -> Icons.File; else -> Lucide.Compass
}

/** The loupe: one field for people, chats, files, music and everything else, and the places of VVVion before anything is typed. */
@Composable
internal fun SearchScreen(store: SearchStore, people: PeopleStore, music: MusicStore?, /** An address or "act:…". */ onVisit: (String) -> Unit, onAsk: (String) -> Unit, onFolder: (Stored) -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val keys = LocalSoftwareKeyboardController.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    // What the search was opened for stands next to "Всё": the chosen one is never behind the edge of the screen.
    val kinds = remember { (listOf("", store.kind) + KINDS).distinct() }
    var who by remember { mutableStateOf<Person?>(null) }
    var artist by remember { mutableStateOf<String?>(null) }
    var shot by remember { mutableStateOf<Stored?>(null) }
    var film by remember { mutableStateOf<Stored?>(null) }
    LaunchedEffect(Unit) { if (store.query.isEmpty()) focus.requestFocus(); store.load() }
    // Sections that arrive above the last row would otherwise push the beginning of the answer off the screen.
    LaunchedEffect(store.kind, store.groups) { list.scrollToItem(0) }
    val words = remember(store.query, store.turned) { plainWords(store.turned.ifEmpty { store.query }) }

    fun download(item: Stored) = host.download(wire.picture(item.url.substringBefore('?') + "?dl=1"), item.name, item.file.mime)
    fun open(hit: Hit, around: List<Hit>) {
        store.keep(); keys?.hide()
        val file = hit.file
        when {
            hit.person != null -> who = hit.person
            hit.artist != null -> artist = hit.artist
            hit.song != null -> { val songs = around.mapNotNull { it.song }; host.play(songs, songs.indexOf(hit.song)) }
            file == null -> onVisit(hit.path)
            file.folder -> onFolder(file)
            file.picture -> shot = file
            file.file.video -> film = file
            file.sound -> { val songs = around.mapNotNull { it.file }.filter { it.sound }; host.play(songs.map { Song(it.id, wire.picture(it.url), it.name, "", "") }, songs.indexOf(file)) }
            docKind(file.name) != null && file.size <= DOC_BYTES -> host.look(wire.picture(file.url), file.name)
            else -> download(file)
        }
    }
    val songs = music?.let { rememberSongMenu(it) }
    fun hitMenu(hit: Hit, go: () -> Unit): HoldMenu? {
        val file = hit.file
        val person = hit.person
        return when {
            hit.song != null && songs != null -> songs.of(hit.song, emptyList(), false, go)
            person != null -> HoldMenu(person.name, hit.note, { Face(person.name, person.image, 48.dp, id = person.id) }, deeds = listOf(Deed(Lucide.Person, tr("Профиль", "Profile", "Профиль"), run = go), copyNameDeed(context, person.name)))
            file != null -> HoldMenu(hit.title, hit.note, { Badge(if (file.folder) Lucide.Folder else Icons.File, 46.dp, listOf(p.subtle, p.line), p.accentText) }, deeds = listOfNotNull(
                Deed(Icons.Eye, tr("Открыть", "Open", "Ашу"), run = go), if (file.folder) null else Deed(Icons.Save, tr("Сохранить в телефон", "Save to the phone", "Телефонға сақтау")) { download(file) }, copyNameDeed(context, hit.title)))
            hit.path.startsWith("/") -> placeMenu(context, hit.title, hit.note, hit.path, go)
            else -> HoldMenu(hit.title, hit.note, deeds = listOf(Deed(Lucide.Next, tr("Открыть", "Open", "Ашу"), run = go), copyNameDeed(context, hit.title)))
        }
    }

    Column(Modifier.fillMaxSize().background(p.bg), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IsleButton(Lucide.Left, tr("Закрыть поиск", "Close the search", "Іздеуді жабу"), { keys?.hide(); onClose() })
            Row(Modifier.weight(1f).height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(start = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Glyph(Lucide.Find, 18.dp, p.faint)
                Field(store.query, store::type, tr("Люди, чаты, файлы, музыка…", "People, chats, files, music…", "Адамдар, чаттар, файлдар…"), Modifier.weight(1f).focusRequester(focus), capital = false)
                if (store.query.isNotEmpty()) RoundButton(Icons.Close, tr("Очистить", "Clear", "Тазалау"), { store.type(""); focus.requestFocus() }) else Spacer(Modifier.width(12.dp))
            }
        }
        Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(7.dp)) {
            for (kind in kinds) {
                val on = store.kind == kind
                Box(Modifier.heightIn(min = 40.dp).clip(CircleShape).background(if (on) p.accent else p.soft).clickable(role = Role.Tab) { if (kind.isEmpty()) { if (!on) store.choose(store.kind) } else store.choose(kind) }.semantics { selected = on }.padding(horizontal = 16.dp), Alignment.Center) {
                    Text(if (kind.isEmpty()) tr("Всё", "All", "Бәрі") else kindName(kind), color = if (on) p.accentFg else p.fg, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(24.dp), Alignment.Center) { androidx.compose.animation.AnimatedVisibility(store.busy, enter = fadeIn(), exit = fadeOut()) { Spinner(18.dp) } }
        val typed = store.query.trim()
        val groups = store.groups
        LazyColumn(Modifier.widthIn(max = 760.dp).weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(10.dp, 0.dp, 10.dp, 96.dp)) {
            if (typed.length < 2) {
                if (store.recent.isNotEmpty()) {
                    item(key = "recent") { Head(tr("Недавнее", "Recent", "Соңғылары"), tr("Очистить", "Clear", "Тазалау")) { store.forget() } }
                    items(store.recent, key = { "r$it" }) { text -> Line(Lucide.Clock, text, "", emptyList(), menu = { HoldMenu(text, deeds = listOf(Deed(Lucide.Find, tr("Искать снова", "Search again", "Қайта іздеу")) { store.type(text) }, Deed(Lucide.Wand, tr("Спросить ИИ", "Ask the AI", "ЖИ-ден сұрау")) { onAsk(text) }, Deed(Icons.Close, tr("Убрать из недавнего", "Remove from recent", "Соңғылардан алып тастау")) { store.forget(text) })) }) { store.type(text) } }
                }
                if (store.start.isEmpty()) return@LazyColumn
                item(key = "go") { Head(tr("Перейти", "Go to", "Өту")) }
                item(key = "places") { Column { for (row in store.start.chunked(4)) Row(Modifier.fillMaxWidth()) {
                    for (place in row) Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).holds({ placeMenu(context, place.title, place.text, place.path) { keys?.hide(); onVisit(place.path) } }) { keys?.hide(); onVisit(place.path) }.padding(horizontal = 2.dp, vertical = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) {
                        Mark(placeIcon(place.icon), 50.dp)
                        Text(place.title, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                } } }
                return@LazyColumn
            }
            if (store.turned.isNotEmpty()) item(key = "turned") { Text(tr("Показано по запросу", "Showing results for", "Сұрау бойынша көрсетілді") + " «${store.turned}»", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = p.muted, fontSize = 14.sp) }
            if (store.places.isNotEmpty() && store.kind.isEmpty()) {
                item(key = "h-places") { Head(tr("Разделы и сервисы", "Sections and services", "Бөлімдер мен қызметтер")) }
                items(store.places, key = { "p" + it.id }) { place -> Line(placeIcon(place.icon), place.title, place.text, words, place.cover.ifEmpty { null }, menu = { placeMenu(context, place.title, place.text, place.path) { store.keep(); keys?.hide(); onVisit(place.path) } }) { store.keep(); keys?.hide(); onVisit(place.path) } }
            }
            for (group in groups.orEmpty()) {
                item(key = "h-" + group.kind) { Head(kindName(group.kind), if (store.kind.isEmpty() && group.items.size >= FEW) tr("Все", "All", "Барлығы") else null) { store.choose(group.kind) } }
                items(group.items, key = { group.kind + it.id }) { hit ->
                    val person = hit.person
                    if (person != null) Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).clip(RoundedCornerShape(18.dp)).holds({ hitMenu(hit) { open(hit, group.items) } }) { open(hit, group.items) }.padding(horizontal = 10.dp, vertical = 7.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Face(person.name, person.image, 46.dp, id = person.id); Names(hit.title, hit.note, words, Modifier.weight(1f)) }
                    else Line(if (hit.file?.folder == true) Lucide.Folder else if (hit.artist != null) Lucide.Person else if (hit.icon.isNotEmpty()) placeIcon(hit.icon) else kindIcon(group.kind), hit.title.ifEmpty { tr("Без названия", "Untitled", "Атаусыз") }, hit.note, words, hit.image, round = hit.artist != null || group.kind == "posts", play = hit.song != null, menu = { hitMenu(hit) { open(hit, group.items) } }) { open(hit, group.items) }
                }
            }
            if (store.kind.isEmpty()) item(key = "ask") {
                Row(Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 66.dp).clip(RoundedCornerShape(18.dp)).background(p.soft).clickable(role = Role.Button) { store.keep(); keys?.hide(); onAsk(typed) }.padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(p.accent), Alignment.Center) { Glyph(Lucide.Wand, 21.dp, p.accentFg) }
                    Column(Modifier.weight(1f)) { Text(tr("Спросить ИИ", "Ask the AI", "ЖИ-ден сұрау"), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp); Text(typed, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
            if (!store.busy && groups != null && groups.isEmpty() && store.places.isEmpty()) item(key = "none") {
                val broken = store.problem
                if (broken != null) Hint(tr("Поиск не ответил", "The search did not answer", "Іздеу жауап бермеді"), broken, action = tr("Повторить", "Try again", "Қайталау")) { store.again() }
                else Hint(tr("Ничего не нашлось", "Nothing found", "Ештеңе табылмады"), if (store.kind.isEmpty()) tr("Проверьте слово или спросите ИИ.", "Check the word or ask the AI.", "Сөзді тексеріңіз не ЖИ-ден сұраңыз.") else tr("Попробуйте искать везде.", "Try looking everywhere.", "Барлық жерден іздеп көріңіз."), action = if (store.kind.isEmpty()) null else tr("Искать везде", "Look everywhere", "Барлық жерден іздеу")) { store.choose(store.kind) }
            }
        }
    }
    who?.let { person -> PersonSheet(people, Author(person, false, false)) { who = null } }
    artist?.let { name -> if (music != null) ArtistSheet(music, name, { openAddress(context, it) }) { artist = null } }
    shot?.let { item -> FullPicture(listOf(wire.picture(item.url)), 0, { download(item) }) { shot = null } }
    film?.let { item -> VideoScreen(item.file, { download(item) }) { film = null } }
}

private fun copyNameDeed(context: android.content.Context, name: String) = Deed(Icons.Copy, tr("Скопировать название", "Copy the name", "Атауын көшіру")) { copyText(context, name) }
private fun placeMenu(context: android.content.Context, title: String, note: String, path: String, go: () -> Unit) = HoldMenu(title, note, deeds = listOfNotNull(Deed(Lucide.Next, tr("Открыть", "Open", "Ашу"), run = go)) +
    if (path.startsWith("/")) listOfNotNull(homeDeed(context, title, SITE + path), shareDeed(context, SITE + path), copyDeed(context, SITE + path)) else emptyList())

@Composable
private fun Head(text: String, action: String? = null, onAction: () -> Unit = {}) = Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    val p = LocalPalette.current
    Text(text, Modifier.semantics { heading() }, color = p.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    if (action != null) Text(action, Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 12.dp, vertical = 11.dp), color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
}
@Composable
private fun Mark(icon: ImageVector, size: androidx.compose.ui.unit.Dp, image: String? = null, round: Boolean = false) {
    val p = LocalPalette.current
    val loader = LocalPictures.current
    Box(Modifier.size(size).clip(if (round) CircleShape else RoundedCornerShape(size * .32f)).background(p.accent.copy(alpha = .16f)), Alignment.Center) {
        Glyph(icon, size * .43f, p.accentText)
        if (image != null && loader != null) AsyncImage(LocalWire.current.picture(image), null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}
@Composable
private fun Names(title: String, note: String, words: List<String>, modifier: Modifier) = Column(modifier) {
    val p = LocalPalette.current
    val shown = remember(title, note, words, p) { listOf(title, note).map { text -> buildAnnotatedString { append(text); for (mark in marksOf(text, words)) addStyle(SpanStyle(color = p.accentText, fontWeight = FontWeight.SemiBold), mark.first, mark.last + 1) } } }
    Text(shown[0], fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (note.isNotEmpty()) Text(shown[1], Modifier.padding(top = 1.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
@Composable
private fun Line(icon: ImageVector, title: String, note: String, words: List<String>, image: String? = null, round: Boolean = false, play: Boolean = false, menu: (() -> HoldMenu?)? = null, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).clip(RoundedCornerShape(18.dp)).holds(menu, onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        val p = LocalPalette.current
        Mark(icon, 46.dp, image, round)
        Names(title, note, words, Modifier.weight(1f))
        Glyph(if (play) Icons.Play else Lucide.Next, if (play) 15.dp else 17.dp, p.faint)
    }

/** The search over whatever is on the screen: a chat, the feed or a page of the site. Nothing under it moves. */
internal class SearchLayer(private val activity: MainActivity, private val root: FrameLayout, private val look: () -> ChatDesk, private val doors: ChatHost, private val music: () -> MusicStore, private val visit: (String) -> Unit, private val moved: () -> Unit) {
    val view = ComposeView(activity)
    var opened by mutableStateOf(false); private set
    /** It is fading away. Until the end of that it is still open, yet a new tap on the loupe has to bring it back. */
    private var closing = false
    private var round by mutableIntStateOf(0)
    private val desk get() = look()

    init {
        view.visibility = View.GONE
        view.setContent { if (opened) ChatTheme(desk.palette, desk.pictures, desk.wire) {
            // What is opened from here takes the place of the search.
            val host = remember { ChatHost({ close(); doors.open(it) }, doors.pickFiles, doors.pickPhotos, doors.askMicrophone, doors.askCamera, doors.look, doors.settings, doors.account, doors.edit, doors.allowNotices, doors.call, doors.play, doors.download, doors.askAi, doors.talk, { close(); doors.gift(it) }) }
            CompositionLocalProvider(LocalHost provides host, LocalVoice provides desk.voice) { Box(Modifier.fillMaxSize().tapBuzz(activity)) {
                key(round) { SearchScreen(desk.search, desk.people, music(), { path -> close(); visit(path) }, { text -> close(); visit("/"); desk.ai.freshIfKept(); desk.ai.say(text) }, { folder -> close(); visit("/disk"); desk.storage.reveal(folder) }, ::close) }
            } }
        } }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
    }
    /** [kind]: what is looked for first; empty: everything. */
    fun open(kind: String = "") {
        if (opened && !closing) { view.bringToFront(); return }
        view.animate().cancel()
        closing = false
        desk.search.begin(kind)
        round++
        opened = true
        view.visibility = View.VISIBLE
        view.bringToFront()
        if (activity.animationsOn()) {
            view.alpha = 0f; view.translationY = 14 * activity.resources.displayMetrics.density
            view.animate().alpha(1f).translationY(0f).setDuration(190).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        } else { view.alpha = 1f; view.translationY = 0f }
        moved()
    }
    fun close() {
        if (!opened || closing) return
        closing = true
        androidx.core.view.WindowCompat.getInsetsController(activity.window, view).hide(androidx.core.view.WindowInsetsCompat.Type.ime())
        fun end() { closing = false; view.visibility = View.GONE; view.alpha = 1f; opened = false; moved() }
        if (activity.animationsOn()) view.animate().alpha(0f).setDuration(140).withEndAction(::end).start() else end()
    }
    fun back(): Boolean {
        if (!opened || closing) return false
        if (desk.search.query.isNotEmpty()) desk.search.clear() else close()
        return true
    }
    fun dispose() { view.disposeComposition(); root.removeView(view) }
}
