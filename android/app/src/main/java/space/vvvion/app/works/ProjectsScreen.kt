package space.vvvion.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/** What a card asks for: its actions, a new name, a change, the earlier versions, the link. */
private sealed interface Ask {
    data class More(val build: Build?, val work: Work?) : Ask
    data class Name(val build: Build?, val work: Work?) : Ask
    data class Change(val work: Work) : Ask
    data class Versions(val work: Work) : Ask
    data class Link(val work: Work) : Ask
    data class New(val task: String = "") : Ask
}
private fun kindName(kind: String) = when (kind) { "html" -> tr("Страница", "Page", "Бет"); "svg" -> tr("Графика", "Graphics", "Графика"); "document" -> tr("Документ", "Document", "Құжат"); "code" -> tr("Код", "Code", "Код"); else -> tr("Файл", "File", "Файл") }
private fun kindsName(kind: String) = when (kind) { "all" -> tr("Все", "All", "Барлығы"); "html" -> tr("Страницы", "Pages", "Беттер"); "svg" -> tr("Графика", "Graphics", "Графика"); "document" -> tr("Документы", "Documents", "Құжаттар"); "code" -> tr("Код", "Code", "Код"); else -> tr("Файлы", "Files", "Файлдар") }
private const val FORGE = "https://vvvion.space/forge"
/** A new project of Forge with these words in its field; nothing starts there until the person sends them. */
internal fun forgeNew(task: String) = FORGE + "?task=" + java.net.URLEncoder.encode(task.trim().take(FORGE_TASK), "UTF-8").replace("+", "%20")
internal const val FORGE_TASK = 1_000
private fun ideas() = listOf(
    Triple(Lucide.Projects, tr("Страница мастера", "A page for a master", "Шебер беті"), tr("Сделай страницу парикмахера: услуги с ценами, часы работы и кнопка записи, которая открывает форму на странице.", "Make a page for a hairdresser: services with prices, opening hours and a booking button that opens a form on the page.", "Шаштараздың бетін жаса: бағасы бар қызметтер, жұмыс уақыты және беттегі форманы ашатын жазылу түймесі.")),
    Triple(Lucide.Gamepad, tr("Мини-игра", "Mini game", "Шағын ойын"), tr("Сделай игру «змейка» с управлением пальцем и клавишами, счётом и рестартом.", "Make a snake game with touch and keyboard control, a score and a restart.", "Саусақпен және пернемен басқарылатын, ұпайы мен қайта бастауы бар «жылан» ойынын жаса.")),
    Triple(Lucide.CodeTag, tr("Калькулятор", "Calculator", "Калькулятор"), tr("Сделай калькулятор ежемесячного платежа: сумма, срок, ставка, график остатка.", "Make a monthly payment calculator: amount, term, rate and a chart of the balance.", "Ай сайынғы төлем калькуляторын жаса: сома, мерзім, мөлшерлеме, қалдық графигі.")),
    Triple(Icons.Check, tr("Список дел", "To-do list", "Істер тізімі"), tr("Сделай список дел: добавить, отметить, удалить, фильтр по готовым.", "Make a to-do list: add, tick off, delete, filter by finished.", "Істер тізімін жаса: қосу, белгілеу, жою, орындалғанын сүзу.")),
)

/** Everything the person has made with the models: projects of Forge and finished things from the chats. [low]: the place of the menu. */
@Composable
internal fun ProjectsScreen(store: ProjectsStore, low: Dp, onBack: () -> Unit, onSearch: () -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val list = rememberLazyGridState()
    var ask by remember { mutableStateOf<Ask?>(null) }
    var opening by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shown) { if (shown) store.watch() }
    DisposableEffect(store) { onDispose { store.shots.rest() } }

    fun open(work: Work, version: Int? = null) {
        if (opening != null) return
        if (work.url != null) { if (docKind(work.fileName) != null && work.size <= DOC_BYTES) host.look(wire.picture(work.url), work.fileName) else host.download(wire.picture(work.url), work.fileName, webMime(work.fileName)); return }
        opening = work.key
        scope.launch { try { val body = store.read(work, version); Viewer.openText(context, work.title, listOf(work.fileName to body.code), work.fileName) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { opening = null } }
    }
    LaunchedEffect(store.wanted, store.works) { val work = store.works?.firstOrNull { it.key == store.wanted } ?: return@LaunchedEffect; store.wanted = null; open(work) }
    fun save(work: Work) {
        if (work.url != null) { host.download(wire.picture(work.url), work.fileName, webMime(work.fileName)); return }
        scope.launch { try { ChatFiles.keepText(context, work.fileName, store.read(work).code) } catch (error: WireError) { context.toast(error.message.orEmpty()) } }
    }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                IsleButton(Lucide.Left, tr("Назад", "Back", "Артқа"), onBack)
                Box(Modifier.weight(1f)) { Box(Modifier.height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(horizontal = 17.dp), Alignment.CenterStart) { Text(tr("Проекты", "Projects", "Жобалар"), Modifier.semantics { heading() }, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) } }
                if (!LocalRail.current) IsleButton(Lucide.Find, tr("Поиск", "Search", "Іздеу"), onSearch)
                Row(Modifier.height(48.dp).clip(CircleShape).background(p.accent).clickable(role = Role.Button) { ask = Ask.New() }.padding(start = 13.dp, end = 17.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Glyph(Icons.Plus, 19.dp, p.accentFg); Text(tr("Создать", "Create", "Жасау"), color = p.accentFg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
        if (!store.works.isNullOrEmpty() || !store.builds.isNullOrEmpty()) SearchField(store.query, { store.query = it.take(80) }, tr("Название или чат", "Name or chat", "Атауы немесе чат"), Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        Refreshable({ store.load() }, Modifier.weight(1f).fillMaxWidth()) {
            val all = store.works
            val builds = store.builds
            when {
                all == null && store.problem != null -> Hint(tr("Проекты не загрузились", "The projects did not load", "Жобалар жүктелмеді"), store.problem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } }
                all == null || builds == null -> Waiting()
                else -> {
                    val words = store.query
                    val mine = remember(builds, words, store.saved) { if (store.saved) emptyList() else builds.filter { words.isBlank() || words.trim().lowercase() in it.name.lowercase() } }
                    val kinds = remember(all) { kindsOf(all) }
                    val kind = store.kind.takeIf { it in kinds } ?: "all"
                    val works = remember(all, kind, words, store.saved) { chosenWorks(all, kind, words, store.saved) }
                    LazyVerticalGrid(GridCells.Adaptive(158.dp), Modifier.fillMaxSize(), list, contentPadding = PaddingValues(12.dp, 6.dp, 12.dp, low + 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        val wide: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                        if (all.isEmpty() && builds.isEmpty()) { item(key = "empty", span = wide) { Beginning { ask = Ask.New(it) } }; return@LazyVerticalGrid }
                        items(mine, key = { "b" + it.id }, contentType = { 1 }) { build -> Card(store, build.face, build.name, when { build.live -> tr("Собирается", "Building", "Жиналуда") + if (build.steps > 1) " ${build.step}/${build.steps}" else ""; build.failed -> tr("Остановился", "Stopped", "Тоқтады") + ", " + listTime(build.at); else -> "Forge, " + listTime(build.at) }, list, build, false, { host.open("$FORGE?project=${build.id}") }) { ask = Ask.More(build, build.face) } }
                        if (store.more && words.isBlank() && mine.isNotEmpty()) item(key = "more", span = wide) { MainButton(tr("Ещё проекты", "More projects", "Тағы жобалар"), Modifier.fillMaxWidth(), !store.busy, quiet = true) { store.next() } }
                        if (all.isNotEmpty()) item(key = "chats", span = wide) { Column(Modifier.padding(top = if (mine.isEmpty()) 0.dp else 6.dp), Arrangement.spacedBy(10.dp)) {
                            if (mine.isNotEmpty()) Text(tr("Готовое из чата", "Finished in the chat", "Чаттағы дайын"), Modifier.semantics { heading() }, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                                if (kinds.size > 1) for (id in listOf("all") + kinds) Choice(kindsName(id), (if (id == "all") all.size else all.count { it.kind == id }).toString(), kind == id) { store.kind = id }
                                Choice(tr("Сохранённые", "Saved", "Сақталған"), "", store.saved, Icons.Bookmark) { store.saved = !store.saved }
                            }
                        } }
                        items(works, key = { "w" + it.key }, contentType = { 1 }) { work -> Card(store, work, work.title, listOf(if (work.kind == "file") work.fileName.substringAfterLast('.').uppercase() else kindName(work.kind), if (work.forge != null) "Forge" else work.chat).filter { it.isNotEmpty() }.joinToString(", "), list, null, opening == work.key, { open(work) }) { ask = Ask.More(null, work) } }
                        if (works.isEmpty() && (all.isNotEmpty() || mine.isEmpty())) item(key = "none", span = wide) { Hint(null, if (store.saved && all.none { it.saved }) tr("Сохранённых пока нет. Нажмите на три точки у страницы или документа и выберите «Оставить в сохранённых».", "Nothing saved yet. Tap the dots of a page or a document and choose “Keep in saved”.", "Әзірге сақталғаны жоқ. Беттің не құжаттың үш нүктесін басып, «Сақталғандарда қалдыру» таңдаңыз.") else tr("Ничего не нашлось.", "Nothing found.", "Ештеңе табылмады."), action = tr("Показать все", "Show all", "Барлығын көрсету")) { store.kind = "all"; store.saved = false; store.query = "" } }
                    }
                }
            }
        }
    }
    fun close() { ask = null }
    when (val now = ask) {
        null -> { }
        is Ask.More -> Sheet(now.build?.name ?: now.work?.title, ::close) {
            val build = now.build; val work = now.work
            var sure by remember { mutableStateOf(false) }
            if (build != null) ActionRow(Lucide.CodeTag, tr("Открыть в Forge", "Open in Forge", "Forge-та ашу")) { close(); host.open("$FORGE?project=${build.id}") }
            if (work != null) {
                ActionRow(Icons.Eye, tr("Посмотреть", "View", "Қарау")) { close(); open(work) }
                if (work.versions > 1) ActionRow(Icons.Again, tr("Версии", "Versions", "Нұсқалар") + ": ${work.versions}") { ask = Ask.Versions(work) }
                ActionRow(Icons.Save, tr("Скачать на телефон", "Download to the phone", "Телефонға жүктеу"), note = work.fileName) { close(); save(work) }
                if (work.kind != "file") ActionRow(Lucide.Link, tr("Опубликовать по ссылке", "Publish by a link", "Сілтемемен жариялау"), note = if (work.link != null) tr("Открыто по ссылке", "Open by a link", "Сілтемемен ашық") else null) { ask = Ask.Link(work) }
                if (build == null && work.forge == null && work.kind != "file") ActionRow(Icons.Edit, tr("Попросить изменить", "Ask for a change", "Өзгертуді сұрау"), note = tr("Продолжит в чате", "Goes on in the chat", "Чатта жалғасады")) { ask = Ask.Change(work) }
                if (build == null && (work.kind == "html" || work.kind == "svg")) ActionRow(Lucide.FolderAdd, tr("Продолжить как проект в Forge", "Go on as a Forge project", "Forge жобасы ретінде жалғастыру")) { store.act("forge-grow", "key" to work.key) { row -> close(); host.open("$FORGE?project=${row.optString("id")}") } }
                if (build == null && (!work.saved || work.auto) && work.kind != "file") ActionRow(Icons.Bookmark, tr("Оставить в сохранённых", "Keep in saved", "Сақталғандарда қалдыру"), note = tr("Останется, даже если удалить чат", "Stays even when the chat is deleted", "Чат жойылса да қалады")) { store.act("keep", "key" to work.key); close() }
            }
            if (build != null || work?.kind != "file") ActionRow(Icons.Edit, tr("Переименовать", "Rename", "Атын өзгерту")) { ask = Ask.Name(build, work) }
            if (build != null) {
                ActionRow(Icons.Copy, tr("Сделать копию", "Make a copy", "Көшірмесін жасау")) { store.act("forge-copy", "id" to build.id); close() }
                ActionRow(Icons.Trash, if (sure) tr("Нажмите ещё раз: удалятся файлы и версии", "Tap again: files and versions will be deleted", "Тағы басыңыз: файлдар мен нұсқалар жойылады") else tr("Удалить проект", "Delete the project", "Жобаны жою"), true) { if (sure) { store.act("forge-drop", "id" to build.id); close() } else sure = true }
            } else if (work?.saved == true) ActionRow(Icons.Trash, if (sure) tr("Нажмите ещё раз, чтобы убрать", "Tap again to remove", "Алып тастау үшін тағы басыңыз") else tr("Убрать из сохранённых", "Remove from saved", "Сақталғандардан алу"), true) { if (sure) { store.act("drop", "key" to work.key); close() } else sure = true }
        }
        is Ask.Name -> WordsSheet(tr("Название", "Name", "Атауы"), (now.build?.name ?: now.work?.title).orEmpty(), tr("Сохранить", "Save", "Сақтау"), 1, ::close) { name -> if (now.build != null) store.act("forge-rename", "id" to now.build.id, "title" to name) else if (now.work != null) store.act("rename", "key" to now.work.key, "title" to name); close() }
        is Ask.Change -> WordsSheet(tr("Что изменить?", "What should change?", "Нені өзгерту керек?"), "", tr("Открыть в чате", "Open in the chat", "Чатта ашу"), 5, ::close) { wish -> store.act("revise", "key" to now.work.key, "wish" to wish) { row ->
            close()
            scope.launch {
                val file = row.optJSONObject("file")?.let { one -> File(ChatFiles.folder(context, "out"), "${System.nanoTime()}.txt").apply { writeText(one.optString("text")) }.let { Picked(it, one.optString("name"), "text/plain") } }
                host.talk(row.optString("chatId"), row.optString("text"), listOfNotNull(file))
            }
        } }
        is Ask.Versions -> Sheet(tr("Версии", "Versions", "Нұсқалар"), ::close) {
            var history by remember { mutableStateOf<List<Long>?>(null) }
            LaunchedEffect(Unit) { try { history = store.read(now.work).history } catch (error: WireError) { context.toast(error.message.orEmpty()); close() } }
            val all = history
            if (all == null) Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Spinner() }
            else for (at in all.indices.reversed()) ActionRow(Icons.Eye, tr("Версия", "Version", "Нұсқа") + " ${at + 1}" + if (at == all.lastIndex) tr(", последняя", ", the latest", ", соңғы") else "", note = listTime(all[at])) { close(); open(now.work, at) }
        }
        is Ask.Link -> LinkSheet(store, now.work, ::close)
        is Ask.New -> NewSheet(now.task, ::close, { close(); host.open(FORGE) }, { task -> close(); host.open(forgeNew(task)) }) { task -> close(); host.talk("", task, emptyList()) }
    }
}

@Composable
private fun Choice(name: String, count: String, on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onPick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.height(44.dp).clip(CircleShape).background(if (on) lerp(p.isle, p.wash, if (p.light) .3f else .25f) else p.soft).clickable(role = Role.Checkbox, onClick = onPick).semantics { selected = on }.padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, 15.dp, if (on) p.fg else p.muted)
        Text(name, color = if (on) p.fg else p.muted, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        if (count.isNotEmpty()) Text(count, color = p.faint, fontSize = 13.sp, lineHeight = 17.sp)
    }
}

/** The picture of the thing, its name and where it came from. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Card(store: ProjectsStore, work: Work?, title: String, note: String, list: LazyGridState, build: Build?, opening: Boolean, onOpen: () -> Unit, onMore: () -> Unit) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).combinedClickable(role = Role.Button, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onMore() }, onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(shape).background(p.elev).border(1.dp, if (build?.live == true) p.accent else p.hair, shape)) {
            Face(store, work, list)
            if (build?.live == true) {
                val part = if (build.steps > 0) (build.step.toFloat() / build.steps).coerceIn(.06f, 1f) else .1f
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).drawBehind { drawRect(p.wash.copy(alpha = .22f)); drawRect(p.accent, size = Size(size.width * part, size.height)) })
            }
            if (opening || build?.live == true) Box(Modifier.align(Alignment.Center).size(46.dp).isle(p), Alignment.Center) { Spinner(26.dp) }
            if (work != null && work.versions > 1) Text("${work.versions}", Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(9.dp)).background(Color.Black.copy(alpha = .58f)).padding(horizontal = 7.dp, vertical = 2.dp).semantics { contentDescription = tr("Версий", "Versions", "Нұсқа") + ": ${work.versions}" }, color = Color.White, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Row(Modifier.padding(start = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
                Text(title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { if (work?.link != null) Glyph(Lucide.Link, 12.dp, p.accentText); Text(note, color = if (build?.live == true) p.accentText else p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            RoundButton(Lucide.Dots, tr("Действия", "Actions", "Әрекеттер") + ": " + title, onMore)
        }
    }
}
@Composable
private fun BoxScope.Face(store: ProjectsStore, work: Work?, list: LazyGridState) {
    val p = LocalPalette.current
    val pictures = LocalPictures.current
    when {
        work == null -> Glyph(Lucide.CodeTag, 34.dp, p.accentText, Modifier.align(Alignment.Center))
        work.kind == "html" || work.kind == "svg" -> {
            // The picture is made when the finger rests, so scrolling never waits for it.
            val shot by produceState(remember(work.key, work.at) { store.shots.ready(work) }, work.key, work.at) {
                if (value != null) return@produceState
                delay(260)
                snapshotFlow { list.isScrollInProgress }.first { !it }
                value = try { store.shots.make(work) { store.read(work).code } } catch (_: WireError) { null }
            }
            if (shot != null && pictures != null) AsyncImage(shot, null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Glyph(if (work.kind == "svg") Icons.Image else Icons.Globe, 34.dp, p.accentText, Modifier.align(Alignment.Center))
        }
        work.kind == "file" -> {
            val (icon, tone) = remember(work) { fileFace(work.fileName, webMime(work.fileName)) }
            Box(Modifier.fillMaxSize().background(tone.copy(alpha = if (p.light) .24f else .16f)), Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { Glyph(icon, 34.dp, if (p.light) lerp(tone, Color.Black, .45f) else tone); Text(sizeText(work.size), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) } }
        }
        else -> Text(work.text, Modifier.fillMaxSize().padding(12.dp), color = p.muted, fontSize = if (work.kind == "code") 9.sp else 10.5.sp, lineHeight = if (work.kind == "code") 13.sp else 15.sp, fontFamily = if (work.kind == "code") FontFamily.Monospace else FontFamily.Default, softWrap = work.kind != "code", overflow = TextOverflow.Clip)
    }
}

@Composable
private fun Waiting() {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(16.dp)) { repeat(3) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { repeat(2) { Column(Modifier.weight(1f), Arrangement.spacedBy(9.dp)) { Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(20.dp)).background(p.soft).shimmer()); Box(Modifier.padding(start = 6.dp).width(110.dp).height(13.dp).clip(CircleShape).background(p.soft)) } } } } }
}
/** Nothing was made yet: the first steps, one touch each. */
@Composable
private fun Beginning(onIdea: (String) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(8.dp, 28.dp), Arrangement.spacedBy(10.dp)) {
        Text(tr("Здесь будет всё, что вы создадите с ИИ", "Everything you make with AI will be here", "ЖИ-мен жасағаныңыз осында болады"), fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
        Text(tr("Сайты и игры собираются в Forge: работа идёт на сервере, даже если закрыть приложение. Готовое из чата попадает сюда само, с историей версий.", "Sites and games are built in Forge: the work goes on even with the app closed. Finished things from the chat come here by themselves.", "Сайттар мен ойындар Forge-та жиналады: қолданба жабық болса да жұмыс жүреді. Чаттағы дайын нәрсе өзі түседі."), color = p.muted, fontSize = 15.sp, lineHeight = 22.sp)
        Spacer(Modifier.height(4.dp))
        for ((icon, name, text) in ideas()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(22.dp)).clickable(role = Role.Button) { onIdea(text) }.padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(p.tint), Alignment.Center) { Glyph(icon, 21.dp, p.accentText) }
            Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.SemiBold); Text(text, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        MainButton(tr("Своя идея", "My own idea", "Өз идеям"), Modifier.fillMaxWidth()) { onIdea("") }
    }
}

/** What should be made, and where: a project with files in Forge or one page in the chat. */
@Composable
private fun NewSheet(first: String, onClose: () -> Unit, onForge: () -> Unit, onProject: (String) -> Unit, onPage: (String) -> Unit) = Sheet(tr("Что создать?", "What to create?", "Не жасау керек?"), onClose) {
    val p = LocalPalette.current
    var words by remember { mutableStateOf(first) }
    val ready = words.isNotBlank()
    Box(Modifier.fillMaxWidth().heightIn(min = 120.dp).clip(RoundedCornerShape(20.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(20.dp)).padding(16.dp, 13.dp)) { Field(words, { words = it.take(FORGE_TASK) }, tr("Сайт, игру, калькулятор…", "A site, a game, a calculator…", "Сайт, ойын, калькулятор…"), Modifier.fillMaxWidth(), 8) }
    if (!ready) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { for ((icon, name, text) in ideas()) Choice(name, "", false, icon) { words = text } }
    MainButton(tr("Проект в Forge", "A project in Forge", "Forge жобасы"), Modifier.padding(top = 14.dp).fillMaxWidth(), ready) { onProject(words) }
    MainButton(tr("Одной страницей в чате", "As one page in the chat", "Чатта бір бетпен"), Modifier.padding(top = 8.dp).fillMaxWidth(), ready, quiet = true) { onPage(words.trim()) }
    ActionRow(Lucide.CodeTag, tr("Открыть Forge", "Open Forge", "Forge ашу"), note = tr("Последний проект, файлы и импорт", "The last project, files and import", "Соңғы жоба, файлдар және импорт")) { onForge() }
}

@Composable
private fun WordsSheet(title: String, first: String, action: String, lines: Int, onClose: () -> Unit, onDone: (String) -> Unit) = Sheet(title, onClose) {
    val p = LocalPalette.current
    var words by remember { mutableStateOf(first) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { delay(250); try { focus.requestFocus() } catch (_: IllegalStateException) { } }
    Box(Modifier.fillMaxWidth().heightIn(min = if (lines > 1) 110.dp else 50.dp).clip(RoundedCornerShape(17.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(17.dp)).padding(16.dp, 13.dp)) { Field(words, { words = it.take(if (lines > 1) 2_000 else 80) }, title, Modifier.fillMaxWidth().focusRequester(focus), lines) }
    MainButton(action, Modifier.padding(top = 14.dp).fillMaxWidth(), words.isNotBlank() && words.trim() != first) { onDone(words.trim()) }
}
@Composable
private fun LinkSheet(store: ProjectsStore, work: Work, onClose: () -> Unit) = Sheet(tr("Публикация по ссылке", "Publish by a link", "Сілтемемен жариялау"), onClose) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var link by remember { mutableStateOf(work.link) }
    Text(tr("Откроется последняя версия, вход не нужен. После правок ссылка останется той же.", "It opens the latest version without signing in. The link stays the same after edits.", "Соңғы нұсқасы ашылады, кіру қажет емес. Түзетуден кейін сілтеме сол күйінде қалады."), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
    Spacer(Modifier.height(14.dp))
    val now = link
    if (now == null) MainButton(tr("Создать ссылку", "Create a link", "Сілтеме жасау"), Modifier.fillMaxWidth(), !store.busy) { store.act("share", "key" to work.key) { link = it.optString("url") } }
    else {
        Text(now, Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.soft).padding(15.dp, 13.dp), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            MainButton(tr("Поделиться", "Share", "Бөлісу"), Modifier.weight(1f)) { ChatFiles.shareText(context, now) }
            MainButton(tr("Копировать", "Copy", "Көшіру"), Modifier.weight(1f), quiet = true) { copyText(context, now) }
        }
        ActionRow(Icons.Close, tr("Закрыть доступ по ссылке", "Turn the link off", "Сілтемені жабу"), true) { store.act("unshare", "key" to work.key) { link = null } }
    }
}
