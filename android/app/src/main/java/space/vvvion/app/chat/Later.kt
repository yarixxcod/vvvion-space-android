package space.vvvion.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A message or a post that waits for its time on the server. [fixed]: a sticker, its words are not changed. */
internal data class LaterItem(val id: String, val text: String, val at: Long, val problem: String? = null, val note: String = "", val fixed: Boolean = false)

/** Moments offered at once, the same as on the site (src/lib/social/later-core.ts). Only the ones still ahead. */
internal fun laterMoments(now: Long): List<Pair<String, Long>> {
    fun day(shift: Int, hour: Int) = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_MONTH, shift); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val here = Calendar.getInstance().apply { timeInMillis = now }
    val monday = ((Calendar.MONDAY - here.get(Calendar.DAY_OF_WEEK) + 7) % 7).let { if (it == 0) 7 else it }
    return listOfNotNull("hour" to (now + 3_600_000) / 60_000 * 60_000, if (here.get(Calendar.HOUR_OF_DAY) < 19) "evening" to day(0, 20) else null, "tomorrow" to day(1, 9), if (monday > 1) "monday" to day(monday, 9) else null)
}
/** For the server: the moment in the time of Greenwich. */
internal fun laterStamp(at: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(at))
internal fun laterWhen(at: Long, now: Long = System.currentTimeMillis()): String {
    val start = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    fun edge(days: Int) = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, days) }.timeInMillis
    val year = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR) != start.get(Calendar.YEAR)
    val day = when { at in edge(0) until edge(1) -> tr("сегодня", "today", "бүгін"); at in edge(1) until edge(2) -> tr("завтра", "tomorrow", "ертең")
        else -> SimpleDateFormat(if (year) "d MMMM yyyy" else "d MMMM", Locale.forLanguageTag(tr("ru", "en", "kk"))).format(Date(at)) }
    return "$day, ${clock(at)}"
}

/** A ready moment, or a day and an hour of one's own. [onPick] says whether it worked: then the sheet closes. */
@Composable
internal fun TimeSheet(title: String, verb: String, from: Long?, onClose: () -> Unit, onPick: suspend (Long) -> Boolean) = Sheet(title, onClose) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val hints = remember { laterMoments(System.currentTimeMillis()) }
    var at by remember { mutableLongStateOf(from ?: hints.first().second) }
    var pick by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((key, moment) in hints) {
            val on = moment == at
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(17.dp)).background(if (on) p.tint else p.soft).border(1.dp, if (on) p.accent else p.hair, RoundedCornerShape(17.dp)).clickable(role = Role.RadioButton) { at = moment }.padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(when (key) { "hour" -> tr("Через час", "In an hour", "Бір сағаттан кейін"); "evening" -> tr("Вечером", "This evening", "Кешке"); "tomorrow" -> tr("Завтра утром", "Tomorrow morning", "Ертең таңертең"); else -> tr("В понедельник", "On Monday", "Дүйсенбіде") })
                Text(laterWhen(moment), color = p.muted, fontSize = 14.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, icon, words) in listOf(Triple("day", Lucide.Days, laterWhen(at).substringBeforeLast(',')), Triple("hour", Lucide.Clock, clock(at))))
                Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(17.dp)).background(p.well).border(1.dp, p.line, RoundedCornerShape(17.dp)).clickable(role = Role.Button) { pick = key }.padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Glyph(icon, 18.dp, p.accentText); Text(words, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
        }
        MainButton(verb + " " + laterWhen(at), Modifier.fillMaxWidth().padding(top = 4.dp), !busy) {
            if (at < System.currentTimeMillis() + 20_000) context.toast(tr("Это время уже прошло. Выберите позже", "This time has already passed. Choose a later one", "Бұл уақыт өтіп кетті. Кейінірек уақытты таңдаңыз"))
            else { busy = true; scope.launch { if (onPick(at)) onClose() else busy = false } }
        }
    }
    fun moved(how: Calendar.() -> Unit) { at = Calendar.getInstance().apply { timeInMillis = at; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); how() }.timeInMillis; pick = "" }
    if (pick == "day") DayPicker(at, { pick = "" }) { day -> val chosen = Calendar.getInstance().apply { timeInMillis = day }; moved { set(chosen.get(Calendar.YEAR), chosen.get(Calendar.MONTH), chosen.get(Calendar.DAY_OF_MONTH)) } }
    if (pick == "hour") HourPicker(at, { pick = "" }) { hour, minute -> moved { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute) } }
}

/** What waits: send now, another time, other words, delete. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LaterSheet(title: String, now: String, rows: List<LaterItem>, onClose: () -> Unit, onText: (suspend (String, String) -> Boolean)?, onAct: suspend (String, String, Long?) -> Boolean) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var moving by remember { mutableStateOf<LaterItem?>(null) }
    var words by remember { mutableStateOf<Pair<String, String>?>(null) }
    var busy by remember { mutableStateOf("") }
    fun act(id: String, what: String) { if (busy.isEmpty()) scope.launch { busy = id; onAct(id, what, null); busy = "" } }
    Sheet(title, onClose) {
        if (rows.isEmpty()) Hint(null, tr("Здесь пусто: всё уже отправлено", "Nothing here: everything has been sent", "Мұнда бос: бәрі жіберілді"))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (row in rows) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(20.dp)).padding(start = 15.dp, end = 15.dp, top = 12.dp, bottom = 6.dp), Arrangement.spacedBy(4.dp)) {
            Text(laterWhen(row.at), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
            val own = words?.takeIf { it.first == row.id }
            if (own != null) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.well).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(12.dp)) { Field(own.second, { words = row.id to it.take(TEXT_MAX) }, tr("Сообщение", "Message", "Хабарлама"), Modifier.fillMaxWidth(), lines = 6) }
            else Text(row.text.ifEmpty { row.note }, maxLines = 5, overflow = TextOverflow.Ellipsis, lineHeight = 21.sp)
            row.problem?.let { Text(it, color = p.danger, fontSize = 14.sp, lineHeight = 18.sp) }
            FlowRow(Modifier.offset(x = (-8).dp)) {
                @Composable fun tap(text: String, danger: Boolean = false, run: () -> Unit) = Text(text, Modifier.clip(RoundedCornerShape(12.dp)).clickable(busy.isEmpty(), role = Role.Button, onClick = run).padding(horizontal = 8.dp, vertical = 12.dp), color = if (danger) p.danger else p.accentText, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
                if (own != null) {
                    tap(tr("Сохранить", "Save", "Сақтау")) { scope.launch { busy = row.id; if (onText?.invoke(row.id, own.second) == true) words = null; busy = "" } }
                    tap(tr("Отмена", "Cancel", "Бас тарту")) { words = null }
                } else {
                    tap(now) { act(row.id, "now") }
                    tap(tr("Другое время", "Change the time", "Басқа уақыт")) { moving = row }
                    if (onText != null && !row.fixed) tap(tr("Изменить", "Edit", "Өзгерту")) { words = row.id to row.text }
                    tap(tr("Удалить", "Delete", "Жою"), true) { act(row.id, "delete") }
                }
            }
        } }
    }
    moving?.let { row -> TimeSheet(tr("Другое время", "Change the time", "Басқа уақыт"), tr("Перенести на", "Move to", "Ауыстыру:"), row.at, { moving = null }) { at -> onAct(row.id, "time", at) } }
}

@Composable
internal fun LaterBar(rows: List<LaterItem>, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val p = LocalPalette.current
    val first = rows.firstOrNull() ?: return
    val bad = rows.any { it.problem != null }
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp).isle(p, RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(Lucide.Clock, 17.dp, if (bad) p.danger else p.accentText)
        Text(if (bad) tr("Отложенное не ушло. Посмотреть", "A scheduled one was not sent. View", "Кейінге қалдырылған жіберілмеді. Қарау") else tr("Отложено", "Scheduled", "Кейінге қалдырылды") + ": ${rows.size}", Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!bad) Text(laterWhen(first.at), color = p.muted, fontSize = 13.sp)
    }
}

/** The button that sends: a tap sends now, a hold asks for a time. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SendButton(icon: ImageVector, label: String, onHold: (() -> Unit)?, onClick: () -> Unit) {
    val p = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    Box(Modifier.size(48.dp).springy(touch, .86f).clip(CircleShape).background(p.accent)
        .combinedClickable(touch, ripple(), role = Role.Button, onLongClickLabel = if (onHold == null) null else tr("Отправить позже", "Send later", "Кейін жіберу"), onLongClick = onHold, onClick = onClick)
        .semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, 21.dp, p.accentFg) }
}
