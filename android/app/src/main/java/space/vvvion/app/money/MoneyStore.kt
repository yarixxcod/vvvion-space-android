package space.vvvion.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.Locale

internal data class Payment(val id: String, val out: Boolean, val amount: Long, val at: Long, val title: String)
internal data class Purse(val balance: Long, /** How many vubles one rouble buys; 0: not known. */ val rate: Double, val history: List<Payment>, val code: String?, val earned: Long)
internal data class Ware(val sku: String, val title: String, val price: Long, val shelf: String, val note: String) { val persona get() = sku.removePrefix("persona:").takeIf { it != sku } }

internal fun readPurse(row: JSONObject) = Purse(row.optLong("balance"), row.optJSONObject("rate")?.optDouble("baseVubPerRub")?.takeIf { it.isFinite() && it > 0 } ?: 0.0,
    row.optJSONArray("history").each { Payment(it.optString("id"), it.optString("kind") == "out", it.optLong("amount"), serverTime(it.optString("at")), it.optString("title")) },
    row.optJSONObject("invite")?.text("code"), row.optJSONObject("invite")?.optLong("earned") ?: 0)
internal fun readWares(row: JSONObject) = row.optJSONArray("items").each { Ware(it.optString("sku"), it.optString("title"), it.optLong("price"), it.optString("section"), it.optString("note")) }.filter { it.sku.isNotEmpty() && it.title.isNotEmpty() }

internal fun grouped(value: Long): String = String.format(Locale.ROOT, "%,d", value).replace(',', '\u00a0')
/** "1 вубль", "22 вубля", "1 240 вублей". */
internal fun vubles(value: Long): String {
    val n = kotlin.math.abs(value)
    val word = when { n % 100 in 11..14 -> "вублей"; n % 10 == 1L -> "вубль"; n % 10 in 2..4 -> "вубля"; else -> "вублей" }
    return grouped(value) + "\u00a0" + tr(word, if (n == 1L) "vuble" else "vubles", "вубль")
}

/** The wallet and the shop, as the account has them now. Paying stays on the page of the site, which confirms it. */
internal class MoneyStore(private val wire: ChatWire) {
    var purse by mutableStateOf<Purse?>(null); private set
    var purseProblem by mutableStateOf<String?>(null); private set
    var wares by mutableStateOf<List<Ware>?>(null); private set
    /** What the shop says about the wallet. Null: a guest. */
    var balance by mutableStateOf<Long?>(null); private set
    var waresProblem by mutableStateOf<String?>(null); private set
    /** A server without these answers: the page of the site shows the section. */
    var noPurse by mutableStateOf(false); private set
    var noShop by mutableStateOf(false); private set

    suspend fun loadPurse() {
        try { purse = readPurse(wire.get("/bank")); purseProblem = null; noPurse = false }
        catch (error: WireError) { if (error.status == 404) noPurse = true; purseProblem = error.message }
    }
    suspend fun loadShop() {
        try {
            val row = wire.get("/shop")
            wares = readWares(row)
            balance = row.optJSONObject("wallet")?.takeIf { !it.isNull("balance") }?.optLong("balance")
            waresProblem = null; noShop = false
        } catch (error: WireError) { if (error.status == 404) noShop = true; waresProblem = error.message }
    }
}
