package space.vvvion.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One kind of food: its live price (null: not on sale), what one piece gives now and how many are in stock. */
internal data class Food(val id: String, val price: Long?, val joy: Int, val count: Int)
internal data class PetMark(val day: Int, val vubli: Long, val premium: Int, val badge: String?, val done: Boolean)
/** What a day of care has just brought. */
internal data class PetGift(val day: Int, val vubli: Long, val premium: Int, val badge: String?)
internal data class Pet(
    val name: String, val joy: Float, val mood: String, val good: Int, val full: Boolean, val favorite: String, val foods: List<Food>, val strokes: Int, /** The free piece of today, while it is not taken. */ val treat: String?,
    val cared: Boolean, val day: Int, val days: Int, val rests: Int, val best: Int, val marks: List<PetMark>, val remind: Boolean, val verified: Boolean, val balance: Long, val gained: Int, val gifts: List<PetGift>,
) {
    /** What is in stock stands first, then what can be bought. */
    val tray get() = foods.filter { it.count > 0 } + foods.filter { it.count == 0 && it.price != null }
}
internal fun readPet(row: JSONObject): Pet {
    val path = row.optJSONObject("path") ?: JSONObject()
    return Pet(row.optString("name"), row.optDouble("joy", 0.0).toFloat().coerceIn(0f, 100f), row.optString("mood"), row.optInt("good", 80), row.optBoolean("full"), row.optString("favorite"),
        row.optJSONArray("foods").each { Food(it.optString("id"), if (it.isNull("price")) null else it.optLong("price"), it.optInt("joy"), it.optInt("count")) }, row.optInt("strokes"), row.text("treat"),
        row.optBoolean("caredToday"), path.optInt("day"), path.optInt("days", 30), path.optInt("rests"), path.optInt("best"),
        path.optJSONArray("marks").each { PetMark(it.optInt("day"), it.optLong("vubli"), it.optInt("premiumDays"), it.text("badge"), it.optBoolean("done")) },
        row.optBoolean("remind"), row.optBoolean("verified", true), row.optLong("balance"), row.optInt("gained"), row.optJSONArray("gifts").each { PetGift(it.optInt("day"), it.optLong("vubli"), it.optInt("premiumDays"), it.text("badge")) })
}
internal fun foodTitle(id: String) = when (id) {
    "apple" -> tr("Яблоко", "Apple", "Алма"); "strawberry" -> tr("Клубника", "Strawberry", "Құлпынай"); "banana" -> tr("Банан", "Banana", "Банан"); "watermelon" -> tr("Арбуз", "Watermelon", "Қарбыз")
    "cookie" -> tr("Печенье", "Cookie", "Печенье"); "milk" -> tr("Молоко", "Milk", "Сүт"); "cheese" -> tr("Сыр", "Cheese", "Ірімшік"); "donut" -> tr("Пончик", "Donut", "Донат"); "cupcake" -> tr("Капкейк", "Cupcake", "Капкейк")
    "ice-cream" -> tr("Мороженое", "Ice cream", "Балмұздақ"); "pizza" -> tr("Пицца", "Pizza", "Пицца"); "burger" -> tr("Бургер", "Burger", "Бургер"); "sushi" -> tr("Суши с лососем", "Salmon sushi", "Лосось сушиі"); else -> id
}
internal fun foodPicture(id: String) = when (id) {
    "apple" -> R.drawable.food_apple; "strawberry" -> R.drawable.food_strawberry; "banana" -> R.drawable.food_banana; "watermelon" -> R.drawable.food_watermelon; "cookie" -> R.drawable.food_cookie; "milk" -> R.drawable.food_milk
    "cheese" -> R.drawable.food_cheese; "donut" -> R.drawable.food_donut; "cupcake" -> R.drawable.food_cupcake; "ice-cream" -> R.drawable.food_ice_cream; "pizza" -> R.drawable.food_pizza; "burger" -> R.drawable.food_burger; "sushi" -> R.drawable.food_sushi
    else -> R.drawable.food_cookie
}
/** The same rule as on the server: more pieces at once cost less each. */
internal const val FOOD_AT_ONCE = 100
internal fun foodDiscount(count: Int) = when { count >= 100 -> 15; count >= 50 -> 10; count >= 10 -> 5; else -> 0 }
internal fun foodCost(price: Long, count: Int): Long = maxOf(1L, (price * count * (100 - foodDiscount(count)) + 99) / 100)
internal fun careTitle(best: Int): String? = when { best >= 30 -> tr("Лучший друг виона", "Vion's best friend", "Вионның ең жақсы досы"); best >= 7 -> tr("Заботливый друг", "Caring friend", "Қамқор дос"); else -> null }

/** The pet of the account. Every meal is counted by the server; the phone only shows it. */
internal class PetStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    var now by mutableStateOf<Pet?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    /** The server does not know pets yet. */
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set

    suspend fun load() {
        if (!wire.signedIn()) return
        try { now = readPet(wire.get("/pet")); problem = null; missing = false } catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message }
    }
    fun refresh() { scope.launch { load() } }
    /** One deed. The answer is the pet as it is after it, or null when it did not work. */
    suspend fun act(quiet: Boolean = false, vararg pairs: Pair<String, Any?>): Pet? {
        if (busy) return null
        busy = true
        return try { readPet(wire.post("/pet", body(*pairs))).also { now = it } }
        catch (error: WireError) { if (!quiet) { Buzz.fail(context); context.toast(error.message.orEmpty()); if (!error.offline) load() }; null } finally { busy = false }
    }
    fun change(vararg pairs: Pair<String, Any?>) { scope.launch { if (act(false, *pairs) != null) Buzz.done(context) } }
}
