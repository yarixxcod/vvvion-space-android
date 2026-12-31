package space.vvvion.app

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The fingerprint or the face of the phone itself: the app only hears yes or no. */
internal object Touchid {
    fun ready(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 30 -> context.getSystemService(BiometricManager::class.java)?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        Build.VERSION.SDK_INT == 29 -> @Suppress("DEPRECATION") (context.getSystemService(BiometricManager::class.java)?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS)
        Build.VERSION.SDK_INT == 28 -> context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) && context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        else -> false
    }
    /** The question of the phone. [done] hears true once it knows the person. The way to the code is always on it. */
    fun ask(context: Context, title: String, done: (Boolean) -> Unit): CancellationSignal? {
        if (Build.VERSION.SDK_INT < 28 || !ready(context)) return null
        val stop = CancellationSignal()
        val main = context.mainExecutor
        try {
            BiometricPrompt.Builder(context).setTitle(title).setNegativeButton(tr("Ввести код", "Enter the code", "Кодты енгізу"), main) { _, _ -> done(false) }
                .apply { if (Build.VERSION.SDK_INT >= 29) setConfirmationRequired(false); if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK) }
                .build().authenticate(stop, main, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = done(true)
                    override fun onAuthenticationError(code: Int, words: CharSequence?) = done(false)
                })
        } catch (_: RuntimeException) { return null }
        return stop
    }
}

class LockActivity : ComponentActivity() {
    private var asking: CancellationSignal? = null
    private var asked = false
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val palette = ChatPalette.parse(getSharedPreferences("app", MODE_PRIVATE).getString("chatTokens", null), MainActivity.inst?.themeLight ?: false)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = palette.light; isAppearanceLightNavigationBars = palette.light }
        // Back leaves the app: what is under the code stays closed.
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        setContentView(ComposeView(this).apply { setContent { ChatTheme(palette, null, OfflineWire) {
            LockScreen(AppLock.finger && Touchid.ready(this@LockActivity), ::touch) { open() }
        } } })
    }
    override fun onResume() { super.onResume(); if (!AppLock.locked) { close(); return }; if (AppLock.finger && !asked) { asked = true; touch() } }
    override fun onStop() { super.onStop(); asking?.cancel(); asking = null; asked = false }
    private fun touch() { asking?.cancel(); asking = Touchid.ask(this, tr("Вход в VVVion", "Sign in to VVVion", "VVVion-ға кіру")) { if (it) open() } }
    private fun open() { AppLock.unlock(); close() }
    @Suppress("DEPRECATION")
    private fun close() { finish(); overridePendingTransition(0, R.anim.vv_sink) }
}

/** The keys and the dots above them. [onDone] gets the whole code and answers with a problem, or with null when it is taken. */
@Composable
internal fun PinPad(title: String, note: String, length: Int, modifier: Modifier = Modifier, wait: Long = 0, corner: (@Composable () -> Unit)? = null, onDone: suspend (String) -> String?) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember(title) { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    fun press(digit: Char) {
        if (busy || wait > 0 || code.length >= length) return
        code += digit; problem = ""; Buzz.tick(context)
        if (code.length == length) scope.launch {
            busy = true
            val said = onDone(code)
            busy = false; code = ""
            if (said != null) { problem = said; Buzz.fail(context); for (x in listOf(14f, -12f, 9f, -6f, 0f)) shake.animateTo(x, tween(55)) }
        }
    }
    Column(modifier, Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Text(title, fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(if (wait > 0) tr("Много неверных кодов. Подождите ", "Too many wrong codes. Wait ", "Қате код көп. Күтіңіз: ") + duration(((wait + 999) / 1000).toInt()) else problem.ifEmpty { note }, Modifier.heightIn(min = 40.dp).widthIn(max = 320.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = if (wait > 0 || problem.isNotEmpty()) p.danger else p.muted, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        Row(Modifier.padding(vertical = 12.dp).graphicsLayer { translationX = shake.value.dp.toPx() }.clearAndSetSemantics { contentDescription = tr("Введено цифр: ", "Digits entered: ", "Енгізілген сан: ") + code.length }, Arrangement.spacedBy(16.dp)) {
            repeat(length) { at -> val full = at < code.length
                Box(Modifier.size(16.dp).clip(CircleShape).background(if (full) p.accent else Color.Transparent).border(2.dp, if (full) p.accent else p.faint, CircleShape)) }
        }
        for (line in listOf("123", "456", "789", " 0<")) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { for (key in line) Box(Modifier.size(78.dp).clip(CircleShape).then(
            if (key.isDigit()) Modifier.background(p.elev).border(1.dp, p.hair, CircleShape).clickable(wait <= 0, role = Role.Button) { press(key) }
            else if (key == '<') Modifier.clickable(code.isNotEmpty(), role = Role.Button) { code = code.dropLast(1); Buzz.tick(context) }.semantics { contentDescription = tr("Стереть", "Delete", "Өшіру") } else Modifier), Alignment.Center) {
            when { key.isDigit() -> Text("$key", fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium); key == '<' -> Glyph(Lucide.Erase, 26.dp, if (code.isEmpty()) p.faint else p.fg); else -> corner?.invoke() }
        } }
    }
}

/** The seconds left to wait, as they pass. */
@Composable
internal fun lockPause(): Long { val left by produceState(AppLock.waiting()) { while (true) { value = AppLock.waiting(); delay(if (value > 0) 250 else 700) } }; return left }
internal suspend fun lockCheck(code: String, good: () -> Unit): String? = when (withContext(Dispatchers.Default) { AppLock.check(code) }) {
    true -> { good(); null }
    false -> tr("Код не подошёл", "The code is wrong", "Код сәйкес келмеді")
    null -> tr("Телефон не смог проверить код. Перезагрузите его и попробуйте ещё раз.", "The phone could not check the code. Restart it and try again.", "Телефон кодты тексере алмады. Қайта қосып көріңіз.")
}

@Composable
internal fun LockScreen(finger: Boolean, onFinger: () -> Unit, onOpen: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wait = lockPause()
    var lost by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding(), Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            BrandFace(72.dp)
            PinPad(tr("Введите код", "Enter the code", "Кодты енгізіңіз"), tr("VVVion закрыт кодом", "VVVion is closed with a code", "VVVion кодпен жабылған"), AppLock.length, wait = wait, corner = if (finger) ({
                Box(Modifier.size(78.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onFinger).semantics { contentDescription = tr("Отпечаток или лицо", "Fingerprint or face", "Саусақ ізі немесе бет") }, Alignment.Center) { Glyph(Lucide.Finger, 34.dp, p.accentText) }
            }) else null) { lockCheck(it, onOpen) }
            MainButton(tr("Забыли код?", "Forgot the code?", "Кодты ұмыттыңыз ба?"), quiet = true) { lost = true; sure = false }
        }
    }
    if (lost) Sheet(tr("Забыли код?", "Forgot the code?", "Кодты ұмыттыңыз ба?"), { lost = false }) {
        Text(tr("Код нигде не хранится, поэтому узнать его нельзя. Можно выйти из аккаунта: приложение на этом телефоне станет как новое, и вы войдёте заново. Чаты, файлы и вубли в аккаунте останутся. Файлы, скачанные внутри приложения, сотрутся.",
            "The code is kept nowhere, so nobody can tell it. You can sign out: the app on this phone becomes as new, and you sign in again. The chats, files and vubles of the account stay. Files downloaded inside the app are erased.",
            "Код еш жерде сақталмайды, сондықтан оны білу мүмкін емес. Аккаунттан шығуға болады: бұл телефондағы қолданба жаңадай болады, қайта кіресіз. Аккаунттағы чаттар, файлдар мен вубль қалады. Қолданба ішінде жүктелген файлдар өшеді."), lineHeight = 23.sp)
        MainButton(if (sure) tr("Точно выйти и стереть", "Really sign out and erase", "Шынымен шығу және өшіру") else tr("Выйти из аккаунта", "Sign out", "Аккаунттан шығу"), Modifier.padding(top = 16.dp).fillMaxWidth()) {
            // Android itself erases everything of the app and stops it: nothing is left for the one who only wanted to pass the code.
            if (!sure) sure = true else context.getSystemService(ActivityManager::class.java)?.clearApplicationUserData()
        }
        MainButton(tr("Вспомню", "I will remember", "Есіме түсіремін"), Modifier.padding(top = 8.dp).fillMaxWidth(), quiet = true) { lost = false }
    }
}

// ---------- "Защита входа" ----------

private fun afterWord(minutes: Int) = when (minutes) { 0 -> tr("Сразу", "At once", "Бірден"); else -> "$minutes " + tr("мин", "min", "мин") }

/** The page of the settings: the code, the fingerprint, when to ask and what notices say. */
@Composable
internal fun ColumnScope.LockSettings() {
    val p = LocalPalette.current
    val context = LocalContext.current
    val has = remember { Touchid.ready(context) }
    /** "" none, "new" a new code, "change" the old one first, "off" turning it off, "finger" the offer after the first code. */
    var step by remember { mutableStateOf("") }
    var finger by remember { mutableStateOf(AppLock.finger) }
    var quiet by remember { mutableStateOf(AppLock.quiet) }
    var after by remember { mutableIntStateOf(AppLock.after) }
    var strict by remember { mutableStateOf(AppLock.strict) }
    fun fingerOn(done: () -> Unit = { }) { if (Touchid.ask(context, tr("Подтвердите, что это вы", "Confirm that it is you", "Бұл сіз екеніңізді растаңыз")) { if (it) { AppLock.finger = true; finger = true }; done() } == null) done() }
    Column(Modifier.fillMaxWidth().plate(p, p.accent, 28.dp).padding(20.dp), Arrangement.spacedBy(10.dp)) {
        Mark(Lucide.Lock, p.accentText, 54.dp)
        Text(if (AppLock.on) tr("Вход закрыт кодом", "The entrance is closed with a code", "Кіру кодпен жабылған") else tr("Закройте VVVion кодом", "Close VVVion with a code", "VVVion-ды кодпен жабыңыз"), fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
        Text(tr("Чаты, файлы и кошелёк откроются только по коду, отпечатку или лицу. Музыка, Connect и звонки работают и под замком. Код хранится только в этом телефоне в защищённом виде.", "Chats, files and the wallet open only with the code, a fingerprint or a face. Music, Connect and calls go on behind the lock. The code is kept only in this phone, protected.", "Чаттар, файлдар мен әмиян тек код, саусақ ізі немесе бет арқылы ашылады. Музыка, Connect және қоңыраулар құлып астында да жұмыс істейді. Код тек осы телефонда қорғалған түрде сақталады."), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        if (!AppLock.on) MainButton(tr("Придумать код", "Make up a code", "Код ойлап табу"), Modifier.padding(top = 4.dp).fillMaxWidth()) { step = "new" }
    }
    if (AppLock.on) {
        Caps(tr("Спрашивать код", "Ask for the code", "Кодты сұрау"))
        SlidingTabs(listOf(0, 1, 5, 30).map { "$it" to afterWord(it) }, "$after", Modifier.fillMaxWidth()) { after = it.toInt(); AppLock.after = after }
        Text(if (after == 0) tr("Каждый раз, когда вы вернулись в приложение", "Every time you come back to the app", "Қолданбаға қайтқан сайын") else tr("Если приложение было свёрнуто дольше. После закрытия код нужен всегда.", "If the app was in the background for longer. After closing it the code is always asked.", "Қолданба бұдан ұзақ жиналып тұрса. Жабылғаннан кейін код әрқашан сұралады."), Modifier.padding(horizontal = 14.dp), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        Card {
            if (has) SwitchRow(Lucide.Finger, tr("Отпечаток или лицо", "Fingerprint or face", "Саусақ ізі немесе бет"), tr("То, чем открывается телефон", "Whatever opens the phone", "Телефонды ашатын тәсіл"), finger) { if (it) fingerOn() else { AppLock.finger = false; finger = false } }
            SwitchRow(Icons.Bell, tr("Прятать текст уведомлений", "Hide the text of notices", "Хабарландыру мәтінін жасыру"), tr("В шторке будет только «Новое сообщение»", "Only “New message” in the shade", "Тек «Жаңа хабарлама» көрінеді"), quiet) { quiet = it; AppLock.quiet = it }
            SwitchRow(Lucide.Lock, tr("Строго прятать экран", "Hide the screen strictly", "Экранды қатаң жасыру"), tr("В списке приложений экран не виден никогда. На части телефонов вместе с этим запрещаются скриншоты.", "The screen is never seen in the list of apps. Some phones refuse screenshots with it.", "Қолданбалар тізімінде экран ешқашан көрінбейді. Кей телефонда скриншотқа да тыйым салынады."), strict) { strict = it; AppLock.strict = it; AppLock.again(MainActivity.inst) }
        }
        Card {
            ActionRow(Icons.Edit, tr("Сменить код", "Change the code", "Кодты ауыстыру")) { step = "change" }
            ActionRow(Icons.Close, tr("Выключить защиту", "Turn the lock off", "Қорғауды өшіру"), true) { step = "off" }
        }
    }
    when (step) {
        "finger" -> Sheet(tr("Входить по отпечатку или лицу?", "Enter by a fingerprint or a face?", "Саусақ ізімен немесе бетпен кіру керек пе?"), { step = "" }) {
            Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Mark(Lucide.Finger, p.accentText, 54.dp); Text(tr("Это быстрее, чем набирать код. Код останется запасным способом.", "It is quicker than the code. The code stays as a spare way.", "Бұл код тергеннен жылдам. Код қосалқы тәсіл болып қалады."), Modifier.weight(1f), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp) }
            MainButton(tr("Включить", "Turn on", "Қосу"), Modifier.fillMaxWidth()) { fingerOn { step = "" } }
            MainButton(tr("Не сейчас", "Not now", "Қазір емес"), Modifier.padding(top = 8.dp).fillMaxWidth(), quiet = true) { step = "" }
        }
        "new", "change", "off" -> CodeSheet(step, { step = "" }) { made -> val first = step == "new"; step = if (made && first && has && !AppLock.finger) "finger" else ""; if (made) context.toast(if (first) tr("Защита включена", "The lock is on", "Қорғау қосылды") else tr("Код изменён", "The code is changed", "Код ауыстырылды")); finger = AppLock.finger; quiet = AppLock.quiet; after = AppLock.after }
    }
}
/** The old code first, then the new one twice. */
@Composable
private fun CodeSheet(why: String, onClose: () -> Unit, /** False: the lock was turned off. */ onDone: (Boolean) -> Unit) {
    var known by remember { mutableStateOf(why == "new") }
    var long by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf("") }
    val length = if (!known) AppLock.length else if (long) 6 else 4
    Sheet(null, onClose) { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        if (!known) PinPad(tr("Текущий код", "The current code", "Ағымдағы код"), if (why == "off") tr("После него защита выключится", "The lock turns off after it", "Содан кейін қорғау өшеді") else tr("Затем придумайте новый", "Then make up a new one", "Содан кейін жаңасын ойлаңыз"), length, wait = lockPause()) { code -> lockCheck(code) { if (why == "off") { AppLock.off(); onDone(false) } else known = true } }
        else if (first.isEmpty()) {
            PinPad(tr("Новый код", "A new code", "Жаңа код"), tr("Не берите дату рождения и простые ряды вроде 1234", "Not a birthday and not a simple row like 1234", "Туған күн мен 1234 сияқты қатарды алмаңыз"), length) { code -> if (easyCode(code)) tr("Этот код угадают первым. Придумайте сложнее", "This one is guessed first. Make up a harder one", "Бұл кодты бірінші табады. Күрделірек ойлаңыз") else { first = code; null } }
            MainButton(if (long) tr("Код из 4 цифр", "A code of 4 digits", "4 саннан тұратын код") else tr("Код из 6 цифр", "A code of 6 digits", "6 саннан тұратын код"), quiet = true) { long = !long }
        } else PinPad(tr("Повторите код", "Repeat the code", "Кодты қайталаңыз"), "", length) { code ->
            if (code != first) { first = ""; tr("Коды не совпали. Начните сначала", "The codes differ. Start again", "Кодтар сәйкес емес. Басынан бастаңыз") }
            else if (withContext(Dispatchers.Default) { AppLock.put(code) }) { AppLock.said(); onDone(true); null }
            else tr("Этот телефон не смог сохранить код", "This phone could not keep the code", "Бұл телефон кодты сақтай алмады")
        }
    } }
}
/** One digit all over, or a row up or down. */
internal fun easyCode(code: String): Boolean = code.toSet().size == 1 || code.zipWithNext { a, b -> b - a }.toSet().let { it.size == 1 && it.first() in setOf(1, -1) }
