package space.vvvion.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val INKS = listOf("lilac", "sky", "sage", "rose", "sand")
private fun eventInk(color: String, p: ChatPalette): Color = when (color) { "sky" -> Hue.Blue; "sage", "mint" -> Hue.Green; "rose" -> Hue.Rose; "sand", "amber" -> Hue.Amber; else -> Hue.Violet }.ink(p)
private fun inkName(color: String) = when (color) { "sky" -> tr("Голубой", "Blue", "Көк"); "sage" -> tr("Зелёный", "Green", "Жасыл"); "rose" -> tr("Розовый", "Pink", "Қызғылт"); "sand" -> tr("Янтарный", "Amber", "Сары"); else -> tr("Фиолетовый", "Violet", "Күлгін") }
private fun words(pattern: String, at: Long) = SimpleDateFormat(pattern, Locale(chatLang())).format(Date(at))
private fun big(text: String) = text.replaceFirstChar { it.titlecase(Locale(chatLang())) }
/** "Сегодня, 31 декабря", "Пятница, 1 января". */
private fun dayName(day: Long): String { val now = dayStart(System.currentTimeMillis()); return when (day) { now -> tr("Сегодня", "Today", "Бүгін"); dayPlus(now, 1) -> tr("Завтра", "Tomorrow", "Ертең"); dayPlus(now, -1) -> tr("Вчера", "Yesterday", "Кеше"); else -> big(words("EEEE", day)) } + ", " + words("d MMMM", day) }
private fun hours(event: CalEvent, day: Long): String {
    if (event.whole) return tr("Весь день", "All day", "Күні бойы")
    val from = event.start >= day; val to = event.end <= dayPlus(day, 1)
    return if (from && to) clock(event.start) + " – " + clock(event.end) else if (from) tr("с ", "from ", "басы ") + clock(event.start) else if (to) tr("до ", "until ", "соңы ") + clock(event.end) else tr("Весь день", "All day", "Күні бойы")
}
private fun repeatName(rule: String?) = when (rule.orEmpty()) { "" -> tr("Не повторять", "No repeat", "Қайталамау"); REPEATS[1] -> tr("Каждый день", "Every day", "Күн сайын"); REPEATS[2] -> tr("По будням", "On weekdays", "Жұмыс күндері"); REPEATS[3] -> tr("Каждую неделю", "Every week", "Апта сайын"); REPEATS[4] -> tr("Каждый месяц", "Every month", "Ай сайын"); REPEATS[5] -> tr("Каждый год", "Every year", "Жыл сайын"); else -> tr("Свой повтор", "A custom repeat", "Өз қайталауы") }
private fun remindName(minutes: Int) = when (minutes) { -1 -> tr("Не напоминать", "No reminder", "Ескертпеу"); 0 -> tr("В момент начала", "At the start", "Басталғанда"); 60 -> tr("За час", "An hour before", "Бір сағат бұрын"); 1440 -> tr("За день", "A day before", "Бір күн бұрын"); else -> if (minutes % 1440 == 0) tr("За ${minutes / 1440} дн.", "${minutes / 1440} days before", "${minutes / 1440} күн бұрын") else if (minutes % 60 == 0) tr("За ${minutes / 60} ч", "${minutes / 60} h before", "${minutes / 60} сағ бұрын") else tr("За $minutes мин", "$minutes min before", "$minutes мин бұрын") }

/** The calendar: a month, the chosen day, a phrase that becomes an event, and free time. */
@Composable
internal fun CalendarScreen(store: CalendarStore, low: Dp) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var draft by remember { mutableStateOf<CalDraft?>(null) }
    var view by remember { mutableStateOf<Pair<CalEvent, CalDraft>?>(null) }
    var free by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf("") }
    LaunchedEffect(shown) { if (shown) store.load() }
    fun show(event: CalEvent) { if (opening.isEmpty()) scope.launch { opening = event.id; store.open(event.id, event)?.let { view = event to it }; opening = "" } }
    LaunchedEffect(store.wanted) { val id = store.wanted ?: return@LaunchedEffect; store.wanted = null; if (id == "+") { draft = freshDraft(store.day, System.currentTimeMillis(), store.remind); return@LaunchedEffect }
        store.open(id, null)?.let { it -> store.pick(dayStart(it.start)); view = CalEvent(id, it.title, it.start, it.end, it.whole, it.place, it.notes, it.rule, it.color, TimeZone.getDefault().id) to it } }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
    Refreshable({ store.load() }, Modifier.fillMaxSize()) {
        val events = store.events
        val today = events?.let { onDay(it, store.day) }.orEmpty()
        val next = remember(events, store.day) { events.orEmpty().filter { it.days().first > store.day }.distinctBy { it.id to it.start }.sortedBy { it.start }.take(6) }
        @Composable fun month() = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) { Month(store); Phrase(store) { draft = it } }
        @Composable fun day() = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            PartHead(dayName(store.day)) { IconButton(Icons.Plus, tr("Событие", "Event", "Оқиға"), round = 22.dp) { draft = freshDraft(store.day, System.currentTimeMillis(), store.remind) } }
            when {
                events == null && store.problem != null -> Hint(tr("Календарь не загрузился", "The calendar did not load", "Күнтізбе жүктелмеді"), store.problem, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } }
                events == null -> Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { Spinner(28.dp) }
                today.isEmpty() -> Row(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Mark(Lucide.Leaf, Hue.Green.ink(p)); Column(Modifier.weight(1f)) { Text(tr("Свободный день", "A free day", "Бос күн"), fontWeight = FontWeight.SemiBold); Text(tr("Событий нет", "Nothing is planned", "Оқиға жоқ"), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp) } }
                else -> for (event in today) EventRow(event, hours(event, store.day), opening == event.id) { show(event) }
            }
            Column(Modifier.fillMaxWidth().plate(p, round = 22.dp).padding(4.dp)) { ActionRow(Lucide.Clock, tr("Свободное время", "Free time", "Бос уақыт"), note = tr("Окна в этот день с 8 до 22", "Gaps of this day between 8 and 22", "Осы күнгі 8 бен 22 аралығындағы бос уақыт")) { free = true } }
            if (next.isNotEmpty()) { PartHead(tr("Дальше", "Later", "Әрі қарай")); for (event in next) EventRow(event, words("d MMM", event.days().first) + ", " + (if (event.whole) tr("весь день", "all day", "күні бойы") else clock(event.start)), opening == event.id) { show(event) } }
        }
        val room = PaddingValues(16.dp, 8.dp, 16.dp, low + 28.dp)
        if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(18.dp)) {
            LazyColumn(Modifier.weight(1f).fillMaxHeight().softTop(), contentPadding = PaddingValues(0.dp, 8.dp, 0.dp, low + 28.dp)) { item { month() } }
            LazyColumn(Modifier.weight(1f).fillMaxHeight().softTop(), contentPadding = PaddingValues(0.dp, 8.dp, 0.dp, low + 28.dp)) { item { day() } }
        } else LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = room, verticalArrangement = Arrangement.spacedBy(14.dp)) { item(key = "month") { month() }; item(key = "day") { day() } }
    }
    view?.let { (event, ready) -> EventSheet(store, event, ready, { view = null }) { view = null; draft = it } }
    draft?.let { first -> EditSheet(store, first) { draft = null } }
    if (free) FreeSheet(store, { free = false }) { from -> free = false; draft = CalDraft(start = from, end = from + 3_600_000, remind = store.remind) }
}

@Composable
private fun Month(store: CalendarStore) {
    val p = LocalPalette.current
    val now = dayStart(System.currentTimeMillis())
    Column(Modifier.fillMaxWidth().plate(p, p.accent, 28.dp).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(big(words("LLLL", store.month)) + " " + words("yyyy", store.month), Modifier.weight(1f), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (store.month != monthStart(now) || store.day != now) Box(Modifier.height(44.dp).clip(CircleShape).background(p.tint).clickable(role = Role.Button) { store.today() }.padding(horizontal = 16.dp), Alignment.Center) { Text(tr("Сегодня", "Today", "Бүгін"), color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            RoundButton(Lucide.Left, tr("Прошлый месяц", "The month before", "Алдыңғы ай"), { store.turn(-1) }); RoundButton(Lucide.Next, tr("Следующий месяц", "The next month", "Келесі ай"), { store.turn(1) })
        }
        Row(Modifier.fillMaxWidth()) { for (day in monthDays(store.month, store.first).take(7)) Text(words("EE", day), Modifier.weight(1f), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center, maxLines = 1) }
        // A finger aside turns the month.
        AnimatedContent(store.month, Modifier.pointerInput(Unit) { var gone = 0f; detectHorizontalDragGestures({ gone = 0f }, { if (gone > 60.dp.toPx()) store.turn(-1) else if (gone < -60.dp.toPx()) store.turn(1) }) { change, by -> change.consume(); gone += by } },
            transitionSpec = { val side = if (targetState > initialState) 1 else -1; (slideInHorizontally(Motion.firm()) { it / 4 * side } + fadeIn() togetherWith slideOutHorizontally(Motion.firm()) { -it / 4 * side } + fadeOut()).using(SizeTransform(false)) }, label = "month") { month ->
            val events = if (month == store.month) store.events.orEmpty() else emptyList()
            val marks = remember(events, month) { val days = monthDays(month, store.first); val spans = events.map { it.days() to it.color }; days.associateWith { day -> spans.filter { day in it.first }.map { it.second }.distinct().take(3) } }
            Column { for (week in monthDays(month, store.first).chunked(7)) Row(Modifier.fillMaxWidth()) { for (day in week) {
                val on = day == store.day; val mine = monthStart(day) == month
                val dots = marks[day].orEmpty()
                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { store.pick(day) }.semantics(true) { selected = on; contentDescription = words("d MMMM", day) + if (dots.isEmpty()) "" else tr(", есть события", ", has events", ", оқиға бар") }.padding(vertical = 3.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(if (on) p.accent else Color.Transparent).border(1.5.dp, if (day == now && !on) p.accent else Color.Transparent, CircleShape), Alignment.Center) { Text(words("d", day), color = if (on) p.accentFg else if (mine) p.fg else p.faint, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = if (on || day == now) FontWeight.Bold else FontWeight.Normal) }
                    Row(Modifier.height(6.dp), Arrangement.spacedBy(3.dp)) { for (color in dots) Box(Modifier.size(6.dp).clip(CircleShape).background(eventInk(color, p).copy(alpha = if (mine) 1f else .5f))) }
                }
            } } }
        }
    }
}
@Composable
private fun Phrase(store: CalendarStore, onDraft: (CalDraft) -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var said by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).plate(p, round = 24.dp).padding(start = 16.dp, end = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Glyph(Icons.Spark, 20.dp, p.accentText)
        Field(said, { said = it.take(300) }, tr("Завтра в 15 стоматолог", "Tomorrow at 15 dentist", "Ертең 15-те стоматолог"), Modifier.weight(1f))
        if (busy) Box(Modifier.size(44.dp), Alignment.Center) { Spinner(20.dp) }
        else if (said.isNotBlank()) RoundButton(Icons.Up, tr("Создать событие", "Make an event", "Оқиға жасау"), { scope.launch { busy = true; val made = store.understand(said.trim()); busy = false; if (made != null) { said = ""; onDraft(made) } else context.toast(tr("Не понял. Добавьте событие кнопкой", "Not clear. Add the event with the button", "Түсінбедім. Оқиғаны түймемен қосыңыз")) } }, tint = p.accentText)
    }
}
@Composable
private fun EventRow(event: CalEvent, time: String, opening: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val ink = eventInk(event.color, p)
    val past = event.end < System.currentTimeMillis()
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).plate(p, round = 22.dp).clickable(role = Role.Button, onClick = onClick).padding(12.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.width(5.dp).fillMaxHeight().heightIn(min = 40.dp).clip(CircleShape).background(ink.copy(alpha = if (past) .45f else 1f)))
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(event.title, color = if (past) p.muted else p.fg, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Text(time + if (event.place.isEmpty()) "" else ", " + event.place, Modifier.weight(1f, false), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); if (event.rule != null) Glyph(Lucide.Repeat, 14.dp, p.muted) }
        }
        if (opening) Spinner(18.dp) else Glyph(Lucide.Next, 16.dp, p.faint)
    }
}

/** What to change of a series: this day, this one and the later ones, or all. */
@Composable
private fun ScopeSheet(title: String, danger: Boolean, onClose: () -> Unit, onPick: (String) -> Unit) = Sheet(title, onClose) {
    ActionRow(Lucide.Days, tr("Только этот день", "Only this day", "Тек осы күн"), danger) { onPick("this") }
    ActionRow(Lucide.Next, tr("Этот и все следующие", "This one and all later", "Осы және кейінгілері"), danger) { onPick("this_and_future") }
    ActionRow(Lucide.Repeat, tr("Все повторы", "All repeats", "Барлық қайталау"), danger) { onPick("all") }
}
@Composable
private fun EventSheet(store: CalendarStore, event: CalEvent, draft: CalDraft, onClose: () -> Unit, onEdit: (CalDraft) -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var sure by remember { mutableStateOf(false) }
    var which by remember { mutableStateOf(false) }
    if (which) { ScopeSheet(tr("Что удалить?", "What to delete?", "Нені өшіру керек?"), true, { which = false }) { store.remove(draft, it, onClose) }; return }
    Sheet(null, onClose) { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(14.dp).clip(CircleShape).background(eventInk(event.color, p))); Text(event.title, fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold) }
        @Composable fun fact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: (() -> Unit)? = null) = Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 32.dp), Arrangement.spacedBy(12.dp)) { Glyph(icon, 19.dp, p.accentText, Modifier.padding(top = 2.dp)); Text(text, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 23.sp, textDecoration = if (onClick != null) TextDecoration.Underline else null) }
        val days = event.days()
        fact(Lucide.Clock, if (days.first == days.last) dayName(days.first) + ", " + hours(event, days.first).replaceFirstChar { it.lowercase() } else words("d MMMM", days.first) + (if (event.whole) "" else " " + clock(event.start)) + " – " + words("d MMMM", days.last) + if (event.whole) "" else " " + clock(event.end))
        if (draft.rule != null) fact(Lucide.Repeat, repeatName(draft.rule))
        fact(Icons.Bell, remindName(draft.remind))
        if (event.place.isNotEmpty()) fact(Lucide.Pin, event.place) { try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(event.place)))) } catch (_: android.content.ActivityNotFoundException) { copyText(context, event.place) } }
        if (event.notes.isNotEmpty()) fact(Lucide.Lines, event.notes)
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
            MainButton(tr("Изменить", "Edit", "Өзгерту"), Modifier.weight(1f), !store.busy) { onEdit(draft) }
            MainButton(if (store.busy) tr("Удаляю…", "Deleting…", "Өшірілуде…") else if (sure) tr("Точно удалить?", "Really delete?", "Шынымен өшіру?") else tr("Удалить", "Delete", "Жою"), Modifier.weight(1f), !store.busy, quiet = true) { if (draft.series) which = true else if (sure) store.remove(draft, "all", onClose) else sure = true }
        }
    } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditSheet(store: CalendarStore, first: CalDraft, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var now by remember(first) { mutableStateOf(first) }
    /** "from-day", "from-hour", "to-day", "to-hour" or none. */
    var pick by remember { mutableStateOf("") }
    var which by remember { mutableStateOf(false) }
    val fresh = first.id.isEmpty()
    fun save(scope: String) = store.save(now.let { if (it.whole) it.copy(start = dayStart(it.start), end = dayPlus(dayStart(it.end - 1), 1)) else it }, scope, onClose)
    if (which) { ScopeSheet(tr("Что изменить?", "What to change?", "Нені өзгерту керек?"), false, { which = false }) { which = false; save(it) }; return }
    Sheet(if (fresh) tr("Новое событие", "A new event", "Жаңа оқиға") else tr("Изменить событие", "Edit the event", "Оқиғаны өзгерту"), onClose) { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Line(tr("Название", "Title", "Атауы"), now.title, tr("Что запланировано", "What is planned", "Не жоспарланды")) { now = now.copy(title = it.take(200)) }
        Card {
            SwitchRow(Lucide.Sun, tr("Весь день", "All day", "Күні бойы"), "", now.whole) { now = now.copy(whole = it) }
            for ((id, name, at) in listOf(Triple("from", tr("Начало", "Starts", "Басталуы"), now.start), Triple("to", tr("Конец", "Ends", "Аяқталуы"), if (now.whole) dayStart(now.end - 1) else now.end))) Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 12.dp, end = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), fontSize = 16.sp)
                @Composable fun value(text: String, step: String) = Box(Modifier.height(44.dp).clip(RoundedCornerShape(14.dp)).background(p.soft).clickable(role = Role.Button) { pick = "$id-$step" }.padding(horizontal = 14.dp), Alignment.Center) { Text(text, color = p.accentText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                value(words("d MMM, EE", at), "day"); if (!now.whole) value(clock(at), "hour")
            }
        }
        @Composable fun <T> choice(title: String, all: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) { Caps(title); Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for ((id, name) in all) { val on = id == current
            Box(Modifier.height(44.dp).clip(CircleShape).background(if (on) p.accent else p.soft).clickable(role = Role.RadioButton) { onPick(id) }.semantics { selected = on }.padding(horizontal = 16.dp), Alignment.Center) { Text(name, color = if (on) p.accentFg else p.fg, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1) } } } }
        choice(tr("Напомнить", "Remind", "Ескерту"), (REMINDERS + now.remind).distinct().sorted().map { it to remindName(it) }, now.remind) { now = now.copy(remind = it) }
        choice(tr("Повтор", "Repeat", "Қайталау"), (REPEATS + now.rule.orEmpty()).distinct().map { it to repeatName(it) }, now.rule.orEmpty()) { now = now.copy(rule = it.ifEmpty { null }) }
        Caps(tr("Цвет", "Colour", "Түс"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (id in INKS) { val on = now.color.ifEmpty { "lilac" } == id
            Box(Modifier.size(48.dp).clip(CircleShape).border(2.dp, if (on) eventInk(id, p) else Color.Transparent, CircleShape).clickable(role = Role.RadioButton) { now = now.copy(color = id) }.semantics { selected = on; contentDescription = inkName(id) }, Alignment.Center) { Box(Modifier.size(34.dp).clip(CircleShape).background(eventInk(id, p))) } } }
        Line(tr("Место", "Place", "Орны"), now.place, tr("Адрес или ссылка", "An address or a link", "Мекенжай не сілтеме")) { now = now.copy(place = it.take(300)) }
        Line(tr("Заметка", "Note", "Жазба"), now.notes, tr("Необязательно", "Optional", "Міндетті емес")) { now = now.copy(notes = it.take(2_000)) }
        MainButton(if (store.busy) tr("Сохраняю…", "Saving…", "Сақталуда…") else tr("Сохранить", "Save", "Сақтау"), Modifier.padding(top = 4.dp).fillMaxWidth(), !store.busy && now.title.isNotBlank()) { if (!now.whole && now.end <= now.start) context.toast(tr("Конец должен быть позже начала", "The end must be after the start", "Соңы басталуынан кейін болуы керек")) else if (now.series) which = true else save("all") }
    } }
    /** The end keeps its distance when the start moves. */
    fun put(at: Long) { now = if (pick.startsWith("from")) now.copy(start = at, end = at + (now.end - now.start)) else now.copy(end = if (now.whole) dayPlus(at, 1) else at) }
    val base = if (pick.startsWith("from")) now.start else if (now.whole) dayStart(now.end - 1) else now.end
    if (pick.endsWith("day")) DayPicker(base, { pick = "" }) { day -> val clockOf = Calendar.getInstance().apply { timeInMillis = base }; put(Calendar.getInstance().apply { timeInMillis = day; set(Calendar.HOUR_OF_DAY, if (now.whole) 0 else clockOf.get(Calendar.HOUR_OF_DAY)); set(Calendar.MINUTE, if (now.whole) 0 else clockOf.get(Calendar.MINUTE)) }.timeInMillis); pick = "" }
    if (pick.endsWith("hour")) HourPicker(base, { pick = "" }) { hour, minute -> put(Calendar.getInstance().apply { timeInMillis = base; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis); pick = "" }
}
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DayPicker(at: Long, onClose: () -> Unit, onPick: (Long) -> Unit) {
    val p = LocalPalette.current
    // The picker counts days by Greenwich.
    val here = TimeZone.getDefault()
    val state = androidx.compose.material3.rememberDatePickerState(initialSelectedDateMillis = dayStart(at).let { it + here.getOffset(it) })
    val colors = androidx.compose.material3.DatePickerDefaults.colors(containerColor = p.elev)
    androidx.compose.material3.DatePickerDialog(onClose, { MainButton(tr("Готово", "Done", "Дайын"), Modifier.padding(end = 12.dp, bottom = 12.dp)) { state.selectedDateMillis?.let { picked -> val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = picked }; onPick(Calendar.getInstance().apply { clear(); set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH)) }.timeInMillis) } ?: onClose() } },
        dismissButton = { MainButton(tr("Отмена", "Cancel", "Бас тарту"), Modifier.padding(bottom = 12.dp), quiet = true) { onClose() } }, colors = colors) { androidx.compose.material3.DatePicker(state, colors = colors, title = null, showModeToggle = false) }
}
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun HourPicker(at: Long, onClose: () -> Unit, onPick: (Int, Int) -> Unit) {
    val p = LocalPalette.current
    val from = remember(at) { Calendar.getInstance().apply { timeInMillis = at } }
    val state = androidx.compose.material3.rememberTimePickerState(from.get(Calendar.HOUR_OF_DAY), from.get(Calendar.MINUTE), true)
    androidx.compose.ui.window.Dialog(onClose) { Column(Modifier.clip(RoundedCornerShape(28.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(28.dp)).padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        androidx.compose.material3.TimePicker(state)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { MainButton(tr("Отмена", "Cancel", "Бас тарту"), Modifier.weight(1f), quiet = true) { onClose() }; MainButton(tr("Готово", "Done", "Дайын"), Modifier.weight(1f)) { onPick(state.hour, state.minute) } }
    } }
}
@Composable
private fun FreeSheet(store: CalendarStore, onClose: () -> Unit, onPick: (Long) -> Unit) = Sheet(tr("Свободное время", "Free time", "Бос уақыт"), onClose) {
    val p = LocalPalette.current
    var minutes by remember { mutableIntStateOf(60) }
    var rows by remember { mutableStateOf<List<LongRange>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(minutes, store.day) { rows = null; failed = false; val found = store.free(store.day, minutes); if (found == null) failed = true else rows = found }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Text(dayName(store.day), color = p.muted, fontSize = 15.sp)
        SlidingTabs(listOf("30" to tr("30 минут", "30 minutes", "30 минут"), "60" to tr("Час", "An hour", "Сағат"), "120" to tr("2 часа", "2 hours", "2 сағат")), "$minutes", Modifier.fillMaxWidth()) { minutes = it.toInt() }
        val now = rows
        if (failed) Hint(null, tr("Не получилось посчитать", "It could not be counted", "Есептеу мүмкін болмады")) else if (now == null) Box(Modifier.fillMaxWidth().height(90.dp), Alignment.Center) { Spinner(26.dp) }
        else if (now.isEmpty()) Hint(null, tr("Таких окон в этот день нет", "There are no such gaps on this day", "Бұл күні мұндай бос уақыт жоқ"))
        else for (window in now) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).background(p.soft).clickable(role = Role.Button) { onPick(window.first) }.padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text(clock(window.first) + " – " + clock(window.last), Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(tr("Занять", "Take", "Алу"), color = p.accentText, fontWeight = FontWeight.SemiBold) }
    }
}
