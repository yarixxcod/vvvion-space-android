package space.vvvion.app

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

internal data class Timbre(val id: String, val engine: String, val name: String, val note: String, val preview: String)
/** Something made in this session: the sound lies in the cache of the app. */
internal data class Saying(val id: String, val text: String, val voice: String, val file: File)
/** A line of a talk; an empty voice: the usual one of its turn. */
internal data class TalkLine(val key: Int, val voice: String = "", val text: String = "")
/** How a voice behaves, from 0 to 1. */
internal data class Tone(val steady: Double = .5, val like: Double = .75, val style: Double = .0) { fun row(): JSONObject = body("stability" to steady, "similarity" to like, "style" to style) }

/** What Voice Studio can do. The first three need only a voice or an engine for copies, the rest is up to ElevenLabs. */
internal val VOICE_DEEDS = listOf("speak", "clone", "talk", "change", "sound", "clean", "design")
internal const val SAMPLE_MOST = 12L * 1024 * 1024

/** Voice Studio: text read by a ready or a kept voice, a copy of a voice, a talk of several voices and work with sound. */
internal class VoiceStore(val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("voiceStudio", Context.MODE_PRIVATE)
    var voices by mutableStateOf<List<Timbre>?>(null); private set
    /** The voices this person keeps on the server, sealed. */
    var own by mutableStateOf<List<Timbre>>(emptyList()); private set
    /** Engines that can take the voice of a sample. */
    var engines by mutableStateOf<List<String>>(emptyList()); private set
    private var tools by mutableStateOf<List<String>>(emptyList())
    var problem by mutableStateOf<String?>(null); private set
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var keeping by mutableStateOf(false); private set
    var deed by mutableStateOf("speak")
    var text by mutableStateOf("")
    private var chosen by mutableStateOf(prefs.getString("voice", "").orEmpty())
    val all get() = (if (engines.isEmpty()) emptyList() else own) + voices.orEmpty()
    /** Only the voices of ElevenLabs and the kept ones may stand in for the voice of a recording. */
    val changers get() = own + voices.orEmpty().filter { it.engine == "elevenlabs" }
    val voice get() = (if (deed == "change") changers else all).let { some -> some.firstOrNull { it.id == chosen } ?: some.firstOrNull() }
    var speed by mutableStateOf(1.0)
    var tone by mutableStateOf(Tone())
    var format by mutableStateOf("mp3")
    var engine by mutableStateOf("")
    var sample by mutableStateOf<Picked?>(null)
    var words by mutableStateOf("")
    var name by mutableStateOf("")
    var consent by mutableStateOf(false)
    var seconds by mutableStateOf(0)
    var loop by mutableStateOf(false)
    var lines by mutableStateOf(listOf(TalkLine(0), TalkLine(1))); private set
    private var nextLine = 2
    /** Three ways to hear the described voice, and what they say. */
    var variants by mutableStateOf<List<File>>(emptyList()); private set
    private var variantWords = ""
    var made by mutableStateOf<List<Saying>>(emptyList()); private set

    fun works(id: String) = when (id) { "speak", "talk" -> all.isNotEmpty(); "clone" -> engines.isNotEmpty(); else -> id in tools }
    /** ElevenLabs alone understands the manner of speech. */
    val tonal get() = when (deed) { "clone" -> engine == "elevenlabs"; "speak" -> voice?.let { it.engine == "elevenlabs" || it.engine == "own" && engines.firstOrNull() == "elevenlabs" } == true; else -> false }
    val most get() = when (deed) { "clone" -> 2_000; "speak" -> if (voice?.engine == "own") 2_000 else 3_000; "sound" -> 400; "design" -> 600; else -> 3_000 }
    fun voiceOf(at: Int): Timbre? { val some = all; return some.firstOrNull { it.id == lines[at].voice } ?: some.getOrNull(at % 2) ?: some.firstOrNull() }
    val ready get() = !busy && works(deed) && when (deed) {
        "speak" -> voice != null && text.trim().length in 2..most
        "clone" -> sample != null && consent && text.trim().length in 2..most
        "talk" -> lines.all { it.text.trim().length > 1 } && lines.sumOf { it.text.length } <= 3_000
        "change" -> sample != null && consent && voice != null
        "clean" -> sample != null
        "sound" -> text.trim().length in 3..most
        else -> text.trim().length in 20..most
    }
    private fun kept(all: JSONArray?) { own = all.each { Timbre("own:" + it.optString("id"), "own", it.optString("name"), tr("Мой голос", "My voice", "Менің дауысым"), "") } }
    suspend fun load() {
        try {
            val row = wire.get("/voice")
            voices = row.optJSONArray("voices").each { Timbre(it.optString("id"), it.optString("engine"), it.optString("name"), it.optString("note"), it.optString("preview")) }
            // An older server only tells which of its first four engines are on.
            val old = row.optJSONObject("providers") ?: JSONObject()
            engines = if (row.has("cloners")) textList(row.optJSONArray("cloners")) else listOf("elevenlabs", "fish", "qwen-cloud", "qwen").filter { old.optBoolean(it) }
            tools = textList(row.optJSONArray("tools"))
            kept(row.optJSONArray("samples"))
            if (engine !in engines) engine = engines.firstOrNull().orEmpty()
            problem = null; missing = false
        } catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message }
    }
    fun choose(next: Timbre) { chosen = next.id; prefs.edit().putString("voice", next.id).apply() }
    fun line(key: Int, voice: String? = null, text: String? = null) { lines = lines.map { if (it.key == key) it.copy(voice = voice ?: it.voice, text = text ?: it.text) else it } }
    fun addLine() { if (lines.size < 20) lines = lines + TalkLine(nextLine++, lines.getOrNull(lines.size - 2)?.voice.orEmpty()) }
    fun dropLine(key: Int) { if (lines.size > 1) lines = lines.filter { it.key != key } }

    private suspend fun packed(file: File) = withContext(Dispatchers.IO) { Base64.encodeToString(file.readBytes(), Base64.NO_WRAP) }
    private fun fresh() = File(ChatFiles.folder(context, "voice-studio"), "${System.nanoTime()}.audio")
    /** An answer in words may take as long as a sound does, so it goes by the same patient way. */
    private suspend fun ask(request: JSONObject): JSONObject {
        val file = fresh()
        try { wire.make("/voice", request, file); return withContext(Dispatchers.IO) { JSONObject(file.readText()) } } catch (_: JSONException) { throw WireError(502, tr("Сервер ответил непонятно", "The server gave an odd answer", "Сервер түсініксіз жауап берді")) } finally { file.delete() }
    }
    private fun work(busyNow: (Boolean) -> Unit, block: suspend () -> Unit) {
        busyNow(true)
        scope.launch {
            try { block(); Buzz.done(context) }
            catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()) }
            catch (_: IOException) { Buzz.fail(context); context.toast(tr("Запись не прочиталась", "The recording could not be read", "Жазба оқылмады")) } finally { busyNow(false) }
        }
    }
    fun make(done: (Saying) -> Unit) {
        if (!ready) return
        val said = text.trim(); val deed = deed
        work({ busy = it }) {
            if (deed == "design") {
                val row = ask(body("mode" to "design", "text" to said))
                variantWords = row.optString("words")
                variants = withContext(Dispatchers.IO) { textList(row.optJSONArray("variants")).map { sound -> fresh().apply { writeBytes(Base64.decode(sound, Base64.DEFAULT)) } } }
                return@work
            }
            val request = when (deed) {
                "speak" -> body("mode" to "speak", "voice" to voice?.id, "text" to said, "speed" to speed, "format" to format, "tone" to if (tonal) tone.row() else null)
                "clone" -> body("provider" to engine, "text" to said, "transcript" to words.trim(), "consent" to true, "speed" to speed, "format" to format, "tone" to if (tonal) tone.row() else null, "convert" to true, "reference" to packed(sample!!.file))
                "talk" -> body("mode" to "talk", "format" to format, "lines" to JSONArray().apply { lines.forEachIndexed { at, line -> put(body("voice" to voiceOf(at)?.id, "text" to line.text.trim(), "speed" to 1)) } })
                "sound" -> body("mode" to "sound", "text" to said, "seconds" to seconds, "loop" to loop, "format" to format)
                "change" -> body("mode" to "change", "voice" to voice?.id, "consent" to true, "format" to format, "audio" to packed(sample!!.file))
                else -> body("mode" to "clean", "format" to format, "audio" to packed(sample!!.file))
            }
            val title = when (deed) { "speak" -> said to voice?.name.orEmpty(); "clone" -> said to tr("Копия голоса", "Voice copy", "Дауыс көшірмесі"); "sound" -> said to tr("Звук", "Sound", "Дыбыс")
                "talk" -> lines.joinToString(" ") { it.text.trim() } to tr("Диалог", "Dialogue", "Диалог"); "change" -> sample!!.name to voice?.name.orEmpty(); else -> sample!!.name to tr("Без шума", "Cleaned", "Шусыз") }
            val file = fresh()
            wire.make("/voice", request, file)
            val next = Saying(file.name, title.first, title.second, file)
            made = listOf(next) + made.take(19)
            done(next)
        }
    }
    /** Keeps the sample, or one of the invented voices, under a name. */
    fun keep(file: File, title: String, said: String, done: () -> Unit) {
        if (keeping || title.isBlank()) return
        work({ keeping = it }) {
            kept(ask(body("mode" to "sample-add", "name" to title.trim().take(40), "transcript" to said, "consent" to true, "reference" to packed(file))).optJSONArray("samples"))
            context.toast(tr("Голос сохранён, он уже в «Озвучке»", "The voice is kept, find it in Speech", "Дауыс сақталды, ол «Дыбыстауда»"))
            done()
        }
    }
    fun keepVariant(file: File, done: () -> Unit) = keep(file, name.ifBlank { text.trim().take(30) }, variantWords, done)
    fun drop(voice: Timbre) { if (!keeping) work({ keeping = it }) { kept(ask(body("mode" to "sample-drop", "id" to voice.id.removePrefix("own:"))).optJSONArray("samples")) } }
    /** The recording of a kept voice, to listen to it. */
    suspend fun recording(voice: Timbre): File? { val file = File(ChatFiles.folder(context, "voice-studio"), "kept-" + voice.id.removePrefix("own:")); return try { if (file.length() == 0L) wire.make("/voice", body("mode" to "sample", "id" to voice.id.removePrefix("own:")), file); file } catch (error: WireError) { file.delete(); context.toast(error.message.orEmpty()); null } }
    fun forget(saying: Saying) { made = made - saying; saying.file.delete() }
}
