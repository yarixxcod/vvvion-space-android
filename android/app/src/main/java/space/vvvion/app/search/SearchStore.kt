package space.vvvion.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One service of the page "Сервисы". The site sends the whole list, so a new one needs no new version of the app. */
internal data class Service(val id: String, val title: String, val text: String, val cover: String, val fresh: Boolean, val path: String)
/** A section or a service that can be opened by its name. */
internal data class Place(val id: String, val title: String, val text: String, val icon: String, val path: String, val cover: String)
/** One thing that was found. */
internal data class Hit(
    val id: String, val title: String, val note: String, val path: String, val image: String? = null, val icon: String = "",
    val song: Song? = null, val artist: String? = null, val person: Person? = null, val file: Stored? = null,
)
internal data class HitGroup(val kind: String, val items: List<Hit>)

internal fun readServices(all: JSONArray?) = all.each { Service(it.optString("id"), it.optString("title"), it.optString("text"), it.optString("cover"), it.optBoolean("fresh"), it.optString("path")) }.filter { it.id.isNotEmpty() && it.path.startsWith("/") && it.cover.startsWith("/") }
internal fun readPlaces(all: JSONArray?) = all.each { Place(it.optString("id"), it.optString("title"), it.optString("text"), it.optString("icon"), it.optString("path"), it.optString("cover")) }.filter { it.title.isNotEmpty() && (it.path.startsWith("/") || it.path.startsWith("act:")) && it.id != "apps" }
internal fun readHit(row: JSONObject): Hit {
    val song = row.optJSONObject("song")?.let { val src = it.optString("src"); if (src.startsWith("/")) Song(src, DesktopQrProtocol.ORIGIN + src, it.optString("title").ifEmpty { it.optString("file") }, it.optString("artist"), "") else null }
    val person = row.optJSONObject("person")?.let { Person(it.optString("id"), it.optString("name"), it.text("image")) }
    val file = row.optJSONObject("file")?.let { Stored(it.optString("id"), it.optBoolean("folder"), row.optString("title"), it.optLong("size"), it.optString("mime"), 0, place = it.optString("place"), parentName = row.text("note")) }
    return Hit(row.optString("id"), row.optString("title"), row.optString("note"), row.optString("path"), row.text("image"), row.optString("icon"), song, row.text("artist"), person, file)
}
/** The words of a request as they are compared: small letters, ё as е. */
internal fun plainWords(text: String) = text.lowercase().replace('ё', 'е').split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct().take(6)
/** Which signs of [text] stand out: every place where one of the words is. */
internal fun marksOf(text: String, words: List<String>): List<IntRange> {
    val low = text.lowercase().replace('ё', 'е')
    if (low.length != text.length) return emptyList()
    val out = ArrayList<IntRange>()
    var from = 0
    while (from < low.length) {
        val next = words.mapNotNull { word -> low.indexOf(word, from).takeIf { it >= 0 }?.let { it to word.length } }.minWithOrNull(compareBy({ it.first }, { -it.second })) ?: break
        out += next.first until next.first + next.second
        from = next.first + next.second
    }
    return out
}

/** The loupe and the list of services: both come from one address of the site and are remembered for the next start. */
internal class SearchStore(private val scope: CoroutineScope, private val wire: ChatWire, context: Context) {
    private val prefs = context.getSharedPreferences("search", Context.MODE_PRIVATE)
    var services by mutableStateOf<List<Service>?>(null); private set
    var start by mutableStateOf<List<Place>>(emptyList()); private set
    var query by mutableStateOf(""); private set
    var kind by mutableStateOf(""); private set
    /** What is shown and the words it was found by. Null: nothing has been looked for yet. */
    var groups by mutableStateOf<List<HitGroup>?>(null); private set
    var places by mutableStateOf<List<Place>>(emptyList()); private set
    var turned by mutableStateOf(""); private set
    var busy by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    var trouble by mutableStateOf<String?>(null); private set
    var recent by mutableStateOf(emptyList<String>()); private set
    /** The server is older than this app: the page of the site has the search and the services. */
    var missing by mutableStateOf(false); private set
    private var looking: Job? = null
    /** What the person keeps at the top of "Сервисы", in the order it was pinned. */
    var pins by mutableStateOf(prefs.getString("pins", "").orEmpty().split('\n').filter { it.isNotEmpty() }); private set
    fun pin(id: String) { pins = if (id in pins) pins - id else pins + id; prefs.edit().putString("pins", pins.joinToString("\n")).apply() }

    init {
        try { prefs.getString("home-${chatLang()}", null)?.let { take(JSONObject(it)) } } catch (_: JSONException) { }
        recent = try { JSONArray(prefs.getString("recent", "[]")).let { all -> (0 until all.length()).map { all.optString(it) } } } catch (_: JSONException) { emptyList() }
    }
    private fun take(row: JSONObject) { start = readPlaces(row.optJSONArray("places")); services = readServices(row.optJSONArray("services")).ifEmpty { null } ?: services }

    suspend fun load() {
        try {
            val row = wire.get("/search?lang=${chatLang()}")
            take(row)
            missing = false; trouble = null
            prefs.edit().putString("home-${chatLang()}", row.toString()).apply()
        } catch (error: WireError) { if (error.status == 404) missing = true else trouble = error.message }
    }

    fun type(text: String) { query = text.take(120); look(260) }
    fun choose(next: String) { kind = if (kind == next) "" else next; look(0) }
    private fun look(after: Long) {
        looking?.cancel()
        val words = query.trim()
        if (words.length < 2) { groups = null; places = emptyList(); turned = ""; busy = false; problem = null; return }
        busy = true
        looking = scope.launch {
            delay(after)
            try {
                val row = wire.get("/search?lang=${chatLang()}&q=${escape(words)}" + if (kind.isEmpty()) "" else "&kind=$kind")
                places = readPlaces(row.optJSONArray("places"))
                turned = row.optString("turned")
                groups = row.optJSONArray("groups").each { group -> HitGroup(group.optString("kind"), group.optJSONArray("items").each(::readHit)) }.filter { it.items.isNotEmpty() }
                problem = null
            } catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message; groups = emptyList(); places = emptyList() }
            busy = false
        }
    }
    fun again() = look(0)
    /** Something was opened: the words are worth keeping. */
    fun keep() { val words = query.trim(); if (words.length >= 2) save((listOf(words) + recent.filter { !it.equals(words, true) }).take(8)) }
    fun forget() = save(emptyList())
    fun forget(words: String) = save(recent - words)
    private fun save(next: List<String>) { recent = next; prefs.edit().putString("recent", JSONArray(next).toString()).apply() }
    fun clear() { looking?.cancel(); query = ""; kind = ""; groups = null; places = emptyList(); turned = ""; busy = false; problem = null }
    /** A new search that looks among [first] before anything else. */
    fun begin(first: String) { clear(); kind = first }
    fun wipe() { clear(); prefs.edit().clear().apply() }
}
