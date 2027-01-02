package space.vvvion.app

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

// ---------- text of an answer ----------

/** A reaction of the model is shown at the question; its mark is never words, also in answers that were saved with it. */
private val MARK = Regex("[ \\t]*(?<!`)\\[\\[\\s*(?:like|reaction\\s*:[^\\[\\]\\n]{1,24}?)\\s*]](?!`)", RegexOption.IGNORE_CASE)
internal fun withoutMarks(text: String): String = if ("[[" in text) text.replace(MARK, "") else text
private val STICKER = Regex("\\[\\[sticker:([A-Za-z0-9_-]{3,80})]]")
/** The picture of a sticker by its code, as the site names its files. */
internal fun stickerAddress(code: String) = when {
    Regex("^u-[0-9a-f]{24}$").matches(code) -> "/api/sticker/" + code.removePrefix("u-")
    Regex("^(?:cosmo|winter|neko|coffee|blob|fox|arcade)-[a-z0-9-]+$").matches(code) -> "/stickers/$code-v1.webp"
    else -> stickerGlyph(code)
}
/** Stickers of the first versions were single emoji and were named by their number: they are drawn as that emoji. */
internal fun stickerGlyph(code: String): String = if (!Regex("^[0-9A-Fa-f]{4,5}(?:-[0-9A-Fa-f]{4,5}){0,7}$").matches(code)) "" else
    code.split('-').joinToString("") { part -> part.toInt(16).let { if (Character.isValidCodePoint(it)) String(Character.toChars(it)) else "" } }.let { if (code.length == 4) it + "\uFE0F" else it }
@Composable
internal fun StickerArt(address: String, label: String, size: Dp, modifier: Modifier = Modifier) {
    val pictures = LocalPictures.current
    if ('/' !in address) Text(address, modifier.semantics { contentDescription = label.ifEmpty { address } }, fontSize = (size.value * .62f).sp, lineHeight = (size.value * .8f).sp)
    else if (pictures != null) AsyncImage(LocalWire.current.picture(address), label, pictures, modifier.size(size))
}
private val FILE_LINK = Regex("(?<!!)\\[([^\\]\\n]{1,160})]\\((?:https://vvvion\\.space)?(/api/(?:disk|mega)/[A-Za-z0-9_-]{8,80}(?:\\?[^)\\s]*)?)\\)")
/** Files of the disk an answer links to: the name and the address on the site. */
internal fun answerFiles(text: String): List<Pair<String, String>> = FILE_LINK.findAll(text).map { it.groupValues[1].trim(' ', '*', '`', '\u00A0') to it.groupValues[2] }.distinctBy { it.second }.take(12).toList()
internal fun stickerOnly(text: String): String? = STICKER.matchEntire(text.trim())?.groupValues?.get(1)

internal sealed interface AnswerPiece {
    data class Words(val text: String) : AnswerPiece
    data class Sticker(val code: String) : AnswerPiece
    data class Ask(val question: AiQuestion?) : AnswerPiece
}
private val ASK = Regex("```vvvion-question[^\\n]*\\n([\\s\\S]*?)(```|$)", RegexOption.IGNORE_CASE)
/** An answer may hold stickers and one card with a question between its words. */
internal fun answerPieces(text: String): List<AnswerPiece> {
    val out = ArrayList<AnswerPiece>()
    fun words(whole: String) {
        val part = withoutMarks(whole)
        var from = 0
        for (m in STICKER.findAll(part)) { part.substring(from, m.range.first).takeIf { it.isNotBlank() }?.let { out += AnswerPiece.Words(it.trim('\n')) }; out += AnswerPiece.Sticker(m.groupValues[1]); from = m.range.last + 1 }
        part.substring(from).takeIf { it.isNotBlank() }?.let { out += AnswerPiece.Words(it.trim('\n')) }
    }
    var from = 0
    for (m in ASK.findAll(text)) { words(text.substring(from, m.range.first)); out += AnswerPiece.Ask(if (m.groupValues[2].isEmpty()) null else readQuestion(m.groupValues[1])); from = m.range.last + 1 }
    words(text.substring(from))
    return out
}
/** Words without marks: to copy, to select and to read aloud. */
internal fun plainText(text: String): String = withoutMarks(text).replace(ASK, "").replace(STICKER, "").replace(Regex("```[^\\n]*\\n?"), "").replace(Regex("(?m)^#{1,6}\\s+"), "").replace(Regex("(\\*\\*|__|`)"), "")
    .replace(Regex("!?\\[([^\\]]+)]\\([^)]+\\)"), "$1").replace(Regex("(?m)^\\|?[\\s:|-]{5,}\\|?$"), "").replace(Regex("(?m)^\\s*[-*]\\s+"), "• ").replace(Regex("\\n{3,}"), "\n\n").trim()

// ---------- a question of the model ----------

internal data class AiOption(val id: String, val label: String, val hint: String)
internal data class AiQuestionStep(val title: String, val note: String, val kind: String, val options: List<AiOption>, val own: Boolean, val hint: String, val most: Int)
internal data class AiQuestion(val steps: List<AiQuestionStep>)

/** The same card as on the site (src/lib/ai/question.ts). Anything unclear is not shown as a card. */
internal fun readQuestion(raw: String): AiQuestion? {
    if (raw.length > 6_000) return null
    val body = try { JSONObject(raw.replace(Regex(",\\s*([}\\]])"), "$1")) } catch (_: JSONException) { return null }
    val steps = body.optJSONArray("steps").each { row ->
        val kind = row.optString("type").takeIf { it == "multi" || it == "text" } ?: "single"
        val options = if (kind == "text") emptyList() else row.optJSONArray("options").each { AiOption(it.optString("id"), it.optString("label").trim().take(60), it.optString("hint").trim().take(100)).takeIf { item -> item.label.isNotEmpty() } }.take(8)
        val title = row.optString("title").trim().take(140)
        if (title.isEmpty() || kind != "text" && options.size < 2) null
        else AiQuestionStep(title, row.optString("subtitle").trim().take(140), kind, options, kind == "text" || row.optBoolean("allowCustom"), row.optString("customPlaceholder").trim().take(60), if (kind == "multi") row.optInt("max", options.size).coerceIn(1, options.size) else 1)
    }.take(4)
    return if (body.optInt("v") != 1 || steps.isEmpty()) null else AiQuestion(steps)
}
/** What the model reads as the answer: word for word as on the site. */
internal fun questionAnswer(question: AiQuestion, picked: List<List<String>>, own: List<String>): String {
    if (question.steps.size == 1 && picked[0].size == 1 && own[0].isBlank()) return picked[0][0]
    return question.steps.mapIndexed { index, step ->
        val parts = picked[index] + listOfNotNull(own[index].trim().take(300).takeIf { it.isNotEmpty() }?.let { "своё: «$it»" })
        "• ${step.title} — " + if (parts.isEmpty()) "пропущено" else parts.joinToString("; ")
    }.joinToString("\n").take(1_000)
}

@Composable
internal fun QuestionCard(question: AiQuestion, open: Boolean, onAnswer: (String) -> Unit) {
    val p = LocalPalette.current
    var picked by remember(question) { mutableStateOf(question.steps.map { emptyList<String>() }) }
    var own by remember(question) { mutableStateOf(question.steps.map { "" }) }
    var sent by remember(question) { mutableStateOf(false) }
    val live = open && !sent
    val quick = question.steps.size == 1 && question.steps[0].kind == "single" && !question.steps[0].own
    fun send(text: String) { sent = true; onAnswer(text) }
    Column(Modifier.fillMaxWidth().alpha(if (live) 1f else .62f).clip(RoundedCornerShape(22.dp)).background(p.elev).border(1.dp, p.edge, RoundedCornerShape(22.dp)).padding(14.dp), Arrangement.spacedBy(14.dp)) {
        question.steps.forEachIndexed { index, step ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(step.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
                if (step.note.isNotEmpty()) Text(step.note, color = p.muted, fontSize = 14.sp, lineHeight = 18.sp)
                for (option in step.options) {
                    val on = option.label in picked[index]
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).background(if (on) p.tint else p.soft).border(1.dp, if (on) p.accent else p.hair, RoundedCornerShape(16.dp)).clickable(live, role = if (step.kind == "multi") Role.Checkbox else Role.RadioButton) {
                        if (quick) send(option.label) else picked = picked.toMutableList().also { all -> all[index] = if (step.kind != "multi") listOf(option.label) else if (on) all[index] - option.label else (all[index] + option.label).take(step.most) }
                    }.semantics { selected = on }.padding(horizontal = 13.dp, vertical = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(option.label, fontSize = 15.sp, lineHeight = 20.sp); if (option.hint.isNotEmpty()) Text(option.hint, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
                        if (on) Glyph(Icons.Check, 18.dp, p.accentText)
                    }
                }
                if (step.own && live) Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(16.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(16.dp)).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field(own[index], { text -> own = own.toMutableList().also { it[index] = text.take(300) } }, step.hint.ifEmpty { tr("Свой вариант…", "Your own…", "Өз нұсқаңыз…") }, Modifier.weight(1f).padding(vertical = 11.dp), lines = 3)
                }
            }
        }
        if (live && !quick) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton(tr("Ответить", "Answer", "Жауап беру"), enabled = question.steps.indices.any { picked[it].isNotEmpty() || own[it].isNotBlank() }) { send(questionAnswer(question, picked, own)) }
            MainButton(tr("Пропустить", "Skip", "Өткізіп жіберу"), quiet = true) { send("Пропускаю вопрос — выбери разумные значения сам и продолжай.") }
        }
    }
}

// ---------- the job of the agent ----------

internal data class AiTaskQuestion(val id: String, val kind: String, val title: String, val lines: List<String>, val options: List<AiOption>)
internal data class AiTask(
    val id: String, val title: String, val status: String, val plan: List<Pair<String, String>>, val steps: List<AiStep>, val question: AiTaskQuestion?,
    val result: String, val images: List<String>, val files: List<ChatFile>, val next: List<String>, val canResume: Boolean, val rev: Int,
) { val live get() = status == "running" || status == "queued" || status == "waiting" }

internal fun JSONArray?.words(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
internal fun readTask(row: JSONObject): AiTask {
    val asked = row.optJSONObject("question")
    val question = asked?.let {
        val kind = it.optString("kind")
        AiTaskQuestion(it.optString("id"), kind, when (kind) { "ask" -> it.optString("title"); "image_model" -> tr("Какой моделью нарисовать?", "Which model should draw it?", "Қай модельмен салайын?"); else -> tr("Разрешить это действие?", "Allow this action?", "Бұл әрекетке рұқсат беру керек пе?") },
            if (kind == "image_model") listOf(it.optString("prompt")) else it.optJSONArray("lines").words(),
            if (kind == "image_model") it.optJSONArray("options").each { option -> AiOption(option.optString("id"), option.optString("label"), "") } else it.optJSONArray("options").words().map { word -> AiOption(word, word, "") })
    }
    return AiTask(row.optString("id"), row.optString("title"), row.optString("status"), row.optJSONArray("plan").each { it.optString("title") to it.optString("status") },
        row.optJSONArray("steps").let { all -> (0 until (all?.length() ?: 0)).mapNotNull { at -> all!!.optJSONObject(at)?.let { readStep(it, at) } } }, question, row.optString("result"),
        row.optJSONArray("images").words(), row.optJSONArray("files").each(::madeFile), row.optJSONArray("next").words(), row.optBoolean("canResume"), row.optInt("rev"))
}
internal fun stepName(tool: String): String = when (tool) {
    "think" -> tr("Обдумывает следующий шаг", "Thinking about the next step", "Келесі қадамды ойлап жатыр")
    "web_search" -> tr("Поиск в интернете", "Web search", "Интернеттен іздеу")
    "fetch_url" -> tr("Чтение страницы", "Reading a page", "Бетті оқу")
    "run_helpers" -> tr("Помощники", "Helpers", "Көмекшілер")
    "helper" -> tr("Помощник", "Helper", "Көмекші")
    "calculate" -> tr("Расчёт", "Calculation", "Есептеу")
    "generate_image" -> tr("Рисунок", "Drawing", "Сурет салу")
    "my_files", "my_folders" -> tr("Поиск на Диске", "Looking on Disk", "Дискіден іздеу")
    "read_my_file" -> tr("Чтение файла", "Reading a file", "Файлды оқу")
    "save_files" -> tr("Сохранение проекта", "Saving the project", "Жобаны сақтау")
    "save_my_text", "write_my_file", "edit_my_file" -> tr("Сохранение файла", "Saving a file", "Файлды сақтау")
    "make_documents" -> tr("Сборка документов", "Building documents", "Құжаттарды құрастыру")
    "create_my_folder" -> tr("Новая папка", "New folder", "Жаңа қалта")
    "calendar_create" -> tr("Событие в календаре", "Calendar event", "Күнтізбедегі оқиға")
    "alarm_set" -> tr("Будильник или таймер", "Alarm or timer", "Оятқыш не таймер")
    "alarm_list" -> tr("Просмотр будильников", "Checking the alarms", "Оятқыштарды қарау")
    "alarm_off" -> tr("Выключение будильника", "Turning an alarm off", "Оятқышты өшіру")
    "calendar_list", "calendar_search", "calendar_free" -> tr("Просмотр календаря", "Checking the calendar", "Күнтізбені қарау")
    "calendar_update" -> tr("Изменение события", "Changing an event", "Оқиғаны өзгерту")
    "calendar_delete" -> tr("Удаление события", "Deleting an event", "Оқиғаны жою")
    "message_friend" -> tr("Сообщение другу", "Message to a friend", "Досқа хабарлама")
    "play_music" -> tr("Музыка", "Music", "Музыка")
    "weather" -> tr("Погода", "Weather", "Ауа райы")
    "exchange_rates" -> tr("Курс валют", "Exchange rate", "Валюта бағамы")
    "search_vvvion" -> tr("Поиск в VVVion", "Search in VVVion", "VVVion ішінен іздеу")
    "memory_save" -> tr("Запоминает", "Remembering", "Есте сақтау")
    "memory_forget" -> tr("Забывает", "Forgetting", "Ұмыту")
    "send_web_image" -> tr("Картинка из интернета", "Picture from the web", "Интернеттегі сурет")
    "switch_model" -> tr("Модель занята, продолжает другая", "The model is busy, another one goes on", "Модель бос емес, басқасы жалғастырады")
    "wait_provider" -> tr("Ждёт очереди у провайдера", "Waiting for the provider", "Провайдердің кезегін күтуде")
    "ask_user" -> tr("Вопрос тебе", "A question for you", "Саған сұрақ")
    "review" -> tr("Проверка результата", "Checking the result", "Нәтижені тексеру")
    "write_answer" -> tr("Пишет итог", "Writing the result", "Қорытынды жазу")
    else -> tr("Подключённый сервис", "Connected service", "Қосылған қызмет")
}

/** The plan, the step that goes on, a question and the files of a long job. It works on the server; the card only follows. */
@Composable
internal fun TaskCard(store: AiStore, id: String, wordless: Boolean) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    var task by remember(id) { mutableStateOf<AiTask?>(null) }
    var gone by remember(id) { mutableStateOf(false) }
    var busy by remember(id) { mutableStateOf(false) }
    var turn by remember(id) { mutableIntStateOf(0) }
    var open by remember(id) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(id, turn) {
        while (true) {
            try { store.task(id, task?.rev ?: -1)?.let { task = it } } catch (error: WireError) { if (error.status == 404) { gone = true; return@LaunchedEffect } }
            if (task?.live == false) return@LaunchedEffect
            delay(if (task?.status == "waiting") 5_000 else 2_200)
        }
    }
    val now = task
    if (gone) return
    if (now == null) { Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.elev).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Spinner(20.dp); Text(tr("Загружаю задание", "Loading the job", "Тапсырма жүктелуде"), color = p.muted) }; return }
    val done = now.plan.count { it.second == "done" }
    val step = now.steps.lastOrNull { it.status == "running" }
    val shown = open ?: now.live
    fun act(vararg pairs: Pair<String, Any?>) { if (!busy) { busy = true; store.taskAct({ busy = false; turn++ }, *pairs) } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.elev).border(1.dp, if (now.status == "waiting") p.accent else p.line, RoundedCornerShape(22.dp)).padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { open = !shown }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(42.dp), Alignment.Center) {
                if (now.live && now.plan.isEmpty()) Spinner(38.dp)
                else { CircularProgressIndicator({ if (now.status == "done") 1f else if (now.plan.isEmpty()) 0f else done.toFloat() / now.plan.size }, Modifier.size(38.dp), if (now.status == "failed") p.danger else p.accent, 3.dp, p.hair)
                    if (now.status == "done") Glyph(Icons.Check, 18.dp, p.ok) else Text(if (now.status == "waiting") "?" else if (now.plan.isEmpty()) "" else "$done/${now.plan.size}", fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
            Column(Modifier.weight(1f)) {
                Text(now.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(when (now.status) { "queued" -> tr("В очереди", "Queued", "Кезекте"); "running" -> step?.let { stepName(it.tool) + if (it.detail.isNotEmpty()) ": " + it.detail else "" } ?: tr("Работает", "Working", "Жұмыс істеуде")
                    "waiting" -> tr("Ждёт вашего ответа", "Waiting for your answer", "Жауабыңызды күтуде"); "done" -> tr("Готово", "Done", "Дайын"); "stopped" -> tr("Остановлено", "Stopped", "Тоқтатылды"); else -> tr("Не закончено", "Not finished", "Аяқталмады") }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (now.live) RoundButton(Icons.Stop, tr("Остановить задание", "Stop the job", "Тапсырманы тоқтату"), { act("action" to "task-stop", "id" to id) }, enabled = !busy) else Glyph(Lucide.Chevron, 18.dp, p.muted)
        }
        now.question?.let { question ->
            var text by remember(question.id) { mutableStateOf("") }
            fun reply(choice: String?, words: String? = null) = act("action" to "task-answer", "id" to id, "questionId" to question.id, "choice" to choice, "text" to words)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.tint).padding(12.dp), Arrangement.spacedBy(8.dp)) {
                Text(question.title, fontWeight = FontWeight.SemiBold)
                for (line in question.lines) Text(line, color = p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                if (question.kind == "approve") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MainButton(tr("Разрешить", "Allow", "Рұқсат беру"), enabled = !busy) { reply("yes") }; MainButton(tr("Не надо", "No", "Керек емес"), enabled = !busy, quiet = true) { reply("no") } }
                else for (option in question.options) MainButton(option.label, Modifier.fillMaxWidth(), !busy, quiet = true) { reply(option.id) }
                if (question.kind == "ask") Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(23.dp)).background(p.elev).padding(start = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field(text, { text = it.take(2_000) }, tr("Свой ответ", "Your own answer", "Өз жауабыңыз"), Modifier.weight(1f).padding(vertical = 11.dp), lines = 4)
                    RoundButton(Icons.Up, tr("Ответить", "Answer", "Жауап беру"), { reply(null, text.trim()) }, enabled = text.isNotBlank() && !busy, tint = if (text.isNotBlank()) p.accentText else p.faint)
                }
            }
        }
        if (shown) {
            for ((title, state) in now.plan) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.padding(top = 2.dp).size(18.dp).clip(CircleShape).background(if (state == "done") p.ok.copy(alpha = .22f) else Color.Transparent).border(1.5.dp, if (state == "done") p.ok else if (state == "doing") p.accent else p.faint, CircleShape), Alignment.Center) { if (state == "done") Glyph(Icons.Check, 12.dp, p.ok) }
                Text(title, color = if (state == "todo") p.muted else p.fg, fontSize = 14.sp, lineHeight = 20.sp)
            }
            // Thinking between the steps says nothing by itself, except while it lasts.
            val steps = now.steps.filter { it.tool != "think" || it.status == "running" }
            if (steps.isNotEmpty()) StepRail(steps)
            if (now.status == "running" && now.plan.isEmpty()) Text(tr("Можно закрыть приложение: работа продолжится, а результат придёт уведомлением.", "You can close the app: the work goes on and the result comes as a notification.", "Қолданбаны жаба аласыз: жұмыс жалғасады, нәтиже хабарландыру болып келеді."), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (now.canResume) MainButton(tr("Продолжить", "Continue", "Жалғастыру"), enabled = !busy) { act("action" to "task-resume", "id" to id) }
    }
    MadeFiles(now.files)
    if (!now.live && wordless && now.result.isNotBlank()) SelectionContainer { Markdown(now.result, false) }
    for (address in now.images) if (pictures != null) AsyncImage(wire.picture(address), null, pictures, Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit)
    if (!now.live) for (idea in now.next) Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(15.dp)).background(p.soft).clickable(role = Role.Button) { store.say(idea) }.padding(horizontal = 13.dp, vertical = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Text(idea, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 19.sp); Glyph(Icons.Up, 16.dp, p.accentText) }
}

// ---------- the settings of the chat ----------

internal fun levelName(level: String) = when (level) {
    "off" -> tr("Быстрая", "Quick", "Жылдам"); "low" -> tr("Низкий", "Low", "Төмен"); "medium" -> tr("Средний", "Medium", "Орташа"); "high" -> tr("Высокий", "High", "Жоғары")
    "xhigh" -> tr("Очень высокий", "Extra high", "Өте жоғары"); "max" -> tr("Максимум", "Maximum", "Ең жоғары"); else -> tr("Авто", "Auto", "Авто")
}
@Composable
private fun Caption(text: String) = Text(text.uppercase(), Modifier.padding(start = 4.dp, top = 14.dp, bottom = 7.dp).semantics { heading() }, color = LocalPalette.current.faint, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.SemiBold)
@Composable
private fun RowScope.Choice(icon: ImageVector, text: String, on: Boolean, role: Role = Role.Button, framed: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(15.dp)
    Row(Modifier.weight(1f).height(48.dp).clip(shape).background(if (on) p.wash.copy(alpha = .2f) else if (framed) p.soft else Color.Transparent).border(1.dp, if (on) p.accent.copy(alpha = .55f) else if (framed) p.hair else Color.Transparent, shape)
        .clickable(role = role, onClick = onClick).semantics { selected = on }.padding(horizontal = 5.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Glyph(icon, 16.dp, if (on) p.fg else p.muted)
        Text(text, Modifier.weight(1f, false), color = if (on) p.fg else p.muted, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun ModelIcon(icon: String, size: Dp) {
    val pictures = LocalPictures.current
    if (icon.startsWith("data:") && pictures != null) AsyncImage(remember(icon) { decodeData(icon) }, null, pictures, Modifier.size(size).clip(RoundedCornerShape(size / 4)), contentScale = ContentScale.Crop) else Glyph(Icons.Spark, size, LocalPalette.current.accentText)
}
@Composable
private fun PickRow(icon: @Composable () -> Unit, name: String, note: String, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(if (on) p.tint else Color.Transparent).clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        icon()
        Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (note.isNotEmpty()) CoinText(note, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        if (on) Glyph(Icons.Check, 19.dp, p.accentText)
    }
}

/** Behind the plus: what goes with the question and what kind of an answer is wanted. The model is chosen by its own name. */
@Composable
internal fun AddSheet(store: AiStore, onFile: () -> Unit, onPhoto: () -> Unit, onCall: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val drawing = store.format == "image"
    Sheet(tr("Добавить к вопросу", "Add to the question", "Сұраққа қосу"), onClose) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (!drawing) { Choice(Lucide.Photo, tr("Фото", "Photo", "Фото"), false) { onClose(); onPhoto() }; Choice(Lucide.Clip, tr("Файл", "File", "Файл"), false) { onClose(); onFile() } }
            Choice(Lucide.Waves, tr("Звонок", "Call", "Қоңырау"), false) { onClose(); onCall() }
        }
        Caption(tr("Формат ответа", "Response format", "Жауап пішімі"))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(18.dp)).padding(3.dp), Arrangement.spacedBy(3.dp)) {
            Choice(Lucide.Lines, tr("Текст", "Text", "Мәтін"), store.format.isEmpty(), Role.RadioButton, false) { store.format = "" }
            Choice(Lucide.Photo, tr("Картинка", "Image", "Сурет"), drawing, Role.RadioButton, false) { store.format = "image"; store.agent = false }
            Choice(Lucide.Clapper, tr("Сценарий", "Script", "Сценарий"), store.format == "scenario", Role.RadioButton, false) { store.format = "scenario"; store.agent = false }
        }
        Caption(tr("Как отвечать", "How to answer", "Қалай жауап беру"))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Choice(Lucide.Robot, tr("Агент", "Agent", "Агент"), store.agent, Role.Switch) { store.agent = !store.agent; if (store.agent) store.format = "" }
            Choice(Lucide.Web, tr("Поиск", "Search", "Іздеу"), store.web, Role.Switch) { store.web = !store.web }
            Choice(Lucide.AskCard, tr("Вопросы", "Questions", "Сұрақтар"), store.questions, Role.Switch) { store.askBack(!store.questions) }
        }
        Text(if (store.agent) tr("Агент составит план и сделает задание в фоне: найдёт, посчитает, соберёт файлы.", "The agent makes a plan and does the job in the background: finds, counts, builds files.", "Агент жоспар құрып, тапсырманы фонда орындайды: іздейді, есептейді, файл жасайды.")
            else if (store.questions) tr("Модель может уточнить задачу карточкой с вариантами.", "The model may ask back with a card of options.", "Модель нұсқалары бар карточкамен нақтылай алады.") else tr("Модель отвечает без уточняющих вопросов.", "The model answers without asking back.", "Модель нақтыламай жауап береді."), Modifier.padding(start = 4.dp, top = 12.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

/** The characters a person already has. A tap begins a talk with one. */
@Composable
internal fun MyRoles(store: AiStore, onTalk: () -> Unit, onShop: () -> Unit, onClose: () -> Unit) = Sheet(tr("Мои персонажи", "My characters", "Кейіпкерлерім"), onClose, scroll = false) {
    LaunchedEffect(Unit) { store.renew() }
    val mine = store.roles.filter { it.open }
    if (mine.isEmpty()) { if (store.roles.isEmpty()) Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { Spinner() } else Hint(tr("Пока никого", "Nobody yet", "Әзірге ешкім жоқ"), tr("Персонажи есть в магазине, часть из них бесплатные.", "Characters are in the shop, some are free.", "Кейіпкерлер дүкенде бар, кейбірі тегін.")) }
    else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) { items(mine, key = { it.id }) { role -> PickRow({ RoleFace(role, 46.dp) }, role.name, role.role, role.id == store.role) { store.play(role); onTalk() } } }
    MainButton(tr("Все персонажи в магазине", "All characters in the shop", "Дүкендегі барлық кейіпкерлер"), Modifier.padding(top = 12.dp).fillMaxWidth(), quiet = true, onClick = onShop)
}
@Composable
private fun RoleFace(role: AiRole?, size: Dp) {
    val p = LocalPalette.current
    val pictures = LocalPictures.current
    if (role != null && role.face.isNotEmpty() && pictures != null) AsyncImage(LocalWire.current.picture(role.face), null, pictures, Modifier.size(size).clip(CircleShape).background(p.soft), contentScale = ContentScale.Crop)
    else Box(Modifier.size(size).clip(CircleShape).background(p.wash.copy(alpha = .15f)), Alignment.Center) { Glyph(if (role == null) Icons.Spark else Lucide.Person, size * .46f, p.accentText) }
}
/** Behind the name of the model: which one answers, how long it thinks and whom it plays. */
@Composable
internal fun ModelSheet(store: AiStore, onShop: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    var roles by remember { mutableStateOf(false) }
    val drawing = store.format == "image"
    // The list of roles is long and scrolls by itself; two scrolls inside each other pulled the finger apart.
    if (roles) { Sheet(tr("Роли и персонажи", "Roles and characters", "Рөлдер мен кейіпкерлер"), { roles = false }, scroll = false) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item(key = "none") { PickRow({ RoleFace(null, 46.dp) }, tr("Без роли", "No role", "Рөлсіз"), tr("Обычный ответ модели", "The plain answer of the model", "Модельдің қарапайым жауабы"), store.role.isEmpty()) { store.play(AiRole("", "", "", "", true, 0)); roles = false } }
            items(store.roles, key = { it.id }) { role -> PickRow({ RoleFace(role, 46.dp) }, role.name, if (role.open) role.role else role.role + " · " + coins(role.price.toLong()) + tr(" в магазине", " in the shop", " дүкенде"), role.id == store.role) { if (role.open) { store.play(role); roles = false } else onShop() } }
        }
    }; return }
    Sheet(if (drawing) tr("Модель картинок", "Image model", "Сурет моделі") else tr("Модель", "Model", "Модель"), onClose) {
        val list = if (drawing) store.images else store.models
        if (list.isEmpty()) Hint(null, tr("Список моделей не загрузился", "The list of models did not load", "Модельдер тізімі жүктелмеді"), action = tr("Повторить", "Try again", "Қайталау")) { store.start() }
        for (model in list) PickRow({ ModelIcon(model.icon, 26.dp) }, model.name, listOfNotNull(if (model.contextKb > 0) tr("контекст ${model.contextKb}K", "${model.contextKb}K context", "контекст ${model.contextKb}K") else null, if (model.reasoning.isNotEmpty()) tr("рассуждает", "reasons", "ойланады") else null, if (model.premium) "Premium" else null).joinToString(", "),
            model.id == if (drawing) store.imageModel else store.model) { if (drawing) store.chooseImage(model) else store.choose(model); if (drawing || model.reasoning.isEmpty()) onClose() }
        if (!drawing && store.levels.isNotEmpty()) {
            Caption(tr("Рассуждение", "Reasoning", "Ойлау"))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp)) { for (level in store.levels) { val on = level == store.reasoning
                Box(Modifier.height(48.dp).clip(CircleShape).background(if (on) p.accent else p.soft).clickable(role = Role.RadioButton) { store.think(level) }.semantics { selected = on }.padding(horizontal = 16.dp), Alignment.Center) { Text(levelName(level), color = if (on) p.accentFg else p.fg, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium) }
            } }
        }
        if (store.roles.isNotEmpty()) {
            Caption(tr("Роль", "Role", "Рөл"))
            val now = store.roles.firstOrNull { it.id == store.role }
            PickRow({ RoleFace(now, 42.dp) }, now?.name ?: tr("Без роли", "No role", "Рөлсіз"), now?.role?.ifEmpty { null } ?: tr("Выбрать персонажа", "Choose a character", "Кейіпкер таңдау"), false) { roles = true }
        }
    }
}

// ---------- reading aloud ----------

/** Reads an answer aloud with the voice of the site, piece after piece. */
internal class Speaker(private val scope: CoroutineScope, private val wire: ChatWire, private val context: android.content.Context) {
    var on by mutableStateOf<String?>(null); private set
    var loading by mutableStateOf(false); private set
    private var job: Job? = null

    fun toggle(id: String, text: String) {
        if (on == id) { stop(); return }
        stop()
        on = id
        job = scope.launch {
            try {
                for (piece in speechPieces(plainText(text))) {
                    loading = true
                    val file = File(ChatFiles.folder(context, "speech"), "${System.nanoTime()}.audio")
                    wire.speak(piece, file)
                    loading = false
                    sound(file)
                    file.delete()
                }
            } catch (error: WireError) { context.toast(error.message.orEmpty()) } catch (_: IOException) { context.toast(tr("Озвучка не удалась", "Could not read it aloud", "Дауыстап оқу мүмкін болмады")) }
            finally { loading = false; if (on == id) on = null }
        }
    }
    private suspend fun sound(file: File) {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            player.setDataSource(file.path)
            player.prepare()
            suspendCancellableCoroutine<Unit> { next ->
                player.setOnCompletionListener { if (next.isActive) next.resume(Unit) }
                player.setOnErrorListener { _, _, _ -> if (next.isActive) next.resume(Unit); true }
                player.start()
            }
        } finally { player.release() }
    }
    fun stop() { job?.cancel(); job = null; on = null; loading = false }
}
/** The first piece is short, so the voice starts soon. */
internal fun speechPieces(text: String): List<String> {
    val out = ArrayList<String>()
    val now = StringBuilder()
    for (sentence in text.split(Regex("(?<=[.!?…])\\s+|\\n+"))) {
        val limit = if (out.isEmpty()) 260 else 900
        if (now.isNotEmpty() && now.length + sentence.length > limit) { out += now.toString(); now.setLength(0) }
        var rest = sentence.trim()
        while (rest.length > 900) { out += rest.take(900); rest = rest.drop(900) }
        if (rest.isNotEmpty()) { if (now.isNotEmpty()) now.append(' '); now.append(rest) }
    }
    if (now.isNotBlank()) out += now.toString()
    return out.take(40)
}
