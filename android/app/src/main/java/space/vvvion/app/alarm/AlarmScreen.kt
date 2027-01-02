package space.vvvion.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import java.util.UUID

/** Alarm clock, timer and stopwatch. The same list is on the site, and the agent sets them by a word. */
@Composable
internal fun AlarmScreen(low: Dp, first: String = "alarm") {
    val context = LocalContext.current
    val wire = LocalWire.current
    val shown = LocalShown.current
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(first) }
    var edit by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(shown) { AlarmBook.wake(context); if (shown) AlarmBook.sync(context.applicationContext, wire) }
    Refreshable({ AlarmBook.sync(context.applicationContext, wire) }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "tabs") { SlidingTabs(listOf("alarm" to tr("Будильник", "Alarm", "Оятқыш"), "timer" to tr("Таймер", "Timer", "Таймер"), "watch" to tr("Секундомер", "Stopwatch", "Секундомер")), tab, Modifier.fillMaxWidth()) { tab = it } }
            if (tab != "watch") item(key = "needs") { Needs() }
            when (tab) {
                "alarm" -> {
                    val rows = AlarmBook.rows.filter { !it.timer }
                    item(key = "next") { Next(rows) { edit = Alarm("", hour = 7) } }
                    if (rows.isEmpty()) item(key = "none") { Hint(tr("Будильников нет", "No alarms", "Оятқыш жоқ"), tr("Добавьте кнопкой или напишите ИИ: «Разбуди меня завтра в 7».", "Add one with the button or write to the AI: “Wake me tomorrow at 7”.", "Түймемен қосыңыз не ЖИ-ге жазыңыз: «Ертең 7-де оят».")) }
                    items(rows, key = { it.id }) { row -> AlarmRow(row, Modifier.animateItem()) { edit = row } }
                }
                "timer" -> { item(key = "new") { NewTimer() }; items(AlarmBook.rows.filter { it.timer }, key = { it.id }) { row -> TimerRow(row, Modifier.animateItem()) } }
                else -> item(key = "watch") { Stopwatch() }
            }
        }
    }
    edit?.let { AlarmEdit(it) { edit = null } }
}

/** What would keep the phone silent: said before it happens. */
@Composable
private fun Needs() {
    val context = LocalContext.current
    val host = LocalHost.current
    val p = LocalPalette.current
    val shown = LocalShown.current
    var beat by remember { mutableIntStateOf(0) }
    // The person comes back from the settings.
    LaunchedEffect(shown) { while (shown) { delay(1_500); beat++ } }
    val notes = remember(beat) { AppNotifier.canNotify(context) }
    val full = remember(beat) { Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() != false }
    val exact = remember(beat) { AlarmBook.exact(context) }
    val loud = remember(beat) { (context.getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 1) > 0 }
    fun open(action: String) { try { context.startActivity(Intent(action, Uri.parse("package:" + context.packageName))) } catch (_: RuntimeException) { host.allowNotices() } }
    val rows = listOfNotNull(
        if (!notes) Triple(Icons.Bell, tr("Разрешите уведомления", "Allow notifications", "Хабарландыруға рұқсат беріңіз"), tr("Без них экран будильника не откроется", "The alarm screen cannot open without them", "Онсыз оятқыш экраны ашылмайды")) to { host.allowNotices() } else null,
        if (!full) Triple(Lucide.Screens, tr("Разрешите показ на весь экран", "Allow full-screen alarms", "Толық экранға рұқсат беріңіз"), tr("Чтобы будильник открывался на заблокированном телефоне", "So that the alarm opens on a locked phone", "Оятқыш құлыпталған телефонда ашылуы үшін")) to { open("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT") } else null,
        if (!exact) Triple(Lucide.Clock, tr("Разрешите точные будильники", "Allow exact alarms", "Дәл оятқышқа рұқсат беріңіз"), tr("Иначе звонок может опоздать", "Otherwise it may ring late", "Әйтпесе қоңырау кешігуі мүмкін")) to { open("android.settings.REQUEST_SCHEDULE_EXACT_ALARM") } else null,
        if (!loud) Triple(Lucide.SoundOff, tr("Громкость будильника на нуле", "The alarm volume is zero", "Оятқыш дыбысы нөлде"), tr("Нажмите, чтобы прибавить", "Tap to turn it up", "Көтеру үшін басыңыз")) to { context.getSystemService(AudioManager::class.java)?.run { try { setStreamVolume(AudioManager.STREAM_ALARM, getStreamMaxVolume(AudioManager.STREAM_ALARM) * 2 / 3, AudioManager.FLAG_SHOW_UI) } catch (_: SecurityException) { } }; beat++; Unit } else null,
    )
    if (rows.isNotEmpty()) Column(Modifier.fillMaxWidth().plate(p, p.danger, 22.dp).padding(4.dp)) { for ((words, run) in rows) ActionRow(words.first, words.second, note = words.third, onClick = run) }
}
@Composable
private fun Next(rows: List<Alarm>, onAdd: () -> Unit) {
    val p = LocalPalette.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(10_000) } }
    val at = rows.mapNotNull { (AlarmBook.later[it.id] ?: nextRing(it, now)).takeIf { at -> at > now } }.minOrNull()
    Row(Modifier.fillMaxWidth().plate(p, p.accent, 28.dp).padding(start = 18.dp, end = 14.dp, top = 16.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (at == null) tr("Ничего не заведено", "Nothing is set", "Ештеңе қойылмаған") else tr("Ближайший звонок через", "The next one rings in", "Келесі қоңырауға дейін"), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
            Text(if (at == null) tr("Спите спокойно", "Sleep well", "Тыныш ұйықтаңыз") else untilWords(at - now), fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(Icons.Plus, tr("Добавить", "Add", "Қосу"), round = 22.dp, onClick = onAdd)
    }
}
@Composable
private fun AlarmRow(row: Alarm, modifier: Modifier, onEdit: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val later = AlarmBook.later[row.id]
    Row(modifier.fillMaxWidth().plate(p, round = 24.dp).clickable(role = Role.Button, onClick = onEdit).padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(alarmClock(row), color = if (row.on || later != null) p.fg else p.faint, fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.Medium)
            Text(listOf(row.label, if (later != null) tr("отложен до ", "snoozed until ", "кейінге: ") + clock(later) else daysName(row)).filter { it.isNotEmpty() }.joinToString(", "), color = if (later != null) p.accentText else p.muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (later != null) RoundButton(Icons.Close, tr("Не звонить после паузы", "Do not ring after the snooze", "Кейін шырылдамау"), { AlarmBook.calm(context, row.id) })
        Box(Modifier.size(66.dp, 56.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Switch) { AlarmBook.save(context, row.copy(on = !row.on, day = null)) }.semantics { contentDescription = alarmClock(row); stateDescription = if (row.on) tr("Включено", "On", "Қосулы") else tr("Выключено", "Off", "Өшірулі") }, Alignment.Center) { Toggle(row.on) }
    }
}

/** A column of numbers a finger turns. It has no end: after the last comes the first. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Wheel(count: Int, value: Int, name: String, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val tall = 58.dp
    // As big as the wheel, whatever size of letters the phone has: larger ones would be cut.
    val digits = with(androidx.compose.ui.platform.LocalDensity.current) { 38.dp.toSp() }
    val middle = remember(count) { (100_000 / count) * count }
    val list = rememberLazyListState(middle + value - 1)
    val told by rememberUpdatedState(onChange)
    val held by rememberUpdatedState(value)
    LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex + (if (list.firstVisibleItemScrollOffset > (list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1) / 2) 1 else 0) }.distinctUntilChanged().collect { val now = (it + 1) % count; if (now != held) { Buzz.tick(context); told(now) } } }
    // A value set by a button and not by the finger.
    LaunchedEffect(value) { val now = (list.firstVisibleItemIndex + 1) % count; if (!list.isScrollInProgress && now != value) list.scrollToItem(list.firstVisibleItemIndex + value - now) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(tall * 3).fillMaxWidth().semantics(true) { contentDescription = name; stateDescription = "$value"; customActions = listOf(CustomAccessibilityAction(tr("Больше", "More", "Көбірек")) { scope.launch { list.scrollToItem(list.firstVisibleItemIndex + 1) }; true }, CustomAccessibilityAction(tr("Меньше", "Less", "Азырақ")) { scope.launch { list.scrollToItem(list.firstVisibleItemIndex - 1) }; true }) }, Alignment.Center) {
            Box(Modifier.fillMaxWidth().height(tall).clip(RoundedCornerShape(18.dp)).background(p.soft))
            LazyColumn(Modifier.fillMaxSize().clearAndSetSemantics { }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to Color.Transparent, .34f to Color.Black, .66f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn) }, list, flingBehavior = rememberSnapFlingBehavior(list), horizontalAlignment = Alignment.CenterHorizontally) {
                items(200_000) { at -> val n = at % count; Box(Modifier.fillMaxWidth().height(tall).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { scope.launch { list.animateScrollToItem(at - 1) } }, Alignment.Center) { Text("%02d".format(n), fontSize = digits, lineHeight = digits * 1.2f, fontWeight = FontWeight.Medium, maxLines = 1) } }
            }
        }
        Text(name, Modifier.padding(top = 4.dp), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
    }
}
@Composable
private fun <T> Choice(title: String, all: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
    val p = LocalPalette.current
    Caps(title)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for ((id, name) in all) { val on = id == current
        Box(Modifier.height(46.dp).clip(CircleShape).background(if (on) p.accent else p.soft).clickable(role = Role.RadioButton) { onPick(id) }.semantics { selected = on }.padding(horizontal = 16.dp), Alignment.Center) { Text(name, color = if (on) p.accentFg else p.fg, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1) } } }
}
@Composable
private fun AlarmEdit(first: Alarm, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val fresh = first.id.isEmpty()
    var row by remember { mutableStateOf(if (fresh) { val at = java.util.Calendar.getInstance().apply { add(java.util.Calendar.HOUR_OF_DAY, 1) }; first.copy(hour = at.get(java.util.Calendar.HOUR_OF_DAY), minute = 0) } else first) }
    val trial = remember { Trial(context) }
    DisposableEffect(Unit) { onDispose { trial.stop() } }
    Sheet(if (fresh) tr("Новый будильник", "New alarm", "Жаңа оятқыш") else tr("Будильник", "Alarm", "Оятқыш"), onClose) { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 320.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Wheel(24, row.hour, tr("часы", "hours", "сағат"), Modifier.weight(1f)) { row = row.copy(hour = it, day = null) }
            Wheel(60, row.minute, tr("минуты", "minutes", "минут"), Modifier.weight(1f)) { row = row.copy(minute = it, day = null) }
        }
        val moment = System.currentTimeMillis()
        Text(tr("Зазвонит через ", "Rings in ", "Шырылдайды: ") + untilWords(nextRing(row.copy(on = true, day = onceDay(row.hour, row.minute, moment)), moment) - moment), Modifier.fillMaxWidth(), color = p.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { weekdays().forEachIndexed { at, name -> val on = row.days and (1 shl at) != 0
            Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) p.accent else p.soft).clickable(role = Role.Checkbox) { row = row.copy(days = row.days xor (1 shl at), day = null) }.semantics { selected = on }, Alignment.Center) { Text(name, color = if (on) p.accentFg else p.fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) } } }
        Line(tr("Название", "Name", "Атауы"), row.label, tr("Например, «На работу»", "For example, “Work”", "Мысалы, «Жұмысқа»")) { row = row.copy(label = it.take(80)) }
        Choice(tr("Звук", "Sound", "Дыбыс"), ALARM_SOUNDS.map { it to soundName(it) }, row.sound) { row = row.copy(sound = it); trial.play(it) }
        Choice(tr("Отложить на", "Snooze for", "Кейінге қалдыру"), listOf(5, 10, 15, 20).plus(row.snooze).distinct().sorted().map { it to tr("$it мин", "$it min", "$it мин") }, row.snooze) { row = row.copy(snooze = it) }
        Card { SwitchRow(Lucide.TrendUp, tr("Громкость растёт плавно", "The volume grows slowly", "Дыбыс біртіндеп өседі"), "", row.rising) { row = row.copy(rising = it) }; SwitchRow(Lucide.Device, tr("Вибрация", "Vibration", "Діріл"), "", row.buzz) { row = row.copy(buzz = it) } }
        MainButton(tr("Сохранить", "Save", "Сақтау"), Modifier.fillMaxWidth()) { AlarmBook.save(context, row.copy(id = row.id.ifEmpty { UUID.randomUUID().toString() }, on = true)); Buzz.done(context); onClose() }
        if (!fresh) MainButton(tr("Удалить", "Delete", "Жою"), Modifier.fillMaxWidth(), quiet = true) { AlarmBook.drop(context, row.id); onClose() }
    } }
}
/** The sound as it will ring, for a few seconds. */
private class Trial(private val context: Context) {
    private var player: android.media.MediaPlayer? = null
    private val hand = android.os.Handler(android.os.Looper.getMainLooper())
    fun play(sound: String) {
        stop()
        val raw = when (sound) { "bell" -> R.raw.alarm_bell; "pulse" -> R.raw.alarm_pulse; "birds" -> R.raw.alarm_birds; else -> R.raw.alarm_dawn }
        player = try { android.media.MediaPlayer.create(context, raw, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build(), 0)?.apply { start() } } catch (_: RuntimeException) { null }
        hand.postDelayed(::stop, 5_000)
    }
    fun stop() { hand.removeCallbacksAndMessages(null); player?.release(); player = null }
}

@Composable
private fun NewTimer() {
    val p = LocalPalette.current
    val context = LocalContext.current
    var hour by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var minute by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(5) }
    var second by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val all = hour * 3600 + minute * 60 + second
    Column(Modifier.fillMaxWidth().plate(p, p.accent, 28.dp).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 380.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            Wheel(24, hour, tr("часы", "hours", "сағат"), Modifier.weight(1f)) { hour = it }; Wheel(60, minute, tr("минуты", "minutes", "минут"), Modifier.weight(1f)) { minute = it }; Wheel(60, second, tr("секунды", "seconds", "секунд"), Modifier.weight(1f)) { second = it }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (n in listOf(1, 3, 5, 10, 15, 30, 45)) { val on = all == n * 60
            Box(Modifier.height(44.dp).clip(CircleShape).background(if (on) p.tint else p.soft).clickable(role = Role.Button) { hour = 0; minute = n; second = 0 }.padding(horizontal = 15.dp), Alignment.Center) { Text(tr("$n мин", "$n min", "$n мин"), color = if (on) p.accentText else p.fg, fontSize = 15.sp, fontWeight = FontWeight.Medium) } } }
        IconButton(Icons.Play, tr("Запустить", "Start", "Бастау"), Modifier.fillMaxWidth(), enabled = all > 0) { AlarmBook.save(context, Alarm(UUID.randomUUID().toString(), timer = true, seconds = all, rising = false)) }
    }
}
@Composable
private fun TimerRow(row: Alarm, modifier: Modifier) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val end = AlarmBook.later[row.id] ?: if (row.on) row.endsAt else 0
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(end) { while (end > System.currentTimeMillis()) { now = System.currentTimeMillis(); delay(100) }; now = System.currentTimeMillis() }
    val runs = end > now
    Row(modifier.fillMaxWidth().plate(p, round = 24.dp).padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        val part = if (runs) ((end - now) / (row.seconds * 1_000f)).coerceIn(0f, 1f) else 0f
        Box(Modifier.size(52.dp), Alignment.Center) { Canvas(Modifier.fillMaxSize().padding(2.dp)) { val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round); drawCircle(p.hair, style = line); if (part > 0) drawArc(p.accent, -90f, 360 * part, false, style = line) }; Glyph(Lucide.Timer, 22.dp, if (runs) p.accentText else p.muted) }
        Column(Modifier.weight(1f)) {
            Text(timerClock(if (runs) (end - now + 999) / 1_000 else row.seconds.toLong()), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(listOf(row.label, if (runs) tr("до ", "until ", "дейін: ") + clock(end) else tr("Закончен", "Finished", "Аяқталды")).filter { it.isNotEmpty() }.joinToString(", "), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!runs) RoundButton(Icons.Again, tr("Запустить снова", "Start again", "Қайта бастау"), { AlarmBook.save(context, row.copy(on = true)) })
        RoundButton(if (runs) Icons.Stop else Icons.Trash, if (runs) tr("Остановить", "Stop", "Тоқтату") else tr("Удалить", "Delete", "Жою"), { if (runs) AlarmBook.save(context, row.copy(on = false)) else AlarmBook.drop(context, row.id) })
    }
}
@Composable
private fun Stopwatch() {
    val p = LocalPalette.current
    val book = AlarmBook
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val runs = book.since > 0
    LaunchedEffect(runs) { while (runs) { withFrameMillis { }; now = SystemClock.elapsedRealtime() } }
    val gone = book.before + if (runs) (now - book.since).coerceAtLeast(0) else 0
    fun fine(ms: Long) = timerClock(ms / 1_000) + tr(",", ".", ",") + "%02d".format(ms / 10 % 100)
    Column(Modifier.fillMaxWidth().plate(p, p.accent, 28.dp).padding(20.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        Text(fine(gone), Modifier.padding(vertical = 18.dp), fontSize = 56.sp, lineHeight = 64.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            if (runs) IconButton(Icons.Flag, tr("Круг", "Lap", "Айналым"), Modifier.weight(1f), quiet = true) { book.laps = (listOf(gone) + book.laps).take(200) }
            else if (gone > 0) IconButton(Icons.Again, tr("Сбросить", "Reset", "Тастау"), Modifier.weight(1f), quiet = true) { book.before = 0; book.laps = emptyList() }
            IconButton(if (runs) Icons.Pause else Icons.Play, if (runs) tr("Пауза", "Pause", "Кідіріс") else if (gone > 0) tr("Дальше", "Go on", "Жалғастыру") else tr("Старт", "Start", "Бастау"), Modifier.weight(1f)) { val at = SystemClock.elapsedRealtime(); if (runs) { book.before += at - book.since; book.since = 0 } else { now = at; book.since = at } }
        }
        if (book.laps.isNotEmpty()) Column(Modifier.fillMaxWidth()) { book.laps.forEachIndexed { at, moment -> Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), Arrangement.spacedBy(12.dp)) { Text(tr("Круг ", "Lap ", "Айналым ") + (book.laps.size - at), Modifier.weight(1f), color = p.muted, fontSize = 15.sp); Text("+" + fine(moment - (book.laps.getOrNull(at + 1) ?: 0)), fontSize = 15.sp, fontWeight = FontWeight.Medium); Text(fine(moment), color = p.muted, fontSize = 15.sp) } } }
    }
}
