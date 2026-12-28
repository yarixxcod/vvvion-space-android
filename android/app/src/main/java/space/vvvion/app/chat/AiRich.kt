package space.vvvion.app

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

// ---------- the steps of the agent ----------

/** One line per action: what it was, on what, how it ended and how long it took. The same rail as on the site (step-rail.tsx). */
internal data class AiStep(
    val id: String, val tool: String, val label: String, val detail: String, val status: String, val ms: Long = -1, val note: String = "", val links: List<AiSource> = emptyList(), val image: String? = null, val parent: String? = null,
)
internal fun readStep(row: JSONObject, at: Int = 0) = AiStep(row.optString("id").ifEmpty { "s$at" }, row.optString("tool"), row.optString("label"), row.optString("detail"), row.optString("status"), if (row.has("ms")) row.optLong("ms") else -1, row.optString("note"),
    row.optJSONArray("links").each { AiSource(it.optString("title"), it.optString("url")) }, row.text("image"), row.text("parent"))

private fun stepIcon(tool: String): ImageVector = when {
    tool == "web_search" -> Lucide.Find
    tool == "fetch_url" -> Lucide.Web
    tool == "run_helpers" -> Icons.People
    tool == "helper" -> Lucide.Person
    tool == "calculate" -> Lucide.Sums
    tool == "generate_image" || tool == "send_web_image" -> Lucide.Photo
    tool == "my_files" || tool == "my_folders" || tool == "read_my_file" -> Lucide.FileFind
    tool == "create_my_folder" -> Lucide.FolderAdd
    tool == "save_files" || tool == "save_my_text" || tool == "write_my_file" || tool == "edit_my_file" -> Icons.File
    tool == "make_documents" -> Lucide.Slides
    tool.startsWith("calendar_") -> Lucide.Days
    tool == "switch_model" -> Lucide.Shuffle
    tool == "wait_provider" -> Lucide.Clock
    tool == "ask_user" -> Lucide.AskCard
    tool == "review" || tool == "artifact_verify" -> Lucide.Shield
    tool == "write_answer" -> Icons.Edit
    tool == "think" || tool == "plan" || tool.startsWith("memory_") -> Lucide.Brain
    Regex("^m\\d+_").containsMatchIn(tool) || tool == "mcp" -> Lucide.Plug
    else -> Icons.Check
}
internal fun spent(ms: Long): String { val s = (ms / 1000.0).roundToInt(); val m = s / 60; return if (s < 60) "$s ${tr("с", "s", "с")}" else "$m ${tr("мин", "min", "мин")}" + if (s % 60 != 0 && m < 10) " ${s % 60} ${tr("с", "s", "с")}" else "" }
private fun stepNote(step: AiStep) = when {
    step.tool == "web_search" && step.note.isNotEmpty() && step.note.all { it.isDigit() } -> if (step.note == "0") tr("ничего не нашлось", "nothing found", "ештеңе табылмады") else tr("источников: ", "sources: ", "дереккөз: ") + step.note
    step.note == "declined" -> tr("отменено тобой", "declined by you", "сен бас тарттың")
    step.note == "interrupted" -> tr("прервано перезапуском", "interrupted by a restart", "қайта іске қосу үзді")
    else -> step.note
}

@Composable
internal fun StepRail(all: List<AiStep>, parent: String? = null) {
    val steps = all.filter { it.parent == parent }
    Column { steps.forEachIndexed { at, step -> key(step.id) { StepRow(all, step, at == steps.lastIndex) } } }
}
@Composable
private fun StepRow(all: List<AiStep>, step: AiStep, last: Boolean) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val inner = remember(all, step.id) { if (step.tool == "run_helpers" || step.tool == "helper") all.filter { it.parent == step.id } else emptyList() }
    var open by remember(step.id) { mutableStateOf<Boolean?>(null) }
    val title = if (step.tool == "helper" && step.detail.isNotEmpty()) step.detail else step.label.ifEmpty { stepName(step.tool) }
    val detail = if (step.tool == "helper" || step.tool == "run_helpers") "" else step.detail
    val note = stepNote(step)
    val extra = step.links.isNotEmpty() || step.image != null || inner.isNotEmpty() || detail.length > 46 || note.length > 40
    // Helpers open by themselves while they work, unless the reader closed them.
    val shown = open ?: (inner.any { it.status == "running" } || step.image != null)
    val hot = step.status == "running" || step.status == "waiting"
    val line = p.line
    Row(Modifier.fillMaxWidth().drawBehind { if (!last) drawLine(line, Offset(13.dp.toPx(), 28.dp.toPx()), Offset(13.dp.toPx(), size.height), 1.dp.toPx()) }.padding(bottom = 9.dp), Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(when (step.status) { "running" -> p.accent.copy(alpha = .14f); "waiting" -> p.accent; "error" -> p.danger.copy(alpha = .14f); else -> p.subtle }), Alignment.Center) {
            if (step.status == "running") CircularProgressIndicator(Modifier.size(26.dp), p.accent, 1.5.dp)
            Glyph(if (step.status == "error") Icons.Close else stepIcon(step.tool), 13.dp, when (step.status) { "running" -> p.accentText; "waiting" -> p.accentFg; "error" -> p.danger; else -> p.muted })
        }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 26.dp).clip(RoundedCornerShape(9.dp)).clickable(extra, role = Role.Button) { open = !shown }.padding(vertical = 2.dp), Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = if (hot) p.fg else p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                    if (detail.isNotEmpty()) Text(detail, color = p.fg, fontSize = 14.sp, lineHeight = 19.sp, maxLines = if (shown) 12 else 1, overflow = TextOverflow.Ellipsis)
                    if (note.isNotEmpty()) Text(note, color = if (step.status == "error") p.danger else p.faint, fontSize = 12.sp, lineHeight = 16.sp, maxLines = if (shown) 8 else 1, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    if (step.ms >= 1000) Text(spent(step.ms), color = p.faint, fontSize = 12.sp, lineHeight = 16.sp, style = TextStyle(fontFeatureSettings = "tnum"))
                    if (extra) Glyph(Lucide.Chevron, 14.dp, p.faint, Modifier.rotate(if (shown) 180f else 0f))
                }
            }
            AnimatedVisibility(shown) { Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(4.dp)) {
                val pictures = LocalPictures.current
                if (step.image != null && pictures != null) AsyncImage(wire.picture(step.image), detail, pictures, Modifier.width(208.dp).heightIn(max = 260.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, p.line, RoundedCornerShape(16.dp)), contentScale = ContentScale.FillWidth)
                for (link in step.links) Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(RoundedCornerShape(9.dp)).clickable(role = Role.Button) { host.open(link.url) }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(Lucide.Web, 13.dp, p.faint); Text(link.title.ifEmpty { shortLink(link.url) }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (inner.isNotEmpty()) StepRail(all, step.id)
            } }
        }
    }
}
/** The steps of an answer: open while it works, folded into one line when it is ready. */
@Composable
internal fun StepTrace(turn: AiTurn) {
    val p = LocalPalette.current
    var open by remember(turn.id) { mutableStateOf<Boolean?>(null) }
    val shown = open ?: turn.live
    val total = turn.steps.filter { it.parent == null && it.ms > 0 }.sumOf { it.ms }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { open = !shown }.padding(end = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Text(if (turn.live) tr("Ход работы", "Working", "Жұмыс барысы") else tr("Шаги", "Steps", "Қадамдар") + ": ${turn.steps.count { it.parent == null }}" + if (total >= 1000) " · " + spent(total) else "", color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
            Glyph(Lucide.Chevron, 14.dp, p.muted, Modifier.rotate(if (shown) 180f else 0f))
        }
        AnimatedVisibility(shown) { Box(Modifier.padding(top = 5.dp)) { StepRail(turn.steps) } }
    }
}

// ---------- where the facts came from ----------

internal data class AiSource(val title: String, val url: String, val snippet: String = "", val at: String = "")
internal data class AiSearch(val query: String, val engine: String, val used: List<String>, val status: String, val ms: Long, val cached: Boolean)
internal fun readSource(row: JSONObject) = AiSource(row.optString("title"), row.optString("url"), row.optString("snippet"), row.optString("publishedAt"))
internal fun readSearch(row: JSONObject?) = row?.let { AiSearch(it.optString("query"), it.optString("requested"), it.optJSONArray("used").let { all -> (0 until (all?.length() ?: 0)).map { at -> all!!.optString(at) } }, it.optString("status"), it.optLong("durationMs"), it.optBoolean("cached")) }
internal val ENGINES = listOf("duck" to "DuckDuckGo", "tinyfish" to "TinyFish", "freeserp" to "FreeSERP")
private fun engineName(id: String) = if (id == "wikipedia") "Wikipedia" else ENGINES.firstOrNull { it.first == id }?.second ?: id
private fun siteOf(url: String) = Uri.parse(url).host.orEmpty().removePrefix("www.")

@Composable
internal fun SourcesPanel(sources: List<AiSource>, search: AiSearch?) {
    val p = LocalPalette.current
    val host = LocalHost.current
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.subtle.copy(alpha = .6f)).border(1.dp, p.line, shape)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.Button) { open = !open }.padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(12.dp)).background(p.elev), Alignment.Center) { Glyph(if (sources.isNotEmpty()) Lucide.Web else Lucide.Info, 16.dp, if (sources.isNotEmpty()) p.fg else p.muted) }
            Column(Modifier.weight(1f)) {
                Text(when { sources.isNotEmpty() -> tr("Источники", "Sources", "Дереккөздер") + " · ${sources.size}"; search?.status == "unavailable" -> engineName(search.engine) + tr(": поиск временно недоступен", ": search unavailable", ": іздеу уақытша қолжетімсіз"); else -> tr("Подходящих источников не найдено", "No fitting sources found", "Сәйкес дереккөз табылмады") }, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
                Text(search?.used?.takeIf { it.isNotEmpty() }?.joinToString(" · ") { engineName(it) } ?: if (sources.isNotEmpty()) tr("Источники в ответе", "Sources in the answer", "Жауаптағы дереккөздер") else tr("Ответ не подтверждён веб-источниками", "The answer is not confirmed by the web", "Жауап веб-дереккөздермен расталмаған"), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (search != null) Text(if (search.cached) tr("кэш", "cache", "кэш") else String.format(java.util.Locale.US, "%.1f ", search.ms / 1000f) + tr("с", "s", "с"), color = p.faint, fontSize = 12.sp)
            Glyph(Lucide.Chevron, 16.dp, p.muted, Modifier.rotate(if (open) 180f else 0f))
        }
        if (!open && sources.isNotEmpty()) Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) { sources.take(3).forEachIndexed { at, source ->
            Row(Modifier.weight(1f, false).heightIn(min = 36.dp).clip(RoundedCornerShape(9.dp)).background(p.elev).border(1.dp, p.line, RoundedCornerShape(9.dp)).clickable(role = Role.Button) { host.open(source.url) }.padding(horizontal = 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text("${at + 1}", fontSize = 12.sp); Text(siteOf(source.url), color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } }
        AnimatedVisibility(open) { Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
            if (!search?.query.isNullOrEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Glyph(Lucide.Find, 13.dp, p.muted, Modifier.padding(top = 2.dp)); Text(search!!.query, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
            sources.forEachIndexed { at, source -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.elev).border(1.dp, p.line, RoundedCornerShape(12.dp)).clickable(role = Role.Button) { host.open(source.url) }.padding(12.dp), Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(p.subtle), Alignment.Center) { Text("${at + 1}", fontSize = 12.sp, lineHeight = 14.sp) }; Text(siteOf(source.url), Modifier.weight(1f), color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(source.title, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (source.snippet.isNotEmpty()) Text(source.snippet, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val time = remember(source.at) { serverTime(source.at) }
                if (time > 0) Text(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, java.util.Locale(chatLang())).format(java.util.Date(time)), color = p.faint, fontSize = 12.sp, lineHeight = 16.sp)
            } }
        } }
    }
}

// ---------- files of an answer ----------

private val SHEETS = setOf("xls", "xlsx", "csv", "tsv", "ods"); private val PACKS = setOf("zip", "rar", "7z", "gz", "tar", "apk"); private val CODES = setOf("js", "jsx", "ts", "tsx", "json", "html", "htm", "css", "py", "sh", "go", "rs", "java", "kt", "sql", "yaml", "yml", "xml")
private val SOUNDS = setOf("mp3", "m4a", "ogg", "opus", "wav", "flac", "aac"); private val SHOTS = setOf("png", "jpg", "jpeg", "webp", "gif", "avif", "svg"); private val FILMS = setOf("mp4", "webm", "mov", "mkv")
internal fun fileFace(name: String, mime: String): Pair<ImageVector, Color> { val ext = name.substringAfterLast('.', "").lowercase(); return when {
    mime.startsWith("image/") || ext in SHOTS -> Lucide.Photo to Color(0xFF8BB8F0)
    mime.startsWith("video/") || ext in FILMS -> Lucide.Clapper to Color(0xFFF0A08B)
    mime.startsWith("audio/") || ext in SOUNDS -> Lucide.Music to Color(0xFFD9A0F0)
    ext in PACKS -> Lucide.Drive to Color(0xFFE3C07A)
    ext in SHEETS -> Icons.Grid to Color(0xFF7CC79A)
    ext in CODES -> Lucide.CodeTag to Color(0xFF9DB4E8)
    ext == "pdf" -> Icons.File to Color(0xFFEB8E8E)
    ext == "ppt" || ext == "pptx" -> Lucide.Slides to Color(0xFFF0B07A)
    ext == "doc" || ext == "docx" -> Icons.File to Color(0xFF86AEEA)
    else -> Icons.File to Color(0xFFB9A7E8)
} }

/** What the model made: pictures as pictures, music and voice with a player, everything else as a card with its type, the eye and saving. */
@Composable
internal fun MadeFiles(files: List<ChatFile>, words: String = "") {
    if (files.isEmpty()) return
    val p = LocalPalette.current
    val wire = LocalWire.current
    val host = LocalHost.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pictures = LocalPictures.current
    fun ext(file: ChatFile) = file.name.substringAfterLast('.', "").lowercase()
    val shots = files.filter { it.mime.startsWith("image/") || ext(it) in SHOTS && ext(it) != "svg" }
    var full by remember { mutableIntStateOf(-1) }
    if (shots.isNotEmpty() && pictures != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (part in shots.take(3)) {
        AsyncImage(fileAddress(wire, part), part.name, pictures, Modifier.weight(1f).then(if (shots.size == 1) Modifier.heightIn(max = 420.dp) else Modifier.aspectRatio(1f)).clip(RoundedCornerShape(18.dp)).background(p.subtle).clickable(role = Role.Image) { full = shots.indexOf(part) }, contentScale = if (shots.size == 1) ContentScale.FillWidth else ContentScale.Crop)
    } }
    if (full >= 0) FullPicture(shots.map { fileAddress(wire, it) }, full, { at -> scope.launch { save(context, wire, shots[at]) } }) { full = -1 }
    for (file in files.filter { it !in shots.take(3) }) {
        val sound = file.mime.startsWith("audio/") || ext(file) in SOUNDS
        if (sound && (words.isNotEmpty() || spoken(file))) { VoiceCard(file, true, words.ifEmpty { null }, onSave = { scope.launch { save(context, wire, file) } }); continue }
        val (icon, tone) = fileFace(file.name, file.mime)
        val look: (() -> Unit)? = if (docKind(file.name) != null && file.url != null) ({ host.look(wire.picture(file.url), file.name) }) else null
        val voice = LocalVoice.current
        var ready by remember(file.id) { mutableStateOf<File?>(null) }
        var loading by remember(file.id) { mutableStateOf<Float?>(null) }
        val on = voice.playing == file.id
        fun play() { scope.launch {
            val here = ready ?: run { loading = 0f; try { ChatFiles.get(context, wire, file) { loading = it }.also { ready = it } } catch (error: WireError) { context.toast(error.message.orEmpty()); null } finally { loading = null } } ?: return@launch
            voice.toggle(file.id, here, 0f)
        } }
        val shape = RoundedCornerShape(20.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(p.elev).border(1.dp, p.line, shape).clickable(role = Role.Button) { if (sound) play() else if (look != null) look() else scope.launch { save(context, wire, file) } }) {
            Row(Modifier.padding(start = 11.dp, end = 5.dp, top = 11.dp, bottom = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.size(54.dp).clip(RoundedCornerShape(15.dp)).background(tone.copy(alpha = if (p.light) .26f else .17f)), Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    val ink = if (p.light) androidx.compose.ui.graphics.lerp(tone, Color.Black, .52f) else tone
                    if (loading != null) Spinner(24.dp, ink) else Glyph(if (sound) (if (on && !voice.paused) Icons.Pause else Icons.Play) else icon, if (sound) 24.dp else 22.dp, ink)
                    if (!sound) Text(ext(file).take(4).uppercase(), color = ink, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Text(file.name, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                    if (sound && on) Box(Modifier.fillMaxWidth().height(16.dp).pointerInput(file.id) { detectTapGestures { voice.seek(file.id, it.x / size.width * voice.total) } }, Alignment.CenterStart) { Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(p.hair)) { Box(Modifier.fillMaxWidth(if (voice.total > 0) (voice.at / voice.total).coerceIn(0f, 1f) else 0f).fillMaxHeight().clip(CircleShape).background(p.accent)) } }
                    val note = if (sound && on) "${duration(voice.at.toInt())} / ${duration(voice.total.toInt())}" else listOf(when { sound -> tr("Аудио", "Audio", "Аудио"); look != null -> tr("Нажмите, чтобы посмотреть", "Tap to view", "Көру үшін басыңыз"); else -> tr("Нажмите, чтобы скачать", "Tap to download", "Жүктеу үшін басыңыз") }, if (file.size > 0) sizeText(file.size) else "").filter { it.isNotEmpty() }.joinToString(" · ")
                    Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 16.sp)
                }
                RoundButton(Lucide.Fetch, tr("Скачать", "Download", "Жүктеу") + ": " + file.name, { scope.launch { save(context, wire, file) } })
            }
        }
    }
}

/** The kind of a file as a small tile of its own colour. */
@Composable
internal fun FileMark(name: String, mime: String, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val p = LocalPalette.current
    val (icon, tone) = fileFace(name, mime)
    val ink = if (p.light) androidx.compose.ui.graphics.lerp(tone, Color.Black, .52f) else tone
    Box(Modifier.size(size).clip(RoundedCornerShape(size * .3f)).background(tone.copy(alpha = if (p.light) .26f else .17f)), Alignment.Center) { Glyph(icon, size * .46f, ink) }
}

/** What an answer cost in tokens: the line under it, as on the site. */
internal fun usageText(turn: AiTurn): String? = turn.usage?.let { (sent, got, thought) -> listOfNotNull(if (thought > 0) tr("мысли", "thoughts", "ойлар") + " $thought" else null, if (sent > 0) tr("вход", "in", "кіріс") + " $sent" else null, if (got > 0) tr("выход", "out", "шығыс") + " $got" else null).joinToString(" · ").ifEmpty { null } }

// ---------- all jobs of the agent ----------

@Composable
internal fun JobsSheet(store: AiStore, onClose: () -> Unit) = Sheet(tr("Задания агента", "Agent jobs", "Агент тапсырмалары"), onClose) {
    val p = LocalPalette.current
    var jobs by remember { mutableStateOf<List<AiJob>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { while (true) { try { jobs = store.jobs(); problem = null } catch (error: WireError) { problem = error.message }; delay(if (jobs.orEmpty().any { it.live }) 4_000 else 20_000) } }
    val now = jobs
    if (now == null) { if (problem != null) Hint(null, problem) else Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Spinner() }; return@Sheet }
    if (now.isEmpty()) Hint(tr("Заданий пока нет", "No jobs yet", "Әзірге тапсырма жоқ"), tr("Попросите сделать что-то большое: собрать презентацию, сравнить товары, разобрать тему. Агент поработает сам.", "Ask for something big: a presentation, a comparison, a study. The agent works on its own.", "Үлкен нәрсе сұраңыз: презентация, салыстыру, тақырып талдау. Агент өзі істейді."))
    for (job in now) Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(16.dp)).clickable(job.chatId.isNotEmpty(), role = Role.Button) { store.open(job.chatId); onClose() }.padding(horizontal = 8.dp, vertical = 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.size(40.dp), Alignment.Center) {
            if (job.live && job.total == 0) Spinner(32.dp) else CircularProgressIndicator({ if (job.status == "done") 1f else if (job.total > 0) job.done.toFloat() / job.total else 0f }, Modifier.size(36.dp), if (job.status == "failed") p.danger else p.accent, 3.dp, p.hair)
            if (job.status == "done") Glyph(Icons.Check, 17.dp, p.ok) else if (job.total > 0) Text("${job.done}/${job.total}", fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f)) {
            Text(job.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(when (job.status) { "queued" -> tr("В очереди", "Queued", "Кезекте"); "running" -> if (job.tool.isEmpty()) tr("Работает", "Working", "Жұмыс істеуде") else stepName(job.tool); "waiting" -> tr("Ждёт вашего ответа", "Waiting for your answer", "Жауабыңызды күтуде"); "done" -> tr("Готово", "Done", "Дайын"); "stopped" -> tr("Остановлено", "Stopped", "Тоқтатылды"); else -> tr("Не закончено", "Not finished", "Аяқталмады") } + " · " + listTime(job.at), color = if (job.status == "waiting") p.accentText else p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Glyph(Lucide.Next, 16.dp, p.faint)
    }
}
internal data class AiJob(val id: String, val chatId: String, val title: String, val status: String, val at: Long, val done: Int, val total: Int, val tool: String) { val live get() = status == "running" || status == "queued" || status == "waiting" }

// ---------- the settings of the AI chat ----------

/** Everything the page of the site keeps in "Настройки ИИ-чата" that the phone sends with a question. */
@Composable
internal fun AiSettingsSheet(store: AiStore, onMore: () -> Unit, onClose: () -> Unit) = Sheet(tr("Настройки ИИ", "AI settings", "ЖИ баптаулары"), onClose) {
    val p = LocalPalette.current
    @Composable fun head(text: String) = Text(text, Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp), color = p.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    @Composable fun switch(icon: ImageVector, title: String, note: String, on: Boolean, change: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(16.dp)).toggleable(on, role = Role.Switch, onValueChange = change).padding(horizontal = 8.dp, vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Glyph(icon, 20.dp, p.accentText)
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Medium, lineHeight = 21.sp); Text(note, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
        val knob by androidx.compose.animation.core.animateDpAsState(if (on) 21.dp else 3.dp, Motion.firm(), label = "knob")
        Box(Modifier.size(46.dp, 28.dp).clip(CircleShape).background(if (on) p.accent else p.line)) { Box(Modifier.offset(x = knob, y = 3.dp).size(22.dp).clip(CircleShape).background(if (on) p.accentFg else p.muted)) }
    }
    val now = store.rules
    head(tr("Поиск", "Search", "Іздеу"))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for ((id, name) in ENGINES) Pill(name, now.engine == id, Modifier.weight(1f)) { store.rule(now.copy(engine = id)) } }
    head(tr("Агент", "Agent", "Агент"))
    switch(Lucide.Web, tr("Искать в интернете сам", "Search the web on its own", "Интернеттен өзі іздеу"), tr("Модель решает, нужны ли свежие данные", "The model decides whether it needs fresh facts", "Жаңа дерек керек пе, модель шешеді"), now.web) { store.rule(now.copy(web = it)) }
    switch(Lucide.Photo, tr("Рисовать картинки", "Draw pictures", "Сурет салу"), tr("По просьбе в обычном чате", "When asked in a usual chat", "Кәдімгі чатта сұрағанда"), now.image) { store.rule(now.copy(image = it)) }
    switch(Lucide.Drive, tr("Доступ к Диску", "Access to the Disk", "Дискіге қолжетім"), tr("Находит, читает и сохраняет ваши файлы", "Finds, reads and saves your files", "Файлдарыңызды табады, оқиды, сақтайды"), now.files) { store.rule(now.copy(files = it)) }
    switch(Lucide.Shuffle, tr("Запасная модель", "Backup model", "Қосалқы модель"), tr("Если выбранная занята, ответит другая", "If the chosen one is busy, another answers", "Таңдалғаны бос болмаса, басқасы жауап береді"), now.fallback) { store.rule(now.copy(fallback = it)) }
    switch(Lucide.Shield, tr("Действовать без вопросов", "Act without asking", "Сұрамай әрекет ету"), tr("Иначе агент спросит перед записью и изменениями", "Otherwise the agent asks before saving and changing", "Әйтпесе агент жазар алдында сұрайды"), now.auto) { store.rule(now.copy(auto = it)) }
    Spacer(Modifier.height(8.dp))
    ActionRow(Lucide.Plug, tr("Память, стиль и подключённые сервисы", "Memory, style and connected services", "Жад, стиль және қосылған қызметтер"), note = tr("Откроется на странице сайта", "Opens on the page of the site", "Сайт бетінде ашылады"), onClick = onMore)
}
internal data class AiRules(val engine: String = "duck", val web: Boolean = true, val image: Boolean = true, val files: Boolean = true, val fallback: Boolean = true, val auto: Boolean = true)
