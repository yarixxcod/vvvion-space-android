package space.vvvion.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject

/** The second step of signing in, as the account has it now. */
internal data class Second(val on: Boolean, val app: Boolean, val mail: Boolean, val spare: Int, /** Without a password there is no first step to add to. */ val password: Boolean, val email: String, val trusted: Int) {
    val ways get() = listOfNotNull(if (app) "app" else null, if (mail) "mail" else null, if (spare > 0) "spare" else null)
}
internal fun readSecond(row: JSONObject?): Second? = row?.takeIf { it.has("on") }?.let { Second(it.optBoolean("on"), it.optBoolean("app"), it.optBoolean("mail"), it.optInt("spare"), it.optBoolean("password"), it.optString("email"), it.optInt("trusted")) }
internal fun textList(all: JSONArray?): List<String> = if (all == null) emptyList() else (0 until all.length()).map { all.optString(it) }.filter { it.isNotEmpty() }
internal fun wayName(way: String) = when (way) { "app" -> tr("Приложение", "App", "Қолданба"); "mail" -> tr("Почта", "Email", "Пошта"); else -> tr("Резервный код", "Spare code", "Қосалқы код") }
/** Six digits, or a spare code with its letters. */
internal fun codeTyped(text: String, way: String) = if (way == "spare") text.lowercase().filter { it.isLetterOrDigit() || it == '-' }.take(14) else text.filter(Char::isDigit).take(6)
internal fun codeReady(code: String, way: String) = if (way == "spare") code.count { it.isLetterOrDigit() } == 10 else code.length == 6

@Composable
private fun Qr(address: String) {
    val picture = remember(address) {
        try {
            val dots = QRCodeWriter().encode(address, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
            android.graphics.Bitmap.createBitmap(dots.width, dots.height, android.graphics.Bitmap.Config.ARGB_8888).apply { for (x in 0 until width) for (y in 0 until height) setPixel(x, y, if (dots[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE) }.asImageBitmap()
        } catch (_: WriterException) { null }
    }
    if (picture != null) Image(picture, tr("QR-код для приложения", "QR code for the app", "Қолданбаға арналған QR"), Modifier.size(196.dp).clip(RoundedCornerShape(18.dp)).background(Color.White), filterQuality = FilterQuality.None)
}
@Composable
internal fun WayPick(ways: List<String>, now: String, onPick: (String) -> Unit) { if (ways.size > 1) SlidingTabs(ways.map { it to wayName(it) }, now, Modifier.fillMaxWidth(), onPick) }

/** Turning the second step on and off, its spare codes and the devices that are not asked. */
@Composable
internal fun ColumnScope.SecondStepScreen(store: AccountStore, now: Second) {
    val p = LocalPalette.current
    val context = LocalContext.current
    /** What is being done: "", "app", "mail", "off-app", "off-mail" or "spare". */
    var deed by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var way by remember { mutableStateOf("app") }
    /** The key for an authenticator and its address; an empty pair: the letter has been sent. */
    var asked by remember { mutableStateOf<Pair<String, String>?>(null) }
    var codes by remember { mutableStateOf<List<String>>(emptyList()) }
    fun open(next: String) { deed = next; password = ""; code = ""; asked = null; way = now.ways.firstOrNull() ?: "app" }
    fun act(step: String, vararg pairs: Pair<String, Any?>, done: (JSONObject) -> Unit) = store.act("second", "step" to step, *pairs) { answer -> textList(answer.optJSONArray("codes")).let { if (it.isNotEmpty()) codes = it }; done(answer) }
    @Composable fun Say(text: String) = Text(text, Modifier.padding(horizontal = 12.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)

    if (!now.password) { Hint(tr("Сначала задайте пароль", "Set a password first", "Алдымен құпиясөз орнатыңыз"), tr("Вы входите без пароля. Выйдите и нажмите «Забыли пароль?»: придёт код, и вы придумаете пароль.", "You sign in without a password. Sign out and tap “Forgot the password?” to set one.", "Сіз құпиясөзсіз кіресіз. Шығып, «Құпиясөзді ұмыттыңыз ба?» түймесін басыңыз.")); return }
    if (codes.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().plate(p, p.ok, 26.dp).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Text(tr("Резервные коды", "Spare codes", "Қосалқы кодтар"), fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
            Text(tr("Сохраните их сейчас, больше они не покажутся. Каждый сработает один раз, если телефона нет под рукой.", "Save them now, they will not be shown again. Each works once when the phone is not at hand.", "Қазір сақтаңыз, қайта көрсетілмейді. Әрқайсысы бір рет жарамды."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (pair in codes.chunked(2)) Row(Modifier.fillMaxWidth()) { for (one in pair) Text(one, Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 16.sp) } } }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { IconButton(Icons.Copy, tr("Скопировать", "Copy", "Көшіру"), Modifier.weight(1f)) { copyText(context, codes.joinToString("\n")) }; MainButton(tr("Я сохранил", "I saved them", "Сақтадым"), Modifier.weight(1f), quiet = true) { codes = emptyList() } }
        }
    }
    Column(Modifier.fillMaxWidth().plate(p, if (now.on) p.ok else null, 26.dp).padding(16.dp), Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Mark(Lucide.Shield, if (now.on) p.ok else p.muted, 46.dp); Text(if (now.on) tr("Защита включена", "Protection is on", "Қорғау қосулы") else tr("Защита выключена", "Protection is off", "Қорғау өшірулі"), Modifier.weight(1f), fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold) }
        Text(tr("После пароля понадобится ещё и код. Чужой с вашим паролем не войдёт.", "After the password a code is needed too, so a stolen password is not enough.", "Құпиясөзден кейін код та керек болады."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    }
    Card {
        for ((id, icon, on, title, note) in listOf(
            WayRow("app", Lucide.Device, now.app, tr("Код из приложения", "Code from an app", "Қолданбадағы код"), tr("Google Authenticator, Яндекс Ключ и другие. Работает без сети", "Google Authenticator and others. Works offline", "Google Authenticator және басқалар. Желісіз жұмыс істейді")),
            WayRow("mail", Lucide.Mail, now.mail, tr("Код по почте", "Code by email", "Поштадағы код"), now.email),
        )) SwitchRow(icon, title, note, on) { open(if (on) "off-$id" else id) }
    }
    if (deed.isNotEmpty()) Card {
        val off = deed.startsWith("off-")
        val waiting = asked
        when {
            waiting == null -> Line(tr("Пароль аккаунта", "Account password", "Аккаунт құпиясөзі"), password, kind = KeyboardType.Password, secret = true, fill = ContentType.Password) { password = it.take(256) }
            deed == "app" -> Column(Modifier.fillMaxWidth().padding(10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                IconButton(Lucide.Key, tr("Открыть в приложении-ключе", "Open in the authenticator", "Кілт қолданбасында ашу"), Modifier.fillMaxWidth()) { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(waiting.second)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) { context.toast(tr("На телефоне нет приложения с кодами. Поставьте, например, Google Authenticator", "No authenticator on this phone. Install one, for example Google Authenticator", "Телефонда код қолданбасы жоқ. Мысалы, Google Authenticator орнатыңыз")) } }
                Text(tr("Или отсканируйте с другого телефона", "Or scan it with another phone", "Немесе басқа телефонмен сканерлеңіз"), color = p.muted, fontSize = 14.sp)
                Qr(waiting.second)
                Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { copyText(context, waiting.first) }.padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(Icons.Copy, 17.dp, p.accentText); Text(waiting.first.chunked(4).joinToString(" "), Modifier.weight(1f, false), fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center) }
            }
            else -> Say(tr("Код отправлен на ", "The code was sent to ", "Код жіберілді: ") + now.email)
        }
        if (off) Column(Modifier.padding(horizontal = 8.dp)) { WayPick(now.ways, way) { way = it; code = ""; if (it == "mail") act("mail-send") { context.toast(tr("Код отправлен на почту", "The code is in your email", "Код поштаға жіберілді")) } } }
        val kind = if (off) way else deed
        if (waiting != null || off) Line(when (kind) { "app" -> tr("Код из приложения", "Code from the app", "Қолданбадағы код"); "mail" -> tr("Код из письма", "Code from the email", "Хаттағы код"); else -> tr("Резервный код", "Spare code", "Қосалқы код") }, code, if (kind == "spare") "xxxxx-xxxxx" else "000000", if (kind == "spare") KeyboardType.Ascii else KeyboardType.Number, fill = ContentType.SmsOtpCode) { code = codeTyped(it, kind) }
        val ready = when { off -> password.isNotEmpty() && codeReady(code, way); waiting != null -> code.length == 6; else -> password.isNotEmpty() }
        Box(Modifier.fillMaxWidth().padding(8.dp)) { IconButton(if (off) Icons.Close else Icons.Check, if (off) tr("Выключить", "Turn off", "Өшіру") else if (waiting != null) tr("Включить", "Turn on", "Қосу") else if (deed == "spare") tr("Создать новые коды", "Make new codes", "Жаңа кодтар жасау") else tr("Продолжить", "Continue", "Жалғастыру"), Modifier.fillMaxWidth(), enabled = ready, busy = store.busy.isNotEmpty()) {
            when {
                off -> act("off", "password" to password, "way" to way, "code" to code, "what" to deed.removePrefix("off-")) { context.toast(tr("Выключено", "Turned off", "Өшірілді")); open("") }
                deed == "spare" -> act("spare", "password" to password) { open("") }
                waiting != null -> act("$deed-confirm", "code" to code) { context.toast(tr("Двухэтапная защита включена", "The second step is on", "Екі кезеңді қорғау қосылды")); open("") }
                else -> act("$deed-start", "password" to password) { answer -> password = ""; asked = answer.optString("secret") to answer.optString("address") }
            }
        } }
        MainButton(tr("Отмена", "Cancel", "Бас тарту"), Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp), quiet = true) { open("") }
    }
    if (now.on) Card {
        PlateRow(Lucide.Key, tr("Резервные коды", "Spare codes", "Қосалқы кодтар"), tr("Осталось ${now.spare}. Создать новые", "${now.spare} left. Make new ones", "${now.spare} қалды. Жаңасын жасау")) { open("spare") }
        if (now.trusted > 0) PlateRow(Lucide.Device, tr("Доверенные устройства: ${now.trusted}", "Trusted devices: ${now.trusted}", "Сенімді құрылғылар: ${now.trusted}"), tr("Спрашивать код на всех снова", "Ask every one for a code again", "Барлығынан кодты қайта сұрау")) { act("forget") { context.toast(tr("Код спросим на всех устройствах", "Every device will be asked for a code", "Барлық құрылғыдан код сұралады")) } }
    }
    Say(tr("Код спрашивается при входе по паролю и по письму. При входе по QR с этого телефона и через Google его нет.", "The code is asked when you sign in with a password or by email, not with a QR from this phone or with Google.", "Код құпиясөзбен не хатпен кіргенде сұралады, QR және Google арқылы кіргенде сұралмайды."))
}
private data class WayRow(val id: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val on: Boolean, val title: String, val note: String)
