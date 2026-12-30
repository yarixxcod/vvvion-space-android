package space.vvvion.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

/** What a model of video can do: everything else is not offered for it. */
internal data class VideoCan(val seconds: List<Int>, val shapes: List<String>, val sharp: List<String>, val first: Boolean, val last: Boolean, val refs: Int, val edit: Boolean, val extend: Boolean, val audio: Boolean, val negative: Boolean, val seed: Boolean, val needsImage: Boolean)
internal data class VideoModel(val id: String, val name: String, val premium: Boolean, val daily: Int, val can: VideoCan)
internal data class Clip(val id: String, val model: String, val prompt: String, val seconds: Int, val shape: String, val sharp: String, val state: String, val error: String, val at: Long, val mode: String, val presets: List<String>, val negative: String, val seed: Int?, val audio: Boolean, val star: Boolean, val board: String, val waits: Boolean) {
    val done get() = state == "done"
    val going get() = state == "queued" || state == "running"
    val file get() = ChatFile("clip-$id", "vvvion-${id.take(8)}.mp4", "video/mp4", 0, url = "/api/studio/$id")
    val cover get() = "/api/studio/$id?cover=1"
    /** Width to height. */
    val ratio get() = shapeOf(shape)
}
internal fun shapeOf(shape: String): Float { val (w, h) = (shape.split(':').mapNotNull { it.toFloatOrNull() } + listOf(16f, 9f)).take(2); return if (h > 0) w / h else 16f / 9 }
internal data class Trick(val id: String, val group: String, val name: String)
internal data class TrickGroup(val id: String, val name: String, /** One of them at a time. */ val single: Boolean)
internal data class Idea(val id: String, val name: String, val prompt: String, val presets: List<String>, val shape: String, val seconds: Int)

private fun JSONArray?.asWords(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
private fun JSONObject?.said(): String = this?.let { it.text(chatLang()) ?: it.text("ru") }.orEmpty()
internal fun readVideoModel(row: JSONObject): VideoModel { val can = row.optJSONObject("caps") ?: JSONObject(); return VideoModel(row.optString("name"), row.optString("displayName"), row.optBoolean("premiumOnly"), row.optInt("dailyLimit"),
    VideoCan(can.optJSONArray("seconds").asWords().mapNotNull { it.toDoubleOrNull()?.toInt() }, can.optJSONArray("aspects").asWords(), can.optJSONArray("resolutions").asWords(), can.optBoolean("first"), can.optBoolean("last"), can.optInt("refs"), can.optBoolean("edit"), can.optBoolean("extend"), can.optBoolean("audio"), can.optBoolean("negative"), can.optBoolean("seed"), can.optBoolean("needsImage"))) }
internal fun readClip(row: JSONObject) = Clip(row.optString("id"), row.optString("model"), row.optString("prompt"), row.optInt("seconds"), row.optString("aspect"), row.optString("resolution"), row.optString("status"), row.optString("error"), serverTime(row.optString("createdAt")), row.optString("mode"), row.optJSONArray("presets").asWords(), row.optString("negative"), if (row.isNull("seed")) null else row.optInt("seed"), row.optBoolean("audio", true), row.optBoolean("starred"), row.optString("board"), row.optBoolean("waits"))
/** The kept storyboard; never fewer than two scenes and never more than eight. */
internal fun readScenes(kept: String?): List<String> {
    val old = try { JSONArray(kept.orEmpty()).asWords().take(8) } catch (_: org.json.JSONException) { emptyList() }
    return old + List((2 - old.size).coerceAtLeast(0)) { "" }
}
/** The nearest of what the model can do to what was chosen for another one. */
internal fun nearest(list: List<Int>, want: Int): Int = list.minByOrNull { kotlin.math.abs(it - want) } ?: want

/** A picture for a frame or a sample: small enough for the request, as a data address. */
internal suspend fun framePicture(context: Context, uri: Uri): String? {
    val taken = ChatFiles.take(context, uri) ?: return null
    return withContext(Dispatchers.IO) {
        try {
            val whole = readPhoto(taken.file, 1600) ?: return@withContext null
            for ((side, quality) in listOf(1536 to 88, 1280 to 82, 1024 to 76)) {
                val k = minOf(1f, side.toFloat() / maxOf(whole.width, whole.height))
                val out = ByteArrayOutputStream()
                Bitmap.createScaledBitmap(whole, maxOf(1, (whole.width * k).toInt()), maxOf(1, (whole.height * k).toInt()), true).compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (out.size() < 1_300_000) return@withContext "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
            null
        } finally { taken.file.delete() }
    }
}

/** Video Studio: what is being asked for and what is already made. */
internal class StudioStore(val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("studio", Context.MODE_PRIVATE)
    var models by mutableStateOf<List<VideoModel>?>(null); private set
    var clips by mutableStateOf<List<Clip>>(emptyList()); private set
    var groups by mutableStateOf<List<TrickGroup>>(emptyList()); private set
    var tricks by mutableStateOf<List<Trick>>(emptyList()); private set
    var ideas by mutableStateOf<List<Idea>>(emptyList()); private set
    var premium by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(""); private set

    // What is asked for.
    var board by mutableStateOf(false)
    var prompt by mutableStateOf(prefs.getString("prompt", "").orEmpty())
    val scenes = mutableStateListOf<String>().apply { addAll(readScenes(prefs.getString("scenes", ""))) }
    /** A story in one piece, for the helper to split. */
    var story by mutableStateOf("")
    var linked by mutableStateOf(true)
    private var chosen by mutableStateOf(prefs.getString("model", "").orEmpty())
    val model get() = models?.firstOrNull { it.id == chosen } ?: models?.firstOrNull { !it.premium || premium } ?: models?.firstOrNull()
    var seconds by mutableStateOf(prefs.getInt("seconds", 5))
    var shape by mutableStateOf(prefs.getString("shape", "9:16") ?: "9:16")
    var sharp by mutableStateOf(prefs.getString("sharp", "720p") ?: "720p")
    var first by mutableStateOf("")
    var last by mutableStateOf("")
    /** A finished clip whose last frame begins this one. */
    var after by mutableStateOf<Clip?>(null)
    val samples = mutableStateListOf<String>()
    var picked by mutableStateOf<Set<String>>(emptySet())
    var negative by mutableStateOf("")
    var seed by mutableStateOf("")
    var audio by mutableStateOf(true)
    /** The clip that is changed or prolonged; with it the words mean the change. */
    var source by mutableStateOf<Pair<String, Clip>?>(null)

    suspend fun load(words: Boolean = groups.isEmpty()) {
        try {
            val row = wire.get("/studio" + if (words) "?words=1" else "")
            models = row.optJSONArray("models").each(::readVideoModel)
            clips = row.optJSONArray("jobs").each(::readClip)
            premium = row.optBoolean("premium") || row.optBoolean("admin")
            if (row.has("groups")) {
                groups = row.optJSONArray("groups").each { TrickGroup(it.optString("id"), it.optJSONObject("name").said(), it.optBoolean("single")) }
                tricks = row.optJSONArray("presets").each { Trick(it.optString("id"), it.optString("group"), it.optJSONObject("name").said()) }
                ideas = row.optJSONArray("templates").each { Idea(it.optString("id"), it.optJSONObject("name").said(), it.optJSONObject("prompt").said(), it.optJSONArray("presets").asWords(), it.optString("aspect"), it.optInt("seconds")) }
            }
            problem = null; missing = false
            fit()
        } catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message }
    }
    /** While something is being made the list is read again and again. */
    suspend fun watch() { while (true) { delay(if (clips.any { it.going }) 6_000L else 60_000L); if (clips.any { it.going }) load(false) } }

    fun choose(next: VideoModel) { chosen = next.id; prefs.edit().putString("model", next.id).apply(); fit() }
    /** What was chosen for another model is brought to what this one can do. */
    private fun fit() {
        val can = model?.can ?: return
        if (can.seconds.isNotEmpty() && seconds !in can.seconds) seconds = nearest(can.seconds, seconds)
        if (can.shapes.isNotEmpty() && shape !in can.shapes) shape = can.shapes.first()
        if (can.sharp.isNotEmpty() && sharp !in can.sharp) sharp = can.sharp.firstOrNull { it == "720p" } ?: can.sharp.first()
        if (!can.first) { first = ""; after = null }
        if (!can.last) last = ""
        while (samples.size > can.refs) samples.removeAt(samples.lastIndex)
    }
    fun turn(trick: Trick) {
        val single = groups.firstOrNull { it.id == trick.group }?.single == true
        picked = if (trick.id in picked) picked - trick.id else ((if (single) picked - tricks.filter { it.group == trick.group }.map { it.id }.toSet() else picked) + trick.id).toList().takeLast(8).toSet()
    }
    fun take(idea: Idea) { board = false; source = null; prompt = idea.prompt; picked = idea.presets.toSet(); shape = idea.shape; seconds = idea.seconds; fit() }
    /** The same request again, to be changed. */
    fun repeat(clip: Clip) { board = false; source = null; prompt = clip.prompt; picked = clip.presets.toSet(); shape = clip.shape; sharp = clip.sharp; seconds = clip.seconds; negative = clip.negative; seed = clip.seed?.toString().orEmpty(); audio = clip.audio; models?.firstOrNull { it.id == clip.model }?.let { chosen = it.id }; fit() }
    fun goOn(clip: Clip) { board = false; source = null; after = clip; first = ""; shape = clip.shape; prompt = ""; fit() }
    fun change(mode: String, clip: Clip) { board = false; source = mode to clip; prompt = ""; models?.firstOrNull { it.id == clip.model }?.let { chosen = it.id }; shape = clip.shape; sharp = clip.sharp; fit() }
    fun clear() { prompt = ""; first = ""; last = ""; after = null; samples.clear(); picked = emptySet(); negative = ""; seed = ""; source = null; for (at in scenes.indices) scenes[at] = "" }
    val ready get() = busy.isEmpty() && model != null && (if (board) scenes.count { it.trim().length >= 3 } >= 2 else prompt.trim().length >= 3) && !(model?.can?.needsImage == true && first.isEmpty() && after == null && source == null)

    private var order = ""
    fun send(done: () -> Unit) {
        val by = model ?: return
        if (!ready) return
        prefs.edit().putInt("seconds", seconds).putString("shape", shape).putString("sharp", sharp).apply()
        val base = body("model" to by.id, "prompt" to prompt.trim(), "seconds" to seconds, "aspect" to shape, "resolution" to sharp, "image" to first, "last" to last, "refs" to JSONArray(samples.toList()), "presets" to JSONArray(picked.toList()), "negative" to negative.trim(), "seed" to seed.toIntOrNull(), "audio" to audio)
        val request = if (board) body("action" to "board", "base" to base, "scenes" to JSONArray(scenes.map { it.trim() }.filter { it.length >= 3 }), "linked" to linked)
            else base.put("action", "create").apply { after?.let { put("after", it.id) }; source?.let { (mode, clip) -> put("mode", mode); put("source", clip.id) } }
        if (order.isEmpty()) order = UUID.randomUUID().toString()
        run("send", request, order, always = { if (it == null || !it.offline) order = "" }) { Buzz.done(context); prompt = ""; source = null; after = null; first = ""; last = ""; load(false); done() }
    }
    private fun run(name: String, request: JSONObject, key: String = UUID.randomUUID().toString(), always: (WireError?) -> Unit = { }, done: suspend (JSONObject) -> Unit) {
        if (busy.isNotEmpty()) return
        busy = name
        scope.launch {
            try { val answer = wire.post("/studio", request, key); always(null); done(answer) }
            catch (error: WireError) { always(error); Buzz.fail(context); context.toast(error.message.orEmpty()); if (!error.offline) load(false) } finally { busy = "" }
        }
    }
    fun improve(at: Int = -1) { val text = if (at < 0) prompt else scenes.getOrNull(at) ?: return; run("improve", body("action" to "improve", "text" to text)) { answer -> answer.text("text")?.let { if (at < 0) prompt = it else scenes[at] = it } } }
    /** A story becomes the scenes of the storyboard. */
    fun split() = run("split", body("action" to "scenes", "text" to story.trim())) { answer ->
        val made = answer.optJSONArray("scenes").asWords().filter { it.isNotBlank() }.take(8)
        if (made.size > 1) { scenes.clear(); scenes.addAll(made); story = "" }
    }
    /** What is written stays until it is sent, even when the app is closed. */
    fun keep() = prefs.edit().putString("prompt", if (source == null) prompt else "").putString("scenes", JSONArray(scenes.toList()).toString()).apply()
    fun wipe() { clear(); prefs.edit().clear().apply() }
    fun star(clip: Clip) { clips = clips.map { if (it.id == clip.id) it.copy(star = !clip.star) else it }; scope.launch { try { wire.post("/studio", body("action" to "star", "id" to clip.id, "on" to !clip.star)) } catch (error: WireError) { context.toast(error.message.orEmpty()); load(false) } } }
    fun remove(clip: Clip) = run("remove", body("action" to "remove", "id" to clip.id)) { clips = clips.filter { it.id != clip.id } }
    fun join(ids: List<String>, done: () -> Unit) = run("join", body("action" to "join", "ids" to JSONArray(ids))) { Buzz.done(context); load(false); done() }
}
