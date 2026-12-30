package space.vvvion.app

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.math.sqrt

internal enum class TalkPhase { STARTING, LISTENING, HEARING, THINKING, SPEAKING, PAUSED, FAILED }

/** Decides where a phrase begins and ends. Knows nothing of microphones, so it is tested on numbers. */
internal class Ear {
    enum class Said { NOTHING, BEGAN, PHRASE, INTERRUPT }
    private var floor = .006f
    private var voiced = 0
    private var quiet = 0
    private var length = 0
    private var streak = 0
    var open = false; private set
    fun reset() { voiced = 0; quiet = 0; length = 0; streak = 0; open = false }
    /** [level]: loudness of one piece of [ms]. [over]: the model is talking right now, so only a sure voice counts. */
    fun hear(level: Float, ms: Int, over: Boolean): Said {
        val bar = maxOf(if (over) .034f else .013f, floor * if (over) 5f else 2.8f)
        val voice = level > bar
        // The room is learned from its silence, slowly upwards and quickly downwards.
        if (!voice) floor = if (level < floor) level * .3f + floor * .7f else minOf(.03f, floor * .985f + level * .015f)
        if (over) { streak = if (voice) streak + ms else maxOf(0, streak - ms * 2); if (streak >= 320) { reset(); open = true; voiced = 320; return Said.INTERRUPT }; return Said.NOTHING }
        if (!open) {
            streak = if (voice) streak + ms else 0
            if (streak < 60) return Said.NOTHING
            open = true; voiced = streak; quiet = 0; length = streak; streak = 0
            return Said.BEGAN
        }
        length += ms
        if (voice) { voiced += ms; quiet = 0 } else quiet += ms
        // A short click is not a phrase; a long thought may take a breath.
        if (voiced < 200 && quiet > 500) { reset(); return Said.NOTHING }
        return if (quiet >= 950 || length >= 30_000) Said.PHRASE else Said.NOTHING
    }
}
/** What of an answer can be said aloud. */
internal fun spokenText(raw: String): String = plainText(raw.replace(Regex("```[\\s\\S]*?(?:```|$)"), " " + tr("Код оставлен в чате.", "The code is in the chat.", "Код чатта қалды.") + " ")).replace(Regex("https?://\\S+"), "").replace(Regex("[*_`#>|~•]"), "").replace(Regex("[ \\t]+"), " ").trim()
/** Whole sentences that are ready to be said, and how far the text is used. The first piece is short, so the voice starts soon. */
internal fun readyToSay(text: String, from: Int, finished: Boolean, first: Boolean): Pair<String, Int>? {
    if (from >= text.length) return null
    val rest = text.substring(from)
    if (finished && rest.length <= 420) return rest.trim().ifEmpty { null }?.let { it to text.length }
    val window = rest.take(if (first) 200 else 420)
    val cut = Regex("[.!?…][\"»”)]*(?=\\s)|\\n").findAll(window).map { it.range.last + 1 }.filter { it >= if (first) 16 else 60 }.let { if (first) it.firstOrNull() else it.lastOrNull() }
        ?: if (rest.length > window.length) window.lastIndexOf(' ').takeIf { it > 20 } ?: window.length else return null
    val piece = rest.take(cut).trim()
    return piece to from + cut
}

/**
 * A talk with a model. The phone removes the echo of the model's own voice (the same processing WebRTC uses for calls), so the person can simply
 * begin to speak and the model stops. Speech goes to text, text to the open chat, the answer is spoken sentence by sentence while it is written.
 */
internal class AiCall(private val scope: CoroutineScope, private val store: AiStore, private val wire: ChatWire, private val context: Context) {
    var phase by mutableStateOf(TalkPhase.STARTING); private set
    var level by mutableFloatStateOf(0f); private set
    var said by mutableStateOf(""); private set
    var answer by mutableStateOf(""); private set
    var problem by mutableStateOf(""); private set
    var muted by mutableStateOf(false); private set
    val began = android.os.SystemClock.elapsedRealtime()
    private val sound = CallSound(context.applicationContext)
    private var ears: Job? = null
    private var turn: Job? = null
    private var player: MediaPlayer? = null
    private var over = false

    fun start() { sound.begin(true); ears = scope.launch { listen() } }

    @SuppressLint("MissingPermission")
    private suspend fun listen() = withContext(Dispatchers.IO) {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5 * 2)
        val record = try { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) } catch (_: RuntimeException) { null }
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) { record?.release(); fail(tr("Микрофон занят другим приложением", "Another app uses the microphone", "Микрофонды басқа қолданба пайдалануда")); return@withContext }
        val helpers = listOfNotNull(
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } else null,
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true } else null,
            if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(record.audioSessionId)?.apply { enabled = true } else null)
        try {
            record.startRecording()
            withContext(Dispatchers.Main) { if (phase == TalkPhase.STARTING) phase = TalkPhase.LISTENING }
            val ear = Ear()
            val piece = ShortArray(RATE / 50)
            val before = ArrayDeque<ShortArray>()
            var phrase = ArrayList<ShortArray>()
            var shown = 0
            while (isActive) {
                val n = record.read(piece, 0, piece.size)
                if (n <= 0) { delay(20); continue }
                var sum = 0.0
                for (i in 0 until n) sum += piece[i].toDouble() * piece[i]
                val loud = (sqrt(sum / n) / 32768.0).toFloat()
                if (++shown % 3 == 0) { val now = minOf(1f, loud * 9f); withContext(Dispatchers.Main) { if (phase == TalkPhase.LISTENING) level = now else if (phase != TalkPhase.SPEAKING) level = 0f } }
                val open = phase == TalkPhase.LISTENING
                val speaking = phase == TalkPhase.SPEAKING
                if (muted || !open && !speaking) { ear.reset(); phrase.clear(); before.clear(); continue }
                val copy = piece.copyOf(n)
                before.addLast(copy); if (before.size > 22) before.removeFirst()
                when (ear.hear(loud, n * 1000 / RATE, speaking)) {
                    Ear.Said.BEGAN, Ear.Said.INTERRUPT -> { phrase = ArrayList(before); if (speaking) withContext(Dispatchers.Main) { interrupt() } }
                    Ear.Said.PHRASE -> { phrase.add(copy); val ready = phrase; phrase = ArrayList(); before.clear(); ear.reset(); withContext(Dispatchers.Main) { take(ready) } }
                    Ear.Said.NOTHING -> if (ear.open) phrase.add(copy)
                }
            }
        } catch (_: IllegalStateException) { fail(tr("Запись прервалась", "The recording stopped", "Жазу үзілді")) }
        finally { for (helper in helpers) helper.release(); try { record.stop() } catch (_: IllegalStateException) { }; record.release() }
    }
    private suspend fun fail(text: String) = withContext(Dispatchers.Main) { problem = text; phase = TalkPhase.FAILED }

    private fun take(phrase: List<ShortArray>) {
        if (over) return
        phase = TalkPhase.HEARING
        Buzz.tick(context)
        turn?.cancel()
        turn = scope.launch {
            try {
                val file = File(ChatFiles.folder(context, "speech"), "${System.nanoTime()}.wav")
                val words = try { withContext(Dispatchers.IO) { file.writeBytes(wav(phrase, RATE)) }; wire.transcribe(file, "audio/wav") } finally { file.delete() }
                if (words.isBlank()) { phase = TalkPhase.LISTENING; return@launch }
                said = words; answer = ""
                phase = TalkPhase.THINKING
                // The last answer may still be on its way when the person has already gone on.
                if (store.running) { store.stop(); for (i in 0 until 40) if (store.running) delay(100) }
                store.say(words, true)
                speak()
            } catch (error: WireError) { problem = error.message.orEmpty(); if (error.status == 401 || error.status == 403) phase = TalkPhase.FAILED else { context.toast(problem); if (!over) phase = TalkPhase.LISTENING } }
        }
    }
    private suspend fun speak() {
        val files = Channel<File>(1)
        val made = scope.launch {
            var used = 0
            var first = true
            try {
                while (isActive) {
                    val now = store.turns.lastOrNull()?.takeIf { !it.question }
                    val text = spokenText(now?.text.orEmpty())
                    answer = text
                    val done = now == null || !now.live
                    val piece = readyToSay(text, used, done, first)
                    if (piece != null) {
                        used = piece.second
                        if (piece.first.isNotBlank()) { val file = File(ChatFiles.folder(context, "speech"), "${System.nanoTime()}.audio"); wire.speak(piece.first, file); first = false; files.send(file) }
                    } else if (done) { if (now?.error != null) problem = now.error; break } else delay(90)
                }
            } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { files.close() }
        }
        try {
            for (file in files) { phase = TalkPhase.SPEAKING; try { play(file) } catch (_: IOException) { } finally { file.delete() } }
        } finally { made.cancel() }
        if (!over && phase != TalkPhase.PAUSED) { Buzz.tick(context); phase = TalkPhase.LISTENING }
    }
    private suspend fun play(file: File) {
        val made = MediaPlayer()
        player = made
        try {
            made.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            made.setDataSource(file.path)
            withContext(Dispatchers.IO) { made.prepare() }
            val waves = scope.launch { var n = 0.0; while (isActive) { n += .5; level = (.35f + .3f * kotlin.math.sin(n).toFloat() + .2f * kotlin.math.sin(n * 2.7).toFloat()).coerceIn(0f, 1f); delay(70) } }
            try { suspendCancellableCoroutine<Unit> { next ->
                made.setOnCompletionListener { if (next.isActive) next.resume(Unit) }
                made.setOnErrorListener { _, _, _ -> if (next.isActive) next.resume(Unit); true }
                made.start()
            } } finally { waves.cancel() }
        } finally { player = null; made.release() }
    }
    /** The person has begun to speak, or pressed the button: the model falls silent at once. */
    fun interrupt() {
        if (over) return
        turn?.cancel()
        try { player?.pause() } catch (_: IllegalStateException) { }
        if (store.running) store.stop()
        phase = TalkPhase.LISTENING
    }
    fun mute(on: Boolean) { muted = on; level = 0f; if (on && phase == TalkPhase.LISTENING) phase = TalkPhase.PAUSED else if (!on && phase == TalkPhase.PAUSED) phase = TalkPhase.LISTENING }
    fun again() { problem = ""; phase = TalkPhase.STARTING; ears?.cancel(); ears = scope.launch { listen() } }
    fun close() { if (over) return; over = true; ears?.cancel(); turn?.cancel(); try { player?.pause() } catch (_: IllegalStateException) { }; sound.end() }

    companion object { const val RATE = 16_000 }
}
internal fun wav(pieces: List<ShortArray>, rate: Int): ByteArray {
    val bytes = pieces.sumOf { it.size } * 2
    val out = ByteArrayOutputStream(44 + bytes)
    out.write(ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes).array())
    for (piece in pieces) { val box = ByteBuffer.allocate(piece.size * 2).order(ByteOrder.LITTLE_ENDIAN); for (value in piece) box.putShort(value); out.write(box.array()) }
    return out.toByteArray()
}

@Composable
internal fun AiCallScreen(store: AiStore, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    val shown = LocalShown.current
    val scope = rememberCoroutineScope()
    val call = remember { AiCall(scope, store, wire, context) }
    DisposableEffect(Unit) { call.start(); onDispose { call.close() } }
    // Out of sight the microphone rests: nobody is listened to behind their back.
    LaunchedEffect(shown) { if (!shown) call.mute(true) }
    var now by remember { mutableLongStateOf(call.began) }
    LaunchedEffect(Unit) { while (true) { now = android.os.SystemClock.elapsedRealtime(); delay(500) } }
    val role = store.roles.firstOrNull { it.id == store.role }
    val loud by animateFloatAsState(call.level, tween(110), label = "level")
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Column(Modifier.fillMaxSize().background(p.bg).tapBuzz(context).background(Brush.radialGradient(listOf(p.accent.copy(alpha = .2f), Color.Transparent))).safeDrawingPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(role?.name ?: "VVVion", fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
                Text(listOf(store.modelName, callClock(now - call.began)).filter { it.isNotEmpty() }.joinToString(", "), color = p.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Orb(call.phase, loud)
                // Without a character it is the assistant itself that listens, thinks and speaks.
                if (role == null) space.vvvion.app.AiFace(store.setup.skin, when (call.phase) { TalkPhase.SPEAKING -> space.vvvion.app.FaceMood.TALK; TalkPhase.THINKING, TalkPhase.HEARING -> space.vvvion.app.FaceMood.THINK; TalkPhase.FAILED -> space.vvvion.app.FaceMood.OOPS; else -> space.vvvion.app.FaceMood.CALM }, 132.dp, Modifier.graphicsLayer { val k = 1f + loud * .06f; scaleX = k; scaleY = k }, alive = true)
                if (role != null && pictures != null) AsyncImage(wire.picture(role.face), null, pictures, Modifier.size(132.dp).graphicsLayer { val k = 1f + loud * .06f; scaleX = k; scaleY = k }.clip(CircleShape).background(p.soft), contentScale = ContentScale.Crop)
            }
            Text(when (call.phase) {
                TalkPhase.STARTING -> tr("Подключаю микрофон", "Connecting the microphone", "Микрофон қосылуда"); TalkPhase.LISTENING -> tr("Слушаю", "Listening", "Тыңдап тұрмын"); TalkPhase.HEARING -> tr("Разбираю слова", "Making out the words", "Сөздерді анықтап жатырмын")
                TalkPhase.THINKING -> tr("Думаю", "Thinking", "Ойланудамын"); TalkPhase.SPEAKING -> tr("Говорю", "Speaking", "Сөйлеп тұрмын"); TalkPhase.PAUSED -> tr("Микрофон выключен", "The microphone is off", "Микрофон өшірулі"); TalkPhase.FAILED -> tr("Не получилось", "That did not work", "Шықпады")
            }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
            Text(if (call.phase == TalkPhase.FAILED) call.problem else if (call.phase == TalkPhase.SPEAKING) call.answer.takeLast(260) else if (call.said.isNotEmpty() && call.phase != TalkPhase.LISTENING) call.said else if (call.phase == TalkPhase.LISTENING) tr("Говорите как обычно. Перебить можно в любой момент", "Speak as usual. You can interrupt at any moment", "Әдеттегідей сөйлеңіз. Кез келген сәтте бөле аласыз") else "",
                Modifier.padding(top = 8.dp).height(84.dp), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth().padding(bottom = 30.dp, top = 8.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                Big(if (call.muted) Lucide.MicOff else Lucide.Mic, if (call.muted) tr("Включить микрофон", "Turn the microphone on", "Микрофонды қосу") else tr("Выключить микрофон", "Mute", "Микрофонды өшіру"), if (call.muted) p.fg else p.soft, if (call.muted) p.bg else p.fg) { call.mute(!call.muted) }
                if (call.phase == TalkPhase.FAILED) Big(Icons.Again, tr("Попробовать снова", "Try again", "Қайталау"), p.accent, p.accentFg) { call.again() }
                else if (call.phase == TalkPhase.SPEAKING || call.phase == TalkPhase.THINKING) Big(Icons.Stop, tr("Прервать ответ", "Stop the answer", "Жауапты тоқтату"), p.soft, p.fg) { call.interrupt() }
                Big(Lucide.Phone, tr("Завершить звонок", "End the call", "Қоңырауды аяқтау"), Color(0xFFE5484D), Color.White, 135f, onClose)
            }
        }
    }
}
@Composable
private fun Big(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, back: Color, ink: Color, turn: Float = 0f, onClick: () -> Unit) =
    Box(Modifier.size(68.dp).clip(CircleShape).background(back).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, 27.dp, ink, Modifier.graphicsLayer { rotationZ = turn }) }

/** The voice made visible: three soft petals that breathe with the sound and turn while the model thinks. */
@Composable
private fun Orb(phase: TalkPhase, loud: Float) {
    val p = LocalPalette.current
    val turn by rememberInfiniteTransition(label = "orb").animateFloat(0f, 360f, infiniteRepeatable(tween(if (phase == TalkPhase.THINKING || phase == TalkPhase.HEARING) 2_600 else 14_000, easing = LinearEasing)), label = "turn")
    val rest by animateFloatAsState(if (phase == TalkPhase.PAUSED || phase == TalkPhase.FAILED) .72f else 1f, Motion.lively(), label = "rest")
    Canvas(Modifier.size(300.dp).graphicsLayer { rotationZ = turn; scaleX = rest; scaleY = rest }) {
        val r = size.minDimension * (.25f + loud * .09f)
        for ((index, color) in listOf(p.accent, p.ok, p.accent).withIndex()) {
            val angle = Math.toRadians(index * 120.0)
            val shift = size.minDimension * (.045f + loud * .06f)
            val at = Offset(center.x + shift * kotlin.math.cos(angle).toFloat(), center.y + shift * kotlin.math.sin(angle).toFloat())
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .62f), color.copy(alpha = .3f), Color.Transparent), at, r * 1.7f), r * 1.7f, at)
        }
        drawCircle(p.elev.copy(alpha = .55f), r * .92f)
    }
}
