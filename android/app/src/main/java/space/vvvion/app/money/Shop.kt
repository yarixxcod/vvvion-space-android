package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.style.TextAlign

/** What the shop shows: everything, or one shelf. "ai" of the chips is the limits, "look" the characters. */
private fun chips() = listOf("" to tr("Все", "All", "Бәрі"), "subs" to tr("Подписки", "Subscriptions", "Жазылымдар"), "storage" to tr("Диск", "Disk", "Диск"), "ai" to tr("ИИ", "AI", "ЖИ"), "look" to tr("Персонажи", "Characters", "Кейіпкерлер"), "food" to tr("Еда", "Food", "Тағам"))
private const val LOOKS_SHOWN = 3
/** Cards of a full list in rows of [most]. The last rows share what is left, and no card stands alone with a hole beside it: 13 by three is 3, 3, 3, 2, 2. */
internal fun <T> evenRows(all: List<T>, most: Int): List<List<T>> {
    if (all.isEmpty()) return emptyList()
    val rows = (all.size + most - 1) / most; val least = all.size / rows; val longer = all.size % rows
    var at = 0
    return List(rows) { row -> val size = least + if (row < longer) 1 else 0; all.subList(at, at + size).also { at += size } }
}
private fun wareName(ware: Ware) = when (ware.sku) { "mega" -> tr("Мегадиск", "Megadisk", "Мегадиск"); "boost" -> tr("Дополнительный лимит ИИ", "Extra AI limit", "ЖИ қосымша лимиті"); "disk" -> tr("Доп. место", "More space", "Қосымша орын"); else -> ware.title }
/** The server writes the notes in Russian; the units are few. */
internal fun wareNote(note: String): String = if (chatLang() == "ru") note else listOf("запросов и" to tr("", "requests and", "сұрау және"), "тыс. токенов на 24 часа" to tr("", "K tokens for 24 hours", "мың токен, 24 сағатқа"), "дней" to tr("", "days", "күн"), "ГБ" to tr("", "GB", "ГБ"), "МБ" to tr("", "MB", "МБ")).fold(note) { text, (from, to) -> text.replace(from, to) }
private fun wareIcon(ware: Ware) = when (ware.sku) { "premium" -> Icons.Spark; "vpn" -> Lucide.Shield; "mega", "disk" -> Lucide.Drive; "boost" -> Lucide.Brain; else -> if (ware.persona != null) Lucide.Person else Lucide.Bag }
private fun wareHue(ware: Ware) = when (ware.sku) { "premium" -> Hue.Violet; "vpn" -> Hue.Green; "mega" -> Hue.Blue; "disk" -> Hue.Amber; "boost" -> Hue.Rose; else -> Hue.Violet }
private fun shelfName(shelf: String) = when (shelf) { "subs" -> tr("Подписки", "Subscriptions", "Жазылымдар"); "storage" -> tr("Место для файлов", "Space for files", "Файлдарға орын"); "ai" -> tr("Для ИИ", "For the AI", "ЖИ үшін"); "food" -> tr("Еда для виона", "Food for the vion", "Вионға тағам"); "look" -> tr("Персонажи ИИ", "AI characters", "ЖИ кейіпкерлері"); else -> tr("Другое", "Other", "Басқа") }
/** What the thing gives, for the sheet of the purchase. */
private fun gives(ware: Ware): List<String> = when (ware.sku) {
    "premium" -> listOf(tr("Все модели ИИ, включая самые сильные", "Every AI model, the strongest included", "Ең күштілерін қоса, барлық ЖИ модельдері"), tr("Больше запросов в сутки", "More requests a day", "Тәулігіне көбірек сұрау"), tr("Доступ к API для своих программ", "The API for your own programs", "Өз бағдарламаларыңызға API"))
    "vpn" -> listOf(tr("VVVion Connect на телефоне и компьютере", "VVVion Connect on the phone and the computer", "Телефон мен компьютердегі VVVion Connect"), tr("Подписка появится в Connect сама", "The subscription appears in Connect by itself", "Жазылым Connect ішінде өзі пайда болады"))
    "mega" -> listOf(tr("2 ГБ для любых файлов", "2 GB for any files", "Кез келген файлға 2 ГБ"), tr("Своя музыка в Слушальне", "Your own music in the player", "Тыңдауда өз музыкаңыз"))
    "disk" -> listOf(tr("Место прибавится навсегда", "The space is added for good", "Орын біржола қосылады"))
    "boost" -> listOf(tr("Начнёт действовать сразу", "Works at once", "Бірден іске қосылады"), tr("Работает и у моделей Premium, если подписка есть", "Counts for Premium models too, with the subscription", "Жазылым болса, Premium модельдеріне де жарайды"))
    else -> if (ware.persona != null) listOf(tr("Персонаж останется у вас навсегда", "The character stays with you for good", "Кейіпкер сізде біржола қалады"), tr("Выбирается в ИИ-чате, в меню модели", "Chosen in the AI chat, in the menu of the model", "ЖИ чатында, модель мәзірінде таңдалады")) else emptyList()
}
/** Where the thing that is already bought is used. */
private fun shopPlace(ware: Ware): Pair<String, String>? = when (ware.sku) {
    "vpn" -> tr("Открыть Connect", "Open Connect", "Connect ашу") to "connect"
    "mega", "disk" -> tr("Открыть Хранилище", "Open the storage", "Қойманы ашу") to "disk"
    "premium", "boost" -> tr("Открыть ИИ-чат", "Open the AI chat", "ЖИ чатын ашу") to "ai"
    else -> null
}
/** "+200 запросов и +1000 тыс. токенов на 24 часа" as two chips: "+200 запросов", "+1 млн токенов · 24 ч". */
internal fun boostParts(note: String): List<String> {
    val (asks, thousands) = Regex("^\\+(\\d+) запросов и \\+(\\d+) тыс\\. токенов на 24 часа$").find(note.trim())?.destructured ?: return listOf(wareNote(note)).filter { it.isNotBlank() }
    val many = thousands.toLong(); val whole = many >= 1_000 && many % 1_000 == 0L
    return listOf("+$asks " + tr("запросов", "requests", "сұрау"), "+" + (if (whole) "${many / 1_000} " + tr("млн", "M", "млн") else "$many " + tr("тыс.", "K", "мың")) + " " + tr("токенов · 24 ч", "tokens · 24 h", "токен · 24 сағ"))
}

@Composable
internal fun ShopScreen(store: MoneyStore, pet: PetStore, roles: List<AiRole>, menus: Menus, low: Dp, /** Null: signed in. */ onSignIn: (() -> Unit)?, /** The character that is already here answers in the chat. */ onTalk: (String) -> Unit = { }, /** Something was bought. */ onBought: (Ware) -> Unit = { }) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var open by remember { mutableStateOf<Ware?>(null) }
    var done by remember { mutableStateOf<Ware?>(null) }
    var eat by remember { mutableStateOf<Ware?>(null) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(shown) { if (shown) { store.loadShop(); if (onSignIn == null) pet.load() } }
    LaunchedEffect(store.shelf) { list.scrollToItem(0) }
    fun owned(ware: Ware) = ware.persona != null && (ware.price == 0L || roles.any { it.id == ware.persona && it.open })
    fun until(ware: Ware) = store.mine[ware.sku]
    @Composable fun face(ware: Ware, size: Dp) {
        val role = roles.firstOrNull { it.id == ware.persona && it.face.isNotEmpty() }
        val loader = LocalPictures.current
        if (role != null && loader != null) AsyncImage(LocalWire.current.picture(role.face), null, loader, Modifier.size(size).clip(CircleShape).background(p.soft), contentScale = ContentScale.Crop) else Mark(wareIcon(ware), wareHue(ware).ink(p), size, round = ware.persona != null)
    }
    Refreshable({ store.loadShop() }, Modifier.fillMaxSize()) {
        val wares = store.wares
        if (wares == null) {
            if (store.waresProblem != null) Hint(tr("Магазин не загрузился", "The shop did not load", "Дүкен жүктелмеді"), store.waresProblem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.loadShop() } }
            else Box(Modifier.align(Alignment.Center)) { Spinner(30.dp) }
            return@Refreshable
        }
        val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
        // What can still be bought goes first. Characters that are all here already stand under the food.
        val shelves = remember(wares, roles) {
            val sold = wares.filter { it.shelf == "look" }.all(::owned)
            val order = if (sold) listOf("subs", "storage", "ai", "food", "look") else listOf("subs", "storage", "ai", "look", "food")
            wares.groupBy { it.shelf }.mapValues { (shelf, some) -> if (shelf == "look") some.sortedBy(::owned) else some }.toList().sortedBy { (shelf, _) -> order.indexOf(shelf).let { if (it < 0) 9 else it } }
        }
        val chips = chips().filter { (id, _) -> id.isEmpty() || shelves.any { it.first == id } }
        val now = store.shelf.takeIf { some -> chips.any { it.first == some } }.orEmpty()
        LazyColumn(Modifier.fillMaxSize().softTop(), list, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            store.balance?.let { sum -> item(key = "sum") {
                val shape = RoundedCornerShape(24.dp)
                Row(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(p.elev, p.elev, lerp(p.elev, p.fg, .2f)))).border(1.dp, p.line, shape).clickable(role = Role.Button) { menus.go("bank") }.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(15.dp)), Alignment.Center) { Glyph(Lucide.Bank, 23.dp, p.fg) }
                    Column(Modifier.weight(1f)) { CoinText(coins(sum), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1); Text(tr("Вублей в кошельке", "Vubles in the wallet", "Әмияндағы вубль"), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Row(Modifier.height(48.dp).clip(CircleShape).background(p.fg).clickable(role = Role.Button) { store.sheet = "topup" }.padding(horizontal = 16.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Glyph(Icons.Plus, 18.dp, p.bg); Text(tr("Пополнить", "Top up", "Толтыру"), color = p.bg, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                }
            } }
            store.bill?.let { bill -> item(key = "bill") { BillCard(store, bill) } }
            item(key = "chips") { ShopChips(chips, now) { store.shelf = it } }
            for ((shelf, some) in shelves) {
                if (now.isNotEmpty() && shelf != now) continue
                val whole = now == shelf
                val columns = if (shelf == "food") if (wide) 6 else 3 else if (wide) 4 else 2
                item(key = "h-$shelf") { PartHead(shelfName(shelf)) { if (!whole && (shelf == "food" && some.size > columns || shelf == "look" && some.size > LOOKS_SHOWN)) AllOf(some.size) { store.shelf = shelf } } }
                when (shelf) {
                    "subs", "storage" -> items(evenRows(some, columns), key = { it.first().sku }) { row -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                        for (ware in row) WareCard(ware, until(ware), { face(ware, 46.dp) }, Modifier.weight(1f)) { open = ware }
                    } }
                    "food" -> items(if (whole) evenRows(some, columns) else listOf(some.take(columns)), key = { it.first().sku }) { row -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                        for (ware in row) FoodCard(ware, pet.now?.foods?.firstOrNull { "food:${it.id}" == ware.sku }?.count ?: 0, Modifier.weight(1f)) { if (onSignIn != null) onSignIn() else eat = ware }
                    } }
                    "ai" -> items(some, key = { it.sku }) { ware -> Column(Modifier.fillMaxWidth().glowing(p, wareHue(ware).ink(p), .2f).clickable(role = Role.Button) { open = ware }.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                        // On a narrow phone the price stands under the name: beside it both would break.
                        val slim = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 380 || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { face(ware, 46.dp); Column(Modifier.weight(1f)) { Text(wareName(ware), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold); if (slim) Price(ware.price) }; if (!slim) Price(ware.price) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (part in boostParts(ware.note)) Tag(part, p.muted) }
                    } }
                    else -> item(key = "l-$shelf") { Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(6.dp)) {
                        val rows = if (whole) some else some.take(LOOKS_SHOWN)
                        for ((at, ware) in rows.withIndex()) {
                            if (at > 0) Box(Modifier.padding(start = 66.dp, end = 10.dp).fillMaxWidth().height(1.dp).background(p.hair))
                            Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { open = ware }.padding(horizontal = 8.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                face(ware, 46.dp)
                                Column(Modifier.weight(1f)) { Text(wareName(ware), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (ware.note.isNotEmpty()) Text(wareNote(ware.note), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                                if (owned(ware)) Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Glyph(Icons.Check, 16.dp, p.ok); Text(tr("Активен", "Active", "Белсенді"), color = p.ok, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) } else Price(ware.price)
                            }
                        }
                    } }
                }
            }
        }
    }
    open?.let { ware -> Sheet(null, { open = null }) {
        val sum = store.balance
        val short = if (sum == null) 0L else ware.price - sum
        val paid = until(ware)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { face(ware, 64.dp); Column(Modifier.weight(1f)) { Text(wareName(ware), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold); Text(boostParts(ware.note).joinToString(", "), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp) } }
        Column(Modifier.padding(top = 14.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (line in gives(ware)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Glyph(Icons.Check, 18.dp, p.ok, Modifier.padding(top = 2.dp)); Text(line, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 21.sp) } }
        if (paid != null) Tag(tr("Оплачено до ", "Paid until ", "Төленген мерзімі ") + dateWord(paid), p.ok, Modifier.padding(top = 12.dp))
        if (owned(ware)) { MainButton(tr("Открыть чат", "Open the chat", "Чатты ашу"), Modifier.padding(top = 16.dp).fillMaxWidth()) { open = null; onTalk(ware.persona.orEmpty()) }; return@Sheet }
        // What is already paid is used first and paid for again second.
        val place = shopPlace(ware)
        if (paid != null && place != null) MainButton(place.first, Modifier.padding(top = 16.dp).fillMaxWidth()) { open = null; if (place.second == "connect") menus.connect() else menus.go(place.second) }
        val needsMail = !store.verified && ware.sku in setOf("premium", "vpn", "mega")
        Text(when { onSignIn != null -> tr("Для покупки нужен аккаунт.", "Buying needs an account.", "Сатып алу үшін аккаунт керек."); needsMail -> tr("Сначала подтвердите почту: Профиль, Данные и безопасность.", "Confirm the email first: Profile, Details and security.", "Алдымен поштаны растаңыз: Профиль, Деректер және қауіпсіздік."); short > 0 -> tr("Не хватает: ", "You are short of ", "Жетпейді: ") + vubles(short); else -> tr("После покупки останется ", "After the purchase you will have ", "Сатып алған соң қалады: ") + vubles((sum ?: 0) - ware.price) }, Modifier.padding(top = 14.dp), color = if (short > 0 || needsMail) p.danger else p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        MainButton(when { onSignIn != null -> tr("Войти", "Sign in", "Кіру"); short > 0 -> tr("Пополнить кошелёк", "Top up the wallet", "Әмиянды толтыру"); store.busy -> tr("Покупаю…", "Buying…", "Сатып алынуда…"); paid != null -> tr("Продлить за ", "Renew for ", "Ұзарту: ") + coins(ware.price); else -> tr("Купить за ", "Buy for ", "Сатып алу: ") + coins(ware.price) }, Modifier.padding(top = if (paid != null) 10.dp else 16.dp).fillMaxWidth(), enabled = !store.busy && !needsMail, quiet = paid != null) {
            when { onSignIn != null -> { open = null; onSignIn() }; short > 0 -> { open = null; store.sheet = "topup" }; else -> store.buy(ware) { open = null; done = ware; onBought(ware) } }
        }
    } }
    done?.let { ware -> Sheet(null, { done = null }) { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Mark(Icons.Check, p.ok, 72.dp, round = true)
        Text(tr("Готово: ", "Done: ", "Дайын: ") + wareName(ware), Modifier.padding(top = 6.dp), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        until(ware)?.let { Text(tr("Действует до ", "Works until ", "Мерзімі: ") + dateWord(it), color = p.muted) }
        MainButton(if (ware.persona != null) tr("Открыть чат", "Open the chat", "Чатты ашу") else shopPlace(ware)?.first ?: tr("Открыть ИИ-чат", "Open the AI chat", "ЖИ чатын ашу"), Modifier.padding(top = 10.dp).fillMaxWidth()) { done = null; val to = shopPlace(ware)?.second ?: "ai"; if (ware.persona != null) onTalk(ware.persona.orEmpty()) else if (to == "connect") menus.connect() else menus.go(to) }
        MainButton(tr("Остаться в магазине", "Stay in the shop", "Дүкенде қалу"), Modifier.fillMaxWidth(), quiet = true) { done = null }
    } } }
    eat?.let { ware ->
        val id = ware.sku.removePrefix("food:"); val own = pet.now?.foods?.firstOrNull { it.id == id }
        FoodSheet(store, Food(id, ware.price, own?.joy ?: Regex("\\d+").find(ware.note)?.value?.toIntOrNull() ?: 0, own?.count ?: 0), pet.now?.favorite == id, store.balance ?: 0, { eat = null; store.sheet = "topup" }, { pet.refresh() }) { eat = null }
    }
    MoneySheets(store, menus)
}
/** The shelves as chips; the row goes under the edge of the screen, so that it is seen that it scrolls. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ShopChips(all: List<Pair<String, String>>, now: String, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    val at = rememberScrollState()
    val seen = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(now) { seen.bringIntoView() }
    Row(Modifier.fillMaxWidth().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); if (at.canScrollForward) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - 48.dp.toPx(), size.width), blendMode = BlendMode.DstIn) }.horizontalScroll(at), Arrangement.spacedBy(8.dp)) { for ((id, name) in all) { val on = id == now
        Box(Modifier.then(if (on) Modifier.bringIntoViewRequester(seen) else Modifier).height(44.dp).clip(CircleShape).background(if (on) p.fg else p.elev).border(1.dp, if (on) Color.Transparent else p.line, CircleShape).clickable(role = Role.Tab) { onPick(id) }.semantics { selected = on }.padding(horizontal = 16.dp), Alignment.Center) { Text(name, color = if (on) p.bg else p.fg, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
    } }
}
@Composable
private fun AllOf(count: Int, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(start = 12.dp, end = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Text(tr("Все", "All", "Бәрі") + if (count > 0) " $count" else "", color = p.muted, fontSize = 15.sp, lineHeight = 20.sp); Glyph(Lucide.Next, 17.dp, p.muted) }
}
@Composable
private fun FoodCard(ware: Ware, count: Int, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val id = ware.sku.removePrefix("food:")
    Box(modifier.fillMaxHeight().plate(p, round = 24.dp).clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
            FoodPicture(id, 74.dp)
            Box(Modifier.heightIn(min = 20.dp), Alignment.Center) { Text(foodTitle(id), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2) }
            Price(ware.price)
        }
        if (count > 0) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { Tag("×$count", p.muted) }
    }
}
/** The price with the coin. [term]: what it is paid for, "/ мес". */
@Composable
private fun Price(value: Long, term: String = "") {
    val p = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { CoinText(coins(value), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1); if (term.isNotEmpty()) Text(term, color = p.muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1) }
}
/** A card lit by the colour of its shelf. */
private fun Modifier.glowing(p: ChatPalette, ink: Color, strength: Float): Modifier {
    val shape = RoundedCornerShape(24.dp)
    return clip(shape).background(Brush.linearGradient(listOf(lerp(p.elev, ink, strength), lerp(p.elev, ink, strength * .3f)))).border(1.dp, if (strength > .1f) ink.copy(alpha = .34f) else p.line, shape)
}
/** What is already paid for speaks of its date, what is not of its price: nothing here looks as if it has to be bought again. */
@Composable
private fun WareCard(ware: Ware, until: Long?, face: @Composable () -> Unit, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val ink = wareHue(ware).ink(p)
    val month = tr("/ мес", "/ mo", "/ ай")
    Column(modifier.fillMaxHeight().glowing(p, ink, if (until != null || ware.sku == "premium") .18f else .07f).clickable(role = Role.Button, onClick = onClick).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) { face(); when {
            until != null -> Tag(if (ware.sku == "mega") tr("Активен", "Active", "Белсенді") else tr("Активна", "Active", "Белсенді"), p.ok)
            ware.sku == "premium" -> Tag(tr("Хит", "Hit", "Хит"), ink)
            ware.sku == "disk" -> Regex("\\+\\d+ МБ").find(ware.note)?.let { Tag(wareNote(it.value), ink) }
        } }
        Column(Modifier.weight(1f)) {
            Text(wareName(ware), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (until != null) CoinText(tr("до ", "until ", "мерзімі ") + dateWord(until) + "\n" + coins(ware.price) + "\u00a0" + month.replace(' ', '\u00a0'), color = p.muted, fontSize = 13.sp, lineHeight = 19.sp)
            else Text(if (ware.sku == "disk") wareNote(ware.note).let { if ("навсегда" in it) it else it + tr(" навсегда", " for good", " біржола") } else wareNote(ware.note), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (until == null) Price(ware.price, if (ware.sku == "disk") "" else month)
        else if (ware.shelf == "subs") Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(tr("Управлять", "Manage", "Басқару"), fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1); Glyph(Lucide.Next, 17.dp, p.muted) }
        }
    }
}
