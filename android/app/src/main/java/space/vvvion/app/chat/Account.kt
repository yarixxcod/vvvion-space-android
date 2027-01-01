package space.vvvion.app

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

internal data class Gift(val sku: String, val title: String, val count: Int)
internal data class GiftIn(val id: String, val sku: String, val title: String, val from: String, val note: String, val value: Int)
internal data class Award(val code: String, val title: String, val text: String, val reward: Int, val done: Boolean)
internal data class Device(val id: String, val label: String, val at: Long, val current: Boolean)
internal data class PushRules(val on: Map<String, Boolean>, val from: Int, val to: Int) { fun has(key: String) = on[key] == true }
internal data class Account(
    val id: String, val name: String, val image: String?, val handle: String, val country: String, val city: String, val birth: String, val joined: Long, val admin: Boolean, val premium: Boolean, val premiumUntil: Long,
    val gifts: List<Gift>, val inbox: List<GiftIn>, val awards: List<Award>, val mail: String, val verified: Boolean?, val telegram: String?, /** The name of the bot; empty: it is not connected. */ val bot: String, val push: PushRules?, val devices: List<Device>?, val counts: Counts? = null,
    /** Null: a server that does not have the second step. */ val second: Second? = null,
    /** The longest care of the pet in days. */ val care: Int = 0,
    /** Null: a server that cannot delete an account its owner has left. */ val away: Away? = null,
)
/** After how many months without a visit the account is deleted; 0: never. [due]: the day it would happen. [kept]: an administrator, it never does. */
internal data class Away(val months: Int, val due: Long, val kept: Boolean)
internal val AWAY_MONTHS = listOf(0, 3, 6, 12, 18)
internal data class Counts(val posts: Int, val friends: Int, val roles: Int)
internal val PUSH_KINDS = listOf("messages", "ai", "subs", "money", "calendar", "system", "preview")
internal fun readPush(row: JSONObject) = PushRules(PUSH_KINDS.associateWith { row.optBoolean(it) }, row.optInt("quietFrom"), row.optInt("quietTo"))
internal fun readAccount(row: JSONObject): Account {
    val person = row.optJSONObject("person") ?: JSONObject()
    val facts = row.optJSONObject("facts") ?: person
    val mail = row.optJSONObject("mail")
    val bot = row.optJSONObject("telegram")
    val plus = row.optJSONObject("premium")
    return Account(
        person.optString("id"), person.optString("name"), person.text("image"), person.text("handle").orEmpty(), facts.text("country").orEmpty(), facts.text("city").orEmpty(), facts.text("birthDate").orEmpty(), serverTime(person.optString("joinedAt")), person.optBoolean("admin"), person.optBoolean("premium"), serverTime(plus?.text("until").orEmpty()),
        person.optJSONArray("gifts").each { Gift(it.optString("sku"), it.optString("title"), it.optInt("count", 1)) },
        row.optJSONArray("gifts").each { GiftIn(it.optString("id"), it.optString("sku"), it.optString("title"), it.text("fromHandle")?.let { name -> "@$name" } ?: it.optString("fromName"), it.optString("note"), it.optInt("resaleValue")) },
        row.optJSONObject("achievements")?.optJSONArray("items").each { Award(it.optString("code"), it.optString("title"), it.optString("text"), it.optInt("reward"), it.optBoolean("done")) },
        mail?.optString("email").orEmpty(), mail?.optBoolean("verified"), if (bot?.optBoolean("linked") == true) bot.text("handle").orEmpty() else null, if (bot?.optBoolean("configured") == true) bot.optString("username") else "",
        row.optJSONObject("push")?.let(::readPush), if (row.isNull("sessions")) null else row.optJSONArray("sessions").each { Device(it.optString("id"), it.optString("label"), serverTime(it.optString("at")), it.optBoolean("current")) },
        row.optJSONObject("counts")?.let { Counts(it.optInt("posts"), it.optInt("friends"), it.optInt("roles")) },
        readSecond(row.optJSONObject("second")), person.optInt("care"),
        row.optJSONObject("away")?.let { Away(it.optInt("months"), serverTime(it.text("due").orEmpty()), it.optBoolean("kept")) },
    )
}
/** 25.07.2003 as the person writes it, and 2003-07-25 as the server keeps it. */
internal fun birthShown(iso: String) = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").matchEntire(iso)?.destructured?.let { (y, m, d) -> "$d.$m.$y" }.orEmpty()
/** The calendar speaks in midnights of Greenwich. */
private fun birthFormat() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC"); isLenient = false }
internal fun birthMillis(iso: String): Long? = try { if (iso.isEmpty()) null else birthFormat().parse(iso)?.time } catch (_: java.text.ParseException) { null }
internal fun birthOf(millis: Long): String = birthFormat().format(java.util.Date(millis))
/** "25 июля 2003 г." in the language of the app. */
internal fun birthLong(iso: String): String = birthMillis(iso)?.let { java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, java.util.Locale(chatLang())).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(it)) }.orEmpty()
/** What goes to other apps when a person shares themselves. */
internal fun shareLine(name: String, handle: String) = name + (if (handle.isEmpty()) "" else " (@$handle)") + tr(" в VVVion", " in VVVion", " VVVion-да") + "\nhttps://vvvion.space"

/** The profile and the settings of the account, read in one go and changed piece by piece. */
internal class AccountStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    var account by mutableStateOf<Account?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(""); private set
    /** A server of an older version: its own pages show all this. */
    var missing by mutableStateOf(false); private set
    /** The page below learns about a new name or photo; "signed-out" tells it that the sessions are closed. */
    var tell: (String) -> Unit = { }

    fun refresh() = scope.launch {
        try { account = readAccount(wire.get("/account")); problem = null }
        catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message }
    }
    /** One change. [done] gets the answer; the account is read again after it. */
    fun act(action: String, vararg pairs: Pair<String, Any?>, said: String? = null, done: (JSONObject) -> Unit = { }) {
        if (busy.isNotEmpty()) return
        busy = action
        scope.launch {
            try {
                val answer = wire.post("/account", body("action" to action, *pairs))
                Buzz.done(context)
                if (said != null) context.toast(said)
                done(answer)
                if (action == "name" || action == "handle") tell("refresh")
                if (action == "password" || action == "delete" || action == "session-all" || action == "session-drop" && answer.optBoolean("current")) tell("signed-out") else refresh().join()
            } catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()) } finally { busy = "" }
        }
    }
    /** Several changes made at once, one after another. What the server did not take stays in the form. */
    fun save(steps: List<Array<Pair<String, Any?>>>, said: String, done: () -> Unit) {
        if (busy.isNotEmpty()) return
        busy = "save"
        scope.launch {
            try {
                for (step in steps) wire.post("/account", body(*step))
                tell("refresh"); refresh().join()
                Buzz.done(context); context.toast(said); done()
            } catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()); if (steps.size > 1) refresh().join() } finally { busy = "" }
        }
    }
    fun face(photo: File) {
        if (busy.isNotEmpty()) return
        busy = "face"
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { smallFace(photo) } ?: throw WireError(400, tr("Фото не прочиталось", "The photo could not be read", "Фото оқылмады"))
                wire.send("/avatar", bytes, "image/jpeg")
                Buzz.done(context); tell("refresh"); refresh().join()
            } catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()) } finally { busy = ""; photo.delete() }
        }
    }
    /** A GIF or a film as it is: the server makes it a silent square clip. Of a film only its beginning goes. */
    fun motion(taken: Picked) {
        if (busy.isNotEmpty()) return
        busy = "face"
        scope.launch {
            val short = if (taken.mime == "image/gif") null else filmStart(taken.file, File(taken.file.parentFile, "${System.nanoTime()}-face.mp4"))
            try {
                val file = short ?: taken.file
                if (file.length() > FACE_BYTES) throw WireError(400, tr("Файл больше 30 МБ", "The file is over 30 MB", "Файл 30 МБ-тан үлкен"))
                wire.sendFile("/avatar", file, if (short != null) "video/mp4" else taken.mime)
                Buzz.done(context); tell("refresh"); refresh().join()
            } catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()) } finally { busy = ""; short?.delete(); taken.file.delete() }
        }
    }
    fun push(key: String, value: Any) {
        val now = account?.push ?: return
        // The switch moves at once and comes back if the server said no.
        account = account?.copy(push = when (key) { "quietFrom" -> now.copy(from = value as Int); "quietTo" -> now.copy(to = value as Int); else -> now.copy(on = now.on + (key to (value as Boolean))) })
        keepPush(now, body("action" to "push", key to value, "timeZone" to java.util.TimeZone.getDefault().id))
    }
    /** From eleven in the evening to eight in the morning by the clock of this phone. */
    fun quiet(on: Boolean) {
        val now = account?.push ?: return
        val next = if (on) now.copy(from = 23, to = 8) else now.copy(from = 0, to = 0)
        account = account?.copy(push = next)
        keepPush(now, body("action" to "push", "quietFrom" to next.from, "quietTo" to next.to, "timeZone" to java.util.TimeZone.getDefault().id))
    }
    /** The server sends a notice the way it sends the real ones. */
    fun pushTest(done: (Boolean) -> Unit) = scope.launch { try { wire.post("/account", body("action" to "push-test")); done(true) } catch (error: WireError) { done(false); context.toast(if (error.status == 400 || error.status == 404) tr("Сервер ещё не обновлён", "The server is not updated yet", "Сервер әлі жаңармаған") else error.message.orEmpty()) } }
    private fun keepPush(now: PushRules, request: org.json.JSONObject) {
        scope.launch { try { val kept = readPush(wire.post("/account", request)); account = account?.copy(push = kept) } catch (error: WireError) { account = account?.copy(push = now); context.toast(error.message.orEmpty()) } }
    }
    suspend fun cities(iso: String, query: String): List<Pair<String, String>> = try { wire.post("/account", body("action" to "cities", "iso" to iso, "query" to query)).optJSONArray("cities").each { it.optString("name") to it.optString("region") } } catch (_: WireError) { emptyList() }
}
private const val FACE_BYTES = 30_000_000L
/** The server keeps a face of at most 140 KB. */
private fun smallFace(photo: File): ByteArray? {
    val whole = readPhoto(photo, 640) ?: return null
    for ((side, quality) in listOf(512 to 88, 512 to 78, 400 to 78, 320 to 70)) {
        val k = minOf(1f, side.toFloat() / maxOf(whole.width, whole.height))
        val out = ByteArrayOutputStream()
        try { Bitmap.createScaledBitmap(whole, maxOf(1, (whole.width * k).toInt()), maxOf(1, (whole.height * k).toInt()), true).compress(Bitmap.CompressFormat.JPEG, quality, out) } catch (_: IOException) { return null }
        if (out.size() < 130_000) return out.toByteArray()
    }
    return null
}
