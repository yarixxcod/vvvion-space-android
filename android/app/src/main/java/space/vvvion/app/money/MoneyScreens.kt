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
import androidx.compose.ui.graphics.Color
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

private fun trimmed(value: Double) = sumText(value).removeSuffix(",00").removeSuffix(".00")
private fun dateWord(at: Long) = SimpleDateFormat("d MMMM", Locale(chatLang())).format(Date(at))

/** The wallet: how much there is, what came and went, the code for friends and the field for a code. */
@Composable
internal fun WalletScreen(store: MoneyStore, menus: Menus, low: Dp) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var way by remember { mutableStateOf("all") }
    LaunchedEffect(shown) { if (shown) { store.loadPurse(); store.resume(); store.checkBill() } }
    Refreshable({ store.loadPurse(); store.checkBill() }, Modifier.fillMaxSize()) {
        val purse = store.purse
        if (purse == null) {
            if (store.purseProblem != null) Hint(tr("Кошелёк не загрузился", "The wallet did not load", "Әмиян жүктелмеді"), store.purseProblem, Modifier.align(Alignment.Center), tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.loadPurse() } }
            else Box(Modifier.align(Alignment.Center)) { Spinner(30.dp) }
            return@Refreshable
        }
        val days = remember(purse, way) { purse.history.filter { way == "all" || it.out == (way == "out") }.groupBy { dayKey(it.at) }.toList() }
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "sum") { Column(Modifier.fillMaxWidth().plate(p, p.accent, 30.dp).padding(20.dp), Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Баланс", "Balance", "Баланс"), Modifier.weight(1f), color = p.muted, fontSize = 15.sp, lineHeight = 20.sp)
                    if (purse.number.isNotEmpty()) Text("№ " + purse.number.chunked(4).joinToString(" "), Modifier.clip(CircleShape).clickable(role = Role.Button) { copyText(context, purse.number) }.semantics { contentDescription = tr("Номер кошелька, скопировать", "The number of the wallet, copy", "Әмиян нөмірі, көшіру") }.padding(horizontal = 8.dp, vertical = 4.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
                }
                Text(vubles(purse.balance), fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold)
                if (purse.rate > 0) Text("≈ " + sumText(purse.balance / purse.rate) + " ₽ · 1 ₽ = " + trimmed(purse.rate) + tr(" вуб.", " vub.", " вуб."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                Row(Modifier.padding(top = 14.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    IconButton(Icons.Plus, tr("Пополнить", "Top up", "Толтыру"), Modifier.weight(1f)) { store.sheet = "topup" }
                    IconButton(Lucide.Away, tr("Перевести", "Send", "Аудару"), Modifier.weight(1f), quiet = true) { store.sheet = "send" }
                }
            } }
            store.bill?.let { bill -> item(key = "bill") { BillCard(store, bill) } }
            purse.bonus?.let { bonus -> item(key = "bonus") { Row(Modifier.fillMaxWidth().plate(p, p.ok, 22.dp).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Mark(Lucide.Gift, p.ok); Column(Modifier.weight(1f)) { Text(tr("Промокод ", "Promo code ", "Промокод ") + bonus.code + ": +${bonus.percent}%", fontWeight = FontWeight.SemiBold, lineHeight = 21.sp); Text(bonusNote(bonus), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
            } } }
            item(key = "doors") { Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                Door(Lucide.Bag, tr("Магазин", "Shop", "Дүкен"), tr("Подписки, место", "Subscriptions, space", "Жазылымдар, орын"), Lucide.Next, Modifier.weight(1f)) { menus.go("shop") }
                if (purse.code != null) Door(Lucide.Gift, tr("Код для друзей", "Code for friends", "Достарға код"), purse.code, Icons.Copy, Modifier.weight(1f)) { copyText(context, purse.code) }
            } }
            item(key = "code") { CodeField(store) }
            item(key = "loan") { purse.loan.let { loan -> Column(Modifier.fillMaxWidth().plate(p, round = 22.dp).padding(5.dp)) {
                PlateRow(Lucide.Undo, if (loan == null) tr("Взять в долг", "Borrow", "Қарызға алу") else tr("Долг: ", "Debt: ", "Қарыз: ") + vubles(loan.left), if (loan == null) tr("500, 1000 или 2000 вублей", "500, 1000 or 2000 vubles", "500, 1000 немесе 2000 вубль") else tr("Вернуть до ", "Return by ", "Қайтару мерзімі: ") + dateWord(loan.due), if (loan != null && loan.due < System.currentTimeMillis()) p.danger else p.accentText) { store.sheet = "loan" }
            } } }
            item(key = "history") {
                Column { PartHead(tr("Операции за 30 дней", "The last 30 days", "Соңғы 30 күн")) { Tag("+" + grouped(purse.history.filter { !it.out }.sumOf { it.amount }), p.ok); Tag("−" + grouped(purse.history.filter { it.out }.sumOf { it.amount }), p.danger) }
                    SlidingTabs(listOf("all" to tr("Все", "All", "Барлығы"), "in" to tr("Поступления", "Received", "Түсімдер"), "out" to tr("Списания", "Spent", "Шығындар")), way, Modifier.fillMaxWidth().padding(top = 8.dp)) { way = it } }
            }
            if (days.isEmpty()) item(key = "none") { Hint(null, tr("Операций пока нет", "Nothing here yet", "Әзірге операция жоқ")) }
            for ((key, rows) in days) {
                item(key = "d$key") { Text(dayName(rows.first().at), Modifier.padding(start = 4.dp, top = 6.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
                item(key = "c$key") { Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(horizontal = 14.dp, vertical = 6.dp)) { for (row in rows) Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp).semantics(true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Mark(if (row.out) Lucide.Away else Lucide.Fetch, if (row.out) p.danger else p.ok, 42.dp, round = true)
                    Column(Modifier.weight(1f)) { Text(row.title.ifEmpty { if (row.out) tr("Списание", "Payment", "Шығын") else tr("Поступление", "Income", "Түсім") }, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(clock(row.at), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
                    Text((if (row.out) "−" else "+") + grouped(row.amount), color = if (row.out) p.fg else p.ok, fontWeight = FontWeight.SemiBold)
                } } }
            }
        }
    }
    MoneySheets(store, menus)
}
private fun bonusNote(bonus: Bonus) = tr("Добавится к следующему пополнению", "Will be added to the next top-up", "Келесі толтыруға қосылады") + if (bonus.minRub > 0) tr(" от ${bonus.minRub} ₽", " from ${bonus.minRub} ₽", ", ${bonus.minRub} ₽ бастап") else ""

@Composable
private fun Door(icon: ImageVector, title: String, note: String, end: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.fillMaxHeight().plate(p, round = 22.dp).clickable(role = Role.Button, onClick = onClick).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Mark(icon, p.accentText, 40.dp); Glyph(end, 17.dp, p.faint) }
        Column { Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** One field for a promo code and for the code of a friend. */
@Composable
internal fun CodeField(store: MoneyStore, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    var code by remember { mutableStateOf("") }
    var said by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    fun use() { if (code.trim().length >= 3) store.act("code", "code" to code.trim(), fail = { said = false to it }) { said = true to it.optString("text"); code = "" } }
    Column(modifier.fillMaxWidth().plate(p, round = 22.dp).padding(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(Lucide.Ticket, 21.dp, p.accentText); Field(code, { code = it.take(40); said = null }, tr("Промокод или код друга", "Promo code or a friend's code", "Промокод не дос коды"), Modifier.weight(1f), capital = false) }
            MainButton(tr("Применить", "Apply", "Қолдану"), enabled = !store.busy && code.trim().length >= 3, onClick = ::use)
        }
        said?.let { (good, text) -> Text(text, Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), color = if (good) p.ok else p.danger, fontSize = 14.sp, lineHeight = 19.sp) }
    }
}

@Composable
private fun BillCard(store: MoneyStore, bill: Bill) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val live = LocalShown.current
    LaunchedEffect(bill.id, bill.state, live) { while (live && bill.state == "pending") { delay(5_000); store.checkBill() } }
    val paid = bill.state == "paid"
    Column(Modifier.fillMaxWidth().plate(p, if (paid) p.ok else p.accent, 22.dp).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (bill.state == "pending") Spinner(34.dp) else Mark(if (paid) Icons.Check else Lucide.Info, if (paid) p.ok else p.danger)
            Column(Modifier.weight(1f)) {
                Text(when (bill.state) { "paid" -> tr("Зачислено: ", "Received: ", "Түсті: ") + vubles(bill.vubli); "pending" -> tr("Жду оплату: ", "Waiting for the payment: ", "Төлем күтілуде: ") + "${bill.rub} ₽"; "expired" -> tr("Счёт устарел", "The bill has expired", "Шот ескірді"); else -> tr("Счёт закрыт", "The bill is closed", "Шот жабылды") }, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
                if (bill.state == "pending") Text(tr("Вубли придут сами, окно можно закрыть", "The vubles will come by themselves, you may close this", "Вубль өзі түседі, терезені жабуға болады"), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        if (bill.state == "pending") Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            if (bill.link.isNotEmpty()) MainButton(tr("Открыть оплату", "Open the payment", "Төлемді ашу"), Modifier.weight(1f)) { openAddress(context, bill.link, known = true) }
            MainButton(tr("Отменить", "Cancel", "Бас тарту"), Modifier.weight(1f), quiet = true) { store.dropBill() }
        } else MainButton(tr("Хорошо", "Done", "Жарайды"), Modifier.fillMaxWidth(), quiet = true) { store.dropBill() }
    }
}

/** The sheets over the wallet and the shop. */
@Composable
internal fun MoneySheets(store: MoneyStore, menus: Menus) {
    LaunchedEffect(store.sheet) { if (store.sheet.isNotEmpty() && store.purse?.top == null) store.loadPurse() }
    fun close() { store.sheet = "" }
    when (store.sheet) {
        "topup" -> TopUpSheet(store, ::close)
        "send" -> SendSheet(store, ::close)
        "loan" -> LoanSheet(store, ::close)
    }
}
@Composable
private fun TopUpSheet(store: MoneyStore, onClose: () -> Unit) = Sheet(tr("Пополнить кошелёк", "Top up the wallet", "Әмиянды толтыру"), onClose) {
    val p = LocalPalette.current
    val purse = store.purse
    val top = purse?.top
    var own by remember { mutableStateOf("") }
    var picked by remember { mutableIntStateOf(0) }
    LaunchedEffect(top) { if (top != null && picked == 0) picked = (top.packs.firstOrNull { it.popular } ?: top.packs.getOrNull(1) ?: top.packs.firstOrNull())?.rub ?: 0 }
    LaunchedEffect(store.bill?.id) { if (store.bill?.state == "pending" && store.sheet == "topup" && store.busy) onClose() }
    if (top == null) { if (store.purseProblem != null) Hint(null, store.purseProblem) else Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { Spinner(30.dp) }; return@Sheet }
    if (!top.ready) { Hint(tr("Пополнение сейчас выключено", "Top-ups are off now", "Толтыру қазір өшірулі"), tr("Попробуйте позже. Вубли можно заработать в играх и за приглашения друзей.", "Try later. Vubles can be earned in games and for inviting friends.", "Кейінірек көріңіз. Вубльді ойындарда және достарды шақырып табуға болады.")); return@Sheet }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        for (pair in top.packs.chunked(2)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
            for (pack in pair) { val on = own.isEmpty() && picked == pack.rub
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(if (on) p.tint else p.soft).border(1.dp, if (on) p.accent else Color.Transparent, RoundedCornerShape(20.dp)).clickable(role = Role.RadioButton) { picked = pack.rub; own = "" }.semantics { selected = on }.padding(14.dp), Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("${grouped(pack.rub.toLong())} ₽", fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold); if (pack.bonus > 0) Text("+${pack.bonus}%", color = p.ok, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    Text(vubles(pack.vubli), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
                } }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
        Line(tr("Своя сумма, от ${top.least} до ${grouped(top.most.toLong())} ₽", "Your own sum, ${top.least} to ${grouped(top.most.toLong())} ₽", "Өз сомаңыз, ${top.least} – ${grouped(top.most.toLong())} ₽"), own, kind = KeyboardType.Number) { own = it.filter(Char::isDigit).take(6) }
        val rub = if (own.isEmpty()) picked else own.toIntOrNull() ?: 0
        val good = rub in top.least..top.most
        val gives = if (own.isEmpty()) top.packs.firstOrNull { it.rub == rub }?.vubli ?: 0 else top.vubli(rub)
        val bonus = purse.bonus?.takeIf { rub >= it.minRub }
        purse.bonus?.let { Tag(tr("Промокод ", "Promo code ", "Промокод ") + "${it.code}: +${it.percent}%" + if (bonus == null) tr(" от ${it.minRub} ₽", " from ${it.minRub} ₽", ", ${it.minRub} ₽ бастап") else "", if (bonus != null) p.ok else p.muted) }
        MainButton(if (store.busy) tr("Готовлю счёт…", "Preparing the bill…", "Шот дайындалуда…") else if (!good) tr("Выберите сумму", "Choose a sum", "Соманы таңдаңыз") else tr("Получить ", "Get ", "Алу: ") + vubles(gives + if (bonus == null) 0 else gives * bonus.percent / 100), Modifier.fillMaxWidth(), enabled = good && !store.busy) { store.topUp(rub) }
        Text(tr("Оплата откроется в CryptoBot. Когда деньги придут, баланс обновится сам.", "The payment opens in CryptoBot. The balance changes by itself once the money comes.", "Төлем CryptoBot ішінде ашылады. Ақша түскенде баланс өзі жаңарады."), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        CodeField(store)
    }
}
@Composable
private fun SendSheet(store: MoneyStore, onClose: () -> Unit) = Sheet(tr("Перевести", "Send", "Аудару"), onClose, scroll = false) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val wire = LocalWire.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Person>?>(null) }
    var who by remember { mutableStateOf<Person?>(null) }
    var sum by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val free = store.purse?.free ?: 0
    fun person(row: JSONObject) = Person(row.optString("id"), row.text("name").orEmpty(), row.text("image"), row.text("handle").orEmpty())
    LaunchedEffect(query) {
        val words = query.trim()
        found = null
        if (words.length < 2) return@LaunchedEffect
        delay(300)
        val digits = words.filter(Char::isDigit)
        try {
            found = if (digits.length in setOf(8, 16) && words.all { it.isDigit() || it == ' ' }) listOfNotNull(wire.post("/bank", body("action" to "owner", "number" to digits)).optJSONObject("person")?.let(::person))
                else wire.post("/bank", body("action" to "find", "query" to words)).optJSONArray("people").each(::person)
        } catch (error: WireError) { found = emptyList(); if (error.status == 0) context.toast(error.message.orEmpty()) }
    }
    val chosen = who
    if (chosen == null) {
        Row(Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(p.soft).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(Lucide.Find, 18.dp, p.muted); Field(query, { query = it.take(80) }, tr("Имя, @ник или номер кошелька", "Name, @handle or wallet number", "Аты, @лақап аты не әмиян нөмірі"), Modifier.weight(1f), capital = false) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 420.dp).padding(top = 8.dp)) {
            val rows = found
            if (rows == null) item { Hint(null, if (query.trim().length < 2) tr("Найдите, кому перевести", "Find who to send to", "Кімге аударатыныңызды табыңыз") else tr("Ищу…", "Searching…", "Іздеуде…")) }
            else if (rows.isEmpty()) item { Hint(null, tr("Никого не нашлось", "Nobody found", "Ешкім табылмады")) }
            else items(rows, key = { it.id }) { row -> Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { who = row }.padding(horizontal = 6.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Face(row.name.ifEmpty { "V" }, row.image, 44.dp, id = row.id); Column(Modifier.weight(1f)) { Text(row.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (row.relation.isNotEmpty()) Text("@" + row.relation.removePrefix("@"), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp) } } }
        }
        return@Sheet
    }
    val amount = sum.toLongOrNull() ?: 0
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.soft).padding(start = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Face(chosen.name.ifEmpty { "V" }, chosen.image, 44.dp, id = chosen.id); Text(chosen.name, Modifier.weight(1f).padding(vertical = 14.dp), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); RoundButton(Icons.Close, tr("Выбрать другого", "Choose another", "Басқасын таңдау"), { who = null }) }
        Line(tr("Сколько вублей", "How many vubles", "Қанша вубль"), sum, kind = KeyboardType.Number) { sum = it.filter(Char::isDigit).take(6) }
        Line(tr("Сообщение", "Message", "Хабарлама"), note, tr("Необязательно", "Optional", "Міндетті емес")) { note = it.take(120) }
        Text(if (amount > free) tr("Можно перевести не больше ", "You can send up to ", "Ең көбі ") + vubles(free) else tr("Доступно: ", "Available: ", "Қолжетімді: ") + vubles(free), Modifier.padding(horizontal = 12.dp), color = if (amount > free) p.danger else p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        MainButton(if (amount > 0) tr("Перевести ", "Send ", "Аудару: ") + vubles(amount) else tr("Перевести", "Send", "Аудару"), Modifier.padding(top = 10.dp).fillMaxWidth(), enabled = !store.busy && amount in 1..free) { store.act("send", "toId" to chosen.id, "amount" to amount, "note" to note.trim(), said = tr("Переведено", "Sent", "Аударылды")) { onClose() } }
    }
}
@Composable
private fun LoanSheet(store: MoneyStore, onClose: () -> Unit) = Sheet(tr("В долг", "Borrowed", "Қарыз"), onClose) {
    val p = LocalPalette.current
    val purse = store.purse ?: return@Sheet
    val loan = purse.loan
    var part by remember { mutableStateOf("") }
    if (loan == null) {
        Text(tr("Долг без процентов. Вернуть его нужно за 7 дней, а занятые вубли нельзя перевести другим.", "There is no interest. Return it within 7 days; borrowed vubles cannot be sent to others.", "Пайызсыз. 7 күнде қайтару керек, қарызға алынған вубльді басқаға аударуға болмайды."), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        Row(Modifier.padding(top = 16.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (sum in listOf(500, 1000, 2000)) MainButton(grouped(sum.toLong()), Modifier.weight(1f), enabled = !store.busy) { store.act("loan", "amount" to sum, said = tr("Вубли в кошельке", "The vubles are in the wallet", "Вубль әмиянда")) { onClose() } } }
        return@Sheet
    }
    Text(vubles(loan.left), fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
    Text(tr("Взято ", "Borrowed ", "Алынды: ") + vubles(loan.principal) + tr(", вернуть до ", ", return by ", ", мерзімі ") + dateWord(loan.due), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    Bar(1f - loan.left.toFloat() / loan.principal.coerceAtLeast(1), p.ok, Modifier.padding(vertical = 14.dp))
    Line(tr("Вернуть часть", "Return a part", "Бір бөлігін қайтару"), part, kind = KeyboardType.Number) { part = it.filter(Char::isDigit).take(5) }
    val sum = part.toLongOrNull() ?: 0
    Row(Modifier.padding(top = 10.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        MainButton(tr("Вернуть часть", "Return a part", "Бөлігін қайтару"), Modifier.weight(1f), enabled = !store.busy && sum in 1..minOf(loan.left, purse.balance), quiet = true) { store.act("repay", "amount" to sum) { part = "" } }
        MainButton(tr("Вернуть всё", "Return all", "Бәрін қайтару"), Modifier.weight(1f), enabled = !store.busy && purse.balance >= loan.left) { store.act("settle", said = tr("Долг закрыт", "The debt is closed", "Қарыз жабылды")) { onClose() } }
    }
}

// ---------- the shop ----------

private fun wareName(ware: Ware) = when (ware.sku) { "mega" -> tr("Мегадиск", "Megadisk", "Мегадиск"); "boost" -> tr("Дополнительный лимит ИИ", "Extra AI limit", "ЖИ қосымша лимиті"); "disk" -> tr("Место на диске", "Disk space", "Дискідегі орын"); else -> ware.title }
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

@Composable
internal fun ShopScreen(store: MoneyStore, pet: PetStore, petFace: AiFaceKind, roles: List<AiRole>, menus: Menus, low: Dp, /** Null: signed in. */ onSignIn: (() -> Unit)?, /** Something was bought. */ onBought: (Ware) -> Unit = { }) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var open by remember { mutableStateOf<Ware?>(null) }
    var done by remember { mutableStateOf<Ware?>(null) }
    LaunchedEffect(shown) { if (shown) { store.loadShop(); if (onSignIn == null) pet.load() } }
    var eat by remember { mutableStateOf<Ware?>(null) }
    fun owned(ware: Ware) = ware.price == 0L || ware.persona != null && roles.any { it.id == ware.persona && it.open }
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
        val shelves = remember(wares) { wares.groupBy { it.shelf }.toList().sortedBy { (shelf, _) -> listOf("subs", "food", "storage", "ai", "look").indexOf(shelf).let { if (it < 0) 9 else it } } }
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            store.balance?.let { sum -> item(key = "sum") { Row(Modifier.fillMaxWidth().plate(p, p.accent, 24.dp).clickable(role = Role.Button) { menus.go("bank") }.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Mark(Lucide.Bank, p.accentText)
                Column(Modifier.weight(1f)) { Text(vubles(sum), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1); Text(tr("В кошельке", "In the wallet", "Әмиянда"), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
                IconButton(Icons.Plus, tr("Пополнить", "Top up", "Толтыру")) { store.sheet = "topup" }
            } } }
            store.bill?.let { bill -> item(key = "bill") { BillCard(store, bill) } }
            for ((shelf, some) in shelves) {
                item(key = "h-$shelf") { PartHead(shelfName(shelf)) }
                if (shelf == "subs" || shelf == "storage") items(some.chunked(2), key = { it.first().sku }) { pair -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                    for (ware in pair) WareCard(ware, until(ware), { face(ware, 44.dp) }, Modifier.weight(1f)) { open = ware }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                } }
                else if (shelf == "food") {
                    if (pet.now != null) item(key = "pet") { PetCard(pet, petFace) { menus.go("pet") } }
                    items(some.chunked(3), key = { it.first().sku }) { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        for (ware in row) FoodCard(ware, pet.now?.foods?.firstOrNull { "food:${it.id}" == ware.sku }?.count ?: 0, Modifier.weight(1f)) { if (onSignIn != null) onSignIn() else eat = ware }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    } }
                }
                else if (shelf == "ai") items(some, key = { it.sku }) { ware -> Column(Modifier.fillMaxWidth().plate(p, wareHue(ware).ink(p), 24.dp).clickable(role = Role.Button) { open = ware }.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { face(ware, 44.dp); Text(wareName(ware), Modifier.weight(1f), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold); Price(ware.price) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (part in boostParts(ware.note)) Tag(part, p.muted) }
                } }
                else item(key = "l-$shelf") { Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(horizontal = 6.dp, vertical = 6.dp)) { for (ware in some) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { open = ware }.padding(horizontal = 8.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        face(ware, 46.dp)
                        Column(Modifier.weight(1f)) { Text(wareName(ware), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (ware.note.isNotEmpty()) Text(wareNote(ware.note), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        if (owned(ware)) Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Glyph(Icons.Check, 16.dp, p.ok); Text(tr("Есть", "Yours", "Бар"), color = p.ok, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) } else Price(ware.price)
                    }
                } } }
            }
            if (onSignIn == null) { item(key = "h-code") { PartHead(tr("Есть код?", "Have a code?", "Кодыңыз бар ма?")) }; item(key = "code") { CodeField(store) } }
        }
    }
    open?.let { ware -> Sheet(null, { open = null }) {
        val sum = store.balance
        val short = if (sum == null) 0L else ware.price - sum
        val paid = until(ware)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { face(ware, 64.dp); Column(Modifier.weight(1f)) { Text(wareName(ware), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold); Text(wareNote(ware.note), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp) } }
        Column(Modifier.padding(top = 14.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (line in gives(ware)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Glyph(Icons.Check, 18.dp, p.ok, Modifier.padding(top = 2.dp)); Text(line, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 21.sp) } }
        if (paid != null) Tag(tr("Оплачено до ", "Paid until ", "Төленген мерзімі ") + dateWord(paid), p.ok, Modifier.padding(top = 12.dp))
        if (owned(ware)) { MainButton(tr("Уже у вас", "Already yours", "Сізде бар"), Modifier.padding(top = 16.dp).fillMaxWidth(), enabled = false) { }; return@Sheet }
        val needsMail = !store.verified && ware.sku in setOf("premium", "vpn", "mega")
        Text(when { onSignIn != null -> tr("Для покупки нужен аккаунт.", "Buying needs an account.", "Сатып алу үшін аккаунт керек."); needsMail -> tr("Сначала подтвердите почту: Профиль, Данные и безопасность.", "Confirm the email first: Profile, Details and security.", "Алдымен поштаны растаңыз: Профиль, Деректер және қауіпсіздік."); short > 0 -> tr("Не хватает: ", "You are short of ", "Жетпейді: ") + vubles(short); else -> tr("После покупки останется ", "After the purchase you will have ", "Сатып алған соң қалады: ") + vubles((sum ?: 0) - ware.price) }, Modifier.padding(top = 14.dp), color = if (short > 0 || needsMail) p.danger else p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        MainButton(when { onSignIn != null -> tr("Войти", "Sign in", "Кіру"); short > 0 -> tr("Пополнить кошелёк", "Top up the wallet", "Әмиянды толтыру"); store.busy -> tr("Покупаю…", "Buying…", "Сатып алынуда…"); paid != null -> tr("Продлить за ", "Renew for ", "Ұзарту: ") + vubles(ware.price); else -> tr("Купить за ", "Buy for ", "Сатып алу: ") + vubles(ware.price) }, Modifier.padding(top = 16.dp).fillMaxWidth(), enabled = !store.busy && !needsMail) {
            when { onSignIn != null -> { open = null; onSignIn() }; short > 0 -> { open = null; store.sheet = "topup" }; else -> store.buy(ware) { open = null; done = ware; onBought(ware) } }
        }
    } }
    done?.let { ware -> Sheet(null, { done = null }) { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Mark(Icons.Check, p.ok, 72.dp, round = true)
        Text(tr("Готово: ", "Done: ", "Дайын: ") + wareName(ware), Modifier.padding(top = 6.dp), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        until(ware)?.let { Text(tr("Действует до ", "Works until ", "Мерзімі: ") + dateWord(it), color = p.muted) }
        MainButton(when (ware.sku) { "vpn" -> tr("Открыть Connect", "Open Connect", "Connect ашу"); "mega", "disk" -> tr("Открыть Хранилище", "Open the storage", "Қойманы ашу"); else -> tr("Открыть ИИ-чат", "Open the AI chat", "ЖИ чатын ашу") }, Modifier.padding(top = 10.dp).fillMaxWidth()) { done = null; when (ware.sku) { "vpn" -> menus.connect(); "mega", "disk" -> menus.go("disk"); else -> menus.go("ai") } }
        MainButton(tr("Остаться в магазине", "Stay in the shop", "Дүкенде қалу"), Modifier.fillMaxWidth(), quiet = true) { done = null }
    } } }
    eat?.let { ware ->
        val id = ware.sku.removePrefix("food:"); val own = pet.now?.foods?.firstOrNull { it.id == id }
        FoodSheet(store, Food(id, ware.price, own?.joy ?: Regex("\\d+").find(ware.note)?.value?.toIntOrNull() ?: 0, own?.count ?: 0), pet.now?.favorite == id, store.balance ?: 0, { eat = null; store.sheet = "topup" }, { pet.refresh() }) { eat = null }
    }
    MoneySheets(store, menus)
}
@Composable
private fun FoodCard(ware: Ware, count: Int, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val id = ware.sku.removePrefix("food:")
    Box(modifier.plate(p, round = 24.dp).clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
            FoodPicture(id, 74.dp)
            Text(foodTitle(id), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Price(ware.price)
        }
        if (count > 0) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { Tag("$count", p.accentText) }
    }
}
/** "+100 запросов и +400 тыс. токенов на 24 часа" as two chips. */
internal fun boostParts(note: String): List<String> = wareNote(note).split(" и +", " and +", " және +").mapIndexed { index, part -> if (index == 0) part else "+$part" }.filter { it.isNotBlank() }
@Composable
private fun Price(value: Long) = Text(grouped(value), color = LocalPalette.current.accentText, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
@Composable
private fun WareCard(ware: Ware, until: Long?, face: @Composable () -> Unit, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val ink = wareHue(ware).ink(p)
    val shape = RoundedCornerShape(24.dp)
    Column(modifier.fillMaxHeight().clip(shape).background(Brush.linearGradient(listOf(lerp(p.elev, ink, if (ware.sku == "premium") .22f else .1f), p.elev))).border(1.dp, if (ware.sku == "premium") ink.copy(alpha = .4f) else p.hair, shape).clickable(role = Role.Button, onClick = onClick).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) { face(); if (until != null) Tag(tr("Есть", "Yours", "Бар"), p.ok) else if (ware.sku == "premium") Tag(tr("Хит", "Hit", "Хит"), ink) }
        Column(Modifier.weight(1f)) { Text(wareName(ware), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(if (until != null) tr("до ", "until ", "мерзімі ") + dateWord(until) else wareNote(ware.note), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        Price(ware.price)
    }
}
