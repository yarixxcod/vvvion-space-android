package space.vvvion.app

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal enum class ReaderPaper(val paper: Long, val ink: Long, val pale: Long) { Day(0xFFFBF8F2, 0xFF23211E, 0xFF6B665F), Sepia(0xFFF0E3CB, 0xFF43331F, 0xFF7A6549), Night(0xFF111113, 0xFFD6D2CA, 0xFF918C84);
    val label get() = when (this) { Day -> tr("Бумага", "Paper", "Қағаз"); Sepia -> tr("Сепия", "Sepia", "Сепия"); Night -> tr("Ночь", "Night", "Түн") }
}
/** How much of the chapter is above the top of the screen, by letters: a page of another size keeps the same place. */
internal fun chapterRatio(chapter: BookChapter, item: Int, share: Float): Float {
    var before = 0
    for (at in 0 until minOf(item, chapter.parts.size)) before += chapter.parts[at].weight
    val now = chapter.parts.getOrNull(item)?.weight ?: 0
    return if (chapter.letters == 0) 0f else ((before + now * share) / chapter.letters).coerceIn(0f, 1f)
}
/** The other way: the part of the chapter and how much of it is already above. */
internal fun chapterSpot(chapter: BookChapter, ratio: Float): Pair<Int, Float> {
    var rest = ratio.coerceIn(0f, 1f) * chapter.letters
    chapter.parts.forEachIndexed { at, part -> if (rest < part.weight) return at to rest / part.weight; rest -= part.weight }
    return maxOf(0, chapter.parts.size - 1) to 0f
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun BookReader(store: LeisureStore, start: ShelfBook, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("reader", Context.MODE_PRIVATE) }
    var paper by remember { mutableStateOf(ReaderPaper.entries.firstOrNull { it.name == prefs.getString("paper", "") } ?: if (p.light) ReaderPaper.Day else ReaderPaper.Night) }
    var size by remember { mutableFloatStateOf(prefs.getFloat("size", 19f)) }
    var serif by remember { mutableStateOf(prefs.getBoolean("serif", true)) }
    var book by remember { mutableStateOf<OpenBook?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableIntStateOf(start.chapter) }
    var bars by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf("") }
    var held by remember { mutableStateOf<String?>(null) }
    // The same margins whether the bars of the phone are shown or not: the text does not jump.
    val still = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    var goal by remember { mutableStateOf<Float?>(start.ratio) }
    val list = rememberLazyListState()
    val bg = Color(paper.paper); val ink = Color(paper.ink); val pale = Color(paper.pale)
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window
    LaunchedEffect(window, paper) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = paper != ReaderPaper.Night; isAppearanceLightNavigationBars = paper != ReaderPaper.Night } }
    // The clock and the buttons of the phone step aside together with the bars of the reader.
    LaunchedEffect(window, bars) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; val all = androidx.core.view.WindowInsetsCompat.Type.systemBars(); if (bars) show(all) else hide(all) } }
    // The screen does not go dark on somebody who is reading.
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    suspend fun open() {
        trouble = null
        try {
            val file = store.file(start)
            val read = withContext(Dispatchers.IO) { try { BookText.open(file, start.file.ifEmpty { "book." + start.format }) } catch (error: IOException) { file.delete(); throw error } }
            index = start.chapter.coerceIn(0, maxOf(0, read.chapters.size - 1)); book = read
        } catch (error: IOException) { trouble = error.message ?: tr("Книга не открылась", "The book did not open", "Кітап ашылмады") }
    }
    LaunchedEffect(Unit) { open() }
    val chapter = book?.chapters?.getOrNull(index)
    LaunchedEffect(chapter) {
        val now = chapter ?: return@LaunchedEffect
        val (at, share) = chapterSpot(now, goal ?: 0f)
        list.scrollToItem(at)
        if (share > 0f) { val tall = snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }?.size }.first { it != null } ?: 0; list.scrollToItem(at, (tall * share).toInt()) }
        goal = null
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.distinctUntilChanged().collect { store.place(start.id, index, ratioOf(list, now)) }
    }
    fun go(to: Int, ratio: Float = 0f) { val all = book?.chapters ?: return; if (to !in all.indices) return; if (to == index) { val (at, _) = chapterSpot(all[to], ratio); scope.launch { list.scrollToItem(at) } } else { goal = ratio; index = to }; store.place(start.id, to, ratio) }
    val font = if (serif) FontFamily.Serif else FontFamily.Default
    Box(Modifier.fillMaxSize().background(bg).tapBuzz(context)) {
        when {
            trouble != null -> Column(Modifier.align(Alignment.Center).padding(28.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { Text(trouble.orEmpty(), color = ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center); MainButton(tr("Повторить", "Try again", "Қайталау")) { scope.launch { open() } }; MainButton(tr("К полке", "To the shelf", "Сөреге"), quiet = true, onClick = onClose) }
            chapter == null -> Column(Modifier.align(Alignment.Center).padding(28.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) { Spinner(38.dp, ink); Text(start.title, color = ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            else -> LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { bars = !bars }, list, PaddingValues(start = 22.dp, end = 22.dp, top = still.asPaddingValues().calculateTopPadding() + 76.dp, bottom = still.asPaddingValues().calculateBottomPadding() + 104.dp)) {
                itemsIndexed(chapter.parts, key = { at, _ -> "$index:$at" }) { _, part ->
                    if (part.kind == "img") BookPicture(book!!, part.image)
                    else { val text = remember(part, p.accent) { marked(part, p.accentText) { host.open(it) } }
                        Text(text, Modifier.fillMaxWidth().combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = { Buzz.heavy(context); held = part.text }) { bars = !bars }
                            .padding(top = if (part.kind == "h") 14.dp else 0.dp, bottom = (size * .72f).dp, start = if (part.kind == "q" || part.kind == "li") 18.dp else 0.dp),
                            color = if (part.kind == "q") pale else ink, fontFamily = if (part.kind == "pre") FontFamily.Monospace else font, fontWeight = if (part.kind == "h") FontWeight.Bold else FontWeight.Normal,
                            style = androidx.compose.ui.text.TextStyle(fontSize = (if (part.kind == "h") size * 1.32f else if (part.kind == "pre") size * .82f else size).sp, lineHeight = (if (part.kind == "h") size * 1.66f else size * 1.6f).sp, hyphens = Hyphens.Auto, lineBreak = if (part.kind == "h") LineBreak.Heading else LineBreak.Paragraph))
                    }
                }
                item(key = "end") { val all = book!!.chapters
                    Column(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
                        if (index < all.size - 1) { Text(all[index + 1].title, color = pale, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); MainButton(tr("Следующая глава", "Next chapter", "Келесі тарау"), Modifier.fillMaxWidth()) { go(index + 1) } }
                        else { Text(tr("Конец книги", "The end", "Кітап соңы"), Modifier.fillMaxWidth(), color = pale, textAlign = androidx.compose.ui.text.style.TextAlign.Center); MainButton(tr("К полке", "To the shelf", "Сөреге"), Modifier.fillMaxWidth(), onClick = onClose) }
                    }
                }
            }
        }
        // Both bars stand on the paper itself, so the text does not jump when they come and go.
        AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
            Row(Modifier.fillMaxWidth().background(bg).windowInsetsPadding(still.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Back, tr("Назад", "Back", "Артқа"), onClose, tint = ink)
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) { Text(start.title, color = ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); if (chapter != null) Text(chapter.title, color = pale, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                RoundButton(Lucide.Letters, tr("Вид текста", "Text look", "Мәтін көрінісі"), { sheet = "look" }, tint = ink)
                RoundButton(Lucide.Lines, tr("Оглавление", "Contents", "Мазмұны"), { sheet = "list" }, tint = ink)
            }
        }
        AnimatedVisibility(bars && chapter != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            val total = book?.chapters?.size ?: 1
            val here = chapter?.let { ratioOf(list, it) } ?: 0f
            Row(Modifier.fillMaxWidth().background(bg).windowInsetsPadding(still.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                RoundButton(Lucide.Left, tr("Предыдущая глава", "Previous chapter", "Алдыңғы тарау"), { go(index - 1) }, enabled = index > 0, tint = if (index > 0) ink else pale.copy(alpha = .4f))
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("${((index + here) / total * 100).toInt()}%", color = ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold); Text(tr("глава ${index + 1} из $total", "chapter ${index + 1} of $total", "$total ішінен ${index + 1}-тарау"), color = pale, fontSize = 13.sp, lineHeight = 16.sp) }
                RoundButton(Lucide.Next, tr("Следующая глава", "Next chapter", "Келесі тарау"), { go(index + 1) }, enabled = index < total - 1, tint = if (index < total - 1) ink else pale.copy(alpha = .4f))
            }
        }
    }
    if (sheet == "look") Sheet(tr("Вид текста", "Text look", "Мәтін көрінісі"), { sheet = "" }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { for (one in ReaderPaper.entries) Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Color(one.paper)).border(2.dp, if (one == paper) p.accent else p.hair, RoundedCornerShape(18.dp)).clickable(role = Role.RadioButton) { paper = one; prefs.edit().putString("paper", one.name).apply() }.padding(vertical = 14.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { Text("Аа", color = Color(one.ink), fontSize = 24.sp, lineHeight = 30.sp, fontFamily = font); Text(one.label, color = Color(one.pale), fontSize = 13.sp, lineHeight = 17.sp) } }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text("А", fontSize = 15.sp); Slider(size, { size = it }, Modifier.weight(1f).semantics { contentDescription = tr("Размер текста", "Text size", "Мәтін өлшемі") }, valueRange = 15f..30f, onValueChangeFinished = { prefs.edit().putFloat("size", size).apply() }); Text("А", fontSize = 26.sp, lineHeight = 32.sp) }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { for ((on, name) in listOf(true to tr("С засечками", "Serif", "Засечкалы"), false to tr("Без засечек", "Sans serif", "Засечкасыз"))) Chip(name, serif == on) { serif = on; prefs.edit().putBoolean("serif", on).apply() } }
    }
    if (sheet == "list") Sheet(tr("Оглавление", "Contents", "Мазмұны"), { sheet = "" }, scroll = false) {
        val all = book?.chapters.orEmpty()
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), rememberLazyListState(maxOf(0, index - 3))) { itemsIndexed(all, key = { at, _ -> at }) { at, one ->
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)).background(if (at == index) p.tint else Color.Transparent).clickable(role = Role.Button) { sheet = ""; go(at) }.padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text("${at + 1}", Modifier.widthIn(min = 24.dp), color = p.faint, fontSize = 13.sp); Text(one.title, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = if (at == index) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        } }
    }
    held?.let { text -> HoldSheet(HoldMenu(text.take(120), start.title, deeds = listOf(
        Deed(Icons.Copy, tr("Скопировать абзац", "Copy the paragraph", "Абзацты көшіру")) { copyText(context, text) },
        Deed(Lucide.ShareAll, tr("Поделиться цитатой", "Share the quote", "Дәйексөзбен бөлісу")) { ChatFiles.shareText(context, "«$text»\n\n${start.author.ifEmpty { start.title }}" + if (start.author.isEmpty()) "" else ", ${start.title}") },
        Deed(Lucide.Robot, tr("Спросить ИИ", "Ask the AI", "ЖИ-ден сұрау")) { onClose(); host.talk("", tr("Объясни этот отрывок из книги «${start.title}»: ", "Explain this passage from “${start.title}”: ", "«${start.title}» кітабындағы үзіндіні түсіндір: ") + "\n" + text.take(3_000), emptyList()) },
    ))) { held = null } }
}
private fun ratioOf(list: LazyListState, chapter: BookChapter): Float {
    if (!list.canScrollForward && list.layoutInfo.totalItemsCount > 0) return 1f
    val first = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
    return chapterRatio(chapter, list.firstVisibleItemIndex, if (first == null || first.size == 0) 0f else (list.firstVisibleItemScrollOffset.toFloat() / first.size).coerceIn(0f, 1f))
}
private fun marked(part: BookPart, accent: Color, onLink: (String) -> Unit): AnnotatedString = AnnotatedString.Builder().apply {
    append(if (part.kind == "li") "•  " + part.text else part.text)
    val shift = if (part.kind == "li") 3 else 0
    for (mark in part.marks) { val from = mark.from + shift; val to = mark.to + shift
        when (mark.look) {
            'b' -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), from, to); 'i' -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), from, to); 's' -> addStyle(SpanStyle(fontSize = 12.sp, baselineShift = BaselineShift.Superscript), from, to)
            else -> addLink(LinkAnnotation.Clickable(mark.link, TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline))) { onLink(mark.link) }, from, to)
        }
    }
}.toAnnotatedString()
@Composable
private fun BookPicture(book: OpenBook, name: String) {
    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, name) { value = withContext(Dispatchers.IO) { try { book.picture(name)?.let { shrink(it, 1_080) }?.asImageBitmap() } catch (_: OutOfMemoryError) { null } } }
    // The place is kept while the picture is read, so the text under it stays still.
    val now = picture
    if (now == null) Box(Modifier.fillMaxWidth().height(180.dp)) else Image(now, null, Modifier.padding(vertical = 10.dp).fillMaxWidth().heightIn(max = 620.dp).clip(RoundedCornerShape(10.dp)), contentScale = if (now.width > 260) ContentScale.Fit else ContentScale.Inside)
}
