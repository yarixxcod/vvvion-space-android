package space.vvvion.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// ---------- the stall ----------

internal data class StallWare(val chain: String, val level: Int)
internal data class StallOrder(val id: String, val ticket: String, val ware: StallWare, val count: Int, val pay: Int)
internal val WARES = mapOf("bake" to listOf("🌾", "🍞", "🥐", "🍩", "🍰"), "garden" to listOf("🌱", "🌼", "🌷", "💐", "🌹"), "craft" to listOf("🗿", "🔩", "🏺", "🔨", "🏆"))
private val CHAINS = listOf("bake", "garden", "craft")
private fun wareName(ware: StallWare) = when (ware.chain) {
    "bake" -> listOf(tr("Колос", "Wheat", "Масақ"), tr("Хлеб", "Bread", "Нан"), tr("Круассан", "Croissant", "Круассан"), tr("Пончик", "Doughnut", "Тәтті тоқаш"), tr("Торт", "Cake", "Торт"))
    "garden" -> listOf(tr("Росток", "Sprout", "Өскін"), tr("Цветок", "Flower", "Гүл"), tr("Тюльпан", "Tulip", "Қызғалдақ"), tr("Букет", "Bouquet", "Гүл шоғы"), tr("Роза", "Rose", "Раушан"))
    else -> listOf(tr("Камень", "Stone", "Тас"), tr("Болт", "Bolt", "Бұранда"), tr("Амфора", "Amphora", "Амфора"), tr("Молот", "Hammer", "Балға"), tr("Кубок", "Cup", "Кубок"))
}[ware.level - 1]
/** The table lives on the phone; the sums, the pause and the daily limit are checked by the server. */
internal data class StallTable(val cells: List<StallWare?>, val energy: Int, val energyAt: Long, val orders: List<StallOrder>, val next: Int) {
    fun rested(now: Long): StallTable {
        if (energy >= ENERGY) return copy(energy = ENERGY, energyAt = now)
        val gain = ((now - energyAt) / REST).toInt()
        if (gain <= 0) return if (energyAt > now) copy(energyAt = now) else this
        val more = minOf(ENERGY, energy + gain)
        return copy(energy = more, energyAt = if (more >= ENERGY) now else energyAt + gain * REST)
    }
    fun wait(now: Long) = if (energy >= ENERGY) 0 else maxOf(1, ((REST - (now - energyAt) + 59_999) / 60_000).toInt())
    /** Two of the same make the next one, an empty place takes the thing, another thing changes places with it. The first cell is the bag. */
    fun moved(from: Int, to: Int): StallTable {
        val one = cells.getOrNull(from) ?: return this
        if (from == to || to !in 1 until CELLS || from == 0) return this
        val other = cells[to]
        val all = cells.toMutableList()
        if (other == one && one.level < 5) { all[to] = one.copy(level = one.level + 1); all[from] = null } else { all[to] = one; all[from] = other }
        return copy(cells = all)
    }
    fun have(order: StallOrder) = cells.count { it == order.ware }
    fun json(): String = JSONObject().put("cells", JSONArray().apply { for (one in cells) put(if (one == null) JSONObject.NULL else JSONObject().put("k", one.chain).put("lv", one.level)) }).put("energy", energy).put("energyAt", energyAt).put("next", next)
        .put("orders", JSONArray().apply { for (one in orders) put(JSONObject().put("id", one.id).put("ticket", one.ticket).put("k", one.ware.chain).put("lv", one.ware.level).put("n", one.count).put("pay", one.pay)) }).toString()
    companion object {
        const val CELLS = 30; const val ENERGY = 24; const val REST = 180_000L
        private val PATTERNS = listOf(Triple(2, 1, 4), Triple(2, 2, 6), Triple(3, 1, 8), Triple(3, 2, 10), Triple(4, 1, 12))
        fun order(n: Int): StallOrder { val (level, count, pay) = PATTERNS[n % PATTERNS.size]; val random = java.security.SecureRandom(); return StallOrder("o$n", (1..12).map { "abcdefghijklmnopqrstuvwxyz0123456789"[random.nextInt(36)] }.joinToString(""), StallWare(CHAINS[n % 3], level), count, pay) }
        fun fresh(now: Long) = StallTable(listOf(null) + listOf(StallWare("bake", 1), StallWare("bake", 1), StallWare("garden", 1), StallWare("garden", 1), StallWare("craft", 1), StallWare("craft", 1), StallWare("bake", 2)) + List(CELLS - 8) { null }, ENERGY, now, listOf(order(1), order(2), order(3)), 4)
        fun read(text: String?, now: Long): StallTable {
            val row = try { JSONObject(text ?: return fresh(now)) } catch (_: JSONException) { return fresh(now) }
            val cells = row.optJSONArray("cells")?.takeIf { it.length() == CELLS } ?: return fresh(now)
            fun ware(one: JSONObject?) = one?.let { StallWare(it.optString("k"), it.optInt("lv")) }?.takeIf { it.chain in CHAINS && it.level in 1..5 }
            val orders = row.optJSONArray("orders").each { one -> ware(one)?.let { StallOrder(one.optString("id"), one.optString("ticket"), it, one.optInt("n"), one.optInt("pay")) }?.takeIf { it.ticket.matches(Regex("[a-z0-9]{8,16}")) && Triple(it.ware.level, it.count, it.pay) in PATTERNS } }
            return StallTable((0 until CELLS).map { if (it == 0) null else ware(cells.optJSONObject(it)) }, row.optInt("energy").coerceIn(0, ENERGY), row.optLong("energyAt").coerceIn(0, now), if (orders.size == 3) orders else listOf(order(1), order(2), order(3)), maxOf(4, row.optInt("next"))).rested(now)
        }
    }
}

@Composable
internal fun StallGame(games: GamesStore) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun now() = System.currentTimeMillis()
    var table by remember { mutableStateOf(StallTable.read(games.table, now())) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf("") }
    var drag by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    var wide by remember { mutableIntStateOf(1) }
    val pop = remember { Animatable(1f) }
    var popped by remember { mutableIntStateOf(-1) }
    fun set(next: StallTable) { table = next.rested(now()); games.table = table.json() }
    LaunchedEffect(Unit) { if (games.purse == null) games.load(); while (true) { delay(15_000); set(table) } }
    fun place(from: Int, to: Int) { val before = table; set(table.moved(from, to)); if (table != before) { val grown = table.cells.getOrNull(to)?.level ?: 0; if (grown > (before.cells.getOrNull(to)?.level ?: 9)) { popped = to; Buzz.tap(context); scope.launch { pop.snapTo(1.35f); pop.animateTo(1f, Motion.lively()) } } else Buzz.tick(context) } }
    fun take() {
        val rested = table.rested(now())
        val hole = (1 until StallTable.CELLS).firstOrNull { rested.cells[it] == null }
        if (rested.energy < 1) { context.toast(tr("Мешок пуст. Новая вещь через ${rested.wait(now())} мин", "The bag is empty. A new thing in ${rested.wait(now())} min", "Қап бос. Жаңа зат ${rested.wait(now())} минуттан кейін")); return }
        if (hole == null) { context.toast(tr("На столе нет места", "No room on the table", "Үстелде орын жоқ")); return }
        // Seven times of ten the bag gives what somebody is waiting for.
        val chain = if (rested.orders.isNotEmpty() && Math.random() < .7) rested.orders.random().ware.chain else CHAINS.random()
        set(rested.copy(cells = rested.cells.toMutableList().also { it[hole] = StallWare(chain, 1) }, energy = rested.energy - 1, energyAt = if (rested.energy >= StallTable.ENERGY) now() else rested.energyAt))
        popped = hole; Buzz.tick(context); scope.launch { pop.snapTo(.5f); pop.animateTo(1f, Motion.lively()) }
    }
    fun tap(at: Int) { val from = picked; if (at == 0) { picked = null; take() } else if (from == null) { if (table.cells[at] != null) picked = at } else { picked = null; if (from != at) place(from, at) } }
    fun sell(order: StallOrder) {
        if (busy.isNotEmpty() || table.have(order) < order.count) return
        val spots = table.cells.indices.filter { table.cells[it] == order.ware }.take(order.count)
        fun done() = set(table.copy(cells = table.cells.mapIndexed { at, one -> if (at in spots && one == order.ware) null else one }, orders = table.orders.map { if (it.id == order.id) StallTable.order(table.next) else it }, next = table.next + 1))
        val purse = games.purse
        if (purse != null && purse.today + order.pay > purse.cap) { done(); context.toast(tr("Заказ готов. Лимит наград на сегодня исчерпан, играем без начисления.", "Done. Today's prizes are over, playing without them.", "Тапсырыс дайын. Бүгінгі сыйақы шегі бітті.")); return }
        busy = order.id; picked = null
        // The things leave the table only after the server has paid, so a lost connection loses nothing.
        scope.launch { try { if (games.sell(order.pay, order.ticket)) { done(); Buzz.done(context); context.toast("+" + vubles(order.pay.toLong())) } } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = "" } }
    }
    fun cell(at: Offset): Int { val step = wide / 5f; return ((at.y / step).toInt().coerceIn(0, 5) * 5 + (at.x / step).toInt().coerceIn(0, 4)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(tr("Мешок: ", "Bag: ", "Қап: ") + "${table.energy}/${StallTable.ENERGY}" + table.wait(now()).let { if (it > 0) tr(", ещё через $it мин", ", more in $it min", ", тағы $it минуттан кейін") else "" }, color = p.muted, fontSize = 14.sp); games.purse?.let { Text(tr("Сегодня ${it.today} из ${it.cap}", "Today ${it.today} of ${it.cap}", "Бүгін ${it.cap} ішінен ${it.today}"), color = p.muted, fontSize = 14.sp) } }
            Bar(table.energy / StallTable.ENERGY.toFloat(), p.accent, Modifier.height(5.dp))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { for (order in table.orders) { val have = table.have(order)
            Column(Modifier.width(164.dp).plate(p, round = 22.dp).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Text(WARES.getValue(order.ware.chain)[order.ware.level - 1], fontSize = 30.sp, lineHeight = 38.sp); Column { Text(wareName(order.ware), fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold); Text("${minOf(have, order.count)}/${order.count}", color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) } }
                MainButton("+" + vubles(order.pay.toLong()), Modifier.fillMaxWidth(), have >= order.count && busy.isEmpty()) { sell(order) }
            } } }
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(24.dp)).padding(8.dp).pointerInput(Unit) { awaitEachGesture {
            val down = awaitFirstDown()
            wide = maxOf(1, size.width)
            val from = cell(down.position)
            var moved = false
            down.consume()
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) { val held = drag; drag = null; if (!moved) tap(from) else if (held != null) { picked = null; if (change.position.x in 0f..size.width.toFloat() && change.position.y in 0f..size.height.toFloat()) place(from, cell(change.position)) }; break }
                val way = change.position - down.position
                change.consume()
                if (!moved && way.getDistance() > viewConfiguration.touchSlop) moved = true
                if (moved && from != 0 && table.cells[from] != null) drag = from to way
            }
            drag = null
        } }) { for (y in 0..5) Row(Modifier.zIndex(if (drag?.first?.div(5) == y) 1f else 0f)) { for (x in 0..4) { val at = y * 5 + x; val ware = table.cells[at]; val held = drag?.takeIf { it.first == at }
            Box(Modifier.weight(1f).aspectRatio(1f).zIndex(if (held != null) 1f else 0f).semantics { contentDescription = if (at == 0) tr("Мешок, взять вещь", "The bag, take a thing", "Қап, зат алу") else ware?.let { wareName(it) + ", ${it.level}" } ?: tr("Пустая клетка", "Empty cell", "Бос ұяшық") }, Alignment.Center) {
                Box(Modifier.matchParentSize().padding(3.dp).clip(RoundedCornerShape(16.dp)).background(if (at == 0) p.tint else when (ware?.chain) { "bake" -> Color(0x38E2A15A); "garden" -> Color(0x386AAA6A); "craft" -> Color(0x3C8AA0B8); else -> p.soft }).then(if (picked == at) Modifier.border(2.5.dp, p.accent, RoundedCornerShape(16.dp)) else Modifier))
                if (at == 0) Text("🎒", fontSize = 28.sp, lineHeight = 36.sp)
                else if (ware != null) {
                    Text(WARES.getValue(ware.chain)[ware.level - 1], Modifier.graphicsLayer { val size = if (held != null) 1.25f else if (popped == at) pop.value else 1f; scaleX = size; scaleY = size; held?.second?.let { translationX = it.x; translationY = it.y } }, fontSize = 28.sp, lineHeight = 36.sp)
                    if (held == null) Text("${ware.level}", Modifier.align(Alignment.BottomEnd).padding(end = 9.dp, bottom = 5.dp), color = p.muted, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        } } }
        val shown = picked?.let { table.cells[it] }
        if (shown != null) Row(Modifier.widthIn(max = 460.dp).fillMaxWidth().plate(p, round = 20.dp).padding(10.dp), Arrangement.SpaceBetween) { WARES.getValue(shown.chain).forEachIndexed { at, sign -> Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (at + 1 == shown.level) p.tint else Color.Transparent).padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(sign, fontSize = 24.sp, lineHeight = 31.sp); Text(wareName(StallWare(shown.chain, at + 1)), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1) } } }
        Text(tr("Нажмите мешок, чтобы достать вещь. Две одинаковые дают следующую: нажмите их по очереди или перетащите одну на другую.", "Tap the bag to take a thing. Two of the same make the next one: tap them in turn or drag one onto another.", "Зат алу үшін қапты басыңыз. Бірдей екеуі келесісін береді: кезекпен басыңыз не бірін екіншісіне апарыңыз."), Modifier.widthIn(max = 460.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        var sure by remember { mutableStateOf(false) }
        MainButton(if (sure) tr("Точно? Вещи со стола исчезнут", "Sure? The things will go", "Шынымен бе? Заттар жоғалады") else tr("Собрать стол заново", "Lay the table anew", "Үстелді жаңадан жинау"), quiet = true) { if (sure) { set(StallTable.fresh(now()).copy(energy = table.energy, energyAt = table.energyAt, orders = table.orders, next = table.next)); sure = false } else sure = true }
    }
}

// ---------- without prizes ----------

@Composable
private fun Practice(help: String, left: String, best: Int, onNew: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
    val p = LocalPalette.current
    Text(help, Modifier.widthIn(max = 460.dp), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
    Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(left, fontSize = 15.sp, fontWeight = FontWeight.Medium); if (best > 0) Tag(tr("Рекорд: ", "Best: ", "Рекорд: ") + best, p.accentText) }
    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), content = content)
    IconButton(Lucide.Spin, tr("Новая игра", "New game", "Жаңа ойын"), quiet = true, onClick = onNew)
}
@Composable
internal fun MemoryGame(games: GamesStore) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val signs = listOf(Lucide.Gem, Lucide.Heart, Lucide.Leaf, Lucide.Moon, Lucide.Music, Icons.Spark, Lucide.Sun, Lucide.Flame)
    val inks = listOf(0xFF4C86D9L, 0xFFDB5F6FL, 0xFF3FA873L, 0xFF7B6FE0L, 0xFFB064D6L, 0xFFD9A02EL, 0xFFE8743BL, 0xFFD8486AL)
    var cards by remember { mutableStateOf((0..15).map { it % 8 }.shuffled()) }
    var open by remember { mutableStateOf(emptyList<Int>()) }
    var found by remember { mutableStateOf(emptySet<Int>()) }
    var moves by remember { mutableIntStateOf(0) }
    val won = found.size == 8
    LaunchedEffect(open) { if (open.size == 2) { delay(750); open = emptyList() } }
    LaunchedEffect(won) { if (won) { games.keepBest("memory", moves, true); Buzz.done(context) } }
    fun pick(at: Int) { if (open.size == 2 || at in open || cards[at] in found) return; val first = open.firstOrNull(); if (first == null) open = listOf(at) else { moves++; if (cards[first] == cards[at]) { found = found + cards[at]; open = emptyList(); Buzz.tap(context) } else open = listOf(first, at) } }
    Practice(if (won) tr("Все пары найдены за $moves ходов!", "Every pair found in $moves moves!", "Барлық жұп $moves жүрісте табылды!") else tr("Открывайте по две карточки и запоминайте, что где лежит.", "Open two cards at a time and remember where things are.", "Екі картадан ашып, қайда не жатқанын есте сақтаңыз."), tr("Пары ${found.size}/8, ходы $moves", "Pairs ${found.size}/8, moves $moves", "Жұп ${found.size}/8, жүріс $moves"), games.best("memory"), { cards = (0..15).map { it % 8 }.shuffled(); open = emptyList(); found = emptySet(); moves = 0 }) {
        for (y in 0..3) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (x in 0..3) { val at = y * 4 + x; val face = at in open || cards[at] in found; val turn by animateFloatAsState(if (face) 180f else 0f, Motion.firm(), label = "card")
            Box(Modifier.weight(1f).aspectRatio(1f).graphicsLayer { rotationY = turn; cameraDistance = 12 * density }.clip(RoundedCornerShape(20.dp)).background(if (turn > 90f) Color(inks[cards[at]]).copy(alpha = .24f) else p.elev).border(1.dp, p.hair, RoundedCornerShape(20.dp)).clickable(role = Role.Button) { pick(at) }.semantics { contentDescription = tr("Карта ", "Card ", "Карта ") + (at + 1) + if (face) ": ${cards[at] + 1}" else "" }, Alignment.Center) {
                if (turn > 90f) Glyph(signs[cards[at]], 32.dp, Color(inks[cards[at]]), Modifier.graphicsLayer { rotationY = 180f }) else Glyph(Icons.Spark, 20.dp, p.faint.copy(alpha = .5f))
            } } }
    }
}
@Composable
internal fun LightsGame(games: GamesStore) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var board by remember { mutableStateOf(newLights()) }
    var moves by remember { mutableIntStateOf(0) }
    val won = board.none { it }
    LaunchedEffect(won) { if (won) { games.keepBest("lights", moves, true); Buzz.done(context) } }
    Practice(if (won) tr("Все огни погашены за $moves ходов!", "Every light is out in $moves moves!", "Барлық шам $moves жүрісте сөнді!") else tr("Нажатие переключает клетку и её соседей. Погасите все огни, каждое поле решаемо.", "A tap switches the cell and its neighbours. Put out every light, each board can be solved.", "Басу ұяшық пен көршілерін ауыстырады. Барлық шамды сөндіріңіз."), tr("Ходы $moves, горит ${board.count { it }}", "Moves $moves, lit ${board.count { it }}", "Жүріс $moves, жанып тұр ${board.count { it }}"), games.best("lights"), { board = newLights(); moves = 0 }) {
        for (y in 0..4) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (x in 0..4) { val at = y * 5 + x; val ink by animateColorAsState(if (board[at]) Color(0xFFF0B84A) else p.elev, label = "light")
            Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(18.dp)).background(ink).border(1.dp, p.hair, RoundedCornerShape(18.dp)).clickable(enabled = !won, role = Role.Switch) { board = switched(board, at); moves++; Buzz.tick(context) }.semantics { contentDescription = "${y + 1}:${x + 1} " + if (board[at]) tr("горит", "lit", "жанып тұр") else tr("погашена", "out", "сөнген") }, Alignment.Center) { Glyph(Icons.Spark, 24.dp, if (board[at]) Color(0xFF3B2400) else p.faint.copy(alpha = .4f)) } } }
    }
}

private class Say(val ru: String, val en: String, val kk: String) { val now get() = tr(ru, en, kk) }
/** The question and the answers; the right one is the first. */
private class Quiz(val words: List<Say>)
private val QUIZ = listOf(
    Quiz(listOf(Say("Какая планета ближе всего к Солнцу?", "Which planet is closest to the Sun?", "Күнге ең жақын ғаламшар қайсы?"), Say("Меркурий", "Mercury", "Меркурий"), Say("Венера", "Venus", "Шолпан"), Say("Марс", "Mars", "Марс"))),
    Quiz(listOf(Say("На каком небесном теле есть Море Спокойствия?", "Where is the Sea of Tranquility?", "Тыныштық теңізі қай аспан денесінде?"), Say("На Луне", "The Moon", "Айда"), Say("На Марсе", "Mars", "Марста"), Say("На Венере", "Venus", "Шолпанда"))),
    Quiz(listOf(Say("Что измеряют в световых годах?", "What does a light-year measure?", "Жарық жылы нені өлшейді?"), Say("Расстояние", "Distance", "Қашықтық"), Say("Время", "Time", "Уақыт"), Say("Яркость", "Brightness", "Жарықтық"))),
    Quiz(listOf(Say("Какая планета самая большая в Солнечной системе?", "Which is the largest planet in the Solar System?", "Күн жүйесіндегі ең үлкен ғаламшар қайсы?"), Say("Юпитер", "Jupiter", "Юпитер"), Say("Сатурн", "Saturn", "Сатурн"), Say("Нептун", "Neptune", "Нептун"))),
    Quiz(listOf(Say("Как называется наша галактика?", "What is our galaxy called?", "Біздің галактиканың атауы қандай?"), Say("Млечный Путь", "Milky Way", "Құс жолы"), Say("Андромеда", "Andromeda", "Андромеда"), Say("Магелланово Облако", "Magellanic Cloud", "Магеллан бұлты"))),
    Quiz(listOf(Say("Какой газ преобладает в атмосфере Земли?", "Which gas makes up most of Earth's atmosphere?", "Жер атмосферасында қай газ басым?"), Say("Азот", "Nitrogen", "Азот"), Say("Кислород", "Oxygen", "Оттек"), Say("Аргон", "Argon", "Аргон"))),
    Quiz(listOf(Say("Кто первым полетел в космос?", "Who was the first human in space?", "Ғарышқа алғаш ұшқан адам кім?"), Say("Юрий Гагарин", "Yuri Gagarin", "Юрий Гагарин"), Say("Нил Армстронг", "Neil Armstrong", "Нил Армстронг"), Say("Алан Шепард", "Alan Shepard", "Алан Шепард"))),
    Quiz(listOf(Say("Что такое Солнце?", "What is the Sun?", "Күн дегеніміз не?"), Say("Звезда", "A star", "Жұлдыз"), Say("Планета", "A planet", "Ғаламшар"), Say("Спутник", "A moon", "Серік"))),
    Quiz(listOf(Say("Сколько естественных спутников у Земли?", "How many natural satellites does Earth have?", "Жердің неше табиғи серігі бар?"), Say("Один", "One", "Бір"), Say("Два", "Two", "Екі"), Say("Три", "Three", "Үш"))),
    Quiz(listOf(Say("Что вызывает смену дня и ночи на Земле?", "What causes day and night on Earth?", "Жерде күн мен түн неге алмасады?"), Say("Вращение Земли вокруг оси", "Earth spinning on its axis", "Жердің өз осінен айналуы"), Say("Вращение Луны", "The Moon's rotation", "Айдың айналуы"), Say("Обращение Земли вокруг Солнца", "Earth orbiting the Sun", "Жердің Күнді айналуы"))),
    Quiz(listOf(Say("Какую планету называют красной?", "Which planet is called the Red Planet?", "Қай ғаламшарды қызыл ғаламшар деп атайды?"), Say("Марс", "Mars", "Марс"), Say("Венера", "Venus", "Шолпан"), Say("Юпитер", "Jupiter", "Юпитер"))),
    Quiz(listOf(Say("Как называется первый искусственный спутник Земли?", "What was Earth's first artificial satellite called?", "Жердің алғашқы жасанды серігі қалай аталды?"), Say("Спутник-1", "Sputnik 1", "Спутник-1"), Say("Восток-1", "Vostok 1", "Восток-1"), Say("Аполлон-11", "Apollo 11", "Аполлон-11"))),
)
@Composable
internal fun QuizGame(games: GamesStore) {
    val p = LocalPalette.current
    val context = LocalContext.current
    fun deal() = QUIZ.shuffled().take(8).map { it to listOf(1, 2, 3).shuffled() }
    var round by remember { mutableStateOf(deal()) }
    var at by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableIntStateOf(0) }
    var right by remember { mutableIntStateOf(0) }
    val over = at >= round.size
    LaunchedEffect(over) { if (over) { games.keepBest("quiz", right, false); if (right >= 6) Buzz.done(context) } }
    Practice(tr("Восемь вопросов о Земле и космосе.", "Eight questions about Earth and space.", "Жер мен ғарыш туралы сегіз сұрақ."), if (over) tr("Верных ответов: $right из 8", "Correct: $right of 8", "Дұрыс жауап: 8-ден $right") else tr("Вопрос ${at + 1} из 8, верно $right", "Question ${at + 1} of 8, correct $right", "8 ішінен ${at + 1}-сұрақ, дұрысы $right"), games.best("quiz"), { round = deal(); at = 0; chosen = 0; right = 0 }) {
        if (over) Hint(if (right == 8) tr("Идеально!", "Perfect!", "Тамаша!") else if (right >= 5) tr("Отличный полёт", "A great flight", "Керемет ұшу") else tr("Космос ждёт второй попытки", "Space awaits another try", "Ғарыш екінші әрекетті күтеді"), null)
        else { val (quiz, order) = round[at]
            Text(quiz.words[0].now, Modifier.padding(vertical = 8.dp), fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
            for (one in order) { val good = chosen != 0 && one == 1; val bad = chosen == one && one != 1
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).background(if (good) p.ok.copy(alpha = .22f) else if (bad) p.danger.copy(alpha = .2f) else p.elev).border(1.dp, if (good) p.ok else if (bad) p.danger else p.hair, RoundedCornerShape(18.dp)).clickable(enabled = chosen == 0, role = Role.Button) { chosen = one; if (one == 1) { right++; Buzz.tap(context) } else Buzz.fail(context) }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Text(quiz.words[one].now, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp); if (good) Glyph(Icons.Check, 19.dp, p.ok) else if (bad) Glyph(Icons.Close, 18.dp, p.danger) } }
            if (chosen != 0) MainButton(if (at == 7) tr("К результату", "See the result", "Нәтижені көру") else tr("Дальше", "Next", "Келесі"), Modifier.padding(top = 6.dp).fillMaxWidth()) { chosen = 0; at++ }
        }
    }
}
