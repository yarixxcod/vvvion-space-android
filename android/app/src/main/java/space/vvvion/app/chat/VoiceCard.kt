package space.vvvion.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

/** The mark of VVVion on its own dark field: the assistant in lists, the empty chat, the way in. */
@Composable
internal fun BrandFace(size: Dp) = Box(Modifier.size(size).clip(CircleShape).background(Color(0xFF0B0B14)).border(1.dp, Color.White.copy(alpha = .1f), CircleShape), Alignment.Center) { Image(painterResource(R.drawable.vv_logo), null, Modifier.size(size * .72f)) }

private val VOICES = Regex("^(?:voice|audio|голос)[\\s_.-]|\\.(ogg|opus)$", RegexOption.IGNORE_CASE)
/** Speech and not a song: its card has a wave, a speed and its words. */
internal fun spoken(file: ChatFile) = VOICES.containsMatchIn(file.name) || Regex("audio/(ogg|opus|webm)").containsMatchIn(file.mime)

internal fun isSound(file: ChatFile) = file.mime.startsWith("audio/") || Regex("\\.(mp3|m4a|ogg|opus|wav|flac|aac)$", RegexOption.IGNORE_CASE).containsMatchIn(file.name)

/** What has been recognised once is not asked again while the app is open. */
private val heard = HashMap<String, String>()

/**
 * A voice message as on the site: the real wave to seek on, the time, the speed, saving and its text.
 * [words]: what is said is already known. Otherwise "Аа" asks the server to listen.
 */
@Composable
internal fun VoiceCard(file: ChatFile, byAi: Boolean, words: String?, modifier: Modifier = Modifier, frame: Boolean = true, onSave: (() -> Unit)? = null, listen: (suspend (File) -> String)? = null) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val voice = LocalVoice.current
    val scope = rememberCoroutineScope()
    var ready by remember(file.id) { mutableStateOf<File?>(null) }
    var busy by remember(file.id) { mutableStateOf(false) }
    var failed by remember(file.id) { mutableStateOf(false) }
    var wave by remember(file.id) { mutableStateOf<Pair<FloatArray, Float>?>(null) }
    var open by remember(file.id) { mutableStateOf(false) }
    var text by remember(file.id) { mutableStateOf(words?.trim()?.ifEmpty { null } ?: heard[file.id]) }
    var trouble by remember(file.id) { mutableStateOf<String?>(null) }
    suspend fun fetch(): File? = ready ?: try { ChatFiles.get(context, wire, file).also { ready = it; failed = false; if (wave == null) wave = readWave(it) } } catch (_: WireError) { failed = true; null }
    // A short recording shows its real shape at once.
    LaunchedEffect(file.id) { if (file.size < 4_000_000) fetch() }
    val on = voice.playing == file.id
    val going = on && !voice.paused
    val total = if (on && voice.total > 0) voice.total else wave?.second ?: 0f
    fun play(from: Float = 0f) { scope.launch { busy = ready == null; val here = fetch(); busy = false; if (here != null) voice.toggle(file.id, here, from) } }
    fun read() {
        open = !open
        if (!open || text != null) return
        trouble = null
        scope.launch {
            val here = fetch()
            try { text = here?.let { if (listen != null) listen(it) else wire.transcribe(it, file.mime.substringBefore(';').ifEmpty { "audio/ogg" }) }?.trim()?.ifEmpty { null }?.also { heard[file.id] = it }; if (text == null) trouble = tr("В записи не удалось разобрать слова.", "No words could be made out.", "Жазбадан сөздер анықталмады.") }
            catch (error: WireError) { trouble = error.message }
        }
    }
    val shape = RoundedCornerShape(22.dp)
    Column(modifier.fillMaxWidth().then(if (frame) Modifier.clip(shape).background(p.elev).border(1.dp, p.line, shape).padding(12.dp) else Modifier)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val touch = remember { MutableInteractionSource() }
            Box(Modifier.size(48.dp).springy(touch, .88f).clip(CircleShape).background(p.accent).clickable(touch, ripple(), role = Role.Button) { play() }
                .semantics { contentDescription = if (going) tr("Пауза", "Pause", "Кідірту") else tr("Слушать голосовое", "Play the voice message", "Дауысты тыңдау") }, Alignment.Center) {
                if (busy) Spinner(24.dp, p.accentFg) else MorphGlyph(if (going) Icons.Pause else Icons.Play, 23.dp, p.accentFg)
            }
            Column(Modifier.weight(1f)) {
                Wave(wave?.first, if (on && total > 0) (voice.at / total).coerceIn(0f, 1f) else 0f, Modifier.fillMaxWidth().height(32.dp), tr("Перемотка", "Seek", "Айналдыру")) { part -> if (on) voice.seek(file.id, part * total) else if (total > 0) play(part * total) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (total > 0) "${duration(if (on) voice.at.toInt() else 0)} / ${duration(total.roundToInt())}" else if (file.size > 0) sizeText(file.size) else "0:00", Modifier.weight(1f), color = p.muted, fontSize = 12.5.sp, lineHeight = 16.sp, style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1)
                    Tag(if (voice.speed == 1.5f) "1.5×" else "${voice.speed.toInt()}×", tr("Скорость", "Speed", "Жылдамдық")) { voice.nextSpeed() }
                    Tag("Аа", if (open) tr("Скрыть текст", "Hide the text", "Мәтінді жасыру") else tr("Показать текст", "Show the text", "Мәтінді көрсету"), open) { read() }
                    if (onSave != null) Box(Modifier.size(40.dp, 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onSave).semantics { contentDescription = tr("Скачать", "Download", "Жүктеу") }, Alignment.Center) { Glyph(Lucide.Fetch, 17.dp, p.muted) }
                }
            }
        }
        if (failed) Text(tr("Аудио не загрузилось. Нажмите, чтобы повторить.", "The audio did not load. Tap to try again.", "Аудио жүктелмеді. Қайталау үшін басыңыз."), Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { scope.launch { busy = true; fetch(); busy = false } }.padding(vertical = 8.dp), color = p.danger, fontSize = 13.sp, lineHeight = 18.sp)
        AnimatedVisibility(open, enter = expandVertically(Motion.firm()) + fadeIn(), exit = shrinkVertically(Motion.firm()) + fadeOut()) {
            Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.soft).padding(13.dp), Arrangement.spacedBy(4.dp)) {
                val now = text
                if (now != null) {
                    Text(if (words.isNullOrBlank()) tr("AI-расшифровка", "AI transcript", "AI мәтіні") else tr("Текст", "Text", "Мәтін"), color = p.accentText, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                    if (byAi) Markdown(now, false) else SelectionContainer { Text(now, fontSize = 15.sp, lineHeight = 22.sp) }
                } else if (trouble != null) Text(trouble.orEmpty(), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                else Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { Spinner(17.dp); Text(tr("Расшифровываю…", "Transcribing…", "Мәтінге айналдырылуда…"), color = p.muted, fontSize = 14.sp) }
            }
        }
    }
}
@Composable
private fun Tag(text: String, label: String, on: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.heightIn(min = 44.dp).widthIn(min = 42.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "$label: $text" }, Alignment.Center) { Text(text, Modifier.clip(RoundedCornerShape(9.dp)).background(if (on) p.accent else p.tint).padding(horizontal = 9.dp, vertical = 4.dp), color = if (on) p.accentFg else p.accentText, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold) }
}

/** The answer is being spoken: bars that breathe, as in a recorder. */
@Composable
internal fun Voicing() {
    val p = LocalPalette.current
    val phase by androidx.compose.animation.core.rememberInfiniteTransition(label = "voicing").animateFloat(0f, (2 * Math.PI).toFloat(), androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1_100, easing = androidx.compose.animation.core.LinearEasing)), label = "phase")
    Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.size(34.dp, 20.dp)) {
            val wide = 3.dp.toPx()
            for (bar in 0 until 6) {
                val tall = size.height * (.35f + .6f * kotlin.math.abs(kotlin.math.sin(phase / 2 + bar * .55f)))
                drawRoundRect(p.accent, androidx.compose.ui.geometry.Offset(bar * (size.width - wide) / 5, (size.height - tall) / 2), androidx.compose.ui.geometry.Size(wide, tall), androidx.compose.ui.geometry.CornerRadius(wide / 2))
            }
        }
        Text(tr("Записываю голосовое", "Recording a voice reply", "Дауыстық жауап жазудамын"), color = p.muted, fontSize = 14.5.sp)
    }
}
