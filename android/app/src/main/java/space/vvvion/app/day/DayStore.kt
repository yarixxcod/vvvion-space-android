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

internal data class SkyHour(val label: String, val temp: Int, val code: Int, val rain: Int, val wind: Int)
internal data class SkyDay(val date: String, val min: Int, val max: Int, val code: Int, val sunrise: String = "", val sunset: String = "", val uv: Int? = null, val hours: List<SkyHour> = emptyList()) { val rain get() = hours.maxOfOrNull { it.rain } ?: 0 }
/** Beside the temperature; a part the source did not give is null. */
internal data class SkyMore(val pressure: Int?, val visibility: Int?, val uv: Int?, val cloud: Int?, val from: Int?, val gust: Int?)
internal data class Sky(val city: String, val temp: Int, val feels: Int, /** Kilometres an hour. */ val wind: Int, val humidity: Int, val code: Int, val days: List<SkyDay>, val place: String = "", val more: SkyMore? = null, val advice: String = "")
internal data class DayEvent(val id: String, val title: String, val at: Long, val minutes: Int)

private fun JSONObject.whole(key: String): Int? = if (has(key) && !isNull(key)) optInt(key) else null
internal fun readSky(row: JSONObject?): Sky? = row?.takeIf { it.has("temp") }?.let { Sky(it.optString("city"), it.optInt("temp"), it.optInt("feels"), it.optInt("wind"), it.optInt("humidity"), it.optInt("code"),
    it.optJSONArray("days").each { day -> SkyDay(day.optString("date"), day.optInt("min"), day.optInt("max"), day.optInt("code"), day.optString("sunrise"), day.optString("sunset"), day.whole("uv"),
        day.optJSONArray("hours").each { hour -> SkyHour(hour.optString("label"), hour.optInt("temp"), hour.optInt("code"), hour.optInt("rain"), hour.optInt("wind")) }) },
    it.optString("place"), it.optJSONObject("more")?.let { more -> SkyMore(more.whole("pressure"), more.whole("visibility"), more.whole("uv"), more.whole("cloud"), more.whole("windFrom"), more.whole("gust")) }, it.optString("advice")) }
/** The hours that are still ahead: the rest of today and then of tomorrow. [now]: the hour of the day. */
internal fun hoursAhead(days: List<SkyDay>, now: Int): List<SkyHour> {
    fun at(hour: SkyHour): Int = hour.label.substringBefore(':').toIntOrNull() ?: 0
    return days.firstOrNull()?.hours.orEmpty().filter { at(it) + 3 > now } + days.getOrNull(1)?.hours.orEmpty()
}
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

/** The lines of a city on a sheet of 1000 by 620, as the server drew them. */
internal class CityDraw(val roads: androidx.compose.ui.graphics.Path, val streets: androidx.compose.ui.graphics.Path, val water: androidx.compose.ui.graphics.Path)
internal fun readOutline(row: JSONObject): CityDraw? = try {
    fun path(name: String) = androidx.compose.ui.graphics.vector.PathParser().parsePathString(row.optString(name)).toPath()
    if (row.optString("roads").isEmpty() && row.optString("streets").isEmpty()) null else CityDraw(path("roads"), path("streets"), path("water"))
} catch (_: IllegalArgumentException) { null }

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

    /** The cities this account follows, on the site too. */
    var cities by mutableStateOf<List<String>>(emptyList()); private set
    /** The weather of the cities that were already looked at. */
    var seen by mutableStateOf<Map<String, Sky>>(emptyMap()); private set
    private suspend fun ask(city: String): JSONObject {
        val path = "/services?base=$BASE" + if (city.isEmpty()) "" else "&city=" + escape(city)
        var row = wire.get(path)
        // The source of the weather may need a few seconds for a new city.
        repeat(5) { if (!row.optBoolean("weatherLate")) return row; if (sky == null || !sky?.city.equals(city, true)) take(row); kotlinx.coroutines.delay(1_600); row = wire.get(path) }
        return row
    }
    private fun take(row: JSONObject) {
        sky = readSky(row.optJSONObject("weather")) ?: sky?.takeIf { row.isNull("weather") && it.city.equals(prefs.getString("city", it.city), true) }
        sky?.let { seen = seen + (it.city.lowercase() to it) }
        row.optJSONArray("cities")?.let { all -> cities = (0 until all.length()).map { all.optString(it) }.filter { it.isNotEmpty() } }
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
    /** Reads the weather of the followed cities one after another: the source does not like many questions at once. */
    fun look() = scope.launch { for (city in cities) if (city.lowercase() !in seen) try { readSky(ask(city).optJSONObject("weather"))?.let { seen = seen + (city.lowercase() to it) } } catch (_: WireError) { return@launch } }
    fun follow(city: String, on: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try { val all = wire.post("/services", body("action" to if (on) "city-add" else "city-drop", "city" to city)).optJSONArray("cities"); cities = if (all == null) cities else (0 until all.length()).map { all.optString(it) }; Buzz.done(context) }
            catch (error: WireError) { Buzz.fail(context); context.toast(if (error.status == 404 && on.not()) tr("Сервер ещё не обновлён", "The server is not updated yet", "Сервер әлі жаңармаған") else error.message.orEmpty()) } finally { busy = false }
        }
    }
    /** The outline of the city of the weather, by its name in small letters. */
    var outline by mutableStateOf<Pair<String, CityDraw>?>(null); private set
    /** The map of a new city takes the server a while: it is asked for a few times, and the screen does well without it. */
    suspend fun draw(city: String) {
        val key = city.lowercase()
        if (key.isEmpty() || outline?.first == key) return
        outline = null
        repeat(7) {
            val row = try { wire.get("/services?map=" + escape(city)) } catch (_: WireError) { return }
            val map = row.optJSONObject("map")
            if (map != null) { outline = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { readOutline(map) }?.let { key to it }; return }
            if (!row.optBoolean("late")) return
            kotlinx.coroutines.delay(4_000)
        }
    }
    fun wipe() { prefs.edit().clear().apply() }
}
