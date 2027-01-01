package space.vvvion.app

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun postTime(at: Long) = if (at <= 0) "" else SimpleDateFormat(if (dayKey(at) / 1000 == dayKey(System.currentTimeMillis()) / 1000) "d MMM, HH:mm" else "d MMM yyyy", Locale(chatLang())).format(Date(at))

/** The feed: search, three orders, filters and the posts themselves. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedScreen(store: FeedStore, people: PeopleStore, keyboard: Boolean) {
    val p = LocalPalette.current
    val list = rememberLazyListState()
    var filters by remember { mutableStateOf(false) }
    val filter = store.filter
    LaunchedEffect(Unit) { store.start() }
    LaunchedEffect(store.toTop) { if (store.toTop > 0) list.animateScrollToItem(0) }
    val end by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 5 } }
    LaunchedEffect(end, store.posts?.size, store.hasMore) { if (end && store.hasMore) store.more() }
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(store.posts) { store.readLater() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(start = 15.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Glyph(Lucide.Find, 17.dp, p.faint)
                Field(filter.query, { store.narrow(filter.copy(query = it.take(160))) }, tr("Поиск или #тег", "Search or #tag", "Іздеу немесе #тег"), Modifier.weight(1f), capital = false)
                if (filter.query.isNotEmpty()) RoundButton(Icons.Close, tr("Очистить", "Clear", "Тазалау"), { store.narrow(filter.copy(query = "")) }) else Spacer(Modifier.width(12.dp))
            }
            AccentButton(Icons.Plus, tr("Написать пост", "Write a post", "Жазба жазу"), { store.writing = true })
        }
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            SlidingTabs(listOf("newest" to tr("Новые", "Latest", "Жаңа"), "likes" to tr("Популярные", "Popular", "Танымал"), "replies" to tr("Обсуждаемые", "Discussed", "Талқыда")), filter.sort, Modifier.weight(1f)) { store.narrow(filter.copy(sort = it)) }
            IsleButton(Lucide.Sliders, tr("Фильтры ленты", "Feed filters", "Таспа сүзгілері"), { filters = !filters }, on = filters || filter.narrow) { if (filter.narrow) Dot() }
        }
        AnimatedVisibility(filters, enter = expandVertically(Motion.firm()) + fadeIn(), exit = shrinkVertically(Motion.firm()) + fadeOut()) { Filters(filter, store::narrow) }
        Refreshable({ store.refresh(); kotlinx.coroutines.delay(60); androidx.compose.runtime.snapshotFlow { store.loading }.first { !it } }, Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
            val posts = store.posts
            if (posts == null && store.problem == null) LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = false) { items(3) { Skeleton(it) } }
            else LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 6.dp, bottom = if (keyboard) 20.dp else 104.dp + LocalDock.current)) {
                if (store.problem != null) item(key = "problem") { Hint(if (posts == null) tr("Лента не загрузилась", "The feed did not load", "Таспа жүктелмеді") else null, store.problem, action = tr("Повторить", "Try again", "Қайталау")) { store.refresh() } }
                if (store.later.isNotEmpty()) item(key = "later") { LaterBar(store.later, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { waiting = true } }
                items(posts.orEmpty(), key = { it.id }, contentType = { "post" }) { post ->
                    Column(Modifier.animateItem(androidx.compose.animation.core.tween(220), Motion.firm(), androidx.compose.animation.core.tween(160))) {
                        PostView(store, people, post) { store.open(post.id) }
                        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(p.hair))
                    }
                }
                if (posts != null && posts.isEmpty() && store.problem == null && !store.loading) item(key = "empty") {
                    if (filter.query.isNotEmpty() || filter.narrow) Hint(tr("Записей нет", "No matching posts", "Жазбалар жоқ"), tr("Измените поиск или фильтры.", "Change the search or the filters.", "Іздеуді не сүзгілерді өзгертіңіз."), action = tr("Сбросить", "Reset", "Тазарту")) { store.narrow(FeedFilter()) }
                    else Hint(tr("Пока тихо", "Nothing here yet", "Әзірге тыныш"), tr("Первая запись может быть вашей.", "Why not write the first post?", "Алғашқы жазба сіздікі болсын."), action = tr("Написать", "Write", "Жазу")) { store.writing = true }
                }
                if (store.loadingMore) item(key = "more") { Box(Modifier.fillMaxWidth().padding(18.dp), Alignment.Center) { Spinner() } }
            }
        }
    }
    if (store.writing) PostEditor(store, null) { store.writing = false }
    if (waiting) LaterSheet(tr("Отложенные записи", "Scheduled posts", "Кейінге қалдырылған жазбалар"), tr("Опубликовать сейчас", "Publish now", "Қазір жариялау"), store.later, { waiting = false }, null, store::changeLater)
}

/** Tabs whose mark slides from one to another. */
@Composable
internal fun SlidingTabs(tabs: List<Pair<String, String>>, current: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    val at by androidx.compose.animation.core.animateFloatAsState(tabs.indexOfFirst { it.first == current }.toFloat(), Motion.firm(), label = "tab")
    BoxWithConstraints(modifier.height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(4.dp)) {
        val step = maxWidth / tabs.size
        if (at > -.99f) Box(Modifier.offset(x = step * at).width(step).fillMaxHeight().clip(RoundedCornerShape(19.dp)).background(androidx.compose.ui.graphics.lerp(p.isle, p.wash, if (p.light) .3f else .25f)))
        Row(Modifier.fillMaxSize()) { for ((id, name) in tabs) {
            val ink by animateColorAsState(if (id == current) p.fg else p.muted, label = "tab ink")
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(19.dp)).clickable(role = Role.Tab) { onPick(id) }.semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = id == current }, Alignment.Center) { Text(name, color = ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } }
    }
}

@Composable
private fun Filters(filter: FeedFilter, onChange: (FeedFilter) -> Unit) {
    val p = LocalPalette.current
    var picking by remember { mutableStateOf("") }
    @Composable fun line(title: String, content: @Composable RowScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(title, color = p.muted, fontSize = 13.sp, lineHeight = 16.sp); Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), content = content) }
    val day = SimpleDateFormat("d MMM yyyy", Locale(chatLang()))
    Column(Modifier.padding(horizontal = 12.dp).padding(top = 10.dp).fillMaxWidth().isle(p, RoundedCornerShape(24.dp)).padding(14.dp), Arrangement.spacedBy(12.dp)) {
        line(tr("Период", "Period", "Кезең")) {
            Choice(if (filter.after > 0) tr("С", "From", "Бастап") + " " + day.format(Date(filter.after)) else tr("С даты", "From date", "Басталу күні"), filter.after > 0) { picking = "after" }
            // The end of the period is kept as the midnight after it.
            Choice(if (filter.before > 0) tr("По", "Through", "Дейін") + " " + day.format(Date(filter.before - 1)) else tr("По дату", "Through date", "Аяқталу күні"), filter.before > 0) { picking = "before" }
        }
        line(tr("Минимум лайков", "Minimum likes", "Ұнатулардың ең азы")) { for (n in listOf(0, 1, 5, 10, 25, 100)) Choice(if (n == 0) tr("Любое", "Any", "Кез келген") else "$n+", filter.minLikes == n) { onChange(filter.copy(minLikes = n)) } }
        line(tr("Порядок", "Order", "Тәртіп")) { for ((id, name) in listOf("newest" to tr("Сначала новые", "Newest first", "Алдымен жаңалары"), "oldest" to tr("Сначала старые", "Oldest first", "Алдымен ескілері"), "likes" to tr("Больше лайков", "Most liked", "Көп ұнатылған"), "replies" to tr("Больше ответов", "Most replies", "Жауабы көп"))) Choice(name, filter.sort == id) { onChange(filter.copy(sort = id)) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Choice(tr("Мне понравилось", "Liked by me", "Маған ұнағандар"), filter.liked) { onChange(filter.copy(liked = !filter.liked)) }
            Spacer(Modifier.weight(1f))
            if (filter.narrow) Text(tr("Сбросить всё", "Reset all", "Бәрін тазарту"), Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onChange(FeedFilter(query = filter.query)) }.padding(horizontal = 10.dp, vertical = 11.dp), color = p.accentText, fontSize = 14.sp)
        }
    }
    if (picking.isNotEmpty()) FilterDay({ picking = "" }) { at ->
        val next = if (picking == "after") filter.copy(after = at) else filter.copy(before = if (at > 0) Calendar.getInstance().run { timeInMillis = at; add(Calendar.DAY_OF_YEAR, 1); timeInMillis } else 0)
        // A period that ends before it starts would only be refused.
        onChange(if (next.after > 0 && next.before > 0 && next.after >= next.before) if (picking == "after") next.copy(before = 0) else next.copy(after = 0) else next)
        picking = ""
    }
}
@Composable
private fun Choice(text: String, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    val back by animateColorAsState(if (on) p.tint else p.soft, label = "choice")
    Box(Modifier.springy(touch, .95f).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(back).border(1.dp, if (on) p.edge else p.hair, RoundedCornerShape(20.dp)).clickable(touch, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), Alignment.Center) { Text(text, color = if (on) p.accentText else p.fg, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1) }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterDay(onClose: () -> Unit, onPick: (Long) -> Unit) {
    val p = LocalPalette.current
    val state = rememberDatePickerState()
    val colors = DatePickerDefaults.colors(containerColor = p.elev)
    DatePickerDialog(onClose, {
        MainButton(tr("Готово", "Done", "Дайын"), Modifier.padding(end = 12.dp, bottom = 12.dp)) {
            // The picker answers with a midnight of Greenwich; the feed wants the midnight of this place.
            onPick(state.selectedDateMillis?.let { utc -> val there = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = utc }; Calendar.getInstance().run { clear(); set(there.get(Calendar.YEAR), there.get(Calendar.MONTH), there.get(Calendar.DAY_OF_MONTH)); timeInMillis } } ?: 0L)
        }
    }, dismissButton = { MainButton(tr("Очистить", "Clear", "Тазалау"), Modifier.padding(bottom = 12.dp), quiet = true) { onPick(0) } }, colors = colors) { DatePicker(state, colors = colors, title = null) }
}

@Composable
private fun Skeleton(index: Int) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(14.dp).shimmer(), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Box(Modifier.size(40.dp).clip(CircleShape).background(p.soft)); Box(Modifier.width(130.dp).height(14.dp).clip(CircleShape).background(p.soft)) }
        if (index == 0) Box(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(20.dp)).background(p.soft))
        for (part in listOf(1f, .92f, .6f)) Box(Modifier.fillMaxWidth(part).height(13.dp).clip(CircleShape).background(p.soft))
    }
}

/** The face of an author with the ring and the marks. A touch opens the profile; nothing here is cut to a circle, or the marks would lose their edges. */
@Composable
internal fun AuthorFace(author: Author, size: Dp, onClick: (() -> Unit)? = null) {
    val label = tr("Профиль", "Profile", "Профиль") + " " + author.who.name
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(Modifier.size(size + 8.dp).then(if (onClick != null) Modifier.springy(touch, .92f).clickable(touch, null, role = Role.Button, onClick = onClick).semantics { contentDescription = label } else Modifier), Alignment.Center) {
        faceRing(author.admin, author.premium)?.let { Box(Modifier.size(size + 6.dp).border(2.dp, it, CircleShape)) }
        Box(Modifier.size(size)) { Face(author.who.name, author.who.image, size); FaceBadges(author.admin, author.premium, size) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PostView(store: FeedStore, people: PeopleStore, post: Post, whole: Boolean = false, replyTo: String? = null, onOpen: (() -> Unit)?) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    var person by remember { mutableStateOf(false) }
    val small = post.parentId != null
    fun like() { haptic.performHapticFeedback(if (post.liked) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress); store.like(post) }
    Column(Modifier.fillMaxWidth().combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = tr("Действия", "Actions", "Әрекеттер"), onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }) { }.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            AuthorFace(post.author, if (small) 30.dp else 38.dp) { person = true }
            Column(Modifier.weight(1f)) {
                Text(post.author.who.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (replyTo != null) Text(tr("Ответ для", "Reply to", "Жауап:") + " " + replyTo, color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(postTime(post.at), color = p.muted, fontSize = 13.sp, lineHeight = 16.sp)
        }
        if (post.nodes != null || !post.text.isNullOrBlank()) PostBody(post.text, post.nodes, whole)
        PostMedia(store, post) { if (!post.liked) store.like(post, true); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        for (card in post.cards) PostCardView(card)
        Row(Modifier.offset(x = (-10).dp), verticalAlignment = Alignment.CenterVertically) {
            LikeButton(post, ::like)
            if (!small) Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).clickable(onOpen != null, role = Role.Button) { onOpen?.invoke() }.semantics { contentDescription = tr("Ответы", "Replies", "Жауаптар") + ": ${post.replies}" }.padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Glyph(Lucide.Bubble, 18.dp, p.muted); Rolling(post.replies, p.muted) }
            RoundButton(Lucide.ShareAll, tr("Поделиться записью", "Share the post", "Жазбамен бөлісу"), { share(store, post) })
            Spacer(Modifier.weight(1f))
            RoundButton(Lucide.Dots, tr("Действия с записью", "Post actions", "Жазба әрекеттері"), { menu = true }, Modifier.offset(x = 10.dp))
        }
    }
    if (menu) PostMenu(store, post) { menu = false }
    if (person) PersonSheet(people, post.author) { person = false }
}

@Composable
private fun LikeButton(post: Post, onClick: () -> Unit) {
    val p = LocalPalette.current
    val red = Color(0xFFE8385F)
    val tint by animateColorAsState(if (post.liked) red else p.muted, label = "like")
    val jump = remember { androidx.compose.animation.core.Animatable(1f) }
    var before by remember { mutableStateOf(post.liked) }
    LaunchedEffect(post.liked) { if (post.liked && !before) { jump.snapTo(.55f); jump.animateTo(1f, androidx.compose.animation.core.spring(.36f, 520f)) }; before = post.liked }
    Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = tr("Нравится", "Likes", "Ұнатулар") + ": ${post.likes}" }.padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Glyph(if (post.liked) Icons.Heart else Icons.HeartLine, 19.dp, tint, Modifier.scale(jump.value))
        Rolling(post.likes, tint)
    }
}

/** Photos and videos as an album, then files. A double tap on a photo is a like. */
@Composable
private fun PostMedia(store: FeedStore, post: Post, onHeart: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val host = LocalHost.current
    val shots = post.files.filter { it.picture || it.video }
    val rest = post.files - shots.toSet()
    val pictures = shots.filter { it.picture }
    var picture by remember { mutableStateOf<Int?>(null) }
    var video by remember { mutableStateOf<ChatFile?>(null) }
    var beat by remember { mutableIntStateOf(0) }
    if (shots.isNotEmpty()) Box(contentAlignment = Alignment.Center) {
        val open = { file: ChatFile -> if (file.video) video = file else picture = pictures.indexOf(file) }
        val heart: () -> Unit = { onHeart(); beat++ }
        if (shots.size == 1) {
            var ratio by remember(post.id) { mutableFloatStateOf(1.2f) }
            ShotTile(shots[0], Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.72f, 2f)).clip(RoundedCornerShape(20.dp)), null, false, { }, { ratio = it }, heart) { open(shots[0]) }
        } else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)), Arrangement.spacedBy(3.dp)) {
            var from = 0
            for (count in albumRows(shots.size)) {
                val line = shots.subList(from, minOf(shots.size, from + count))
                from += count
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { for (file in line) ShotTile(file, Modifier.weight(1f).aspectRatio(when (count) { 1 -> 1.6f; 2 -> 1f; else -> .86f }), null, false, { }, { }, heart) { open(file) } }
            }
        }
        Heart(beat)
    }
    for (file in rest) FileLine(file.name, sizeText(file.size), if (docKind(file.name) != null) ({ host.look(wire.picture(file.url.orEmpty()), file.name) }) else null) { store.scope.launch { save(context, wire, file) } }
    picture?.let { first -> FullPicture(pictures.map { fileAddress(wire, it) }, first, { at -> store.scope.launch { save(context, wire, pictures[at]) } }) { picture = null } }
    video?.let { file -> VideoScreen(file, { store.scope.launch { save(context, wire, file) } }) { video = null } }
}

/** A file in a line: its type, the name, the eye if it can be looked at, and what else can be done with it. */
@Composable
internal fun FileLine(name: String, note: String, onLook: (() -> Unit)?, action: androidx.compose.ui.graphics.vector.ImageVector = Icons.Save, change: Boolean = false, onAction: (() -> Unit)?) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(16.dp)).clickable(onLook != null || onAction != null, role = Role.Button) { (onLook ?: onAction)?.invoke() }.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(p.tint), Arrangement.Center, Alignment.CenterHorizontally) {
            Glyph(Icons.File, 16.dp, p.accentText)
            Text(name.substringAfterLast('.', "").take(4).uppercase(), color = p.accentText, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) { Text(name, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis); if (note.isNotEmpty()) Text(note, color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace) }
        if (onLook != null) RoundButton(if (change) Icons.Edit else Icons.Eye, (if (change) tr("Изменить", "Edit", "Өзгерту") else tr("Посмотреть", "View", "Қарау")) + ": " + name, onLook, tint = p.accentText)
        if (onAction != null) RoundButton(action, (if (action === Icons.Save) tr("Скачать", "Download", "Жүктеу") else tr("Убрать", "Remove", "Алып тастау")) + ": " + name, onAction)
    }
}

@Composable
private fun PostCardView(card: PostCard) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val pictures = LocalPictures.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val scope = rememberCoroutineScope()
    var play by remember { mutableStateOf(false) }
    val site = "https://vvvion.space" + card.path
    if (card.kind == "video") Box(Modifier.fillMaxWidth().aspectRatio(1.78f).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(p.wash.copy(alpha = .35f), p.ok.copy(alpha = .2f)))).clickable(role = Role.Button) { if (card.embed != null) play = true else host.open(site) }, Alignment.Center) {
        if (card.thumb != null && pictures != null) AsyncImage(card.thumb, null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = .92f)), Alignment.Center) { Glyph(Icons.Play, 25.dp, Color.Black) }
        Text(card.title, Modifier.align(Alignment.BottomStart).padding(10.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 11.dp, vertical = 4.dp), color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    else if (card.kind == "file") FileLine(card.title, card.note, if (docKind(card.title) != null) ({ host.look("$site&proxy=1", card.title) }) else null) { scope.launch { save(context, wire, ChatFile("mega" + card.id, card.title, "", 0, url = card.path)) } }
    else Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(16.dp)).clickable(role = Role.Button) { host.open(site) }.padding(13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Glyph(if (card.kind == "book") Lucide.Book else Lucide.Paper, 22.dp, p.accentText)
        Column { Text(card.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis); if (card.note.isNotEmpty()) Text(card.note, color = p.muted, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1) }
    }
    if (play && card.embed != null) ClipScreen(card.embed, card.title) { play = false }
}

/** A clip of YouTube, RuTube or VK in its own player. It knows nothing of the account. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ClipScreen(address: String, title: String, onClose: () -> Unit) {
    val voice = LocalVoice.current
    val context = LocalContext.current
    val host = Regex("^https://([a-z0-9.-]+)/").find(address)?.groupValues?.get(1).orEmpty()
    if (!Regex("(^|\\.)(youtube\\.com|youtube-nocookie\\.com|rutube\\.ru|vk\\.com|vk\\.ru|vkvideo\\.ru)$").containsMatchIn(host)) { LaunchedEffect(Unit) { openAddress(context, address); onClose() }; return }
    LaunchedEffect(Unit) { voice.stop() }
    // The whole screen: the player gives its own view, and the phone turns to the side by itself.
    var whole by remember { mutableStateOf<Pair<android.view.View, android.webkit.WebChromeClient.CustomViewCallback>?>(null) }
    val activity = remember(context) { var one = context; while (one is android.content.ContextWrapper && one !is android.app.Activity) one = one.baseContext; one as? android.app.Activity }
    DisposableEffect(whole != null) { if (whole != null) activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; onDispose { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
    whole?.let { (view, back) -> Dialog({ back.onCustomViewHidden(); whole = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { AndroidView({ android.widget.FrameLayout(it).apply { (view.parent as? android.view.ViewGroup)?.removeView(view); addView(view) } }, Modifier.fillMaxSize().background(Color.Black)) } }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(Icons.Close, tr("Закрыть", "Close", "Жабу"), onClose, tint = Color.White); Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val web = remember { WebView(context).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.run { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false; mediaPlaybackRequiresUserGesture = false }
                    webChromeClient = object : android.webkit.WebChromeClient() { override fun onShowCustomView(view: android.view.View, back: CustomViewCallback) { whole = view to back }; override fun onHideCustomView() { whole = null } }
                    webViewClient = object : WebViewClient() { override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean { if (request.isForMainFrame && request.hasGesture()) openAddress(context, request.url.toString()); return request.isForMainFrame } }
                    loadDataWithBaseURL("https://vvvion.space/", "<!doctype html><meta name=viewport content='width=device-width'><style>html,body,iframe{margin:0;border:0;width:100%;height:100%;background:#000}</style><iframe src='${htmlText(address)}' allow='autoplay;encrypted-media;picture-in-picture;fullscreen' allowfullscreen referrerpolicy='strict-origin-when-cross-origin'></iframe>", "text/html", "utf-8", null)
                } }
                DisposableEffect(web) { onDispose { web.destroy() } }
                AndroidView({ web }, Modifier.fillMaxWidth().aspectRatio(1.78f))
            }
        }
    }
}

private fun share(store: FeedStore, post: Post) { store.sharing(post) }

@Composable
private fun PostMenu(store: FeedStore, post: Post, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("spam") }
    var comment by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Sheet(if (report) tr("Пожаловаться", "Report", "Шағымдану") else null, onClose) {
        if (report) {
            for ((id, name) in listOf("spam" to tr("Спам", "Spam", "Спам"), "abuse" to tr("Оскорбления и травля", "Insults and harassment", "Қорлау және қудалау"), "fraud" to tr("Мошенничество", "Fraud", "Алаяқтық"), "impersonation" to tr("Выдача себя за другого", "Impersonation", "Өзін басқа адам ретінде көрсету"),
                "banned" to tr("Запрещённый контент", "Forbidden content", "Тыйым салынған контент"), "threat" to tr("Угрозы", "Threats", "Қоқан-лоққы"), "rules" to tr("Нарушение правил", "Breaking the rules", "Ережені бұзу"), "other" to tr("Другое", "Other", "Басқа")))
                ActionRow(if (reason == id) Icons.Check else Lucide.Ring, name) { reason = id }
            Row(Modifier.padding(vertical = 10.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp)).padding(horizontal = 15.dp, vertical = 12.dp)) { Field(comment, { comment = it.take(500) }, tr("Комментарий", "Comment", "Түсініктеме"), Modifier.weight(1f), lines = 4) }
            MainButton(tr("Отправить", "Send", "Жіберу"), Modifier.fillMaxWidth(), !busy) { busy = true; scope.launch { try { store.report(post, reason, comment); context.toast(tr("Жалоба отправлена", "The report was sent", "Шағым жіберілді")); onClose() } catch (error: WireError) { context.toast(error.message.orEmpty()); busy = false } } }
            return@Sheet
        }
        ActionRow(Lucide.ShareAll, tr("Поделиться", "Share", "Бөлісу")) { share(store, post); onClose() }
        ActionRow(Icons.Copy, tr("Скопировать ссылку", "Copy the link", "Сілтемені көшіру")) { store.scope.launch { try { copyText(context, store.link(post)); context.toast(tr("Ссылка на запись скопирована", "Post link copied", "Жазба сілтемесі көшірілді")) } catch (error: WireError) { context.toast(error.message.orEmpty()) } }; onClose() }
        val words = remember(post) { post.text ?: postWords(post.nodes.orEmpty()) }
        if (words.isNotBlank()) ActionRow(Icons.Copy, tr("Скопировать текст", "Copy the text", "Мәтінді көшіру")) { copyText(context, words); onClose() }
        if (!post.mine) ActionRow(Icons.Flag, tr("Пожаловаться", "Report", "Шағымдану")) { report = true }
        else ActionRow(Icons.Trash, if (sure) tr("Нажмите ещё раз, чтобы удалить", "Tap again to delete", "Жою үшін тағы басыңыз") else tr("Удалить", "Delete", "Жою"), true) { if (sure) { store.delete(post); onClose() } else sure = true }
    }
}

/** Who wrote it: the card of a person, as on the site. */
@Composable
internal fun PersonSheet(people: PeopleStore, author: Author, onClose: () -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val card by produceState<org.json.JSONObject?>(null, author.who.id) { value = try { people.wire.post("/circle/act", body("action" to "person", "personId" to author.who.id)).optJSONObject("person") } catch (_: WireError) { null } }
    val friend = people.friends.any { it.id == author.who.id }
    val me = people.me?.id == author.who.id
    var asked by remember { mutableStateOf(false) }
    Sheet(null, onClose) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            AuthorFace(author, 88.dp)
            Text(author.who.name, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
            card?.text("handle")?.let { Text("@$it", color = p.accentText, fontSize = 15.sp) }
            val about = listOfNotNull(if (author.admin) tr("Администратор", "Administrator", "Әкімші") else null, if (author.premium) "Premium" else null, card?.optInt("care")?.let(::careTitle), card?.text("city"), card?.text("country"))
            if (about.isNotEmpty()) Text(about.joinToString(" · "), color = p.muted, fontSize = 14.sp)
            card?.optString("joinedAt")?.let(::serverTime)?.takeIf { it > 0 }?.let { Text(tr("В VVVion с", "On VVVion since", "VVVion-да") + " " + SimpleDateFormat("LLLL yyyy", Locale(chatLang())).format(Date(it)), color = p.muted, fontSize = 13.sp) }
        }
        val gifts = card?.optJSONArray("gifts").each { it.optString("title") to it.optInt("count") }
        if (gifts.isNotEmpty()) { Text(tr("Подарки", "Gifts", "Сыйлықтар"), Modifier.padding(top = 16.dp, bottom = 8.dp), color = p.muted, fontSize = 13.sp); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp)) { for ((title, count) in gifts) Text(if (count > 1) "$title × $count" else title, Modifier.clip(CircleShape).background(p.soft).border(1.dp, p.hair, CircleShape).padding(horizontal = 13.dp, vertical = 8.dp), fontSize = 14.sp) } }
        if (!me) Row(Modifier.padding(top = 18.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            if (friend) MainButton(tr("Написать", "Message", "Жазу"), Modifier.weight(1f)) { onClose(); people.openWith(author.who); host.open("https://vvvion.space/?place=chat") }
            else MainButton(if (asked) tr("Заявка отправлена", "Request sent", "Өтінім жіберілді") else tr("Добавить в друзья", "Add as a friend", "Достарға қосу"), Modifier.weight(1f), !asked && !people.busy) { people.act("action" to "friend", "personId" to author.who.id) { asked = true } }
            card?.text("handle")?.let { handle -> MainButton(tr("Подарить", "Send a gift", "Сыйлау"), quiet = true) { onClose(); host.gift(handle) } }
        }
    }
}

/** One post with its replies. */
@Composable
internal fun TalkScreen(store: FeedStore, people: PeopleStore, id: String, onBack: () -> Unit) {
    val p = LocalPalette.current
    val rows = store.talk?.takeIf { all -> all.any { it.id == id } || all.isEmpty() }
    val root = rows?.firstOrNull { it.id == id } ?: store.posts?.firstOrNull { it.id == id }
    val replies = rows.orEmpty().filter { it.parentId != null }
    var full by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IsleButton(Icons.Back, tr("Вернуться в ленту", "Back to the feed", "Таспаға оралу"), onBack)
            Box(Modifier.height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(horizontal = 17.dp), Alignment.CenterStart) { Text(tr("Обсуждение", "Discussion", "Талқылау"), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().softTop(), contentPadding = PaddingValues(top = 6.dp, bottom = 16.dp)) {
            if (root != null) item(key = root.id) { PostView(store, people, root, true, onOpen = null) }
            when {
                store.talkProblem != null -> item(key = "problem") { Hint(tr("Обсуждение не открылось", "The discussion did not open", "Талқылау ашылмады"), store.talkProblem, action = tr("Повторить", "Try again", "Қайталау")) { store.readTalk() } }
                rows == null -> item(key = "wait") { Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { Spinner() } }
                root == null -> item(key = "gone") { Hint(tr("Запись удалена или недоступна", "This post is gone or unavailable", "Жазба жойылған не қолжетімсіз"), null, action = tr("Вернуться в ленту", "Back to the feed", "Таспаға оралу"), onAction = onBack) }
                replies.isEmpty() -> item(key = "quiet") { Hint(null, tr("Ответов пока нет. Начните разговор.", "No replies yet. Start the talk.", "Әзірге жауап жоқ. Әңгімені бастаңыз.")) }
            }
            items(replies, key = { it.id }) { post ->
                Box(Modifier.animateItem().padding(start = 18.dp).drawBehind { drawRect(p.hair, size = androidx.compose.ui.geometry.Size(1.5.dp.toPx(), size.height)) }) { PostView(store, people, post, onOpen = null) }
            }
        }
        if (root != null) ReplyBar(store, id) { full = true }
    }
    if (full) PostEditor(store, id) { full = false }
}
