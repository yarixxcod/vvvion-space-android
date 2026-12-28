package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The tab of the person: who they are here, one door to all the settings, the sign-in on a computer and help. */
@Composable
internal fun ProfileScreen(desk: ChatDesk, menus: Menus, low: Dp) = Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = low), Arrangement.spacedBy(16.dp)) { ProfileBody(desk, menus) { it() } }

/** [then] closes what the rows stand in, if it is a sheet. */
@Composable
internal fun ColumnScope.ProfileBody(desk: ChatDesk, menus: Menus, then: (() -> Unit) -> Unit) {
    val p = LocalPalette.current
    if (desk.ai.guest) {
        SignInFirst(Lucide.Person, tr("Ваш профиль", "Your profile", "Профиліңіз"), tr("Со входом появятся история диалогов, чаты с людьми, файлы и настройки аккаунта.", "Sign in for the history of your chats, talks with people, files and account settings.", "Кірсеңіз, диалогтар тарихы, адамдармен чаттар, файлдар және аккаунт баптаулары ашылады.")) { then { desk.sheet = "login" } }
        Card { ActionRow(Lucide.Cog, tr("Приложение на телефоне", "App on this phone", "Телефондағы қолданба"), note = tr("Кэш, фон, диагностика", "Cache, background, diagnostics", "Кэш, фон, диагностика")) { then(menus.app) } }
        return
    }
    LaunchedEffect(desk) { if (desk.account.account == null) desk.account.refresh(); desk.money.loadPurse() }
    val me = desk.people.me
    val account = desk.account.account
    val name = account?.name ?: me?.name.orEmpty()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(24.dp)).clickable(role = Role.Button) { desk.sheet = "me" }.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Face(name.ifEmpty { "V" }, account?.image ?: me?.image, 64.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(name.ifEmpty { tr("Аккаунт VVVion", "VVVion account", "VVVion аккаунты") }, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!account?.handle.isNullOrEmpty()) Text("@" + account?.handle, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tr("Открыть мой профиль", "Open my profile", "Профилімді ашу"), color = p.accentText, fontSize = 14.sp, lineHeight = 20.sp)
        }
        Glyph(Lucide.Next, 18.dp, p.muted)
    }
    Card {
        ActionRow(Lucide.Sliders, tr("Настройки", "Settings", "Баптаулар"), note = tr("Уведомления, оформление, язык, ИИ, приложение", "Notifications, appearance, language, AI, app", "Хабарландыру, көрініс, тіл, ЖИ, қолданба")) { desk.sheet = "settings" }
        ActionRow(Lucide.Person, tr("Данные и безопасность", "Details and security", "Деректер және қауіпсіздік"), note = tr("Имя, фото, почта, пароль, входы", "Name, photo, email, password, sessions", "Аты, фото, пошта, құпиясөз, сеанстар")) { desk.sheet = "edit" }
    }
    Card {
        ActionRow(Lucide.Bank, sectionTitle("bank"), note = desk.money.purse?.let { vubles(it.balance) } ?: tr("Баланс, операции, пополнение", "Balance, history, top-up", "Баланс, операциялар, толтыру")) { then { menus.go("bank") } }
        ActionRow(Lucide.Bag, sectionTitle("shop"), note = tr("Подписки, место, персонажи", "Subscriptions, space, characters", "Жазылымдар, орын, кейіпкерлер")) { then { menus.go("shop") } }
    }
    Card {
        ActionRow(Lucide.Scan, tr("Войти на компьютере", "Sign in on a computer", "Компьютерде кіру"), note = tr("Наведите камеру на код со страницы входа", "Point the camera at the code of the sign-in page", "Камераны кіру бетіндегі кодқа бағыттаңыз")) { then(menus.computer) }
        ActionRow(Lucide.Headset, tr("Поддержка", "Support", "Қолдау")) { then(menus.support) }
        if (desk.admin) ActionRow(Lucide.Shield, tr("Админ-панель", "Admin panel", "Әкімші панелі")) { then { menus.go("admin") } }
    }
}

/** A section that needs an account says what it is for and offers the way in. Nothing opens over the screen by itself. */
@Composable
internal fun SignInFirst(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, onSignIn: () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Badge(icon, 72.dp, listOf(p.subtle, p.line), p.accentText)
        Text(title, Modifier.padding(top = 8.dp).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(text, Modifier.widthIn(max = 420.dp), color = p.muted, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        MainButton(tr("Войти или создать аккаунт", "Sign in or sign up", "Кіру немесе тіркелу"), Modifier.padding(top = 16.dp).widthIn(max = 360.dp).fillMaxWidth(), onClick = onSignIn)
    }
}
@Composable
internal fun GuestPlace(place: String, onSignIn: () -> Unit) = Box(Modifier.fillMaxSize().padding(bottom = 88.dp), Alignment.Center) { when (place) {
    "feed" -> SignInFirst(Lucide.Paper, tr("Лента сообщества", "The community feed", "Қауымдастық таспасы"), tr("Войдите, чтобы читать записи, обсуждать их и публиковать свои.", "Sign in to read posts, discuss them and publish your own.", "Жазбаларды оқу, талқылау және өзіңіздікін жариялау үшін кіріңіз."), onSignIn = onSignIn)
    "disk" -> SignInFirst(Lucide.Drive, tr("Ваше хранилище", "Your storage", "Қоймаңыз"), tr("Войдите, чтобы файлы были под рукой на всех устройствах.", "Sign in to have your files at hand on every device.", "Файлдар барлық құрылғыда қолжетімді болуы үшін кіріңіз."), onSignIn = onSignIn)
    "projects" -> SignInFirst(Lucide.Projects, tr("Ваши проекты", "Your projects", "Жобаларыңыз"), tr("Войдите, чтобы создавать сайты и приложения и хранить готовое.", "Sign in to build sites and apps and keep what is finished.", "Сайттар мен қолданбалар жасап, дайынын сақтау үшін кіріңіз."), onSignIn = onSignIn)
    "bank" -> SignInFirst(Lucide.Bank, tr("Ваш кошелёк", "Your wallet", "Әмияныңыз"), tr("Войдите, чтобы видеть баланс и операции.", "Sign in to see the balance and the history.", "Баланс пен операцияларды көру үшін кіріңіз."), onSignIn = onSignIn)
    else -> SignInFirst(Lucide.Bubble, tr("Чаты с друзьями", "Chats with friends", "Достармен чаттар"), tr("Войдите, чтобы переписываться, созваниваться и обмениваться файлами.", "Sign in to write, call and exchange files.", "Хат алмасу, қоңырау шалу және файл алмасу үшін кіріңіз."), onSignIn = onSignIn)
} }
