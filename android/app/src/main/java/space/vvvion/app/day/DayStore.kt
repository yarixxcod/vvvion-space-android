package space.vvvion.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal data class SkyDay(val date: String, val min: Int, val max: Int, val code: Int)
internal data class Sky(val city: String, val temp: Int, val feels: Int, /** Kilometres an hour. */ val wind: Int, val humidity: Int, val code: Int, val days: List<SkyDay>)
internal data class DayEvent(val id: String, val title: String, val at: Long, val minutes: Int)

internal fun readSky(row: JSONObject?): Sky? = row?.takeIf { it.has("temp") }?.let { Sky(it.optString("city"), it.optInt("temp"), it.optInt("feels"), it.optInt("wind"), it.optInt("humidity"), it.optInt("code"),
    it.optJSONArray("days").each { day -> SkyDay(day.optString("date"), day.optInt("min"), day.optInt("max"), day.optInt("code")) }) }
/** How much of every currency one rouble is worth. */
internal fun readRates(all: JSONArray?): Map<String, Double> = all.each { row -> row.optDouble("value").takeIf { it.isFinite() && it > 0 }?.let { row.optString("code") to it } }.filter { it.first.length == 3 }.toMap()
internal fun exchange(amount: Double, from: String, to: String, rates: Map<String, Double>): Double? {
    val one = if (from == BASE) 1.0 else rates[from] ?: return null
    val other = if (to == BASE) 1.0 else rates[to] ?: return null
    return amount / one * other
}
internal const val BASE = "RUB"
/** Two signs after the point; a very small sum keeps more, or it would turn into nothing. */
internal fun sumText(value: Double): String = String.format(Locale.ROOT, if (value != 0.0 && value < .1) "%.4f" else "%,.2f", value).replace(',', '\u00a0').replace('.', if (chatLang() == "en") '.' else ',')
/** The codes of the weather service, brought down to what an icon can show. */
internal fun skyKind(code: Int): String = when (code) {
    113 -> "sun"; 116 -> "part"
    200, 386, 389, 392, 395 -> "storm"
    179, 182, 185, 227, 230, 281, 284, 311, 314, 317, 320, 323, 326, 329, 332, 335, 338, 350, 362, 365, 368, 371, 374, 377 -> "snow"
    176, 263, 266, 293, 296, 299, 302, 305, 308, 353, 356, 359 -> "rain"
    143, 149, 248, 260 -> "fog"
    else -> "cloud"
}

/** What the day brings: the weather, the rates and the nearest events. The city is the one chosen here, else the one kept on the site. */
internal class DayStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("day", Context.MODE_PRIVATE)
    var sky by mutableStateOf<Sky?>(null); private set
    var rates by mutableStateOf<Map<String, Double>>(emptyMap()); private set
    var events by mutableStateOf<List<DayEvent>>(emptyList()); private set
    var ready by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    /** A server without these answers: the page of the site shows them. */
    var missing by mutableStateOf(false); private set

    private suspend fun ask(city: String) = wire.get("/services?base=$BASE" + if (city.isEmpty()) "" else "&city=" + escape(city))
    private fun take(row: JSONObject) {
        sky = readSky(row.optJSONObject("weather"))
        // The source of the rates may be silent for a minute: the last ones are better than none.
        rates = readRates(row.optJSONArray("rates")).ifEmpty { rates }
        events = row.optJSONArray("calendar").each { DayEvent(it.optString("id"), it.optString("title"), serverTime(it.optString("at")), it.optInt("durationMin")) }
        ready = true; problem = null; missing = false
    }
    /** [home]: the city of the account, for those who have not chosen one. */
    suspend fun load(home: String = "") {
        val own = prefs.getString("city", "").orEmpty()
        try {
            val row = ask(own)
            take(if (own.isEmpty() && home.isNotEmpty() && row.isNull("weather")) ask(home) else row)
        } catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message }
    }
    fun choose(city: String, done: () -> Unit) {
        val next = city.trim().take(60)
        if (busy || next.length < 2) return
        busy = true
        scope.launch {
            try {
                val row = ask(next)
                if (row.isNull("weather")) context.toast(tr("Погода для этого города не нашлась", "No weather for this city", "Бұл қаланың ауа райы табылмады"))
                else { prefs.edit().putString("city", next).apply(); take(row); done() }
            } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = false }
        }
    }
    fun wipe() { prefs.edit().clear().apply() }
}
