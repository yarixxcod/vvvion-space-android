package space.vvvion.app

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.semantics.heading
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
internal fun dateWord(at: Long) = SimpleDateFormat("d MMMM", Locale(chatLang())).format(Date(at))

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
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Coin(30.dp); Text(vubles(purse.balance), fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold) }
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

            item(key = "code") { CodeField(store) }
            item(key = "loan") { purse.loan.let { loan -> Column(Modifier.fillMaxWidth().plate(p, round = 22.dp).padding(5.dp)) {
                if (purse.code != null) PlateRow(Lucide.Gift, tr("Код для друзей", "Code for friends", "Достарға код"), purse.code, trailing = { Glyph(Icons.Copy, 17.dp, p.faint) }) { copyText(context, purse.code) }
                PlateRow(Lucide.Undo, if (loan == null) tr("Взять в долг", "Borrow", "Қарызға алу") else tr("Долг: ", "Debt: ", "Қарыз: ") + vubles(loan.left), if (loan == null) tr("500, 1000 или 2000 вублей", "500, 1000 or 2000 vubles", "500, 1000 немесе 2000 вубль") else tr("Вернуть до ", "Return by ", "Қайтару мерзімі: ") + dateWord(loan.due), if (loan != null && loan.due < System.currentTimeMillis()) p.danger else p.accentText) { store.sheet = "loan" }
            } } }
            item(key = "history") {
                Column { PartHead(tr("Операции за 30 дней", "The last 30 days", "Соңғы 30 күн")) { Tag("+" + coins(purse.history.filter { !it.out }.sumOf { it.amount }), p.ok); Tag("−" + coins(purse.history.filter { it.out }.sumOf { it.amount }), p.danger) }
                    SlidingTabs(listOf("all" to tr("Все", "All", "Барлығы"), "in" to tr("Поступления", "Received", "Түсімдер"), "out" to tr("Списания", "Spent", "Шығындар")), way, Modifier.fillMaxWidth().padding(top = 8.dp)) { way = it } }
            }
            if (days.isEmpty()) item(key = "none") { Hint(null, tr("Операций пока нет", "Nothing here yet", "Әзірге операция жоқ")) }
            for ((key, rows) in days) {
                item(key = "d$key") { Text(dayName(rows.first().at), Modifier.padding(start = 4.dp, top = 6.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
                item(key = "c$key") { Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(horizontal = 14.dp, vertical = 6.dp)) { for (row in rows) Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp).semantics(true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Mark(if (row.out) Lucide.Away else Lucide.Fetch, if (row.out) p.danger else p.ok, 42.dp, round = true)
                    Column(Modifier.weight(1f)) { Text(row.title.ifEmpty { if (row.out) tr("Списание", "Payment", "Шығын") else tr("Поступление", "Income", "Түсім") }, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(clock(row.at), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
                    CoinText((if (row.out) "−" else "+") + coins(row.amount), color = if (row.out) p.fg else p.ok, fontWeight = FontWeight.SemiBold)
                } } }
            }
        }
    }
    MoneySheets(store, menus)
}
private fun bonusNote(bonus: Bonus) = tr("Добавится к следующему пополнению", "Will be added to the next top-up", "Келесі толтыруға қосылады") + if (bonus.minRub > 0) tr(" от ${bonus.minRub} ₽", " from ${bonus.minRub} ₽", ", ${bonus.minRub} ₽ бастап") else ""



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
internal fun BillCard(store: MoneyStore, bill: Bill) {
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
private fun TopUpSheet(store: MoneyStore, onClose: () -> Unit) = Sheet(null, onClose) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(tr("Пополнить кошелёк", "Top up the wallet", "Әмиянды толтыру"), Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        RoundButton(Icons.Close, tr("Закрыть", "Close", "Жабу"), onClose)
    }
    TopUpBody(store, onClose)
}
@Composable
internal fun ColumnScope.TopUpBody(store: MoneyStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    val purse = store.purse
    val top = purse?.top
    var own by remember { mutableStateOf("") }
    var picked by remember { mutableIntStateOf(0) }
    var code by remember { mutableStateOf(false) }
    LaunchedEffect(top) { if (top != null && picked == 0) picked = (top.packs.firstOrNull { it.popular } ?: top.packs.getOrNull(1) ?: top.packs.firstOrNull())?.rub ?: 0 }
    LaunchedEffect(store.bill?.id) { if (store.bill?.state == "pending" && store.sheet == "topup" && store.busy) onClose() }
    if (top == null) { if (store.purseProblem != null) Hint(null, store.purseProblem) else Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { Spinner(30.dp) }; return }
    if (!top.ready) { Hint(tr("Пополнение сейчас выключено", "Top-ups are off now", "Толтыру қазір өшірулі"), tr("Попробуйте позже. Вубли можно заработать в играх и за приглашения друзей.", "Try later. Vubles can be earned in games and for inviting friends.", "Кейінірек көріңіз. Вубльді ойындарда және достарды шақырып табуға болады.")); return }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        for (pair in top.packs.chunked(2)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
            for (pack in pair) { val on = own.isEmpty() && picked == pack.rub
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(if (on) p.tint else p.soft).border(1.dp, if (on) p.accent else Color.Transparent, RoundedCornerShape(18.dp)).clickable(role = Role.RadioButton) { picked = pack.rub; own = "" }.semantics { selected = on }.padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("${grouped(pack.rub.toLong())} ₽", fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold); if (pack.bonus > 0) BonusPill("+${pack.bonus}%") }
                    CoinText(coins(pack.vubli), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                } }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
        val rub = if (own.isEmpty()) picked else own.toIntOrNull() ?: 0
        val good = rub in top.least..top.most
        val range = "${top.least} – ${grouped(top.most.toLong())} ₽"
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(18.dp)).background(p.well).border(1.dp, if (own.isEmpty()) p.line else if (good) p.accent else p.danger, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            val hint = tr("Своя сумма", "Your own sum", "Өз сомаңыз")
            BasicTextField(own, { own = it.filter(Char::isDigit).trimStart('0').take(6) }, Modifier.weight(1f).semantics { contentDescription = "$hint, $range" }, textStyle = androidx.compose.ui.text.TextStyle(color = p.fg, fontSize = 17.sp, lineHeight = 23.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(p.accent), singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number), decorationBox = { inner -> Box(Modifier.padding(vertical = 14.dp), Alignment.CenterStart) { if (own.isEmpty()) Text(hint, color = p.muted, fontSize = 16.sp); inner() } })
            Text(range, color = if (own.isNotEmpty() && !good) p.danger else p.faint, fontSize = 14.sp)
        }
        if (own.isNotEmpty() && good) top.better(rub)?.let { (from, percent) -> Text(tr("От ${grouped(from.toLong())} ₽ бонус +$percent%", "+$percent% bonus from ${grouped(from.toLong())} ₽", "${grouped(from.toLong())} ₽ бастап бонус +$percent%"), Modifier.padding(start = 4.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
        Column(Modifier.fillMaxWidth().animateContentSize()) {
            if (code) CodeField(store) else Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { code = true }.padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(tr("Есть промокод или код друга?", "Got a promo code or a friend's code?", "Промокод не дос коды бар ма?"), Modifier.weight(1f), color = p.accentText, fontSize = 15.sp, lineHeight = 20.sp); Glyph(Lucide.Next, 18.dp, p.accentText)
            }
        }
        val bonus = purse.bonus?.takeIf { rub >= it.minRub }
        purse.bonus?.let { Tag(tr("Промокод ", "Promo code ", "Промокод ") + "${it.code}: +${it.percent}%" + if (bonus == null) tr(" от ${it.minRub} ₽", " from ${it.minRub} ₽", ", ${it.minRub} ₽ бастап") else "", if (bonus != null) p.ok else p.muted) }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.hair))
        val sum = if (!good) 0 else top.packs.firstOrNull { own.isEmpty() && it.rub == rub }?.vubli ?: top.vubli(rub)
        val gift = if (bonus == null) 0 else sum * bonus.percent / 100
        val extra = top.extra(rub) + gift
        Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).semantics(true) { }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(tr("К зачислению", "You will get", "Түсетін сома"), Modifier.weight(1f), color = p.muted, fontSize = 15.sp, lineHeight = 20.sp)
            CoinText(if (good) coins(sum + gift) else "—", fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
            if (good && extra > 0) BonusPill("+" + grouped(extra))
        }
        MainButton(if (store.busy) tr("Готовлю счёт…", "Preparing the bill…", "Шот дайындалуда…") else if (!good) tr("Введите сумму $range", "Enter a sum, $range", "Соманы енгізіңіз, $range") else tr("Оплатить ${grouped(rub.toLong())} ₽", "Pay ${grouped(rub.toLong())} ₽", "${grouped(rub.toLong())} ₽ төлеу"), Modifier.fillMaxWidth(), enabled = good && !store.busy) { store.topUp(rub) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Glyph(Icons.Lock, 14.dp, p.faint)
            Text(tr("Оплата через CryptoBot · Баланс обновится сам", "Paid through CryptoBot · The balance updates itself", "Төлем CryptoBot арқылы · Баланс өзі жаңарады"), color = p.faint, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
}
@Composable
private fun BonusPill(text: String) { val p = LocalPalette.current; Text(text, Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(p.ok.copy(alpha = .16f)).padding(horizontal = 8.dp, vertical = 2.dp), color = p.ok, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold) }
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
        MainButton(if (amount > 0) tr("Перевести ", "Send ", "Аудару: ") + coins(amount) else tr("Перевести", "Send", "Аудару"), Modifier.padding(top = 10.dp).fillMaxWidth(), enabled = !store.busy && amount in 1..free) { store.act("send", "toId" to chosen.id, "amount" to amount, "note" to note.trim(), said = tr("Переведено", "Sent", "Аударылды")) { onClose() } }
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
        Row(Modifier.padding(top = 16.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (sum in listOf(500, 1000, 2000)) MainButton(coins(sum.toLong()), Modifier.weight(1f), enabled = !store.busy) { store.act("loan", "amount" to sum, said = tr("Вубли в кошельке", "The vubles are in the wallet", "Вубль әмиянда")) { onClose() } } }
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
