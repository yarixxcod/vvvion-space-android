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
    /** The look a person has made, its number, and the number of the one that is being drawn now. */ val look: LookCode? = null, val lookId: String = "", val drawing: String? = null,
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
        row.optBoolean("remind"), row.optBoolean("verified", true), row.optLong("balance"), row.optInt("gained"), row.optJSONArray("gifts").each { PetGift(it.optInt("day"), it.optLong("vubli"), it.optInt("premiumDays"), it.text("badge")) },
        readLook(row.optJSONObject("look")?.optJSONArray("code")), row.optJSONObject("look")?.optString("id").orEmpty(), row.text("drawing"))
}
internal data class LookCard(val id: String, val title: String, val code: LookCode)
internal fun readLookCard(row: JSONObject?): LookCard? { if (row == null) return null; return LookCard(row.optString("id"), row.optString("title"), readLook(row.optJSONArray("code")) ?: return null) }
/** The looks a person has, and how many more can be drawn today. */
internal data class LookShelf(val looks: List<LookCard>, val left: Int, val limit: Int)
internal fun readLookShelf(row: JSONObject): LookShelf? = if (!row.has("limit")) null else LookShelf(row.optJSONArray("looks").each { one -> readLookCard(one) }, row.optInt("left"), row.optInt("limit"))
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

    /** Told whenever the server says what it wears: the same figure stands beside the answers of the assistant. */ var onLook: (JSONObject?) -> Unit = { }
    /** The look was changed somewhere else in the app. */
    fun dress(card: LookCard?) { val pet = now ?: return; if (pet.lookId != card?.id.orEmpty()) now = pet.copy(look = card?.code, lookId = card?.id.orEmpty()) }
    private fun put(row: JSONObject): Pet { val next = readPet(row); now = next; if (row.has("look")) onLook(row.optJSONObject("look")); return next }

    suspend fun load() {
        if (!wire.signedIn()) return
        try { put(wire.get("/pet")); problem = null; missing = false } catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message }
    }
    fun refresh() { scope.launch { load() } }

    // ---------- the look ----------
    /** The editor of the look is open, and what is prepared in it. It lives here and not on the screen: choosing a photo leaves the screen. */
    var panel by mutableStateOf(false)
    var words by mutableStateOf("")
    var pattern by mutableStateOf<LookPattern?>(null)
    /** The chosen photo is being read. */ var taking by mutableStateOf(false); private set
    fun take(uri: android.net.Uri) {
        if (taking) return
        taking = true
        scope.launch {
            try {
                val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { lookPicture(context, uri) }
                if (next == null) context.toast(tr("Эту картинку открыть не удалось. Выберите другую", "This picture did not open. Choose another one", "Бұл сурет ашылмады. Басқасын таңдаңыз")) else pattern = next
            } finally { taking = false }
        }
    }
    var shelf by mutableStateOf<LookShelf?>(null); private set
    /** The server is older than the looks. */ var lookless by mutableStateOf(false); private set
    /** The number of the drawing that goes on, and what is ready of it. */
    var drawing by mutableStateOf<String?>(null); private set
    var sketch by mutableStateOf<LookCode?>(null); private set
    /** Grows by one with every new look that is ready: the pet is glad about it. */ var turned by mutableStateOf(0); private set
    suspend fun loadShelf() { try { shelf = readLookShelf(wire.get("/pet?look=all")); lookless = shelf == null } catch (error: WireError) { context.toast(error.message.orEmpty()) } }
    /** Sends the wish. The model draws on the server, with this screen or without it. */
    suspend fun draw(text: String, picture: String): Boolean {
        if (busy || drawing != null) return false
        busy = true
        return try { val job = wire.post("/pet", body("action" to "look-draw", "text" to text, "image" to picture)); sketch = null; drawing = job.text("id"); if (drawing == null) lookless = true; drawing != null }
        catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()); false } finally { busy = false }
    }
    /** Asks how far the drawing is and shows every part as soon as it is there. Goes on with one that was begun before. */
    suspend fun follow() {
        val id = drawing ?: now?.drawing ?: return
        drawing = id
        var missed = 0
        while (true) {
            kotlinx.coroutines.delay(if (missed > 0) 2_400 else 900)
            val row = try { wire.get("/pet?look=" + escape(id)) } catch (error: WireError) { if (++missed > 12) { context.toast(error.message.orEmpty()); break }; continue }
            missed = 0
            val code = readLook(row.optJSONArray("code"))
            when (row.optString("state")) {
                "drawing" -> if (code != null && (sketch == null || code.size >= (sketch?.size ?: 0))) sketch = code
                "ready" -> { now = now?.copy(look = code, lookId = id, drawing = null); onLook(row); Buzz.done(context); turned++; break }
                else -> { Buzz.fail(context); context.toast(row.optString("error").ifEmpty { tr("Не получилось. Попробуйте ещё раз", "It did not work. Try again", "Болмады. Қайталап көріңіз") }); break }
            }
        }
        now = now?.copy(drawing = null); drawing = null; sketch = null
    }
    /** One deed. The answer is the pet as it is after it, or null when it did not work. */
    suspend fun act(quiet: Boolean = false, vararg pairs: Pair<String, Any?>): Pet? {
        if (busy) return null
        busy = true
        return try { put(wire.post("/pet", body(*pairs))) }
        catch (error: WireError) { if (!quiet) { Buzz.fail(context); context.toast(error.message.orEmpty()); if (!error.offline) load() }; null } finally { busy = false }
    }
    fun change(vararg pairs: Pair<String, Any?>) { scope.launch { if (act(false, *pairs) != null) Buzz.done(context) } }
}
