package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private const val BANK_PAGE = "$SITE/?place=bank&web=1"
private const val SHOP_PAGE = "$SITE/?place=shop&web=1"

@Composable
private fun Head(text: String) = Text(text, Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }, color = LocalPalette.current.muted, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
@Composable
private fun Mark(icon: ImageVector, ink: Color, size: Dp = 44.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = .15f)), Alignment.Center) { Glyph(icon, size * .46f, ink) }

/** The wallet: how much there is, what came and went, the code for friends. */
@Composable
internal fun WalletScreen(store: MoneyStore, menus: Menus, low: Dp) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var way by remember { mutableStateOf("all") }
    LaunchedEffect(shown) { if (shown) store.loadPurse() }
    Refreshable({ store.loadPurse() }, Modifier.fillMaxSize()) {
        val purse = store.purse
        if (purse == null) {
            if (store.purseProblem != null) Hint(tr("Кошелёк не загрузился", "The wallet did not load", "Әмиян жүктелмеді"), store.purseProblem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.loadPurse() } }
            else Box(Modifier.align(Alignment.Center)) { Spinner(30.dp) }
            return@Refreshable
        }
        val rows = remember(purse, way) { purse.history.filter { way == "all" || it.out == (way == "out") } }
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item(key = "sum") { Card { Column(Modifier.padding(14.dp), Arrangement.spacedBy(4.dp)) {
                Text(tr("Баланс", "Balance", "Баланс"), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                Text(vubles(purse.balance), fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
                if (purse.rate > 0) Text("1 ₽ = " + sumText(purse.rate).removeSuffix(",00").removeSuffix(".00") + tr(" вуб.", " vub.", " вуб."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                Row(Modifier.padding(top = 12.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    MainButton(tr("Пополнить", "Top up", "Толтыру"), Modifier.weight(1f)) { host.open(BANK_PAGE) }
                    MainButton(tr("Перевести", "Send", "Аудару"), Modifier.weight(1f), quiet = true) { host.open(BANK_PAGE) }
                }
            } } }
            item(key = "doors") { Card(Modifier.padding(top = 8.dp)) {
                ActionRow(Lucide.Bag, tr("Магазин", "Shop", "Дүкен"), note = tr("Подписки, место, персонажи", "Subscriptions, space, characters", "Жазылымдар, орын, кейіпкерлер")) { menus.go("shop") }
                purse.code?.let { code -> ActionRow(Lucide.Gift, tr("Код для друзей", "Code for friends", "Достарға арналған код") + ": $code", note = if (purse.earned > 0) tr("Заработано ", "Earned ", "Табылды: ") + vubles(purse.earned) else tr("Нажмите, чтобы скопировать", "Tap to copy", "Көшіру үшін басыңыз")) { copyText(context, code) } }
            } }
            item(key = "history") { Head(tr("Операции за 30 дней", "The last 30 days", "Соңғы 30 күн")); SlidingTabs(listOf("all" to tr("Все", "All", "Барлығы"), "in" to tr("Поступления", "Received", "Түсімдер"), "out" to tr("Списания", "Spent", "Шығындар")), way, Modifier.fillMaxWidth().padding(bottom = 4.dp)) { way = it } }
            if (rows.isEmpty()) item(key = "none") { Hint(null, tr("Операций пока нет", "Nothing here yet", "Әзірге операция жоқ")) }
            items(rows, key = { it.id }) { row ->
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 6.dp).semantics(true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Mark(if (row.out) Lucide.Away else Lucide.Fetch, if (row.out) p.muted else p.ok)
                    Column(Modifier.weight(1f)) { Text(row.title.ifEmpty { if (row.out) tr("Списание", "Payment", "Шығын") else tr("Поступление", "Income", "Түсім") }, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(dayName(row.at) + ", " + clock(row.at), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
                    Text((if (row.out) "−" else "+") + grouped(row.amount), color = if (row.out) p.fg else p.ok, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun wareName(ware: Ware) = when (ware.sku) { "mega" -> tr("Мегадиск", "Megadisk", "Мегадиск"); "boost" -> tr("Дополнительный лимит ИИ", "Extra AI limit", "ЖИ қосымша лимиті"); "disk" -> tr("Место на диске", "Disk space", "Дискідегі орын"); else -> ware.title }
/** The server writes the notes in Russian; the units are few. */
internal fun wareNote(note: String): String = if (chatLang() == "ru") note else listOf("запросов и" to tr("", "requests and", "сұрау және"), "тыс. токенов на 24 часа" to tr("", "K tokens for 24 hours", "мың токен, 24 сағатқа"), "дней" to tr("", "days", "күн"), "ГБ" to tr("", "GB", "ГБ"), "МБ" to tr("", "MB", "МБ")).fold(note) { text, (from, to) -> text.replace(from, to) }
private fun wareIcon(ware: Ware) = when (ware.sku) { "premium" -> Icons.Spark; "vpn" -> Lucide.Shield; "mega", "disk" -> Lucide.Drive; "boost" -> Lucide.Brain; else -> if (ware.persona != null) Lucide.Person else Lucide.Bag }
private fun shelfName(shelf: String) = when (shelf) { "subs" -> tr("Подписки", "Subscriptions", "Жазылымдар"); "storage" -> tr("Место для файлов", "Space for files", "Файлдарға орын"); "ai" -> tr("Для ИИ", "For the AI", "ЖИ үшін"); "look" -> tr("Персонажи ИИ", "AI characters", "ЖИ кейіпкерлері"); else -> tr("Другое", "Other", "Басқа") }

/** The shop: what there is and what it costs. The purchase itself is confirmed on the page of the site. */
@Composable
internal fun ShopScreen(store: MoneyStore, roles: List<AiRole>, menus: Menus, low: Dp, /** Null: signed in. */ onSignIn: (() -> Unit)?) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var open by remember { mutableStateOf<Ware?>(null) }
    LaunchedEffect(shown) { if (shown) store.loadShop() }
    fun owned(ware: Ware) = ware.price == 0L || ware.persona != null && roles.any { it.id == ware.persona && it.open }
    @Composable fun face(ware: Ware, size: Dp) {
        val role = roles.firstOrNull { it.id == ware.persona && it.face.isNotEmpty() }
        val loader = LocalPictures.current
        if (role != null && loader != null) AsyncImage(LocalWire.current.picture(role.face), null, loader, Modifier.size(size).clip(CircleShape).background(p.soft), contentScale = ContentScale.Crop) else Mark(wareIcon(ware), p.accentText, size)
    }
    Refreshable({ store.loadShop() }, Modifier.fillMaxSize()) {
        val wares = store.wares
        if (wares == null) {
            if (store.waresProblem != null) Hint(tr("Магазин не загрузился", "The shop did not load", "Дүкен жүктелмеді"), store.waresProblem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.loadShop() } }
            else Box(Modifier.align(Alignment.Center)) { Spinner(30.dp) }
            return@Refreshable
        }
        val shelves = remember(wares) { wares.groupBy { it.shelf }.toList() }
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            store.balance?.let { sum -> item(key = "sum") { Card { ActionRow(Lucide.Bank, vubles(sum), note = tr("В кошельке", "In the wallet", "Әмиянда")) { menus.go("bank") } } } }
            for ((shelf, some) in shelves) {
                item(key = "h-$shelf") { Head(shelfName(shelf)) }
                items(some, key = { it.sku }) { ware ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { open = ware }.padding(horizontal = 4.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        face(ware, 44.dp)
                        Column(Modifier.weight(1f)) { Text(wareName(ware), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (ware.note.isNotEmpty()) Text(wareNote(ware.note), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        val mine = owned(ware)
                        Text(if (mine) tr("Есть", "Yours", "Бар") else grouped(ware.price), Modifier.clip(CircleShape).background(if (mine) p.soft else p.tint).padding(horizontal = 12.dp, vertical = 7.dp), color = if (mine) p.muted else p.accentText, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
    open?.let { ware -> Sheet(wareName(ware), { open = null }) {
        val sum = store.balance
        val short = if (sum == null) 0L else ware.price - sum
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { face(ware, 60.dp); Column(Modifier.weight(1f)) { Text(if (owned(ware)) tr("Уже у вас", "Already yours", "Сізде бар") else vubles(ware.price), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold); Text(wareNote(ware.note), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp) } }
        if (owned(ware)) return@Sheet
        Text(when { onSignIn != null -> tr("Для покупки нужен аккаунт.", "Buying needs an account.", "Сатып алу үшін аккаунт керек."); short > 0 -> tr("Не хватает: ", "You are short of ", "Жетпейді: ") + vubles(short); else -> tr("Покупка подтверждается на странице магазина.", "The purchase is confirmed on the page of the shop.", "Сатып алу дүкен бетінде расталады.") }, Modifier.padding(top = 14.dp), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        MainButton(when { onSignIn != null -> tr("Войти", "Sign in", "Кіру"); short > 0 -> tr("Пополнить кошелёк", "Top up the wallet", "Әмиянды толтыру"); else -> tr("Перейти к покупке", "Go to the purchase", "Сатып алуға өту") }, Modifier.padding(top = 16.dp).fillMaxWidth()) {
            open = null
            if (onSignIn != null) onSignIn() else host.open(if (short > 0) BANK_PAGE else SHOP_PAGE)
        }
    } }
}
