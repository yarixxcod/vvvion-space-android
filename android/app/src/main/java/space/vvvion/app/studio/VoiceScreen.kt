package space.vvvion.app

import android.content.Context
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal data class Timbre(val id: String, val engine: String, val name: String, val note: String, val preview: String)
/** Something said in this session: the sound lies in the cache of the app. */
internal data class Saying(val id: String, val text: String, val voice: String, val file: File)

/** Voice Studio: text read by a ready voice, or by the voice of a sample. */
internal class VoiceStore(val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("voiceStudio", Context.MODE_PRIVATE)
    var voices by mutableStateOf<List<Timbre>?>(null); private set
    /** Engines that can take the voice of a sample. */
    var engines by mutableStateOf<List<String>>(emptyList()); private set
    var problem by mutableStateOf<String?>(null); private set
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var own by mutableStateOf(false)
    var text by mutableStateOf("")
    private var chosen by mutableStateOf(prefs.getString("voice", "").orEmpty())
    val voice get() = voices?.firstOrNull { it.id == chosen } ?: voices?.firstOrNull()
    var speed by mutableStateOf(1.0)
    var engine by mutableStateOf("")
    var sample by mutableStateOf<Picked?>(null)
    var words by mutableStateOf("")
    var consent by mutableStateOf(false)
    var made by mutableStateOf<List<Saying>>(emptyList()); private set

    val most get() = if (own) 500 else 3_000
    val ready get() = !busy && text.trim().length in 2..most && if (own) sample != null && consent && engine.isNotEmpty() && (engine != "fish" || words.isNotBlank()) else voice != null
    suspend fun load() {
        try {
            val row = wire.get("/voice")
            voices = row.optJSONArray("voices").each { Timbre(it.optString("id"), it.optString("engine"), it.optString("name"), it.optString("note"), it.optString("preview")) }
            val all = row.optJSONObject("providers") ?: JSONObject()
            engines = listOf("elevenlabs", "qwen-cloud", "fish", "qwen").filter { all.optBoolean(it) }
            if (engine !in engines) engine = engines.firstOrNull().orEmpty()
            if (voices.isNullOrEmpty() && engines.isNotEmpty()) own = true
            problem = null; missing = false
        } catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message }
    }
    fun choose(next: Timbre) { chosen = next.id; prefs.edit().putString("voice", next.id).apply() }
    fun make(done: (Saying) -> Unit) {
        if (!ready) return
        busy = true
        scope.launch {
            try {
                val said = text.trim()
                val name = if (own) tr("Мой голос", "My voice", "Менің дауысым") else voice?.name.orEmpty()
                val request = if (!own) body("mode" to "speak", "voice" to voice?.id, "text" to said, "speed" to speed)
                    else body("provider" to engine, "text" to said, "transcript" to words.trim(), "consent" to true, "convert" to true, "reference" to withContext(Dispatchers.IO) { Base64.encodeToString(sample!!.file.readBytes(), Base64.NO_WRAP) })
                val file = File(ChatFiles.folder(context, "voice-studio"), "${System.nanoTime()}.audio")
                wire.make("/voice", request, file)
                val next = Saying(file.name, said, name, file)
                made = listOf(next) + made.take(19)
                Buzz.done(context); done(next)
            } catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()) }
            catch (_: java.io.IOException) { context.toast(tr("Запись не прочиталась", "The recording could not be read", "Жазба оқылмады")) } finally { busy = false }
        }
    }
    fun forget(saying: Saying) { made = made - saying; saying.file.delete() }
}
/** The kind of a sound by its first bytes. */
internal fun soundKind(head: ByteArray): String = when { head.size < 4 -> "mp3"; head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() -> "ogg"; head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() -> "wav"; else -> "mp3" }
private fun engineName(id: String) = when (id) { "elevenlabs" -> "ElevenLabs"; "qwen-cloud" -> "Qwen Cloud"; "fish" -> "Fish Audio"; "qwen" -> "Qwen3-TTS"; "openai" -> "OpenAI"; else -> tr("голос ответов ИИ", "the voice of AI answers", "ЖИ жауаптарының дауысы") }

@Composable
internal fun VoiceScreen(store: VoiceStore, low: Dp) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val player = LocalVoice.current
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(shown) { if (shown) store.load() }
    val voices = store.voices
    if (voices == null || voices.isEmpty() && store.engines.isEmpty()) { Box(Modifier.fillMaxSize(), Alignment.Center) {
        if (voices != null) Hint(tr("Голоса ещё не подключены", "No voices yet", "Дауыстар әлі қосылмаған"), tr("Администратор добавляет их в разделе «Видео и голос».", "An administrator adds them in the admin panel.", "Әкімші оларды панельде қосады."), action = tr("Проверить снова", "Check again", "Қайта тексеру")) { scope.launch { store.load() } }
        else if (store.problem != null) Hint(tr("Studio не загрузилась", "Studio did not load", "Studio жүктелмеді"), store.problem, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } else Spinner(32.dp)
    }; return }
    Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = low + 16.dp), Arrangement.spacedBy(12.dp)) {
        if (voices.isNotEmpty() && store.engines.isNotEmpty()) SlidingTabs(listOf("ready" to tr("Готовые голоса", "Ready voices", "Дайын дауыстар"), "own" to tr("Мой голос", "My voice", "Менің дауысым")), if (store.own) "own" else "ready", Modifier.fillMaxWidth()) { store.own = it == "own" }
        Column(Modifier.fillMaxWidth().plate(p, p.ok, 26.dp).padding(16.dp)) {
            BasicTextField(store.text, { store.text = it.take(store.most + 400) }, Modifier.fillMaxWidth().heightIn(min = 130.dp).semantics { contentDescription = tr("Текст для озвучки", "The text to read", "Дыбысталатын мәтін") }, textStyle = TextStyle(color = p.fg, fontSize = 17.sp, lineHeight = 25.sp), cursorBrush = SolidColor(p.accent), maxLines = 14,
                decorationBox = { inner -> Box { if (store.text.isEmpty()) Text(tr("Что озвучить? Напишите или вставьте текст", "What to read? Type or paste a text", "Нені дыбыстау керек? Мәтін жазыңыз не қойыңыз"), color = p.faint, fontSize = 17.sp, lineHeight = 25.sp); inner() } })
            Text("${store.text.length} / ${store.most}", Modifier.align(Alignment.End), color = if (store.text.length > store.most) p.danger else p.faint, fontSize = 13.sp)
        }
        if (!store.own) {
            store.voice?.let { voice -> Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(6.dp)) {
                PlateRow(Lucide.Waves, voice.name, listOf(engineName(voice.engine), voice.note).filter { it.isNotEmpty() }.joinToString(", "), Hue.Green.ink(p)) { choosing = true }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).padding(bottom = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(tr("Скорость", "Speed", "Жылдамдық"), color = p.muted, fontSize = 14.sp); for (speed in listOf(.8, .9, 1.0, 1.1, 1.2)) Chip("$speed×", store.speed == speed) { store.speed = speed } }
            } }
        } else Sample(store)
        IconButton(Icons.Spark, if (store.busy) tr("Озвучиваю…", "Making the sound…", "Дыбысталуда…") else tr("Озвучить", "Make the sound", "Дыбыстау"), Modifier.fillMaxWidth(), enabled = store.ready, busy = store.busy) { player.stop(); store.make { player.toggle(it.id, it.file) } }
        if (store.made.isNotEmpty()) { PartHead(tr("Готово", "Done", "Дайын")); for (saying in store.made) SayingCard(store, saying, player, context, scope) }
        else Text(tr("Готовый звук можно сохранить и отправить. На сервере он не хранится.", "The finished sound can be saved and shared. It is not kept on the server.", "Дайын дыбысты сақтауға және жіберуге болады. Серверде сақталмайды."), Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    }
    if (choosing) VoiceList(store) { choosing = false }
}
@Composable
private fun SayingCard(store: VoiceStore, saying: Saying, player: VoicePlayback, context: Context, scope: CoroutineScope) {
    val p = LocalPalette.current
    val on = player.playing == saying.id
    fun file(): ChatFile { val kind = soundKind(saying.file.inputStream().use { input -> ByteArray(4).also { input.read(it) } }); return ChatFile(saying.id, "vvvion-voice-${saying.id.takeLast(12).substringBefore('.')}.$kind", when (kind) { "ogg" -> "audio/ogg"; "wav" -> "audio/wav"; else -> "audio/mpeg" }, saying.file.length()) }
    Column(Modifier.fillMaxWidth().plate(p, round = 22.dp).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        Text(saying.text, Modifier.padding(end = 8.dp), fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AccentButton(if (on && !player.paused) Icons.Pause else Icons.Play, if (on && !player.paused) tr("Пауза", "Pause", "Кідірту") else tr("Слушать", "Play", "Тыңдау"), { player.toggle(saying.id, saying.file) })
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), Arrangement.spacedBy(5.dp)) { Text(saying.voice + if (on && player.total > 0) ", ${duration(player.at.toInt())} / ${duration(player.total.toInt())}" else "", color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Bar(if (on && player.total > 0) player.at / player.total else 0f, p.accent, Modifier.height(4.dp)) }
            RoundButton(Icons.Save, tr("Сохранить", "Save", "Сақтау"), { scope.launch { ChatFiles.keepFile(context, saying.file, file().name) } })
            RoundButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), { scope.launch { ChatFiles.hand(context, saying.file, file(), true) } })
            RoundButton(Icons.Trash, tr("Удалить", "Delete", "Өшіру"), { if (on) player.stop(); store.forget(saying) })
        }
    }
}
/** The sample of a voice: recorded here or taken from a file, with the permission of its owner. */
@Composable
private fun Sample(store: VoiceStore) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val player = LocalVoice.current
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    fun finish() { recording = false; val taken = recorder.finish(); if (taken == null || seconds < 3) context.toast(tr("Нужно хотя бы 3 секунды", "At least 3 seconds are needed", "Кемінде 3 секунд керек")) else store.sample = taken }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    LaunchedEffect(recording) { while (recording) { seconds = recorder.seconds; if (seconds >= 29) finish(); delay(250) } }
    Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Text(tr("Образец голоса", "The sample of the voice", "Дауыс үлгісі"), fontWeight = FontWeight.SemiBold)
        val sample = store.sample
        if (recording) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.danger.copy(alpha = .14f)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Box(Modifier.size(12.dp).clip(CircleShape).background(p.danger)); Text(tr("Запись ", "Recording ", "Жазылуда ") + duration(seconds), Modifier.weight(1f), fontWeight = FontWeight.Medium); MainButton(tr("Готово", "Done", "Дайын"), onClick = ::finish) }
        else if (sample != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.soft), verticalAlignment = Alignment.CenterVertically) { RoundButton(if (player.playing == "sample" && !player.paused) Icons.Pause else Icons.Play, tr("Слушать образец", "Play the sample", "Үлгіні тыңдау"), { player.toggle("sample", sample.file) }); Text(sample.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); RoundButton(Icons.Close, tr("Убрать образец", "Remove the sample", "Үлгіні алып тастау"), { player.stop(); store.sample = null }) }
        else {
            Text(tr("Прочитайте вслух любой текст: от 3 до 30 секунд, в тишине.", "Read any text aloud: 3 to 30 seconds, in a quiet place.", "Кез келген мәтінді дауыстап оқыңыз: 3–30 секунд, тыныш жерде."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                IconButton(Icons.Mic, tr("Записать", "Record", "Жазу"), Modifier.weight(1f)) { host.askMicrophone { if (it) { player.stop(); seconds = 0; recording = recorder.start() } } }
                IconButton(Lucide.Clip, tr("Файл", "File", "Файл"), Modifier.weight(1f), quiet = true) { host.pickFiles { uris -> uris.firstOrNull()?.let { uri -> store.scope.launch { val taken = ChatFiles.take(context, uri); if (taken == null || !taken.mime.startsWith("audio/") || taken.size > 3_900_000) context.toast(tr("Нужна аудиозапись до 4 МБ", "A recording up to 4 MB is needed", "4 МБ-қа дейінгі жазба керек")) else store.sample = taken } } } }
            }
        }
        if (store.engines.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (engine in store.engines) Chip(engineName(engine), store.engine == engine) { store.engine = engine } }
        if (store.engine in setOf("fish", "qwen-cloud", "qwen")) Line(tr("Что сказано в образце", "What is said in the sample", "Үлгіде не айтылған"), store.words, if (store.engine == "fish") tr("Обязательно для Fish Audio", "Required for Fish Audio", "Fish Audio үшін міндетті") else tr("Так голос выйдет точнее", "Makes the voice closer", "Дауыс дәлірек шығады")) { store.words = it.take(1_000) }
        Tick(tr("Это мой голос, или его владелец разрешил так его использовать", "This is my voice, or its owner allowed this use", "Бұл менің дауысым немесе иесі рұқсат берген"), store.consent) { store.consent = it }
    }
}
@Composable
private fun VoiceList(store: VoiceStore, onClose: () -> Unit) = Sheet(tr("Голос", "Voice", "Дауыс"), onClose, scroll = false) {
    val p = LocalPalette.current
    val player = LocalVoice.current
    val wire = LocalWire.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val all = store.voices.orEmpty()
    if (all.size > 8) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(48.dp).clip(CircleShape).background(p.soft).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(Lucide.Find, 18.dp, p.muted); Field(query, { query = it.take(40) }, tr("Имя, язык, характер", "Name, language, character", "Аты, тілі, мінезі"), Modifier.weight(1f), capital = false) }
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) { items(all.filter { query.isBlank() || (it.name + " " + it.note).contains(query.trim(), true) }, key = { it.id }) { voice -> val on = voice.id == store.voice?.id
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(18.dp)).background(if (on) p.tint else androidx.compose.ui.graphics.Color.Transparent).border(1.dp, if (on) p.edge else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(18.dp)).clickable(role = Role.RadioButton) { store.choose(voice); onClose() }.padding(start = 12.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) { Text(voice.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(listOf(engineName(voice.engine), voice.note).filter { it.isNotEmpty() }.joinToString(", "), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (voice.preview.startsWith("https://")) RoundButton(if (player.playing == voice.id && !player.paused) Icons.Pause else Icons.Play, tr("Послушать: ", "Listen: ", "Тыңдау: ") + voice.name, { store.scope.launch { val file = File(ChatFiles.folder(context, "voice-studio"), "preview-" + voice.id.filter { it.isLetterOrDigit() }); try { if (file.length() == 0L) wire.fetch(voice.preview, file); player.toggle(voice.id, file) } catch (error: WireError) { context.toast(error.message.orEmpty()) } } })
            if (on) Glyph(Icons.Check, 19.dp, p.accentText, Modifier.padding(end = 10.dp))
        }
    } }
}
