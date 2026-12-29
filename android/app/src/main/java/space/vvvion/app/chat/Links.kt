package space.vvvion.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.IDN
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.TimeUnit

/** What is odd in an outside address, by the same rules as on the site (link-check.ts). */
internal enum class LinkSign { PLAIN, PUNY, IP, PORT, SHORT, FILE, DEEP, LIKE }
private val SHORT = setOf("bit.ly", "t.co", "goo.gl", "tinyurl.com", "clck.ru", "is.gd", "cutt.ly", "ow.ly", "rb.gy", "vk.cc", "goo.su", "shorturl.at", "u.to")
private val RISKY = Regex("\\.(?:apk|exe|msi|scr|bat|cmd|ps1|vbs|jar|dmg|pkg|iso|js|reg)$", RegexOption.IGNORE_CASE)
/** Names people trust, with the hosts that are really theirs. */
private val KNOWN = mapOf("sberbank" to "(^|\\.)sberbank\\.(ru|com)$", "gosuslugi" to "(^|\\.)gosuslugi\\.ru$", "kaspi" to "(^|\\.)kaspi\\.kz$", "telegram" to "(^|\\.)telegram\\.(org|me|dog)$", "whatsapp" to "(^|\\.)whatsapp\\.(com|net)$",
    "steamcommunity" to "(^|\\.)steamcommunity\\.com$", "paypal" to "(^|\\.)paypal\\.com$", "google" to "(^|\\.)google\\.[a-z.]{2,6}$|(^|\\.)(withgoogle|googleusercontent|googleapis|googleblog)\\.com$", "vvvion" to "(^|\\.)vvvion\\.space$").mapValues { Regex(it.value) }

/** The host as the network sees it: letters of other alphabets become "xn--". Null: this is not an address of the web. */
internal fun linkHost(address: String): String? = try {
    val authority = Regex("^https?://([^/?#]+)", RegexOption.IGNORE_CASE).find(address.trim())?.groupValues?.get(1)
    if (authority == null || '@' in authority) null else IDN.toASCII(authority.replace(Regex(":\\d*$"), "")).lowercase().trimEnd('.').ifEmpty { null }
} catch (_: IllegalArgumentException) { null }
internal fun linkSigns(address: String): Set<LinkSign> {
    val host = linkHost(address)?.removePrefix("www.") ?: return emptySet()
    val rest = address.trim().replace(Regex("^https?://[^/?#]+", RegexOption.IGNORE_CASE), "").substringBefore('?').substringBefore('#')
    val port = Regex("^https?://[^/?#]+:(\\d+)", RegexOption.IGNORE_CASE).find(address.trim())?.groupValues?.get(1)
    val secure = address.trim().startsWith("https:", true)
    return buildSet {
        if (!secure) add(LinkSign.PLAIN)
        if (host.split('.').any { it.startsWith("xn--") }) add(LinkSign.PUNY)
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(host) || host.startsWith("[")) add(LinkSign.IP)
        if (port != null && port != if (secure) "443" else "80") add(LinkSign.PORT)
        if (host in SHORT) add(LinkSign.SHORT)
        if (RISKY.containsMatchIn(rest)) add(LinkSign.FILE)
        if (host.split('.').size > 5) add(LinkSign.DEEP)
        val plain = host.replace("-", "").replace('0', 'o')
        if (KNOWN.any { (name, real) -> name in plain && !real.containsMatchIn(host) }) add(LinkSign.LIKE)
    }
}
private fun said(sign: LinkSign) = when (sign) {
    LinkSign.PLAIN -> tr("Соединение без шифрования: не вводите там пароли и данные карты", "The connection is not encrypted: do not enter passwords or card details there", "Байланыс шифрланбаған: онда құпиясөз бен карта деректерін енгізбеңіз")
    LinkSign.PUNY -> tr("В адресе буквы другого алфавита, похожие на обычные", "The address has letters of another alphabet that look like ordinary ones", "Мекенжайда кәдімгіге ұқсас басқа әліпби әріптері бар")
    LinkSign.IP -> tr("Вместо имени сайта стоят цифры", "There are numbers in place of the site name", "Сайт атауының орнында сандар тұр")
    LinkSign.PORT -> tr("Необычный порт в адресе", "An unusual port in the address", "Мекенжайда әдеттен тыс порт")
    LinkSign.SHORT -> tr("Короткая ссылка: куда она ведёт, заранее не видно", "A short link: where it leads cannot be seen beforehand", "Қысқа сілтеме: қайда апаратыны алдын ала көрінбейді")
    LinkSign.FILE -> tr("Ссылка сразу скачивает программу. Открывайте, только если ждали этот файл", "The link downloads a program at once. Open it only if you expected this file", "Сілтеме бірден бағдарлама жүктейді. Осы файлды күтсеңіз ғана ашыңыз")
    LinkSign.DEEP -> tr("Слишком длинное имя сайта. Смотрите на его последнюю часть", "The site name is too long. Look at its last part", "Сайт атауы тым ұзын. Соңғы бөлігіне қараңыз")
    LinkSign.LIKE -> tr("Имя похоже на известный сайт, но это не он", "The name looks like a well-known site, but it is not that site", "Атауы белгілі сайтқа ұқсайды, бірақ ол емес")
}

/** The sites a person does not want to be asked about again. */
internal object KnownSites {
    private fun prefs(context: Context) = context.getSharedPreferences("links", Context.MODE_PRIVATE)
    fun all(context: Context): Set<String> = prefs(context).getStringSet("known", emptySet()).orEmpty()
    fun add(context: Context, host: String) = prefs(context).edit().putStringSet("known", all(context) + host).apply()
    fun forget(context: Context) = prefs(context).edit().remove("known").apply()
}
private fun ours(host: String) = host == BackendWire.SITE_HOST || host.endsWith("." + BackendWire.SITE_HOST)
/** The inside of "/out?url=…" of the site. */
internal fun outside(address: String?): String? {
    val uri = try { URI(address ?: return null) } catch (_: URISyntaxException) { return null }
    if (uri.host != BackendWire.SITE_HOST || uri.path?.trimEnd('/') != "/out") return null
    val raw = uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("url=") }?.removePrefix("url=") ?: return null
    return try { java.net.URLDecoder.decode(raw, "UTF-8") } catch (_: IllegalArgumentException) { null }?.takeIf { linkHost(it) != null }
}

/** Leads out of the app. A page of the web is shown first: whose it is and what is odd about it. [known]: the app itself chose this address. */
internal fun openAddress(context: Context, address: String, known: Boolean = false) {
    val host = linkHost(address)
    if (known || host == null || ours(host) || host in KnownSites.all(context) && linkSigns(address).isEmpty()) { leave(context, address); return }
    context.startActivity(Intent(context, LinkActivity::class.java).putExtra("address", address).addFlags(if (context is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK))
}
private fun leave(context: Context, address: String) = try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(if (context is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: ActivityNotFoundException) { context.toast(tr("Нет приложения для этой ссылки", "No app opens this link", "Бұл сілтемені ашатын қолданба жоқ")) }
/** For the page of the site, in Java. */
internal object Links {
    @JvmStatic fun fromPage(context: android.app.Activity, address: String?): Boolean { openAddress(context, outside(address) ?: return false); return true }
}

/** Asks the short address itself where it leads, without cookies and without opening anything. */
private suspend fun follow(address: String): String? = runInterruptible(Dispatchers.IO) {
    val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
    var at = address
    try {
        repeat(6) {
            val url = client.newCall(Request.Builder().url(at).head().build()).execute().use { answer -> if (answer.isRedirect) answer.header("Location")?.let { answer.request.url.resolve(it) } else null } ?: return@runInterruptible at
            at = url.toString()
        }
        at
    } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
}

/** The warning over whatever is open: a chat, a document or a page. */
class LinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val first = intent.getStringExtra("address").orEmpty()
        if (linkHost(first) == null) { finish(); return }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val palette = ChatPalette.parse(getSharedPreferences("app", MODE_PRIVATE).getString("chatTokens", null), intent.getBooleanExtra("light", MainActivity.inst?.themeLight ?: false))
        setContentView(ComposeView(this).apply { setContent { ChatTheme(palette, null, null) { Sheet(null, ::finish) { Ask(first) { address -> leave(this@LinkActivity, address); finish() } } } } })
    }
    @Suppress("DEPRECATION")
    override fun finish() { super.finish(); overridePendingTransition(0, 0) }

    @Composable
    private fun Ask(first: String, onOpen: (String) -> Unit) {
        val p = LocalPalette.current
        val scope = rememberCoroutineScope()
        var address by remember { mutableStateOf(first) }
        var asking by remember { mutableStateOf(false) }
        var trust by remember { mutableStateOf(false) }
        val host = linkHost(address).orEmpty()
        val signs = linkSigns(address)
        val tone = if (signs.isEmpty()) p.accentText else p.danger
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Mark(if (signs.isEmpty()) Lucide.Web else Lucide.Info, tone, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(tr("Переход на другой сайт", "Leaving for another site", "Басқа сайтқа өту"), Modifier.semantics { heading() }, color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                    Text(host.removePrefix("www."), fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, maxLines = 3)
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.soft).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(address, Modifier.weight(1f).padding(vertical = 12.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
                RoundButton(Icons.Copy, tr("Скопировать адрес", "Copy the address", "Мекенжайды көшіру"), { copyText(this@LinkActivity, address) })
                RoundButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), { ChatFiles.shareText(this@LinkActivity, address) })
            }
            if (signs.isEmpty()) Text(tr("Ничего подозрительного в адресе нет. VVVion не управляет этим сайтом.", "Nothing looks odd in the address. VVVion does not control this site.", "Мекенжайда күдікті ештеңе жоқ. VVVion бұл сайтты басқармайды."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.danger.copy(alpha = .12f)).padding(14.dp), Arrangement.spacedBy(8.dp)) { for (sign in signs) Text(said(sign), fontSize = 15.sp, lineHeight = 21.sp) }
            if (LinkSign.SHORT in signs) IconButton(Lucide.Find, tr("Узнать, куда ведёт", "See where it leads", "Қайда апаратынын білу"), Modifier.fillMaxWidth(), quiet = true, busy = asking) {
                asking = true
                scope.launch { val end = follow(address); asking = false; if (end == null || end == address) toast(tr("Сайт не сказал, куда ведёт ссылка", "The site did not say where the link leads", "Сайт сілтеменің қайда апаратынын айтпады")) else address = end }
            }
            if (signs.isEmpty()) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Checkbox) { trust = !trust }.semantics(true) { stateDescription = if (trust) tr("Включено", "On", "Қосулы") else tr("Выключено", "Off", "Өшірулі") }.padding(horizontal = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (trust) p.accent else p.soft), Alignment.Center) { if (trust) Glyph(Icons.Check, 16.dp, p.accentFg) }
                Text(tr("Больше не спрашивать про этот сайт", "Do not ask about this site again", "Бұл сайт туралы енді сұрамау"), Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                MainButton(tr("Остаться", "Stay", "Қалу"), Modifier.weight(1f), quiet = true) { finish() }
                MainButton(tr("Открыть", "Open", "Ашу"), Modifier.weight(1f)) { if (trust) KnownSites.add(this@LinkActivity, host); onOpen(address) }
            }
        }
    }
}
