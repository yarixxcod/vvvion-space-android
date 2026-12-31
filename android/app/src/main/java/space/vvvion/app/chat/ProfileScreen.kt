package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
internal fun ProfileScreen(desk: ChatDesk, menus: Menus, low: Dp) = BoxWithConstraints(Modifier.fillMaxSize()) {
    // A wide tablet: who they are stands at the left, what they have at the right.
    val wide = maxWidth >= 760.dp && !desk.ai.guest
    Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = if (wide) 24.dp else 16.dp).padding(top = 8.dp, bottom = low), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        if (wide) Row(Modifier.widthIn(max = 1080.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(.8f), Arrangement.spacedBy(16.dp)) { ProfileHead(desk, menus) { it() } }
            Column(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) { ProfileOwn(desk, menus) { it() } }
        } else ProfileBody(desk, menus) { it() }
    }
}

/** [then] closes what the rows stand in, if it is a sheet. */
@Composable
internal fun ColumnScope.ProfileBody(desk: ChatDesk, menus: Menus, then: (() -> Unit) -> Unit) {
    val p = LocalPalette.current
    if (desk.ai.guest) {
        SignInFirst(Lucide.Person, tr("Ваш профиль", "Your profile", "Профиліңіз"), tr("Со входом появятся история диалогов, чаты с людьми, файлы и настройки аккаунта.", "Sign in for the history of your chats, talks with people, files and account settings.", "Кірсеңіз, диалогтар тарихы, адамдармен чаттар, файлдар және аккаунт баптаулары ашылады.")) { then { desk.sheet = "login" } }
        Card {
            PlateRow(Lucide.Sliders, tr("Настройки", "Settings", "Баптаулар"), tr("Оформление, язык, приложение", "Appearance, language, the app", "Көрініс, тіл, қолданба")) { desk.sheet = "settings" }
            PlateRow(Lucide.Info, tr("О сервисе", "About the service", "Қызмет туралы"), tr("Что умеет VVVion, вопросы и правила", "What VVVion can do, questions and terms", "VVVion не істей алады, сұрақтар мен ережелер"), Hue.Blue.ink(p)) { desk.sheet = "about" }
        }
        return
    }
    ProfileHead(desk, menus, then)
    ProfileOwn(desk, menus, then)
}
@Composable
private fun ProfileHead(desk: ChatDesk, menus: Menus, then: (() -> Unit) -> Unit) {
    val p = LocalPalette.current
    LaunchedEffect(desk) { desk.account.refresh(); desk.money.loadPurse(); desk.pet.load() }
    val me = desk.people.me
    val account = desk.account.account
    val name = account?.name ?: me?.name.orEmpty()
    val counts = account?.counts
    var roles by remember { mutableStateOf(false) }
    if (roles) MyRoles(desk.ai, { roles = false; then { desk.ai.fresh(); menus.go("ai") } }, { roles = false; then { menus.go("shop") } }) { roles = false }
    Column(Modifier.fillMaxWidth().plate(p, p.accent, 30.dp).clickable(role = Role.Button) { desk.sheet = "me" }.padding(18.dp), Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            // The ring is a layer of its own: a border would be drawn over the marks of the face.
            Box(Modifier.size(92.dp), Alignment.Center) { Box(Modifier.matchParentSize().border(2.5.dp, androidx.compose.ui.graphics.Brush.linearGradient(listOf(p.accent, p.accent.copy(alpha = .35f))), androidx.compose.foundation.shape.CircleShape)); Face(name.ifEmpty { "V" }, account?.image ?: me?.image, 80.dp, online = Net.on, id = me?.id, ring = false) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Text(name.ifEmpty { tr("Аккаунт VVVion", "VVVion account", "VVVion аккаунты") }, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!account?.handle.isNullOrEmpty()) Text("@" + account?.handle, color = p.muted, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 5.dp).clip(androidx.compose.foundation.shape.CircleShape).background(p.tint).padding(start = 13.dp, end = 9.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Text(tr("Мой профиль", "My profile", "Менің профилім"), color = p.accentText, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold); Glyph(Lucide.Next, 14.dp, p.accentText) }
            }
        }
        if (counts != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.hair))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                Count(counts.posts, tr(ofMany(counts.posts, "пост", "поста", "постов"), if (counts.posts == 1) "post" else "posts", "жазба")) { then { menus.go("feed") } }
                Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 6.dp).background(p.hair))
                Count(counts.friends, tr(ofMany(counts.friends, "друг", "друга", "друзей"), if (counts.friends == 1) "friend" else "friends", "дос")) { then { menus.go("chat") } }
                Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 6.dp).background(p.hair))
                Count(counts.roles, tr(ofMany(counts.roles, "персонаж", "персонажа", "персонажей"), if (counts.roles == 1) "character" else "characters", "кейіпкер")) { roles = true }
            }
        }
    }
}
/** What belongs to the person: the wallet, the shop, the vion and the settings. Nowhere else in the menu are they shown again. */
@Composable
private fun ProfileOwn(desk: ChatDesk, menus: Menus, then: (() -> Unit) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().plate(p).clickable(role = Role.Button) { then { menus.go("bank") } }.padding(14.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Mark(Lucide.Bank, p.accentText, 40.dp); Text(sectionTitle("bank"), Modifier.weight(1f), color = p.muted, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(desk.money.purse?.let { vubles(it.balance) } ?: "…", Modifier.weight(1f), fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
            IconButton(Icons.Plus, tr("Пополнить", "Top up", "Толтыру"), Modifier.fillMaxWidth()) { then { menus.go("bank"); desk.money.sheet = "topup" } }
        }
        Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(26.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(p.accent.copy(alpha = .42f), p.accent.copy(alpha = .1f)))).border(1.dp, p.edge, RoundedCornerShape(26.dp)).clickable(role = Role.Button) { then { menus.go("shop") } }.padding(14.dp), Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Mark(Lucide.Bag, p.accentText, 40.dp); Glyph(Lucide.Next, 18.dp, p.accentText) }
            Column(Modifier.padding(top = 20.dp)) { Text(sectionTitle("shop"), fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold); Text(tr("Подписки, место, персонажи", "Subscriptions, space, characters", "Жазылымдар, орын, кейіпкерлер"), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
        }
    }
    PetCard(desk.pet, desk.ai.setup.face) { then { menus.go("pet") } }

    Column(Modifier.fillMaxWidth().plate(p).padding(6.dp)) {
        PlateRow(Lucide.Sliders, tr("Настройки", "Settings", "Баптаулар"), tr("Уведомления, оформление, язык, ИИ", "Notifications, appearance, language, AI", "Хабарландыру, көрініс, тіл, ЖИ")) { desk.sheet = "settings" }
        PlateRow(Lucide.Shield, tr("Данные и безопасность", "Details and security", "Деректер және қауіпсіздік"), tr("Имя, фото, почта, пароль, входы", "Name, photo, email, password, sessions", "Аты, фото, пошта, құпиясөз, сеанстар"), Hue.Green.ink(p)) { desk.sheet = "edit" }
    }
    Column(Modifier.fillMaxWidth().plate(p).padding(6.dp)) {
        PlateRow(Lucide.Scan, tr("Войти на другом экране", "Sign in on another screen", "Басқа экранда кіру"), tr("Сканировать QR со страницы входа", "Scan the QR of the sign-in page", "Кіру бетіндегі QR-ды сканерлеу"), Hue.Blue.ink(p)) { then(menus.computer) }
        PlateRow(Lucide.Headset, tr("Поддержка", "Support", "Қолдау"), tr("Помощь и обратная связь", "Help and feedback", "Көмек және кері байланыс"), Hue.Amber.ink(p)) { then(menus.support) }
    }
    if (desk.admin) Column(Modifier.fillMaxWidth().plate(p).padding(6.dp)) { PlateRow(Lucide.Cog, tr("Админ-панель", "Admin panel", "Әкімші панелі"), "", Hue.Rose.ink(p)) { then { menus.go("admin") } } }
}
@Composable
private fun RowScope.Count(value: Int, name: String, onClick: () -> Unit) = Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp).semantics(true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(grouped(value.toLong()), fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
    Text(name, color = LocalPalette.current.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
internal fun ofMany(n: Int, one: String, few: String, many: String) = when { n % 100 in 11..14 -> many; n % 10 == 1 -> one; n % 10 in 2..4 -> few; else -> many }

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
    "play" -> SignInFirst(Lucide.Gamepad, tr("Книги, видео, музыка и игры", "Books, videos, music and games", "Кітап, бейне, музыка және ойын"), tr("Войдите, чтобы читать, слушать и играть.", "Sign in to read, listen and play.", "Оқу, тыңдау және ойнау үшін кіріңіз."), onSignIn = onSignIn)
    "bank" -> SignInFirst(Lucide.Bank, tr("Ваш кошелёк", "Your wallet", "Әмияныңыз"), tr("Войдите, чтобы видеть баланс и операции.", "Sign in to see the balance and the history.", "Баланс пен операцияларды көру үшін кіріңіз."), onSignIn = onSignIn)
    else -> SignInFirst(Lucide.Bubble, tr("Чаты с друзьями", "Chats with friends", "Достармен чаттар"), tr("Войдите, чтобы переписываться, созваниваться и обмениваться файлами.", "Sign in to write, call and exchange files.", "Хат алмасу, қоңырау шалу және файл алмасу үшін кіріңіз."), onSignIn = onSignIn)
} }
