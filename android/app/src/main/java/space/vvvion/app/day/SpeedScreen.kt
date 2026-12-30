package space.vvvion.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.ln

private fun figure(value: Double?, whole: Boolean = false): String = if (value == null) "—" else String.format(Locale(chatLang()), if (whole || value >= 100) "%.0f" else "%.1f", value)
/** Slow lines take as much of the dial as fast ones: 1, 10, 100 and 1000 stand at equal steps. */
internal fun onDial(value: Double): Float = (ln(1 + value) / ln(1_001.0)).toFloat().coerceIn(0f, 1f)

@Composable
internal fun SpeedScreen(store: SpeedStore, low: Dp) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val shown = LocalShown.current
    val mbit = tr("Мбит/с", "Mbps", "Мбит/с"); val ms = tr("мс", "ms", "мс")
    DisposableEffect(shown) { onDispose { if (store.busy) store.stop() } }
    val busy by remember { derivedStateOf { store.busy } }
    Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = low + 16.dp), Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().plate(p, p.accent, 30.dp).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            SpeedDial(store)
            SpeedNote(store)
            // Both ways side by side, during the test and after it.
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { SpeedWay(store, "down", Modifier.weight(1f)); SpeedWay(store, "up", Modifier.weight(1f)) }
            val drawn by remember { derivedStateOf { store.line.size > 1 } }
            if (drawn) Trace(store)
            store.problem?.let { Text(it, color = p.danger, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center) }
            if (!busy) SlidingTabs(listOf("quick" to tr("Быстрый", "Quick", "Жылдам"), "precise" to tr("Точный", "Precise", "Дәл")), if (store.precise) "precise" else "quick", Modifier.fillMaxWidth()) { store.precise = it == "precise" }
            IconButton(if (busy) Icons.Stop else if (store.phase == "done") Icons.Again else Icons.Play, if (busy) tr("Остановить", "Stop", "Тоқтату") else if (store.phase == "done") tr("Проверить ещё раз", "Test again", "Қайта тексеру") else tr("Начать проверку", "Start the test", "Тексеруді бастау"), Modifier.fillMaxWidth()) { if (store.busy) store.stop() else store.start() }
            Text((if (store.precise) tr("Точнее на быстрых линиях, до 370 МБ трафика.", "More precise on fast lines, up to 370 MB of data.", "Жылдам желіде дәлірек, 370 МБ дейін трафик.") else tr("До 25 МБ трафика.", "Up to 25 MB of data.", "25 МБ дейін трафик.")) + if (store.precise && store.metered) tr(" Сейчас вы не в Wi‑Fi.", " You are not on Wi‑Fi now.", " Қазір Wi‑Fi емес.") else "", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
        }
        SpeedParts(store)
        val done by remember { derivedStateOf { store.phase == "done" } }
        if (done) {
            val speed = store.speed
            PartHead(tr("На что хватит", "What it is good for", "Неге жетеді"))
            Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(6.dp)) { for ((id, grade) in goodFor(speed)) {
                val (icon, name) = when (id) { "hd" -> Icons.Play to tr("Видео HD", "HD video", "HD бейне"); "uhd" -> Lucide.Screens to tr("Видео 4K", "4K video", "4K бейне"); "calls" -> Lucide.Cam to tr("Видеозвонки", "Video calls", "Бейнеқоңыраулар"); "games" -> Lucide.Shapes to tr("Онлайн-игры", "Online games", "Онлайн ойындар"); else -> Lucide.Drive to tr("Большие файлы", "Big files", "Үлкен файлдар") }
                val tone = when (grade) { 2 -> p.ok; 1 -> Hue.Amber.ink(p); else -> p.danger }
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 10.dp).semantics(true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(icon, 20.dp, p.accentText); Text(name, Modifier.weight(1f)); Tag(when (grade) { 2 -> tr("Отлично", "Great", "Тамаша"); 1 -> tr("С перебоями", "With breaks", "Үзіліспен"); else -> tr("Не хватит", "Not enough", "Жетпейді") }, tone) }
            } }
            IconButton(Icons.Share, tr("Поделиться результатом", "Share the result", "Нәтижемен бөлісу"), Modifier.fillMaxWidth(), quiet = true) { ChatFiles.shareText(context, tr("Скорость интернета", "Internet speed", "Интернет жылдамдығы") + ": ↓ ${figure(speed.down)} $mbit, ↑ ${figure(speed.up)} $mbit, ${figure(speed.ping, true)} $ms. vvvion.space") }
        }
        if (store.past.isNotEmpty()) {
            PartHead(tr("Прошлые проверки", "Past tests", "Бұрынғы тексерулер")) { MainButton(tr("Очистить", "Clear", "Тазалау"), quiet = true) { store.forget() } }
            Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(horizontal = 14.dp, vertical = 6.dp)) { for (one in store.past) Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).semantics(true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Text(listTime(one.at), Modifier.weight(1f), color = p.muted, fontSize = 14.sp, maxLines = 1); Text("↓ ${figure(one.down)}", fontWeight = FontWeight.SemiBold); Text("↑ ${figure(one.up)}"); Text("${figure(one.ping, true)} $ms", color = p.muted, fontSize = 14.sp) } }
        }
    }
}
// Every number that changes while the test runs is a piece of its own: five times a second only these few are drawn again and not the whole page.

@Composable
private fun SpeedDial(store: SpeedStore) = Box(Modifier.size(248.dp), Alignment.Center) {
    val p = LocalPalette.current
    val phase = store.phase
    val value = if (phase == "ping") store.speed.ping else if (phase == "done") store.speed.down else store.live ?: store.speed.down
    val ink = if (phase == "up") Hue.Green.ink(p) else p.accent
    val at = animateFloatAsState(if (value == null || phase == "ping") 0f else onDial(value), Motion.firm(), label = "dial")
    // The arc moves on a layer of its own, and its colours are mixed once.
    Box(Modifier.fillMaxSize().padding(12.dp).graphicsLayer { }.drawWithCache {
        val stroke = Stroke(15.dp.toPx(), cap = StrokeCap.Round); val colours = Brush.sweepGradient(listOf(ink.copy(alpha = .55f), ink))
        onDrawBehind { drawArc(p.line, 135f, 270f, false, style = stroke); if (at.value > 0f) drawArc(colours, 135f, 270f * at.value, false, style = stroke) }
    })
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(figure(value, phase == "ping"), fontSize = 54.sp, lineHeight = 60.sp, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"))
        Text(if (phase == "ping") tr("мс", "ms", "мс") else tr("Мбит/с", "Mbps", "Мбит/с"), color = p.muted, fontSize = 15.sp)
    }
}
@Composable
private fun SpeedNote(store: SpeedStore) {
    val speed by remember { derivedStateOf { store.speed.place } }
    Text(when (store.phase) { "ping" -> tr("Измеряем задержку", "Measuring the latency", "Кідірісті өлшеу"); "down" -> tr("Шаг 1 из 2: измеряем скачивание", "Measuring the download", "Жүктеуді өлшеу"); "up" -> tr("Шаг 2 из 2: измеряем отправку", "Measuring the upload", "Жіберуді өлшеу"); "done" -> tr("Готово", "Done", "Дайын") + if (speed.isEmpty()) "" else tr(", сервер: ", ", server: ", ", сервер: ") + speed; else -> tr("Проверьте своё соединение", "Check your connection", "Байланысты тексеріңіз") },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
}
@Composable
private fun SpeedWay(store: SpeedStore, id: String, modifier: Modifier) {
    val p = LocalPalette.current
    val hue = if (id == "up") Hue.Green.ink(p) else p.accent
    val now by remember { derivedStateOf { store.phase == id } }
    val words by remember { derivedStateOf { figure(if (store.phase == id) store.live else if (id == "up") store.speed.up else store.speed.down) } }
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(hue.copy(alpha = if (now) .18f else .08f)).border(1.5.dp, if (now) hue else Color.Transparent, RoundedCornerShape(22.dp)).padding(14.dp).semantics(true) { }, Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(if (id == "up") Icons.Up else Icons.ArrowDown, 17.dp, hue); Text(if (id == "up") tr("Отправка", "Upload", "Жіберу") else tr("Скачивание", "Download", "Жүктеу"), color = p.muted, fontSize = 14.sp, maxLines = 1) }
        Text(words, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, maxLines = 1, style = TextStyle(fontFeatureSettings = "tnum"))
        Text(tr("Мбит/с", "Mbps", "Мбит/с"), color = p.muted, fontSize = 13.sp)
    }
}
@Composable
private fun SpeedParts(store: SpeedStore) {
    val p = LocalPalette.current
    val ms = tr("мс", "ms", "мс")
    for (pair in listOf(
        Fourth(Lucide.Clock, tr("Задержка", "Latency", "Кідіріс"), { figure(store.speed.ping, true) }, ms), Fourth(Lucide.Gauge, tr("Под нагрузкой", "Under load", "Жүктемеде"), { figure(store.speed.loaded, true) }, ms),
        Fourth(Lucide.Waves, tr("Разброс", "Jitter", "Ауытқу"), { figure(store.speed.jitter) }, ms), Fourth(Lucide.Fetch, tr("Потрачено", "Used", "Жұмсалды"), { if (store.speed.spent > 0) figure(store.speed.spent / 1e6, true) else "—" }, tr("МБ", "MB", "МБ")),
    ).chunked(2)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (one in pair) Column(Modifier.weight(1f).plate(p, round = 20.dp).padding(13.dp).semantics(true) { }, Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(one.icon, 16.dp, p.accentText); Text(one.name, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1) }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) { SpeedValue(one.value); Text(one.unit, Modifier.padding(bottom = 3.dp), color = p.muted, fontSize = 13.sp) }
    } }
}
private class Fourth(val icon: ImageVector, val name: String, val value: () -> String, val unit: String)
@Composable
private fun SpeedValue(value: () -> String) { val words by remember { derivedStateOf(value) }; Text(words, fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold) }

/** The pace of every moment of the test: first the download, then the upload. */
@Composable
private fun Trace(store: SpeedStore) {
    val p = LocalPalette.current
    val inks = remember(p) { listOf("down" to p.accent, "up" to Hue.Green.ink(p)) }
    val path = remember { Path() }
    // The line is read while it is drawn: a new point draws the graph again and nothing else.
    Canvas(Modifier.fillMaxWidth().height(56.dp).graphicsLayer { }) {
        val line = store.line; if (line.size < 2) return@Canvas
        val top = maxOf(1.0, line.maxOf { it.second }); val step = size.width / maxOf(40, line.size - 1); val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        for ((phase, ink) in inks) {
            path.reset(); var begun = false
            line.forEachIndexed { at, (kind, value) -> if (kind == phase) { val x = at * step; val y = (size.height - 3 - (size.height - 6) * (value / top)).toFloat(); if (begun) path.lineTo(x, y) else path.moveTo(x, y); begun = true } }
            if (begun) drawPath(path, ink, style = stroke)
        }
    }
}
