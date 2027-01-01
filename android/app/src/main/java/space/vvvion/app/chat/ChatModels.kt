package space.vvvion.app

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

internal data class Person(val id: String, val name: String, val image: String?, val relation: String = "")
internal data class Room(
    val id: String, val group: Boolean, val title: String, val preview: String, val at: Long, val unread: Int, val image: String?,
    val peerId: String?, val online: Boolean, val mine: Boolean, val files: Boolean, val saved: Boolean,
    val pinned: Boolean = false, val muted: Boolean = false,
)
internal data class ChatFile(val id: String, val name: String, val mime: String, val size: Long, val local: String? = null, /** The address on the site, for files that are not of a chat. */ val url: String? = null) {
    val picture get() = mime.startsWith("image/")
    val video get() = mime.startsWith("video/")
    val music get() = !voice && (mime.startsWith("audio/") || Regex("\\.(mp3|m4a|flac|aac|wav)$", RegexOption.IGNORE_CASE).containsMatchIn(name))
    val voice get() = Regex("^voice\\.|\\.(ogg|opus)$", RegexOption.IGNORE_CASE).containsMatchIn(name)
    val extension get() = name.substringAfterLast('.', "").takeIf { it.length in 1..5 }.orEmpty()
    val readable get() = CODE.containsMatchIn(name) || mime.startsWith("text/")
    private companion object {
        val CODE = Regex("\\.(txt|md|log|conf|cfg|ini|env|sh|bash|bat|ps1|py|js|mjs|cjs|jsx|ts|tsx|json|ya?ml|toml|xml|html?|css|scss|sql|go|rs|java|kt|kts|swift|c|h|cpp|cs|php|rb|lua|gradle|csv)$", RegexOption.IGNORE_CASE)
    }
}
internal data class Reaction(val kind: String, val count: Int, val mine: Boolean)
internal data class Quote(val id: String, val name: String, val text: String)
internal data class PlaceCard(val kind: String, val title: String, val note: String, val path: String, val id: String = "", val image: String? = null, val lat: Double = 0.0, val lon: Double = 0.0)
internal fun readPlace(row: JSONObject) = PlaceCard(row.optString("kind"), row.optString("title"), row.optString("note"), row.optString("path"), row.optString("id"), row.text("image"), row.optDouble("lat", 0.0), row.optDouble("lon", 0.0))
internal data class ShelfItem(val id: String, val messageId: String, val name: String, val mime: String, val size: Long, val at: Long, val from: String, val url: String?)

/** One message. [local] ones have not been confirmed by the server yet. */
internal data class Message(
    val id: String, val userId: String, val name: String, val image: String?, val text: String, val mine: Boolean,
    val stamp: String, val at: Long, val read: Boolean = false, val edited: Boolean = false, val ai: Boolean = false,
    val likes: Int = 0, val liked: Boolean = false, val reactions: List<Reaction> = emptyList(), val files: List<ChatFile> = emptyList(),
    val quote: Quote? = null, val sticker: String? = null, val stickerLabel: String = "", val cards: List<PlaceCard> = emptyList(),
    val local: Boolean = false, val problem: String? = null, val sending: Float? = null, val waiting: Boolean = false, val sendingFile: Int = 0,
)

internal fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }
internal fun <T> JSONArray?.each(read: (JSONObject) -> T?): List<T> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it)?.let(read) }

internal fun readPerson(row: JSONObject) = Person(row.optString("id"), row.optString("name"), row.text("image"), row.optString("relation"))
internal fun readRoom(row: JSONObject) = Room(
    row.optString("id"), row.optString("kind") == "group", row.optString("title"), row.optString("preview"), serverTime(row.optString("at")),
    row.optInt("unread"), row.text("image"), row.text("peerId"), row.optBoolean("online"), row.optBoolean("mine"), row.optBoolean("files"), row.optBoolean("saved"),
    row.optBoolean("pinned"), row.optBoolean("muted"),
)
internal fun readMessage(row: JSONObject): Message {
    val stamp = row.optString("createdAt")
    val sticker = row.optJSONObject("sticker")
    return Message(
        row.optString("id"), row.optString("userId"), row.optString("name"), row.text("image"), row.optString("body"), row.optBoolean("mine"),
        stamp, serverTime(stamp), row.optBoolean("read"), !row.isNull("editedAt") && row.has("editedAt"), row.optBoolean("ai"),
        row.optInt("likes"), row.optBoolean("liked"),
        row.optJSONArray("reactions").each { Reaction(it.optString("reaction"), it.optInt("count"), it.optBoolean("mine")) },
        row.optJSONArray("files").each { ChatFile(it.optString("id"), it.optString("name"), it.optString("mime"), it.optLong("size")) },
        row.optJSONObject("replyTo")?.let { Quote(it.optString("id"), it.optString("name"), it.optString("body")) },
        sticker?.let { it.optString("url").ifEmpty { stickerGlyph(it.optString("code")) } }?.ifEmpty { null }, sticker?.optString("label").orEmpty(),
        row.optJSONArray("cards").each(::readPlace),
    )
}
internal fun readShelf(row: JSONObject) = ShelfItem(row.optString("id"), row.optString("messageId"), row.optString("name"), row.optString("mime"), row.optLong("size"), serverTime(row.optString("at")), row.optString("from"), row.text("url"))

private val STAMP = Regex("^(\\d{4})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d{1,9}))?\\s*(Z|[+-]\\d{2}(?::?\\d{2})?)?$")
/** Time as PostgreSQL writes it: "2026-12-26 00:03:12.123456+00". java.time is missing before Android 8. */
internal fun serverTime(value: String): Long {
    val m = STAMP.matchEntire(value.trim()) ?: return 0
    val (year, month, day, hour, minute, second, fraction, zone) = m.destructured
    val calendar = GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT)
    calendar.clear()
    calendar.set(year.toInt(), month.toInt() - 1, day.toInt(), hour.toInt(), minute.toInt(), second.toInt())
    val digits = zone.filter(Char::isDigit)
    val offset = if (digits.isEmpty()) 0 else (digits.take(2).toInt() * 60 + digits.drop(2).ifEmpty { "0" }.toInt()) * if (zone.startsWith("-")) -1 else 1
    return calendar.timeInMillis + fraction.padEnd(3, '0').take(3).ifBlank { "0" }.toInt() - offset * 60_000L
}

internal fun clock(at: Long): String = if (at <= 0) "" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))
internal fun dayKey(at: Long): Int = Calendar.getInstance().run { timeInMillis = at; get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR) }
internal fun dayName(at: Long, now: Long = System.currentTimeMillis()): String = when (dayKey(at)) {
    dayKey(now) -> tr("Сегодня", "Today", "Бүгін")
    dayKey(now - 86_400_000L) -> tr("Вчера", "Yesterday", "Кеше")
    else -> SimpleDateFormat(if (dayKey(at) / 1000 == dayKey(now) / 1000) "d MMMM" else "d MMMM yyyy", Locale(chatLang())).format(Date(at))
}
/** Time in a list: the clock today, a word for yesterday, a short date before that. */
/** The date of a row. The formatter is dear to make, so it is kept with the language it was made for. */
private var dayFormat: Pair<String, SimpleDateFormat>? = null
@Synchronized private fun shortDay(at: Long): String { val lang = chatLang(); val now = dayFormat?.takeIf { it.first == lang } ?: (lang to SimpleDateFormat("d MMM", Locale(lang))).also { dayFormat = it }; return now.second.format(Date(at)) }
internal fun listTime(at: Long, now: Long = System.currentTimeMillis()): String {
    if (at <= 0) return ""
    val day = dayKey(at)
    return when (day) { dayKey(now) -> clock(at); dayKey(now - 86_400_000L) -> tr("Вчера", "Yesterday", "Кеше"); else -> shortDay(at) }
}
internal fun sizeText(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f", bytes / 1073741824.0).removeSuffix(".0") + tr(" ГБ", " GB", " ГБ")
    bytes < 1024 -> "$bytes ${tr("Б", "B", "Б")}"
    bytes < 1024 * 1024 -> "${maxOf(1, bytes / 1024)} ${tr("КБ", "KB", "КБ")}"
    else -> String.format(Locale.getDefault(), if (bytes >= 10L * 1024 * 1024) "%.0f" else "%.1f", bytes / 1048576.0) + " " + tr("МБ", "MB", "МБ")
}
internal fun duration(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

internal fun links(text: String): List<String> = Regex("https?://[^\\s<>\"`]+", RegexOption.IGNORE_CASE).findAll(text).map { it.value.trimEnd('.', ',', '!', '?', ';', ':', ')') }.distinct().toList()
internal fun shortLink(url: String): String = url.replace(Regex("^https?://(?:www\\.)?", RegexOption.IGNORE_CASE), "").trimEnd('/').let { if (it.length > 34) it.take(32) + "…" else it }
/** "/ai question" asks about the chat. A bare "/ai" asks for the digest. Null: an ordinary message. */
internal fun aiCommand(text: String): String? = Regex("^/(?:ai|ии)(?:\\s+([\\s\\S]*))?$", RegexOption.IGNORE_CASE).matchEntire(text.trim())?.let { it.groupValues[1].trim().take(1500) }

/**
 * Keeps what is still being sent under the confirmed messages, without showing anything twice.
 * [hidden]: messages the server has already made from the first files of what is still going; the row that shows the progress stands for them.
 */
internal fun mergeMessages(old: List<Message>, page: List<Message>, confirmed: Set<String>, hidden: Set<String> = emptySet()): List<Message> {
    val fresh = page.filter { it.id !in hidden }.distinctBy { it.id }
    val ids = fresh.mapTo(HashSet()) { it.id }
    val first = fresh.firstOrNull()
    val before = if (first == null) emptyList() else old.filter { !it.local && it.id !in ids && it.at < first.at }
    return before + fresh + old.filter { it.local && it.id !in confirmed }
}
/** A message has reached the server and gets its name there. The server may have told about it earlier than it answered: then its own row stays, and only that one. */
internal fun settleMessages(all: List<Message>, localId: String, realId: String): List<Message> =
    if (realId.isNotEmpty() && all.any { it.id == realId }) all.filter { it.id != localId }
    else all.map { if (it.id == localId) it.copy(id = realId.ifEmpty { localId }, local = false, sending = null, waiting = false, problem = null, stamp = "") else it }
/** The server writes this in Russian for every language. */
internal fun previewText(preview: String) = if (preview == "Нет сообщений") tr("Нет сообщений", "No messages yet", "Хабарлама жоқ") else preview

/** The longest message between people and the longest question to a model, as the server takes them. */
internal const val TEXT_MAX = 4_000
internal const val QUESTION_MAX = 24_000

// ---------- which screen an address opens ----------

internal sealed interface ChatPlace {
    data class Ai(val chatId: String? = null) : ChatPlace
    data class People(val roomId: String? = null) : ChatPlace
    data class Feed(val postId: String? = null) : ChatPlace
    data object Storage : ChatPlace
    data class Projects(/** One thing of them, from the search. */ val item: String? = null) : ChatPlace
    data object Services : ChatPlace
    /** One of [INNER]: the wallet, the shop, the weather or the rates. */
    data class Inner(val section: String, /** A room of "Досуг". */ val part: String = "", /** A book of it. */ val item: String? = null) : ChatPlace
    data object Profile : ChatPlace
}
internal const val AGENT_ROOM = "vvvion-agent-notices"
/** Null: the page of the site shows this address. Unknown parameters always go to the site. */
internal fun chatPlace(address: String?): ChatPlace? {
    if (address == null) return null
    val rest = address.removePrefix("https://vvvion.space").ifEmpty { "/" }
    if (!rest.startsWith("/") || rest.startsWith("//") || rest.contains('#')) return null
    val path = rest.substringBefore('?').trimEnd('/').ifEmpty { "/" }
    val query = rest.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to it.substringAfter('=', "") } - "lang"
    val id = Regex("^[A-Za-z0-9_-]{8,80}$")
    return when {
        path.startsWith("/messages/") && query.isEmpty() -> path.removePrefix("/messages/").takeIf { id.matches(it) }?.let { ChatPlace.People(it) }
        path == "/messages" || path == "/c/messages" -> if ((query - "room").isEmpty()) ChatPlace.People(query["room"]?.takeIf(id::matches)) else null
        path == "/c/feed" || path == "/" && query["place"] == "feed" -> if ((query - "place" - "post").isEmpty()) ChatPlace.Feed(query["post"]?.takeIf(id::matches)) else null
        path == "/disk" || path == "/c/disk" || path == "/" && query["place"] == "disk" -> if ((query - "place").isEmpty()) ChatPlace.Storage else null
        path == "/studio" || path == "/c/studio" -> if (query.isEmpty()) ChatPlace.Inner("studio") else null
        path == "/projects" || path == "/artifacts" -> if ((query - "item").isEmpty()) ChatPlace.Projects(query["item"]?.let { try { java.net.URLDecoder.decode(it, "UTF-8") } catch (_: IllegalArgumentException) { null } }?.take(300)) else null
        path == "/" && query["place"] == "services" && query["svc"] == "calendar" -> if ((query - "place" - "svc" - "event").isEmpty()) ChatPlace.Inner("calendar", item = query["event"]?.takeIf(NativeCalendarContract::eventId)) else null
        path == "/" && query["place"] == "services" && query["svc"] in setOf("weather", "fx", "voice", "speed", "news", "grab", "api", "alarm") -> if ((query - "place" - "svc").isEmpty()) ChatPlace.Inner(query.getValue("svc")) else null
        path == "/c/services" || path == "/" && query["place"] == "services" -> if ((query - "place").isEmpty()) ChatPlace.Services else null
        path == "/c/bank" || path == "/" && query["place"] == "bank" -> if ((query - "place").isEmpty()) ChatPlace.Inner("bank") else null
        path == "/c/play" || path == "/" && query["place"] == "play" -> if ((query - "place" - "view" - "book").isEmpty() && query["view"].orEmpty() in setOf("", "read", "watch", "listen", "play")) ChatPlace.Inner("play", query["view"].orEmpty(), query["book"]?.takeIf(id::matches)) else null
        path == "/c/shop" || path == "/" && query["place"] == "shop" -> if ((query - "place").isEmpty()) ChatPlace.Inner("shop") else null
        // The page with the downloads of the apps lives only on the site.
        path == "/c/apps" || path == "/" && query["place"] == "apps" -> ChatPlace.Services
        path != "/" -> null
        query["place"] == "chat" && (query - "place" - "room").isEmpty() -> ChatPlace.People(query["room"]?.takeIf(id::matches))
        (query - "app" - "chat").isEmpty() -> ChatPlace.Ai(query["chat"]?.takeIf(id::matches))
        else -> null
    }
}
