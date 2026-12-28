package space.vvvion.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/** A message that has not reached the server: everything needed to send it again with the same key, even after the app was closed. */
internal data class Unsent(
    val key: String, val roomId: String, val at: Long, val text: String, /** What the server gets instead of [text], if it differs. */ val words: String = text,
    /** The code of a sticker and its picture. */ val sticker: String? = null, val art: String? = null, val ai: Boolean = false, val quote: Quote? = null,
    val files: List<Picked> = emptyList(), /** How many files are there already, and the message they are in. */ val sent: Int = 0, val messageId: String = "",
    /** The server said no: it is not sent again by itself. */ val refused: Boolean = false,
)

internal fun writeUnsent(item: Unsent): JSONObject = JSONObject().put("key", item.key).put("room", item.roomId).put("at", item.at).put("text", item.text).put("words", item.words)
    .put("sticker", item.sticker).put("art", item.art).put("ai", item.ai).put("sent", item.sent).put("message", item.messageId).put("refused", item.refused)
    .put("quote", item.quote?.let { JSONObject().put("id", it.id).put("name", it.name).put("text", it.text) })
    .put("files", JSONArray().apply { for (file in item.files) put(JSONObject().put("path", file.file.path).put("name", file.name).put("mime", file.mime)) })
internal fun readUnsent(text: String?): Unsent? {
    val row = try { JSONObject(text ?: return null) } catch (_: JSONException) { return null }
    val key = row.text("key") ?: return null
    return Unsent(key, row.text("room") ?: return null, row.optLong("at"), row.optString("text"), row.optString("words"), row.text("sticker"), row.text("art"), row.optBoolean("ai"),
        row.optJSONObject("quote")?.let { Quote(it.optString("id"), it.optString("name"), it.optString("text")) },
        row.optJSONArray("files").each { Picked(File(it.optString("path")), it.optString("name"), it.optString("mime")) }, row.optInt("sent"), row.optString("message"), row.optBoolean("refused"))
}
/** The server remembers a key for a day. Later the same words could come twice, so the person decides. Files are never sent again without a tap. */
internal fun sendsItself(item: Unsent, now: Long) = !item.refused && item.files.isEmpty() && now - item.at in 0 until 23L * 3_600_000
/** How it looks in the chat until it is sent. */
internal fun unsentMessage(item: Unsent, meId: String, problem: String? = null) = Message(
    item.key, meId, "", null, item.text, true, "", item.at, files = item.files.map { ChatFile("local-${it.file.name}", it.name, it.mime, it.size, it.file.path) },
    sticker = item.art, ai = item.ai, local = true, quote = item.quote, problem = problem, sendingFile = item.sent)

/** Drafts and unsent messages of this phone, each under the account it belongs to. They leave together with the account. */
internal class Outbox(context: Context) {
    private val prefs = context.getSharedPreferences("outbox", Context.MODE_PRIVATE)
    fun put(owner: String, item: Unsent) { if (owner.isNotEmpty()) prefs.edit().putString("msg:$owner:${item.key}", writeUnsent(item).toString()).apply() }
    fun drop(owner: String, key: String) { prefs.edit().remove("msg:$owner:$key").apply() }
    fun all(owner: String): List<Unsent> = if (owner.isEmpty()) emptyList() else prefs.all.filterKeys { it.startsWith("msg:$owner:") }.values.mapNotNull { readUnsent(it as? String) }.sortedBy { it.at }
    fun draft(owner: String, place: String): String = prefs.getString("draft:$owner:$place", "").orEmpty()
    fun draft(owner: String, place: String, text: String) { if (owner.isNotEmpty()) prefs.edit().run { if (text.isBlank()) remove("draft:$owner:$place") else putString("draft:$owner:$place", text) }.apply() }
    fun wipe() { prefs.edit().clear().apply() }
}
