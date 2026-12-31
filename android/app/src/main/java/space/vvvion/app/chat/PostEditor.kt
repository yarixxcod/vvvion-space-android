package space.vvvion.app

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.io.File

/** Puts a mark around the chosen words, or around a sample if nothing is chosen, and leaves the cursor after them. */
internal fun wrapWords(value: TextFieldValue, before: String, after: String, sample: String): TextFieldValue {
    val from = value.selection.min
    val to = value.selection.max
    val chosen = value.text.substring(from, to).ifEmpty { sample }
    val text = value.text.substring(0, from) + before + chosen + after + value.text.substring(to)
    if (text.length > POST_MAX) return value
    // A sample stays chosen, so that the next letters replace it.
    return TextFieldValue(text, if (from == to) TextRange(from + before.length, from + before.length + chosen.length) else TextRange(from + before.length + chosen.length + after.length))
}

/** The attachments of a draft, one under another. */
@Composable
private fun Attached(draft: PostDraft, onChange: (PostDraft) -> Unit) {
    if (draft.files.isEmpty() && draft.clips.isEmpty() && draft.megas.isEmpty()) return
    Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
        val host = LocalHost.current
        for (file in draft.files) FileLine(file.name, sizeText(file.size), if (editable(file.mime)) ({ host.edit(file.file, false) { ready -> if (ready != null) onChange(draft.copy(files = draft.files.map { if (it == file) edited(file, ready) else it })) } }) else null, Icons.Close, true) { file.file.delete(); onChange(draft.copy(files = draft.files - file)) }
        for (clip in draft.clips) FileLine(clip.title, tr("Видео", "Video", "Бейне"), null, Icons.Close) { onChange(draft.copy(clips = draft.clips - clip)) }
        for (mega in draft.megas) FileLine(mega.title, tr("Мегадиск", "Megadisk", "Мегадиск"), null, Icons.Close) { onChange(draft.copy(megas = draft.megas - mega)) }
    }
}

/** Takes what was picked into the draft: photos smaller, everything within the limits. */
private suspend fun take(store: FeedStore, context: android.content.Context, uris: List<Uri>, read: () -> PostDraft, write: (PostDraft) -> Unit) {
    for (uri in uris) {
        if (read().files.size >= POST_FILES) { context.toast(tr("Можно приложить не больше 10 файлов", "You can attach up to 10 files", "10 файлға дейін тіркеуге болады")); return }
        val taken = ChatFiles.take(context, uri) ?: run { context.toast(tr("Файл не читается", "The file cannot be read", "Файл оқылмайды")); null } ?: continue
        try { val ready = store.attach(taken); write(read().copy(files = read().files + ready)) } catch (error: WireError) { context.toast(error.message.orEmpty()) }
    }
}

/** A new post, or a long answer to [parent]: text with marks, a preview, files and things from Circle. */
@Composable
internal fun PostEditor(store: FeedStore, parent: String?, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val draft = if (parent == null) store.draft else store.answer
    fun read() = if (parent == null) store.draft else store.answer
    fun write(value: PostDraft) { if (parent == null) store.draft = value else store.answer = value }
    var preview by remember { mutableStateOf(false) }
    var circle by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val sending = store.sending
    val rise = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, androidx.compose.animation.core.spring(.86f, 460f)); try { focus.requestFocus() } catch (_: IllegalStateException) { } }
    fun mark(before: String, after: String, sample: String) { write(read().copy(words = wrapWords(read().words, before, after, sample))); try { focus.requestFocus() } catch (_: IllegalStateException) { } }
    fun publish() { if (sending == null) store.scope.launch { if (store.publish(read(), parent)) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); context.toast(if (parent == null) tr("Запись опубликована", "Post published", "Жазба жарияланды") else tr("Ответ отправлен", "The reply was sent", "Жауап жіберілді")); onClose() } } }

    var timing by remember { mutableStateOf(false) }
    if (timing) TimeSheet(tr("Опубликовать позже", "Publish later", "Кейін жариялау"), tr("Опубликовать", "Publish", "Жариялау:"), null, { timing = false }) { at -> store.publish(read(), null, at).also { if (it) { context.toast(tr("Запись появится ", "The post will appear ", "Жазба шығады: ") + laterWhen(at)); onClose() } } }

    Dialog({ if (sending == null) onClose() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().graphicsLayerRise(rise.value).background(p.bg).safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                IsleButton(Icons.Close, tr("Закрыть редактор", "Close the editor", "Өңдегішті жабу"), { if (sending == null) onClose() })
                Text(if (parent == null) tr("Новая запись", "New post", "Жаңа жазба") else tr("Ответ", "Reply", "Жауап"), Modifier.weight(1f).padding(start = 4.dp), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                if (parent == null) IsleButton(Lucide.Clock, tr("Опубликовать позже", "Publish later", "Кейін жариялау"), { if (sending == null && !draft.empty) timing = true })
                MainButton(when { sending == null -> tr("Опубликовать", "Publish", "Жариялау"); sending < 1f && draft.files.isNotEmpty() -> "${(sending * 100).toInt()}%"; else -> tr("Проверяем…", "Checking…", "Тексерілуде…") }, enabled = sending == null && !draft.empty) { publish() }
            }
            Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                SlidingTabs(listOf("text" to tr("Текст", "Text", "Мәтін"), "view" to tr("Превью", "Preview", "Көрініс")), if (preview) "view" else "text", Modifier.width(190.dp)) { preview = it == "view" }
                Spacer(Modifier.weight(1f))
                Text("${draft.words.text.length} / $POST_MAX", color = if (draft.words.text.length > POST_MAX - 500) p.danger else p.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Attached(draft, ::write)
                if (preview) {
                    val shown by produceState<Post?>(null, draft.words.text) { value = try { store.preview(draft.words.text) } catch (_: WireError) { null } }
                    val post = shown
                    if (draft.words.text.isBlank()) Text(tr("Здесь будет запись", "Your post will appear here", "Жазбаңыз осында көрсетіледі"), color = p.faint)
                    else if (post == null) Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { Spinner() } else PostBody(post.text, post.nodes, true)
                } else BasicTextField(draft.words, { if (it.text.length <= POST_MAX) write(read().copy(words = it)) }, Modifier.fillMaxWidth().heightIn(min = 220.dp).focusRequester(focus).semantics { contentDescription = tr("Текст записи", "Text of the post", "Жазба мәтіні") },
                    textStyle = TextStyle(color = p.fg, fontSize = 17.sp, lineHeight = 26.sp), cursorBrush = SolidColor(p.accent), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    decorationBox = { inner -> Box { if (draft.words.text.isEmpty()) Text(if (parent == null) tr("Что нового?", "What’s new?", "Қандай жаңалық бар?") else tr("Ответить в обсуждение", "Reply to the discussion", "Талқылауға жауап беру"), color = p.faint, fontSize = 17.sp, lineHeight = 26.sp); inner() } })
            }
            if (parent == null) Text(tr("Перед публикацией запись может проверить модель. Markdown и HTML работают.", "A model may check the post before it appears. Markdown and HTML work.", "Жариялау алдында жазбаны модель тексеруі мүмкін. Markdown мен HTML жұмыс істейді."), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp)
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 10.dp).isle(p, RoundedCornerShape(24.dp)).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                fun add(uris: List<Uri>) { scope.launch { take(store, context, uris, ::read, ::write) } }
                RoundButton(Icons.Image, tr("Фото и видео", "Photos and videos", "Фото және бейне"), { host.pickPhotos(::add) }, tint = p.accentText)
                RoundButton(Lucide.Clip, tr("Файл", "File", "Файл"), { host.pickFiles(::add) }, tint = p.accentText)
                RoundButton(Lucide.Drive, tr("Из круга", "From Circle", "Шеңберден"), { circle = true }, tint = p.accentText)
                AnimatedVisibility(!preview) { Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(horizontal = 5.dp).width(1.dp).height(24.dp).background(p.line))
                    val sample = tr("текст", "text", "мәтін")
                    Letter("B", tr("Жирный", "Bold", "Қалың"), FontWeight.Bold) { mark("**", "**", sample) }
                    Letter("I", tr("Курсив", "Italic", "Көлбеу"), style = FontStyle.Italic) { mark("*", "*", sample) }
                    Letter("H", tr("Заголовок", "Heading", "Тақырып"), FontWeight.SemiBold) { mark("\n## ", "\n", tr("Заголовок", "Heading", "Тақырып")) }
                    RoundButton(Lucide.Lines, tr("Список", "List", "Тізім"), { mark("\n- ", "", tr("пункт", "item", "тармақ")) })
                    RoundButton(Lucide.Web, tr("Ссылка", "Link", "Сілтеме"), { mark("[", "](https://)", tr("ссылка", "link", "сілтеме")) })
                    Letter("“", tr("Цитата", "Quote", "Дәйексөз"), FontWeight.Bold) { mark("\n> ", "\n", tr("цитата", "quote", "дәйексөз")) }
                    RoundButton(Icons.Code, tr("Код", "Code", "Код"), { mark("`", "`", tr("код", "code", "код")) })
                } }
            }
        }
        if (circle) SourceSheet(store, { circle = false }) { tab, item ->
            when (tab) {
                "book" -> { val now = read(); val line = (if (now.words.text.isBlank()) "" else "\n") + tr("Читальня", "Library", "Оқу залы") + ": " + item.title; val text = (now.words.text + line).take(POST_MAX); write(now.copy(words = TextFieldValue(text, TextRange(text.length)))) }
                "video" -> if (read().clips.none { it.id == item.id } && read().clips.size < 3) write(read().copy(clips = read().clips + item))
                "mega" -> if (read().megas.none { it.id == item.id } && read().megas.size < 3) write(read().copy(megas = read().megas + item))
                "disk" -> scope.launch {
                    val address = item.url ?: return@launch
                    if (read().files.size >= POST_FILES) return@launch
                    val file = File(ChatFiles.folder(context, "out"), "${System.nanoTime()}-disk")
                    try { store.wire.fetch(store.wire.picture(address), file); val ready = store.attach(Picked(file, item.title, item.mime)); write(read().copy(files = read().files + ready)) } catch (error: WireError) { file.delete(); context.toast(error.message.orEmpty()) }
                }
            }
            circle = false
        }
    }
}
private fun Modifier.graphicsLayerRise(value: Float) = offset { androidx.compose.ui.unit.IntOffset(0, ((1f - value) * 220.dp.toPx()).toInt()) }

@Composable
private fun Letter(text: String, label: String, weight: FontWeight = FontWeight.Medium, style: FontStyle = FontStyle.Normal, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Text(text, color = p.muted, fontSize = 18.sp, fontWeight = weight, fontStyle = style, fontFamily = FontFamily.Serif) }
}

/** Books, videos and files that are already in Circle. */
@Composable
private fun SourceSheet(store: FeedStore, onClose: () -> Unit, onPick: (String, Source) -> Unit) {
    val p = LocalPalette.current
    var tab by remember { mutableStateOf("disk") }
    var failed by remember { mutableStateOf(false) }
    val items by produceState<List<Source>?>(null, tab) { value = null; failed = false; value = try { store.sources(tab) } catch (_: WireError) { failed = true; null } }
    Sheet(tr("Из круга", "From Circle", "Шеңберден"), onClose) {
        SlidingTabs(listOf("disk" to tr("Диск", "Disk", "Диск"), "mega" to tr("Мега", "Mega", "Мега"), "video" to tr("Видео", "Video", "Бейне"), "book" to tr("Книги", "Books", "Кітаптар")), tab, Modifier.fillMaxWidth()) { tab = it }
        Spacer(Modifier.height(10.dp))
        val ready = items
        when {
            failed -> Hint(null, tr("Список не загрузился", "The list did not load", "Тізім жүктелмеді"))
            ready == null -> Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { Spinner() }
            ready.isEmpty() -> Hint(null, tr("Здесь пока пусто", "Nothing here yet", "Мұнда әзірге бос"))
            else -> for (item in ready) ActionRow(when (tab) { "book" -> Lucide.Book; "video" -> Icons.Play; else -> Icons.File }, item.title, note = listOf(item.note, if (item.bytes > 0) sizeText(item.bytes) else "").filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { null }) { onPick(tab, item) }
        }
    }
}

/** A short answer under a discussion. */
@Composable
internal fun ReplyBar(store: FeedStore, parent: String, onFull: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    val scope = rememberCoroutineScope()
    val draft = store.answer
    val sending = store.sending
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 4.dp, bottom = 10.dp)) {
        Attached(draft) { store.answer = it }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IsleButton(Lucide.Clip, tr("Прикрепить", "Attach", "Тіркеу"), { host.pickFiles { uris -> scope.launch { take(store, context, uris, { store.answer }, { store.answer = it }) } } })
            Row(Modifier.weight(1f).heightIn(min = 48.dp).isle(p, RoundedCornerShape(24.dp)).padding(start = 16.dp), verticalAlignment = Alignment.Bottom) {
                BasicTextField(draft.words, { if (it.text.length <= POST_MAX) store.answer = store.answer.copy(words = it) }, Modifier.weight(1f).padding(vertical = 12.dp).semantics { contentDescription = tr("Ответ", "Reply", "Жауап") }, textStyle = TextStyle(color = p.fg, fontSize = 16.sp, lineHeight = 22.sp), cursorBrush = SolidColor(p.accent), maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), decorationBox = { inner -> Box { if (draft.words.text.isEmpty()) Text(tr("Ответить", "Reply", "Жауап беру"), color = p.faint, maxLines = 1); inner() } })
                RoundButton(Icons.Edit, tr("Открыть редактор", "Open the editor", "Өңдегішті ашу"), onFull)
            }
            if (sending != null) Box(Modifier.size(44.dp).clip(CircleShape).background(p.tint).border(1.dp, p.edge, CircleShape), Alignment.Center) { Spinner(24.dp) }
            else AccentButton(Icons.Send, tr("Отправить", "Send", "Жіберу"), { store.scope.launch { store.publish(store.answer, parent) } }, enabled = !draft.empty)
        }
    }
}
