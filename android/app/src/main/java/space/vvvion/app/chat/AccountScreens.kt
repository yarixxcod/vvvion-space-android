package space.vvvion.app

import android.content.Intent
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** The theme the page has now: "system", "light" or "dark", and the palette. */
internal data class PageLook(val mode: String, val paper: String)
private val PAPERS = listOf(
    Triple("plain", 0xFF0C0C0E to 0xFFC4B5E8, 0xFFF4F2EE to 0xFF534477), Triple("warm", 0xFF12100D to 0xFFE9C48F, 0xFFF7F0E4 to 0xFF7A4B12), Triple("edge", 0xFF0D0F12 to 0xFFB4C9E0, 0xFFF1F4F7 to 0xFF35506E),
    Triple("mesh", 0xFF0E0F12 to 0xFFC6CCDC, 0xFFF1F2F4 to 0xFF474E62), Triple("cosmos", 0xFF0C0D20 to 0xFFB9A9FF, 0xFFF2F0FA to 0xFF5236A6), Triple("aurora", 0xFF071A22 to 0xFF7FDCC4, 0xFFEEF7F5 to 0xFF0D6654),
    Triple("ocean", 0xFF061726 to 0xFF8CCBF2, 0xFFEFF6FA to 0xFF0F5A86), Triple("dusk", 0xFF1E1729 to 0xFFF3A9C0, 0xFFFAF1F4 to 0xFF953258), Triple("graphite", 0xFF121216 to 0xFFD3D0DE, 0xFFF2F3F6 to 0xFF3B3B46),
)
private fun paperName(id: String) = when (id) {
    "warm" -> tr("Тепло", "Warm", "Жылы"); "edge" -> tr("Кромка", "Edge", "Жиек"); "mesh" -> tr("Туман", "Mist", "Тұман"); "cosmos" -> tr("Космос", "Cosmos", "Ғарыш"); "aurora" -> tr("Аврора", "Aurora", "Шұғыла")
    "ocean" -> tr("Океан", "Ocean", "Мұхит"); "dusk" -> tr("Закат", "Sunset", "Күн батуы"); "graphite" -> tr("Графит", "Graphite", "Графит"); else -> tr("Ровный", "Plain", "Біркелкі")
}

/** These need no account: a guest has them too. */
private val FREE = setOf("settings", "look", "app", "about", "lock")

/** The profile, its editing and the settings: one window with its own steps back, over the chats and over any page. */
@Composable
internal fun AccountScreens(desk: ChatDesk, menus: Menus, first: String, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val store = desk.account
    var path by remember { mutableStateOf(if (first == "push") listOf("settings", "push") else listOf(first)) }
    val draft = remember(store.account?.id) { store.account?.let(::ProfileDraft) }
    var unsaved by remember { mutableStateOf(false) }
    fun go(next: String) { path = path + next }
    fun leaveStep() { if (path.size > 1) path = path.dropLast(1) else onClose() }
    fun back() { val now = store.account; if (path.last() == "edit" && draft != null && now != null && draft.steps(now).isNotEmpty()) unsaved = true else leaveStep() }
    fun save() {
        val now = store.account ?: return
        val steps = draft?.steps(now).orEmpty()
        val wrong = draft?.wrong()
        when { wrong != null -> { Buzz.fail(context); context.toast(wrong) }; steps.isEmpty() -> leaveStep(); else -> store.save(steps, tr("Профиль сохранён", "The profile is saved", "Профиль сақталды")) { leaveStep() } }
    }
    LaunchedEffect(Unit) { if (!desk.ai.guest) store.refresh() }
    // An older server has no such answers: its own page does.
    LaunchedEffect(store.missing, path) { if (store.missing && path.last() !in FREE) { onClose(); menus.page("account") } }
    fun leave(run: () -> Unit) { onClose(); run() }
    Dialog(::back, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window, p.light) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = p.light; isAppearanceLightNavigationBars = p.light } }
        DisposableEffect(window) { LookChange.stand(window); onDispose { LookChange.stand(null) } }
        Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull()?.let { if (it.pressed && !it.previousPressed) LookChange.touched(it.position.x, it.position.y) } } }.background(p.bg).tapBuzz(context).safeDrawingPadding().imePadding()) {
            Stages(Stage(path.last(), path.size - 1)) { stage ->
                Box(Modifier.fillMaxSize().background(p.bg).then(if (stage.key == "me") Modifier.drawBehind { drawRect(Brush.radialGradient(listOf(p.accent.copy(alpha = if (p.light) .26f else .22f), Color.Transparent), Offset(size.width / 2, size.height * .12f), size.width.coerceAtMost(900f) * .85f)) } else Modifier), Alignment.TopCenter) { Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        IsleButton(if (path.size > 1 && stage.key != "edit") Icons.Back else Icons.Close, if (path.size > 1) tr("Назад", "Back", "Артқа") else tr("Закрыть", "Close", "Жабу"), ::back)
                        Text(when (stage.key) {
                            "me" -> ""; "edit" -> tr("Редактирование", "Edit profile", "Профильді өңдеу"); "settings" -> tr("Настройки", "Settings", "Баптаулар"); "push" -> tr("Уведомления", "Notifications", "Хабарландырулар"); "lock" -> tr("Защита входа", "App lock", "Кіруді қорғау"); "look" -> tr("Оформление", "Appearance", "Көрініс"); "app" -> tr("О приложении", "About the app", "Қолданба туралы"); "about" -> tr("О сервисе", "About the service", "Қызмет туралы"); "mail" -> tr("Почта", "Email", "Пошта")
                            "password" -> tr("Пароль", "Password", "Құпиясөз"); "second" -> tr("Двухэтапная защита", "Second step", "Екі кезеңді қорғау"); "away" -> tr("Если я не захожу", "If I am away", "Кірмесем"); "devices" -> tr("Входы", "Sessions", "Сеанстар"); "awards" -> tr("Достижения", "Achievements", "Жетістіктер"); "gifts" -> tr("Мои подарки", "My gifts", "Сыйлықтарым"); "telegram" -> "Telegram"; else -> tr("Удаление аккаунта", "Delete account", "Аккаунтты жою")
                        }, Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (stage.key == "me") IsleButton(Lucide.Cog, tr("Настройки", "Settings", "Баптаулар"), { go("settings") })
                        if (stage.key == "edit" && store.account != null) Box(Modifier.heightIn(min = 46.dp).clip(CircleShape).background(p.accent).clickable(store.busy.isEmpty(), role = Role.Button) { save() }.padding(horizontal = 22.dp), Alignment.Center) { if (store.busy == "save") Spinner(22.dp, p.accentFg) else Text(tr("Готово", "Done", "Дайын"), color = p.accentFg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                    }
                    val now = store.account
                    Column(Modifier.weight(1f).fillMaxWidth().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 28.dp), Arrangement.spacedBy(14.dp)) {
                        if (now == null && stage.key !in FREE) {
                            if (store.problem != null) Hint(tr("Профиль не загрузился", "The profile did not load", "Профиль жүктелмеді"), store.problem, action = tr("Повторить", "Try again", "Қайталау")) { store.refresh() }
                            else Box(Modifier.fillMaxWidth().height(320.dp), Alignment.Center) { Spinner(40.dp) }
                        } else when (stage.key) {
                            "me" -> Me(now!!, ::go) { leave { desk.giftTo = ""; desk.over("gift", "me") } }
                            "edit" -> draft?.let { Edit(store, now!!, it, ::go) { leave { menus.go("shop") } } }
                            "settings" -> Settings(desk, now, menus, ::go, ::leave)
                            "push" -> Push(store, now!!) { leave { desk.over("sounds", "push") } }
                            "look" -> Look(desk, menus)
                            "lock" -> LockSettings()
                            "app" -> menus.care?.let { care -> AppScreen(desk, care, if (desk.ai.guest) null else { facts -> leave { desk.agentTalk.facts = facts; menus.support() } }) }
                            "about" -> AboutScreen(desk.wire)
                            "mail" -> Mail(store, now!!)
                            "password" -> Password(store, now!!) { go("mail") }
                            "second" -> now!!.second?.let { SecondStepScreen(store, it) }
                            "devices" -> Devices(store, now!!)
                            "away" -> now!!.away?.let { AwayScreen(store, it) }
                            "awards" -> Awards(now!!)
                            "gifts" -> Gifts(store, now!!)
                            "telegram" -> Telegram(store, now!!)
                            else -> Farewell(store)
                        }
                    }
                }
                }
            }
        }
        if (unsaved) Sheet(tr("Сохранить изменения?", "Save the changes?", "Өзгерістерді сақтау керек пе?"), { unsaved = false }) {
            MainButton(tr("Сохранить", "Save", "Сақтау"), Modifier.fillMaxWidth()) { unsaved = false; save() }
            Spacer(Modifier.height(8.dp))
            MainButton(tr("Выйти без сохранения", "Leave without saving", "Сақтамай шығу"), Modifier.fillMaxWidth(), quiet = true) { unsaved = false; store.account?.let { draft?.reset(it) }; leaveStep() }
        }
    }
}

// ---------- pieces ----------

@Composable
internal fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(24.dp)).padding(6.dp), content = content)
}
@Composable
private fun Entry(icon: ImageVector, title: String, note: String = "", tint: Color? = null, danger: Boolean = false, trailing: (@Composable () -> Unit)? = null, role: Role = Role.Button, onClick: (() -> Unit)?) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(18.dp)).then(if (onClick != null) Modifier.clickable(role = role, onClick = onClick) else Modifier).padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        val color = if (danger) p.danger else tint ?: p.accentText
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(LocalPalette.current.haze(color)), Alignment.Center) { Glyph(icon, 20.dp, color) }
        Column(Modifier.weight(1f)) { Text(title, color = if (danger) p.danger else p.fg, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 21.sp); if (note.isNotEmpty()) Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        if (trailing != null) trailing() else if (onClick != null) Glyph(Lucide.Next, 17.dp, p.faint)
    }
}
@Composable
internal fun Toggle(on: Boolean) {
    val p = LocalPalette.current
    val at by animateDpAsState(if (on) 22.dp else 3.dp, Motion.lively(), label = "knob")
    Box(Modifier.size(50.dp, 31.dp).clip(CircleShape).background(if (on) p.accent else p.line)) { Box(Modifier.offset(x = at, y = 3.dp).size(25.dp).clip(CircleShape).background(if (on) p.accentFg else p.fg)) }
}
@Composable
internal fun SwitchRow(icon: ImageVector, title: String, note: String, on: Boolean, onChange: (Boolean) -> Unit) = SwitchEntry(icon, title, note, on, onChange)
@Composable
private fun SwitchEntry(icon: ImageVector, title: String, note: String, on: Boolean, onChange: (Boolean) -> Unit) = Box(Modifier.semantics(true) { stateDescription = if (on) tr("Включено", "On", "Қосулы") else tr("Выключено", "Off", "Өшірулі") }) { Entry(icon, title, note, trailing = { Toggle(on) }, role = Role.Switch) { onChange(!on) } }
@Composable
private fun Note(text: String) = Text(text, Modifier.padding(horizontal = 12.dp), color = LocalPalette.current.muted, fontSize = 14.sp, lineHeight = 19.sp)

/** A field with its name above, as big as a finger. */
@Composable
internal fun Line(name: String, value: String, hint: String = "", kind: KeyboardType = KeyboardType.Text, secret: Boolean = false, prefix: String = "",
    /** What a password manager may put here. */ fill: ContentType? = null, /** The key at the corner of the keyboard: the next field, or [onDone]. */ onDone: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    var seen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
        Text(name, Modifier.padding(start = 4.dp, bottom = 6.dp), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(p.well).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(start = 15.dp, end = if (secret) 2.dp else 15.dp), verticalAlignment = Alignment.CenterVertically) {
            if (prefix.isNotEmpty()) Text(prefix, color = p.faint, fontSize = 17.sp)
            BasicTextField(value, onChange, Modifier.weight(1f).semantics { contentDescription = name; if (fill != null) contentType = fill }, textStyle = TextStyle(color = p.fg, fontSize = 17.sp, lineHeight = 23.sp), cursorBrush = SolidColor(p.accent), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = kind, autoCorrectEnabled = kind == KeyboardType.Text && !secret, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next), keyboardActions = KeyboardActions(onDone = { if (onDone != null) onDone() else defaultKeyboardAction(ImeAction.Done) }), visualTransformation = if (secret && !seen) PasswordVisualTransformation() else VisualTransformation.None,
                decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (value.isEmpty() && hint.isNotEmpty()) Text(hint, color = p.faint, fontSize = 17.sp, maxLines = 1); inner() } })
            if (secret) RoundButton(if (seen) Icons.Hide else Icons.Eye, if (seen) tr("Скрыть пароль", "Hide the password", "Құпиясөзді жасыру") else tr("Показать пароль", "Show the password", "Құпиясөзді көрсету"), { seen = !seen })
        }
    }
}
@Composable
private fun Save(store: AccountStore, name: String, text: String, enabled: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().padding(8.dp).heightIn(min = 50.dp).clip(RoundedCornerShape(17.dp)).background((if (danger) p.danger else p.accent).copy(alpha = if (enabled) 1f else .35f)).clickable(enabled && store.busy.isEmpty(), role = Role.Button, onClick = onClick), Alignment.Center) {
        if (store.busy == name) Spinner(22.dp, if (danger) p.onDanger else p.accentFg) else Text(text, color = if (danger) p.onDanger else p.accentFg, fontWeight = FontWeight.SemiBold)
    }
}

/** The face with everything that belongs to it: the rings of Premium and of the administrator, the gem and the tick. */
@Composable
private fun Portrait(account: Account, size: Dp, busy: Boolean = false, /** Off where something else stands in the place of the tick. */ check: Boolean = true) {
    val p = LocalPalette.current
    Box(Modifier.size(size + 16.dp), Alignment.Center) {
        if (account.premium || account.admin) Box(Modifier.size(size + 14.dp).border(3.dp, if (account.premium) Violet else Gold, CircleShape))
        if (account.admin) Box(Modifier.size(size + 7.dp).border(3.dp, Brush.linearGradient(listOf(Color(0xFFFFE9A8), Gold)), CircleShape))
        Face(account.name, account.image, size)
        if (busy) Box(Modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Spinner(34.dp, Color.White) }
        Box(Modifier.size(size + 6.dp)) { FaceBadges(account.admin, account.premium, size, check = check) }
    }
}
/** A thin line between the rows of one card. */
@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(LocalPalette.current.hair))
private fun date(at: Long) = if (at <= 0) "" else java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, Locale(chatLang())).format(java.util.Date(at))

// ---------- the profile ----------

@Composable
private fun ColumnScope.Me(account: Account, go: (String) -> Unit, onGift: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Portrait(account, 128.dp)
        Text(account.name, Modifier.padding(top = 12.dp), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (account.handle.isNotEmpty()) Text("@" + account.handle, color = p.muted, fontSize = 16.sp)
        val cool = if (p.light) Color(0xFF4A5FA8) else Color(0xFFA9B8F5)
        val warm = if (p.light) Color(0xFF8A6200) else Color(0xFFE9C46A)
        val marks = listOfNotNull(if (account.admin) Triple(Lucide.Shield, tr("Администратор", "Administrator", "Әкімші"), cool) else null, if (account.premium) Triple(Icons.Spark, "Premium", warm) else null, careTitle(account.care)?.let { Triple(Lucide.Heart, it, p.accentText) })
        if (marks.isNotEmpty()) FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp)) { for ((icon, name, ink) in marks) Row(Modifier.clip(CircleShape).background(ink.copy(alpha = .1f)).border(1.dp, ink.copy(alpha = .55f), CircleShape).padding(horizontal = 13.dp, vertical = 7.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Glyph(icon, 16.dp, ink); Text(name, color = ink, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium) } }
    }
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
        IconButton(Icons.Edit, tr("Редактировать", "Edit", "Өңдеу"), Modifier.weight(1f), round = 26.dp) { go("edit") }
        IconButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), Modifier.weight(1f), quiet = true, round = 26.dp) { ChatFiles.shareText(context, shareLine(account.name, account.handle)) }
    }
    val rows = listOfNotNull(
        listOf(account.city, account.country).filter { it.isNotEmpty() }.joinToString(", ").takeIf { it.isNotEmpty() }?.let { Triple(Lucide.Pin, it, "") },
        birthLong(account.birth).takeIf { it.isNotEmpty() }?.let { Triple(Lucide.Days, it, tr("День рождения", "Birthday", "Туған күні")) },
        if (account.joined > 0) Triple(Lucide.Person, tr("В VVVion с ", "In VVVion since ", "VVVion-да: ") + date(account.joined), "") else null,
    )
    if (rows.isNotEmpty()) Card { rows.forEachIndexed { at, (icon, title, note) ->
        if (at > 0) Rule()
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Glyph(icon, 23.dp, p.accentText)
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 21.sp); if (note.isNotEmpty()) Text(note, color = p.muted, fontSize = 14.sp, lineHeight = 18.sp) }
        }
    } }
    val gifts = account.gifts
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Подарки", "Gifts", "Сыйлықтар"), Modifier.padding(start = 4.dp).semantics { heading() }, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
        Text("${gifts.sumOf { it.count }}", Modifier.padding(start = 10.dp).weight(1f), color = p.muted, fontSize = 18.sp, lineHeight = 24.sp)
        if (gifts.isNotEmpty()) Row(Modifier.clip(CircleShape).clickable(role = Role.Button) { go("gifts") }.heightIn(min = 44.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Text(tr("Все", "All", "Бәрі"), color = p.accentText, fontSize = 16.sp); Glyph(Lucide.Next, 15.dp, p.accentText) }
    }
    val tile = RoundedCornerShape(22.dp)
    // Three places stand side by side; more gifts than that are looked through by a swipe.
    if (gifts.size > 3) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { for (gift in gifts) GiftTile(gift, Modifier.width(118.dp)) { go("gifts") } }
    else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
        for (gift in gifts) GiftTile(gift, Modifier.weight(1f)) { go("gifts") }
        for (at in gifts.size until 3) Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 118.dp).clip(tile).background(p.elev.copy(alpha = .5f)).drawBehind { drawRoundRect(p.muted.copy(alpha = .55f), cornerRadius = CornerRadius(22.dp.toPx()), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 7.dp.toPx())))) }.clickable(role = Role.Button, onClickLabel = tr("Подарить", "Send a gift", "Сыйлау"), onClick = onGift).padding(6.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Glyph(Icons.Plus, 24.dp, p.muted)
            if (at == gifts.size) Text(tr("Подарить", "Send", "Сыйлау"), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1)
        }
    }
    if (account.awards.isNotEmpty()) {
        val done = account.awards.count { it.done }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(24.dp)).clickable(role = Role.Button) { go("awards") }.padding(horizontal = 18.dp, vertical = 15.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Glyph(Lucide.Trophy, 26.dp, p.accentText)
            Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(tr("Достижения", "Achievements", "Жетістіктер"), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp); Text("$done / ${account.awards.size}", color = p.accentText, fontSize = 16.sp); Glyph(Lucide.Next, 15.dp, p.muted) }
                val part by animateFloatAsState(done.toFloat() / account.awards.size, Motion.firm(), label = "awards")
                Bar(part, p.accent)
            }
        }
    }
}
@Composable
private fun GiftTile(gift: Gift, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(22.dp)
    Column(modifier.clip(shape).background(Brush.radialGradient(listOf(p.wash.copy(alpha = .2f), p.elev))).border(1.dp, p.accent.copy(alpha = .4f), shape).clickable(role = Role.Button, onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GiftArt(gift.sku, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(gift.title + if (gift.count > 1) " ×${gift.count}" else "", Modifier.padding(top = 7.dp, bottom = 1.dp), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun Progress(part: Float) {
    val p = LocalPalette.current
    val now by animateFloatAsState(part, Motion.firm(), label = "progress")
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp).height(7.dp).clip(CircleShape).background(p.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth(now.coerceIn(0f, 1f)).clip(CircleShape).background(p.accent)) }
}

// ---------- editing ----------

/** What is being changed on the screen of editing. "Готово" sends only what really differs. */
internal class ProfileDraft(from: Account) {
    var name by mutableStateOf(from.name)
    var handle by mutableStateOf(from.handle)
    var country by mutableStateOf(from.country)
    var city by mutableStateOf(from.city)
    var birth by mutableStateOf(from.birth)
    fun reset(from: Account) { name = from.name; handle = from.handle; country = from.country; city = from.city; birth = from.birth }
    fun wrong(): String? = when {
        name.isBlank() -> tr("Впишите имя", "Enter a name", "Атыңызды жазыңыз")
        handle.isNotEmpty() && (handle.length < 3 || !handle[0].isLetter()) -> tr("Юзернейм: не короче 3 знаков, первая — буква", "Username: at least 3 characters, the first is a letter", "Пайдаланушы аты: кемінде 3 таңба, біріншісі әріп")
        else -> null
    }
    fun steps(now: Account): List<Array<Pair<String, Any?>>> = listOfNotNull(
        if (name.trim() != now.name) arrayOf<Pair<String, Any?>>("action" to "name", "name" to name.trim()) else null,
        if (handle != now.handle) arrayOf<Pair<String, Any?>>("action" to "handle", "handle" to handle) else null,
        if (country != now.country || city.trim() != now.city || birth != now.birth) arrayOf<Pair<String, Any?>>("action" to "facts", "country" to country, "city" to city.trim(), "birthDate" to birth) else null,
    )
}
/** A country is kept by its Russian name; the person sees and types the one of the chosen language. */
private class Lands(lang: String) {
    private val collator = java.text.Collator.getInstance(Locale(lang))
    val all = Locale.getISOCountries().map { Triple(it, Locale("", it).getDisplayCountry(Locale(lang)), Locale("", it).getDisplayCountry(Locale("ru"))) }.sortedWith(compareBy<Triple<String, String, String>, String>({ a, b -> collator.compare(a, b) }) { it.second })
    fun shown(kept: String) = all.firstOrNull { it.third.equals(kept, true) }?.second ?: kept
    fun iso(kept: String) = all.firstOrNull { it.third.equals(kept, true) || it.second.equals(kept, true) }?.first
}
/** A row of the form: the small name over the value, without a frame of its own. */
@Composable
private fun FormRow(name: String, icon: ImageVector? = null, onClick: (() -> Unit)? = null, note: String = "", content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 66.dp).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Text(name, color = p.muted, fontSize = 14.sp, lineHeight = 18.sp); content(); if (note.isNotEmpty()) Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
        if (icon != null) Glyph(icon, 18.dp, p.muted)
    }
}
@Composable
private fun FormText(name: String, value: String, prefix: String = "", kind: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (prefix.isNotEmpty()) Text(prefix, fontSize = 18.sp, lineHeight = 24.sp)
        BasicTextField(value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = TextStyle(color = p.fg, fontSize = 18.sp, lineHeight = 24.sp), cursorBrush = SolidColor(p.accent), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = kind, autoCorrectEnabled = false, imeAction = ImeAction.Done))
    }
}
@Composable
private fun FormValue(value: String) { val p = LocalPalette.current; Text(value.ifEmpty { tr("Не указано", "Not set", "Көрсетілмеген") }, color = if (value.isEmpty()) p.faint else p.fg, fontSize = 18.sp, lineHeight = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable
private fun ColumnScope.Edit(store: AccountStore, account: Account, draft: ProfileDraft, go: (String) -> Unit, onShop: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val lang = chatLang()
    val lands = remember(lang) { Lands(lang) }
    /** What is being chosen in a sheet: "photo", "country", "city", "birth". */
    var pick by remember { mutableStateOf("") }
    fun choose() = host.pickPhotos { uris -> uris.firstOrNull()?.let { uri -> scope.launch {
        val taken = ChatFiles.take(context, uri)
        if (taken != null && movingMime(taken.mime)) store.motion(taken)
        else if (taken == null || !editable(taken.mime)) { taken?.file?.delete(); context.toast(tr("Нужны фото, GIF или видео", "Choose a photo, a GIF or a video", "Фото, GIF немесе бейне таңдаңыз")) } else host.edit(taken.file, true) { ready -> taken.file.delete(); if (ready != null) store.face(ready) }
    } } }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, store.busy.isEmpty(), role = Role.Button, onClickLabel = tr("Сменить фото", "Change the photo", "Фотоны ауыстыру")) { if (account.image != null) pick = "photo" else choose() }.padding(4.dp)) {
            Portrait(account, 128.dp, store.busy == "face" || store.busy == "avatar-clear", check = false)
            Box(Modifier.align(Alignment.BottomEnd).size(46.dp).clip(CircleShape).background(p.bg).padding(3.dp).clip(CircleShape).background(p.isle), Alignment.Center) { Glyph(Icons.CameraShot, 21.dp, p.accentText) }
        }
    }
    Text(tr("Фото, GIF или видео. Ролик играет без звука, первые 10 секунд.", "A photo, a GIF or a video. A clip plays silently, its first 10 seconds.", "Фото, GIF немесе бейне. Ролик дыбыссыз, алғашқы 10 секунды ойнайды."), Modifier.fillMaxWidth().padding(horizontal = 24.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
    Caps(tr("Публичный профиль", "Public profile", "Жария профиль"))
    Card {
        val title = tr("Имя", "Name", "Аты")
        FormRow(title) { FormText(title, draft.name) { draft.name = it.take(48) } }
        Rule()
        val user = tr("Юзернейм", "Username", "Пайдаланушы аты")
        FormRow(user) { FormText(user, draft.handle, "@", KeyboardType.Ascii) { draft.handle = handleTyped(it) } }
    }
    Caps(tr("О себе", "About you", "Өзіңіз туралы"))
    Card {
        FormRow(tr("Страна", "Country", "Ел"), Lucide.Next, { pick = "country" }) { FormValue(lands.shown(draft.country)) }
        Rule()
        FormRow(tr("Город", "City", "Қала"), Lucide.Next, { pick = "city" }) { FormValue(draft.city) }
        Rule()
        FormRow(tr("Дата рождения", "Date of birth", "Туған күні"), Lucide.Days, { pick = "birth" }) { FormValue(birthShown(draft.birth)) }
    }
    if (pick == "photo") Sheet(tr("Фото профиля", "Profile photo", "Профиль фотосы"), { pick = "" }) {
        ActionRow(Lucide.Photo, tr("Выбрать другое", "Choose another", "Басқасын таңдау")) { pick = ""; choose() }
        ActionRow(Icons.Trash, tr("Убрать фото", "Remove the photo", "Фотоны алып тастау"), danger = true) { pick = ""; store.act("avatar-clear") { store.tell("refresh") } }
    }
    if (pick == "country") CountrySheet(lands, draft.country, { pick = "" }) { if (it != draft.country) draft.city = ""; draft.country = it; pick = "" }
    if (pick == "city") CitySheet(store, lands.iso(draft.country), draft.city, { pick = "" }) { draft.city = it; pick = "" }
    if (pick == "birth") BirthPicker(draft.birth, { pick = "" }) { draft.birth = it; pick = "" }
    Caps(tr("Активность и подписка", "Activity and subscription", "Белсенділік және жазылым"))
    Card {
        Entry(Icons.Spark, "Premium", if (account.premium) tr("Действует до ", "Active until ", "Дейін жарамды: ") + date(account.premiumUntil) else tr("Выше лимиты ИИ и больше моделей", "Higher AI limits and more models", "ЖИ лимиттері жоғары, модельдер көп")) { onShop() }
        Entry(Lucide.Gift, tr("Мои подарки", "My gifts", "Сыйлықтарым"), if (account.inbox.isEmpty()) tr("Пока нет", "None yet", "Әзірге жоқ") else "${account.inbox.size}") { go("gifts") }
        Entry(Lucide.Trophy, tr("Достижения", "Achievements", "Жетістіктер"), "${account.awards.count { it.done }} / ${account.awards.size}") { go("awards") }
    }
    Caps(tr("Вход и безопасность", "Sign-in and security", "Кіру және қауіпсіздік"))
    Card {
        Entry(Lucide.Mail, tr("Почта", "Email", "Пошта"), account.mail + if (account.verified == false) ", " + tr("не подтверждена", "not verified", "расталмаған") else "", danger = account.verified == false) { go("mail") }
        Entry(Lucide.Key, tr("Пароль", "Password", "Құпиясөз"), tr("После смены все устройства выйдут", "A change signs out every device", "Өзгерткеннен кейін барлық құрылғы шығады")) { go("password") }
        account.second?.let { second -> Entry(Lucide.Shield, tr("Двухэтапная защита", "Second step", "Екі кезеңді қорғау"), if (second.on) tr("Включена", "On", "Қосулы") else tr("Выключена. Код вместе с паролем", "Off. A code along with the password", "Өшірулі. Құпиясөзбен бірге код"), tint = if (second.on) LocalPalette.current.ok else null) { go("second") } }
        Entry(Lucide.Plane, "Telegram", if (account.telegram == null) tr("Не привязан", "Not linked", "Байланыстырылмаған") else account.telegram.ifEmpty { tr("Привязан", "Linked", "Байланыстырылған") }.let { if (it.startsWith("@") || it.contains(' ') || account.telegram.isEmpty()) it else "@$it" }) { go("telegram") }
        Entry(Lucide.Device, tr("Входы", "Sessions", "Сеанстар"), account.devices?.let { "${it.size}" }.orEmpty()) { go("devices") }
    }
    account.away?.let { away -> Card { Entry(Lucide.Clock, tr("Если я не захожу", "If I am away", "Кірмесем"), when { away.kept || away.months == 0 -> tr("Аккаунт хранится всегда", "The account is kept forever", "Аккаунт әрқашан сақталады"); else -> tr("Удалить через ", "Delete after ", "Жою мерзімі: ") + awayWord(away.months) }) { go("away") } } }
    Card { Entry(Icons.Trash, tr("Удалить аккаунт", "Delete the account", "Аккаунтты жою"), danger = true) { go("farewell") } }
}
/** One line of a list to choose from, with a tick at the chosen one. */
@Composable
private fun ChoiceRow(name: String, note: String, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(if (on) p.tint else Color.Transparent).clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name, fontSize = 16.sp, lineHeight = 21.sp); if (note.isNotEmpty()) Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (on) Glyph(Icons.Check, 18.dp, p.accentText)
    }
}
@Composable
private fun CountrySheet(lands: Lands, now: String, onClose: () -> Unit, onPick: (String) -> Unit) = Sheet(tr("Страна", "Country", "Ел"), onClose, scroll = false) {
    var query by remember { mutableStateOf("") }
    SearchField(query, { query = it.take(40) }, tr("Найти страну", "Find a country", "Елді іздеу"))
    val found = remember(query) { lands.all.filter { query.isBlank() || it.second.contains(query.trim(), true) || it.third.contains(query.trim(), true) } }
    LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp).height(420.dp)) {
        if (now.isNotEmpty() && query.isBlank()) item { ChoiceRow(tr("Не указывать", "Leave it out", "Көрсетпеу"), "", false) { onPick("") } }
        items(found, key = { it.first }) { (_, name, kept) -> ChoiceRow(name, "", kept.equals(now, true)) { onPick(kept) } }
        if (found.isEmpty()) item { Hint(null, tr("Такой страны нет в списке", "No such country in the list", "Тізімде ондай ел жоқ")) }
    }
}
@Composable
private fun CitySheet(store: AccountStore, iso: String?, now: String, onClose: () -> Unit, onPick: (String) -> Unit) = Sheet(tr("Город", "City", "Қала"), onClose, scroll = false) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(query, iso) { val asked = query.trim(); if (iso == null || asked.length < 2) { found = emptyList(); return@LaunchedEffect }; delay(320); found = store.cities(iso, asked) }
    SearchField(query, { query = it.take(48) }, tr("Название города", "The name of the city", "Қала атауы"))
    LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp).height(360.dp)) {
        if (now.isNotEmpty() && query.isBlank()) { item { ChoiceRow(now, "", true) { onClose() } }; item { ChoiceRow(tr("Не указывать", "Leave it out", "Көрсетпеу"), "", false) { onPick("") } } }
        items(found.distinct()) { (name, region) -> ChoiceRow(name, region, name == now) { onPick(name) } }
        val own = query.trim()
        if (own.length >= 2 && found.none { it.first.equals(own, true) }) item { ChoiceRow(own, tr("Оставить как написано", "Keep it as typed", "Жазылғандай қалдыру"), false) { onPick(own) } }
        if (iso == null && query.isBlank()) item { Hint(null, tr("Выберите страну, и города найдутся по первым буквам.", "Choose a country, and cities will be found by their first letters.", "Елді таңдаңыз, сонда қалалар алғашқы әріптерімен табылады.")) }
    }
}
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BirthPicker(now: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    val year = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    val state = androidx.compose.material3.rememberDatePickerState(initialSelectedDateMillis = birthMillis(now), yearRange = 1900..year)
    val colors = androidx.compose.material3.DatePickerDefaults.colors(containerColor = p.elev)
    androidx.compose.material3.DatePickerDialog(onClose, {
        MainButton(tr("Готово", "Done", "Дайын"), Modifier.padding(end = 12.dp, bottom = 12.dp)) { onPick(state.selectedDateMillis?.takeIf { it <= System.currentTimeMillis() }?.let(::birthOf).orEmpty().ifEmpty { now }) }
    }, dismissButton = { MainButton(tr("Не указывать", "Leave it out", "Көрсетпеу"), Modifier.padding(bottom = 12.dp), quiet = true) { onPick("") } }, colors = colors) { androidx.compose.material3.DatePicker(state, colors = colors, title = null) }
}
@Composable
private fun ColumnScope.Mail(store: AccountStore, account: Account) {
    val p = LocalPalette.current
    var code by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var next by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var wait by remember { mutableStateOf(false) }
    Card { Entry(Lucide.Mail, account.mail, if (account.verified == true) tr("Адрес подтверждён", "The address is verified", "Мекенжай расталған") else tr("Адрес не подтверждён", "The address is not verified", "Мекенжай расталмаған"), tint = if (account.verified == true) p.ok else p.danger, onClick = null)
        if (account.verified == false) {
            Note(tr("Пока адрес не подтверждён, нельзя сменить пароль и купить Premium.", "Until it is verified you cannot change the password or buy Premium.", "Расталмайынша құпиясөзді ауыстыруға және Premium алуға болмайды."))
            if (sent) Line(tr("Код из письма", "Code from the email", "Хаттағы код"), code, "000000", KeyboardType.Number) { code = it.filter(Char::isDigit).take(6) }
            if (sent) Save(store, "mail-confirm", tr("Подтвердить", "Verify", "Растау"), code.length == 6) { store.act("mail-confirm", "code" to code, said = tr("Почта подтверждена", "Email verified", "Пошта расталды")) }
            else Save(store, "mail-code", tr("Выслать код", "Send the code", "Кодты жіберу"), true) { store.act("mail-code", said = tr("Код отправлен на почту", "The code is in your email", "Код поштаға жіберілді")) { sent = true } }
        }
    }
    Caps(tr("Сменить адрес", "Change the address", "Мекенжайды ауыстыру"))
    Card {
        Line(tr("Новая почта", "New email", "Жаңа пошта"), next, "name@mail.com", KeyboardType.Email) { next = it.trim().take(200) }
        Line(tr("Текущий пароль", "Current password", "Ағымдағы құпиясөз"), password, kind = KeyboardType.Password, secret = true) { password = it.take(256) }
        if (wait) { Line(tr("Код с новой почты", "Code from the new address", "Жаңа поштадағы код"), last, "000000", KeyboardType.Number) { last = it.filter(Char::isDigit).take(6) }
            Save(store, "mail-change-confirm", tr("Сменить почту", "Change the email", "Поштаны ауыстыру"), last.length == 6) { store.act("mail-change-confirm", "code" to last, said = tr("Почта изменена", "Email changed", "Пошта өзгерді")) { wait = false; next = ""; password = ""; last = ""; store.tell("refresh") } } }
        else Save(store, "mail-change", tr("Выслать код", "Send the code", "Кодты жіберу"), "@" in next && password.isNotEmpty()) { store.act("mail-change", "email" to next, "password" to password, said = tr("Код отправлен на новую почту", "The code is in the new mailbox", "Код жаңа поштаға жіберілді")) { wait = true } }
    }
}
@Composable
private fun ColumnScope.Password(store: AccountStore, account: Account, onMail: () -> Unit) {
    var now by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    if (account.verified == false) { Hint(tr("Сначала подтвердите почту", "Verify your email first", "Алдымен поштаны растаңыз"), tr("Без этого пароль сменить нельзя.", "The password cannot be changed without it.", "Онсыз құпиясөзді ауыстыру мүмкін емес."), action = tr("Подтвердить", "Verify", "Растау"), onAction = onMail); return }
    Card {
        Line(tr("Текущий пароль", "Current password", "Ағымдағы құпиясөз"), now, kind = KeyboardType.Password, secret = true) { now = it.take(256) }
        Line(tr("Новый пароль, от 8 символов", "New password, 8 characters or more", "Жаңа құпиясөз, 8 таңбадан"), next, kind = KeyboardType.Password, secret = true) { next = it.take(256) }
        Line(tr("Новый пароль ещё раз", "New password again", "Жаңа құпиясөз тағы бір рет"), again, kind = KeyboardType.Password, secret = true) { again = it.take(256) }
        if (again.isNotEmpty() && again != next) Note(tr("Пароли не совпадают", "The passwords differ", "Құпиясөздер сәйкес емес"))
        Save(store, "password", tr("Сменить пароль", "Change the password", "Құпиясөзді ауыстыру"), now.isNotEmpty() && next.length >= 8 && next == again) { store.act("password", "current" to now, "next" to next, said = tr("Пароль изменён. Войдите заново", "Password changed. Sign in again", "Құпиясөз өзгерді. Қайта кіріңіз")) }
    }
    Note(tr("После смены все устройства выйдут из аккаунта, включая это.", "Every device will be signed out, this one too.", "Осыны қоса барлық құрылғы аккаунттан шығады."))
}
@Composable
private fun ColumnScope.Devices(store: AccountStore, account: Account) {
    val p = LocalPalette.current
    var sure by remember { mutableStateOf(false) }
    Note(tr("Здесь этот аккаунт сейчас открыт. Незнакомый вход лучше закрыть и сменить пароль.", "This account is open here now. Close an unfamiliar session and change the password.", "Аккаунт қазір осы жерде ашық. Бейтаныс сеансты жауып, құпиясөзді ауыстырған жөн."))
    Card { for (device in account.devices.orEmpty()) Entry(Lucide.Device, device.label, if (device.current) tr("Это устройство", "This device", "Осы құрылғы") else listTime(device.at), tint = if (device.current) p.ok else null, trailing = { if (!device.current) MainButton(tr("Закрыть", "End", "Жабу"), quiet = true, enabled = store.busy.isEmpty()) { store.act("session-drop", "id" to device.id, said = tr("Вход закрыт", "Session ended", "Сеанс жабылды")) } }, onClick = null) }
    Save(store, "session-all", if (sure) tr("Нажмите ещё раз", "Tap again", "Тағы басыңыз") else tr("Выйти везде", "Sign out everywhere", "Барлығынан шығу"), true, true) { if (sure) store.act("session-all") else sure = true }
}
@Composable
private fun ColumnScope.Awards(account: Account) {
    val p = LocalPalette.current
    Progress(if (account.awards.isEmpty()) 0f else account.awards.count { it.done }.toFloat() / account.awards.size)
    Card { for (award in account.awards) Entry(if (award.done) Icons.Check else Lucide.Cup, award.title, award.text, tint = if (award.done) p.ok else p.faint, trailing = { Text((if (award.done) "+" else "") + "${award.reward}", color = if (award.done) p.ok else p.muted, fontWeight = FontWeight.SemiBold) }, onClick = null) }
    Note(tr("За каждое достижение на карту приходят вубли.", "Every achievement brings vubles to your card.", "Әр жетістік үшін картаға вубль түседі."))
}
@Composable
private fun ColumnScope.Gifts(store: AccountStore, account: Account) {
    val p = LocalPalette.current
    var sure by remember { mutableStateOf("") }
    if (account.inbox.isEmpty()) { Hint(tr("Подарков пока нет", "No gifts yet", "Сыйлық әзірге жоқ"), tr("Их присылают по юзернейму из магазина.", "People send them from the shop by username.", "Оларды дүкеннен пайдаланушы аты арқылы жібереді.")); return }
    for (gift in account.inbox) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(24.dp)).padding(12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        GiftArt(gift.sku, Modifier.size(92.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(gift.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Text(tr("От ", "From ", "") + gift.from, color = p.muted, fontSize = 14.sp, lineHeight = 18.sp)
            if (gift.note.isNotEmpty()) Text(gift.note, fontSize = 14.sp, lineHeight = 19.sp)
            MainButton(if (sure == gift.id) tr("Точно продать?", "Really sell?", "Шынымен сату керек пе?") else tr("Продать за ", "Sell for ", "Сату: ") + coins(gift.value.toLong()), Modifier.padding(top = 6.dp), store.busy.isEmpty(), quiet = sure != gift.id) { if (sure == gift.id) { sure = ""; store.act("gift-sell", "id" to gift.id, said = tr("Подарок продан", "Gift sold", "Сыйлық сатылды")) } else sure = gift.id }
        }
    }
    Note(tr("Отменить продажу нельзя.", "A sale cannot be undone.", "Сатуды болдырмау мүмкін емес."))
}
@Composable
private fun ColumnScope.Telegram(store: AccountStore, account: Account) {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) { while (waiting) { delay(3_000); store.refresh().join(); if (store.account?.telegram != null) waiting = false } }
    Card {
        Entry(Lucide.Plane, tr("VVVion в Telegram", "VVVion on Telegram", "Telegram-дағы VVVion"), if (account.telegram != null) tr("Привязан", "Linked", "Байланыстырылған") + if (account.telegram.isNotEmpty()) " @${account.telegram.removePrefix("@")}" else "" else tr("Те же модели, история и банк, что и здесь", "The same models, history and bank as here", "Мұндағыдай модельдер, тарих және банк"), onClick = null)
        when {
            account.bot.isEmpty() -> Note(tr("Бот сейчас не подключён.", "The bot is not connected now.", "Бот қазір қосылмаған."))
            account.telegram != null -> { Save(store, "open", tr("Открыть бота", "Open the bot", "Ботты ашу"), true) { openAddress(context, "https://t.me/${account.bot}", known = true) }; if (sure) Note(tr("Бот перестанет видеть ваши диалоги. Привязать снова можно в любой момент.", "The bot will no longer see your chats. You can link it again at any time.", "Бот диалогтарыңызды көрмейді. Кез келген уақытта қайта байланыстыруға болады.")); MainButton(if (sure) tr("Точно отвязать", "Yes, unlink", "Иә, ажырату") else tr("Отвязать", "Unlink", "Ажырату"), Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp), store.busy.isEmpty(), quiet = true) { if (sure) store.act("telegram-unlink", said = tr("Telegram отвязан", "Telegram unlinked", "Telegram ажыратылды")) else sure = true } }
            else -> { Save(store, "telegram-link", if (waiting) tr("Открыть бота ещё раз", "Open the bot again", "Ботты тағы ашу") else tr("Привязать", "Link", "Байланыстыру"), true) { store.act("telegram-link") { answer -> openAddress(context, answer.optString("url"), known = true); waiting = true } }; if (waiting) Note(tr("Нажмите Start в боте. Ссылка живёт 15 минут, пароль туда не вводите.", "Press Start in the bot. The link lives 15 minutes; do not enter your password there.", "Ботта Start басыңыз. Сілтеме 15 минут жарамды, құпиясөз енгізбеңіз.")) }
        }
    }
}
internal fun awayWord(months: Int) = if (months == 0) tr("Никогда", "Never", "Ешқашан") else tr("$months мес", "$months months", "$months ай")
/** As in Telegram: an account its owner has left for long deletes itself. Off until the person chooses a term. */
@Composable
private fun ColumnScope.AwayScreen(store: AccountStore, away: Away) {
    val p = LocalPalette.current
    var ask by remember(away) { mutableIntStateOf(0) }
    val stays = away.kept || away.months == 0
    Card { Row(Modifier.fillMaxWidth().padding(12.dp, 14.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically) {
        val color = if (stays) p.ok else p.accentText
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(LocalPalette.current.haze(color)), Alignment.Center) { Glyph(if (stays) Lucide.Shield else Lucide.Clock, 23.dp, color) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(if (stays) tr("Аккаунт хранится всегда", "The account is kept forever", "Аккаунт әрқашан сақталады") else tr("Удалится ", "Will be deleted on ", "Жойылады: ") + date(away.due), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(if (away.kept) tr("У администратора он сам не удаляется", "An administrator's one is never deleted by itself", "Әкімшінікі өздігінен жойылмайды") else if (stays) tr("Сколько бы вы ни отсутствовали", "However long you are away", "Қанша уақыт кірмесеңіз де")
                else tr("Каждый вход отодвигает этот день. Письмо придёт за месяц и за неделю.", "Every visit moves this day. An email comes a month and a week before.", "Әр кіру бұл күнді кейінге жылжытады. Хат бір ай және бір апта бұрын келеді."), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        }
    } }
    if (away.kept) return
    Caps(tr("Удалить, если не захожу", "Delete if I am away for", "Кірмесем, жою"))
    Card { for (months in AWAY_MONTHS) ChoiceRow(awayWord(months), "", if (ask > 0) ask == months else away.months == months) {
        if (store.busy.isEmpty()) { if (months == 0) { if (away.months > 0) store.act("away", "months" to 0) else ask = 0 } else ask = if (months == away.months) 0 else months }
    } }
    if (ask > 0) Card { Column(Modifier.padding(8.dp), Arrangement.spacedBy(12.dp)) {
        Text(tr("Через $ask мес без входа исчезнут чаты, файлы, музыка и переписка. Вернуть их будет нельзя.", "After $ask months without a visit your chats, files, music and messages will be gone for good.", "$ask ай кірмесеңіз, чаттар, файлдар, музыка және хаттар біржола жойылады."), Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        Save(store, "away", tr("Включить", "Turn on", "Қосу"), true, true) { store.act("away", "months" to ask) }
    } }
}
@Composable
private fun ColumnScope.Farewell(store: AccountStore) {
    var password by remember { mutableStateOf("") }
    var sure by remember { mutableStateOf(false) }
    Card {
        Note(tr("Исчезнут вход, история чатов, полка, файлы и переписки. Вернуть их будет нельзя.", "Your sign-in, chats, shelf, files and messages will be gone. This cannot be undone.", "Кіру, чат тарихы, сөре, файлдар мен хаттар жойылады. Қайтару мүмкін емес."))
        Line(tr("Пароль для подтверждения", "Password to confirm", "Растау құпиясөзі"), password, kind = KeyboardType.Password, secret = true) { password = it.take(256); sure = false }
        Save(store, "delete", if (sure) tr("Да, удалить навсегда", "Yes, delete for good", "Иә, біржола жою") else tr("Удалить аккаунт", "Delete the account", "Аккаунтты жою"), password.isNotEmpty(), true) { if (sure) store.act("delete", "password" to password) else sure = true }
    }
}

// ---------- settings ----------

@Composable
private fun ColumnScope.Settings(desk: ChatDesk, account: Account?, menus: Menus, go: (String) -> Unit, leave: (() -> Unit) -> Unit) {
    val p = LocalPalette.current
    val guest = desk.ai.guest
    val context = LocalContext.current
    var buzz by remember { mutableStateOf(Buzz.on(context)) }
    var typing by remember { mutableStateOf(Buzz.typingOn(context)) }
    var sure by remember { mutableStateOf(false) }
    if (account != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(26.dp)).clickable(role = Role.Button) { go("edit") }.padding(12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Portrait(account, 60.dp)
        Column(Modifier.weight(1f)) { Text(account.name, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(account.mail, color = p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Glyph(Lucide.Next, 18.dp, p.faint)
    }
    if (guest) Card { Entry(Lucide.Person, tr("Войти или создать аккаунт", "Sign in or sign up", "Кіру немесе тіркелу")) { leave { desk.sheet = "login" } } }
    Caps(tr("Основное", "General", "Негізгі"))
    Card {
        if (!guest) Entry(Icons.Bell, tr("Уведомления", "Notifications", "Хабарландырулар"), tr("О чём, когда и с какой мелодией", "What about, when and how they sound", "Не туралы, қашан және қандай әуенмен")) { go("push") }
        Entry(Lucide.Lock, tr("Защита входа", "App lock", "Кіруді қорғау"), if (AppLock.on) tr("Включена", "On", "Қосулы") else tr("Код, отпечаток или лицо", "A code, a fingerprint or a face", "Код, саусақ ізі немесе бет")) { go("lock") }
        // With an account the melodies are inside "Уведомления": one door to one thing.
        if (guest) Entry(Lucide.Music, tr("Мелодии", "Melodies", "Әуендер"), tr("Своя для каждого вида уведомлений", "One for each kind of notification", "Хабарландырудың әр түріне бөлек")) { leave { desk.over("sounds", "settings") } }
        Entry(if (p.light) Lucide.Sun else Lucide.Moon, tr("Оформление и язык", "Appearance and language", "Көрініс және тіл"), tr("Тема, палитра, язык", "Theme, palette, language", "Тақырып, палитра, тіл")) { go("look") }
        if (account != null) Entry(Lucide.Brain, tr("ИИ", "AI", "ЖИ"), tr("Поиск, агент, память и стиль ответов", "Search, agent, memory and style of answers", "Іздеу, агент, жад және жауап стилі")) { leave { desk.over("rules", "settings") } }
    }
    Caps(tr("Вибрация", "Vibration", "Діріл"))
    Card {
        SwitchEntry(Lucide.Touch, tr("Отклик на касания", "Touch feedback", "Жанасуға жауап"), tr("Работает, даже если в телефоне он выключен", "Works even when it is off in the phone", "Телефонда өшірулі болса да жұмыс істейді"), buzz) { buzz = it; Buzz.set(context, it); if (it) Buzz.tap(context) }
        SwitchEntry(Icons.Spark, tr("Когда ИИ печатает", "While the AI writes", "ЖИ жазып жатқанда"), tr("Лёгкое постукивание по ходу ответа", "A light patter along the answer", "Жауап бойынша жеңіл соққы"), typing) { typing = it; Buzz.setTyping(context, it); if (it) Buzz.typing(context) }
    }
    Caps(tr("Помощь", "Help", "Көмек"))
    Card {
        if (!guest) Entry(Lucide.Headset, tr("Поддержка", "Support", "Қолдау"), tr("Вопрос, ошибка, идея", "A question, a problem, an idea", "Сұрақ, қате, идея")) { leave(menus.support) }
        if (menus.care != null) Entry(Lucide.Device, tr("О приложении", "About the app", "Қолданба туралы"), tr("Версия, обновления, данные для поддержки", "Version, updates, data for the support", "Нұсқа, жаңартулар, қолдауға деректер")) { go("app") }
        Entry(Lucide.Info, tr("О сервисе", "About the service", "Қызмет туралы"), tr("Что умеет VVVion, вопросы и правила", "What VVVion can do, questions and terms", "VVVion не істей алады, сұрақтар мен ережелер")) { go("about") }
    }
    if (!guest) Card { Entry(Lucide.Leave, if (sure) tr("Нажмите ещё раз, чтобы выйти", "Tap again to sign out", "Шығу үшін тағы басыңыз") else tr("Выйти из аккаунта", "Sign out", "Аккаунттан шығу"), danger = true) { if (sure) leave { menus.act("sign-out", "") } else sure = true } }
}
@Composable
private fun ColumnScope.Push(store: AccountStore, account: Account, onSounds: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val allowed = AppNotifier.canNotify(context)
    if (!allowed) Card { Entry(Icons.Bell, tr("Уведомления запрещены в телефоне", "Notifications are blocked by the phone", "Телефонда хабарландыруға тыйым салынған"), tr("Нажмите, чтобы разрешить", "Tap to allow", "Рұқсат беру үшін басыңыз"), danger = true) { try { context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: android.content.ActivityNotFoundException) { } } }
    if (allowed) NoticeCheck(store)
    // Since Android 14 a call may show over the lock screen only with this permission.
    val full = Build.VERSION.SDK_INT < 34 || context.getSystemService(android.app.NotificationManager::class.java)?.canUseFullScreenIntent() != false
    if (!full) Card { Entry(Lucide.Phone, tr("Звонки на экране блокировки", "Calls on the lock screen", "Құлып экранындағы қоңырау"), tr("Разрешите показ на весь экран", "Allow full-screen notices", "Толық экранға рұқсат беріңіз")) { if (Build.VERSION.SDK_INT >= 34) try { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: android.content.ActivityNotFoundException) { } } }
    val rules = account.push
    if (rules == null) { Hint(null, tr("Правила уведомлений не загрузились", "The rules did not load", "Ережелер жүктелмеді"), action = tr("Повторить", "Try again", "Қайталау")) { store.refresh() }; return }
    Card {
        for ((key, icon, words) in listOf(
            Triple("messages", Lucide.Bubble, tr("Сообщения и звонки", "Messages and calls", "Хабарлама мен қоңырау") to tr("Личные и групповые", "Direct and groups", "Жеке және топтық")), Triple("ai", Icons.Spark, tr("Ответы ИИ", "AI replies", "ЖИ жауаптары") to tr("Когда ответ дописан", "When a reply is ready", "Жауап дайын болғанда")),
            Triple("calendar", Icons.Bell, tr("Календарь", "Calendar", "Күнтізбе") to tr("Напоминания о встречах", "Event reminders", "Кездесу еске салулары")), Triple("money", Lucide.Bank, tr("Вубли и платежи", "Vubles and payments", "Вубль мен төлем") to tr("Переводы и покупки", "Transfers and purchases", "Аударым мен сатып алу")),
            Triple("subs", Lucide.Bag, tr("Подписки", "Subscriptions", "Жазылымдар") to tr("Мегадиск, Premium и Connect", "Megadisk, Premium and Connect", "Мегадиск, Premium және Connect")), Triple("system", Lucide.Paper, tr("Новости проекта", "Project news", "Жоба жаңалықтары") to ""),
        )) SwitchEntry(icon, words.first, words.second, rules.has(key)) { store.push(key, it) }
    }
    Card { SwitchEntry(Icons.Eye, tr("Показывать текст", "Show the text", "Мәтінді көрсету"), tr("Иначе только «Новое сообщение»", "Otherwise only “New message”", "Әйтпесе тек «Жаңа хабарлама»"), rules.has("preview")) { store.push("preview", it) } }
    Caps(tr("Тихие часы", "Quiet hours", "Тыныш сағаттар"))
    Card {
        val quiet = rules.from != rules.to
        SwitchEntry(Lucide.Moon, tr("Не беспокоить ночью", "Do not disturb at night", "Түнде мазаламау"), tr("По часам телефона. Уведомления лежат в шторке без звука", "By the clock of the phone. Notices wait in the shade without a sound", "Телефон сағаты бойынша. Хабарлар пердеде дыбыссыз тұрады"), quiet) { store.quiet(it) }
        if (quiet) Row(Modifier.padding(10.dp), Arrangement.spacedBy(10.dp)) { Hour(tr("С", "From", "Бастап"), rules.from, Modifier.weight(1f)) { store.push("quietFrom", it) }; Hour(tr("До", "Until", "Дейін"), rules.to, Modifier.weight(1f)) { store.push("quietTo", it) } }
    }
    Card { Entry(Lucide.Music, tr("Мелодии и вибрация", "Melodies and vibration", "Әуен және діріл"), onClick = onSounds) }
}
/** What a notice needs to reach the person, said plainly, and a real one sent by the server to try. */
@Composable
private fun NoticeCheck(store: AccountStore) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var google by remember { mutableStateOf(GooglePush.works(context)) }
    LaunchedEffect(Unit) { if (!google) GooglePush.settle(context, true) }
    var pops by remember { mutableStateOf(NotifySound.popsUp(context, AppNotifier.CH_MESSAGES)) }
    var wait by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { google = GooglePush.works(context); pops = NotifySound.popsUp(context, AppNotifier.CH_MESSAGES); kotlinx.coroutines.delay(1_000) } }
    LaunchedEffect(wait > 0) { while (wait > 0) { kotlinx.coroutines.delay(1_000); wait-- } }
    fun channel() { try { context.startActivity((if (Build.VERSION.SDK_INT >= 26) Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, NotifySound.wire(context, AppNotifier.CH_MESSAGES)) else Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: android.content.ActivityNotFoundException) { } }
    Card {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(11.dp)) {
            for ((good, words) in listOfNotNull(
                google to when {
                    google -> tr("Google доставляет уведомления", "Google delivers the notifications", "Google хабарландыруларды жеткізеді")
                    !PushStore.available() -> tr("В этой сборке нет уведомлений Google", "This build has no Google notifications", "Бұл жинақта Google хабарландырулары жоқ")
                    else -> tr("Google пока не ответил. Проверьте интернет и сервисы Google Play", "Google has not answered yet. Check the internet and Google Play services", "Google әлі жауап бермеді. Интернет пен Google Play қызметтерін тексеріңіз")
                },
                pops to if (pops) tr("Всплывают поверх экрана", "Pop up over the screen", "Экран үстінен шығады") else tr("Всплывающие окна выключены в телефоне", "Pop-ups are turned off in the phone", "Қалқымалы терезелер телефонда өшірулі"),
            )) Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(if (good) Icons.Check else Lucide.Info, 18.dp, if (good) p.ok else p.danger); Text(words, fontSize = 15.sp, lineHeight = 19.sp) }
            MainButton(if (wait > 0) tr("Придёт через", "Comes in", "Келеді:") + " $wait " + tr("с, сверните приложение", "s, leave the app", "с, қолданбаны жиыңыз") else tr("Проверить уведомления", "Test the notifications", "Хабарландыруды тексеру"), Modifier.fillMaxWidth(), wait == 0) { store.pushTest { ok -> if (ok) wait = 6 } }
            if (!google) MainButton(tr("Подключить заново", "Connect again", "Қайта қосу"), Modifier.fillMaxWidth(), quiet = true) { GooglePush.settle(context, true) }
            if (!pops) MainButton(tr("Включить всплывающие", "Allow pop-ups", "Қалқымалыны қосу"), Modifier.fillMaxWidth(), quiet = true) { channel() }
        }
    }
}
@Composable
private fun Hour(name: String, value: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(modifier.clip(RoundedCornerShape(17.dp)).background(p.well).border(1.dp, p.line, RoundedCornerShape(17.dp)), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        RoundButton(Icons.Down, "$name: " + tr("раньше", "earlier", "ертерек"), { onChange((value + 23) % 24) })
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(name, color = p.muted, fontSize = 12.sp, lineHeight = 14.sp); Text("%02d:00".format(value), fontWeight = FontWeight.SemiBold) }
        RoundButton(Icons.Up, "$name: " + tr("позже", "later", "кешірек"), { onChange((value + 1) % 24) })
    }
}
@Composable
private fun ColumnScope.Look(desk: ChatDesk, menus: Menus) {
    val p = LocalPalette.current
    var now by remember { mutableStateOf(PageLook(if (p.light) "light" else "dark", "plain")) }
    LaunchedEffect(Unit) { menus.look { now = it } }
    fun choose(next: PageLook) { now = next; menus.act("theme", next.mode + ":" + next.paper) }
    Caps(tr("Режим", "Mode", "Режим"))
    Card { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for ((id, icon, name) in listOf(Triple("system", Lucide.Device, tr("Как в телефоне", "As the phone", "Телефондағыдай")), Triple("light", Lucide.Sun, tr("Светлая", "Light", "Жарық")), Triple("dark", Lucide.Moon, tr("Тёмная", "Dark", "Қараңғы")))) {
        val on = now.mode == id
        Column(Modifier.weight(1f).height(70.dp).clip(RoundedCornerShape(18.dp)).background(if (on) p.tint else Color.Transparent).border(1.dp, if (on) p.accent else Color.Transparent, RoundedCornerShape(18.dp)).clickable(role = Role.RadioButton) { choose(now.copy(mode = id)) }.semantics { selected = on }, Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Glyph(icon, 21.dp, if (on) p.accentText else p.muted); Text(name, fontSize = 13.sp, lineHeight = 15.sp, maxLines = 1) }
    } } }
    Caps(tr("Палитра", "Palette", "Палитра"))
    for (line in PAPERS.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for ((id, dark, light) in line) {
        val (back, accent) = if (p.light) light else dark
        val on = now.paper == id
        val paper = Color(back); val ink = Color(accent)
        Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).border(if (on) 2.dp else 1.dp, if (on) p.accent else p.hair, RoundedCornerShape(20.dp)).background(p.elev).clickable(role = Role.RadioButton) { choose(now.copy(paper = id)) }.semantics { selected = on; contentDescription = paperName(id) }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // A chat in miniature, in the colours of this palette.
            Column(Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(15.dp)).background(paper).padding(9.dp), Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth(.62f).height(15.dp).clip(RoundedCornerShape(7.dp)).background(lerp(paper, if (p.light) Color.Black else Color.White, .1f)))
                Box(Modifier.align(Alignment.End).fillMaxWidth(.56f).height(15.dp).clip(RoundedCornerShape(7.dp)).background(ink.copy(alpha = .5f)))
                Spacer(Modifier.weight(1f)); Box(Modifier.align(Alignment.End).size(12.dp).clip(CircleShape).background(ink))
            }
            Text(paperName(id), Modifier.padding(vertical = 6.dp), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
        }
    } }
    Caps(tr("Язык", "Language", "Тіл"))
    Card { for ((id, name) in listOf("ru" to "Русский", "en" to "English", "kk" to "Қазақша")) Entry(Icons.Globe, name, trailing = { if (chatLang() == id) Glyph(Icons.Check, 20.dp, p.accentText) }) { menus.act("lang", id) } }
}
