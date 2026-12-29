package space.vvvion.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal data class NewsRow(val id: String, val title: String, val url: String, val source: String, val country: String, val at: Long, val image: String, val text: String) {
    fun keep(): JSONObject = body("id" to id, "title" to title, "url" to url, "source" to source, "country" to country, "at" to at, "image" to image, "description" to text)
}
private fun web(address: String) = address.takeIf { it.startsWith("https://") || it.startsWith("http://") }.orEmpty()
internal fun readNews(all: JSONArray?): List<NewsRow> = all.each { row ->
    val url = web(row.optString("url"))
    if (url.isEmpty() || row.optString("title").isBlank()) null
    else NewsRow(row.optString("id").ifEmpty { url }, row.optString("title"), url, row.optString("source"), row.optString("country"), if (row.has("at")) row.optLong("at") else serverTime(row.optString("publishedAt")), row.text("image")?.takeIf { it.startsWith("https://") }.orEmpty(), row.text("description").orEmpty())
}.distinctBy { it.id }
internal val NEWS_LANDS = listOf("KZ", "RU", "UZ", "KG", "BY")
internal val NEWS_THEMES = listOf("main", "economy", "tech", "science", "sport", "culture", "auto")
private fun landName(id: String) = when (id) { "KZ" -> tr("Казахстан", "Kazakhstan", "Қазақстан"); "RU" -> tr("Россия", "Russia", "Ресей"); "UZ" -> tr("Узбекистан", "Uzbekistan", "Өзбекстан"); "KG" -> tr("Кыргызстан", "Kyrgyzstan", "Қырғызстан"); "BY" -> tr("Беларусь", "Belarus", "Беларусь"); else -> id }
private fun themeName(id: String) = when (id) {
    "kept" -> tr("Сохранённое", "Saved", "Сақталған"); "main" -> tr("Главное", "Top", "Басты"); "economy" -> tr("Экономика", "Economy", "Экономика"); "tech" -> tr("Технологии", "Tech", "Технология"); "science" -> tr("Наука", "Science", "Ғылым")
    "sport" -> tr("Спорт", "Sport", "Спорт"); "culture" -> tr("Культура", "Culture", "Мәдениет"); else -> tr("Авто", "Cars", "Авто")
}

/** The news of the countries a person chose. What is saved stays on this phone. */
internal class NewsStore(private val scope: CoroutineScope, private val wire: ChatWire, context: Context) {
    private val prefs = context.getSharedPreferences("news", Context.MODE_PRIVATE)
    var lands by mutableStateOf(NEWS_LANDS.filter { it in prefs.getString("lands", "").orEmpty().split(',') }.ifEmpty { NEWS_LANDS }); private set
    var theme by mutableStateOf("main"); private set
    var words by mutableStateOf(""); private set
    var rows by mutableStateOf<List<NewsRow>?>(null); private set
    var kept by mutableStateOf(try { readNews(JSONArray(prefs.getString("kept", "[]"))) } catch (_: org.json.JSONException) { emptyList() }); private set
    var problem by mutableStateOf<String?>(null); private set
    var missing by mutableStateOf(false); private set
    /** The story that is open over the list. */
    var reading by mutableStateOf<NewsRow?>(null)
    private val read = HashMap<String, List<NewsRow>>()
    private var job: Job? = null
    private var loadedAt = 0L
    val shown get() = if (theme == "kept") kept else rows

    suspend fun load() {
        if (theme == "kept") return
        val key = "$theme|$words|$lands"
        try {
            val row = wire.get("/services?news=" + lands.joinToString(",") + "&topic=$theme" + if (words.isBlank()) "" else "&q=" + escape(words.trim()))
            if (!row.has("news")) { missing = true; return }
            val next = readNews(row.optJSONArray("news"))
            read[key] = next; loadedAt = System.currentTimeMillis(); problem = null
            if (key == "$theme|$words|$lands") rows = next
        } catch (error: WireError) { problem = error.message }
    }
    /** Coming back to the screen does not ask again for what was read a minute ago. */
    fun wake() { if (rows == null || System.currentTimeMillis() - loadedAt > 120_000) again() }
    private fun again(wait: Long = 0) { job?.cancel(); rows = read["$theme|$words|$lands"]; problem = null; job = scope.launch { delay(wait); load() } }
    fun pick(next: String) { theme = next; if (next != "kept") again() }
    fun find(next: String) { words = next.take(80); if (theme == "kept") theme = "main"; again(500) }
    fun land(id: String) { val next = if (id in lands) lands - id else lands + id; if (next.isEmpty()) return; lands = NEWS_LANDS.filter { it in next }; prefs.edit().putString("lands", lands.joinToString(",")).apply(); if (theme != "kept") again() }
    fun save(row: NewsRow) { kept = if (kept.any { it.id == row.id }) kept.filter { it.id != row.id } else (listOf(row) + kept).take(200); prefs.edit().putString("kept", JSONArray().apply { kept.forEach { put(it.keep()) } }.toString()).apply() }
}

@Composable
internal fun NewsScreen(store: NewsStore, low: Dp, guest: Boolean) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    var finding by remember { mutableStateOf(store.words.isNotEmpty()) }
    var lands by remember { mutableStateOf(false) }
    LaunchedEffect(shown) { if (shown) store.wake() }
    Refreshable({ store.load() }, Modifier.fillMaxSize()) {
        val rows = store.shown
        LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "themes") { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (id in NEWS_THEMES + "kept") Chip(themeName(id), store.theme == id, if (id == "kept") Icons.Bookmark else null) { store.pick(id) } } }
            item(key = "tools") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (finding) { Box(Modifier.weight(1f)) { SearchField(store.words, { store.find(it) }, tr("Поиск по новостям", "Search the news", "Жаңалықтардан іздеу")) }; RoundButton(Icons.Close, tr("Закрыть поиск", "Close the search", "Іздеуді жабу"), { finding = false; if (store.words.isNotEmpty()) store.find("") }) }
                else { IconButton(Icons.Globe, if (store.lands.size == NEWS_LANDS.size) tr("Все страны", "All countries", "Барлық елдер") else store.lands.joinToString(", ", transform = ::landName), Modifier.weight(1f), quiet = true) { lands = true }; if (!guest) RoundButton(Lucide.Find, tr("Поиск по новостям", "Search the news", "Жаңалықтардан іздеу"), { finding = true }) }
            } }
            when {
                rows == null && store.problem == null -> item(key = "wait") { Box(Modifier.fillMaxWidth().height(220.dp), Alignment.Center) { Spinner(30.dp) } }
                rows == null -> item(key = "bad") { Hint(tr("Новости не загрузились", "The news did not load", "Жаңалықтар жүктелмеді"), store.problem, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } }
                rows.isEmpty() -> item(key = "none") { if (store.theme == "kept") Hint(tr("Здесь будет сохранённое", "Saved news will be here", "Мұнда сақталғандар болады"), tr("Нажмите на закладку у новости.", "Tap the bookmark of a story.", "Жаңалықтың бетбелгісін басыңыз.")) else Hint(tr("Ничего не нашлось", "Nothing found", "Ештеңе табылмады"), tr("Попробуйте другую тему или страну.", "Try another topic or country.", "Басқа тақырып не елді таңдаңыз.")) }
                else -> itemsIndexed(rows, key = { _, row -> row.id }) { at, row -> if (at == 0 && row.image.isNotEmpty() && store.theme != "kept") Lead(store, row) else Story(store, row) }
            }
        }
    }
    store.reading?.let { row -> ArticleScreen(store, row) { store.reading = null } }
    if (lands) Sheet(tr("Страны", "Countries", "Елдер"), { lands = false }) { for (id in NEWS_LANDS) Tick(landName(id), id in store.lands) { store.land(id) } }
}
@Composable
private fun Under(store: NewsStore, row: NewsRow) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val on = store.kept.any { it.id == row.id }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(listOf(row.source, if (row.at > 0) listTime(row.at) else "").filter { it.isNotEmpty() }.joinToString(", "), Modifier.weight(1f), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        RoundButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), { ChatFiles.shareText(context, row.title + "\n" + row.url) })
        RoundButton(Icons.Bookmark, if (on) tr("Убрать из сохранённого", "Remove from saved", "Сақталғаннан алып тастау") else tr("Сохранить", "Save", "Сақтау"), { store.save(row); Buzz.done(context) }, on = on)
    }
}
/** The menu of a story under a long touch: the same steps as at its foot, and the words of it for a model. */
@Composable
private fun Modifier.story(store: NewsStore, row: NewsRow): Modifier {
    val host = LocalHost.current
    val context = androidx.compose.ui.platform.LocalContext.current
    return holds({ HoldMenu(row.title, row.source, { Mark(Icons.News, LocalPalette.current.accentText, 48.dp) }, deeds = listOf(
        Deed(Lucide.Next, tr("Читать", "Read", "Оқу")) { store.reading = row },
        Deed(Lucide.Robot, tr("Спросить ИИ", "Ask the AI", "ЖИ-дан сұрау")) { host.talk("", tr("Расскажи подробнее и проверь по источникам: ", "Tell me more and check the sources: ", "Толығырақ айтып, дереккөздерді тексер: ") + row.title + "\n" + row.url, emptyList()) },
        Deed(Icons.Bookmark, if (store.kept.any { it.id == row.id }) tr("Убрать из сохранённого", "Remove from saved", "Сақталғаннан алып тастау") else tr("Сохранить", "Save", "Сақтау")) { store.save(row) },
        shareDeed(context, row.url), copyDeed(context, row.url),
    )) }, role = Role.Button, sink = false, onClick = { store.reading = row })
}
@Composable
private fun Shot(address: String, modifier: Modifier) { val pictures = LocalPictures.current; Box(modifier.background(LocalPalette.current.soft)) { if (pictures != null) AsyncImage(address, null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
@Composable
private fun Lead(store: NewsStore, row: NewsRow) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().plate(p, round = 26.dp).story(store, row)) {
        Shot(row.image, Modifier.fillMaxWidth().aspectRatio(16f / 9))
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp)) {
            Text(row.title, Modifier.padding(end = 8.dp), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (row.text.isNotEmpty()) Text(row.text, Modifier.padding(end = 8.dp), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Under(store, row)
        }
    }
}
@Composable
private fun Story(store: NewsStore, row: NewsRow) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().plate(p, round = 22.dp).story(store, row).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 2.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), Arrangement.spacedBy(12.dp)) {
            Text(row.title, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (row.image.isNotEmpty()) Shot(row.image, Modifier.size(84.dp, 66.dp).clip(RoundedCornerShape(14.dp)))
        }
        Under(store, row)
    }
}
