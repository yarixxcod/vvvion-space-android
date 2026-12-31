package space.vvvion.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** What only the app itself knows about this installation, and the few things that are done with it as a whole. */
internal class AppCare(
    val version: () -> String, val web: () -> String, /** The counters of [Diag]: no addresses, no names. */ val diag: () -> String,
    val check: () -> Unit, val cache: () -> Long, val wipe: () -> Unit, val licences: () -> Unit,
)

// ---------- the data for the support ----------

/** The counters of trouble that are not zero. What merely went well is of no use to the support. */
internal fun diagTroubles(diag: String): String {
    val row = try { JSONObject(diag).optJSONObject("counters") } catch (_: JSONException) { null } ?: return ""
    return row.keys().asSequence().filter { it !in setOf("dlOk", "pushShown", "bundledHit", "bundleMiss", "pushDuplicate", "dlCancel") && row.optInt(it) > 0 }.sorted().joinToString(", ") { "$it ${row.optInt(it)}" }
}
internal fun supportText(facts: List<Pair<String, String>>) = facts.filter { it.second.isNotBlank() }.joinToString("\n") { (name, value) -> "$name: $value" }
/** The question of the person with the data under it, within what the server takes. The words of the person are never cut for the data. */
internal fun withFacts(text: String, facts: String, most: Int = 4_000): String {
    if (facts.isEmpty()) return text
    val room = most - text.length - 4
    return if (room < 40) text else (if (text.isEmpty()) "" else "$text\n\n—\n") + facts.take(room)
}
private fun networkName(context: Context): String {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return ""
    val can = try { manager.getNetworkCapabilities(manager.activeNetwork) } catch (_: RuntimeException) { null } ?: return tr("нет сети", "no network", "желі жоқ")
    return listOfNotNull(
        when { can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"; can.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> tr("мобильная", "mobile", "мобильді"); can.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"; else -> null },
        if (can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) "VPN" else null,
    ).joinToString(" + ").ifEmpty { tr("другая", "other", "басқа") }
}
private fun appFacts(context: Context, care: AppCare, light: Boolean): List<Pair<String, String>> {
    val yes = tr("да", "yes", "иә"); val no = tr("нет", "no", "жоқ")
    val screen = context.resources.configuration
    val metrics = context.resources.displayMetrics
    val diag = care.diag()
    val row = try { JSONObject(diag) } catch (_: JSONException) { JSONObject() }
    val room = try { StatFs(context.filesDir.path).availableBytes } catch (_: IllegalArgumentException) { 0L }
    val start = row.optLong("startMsMedian")
    return listOf(
        tr("Приложение", "App", "Қолданба") to "VVVion Space " + care.version(),
        tr("Телефон", "Phone", "Телефон") to (Build.MANUFACTURER.replaceFirstChar { it.titlecase(Locale.ROOT) } + " " + Build.MODEL),
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "WebView" to care.web(),
        tr("Язык", "Language", "Тіл") to chatLang() + " / " + Locale.getDefault().toLanguageTag(),
        tr("Экран", "Screen", "Экран") to "${screen.screenWidthDp}×${screen.screenHeightDp} dp, ×${"%.2f".format(Locale.ROOT, metrics.density)}, " + tr("шрифт", "font", "қаріп") + " ×${"%.2f".format(Locale.ROOT, screen.fontScale)}, " + if (light) tr("светлая тема", "light theme", "жарық тақырып") else tr("тёмная тема", "dark theme", "қараңғы тақырып"),
        tr("Сеть", "Network", "Желі") to networkName(context),
        tr("Уведомления разрешены", "Notifications allowed", "Хабарландыруға рұқсат") to (if (AppNotifier.canNotify(context)) yes else no),
        tr("Уведомления Google", "Google notifications", "Google хабарландырулары") to (if (GooglePush.works(context)) yes else no),
        tr("Работа в фоне", "Works in the background", "Фондағы жұмыс") to (if (Battery.free(context)) tr("без ограничений", "not limited", "шектеусіз") else tr("ограничена телефоном", "limited by the phone", "телефон шектейді")),
        tr("Свободно на телефоне", "Free space", "Бос орын") to DownloadNotes.size(context, room),
        tr("Память", "Memory", "Жад") to if (row.has("deviceRamMb")) "${row.optInt("availRamMb")} / ${row.optInt("deviceRamMb")} MB" else "",
        tr("Запуск", "Start", "Іске қосылу") to if (start > 0) "$start ms" else "",
        tr("Сбои этой версии", "Failures of this version", "Осы нұсқаның ақаулары") to diagTroubles(diag).ifEmpty { no },
    ).filter { it.second.isNotBlank() }
}

/** "О приложении": the version, the data the support asks for, and the care of the app on this phone. */
@Composable
internal fun ColumnScope.AppScreen(desk: ChatDesk, care: AppCare, /** Null: a guest has no talks with the support. */ onSupport: ((String) -> Unit)?) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val facts = remember(p.light) { appFacts(context, care, p.light) }
    var answer by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val from = SystemClock.elapsedRealtime()
        answer = try { desk.wire.get("/config"); "${SystemClock.elapsedRealtime() - from} ms" } catch (error: WireError) { tr("нет ответа", "no answer", "жауап жоқ") + if (error.status > 0) " (${error.status})" else "" }
    }
    val all = facts + (tr("Ответ сервера", "Server answer", "Сервер жауабы") to answer.ifEmpty { "…" })
    var cache by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { cache = withContext(Dispatchers.IO) { care.cache() } }

    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        BrandFace(84.dp)
        Text("VVVion Space", Modifier.padding(top = 10.dp).semantics { heading() }, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
        Text(tr("Версия ", "Version ", "Нұсқа ") + care.version(), color = p.muted, fontSize = 15.sp, lineHeight = 20.sp)
        IconButton(Icons.Again, tr("Проверить обновления", "Check for updates", "Жаңартуларды тексеру"), Modifier.padding(top = 12.dp), onClick = care.check)
    }
    whatsNew().let { (name, lines) -> if (lines.isNotEmpty()) { Caps(tr("Что нового", "What is new", "Не жаңа")); Card { Fold(name, open = false) { for (line in lines) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(10.dp)) { Glyph(Icons.Check, 16.dp, p.accentText, Modifier.padding(top = 3.dp)); Text(line, Modifier.weight(1f), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp) } } } } }
    Caps(tr("Данные для поддержки", "Data for the support", "Қолдауға арналған деректер"))
    Card {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
            for ((name, value) in all) Row(Modifier.fillMaxWidth().semantics(true) { }, Arrangement.spacedBy(14.dp)) {
                Text(name, Modifier.weight(.9f), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                Text(value, Modifier.weight(1.1f), fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.End)
            }
        }
    }
    Text(tr("Если что-то не работает, пришлите эти данные вместе с вопросом. В них нет паролей, переписки и личных сведений.", "If something does not work, send this data together with your question. It holds no passwords, messages or personal details.", "Бірдеңе істемесе, осы деректерді сұрақпен бірге жіберіңіз. Онда құпиясөз, хат-хабар және жеке мәлімет жоқ."), Modifier.padding(horizontal = 12.dp), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
    if (onSupport != null) IconButton(Lucide.Headset, tr("Отправить в поддержку", "Send to the support", "Қолдауға жіберу"), Modifier.fillMaxWidth()) { onSupport(supportText(all)) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IconButton(Icons.Copy, tr("Скопировать", "Copy", "Көшіру"), Modifier.weight(1f), quiet = true) { copyText(context, supportText(all)) }
        IconButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), Modifier.weight(1f), quiet = true) { ChatFiles.shareText(context, supportText(all)) }
    }
    Caps(tr("На этом телефоне", "On this phone", "Осы телефонда"))
    Card {
        PlateRow(Icons.Trash, tr("Очистить кэш", "Clear the cache", "Кэшті тазалау"), cache?.let { DownloadNotes.size(context, it) } ?: "…", trailing = { }) { scope.launch { cache = withContext(Dispatchers.IO) { care.wipe(); care.cache() }; Buzz.done(context); context.toast(tr("Кэш очищен", "The cache is cleared", "Кэш тазартылды")) } }
        PlateRow(Lucide.Shield, tr("Лицензии Connect", "Licences of Connect", "Connect лицензиялары"), "sing-box, AmneziaWG", onClick = care.licences)
    }
}

// ---------- the service ----------

internal data class AboutPart(val title: String, val lines: List<String>)
internal data class AboutText(val lead: String, val parts: List<AboutPart>, val faq: List<AboutPart>, val legal: List<AboutPart>)
/** Null: a server that does not tell about itself yet. */
internal fun readAbout(row: JSONObject): AboutText? {
    val about = row.optJSONObject("about") ?: return null
    fun parts(key: String) = about.optJSONArray(key).each { AboutPart(it.optString("title"), it.optJSONArray("paragraphs").words()) }.filter { it.title.isNotEmpty() && it.lines.isNotEmpty() }
    return AboutText(about.optString("lead"), parts("blocks"), about.optJSONArray("faq").each { AboutPart(it.optString("q"), listOf(it.optString("a"))) }.filter { it.title.isNotEmpty() }, parts("legal"))
}

/** "О сервисе": the texts of the site itself in the language of the app, kept for the time without a network. */
@Composable
internal fun ColumnScope.AboutScreen(wire: ChatWire) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val lang = chatLang()
    val kept = remember { context.getSharedPreferences("about", Context.MODE_PRIVATE) }
    var text by remember(lang) { mutableStateOf(try { kept.getString(lang, null)?.let { readAbout(JSONObject(it)) } } catch (_: JSONException) { null }) }
    var problem by remember(lang) { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(lang, turn) {
        problem = null
        try {
            val row = wire.get("/config?about=$lang")
            val next = readAbout(row)
            if (next != null) { text = next; kept.edit().putString(lang, JSONObject().put("about", row.optJSONObject("about")).toString()).apply() }
            else if (text == null) problem = tr("Сервер ещё не обновлён", "The server is not updated yet", "Сервер әлі жаңартылмаған")
        } catch (error: WireError) { if (text == null) problem = error.message.orEmpty() }
    }
    val now = text
    if (now == null) {
        if (problem != null) Hint(tr("Не загрузилось", "It did not load", "Жүктелмеді"), problem, action = tr("Повторить", "Try again", "Қайталау")) { turn++ } else Box(Modifier.fillMaxWidth().height(320.dp), Alignment.Center) { Spinner(40.dp) }
        return
    }
    Column(Modifier.fillMaxWidth().plate(p, p.accent, 28.dp).padding(20.dp), Arrangement.spacedBy(12.dp)) {
        BrandFace(60.dp)
        Text(now.lead, fontSize = 17.sp, lineHeight = 25.sp)
    }
    @Composable fun group(name: String, icon: ImageVector, parts: List<AboutPart>) {
        if (parts.isEmpty()) return
        Caps(name)
        Card { for (part in parts) Fold(part.title, icon) { for (line in part.lines) Text(line, Modifier.padding(bottom = 10.dp), color = p.muted, fontSize = 15.sp, lineHeight = 22.sp) } }
    }
    group(tr("Что здесь есть", "What is here", "Мұнда не бар"), Icons.Spark, now.parts)
    group(tr("Частые вопросы", "Questions", "Жиі сұрақтар"), Lucide.Info, now.faq)
    group(tr("Правила и данные", "Terms and data", "Ережелер мен деректер"), Lucide.Shield, now.legal)
}

// ---------- pieces ----------

/** The name of a group of settings, in small capitals. */
@Composable
internal fun Caps(text: String, modifier: Modifier = Modifier) = Text(text.uppercase(Locale(chatLang())), modifier.padding(start = 14.dp, top = 8.dp).semantics { heading() }, color = LocalPalette.current.muted, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = .6.sp, fontWeight = FontWeight.SemiBold)

/** A line that opens to the text under it. */
@Composable
internal fun Fold(title: String, icon: ImageVector? = null, open: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    var shown by remember(title) { mutableStateOf(open) }
    val turn by animateFloatAsState(if (shown) 90f else 0f, Motion.firm(), label = "fold")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (shown) p.soft else androidx.compose.ui.graphics.Color.Transparent)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.Button) { shown = !shown }.semantics { stateDescription = if (shown) tr("Открыто", "Open", "Ашық") else tr("Закрыто", "Closed", "Жабық") }.padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            if (icon != null) Glyph(icon, 19.dp, p.accentText)
            Text(title, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
            Glyph(Lucide.Next, 17.dp, p.faint, Modifier.rotate(turn))
        }
        AnimatedVisibility(shown) { Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 6.dp), content = content) }
    }
}
/** What this very version brought. It travels with the app, so it never tells of another version. */
internal fun whatsNew(): Pair<String, List<String>> = "4.24.0" to listOf(
    tr("Сообщения и записи можно отправить в выбранное время: удерживайте кнопку отправки", "Messages and posts can go at a chosen time: hold the send button", "Хабарлар мен жазбаларды таңдалған уақытта жіберуге болады: жіберу түймесін басып тұрыңыз"),
    tr("Новая панель вложений: вся галерея с редактором, файлы, вубли, геопозиция, статья и контакт", "A new panel of attachments: the whole gallery with an editor, files, vubles, a place, a post and a contact", "Жаңа тіркеме панелі: өңдегіші бар бүкіл галерея, файлдар, вубльдер, орын, мақала және контакт"),
    tr("Уведомления идут только через Google, и ни одно сообщение из чата не теряется", "Notifications come only through Google, and no message of a chat is lost", "Хабарландырулар тек Google арқылы келеді, чаттағы ешбір хабар жоғалмайды"),
    tr("Код не спрашивается, когда вы возвращаетесь со страницы, которую открыло приложение", "The code is not asked for on the way back from a page the app opened", "Қолданба ашқан беттен оралғанда код сұралмайды"),
    tr("Ответы ИИ: таблицы по размеру экрана, формулы и ссылки внутри жирного текста", "AI answers: tables that fit the screen, formulas and links inside bold text", "ЖИ жауаптары: экранға сай кестелер, қалың мәтін ішіндегі формулалар мен сілтемелер"),
    tr("Подарок себе в одно нажатие, маленький плеер больше не пропадает", "A gift for yourself in one tap, the small player does not vanish any more", "Өзіңізге бір басумен сыйлық, шағын ойнатқыш енді жоғалмайды"),
)
