package space.vvvion.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

internal data class Payment(val id: String, val out: Boolean, val amount: Long, val at: Long, val title: String)
internal data class Loan(val principal: Long, val left: Long, val due: Long)
/** A promo code that waits for the next top-up. */
internal data class Bonus(val code: String, val percent: Int, val minRub: Int)
internal data class Pack(val rub: Int, val vubli: Long, val bonus: Int, val popular: Boolean)
internal data class Tariff(val from: Int, /** Vubles for one rouble. */ val rate: Double)
/** What can be topped up and how much it gives. */
internal data class TopRules(val ready: Boolean, val packs: List<Pack>, val least: Int, val most: Int, val tiers: List<Tariff>, val version: String) {
    private fun rate(rub: Int) = tiers.filter { rub >= it.from }.maxByOrNull { it.from }?.rate ?: 0.0
    /** In whole numbers and up to a round ten, exactly as the server counts. */
    fun vubli(rub: Int): Long = roundVubli(rub, rate(rub))
    /** How much of it is the present for a big sum. */
    fun extra(rub: Int): Long = (vubli(rub) - roundVubli(rub, rate(0))).coerceAtLeast(0)
    /** The nearest bigger sum that brings a better rate. */
    fun better(rub: Int): Pair<Int, Int>? = tiers.filter { it.from > rub }.minByOrNull { it.from }?.let { next -> val plain = rate(0); (next.from to if (plain > 0) Math.round((next.rate / plain - 1) * 100).toInt() else 0).takeIf { it.second > 0 } }
}
internal fun roundVubli(rub: Int, rate: Double): Long = (rub.toLong() * Math.round(rate * 1000) + 9_999) / 10_000 * 10
internal data class Purse(val balance: Long, /** How many vubles one rouble buys; 0: not known. */ val rate: Double, val history: List<Payment>, val code: String?, val earned: Long,
    /** What may go to other people: borrowed vubles stay here. */ val free: Long = balance, val number: String = "", val loan: Loan? = null, val bonus: Bonus? = null, val top: TopRules? = null, val reward: Long = 0, val friends: List<Person> = emptyList())
internal data class Ware(val sku: String, val title: String, val price: Long, val shelf: String, val note: String) { val persona get() = sku.removePrefix("persona:").takeIf { it != sku } }

internal fun readBonus(row: JSONObject?) = row?.let { Bonus(it.optString("code"), it.optInt("amount"), it.optInt("minRub")) }?.takeIf { it.percent > 0 }
internal fun readPurse(row: JSONObject): Purse {
    val invite = row.optJSONObject("invite")
    return Purse(row.optLong("balance"), row.optJSONObject("rate")?.optDouble("baseVubPerRub")?.takeIf { it.isFinite() && it > 0 } ?: 0.0,
        row.optJSONArray("history").each { Payment(it.optString("id"), it.optString("kind") == "out", it.optLong("amount"), serverTime(it.optString("at")), it.optString("title")) },
        invite?.text("code"), invite?.optLong("earned") ?: 0, if (row.has("free")) row.optLong("free") else row.optLong("balance"), row.optString("number"),
        row.optJSONObject("loan")?.let { Loan(it.optLong("principal"), it.optLong("left"), it.optLong("dueAt")) }, readBonus(row.optJSONObject("promo")),
        row.optJSONObject("topup")?.let { top -> TopRules(top.optBoolean("ready"), top.optJSONArray("presets").each { Pack(it.optInt("rub"), it.optLong("vubli"), it.optDouble("bonusPct", 0.0).toInt(), it.optBoolean("popular")) }, top.optInt("minRub", 1), top.optInt("maxRub", 100_000), top.optJSONArray("tiers").each { Tariff(it.optInt("fromRub"), it.optDouble("vubPerRub", 0.0)) }, top.optString("rateVersion")) },
        invite?.optLong("reward") ?: 0, invite?.optJSONArray("people").each { Person(it.optString("id"), it.text("name").orEmpty(), it.text("image")) })
}
internal fun readWares(row: JSONObject) = row.optJSONArray("items").each { Ware(it.optString("sku"), it.optString("title"), it.optLong("price"), it.optString("section"), it.optString("note")) }.filter { it.sku.isNotEmpty() && it.title.isNotEmpty() }

internal fun grouped(value: Long): String = String.format(Locale.ROOT, "%,d", value).replace(',', '\u00a0')
/** "1 вубль", "22 вубля", "1 240 вублей". */
internal fun vubles(value: Long): String {
    val n = kotlin.math.abs(value)
    val word = when { n % 100 in 11..14 -> "вублей"; n % 10 == 1L -> "вубль"; n % 10 in 2..4 -> "вубля"; else -> "вублей" }
    return grouped(value) + "\u00a0" + tr(word, if (n == 1L) "vuble" else "vubles", "вубль")
}

/** A bill that waits for its payment. */
internal data class Bill(val id: String, val rub: Int, val vubli: Long, val link: String, val state: String)
internal fun readBill(row: JSONObject): Bill { val urls = row.optJSONObject("urls"); return Bill(row.optString("id"), row.optInt("rub"), row.optJSONObject("vubli")?.optLong("total") ?: 0, urls?.text("bot") ?: urls?.text("miniApp") ?: urls?.text("web").orEmpty(), row.optString("status")) }

/** The wallet and the shop, as the account has them now. */
internal class MoneyStore(private val wire: ChatWire, private val scope: CoroutineScope, private val context: Context) {
    private val prefs = context.getSharedPreferences("money", Context.MODE_PRIVATE)
    var purse by mutableStateOf<Purse?>(null); private set
    var purseProblem by mutableStateOf<String?>(null); private set
    var wares by mutableStateOf<List<Ware>?>(null); private set
    /** What can be sent to another person. */
    var gifts by mutableStateOf<List<Ware>>(emptyList()); private set
    /** What the shop says about the wallet. Null: a guest. */
    var balance by mutableStateOf<Long?>(null); private set
    /** Until when the subscriptions of this person are paid: "premium", "vpn", "mega". */
    var mine by mutableStateOf<Map<String, Long>>(emptyMap()); private set
    var verified by mutableStateOf(true); private set
    var waresProblem by mutableStateOf<String?>(null); private set
    /** A server without these answers: the page of the site shows the section. */
    var noPurse by mutableStateOf(false); private set
    var noShop by mutableStateOf(false); private set
    /** The sheet over the wallet or the shop: "topup", "send", "loan", "code" or none. */
    var sheet by mutableStateOf("")
    /** The shelf the shop shows alone; empty: all of them. */ var shelf by mutableStateOf("")
    var busy by mutableStateOf(false); private set
    var bill by mutableStateOf<Bill?>(null)

    suspend fun loadPurse() {
        try { purse = readPurse(wire.get("/bank")); balance = purse?.balance; purseProblem = null; noPurse = false }
        catch (error: WireError) { if (error.status == 404) noPurse = true; purseProblem = error.message }
    }
    suspend fun loadShop() {
        try {
            val row = wire.get("/shop")
            wares = readWares(row)
            gifts = readWares(JSONObject().put("items", row.optJSONArray("gifts")))
            balance = row.optJSONObject("wallet")?.takeIf { !it.isNull("balance") }?.optLong("balance")
            verified = row.optBoolean("verified", true)
            val until = row.optJSONObject("mine")
            mine = listOf("premium", "vpn", "mega").mapNotNull { key -> until?.text(key)?.let { key to serverTime(it) } }.filter { it.second > System.currentTimeMillis() }.toMap()
            waresProblem = null; noShop = false
        } catch (error: WireError) { if (error.status == 404) noShop = true; waresProblem = error.message }
    }

    /** One change of the wallet. [done] gets the answer once the wallet is read again. */
    fun act(action: String, vararg pairs: Pair<String, Any?>, path: String = "/bank", said: String? = null, key: String = UUID.randomUUID().toString(), fail: (String) -> Unit = { context.toast(it) }, done: (JSONObject) -> Unit = { }) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val answer = wire.post(path, body("action" to action, *pairs), key)
                if (action != "find" && action != "owner") { Buzz.done(context); if (path == "/shop") loadShop(); loadPurse() }
                if (said != null) context.toast(said)
                done(answer)
            } catch (error: WireError) { Buzz.fail(context); fail(error.message.orEmpty()) } finally { busy = false }
        }
    }
    /** The same purchase asked again after a lost answer is not paid twice: the number of the order stays until it is known what happened. */
    private val orders = HashMap<String, String>()
    fun buy(ware: Ware, done: () -> Unit) = buy(ware.sku, null, done)
    fun buyFood(id: String, count: Int, done: () -> Unit) = buy("food:$id", count, done)
    private fun buy(sku: String, count: Int?, done: () -> Unit) {
        val name = "$sku*${count ?: 1}"
        val order = orders.getOrPut(name) { UUID.randomUUID().toString() }
        if (busy) return
        busy = true
        scope.launch {
            try {
                wire.post("/shop", body("action" to "buy", "sku" to sku, "count" to count, "order" to order), order)
                orders.remove(name)
                Buzz.done(context); loadShop(); loadPurse(); done()
            } catch (error: WireError) { if (!error.offline) orders.remove(name); Buzz.fail(context); context.toast(error.message.orEmpty()); if (!error.offline) loadShop() } finally { busy = false }
        }
    }
    private var order = ""
    private var ordered = 0
    fun topUp(rub: Int) {
        val version = purse?.top?.version ?: return
        if (order.isEmpty() || ordered != rub) { order = UUID.randomUUID().toString(); ordered = rub }
        act("topup", "rub" to rub, "order" to order, "rateVersion" to version, key = order, fail = { order = ""; context.toast(it); scope.launch { loadPurse() } }) { answer -> order = ""; val next = readBill(answer); bill = next; prefs.edit().putString("bill", next.id).apply(); if (next.link.isNotEmpty()) openAddress(context, next.link, known = true) }
    }
    /** Whether the money has come. */
    suspend fun checkBill() {
        val now = bill ?: return
        try {
            val next = readBill(wire.get("/bank?topup=" + escape(now.id)))
            bill = next.copy(link = next.link.ifEmpty { now.link })
            if (next.state == "paid") { prefs.edit().remove("bill").apply(); Buzz.done(context); loadPurse(); loadShop() }
        } catch (error: WireError) { if (error.status == 404) { bill = null; prefs.edit().remove("bill").apply() } }
    }
    /** A bill left open when the app was closed. */
    suspend fun resume() {
        val id = prefs.getString("bill", null) ?: return
        if (bill != null) return
        try { val old = readBill(wire.get("/bank?topup=" + escape(id))); if (old.state == "pending") bill = old else prefs.edit().remove("bill").apply() } catch (_: WireError) { }
    }
    fun dropBill() { val now = bill ?: return; bill = null; prefs.edit().remove("bill").apply(); if (now.state == "pending") act("topup-cancel", "id" to now.id, fail = { }) }
    fun wipe() { prefs.edit().clear().apply() }
}
