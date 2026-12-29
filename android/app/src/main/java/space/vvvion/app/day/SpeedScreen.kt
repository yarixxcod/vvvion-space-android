package space.vvvion.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
    val speed = store.speed
    val value = if (store.phase == "ping") speed.ping else if (store.phase == "done") speed.down else store.live ?: speed.down
    val ink = if (store.phase == "up") Hue.Green.ink(p) else p.accent
    Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = low + 16.dp), Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().plate(p, ink, 30.dp).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(248.dp), Alignment.Center) {
                val at by animateFloatAsState(if (value == null || store.phase == "ping") 0f else onDial(value), Motion.firm(), label = "dial")
                val back = p.line
                Canvas(Modifier.fillMaxSize().padding(12.dp)) {
                    val stroke = Stroke(15.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(back, 135f, 270f, false, style = stroke)
                    if (at > 0f) drawArc(Brush.sweepGradient(listOf(ink.copy(alpha = .55f), ink)), 135f, 270f * at, false, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(figure(value, store.phase == "ping"), fontSize = 54.sp, lineHeight = 60.sp, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"))
                    Text(if (store.phase == "ping") ms else mbit, color = p.muted, fontSize = 15.sp)
                }
            }
            Text(when (store.phase) { "ping" -> tr("Измеряем задержку", "Measuring the latency", "Кідірісті өлшеу"); "down" -> tr("Шаг 1 из 2: измеряем скачивание", "Measuring the download", "Жүктеуді өлшеу"); "up" -> tr("Шаг 2 из 2: измеряем отправку", "Measuring the upload", "Жіберуді өлшеу"); "done" -> tr("Готово", "Done", "Дайын") + if (speed.place.isEmpty()) "" else tr(", сервер: ", ", server: ", ", сервер: ") + speed.place; else -> tr("Проверьте своё соединение", "Check your connection", "Байланысты тексеріңіз") },
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            // Both ways side by side, during the test and after it.
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for ((id, icon, name) in listOf(Triple("down", Icons.ArrowDown, tr("Скачивание", "Download", "Жүктеу")), Triple("up", Icons.Up, tr("Отправка", "Upload", "Жіберу")))) {
                val hue = if (id == "up") Hue.Green.ink(p) else p.accent
                val now = store.phase == id
                Column(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(hue.copy(alpha = if (now) .18f else .08f)).border(1.5.dp, if (now) hue else Color.Transparent, RoundedCornerShape(22.dp)).padding(14.dp).semantics(true) { }, Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(icon, 17.dp, hue); Text(name, color = p.muted, fontSize = 14.sp, maxLines = 1) }
                    Text(figure(if (now) store.live else if (id == "up") speed.up else speed.down), fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, maxLines = 1, style = TextStyle(fontFeatureSettings = "tnum"))
                    Text(mbit, color = p.muted, fontSize = 13.sp)
                }
            } }
            if (store.line.size > 1) Trace(store.line)
            store.problem?.let { Text(it, color = p.danger, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center) }
            if (!store.busy) SlidingTabs(listOf("quick" to tr("Быстрый", "Quick", "Жылдам"), "precise" to tr("Точный", "Precise", "Дәл")), if (store.precise) "precise" else "quick", Modifier.fillMaxWidth()) { store.precise = it == "precise" }
            IconButton(if (store.busy) Icons.Stop else if (store.phase == "done") Icons.Again else Icons.Play, if (store.busy) tr("Остановить", "Stop", "Тоқтату") else if (store.phase == "done") tr("Проверить ещё раз", "Test again", "Қайта тексеру") else tr("Начать проверку", "Start the test", "Тексеруді бастау"), Modifier.fillMaxWidth()) { if (store.busy) store.stop() else store.start() }
            Text((if (store.precise) tr("Точнее на быстрых линиях, до 370 МБ трафика.", "More precise on fast lines, up to 370 MB of data.", "Жылдам желіде дәлірек, 370 МБ дейін трафик.") else tr("До 25 МБ трафика.", "Up to 25 MB of data.", "25 МБ дейін трафик.")) + if (store.precise && store.metered) tr(" Сейчас вы не в Wi‑Fi.", " You are not on Wi‑Fi now.", " Қазір Wi‑Fi емес.") else "", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
        }
        for (pair in listOf(
            Fourth(Lucide.Clock, tr("Задержка", "Latency", "Кідіріс"), figure(speed.ping, true), ms), Fourth(Lucide.Gauge, tr("Под нагрузкой", "Under load", "Жүктемеде"), figure(speed.loaded, true), ms),
            Fourth(Lucide.Waves, tr("Разброс", "Jitter", "Ауытқу"), figure(speed.jitter), ms), Fourth(Lucide.Fetch, tr("Потрачено", "Used", "Жұмсалды"), if (speed.spent > 0) figure(speed.spent / 1e6, true) else "—", tr("МБ", "MB", "МБ")),
        ).chunked(2)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (one in pair) Column(Modifier.weight(1f).plate(p, round = 20.dp).padding(13.dp).semantics(true) { }, Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(one.icon, 16.dp, p.accentText); Text(one.name, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1) }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) { Text(one.value, fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold); Text(one.unit, Modifier.padding(bottom = 3.dp), color = p.muted, fontSize = 13.sp) }
        } }
        if (store.phase == "done") {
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
private class Fourth(val icon: ImageVector, val name: String, val value: String, val unit: String)

/** The pace of every moment of the test: first the download, then the upload. */
@Composable
private fun Trace(line: List<Pair<String, Double>>) {
    val p = LocalPalette.current
    val inks = mapOf("down" to p.accent, "up" to Hue.Green.ink(p))
    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
        val top = maxOf(1.0, line.maxOf { it.second })
        val step = size.width / maxOf(40, line.size - 1)
        for ((phase, ink) in inks) {
            val points = line.mapIndexedNotNull { at, (kind, value) -> if (kind == phase) Offset(at * step, (size.height - 3 - (size.height - 6) * (value / top)).toFloat()) else null }
            if (points.size > 1) drawPath(Path().apply { points.forEachIndexed { at, point -> if (at == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) } }, ink, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
