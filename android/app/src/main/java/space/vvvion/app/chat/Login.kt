package space.vvvion.app

import android.content.Context
import android.webkit.CookieManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** The documents a new account accepts. */
internal class Papers(val id: String, val privacy: String, val terms: String)

/** The proof of work the site asks from every sign-in: the number hidden behind a hash, sent back in the same envelope. Null: the task is not ours. */
internal fun solve(task: JSONObject, goOn: () -> Boolean = { true }): String? {
    if (task.optString("algorithm") != "SHA-256") return null
    val salt = task.optString("salt"); val goal = task.optString("challenge")
    val most = task.optInt("maxnumber", task.optInt("maxNumber", 1_000_000)).coerceAtMost(5_000_000)
    if (!Regex("[0-9a-f]{64}").matches(goal)) return null
    val want = ByteArray(32) { goal.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    val hash = MessageDigest.getInstance("SHA-256"); val start = salt.toByteArray()
    for (number in 0..most) {
        if (number and 4095 == 0 && !goOn()) return null
        hash.update(start)
        if (hash.digest(number.toString().toByteArray()).contentEquals(want))
            return okio.ByteString.of(*JSONObject().put("algorithm", "SHA-256").put("challenge", goal).put("number", number).put("salt", salt).put("signature", task.optString("signature")).toString().toByteArray()).base64()
    }
    return null
}
/** What went wrong, in words of the app. */
internal fun loginProblem(status: Int, code: String, message: String): String = when {
    code == "USER_ALREADY_EXISTS" || code == "USER_ALREADY_EXISTS_USE_ANOTHER_EMAIL" || message.contains("already exists", true) -> tr("Такая почта уже есть. Войдите.", "That email already exists. Sign in.", "Мұндай пошта бар. Кіріңіз.")
    code == "INVALID_EMAIL_OR_PASSWORD" || status == 401 -> tr("Неверная почта или пароль.", "Wrong email or password.", "Пошта немесе құпиясөз қате.")
    code == "PASSWORD_TOO_SHORT" -> tr("Пароль не короче 8 символов.", "The password needs at least 8 characters.", "Құпиясөз 8 таңбадан кем болмасын.")
    code == "INVALID_EMAIL" || message.contains("invalid email", true) -> tr("Проверьте адрес почты.", "Check the email address.", "Пошта мекенжайын тексеріңіз.")
    message == "LEGAL_VERSION_REQUIRED" -> tr("Документы обновились. Примите новую редакцию.", "The documents changed. Accept the new version.", "Құжаттар жаңарды. Жаңа нұсқасын қабылдаңыз.")
    message.contains("робот") -> tr("Проверка не прошла. Попробуйте ещё раз.", "The check failed. Try again.", "Тексеру өтпеді. Қайталап көріңіз.")
    Regex("^[А-ЯЁ]").containsMatchIn(message) -> message
    status == 429 -> tr("Слишком много попыток. Подождите немного.", "Too many attempts. Wait a little.", "Әрекет тым көп. Аздап күтіңіз.")
    else -> tr("Не удалось войти. Попробуйте ещё раз.", "Could not sign in. Try again.", "Кіру мүмкін болмады. Қайталап көріңіз.")
}

/** The way in and out of the account. The session is the one of the page: the cookies go to the same store, so the page is signed in too. */
internal class Door(private val wire: ChatWire) {
    private val json = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).followRedirects(false).build()
    var papers: Papers? = null; private set

    suspend fun look() { papers = wire.get("/login").optJSONObject("legal")?.let { Papers(it.optString("id"), it.optString("privacyHtml"), it.optString("termsHtml")) } }
    private suspend fun proof(): String = withContext(Dispatchers.Default) {
        val task = ask(Request.Builder().url(SITE + "/api/captcha").build())
        solve(task) { isActive } ?: throw WireError(400, loginProblem(400, "", "робот"))
    }
    /** Answers of the site itself. Its cookies are kept only when [keep]. */
    private suspend fun ask(request: Request, keep: Boolean = false): JSONObject = withContext(Dispatchers.IO) {
        try {
            http.newCall(request).execute().use { response ->
                val body = try { JSONObject(response.body?.string().orEmpty()) } catch (_: JSONException) { JSONObject() }
                if (!response.isSuccessful) throw WireError(response.code, loginProblem(response.code, body.optString("code"), body.optString("message")))
                if (keep) { val jar = CookieManager.getInstance(); for (line in response.headers("Set-Cookie")) jar.setCookie(SITE, line); jar.flush() }
                body
            }
        } catch (error: WireError) { throw error } catch (_: IOException) { throw WireError(0, tr("Нет связи", "No connection", "Байланыс жоқ")) }
    }
    private fun auth(path: String, body: JSONObject) = Request.Builder().url("$SITE/api/auth/$path").header("Origin", SITE).header("Accept", "application/json").post(body.toString().toRequestBody(json))

    suspend fun enter(email: String, password: String) {
        ask(auth("sign-in/email", body("email" to email, "password" to password)).header("x-captcha", proof()).build(), true)
        if (!wire.signedIn()) throw WireError(500, loginProblem(500, "", ""))
    }
    suspend fun create(name: String, email: String, password: String) {
        val request = auth("sign-up/email", body("name" to name, "email" to email, "password" to password)).header("x-captcha", proof())
        papers?.let { request.header("x-vvvion-legal-version", it.id) }
        ask(request.build(), true)
        if (!wire.signedIn()) throw WireError(500, loginProblem(500, "", ""))
    }
    suspend fun code() { wire.post("/account", body("action" to "mail-code")) }
    suspend fun confirm(code: String) { wire.post("/account", body("action" to "mail-confirm", "code" to code)) }
    suspend fun forgot(email: String) { wire.post("/login", body("action" to "reset-code", "email" to email, "proof" to proof())) }
    suspend fun reset(email: String, code: String, password: String) { wire.post("/login", body("action" to "reset", "email" to email, "code" to code, "password" to password, "proof" to proof())) }
    /** When the page could not do it: the session ends on the server, and its cookies go even without a connection. */
    suspend fun leave() {
        val jar = CookieManager.getInstance()
        try { ask(auth("sign-out", JSONObject()).header("Cookie", jar.getCookie(SITE).orEmpty()).build(), true) } catch (_: WireError) { }
        for (name in listOf("session_token", "session_data", "account_data", "dont_remember")) jar.setCookie(SITE, "__Host-grok-auth.$name=; Path=/; Secure; Max-Age=0")
        jar.flush()
    }
    private companion object { const val SITE = DesktopQrProtocol.ORIGIN }
}

private enum class Way { IN, UP, CODE, FORGOT, RESET }

/** Signing in, a new account and a forgotten password. */
@Composable
internal fun LoginScreen(desk: ChatDesk, menus: Menus, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val door = desk.door
    var way by remember { mutableStateOf(Way.IN) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var agreed by remember { mutableStateOf(false) }
    var papers by remember { mutableStateOf(door.papers) }
    var known by remember { mutableStateOf(door.papers != null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun go(next: Way) { way = next; problem = null; code = ""; if (next != Way.IN) password = "" }
    /** The account is ready; the rest of the app starts anew with it. */
    fun done() { onClose(); menus.act("signed-in", "") }
    fun back() { when (way) { Way.IN -> onClose(); Way.CODE -> done(); Way.RESET -> go(Way.FORGOT); else -> go(Way.IN) } }
    var looking by remember { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    // Without the documents there is nothing to accept: they are asked for again by a tap and as soon as the network is back.
    LaunchedEffect(way == Way.UP, tries, Net.on) { if (way == Way.UP && !known) { looking = true; try { door.look(); papers = door.papers; known = true; problem = null } catch (error: WireError) { problem = error.message } finally { looking = false } } }
    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true; problem = null
        scope.launch { try { work(); Buzz.done(context) } catch (error: WireError) { Buzz.fail(context); problem = error.message; if (error.message == loginProblem(400, "", "LEGAL_VERSION_REQUIRED")) { agreed = false; known = false; try { door.look(); papers = door.papers; known = true } catch (_: WireError) { } } } finally { busy = false } }
    }
    val address = email.trim().lowercase()
    val mailFine = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(address)
    val ready = when (way) {
        Way.IN -> mailFine && password.length >= 8
        Way.UP -> mailFine && password.length >= 8 && name.isNotBlank() && known && (papers == null || agreed)
        Way.CODE -> code.length == 6
        Way.FORGOT -> mailFine
        Way.RESET -> code.length == 6 && password.length >= 8
    }
    /** Why the button does not work yet. It is said when the person taps it, next to the button. */
    fun lack(): String? = when {
        ready -> null
        way == Way.UP && name.isBlank() -> tr("Напишите имя", "Enter your name", "Атыңызды жазыңыз")
        way != Way.CODE && way != Way.RESET && !mailFine -> if (address.isEmpty()) tr("Напишите почту", "Enter your email", "Поштаңызды жазыңыз") else tr("Проверьте почту: нужен вид name@mail.com", "Check the email: it looks like name@mail.com", "Поштаны тексеріңіз: name@mail.com түрінде болуы керек")
        (way == Way.CODE || way == Way.RESET) && code.length < 6 -> tr("Введите шесть цифр кода", "Enter the six digits of the code", "Кодтың алты цифрын енгізіңіз")
        way != Way.CODE && way != Way.FORGOT && password.length < 8 -> tr("В пароле не меньше 8 символов", "The password has at least 8 characters", "Құпиясөзде кемінде 8 таңба болады")
        way == Way.UP && !known -> tr("Сначала загрузите правила", "Load the terms first", "Алдымен ережелерді жүктеңіз")
        else -> tr("Примите правила, чтобы создать аккаунт", "Accept the terms to create the account", "Аккаунт ашу үшін ережелерді қабылдаңыз")
    }
    LaunchedEffect(ready) { if (ready) problem = null }
    val autofill = androidx.compose.ui.platform.LocalAutofillManager.current
    fun submit() = run { when (way) {
        Way.IN -> { door.enter(address, password); autofill?.commit(); context.toast(tr("Вы вошли", "Signed in", "Кірдіңіз")); done() }
        Way.UP -> { door.create(name.trim(), address, password); autofill?.commit(); go(Way.CODE); door.code() }
        Way.CODE -> { door.confirm(code); context.toast(tr("Почта подтверждена", "Email verified", "Пошта расталды")); done() }
        Way.FORGOT -> { door.forgot(address); go(Way.RESET) }
        Way.RESET -> { door.reset(address, code, password); autofill?.commit(); context.toast(tr("Пароль обновлён. Войдите с новым", "Password updated. Sign in with it", "Құпиясөз жаңарды. Жаңасымен кіріңіз")); go(Way.IN) }
    } }
    fun press() { val why = lack(); if (why != null) { Buzz.fail(context); problem = why } else submit() }
    Dialog(::back, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window, p.light) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = p.light; isAppearanceLightNavigationBars = p.light } }
        Column(Modifier.fillMaxSize().background(p.bg).background(Brush.verticalGradient(listOf(p.accent.copy(alpha = .16f), Color.Transparent), 0f, 900f)).tapBuzz(context).safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                IsleButton(if (way == Way.IN) Icons.Close else Icons.Back, if (way == Way.IN) tr("Закрыть", "Close", "Жабу") else tr("Назад", "Back", "Артқа"), ::back)
                IsleButton(Lucide.Cog, tr("Приложение на телефоне", "App on this phone", "Телефондағы қолданба"), { onClose(); menus.app() })
            }
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), Arrangement.spacedBy(14.dp)) {
                androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_stat_logo), null, Modifier.padding(top = 10.dp).size(46.dp), p.accentText)
                Text(when (way) { Way.IN -> tr("Вход в VVVion", "Sign in to VVVion", "VVVion-ға кіру"); Way.UP -> tr("Новый аккаунт", "New account", "Жаңа аккаунт"); Way.CODE -> tr("Проверьте почту", "Check your email", "Поштаны тексеріңіз"); else -> tr("Новый пароль", "New password", "Жаңа құпиясөз") },
                    Modifier.semantics { heading() }, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
                Text(when (way) {
                    Way.IN -> tr("Чаты, друзья, файлы и диалоги с ИИ на всех устройствах.", "Chats, friends, files and AI talks on every device.", "Чаттар, достар, файлдар және ЖИ диалогтары барлық құрылғыда.")
                    Way.UP -> tr("Понадобится почта: на неё придёт код.", "You need an email: a code will come to it.", "Пошта керек: оған код келеді.")
                    Way.CODE -> tr("Код из шести цифр отправлен на ", "A six-digit code was sent to ", "Алты санды код жіберілді: ") + address
                    Way.FORGOT -> tr("Напишите почту аккаунта, пришлём код.", "Enter the email of the account to get a code.", "Аккаунт поштасын жазыңыз, код жібереміз.")
                    Way.RESET -> tr("Код действует 15 минут. Если письма нет, проверьте «Спам».", "The code lasts 15 minutes. Check Spam if there is no email.", "Код 15 минут жарамды. Хат болмаса, «Спамды» қараңыз.")
                }, color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
                if (way == Way.IN || way == Way.UP) Row(Modifier.fillMaxWidth().isle(p, RoundedCornerShape(24.dp)).padding(4.dp)) { for ((next, title) in listOf(Way.IN to tr("Вход", "Sign in", "Кіру"), Way.UP to tr("Регистрация", "Sign up", "Тіркелу"))) {
                    val on = way == next
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(20.dp)).background(if (on) p.accent else Color.Transparent).clickable(role = Role.Tab) { if (!on) go(next) }.semantics { selected = on }, Alignment.Center) { Text(title, color = if (on) p.accentFg else p.muted, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
                } }
                Card {
                    if (way == Way.UP) Line(tr("Имя, его увидят другие", "Name, others will see it", "Атыңыз, оны басқалар көреді"), name, fill = ContentType.PersonFullName) { name = it.take(40) }
                    if (way != Way.CODE && way != Way.RESET) Line(tr("Почта", "Email", "Пошта"), email, "name@mail.com", KeyboardType.Email, fill = if (way == Way.UP) ContentType.NewUsername + ContentType.EmailAddress else ContentType.Username + ContentType.EmailAddress, onDone = if (way == Way.FORGOT) ::press else null) { email = it.trim().take(200) }
                    if (way == Way.CODE || way == Way.RESET) Line(tr("Код из письма", "Code from the email", "Хаттағы код"), code, "000000", KeyboardType.Number, fill = ContentType.SmsOtpCode, onDone = if (way == Way.CODE) ::press else null) { code = it.filter(Char::isDigit).take(6) }
                    if (way != Way.CODE && way != Way.FORGOT) Line(if (way == Way.IN) tr("Пароль", "Password", "Құпиясөз") else tr("Пароль, от 8 символов", "Password, 8 characters or more", "Құпиясөз, 8 таңбадан"), password, kind = KeyboardType.Password, secret = true, fill = if (way == Way.IN) ContentType.Password else ContentType.NewPassword, onDone = ::press) { password = it.take(128) }
                    val copy = papers
                    if (way == Way.UP && copy != null) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).toggleable(agreed, role = Role.Checkbox) { agreed = it; problem = null }.padding(10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(if (agreed) p.accent else Color.Transparent).border(1.5.dp, if (agreed) p.accent else p.muted, RoundedCornerShape(8.dp)), Alignment.Center) { if (agreed) Glyph(Icons.Check, 18.dp, p.accentFg) }
                            Text(tr("Принимаю правила использования и политику конфиденциальности", "I accept the terms of use and the privacy policy", "Пайдалану ережелері мен құпиялылық саясатын қабылдаймын"), Modifier.weight(1f), fontSize = 14.sp, lineHeight = 19.sp)
                        }
                        Row(Modifier.padding(horizontal = 8.dp)) { for ((title, html) in listOf(tr("Правила", "Terms", "Ережелер") to copy.terms, tr("Конфиденциальность", "Privacy", "Құпиялылық") to copy.privacy)) Text(title, Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { scope.launch { Viewer.openText(context, title, listOf("text.html" to "<!doctype html><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>:root{color-scheme:light dark}body{font:16px/1.55 sans-serif;margin:20px;overflow-wrap:anywhere}</style>" + html), "text.html") } }.padding(10.dp), color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                    // The documents did not come: without them the button would stay grey without a word.
                    if (way == Way.UP && !known) { if (looking) Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) { Spinner(24.dp) } else MainButton(tr("Загрузить правила ещё раз", "Load the terms again", "Ережелерді қайта жүктеу"), Modifier.fillMaxWidth().padding(8.dp), quiet = true) { problem = null; tries++ } }
                    AnimatedVisibility(problem != null) { Text(problem.orEmpty(), Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Assertive }, color = p.danger, fontSize = 14.sp, lineHeight = 19.sp) }
                    Box(Modifier.fillMaxWidth().padding(8.dp).heightIn(min = 52.dp).clip(RoundedCornerShape(17.dp)).background(p.accent.copy(alpha = if (ready || busy) 1f else .6f)).clickable(!busy, role = Role.Button) { press() }, Alignment.Center) {
                        if (busy) Spinner(24.dp, p.accentFg) else Text(when (way) { Way.IN -> tr("Войти", "Sign in", "Кіру"); Way.UP -> tr("Создать аккаунт", "Create the account", "Аккаунт ашу"); Way.CODE -> tr("Подтвердить", "Verify", "Растау"); Way.FORGOT -> tr("Прислать код", "Send the code", "Код жіберу"); Way.RESET -> tr("Сохранить пароль", "Save the password", "Құпиясөзді сақтау") }, color = p.accentFg, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                }
                @Composable fun Quiet(text: String, onClick: () -> Unit) = Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(!busy, role = Role.Button, onClick = onClick).padding(13.dp), color = p.muted, fontSize = 15.sp, textAlign = TextAlign.Center)
                when (way) {
                    Way.IN -> Quiet(tr("Забыли пароль?", "Forgot the password?", "Құпиясөзді ұмыттыңыз ба?")) { go(Way.FORGOT) }
                    Way.CODE -> { Quiet(tr("Прислать код ещё раз", "Send the code again", "Кодты қайта жіберу")) { run { door.code() } }; Quiet(tr("Подтвердить позже", "Verify later", "Кейін растау")) { done() } }
                    Way.RESET -> Quiet(tr("Прислать код ещё раз", "Send the code again", "Кодты қайта жіберу")) { run { door.forgot(address) } }
                    else -> { }
                }
                if (way == Way.IN || way == Way.UP) Quiet(tr("Другие способы входа", "Other ways to sign in", "Басқа кіру тәсілдері")) { onClose(); menus.act("web-login", "") }
            }
        }
    }
}
