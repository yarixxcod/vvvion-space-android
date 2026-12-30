package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** Video Studio on the phone: the request above, the clips below; on a wide screen side by side. */
@Composable
internal fun StudioScreen(store: StudioStore, low: Dp) {
    val scope = rememberCoroutineScope()
    val shown = LocalShown.current
    val context = LocalContext.current
    val wire = LocalWire.current
    var sheet by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<Clip?>(null) }
    var joining by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(shown) { if (shown) { store.load(); store.watch() } }
    LaunchedEffect(store.prompt, store.scenes.toList()) { kotlinx.coroutines.delay(500); store.keep() }
    val list = store.models
    if (list == null || list.isEmpty()) { Box(Modifier.fillMaxSize(), Alignment.Center) {
        if (list != null) Column(Modifier.widthIn(max = 420.dp).padding(horizontal = 24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            val host = LocalHost.current
            Glyph(Lucide.Clapper, 40.dp, LocalPalette.current.accentText)
            Hint(tr("Видео ещё не включено", "Video is not switched on yet", "Видео әлі қосылмаған"), tr("Как только его включат, здесь можно будет снимать ролики. А картинку ИИ нарисует уже сейчас, потом она станет первым кадром.", "Clips will be made here as soon as it is on. The AI can draw a picture right now, and later it becomes the first frame.", "Қосылғанда роликтер осында түсіріледі. Ал суретті ЖИ қазір-ақ салады, кейін ол бірінші кадр болады."), action = tr("Проверить снова", "Check again", "Қайта тексеру")) { scope.launch { store.load() } }
            IconButton(Icons.Spark, tr("Нарисовать картинку", "Draw a picture", "Сурет салу")) { host.talk("", tr("Нарисуй картинку: ", "Draw a picture: ", "Сурет сал: "), emptyList()) }
        }
        else if (store.problem != null) Hint(tr("Studio не загрузилась", "Studio did not load", "Studio жүктелмеді"), store.problem, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.load() } } else Spinner(32.dp)
    } }
    else BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val across: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        val clips = @Composable { modifier: Modifier, head: (@Composable () -> Unit)? -> Refreshable({ store.load(false) }, modifier) { LazyVerticalGrid(GridCells.Adaptive(156.dp), Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, low + 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (head != null) item(key = "form", span = across) { head() }
            item(key = "head", span = across) { PartHead(tr("Мои ролики", "My clips", "Менің роликтерім")) { if (store.clips.count { it.done } > 1) Tag(if (joining == null) tr("Склеить", "Join", "Біріктіру") else tr("Отмена", "Cancel", "Бас тарту"), LocalPalette.current.accentText, Modifier.clickable(role = Role.Button) { joining = if (joining == null) emptyList() else null }) } }
            if (store.clips.isEmpty()) item(key = "none", span = across) { Hint(tr("Здесь появятся ваши ролики", "Your clips will appear here", "Роликтеріңіз осында шығады"), tr("Готовый ролик хранится в Studio, его можно продолжить, изменить и сохранить в галерею.", "A finished clip stays in Studio; it can be continued, changed and saved to the gallery.", "Дайын ролик Studio ішінде сақталады, оны жалғастыруға, өзгертуге және галереяға сақтауға болады.")) }
            items(store.clips, key = { it.id }) { clip -> val at = joining?.indexOf(clip.id) ?: -1
                ClipCard(clip, joining != null, at) { if (joining != null) { if (clip.done) joining = if (at >= 0) joining!! - clip.id else (joining!! + clip.id).take(12) } else open = clip.id } }
        } } }
        if (wide) Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(420.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = low + 16.dp)) { Form(store) { sheet = it } }
            clips(Modifier.weight(1f).fillMaxHeight(), null)
        } else clips(Modifier.fillMaxSize()) { Form(store) { sheet = it } }
        joining?.let { ids -> if (ids.size > 1) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = low + 8.dp)) { IconButton(Lucide.Link, tr("Склеить: ", "Join: ", "Біріктіру: ") + ids.size, Modifier.widthIn(min = 220.dp), busy = store.busy == "join") { store.join(ids) { joining = null } } } }
    }
    when (sheet) {
        "models" -> ModelList(store) { sheet = "" }
        "more" -> MoreSheet(store) { sheet = "" }
        "" -> { }
        else -> Director(store, sheet) { sheet = "" }
    }
    store.clips.firstOrNull { it.id == open }?.let { clip -> ClipSheet(store, clip, { open = null }) { playing = clip } }
    playing?.let { clip -> VideoScreen(clip.file, { scope.launch { save(context, wire, clip.file) } }) { playing = null } }
}

// ---------- the request ----------

@Composable
private fun Form(store: StudioStore, onSheet: (String) -> Unit) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val context = LocalContext.current
    val model = store.model ?: return
    val can = model.can
    fun photo(then: (String) -> Unit) = host.pickPhotos { uris -> uris.firstOrNull()?.let { uri -> store.scope.launch { val text = framePicture(context, uri); if (text == null) context.toast(tr("Нужна картинка", "A picture is needed", "Сурет керек")) else then(text) } } }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        if (store.source == null) SlidingTabs(listOf("one" to tr("Ролик", "Clip", "Ролик"), "board" to tr("Раскадровка", "Storyboard", "Раскадровка")), if (store.board) "board" else "one", Modifier.fillMaxWidth()) { store.board = it == "board" }
        store.source?.let { (mode, clip) -> Row(Modifier.fillMaxWidth().plate(p, p.accent, 22.dp).padding(start = 12.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Cover(clip, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)))
            Column(Modifier.weight(1f)) { Text(if (mode == "edit") tr("Меняю ролик", "Changing the clip", "Роликті өзгерту") else tr("Продлеваю ролик", "Extending the clip", "Роликті ұзарту"), fontWeight = FontWeight.SemiBold); Text(clip.prompt, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            RoundButton(Icons.Close, tr("Отменить", "Cancel", "Бас тарту"), { store.source = null })
        } }
        if (store.board) {
            if (store.scenes.none { it.isNotBlank() }) Column(Modifier.fillMaxWidth().plate(p, p.accent, 24.dp).padding(16.dp, 14.dp), Arrangement.spacedBy(10.dp)) {
                Text(tr("Есть готовая история?", "Have a story already?", "Дайын оқиға бар ма?"), fontWeight = FontWeight.SemiBold)
                val hint = tr("Расскажите её целиком, ИИ разложит на сцены", "Tell it whole, the AI will split it into scenes", "Толық айтыңыз, ЖИ көріністерге бөледі")
                BasicTextField(store.story, { store.story = it.take(2_000) }, Modifier.fillMaxWidth().heightIn(min = 70.dp).semantics { contentDescription = hint }, textStyle = TextStyle(color = p.fg, fontSize = 16.sp, lineHeight = 23.sp), cursorBrush = SolidColor(p.accent), maxLines = 10,
                    decorationBox = { inner -> Box { if (store.story.isEmpty()) Text(hint, color = p.faint, fontSize = 16.sp, lineHeight = 23.sp); inner() } })
                IconButton(Lucide.Wand, tr("Разложить на сцены", "Split into scenes", "Көріністерге бөлу"), Modifier.fillMaxWidth(), quiet = true, enabled = store.story.trim().length >= 10, busy = store.busy == "split") { store.split() }
            }
            store.scenes.forEachIndexed { at, text -> Scene(tr("Сцена ", "Scene ", "Сахна ") + "${at + 1}", text, { store.scenes[at] = it }, tr("Что происходит в этой сцене", "What happens in this scene", "Бұл сахнада не болады"), 88.dp, store.busy == "improve", { store.improve(at) }, if (store.scenes.size > 2) ({ store.scenes.removeAt(at) }) else null) }
            if (store.scenes.size < 8) IconButton(Icons.Plus, tr("Добавить сцену", "Add a scene", "Сахна қосу"), Modifier.fillMaxWidth(), quiet = true) { store.scenes.add("") }
            if (can.first) Tick(tr("Связать сцены: каждая начинается с последнего кадра прошлой", "Link the scenes: each begins with the last frame of the one before", "Сахналарды байланыстыру: әрқайсысы алдыңғысының соңғы кадрынан басталады"), store.linked) { store.linked = it }
        } else Scene(null, store.prompt, { store.prompt = it }, when (store.source?.first) { "edit" -> tr("Что изменить: «сделай ночь», «убери людей»", "What to change: \"make it night\", \"remove the people\"", "Нені өзгерту: «түн қыл», «адамдарды алып таста»"); "extend" -> tr("Что будет дальше", "What happens next", "Әрі қарай не болады"); else -> tr("Кто в кадре, что делает, где, какой свет", "Who is in the frame, what they do, where, what light", "Кадрда кім, не істейді, қайда, қандай жарық") }, 116.dp, store.busy == "improve", { store.improve() }, null)

        if (store.source == null && store.prompt.isEmpty() && !store.board) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (idea in store.ideas) Chip(idea.name, false, Icons.Spark) { store.take(idea) } }

        if (store.source == null && (can.first || can.last || can.refs > 0)) Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(14.dp), Arrangement.spacedBy(12.dp)) {
            Text(if (can.needsImage) tr("Кадры: этой модели нужна картинка", "Frames: this model needs a picture", "Кадрлар: бұл модельге сурет керек") else tr("Кадры и образцы", "Frames and samples", "Кадрлар мен үлгілер"), fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                if (can.first) { val from = store.after; if (from != null) Slot(tr("Продолжение", "Continues", "Жалғасы"), { Cover(from, Modifier.fillMaxSize()) }, { store.after = null }) { } else Slot(tr("Первый кадр", "First frame", "Бірінші кадр"), store.first.picture(), { store.first = "" }) { photo { store.first = it } } }
                if (can.last && !store.board) Slot(tr("Последний", "Last frame", "Соңғы кадр"), store.last.picture(), { store.last = "" }) { photo { store.last = it } }
                store.samples.forEachIndexed { at, sample -> Slot(tr("Образец ", "Sample ", "Үлгі ") + "${at + 1}", sample.picture(), { store.samples.removeAt(at) }) { } }
                if (store.samples.size < can.refs) Slot(tr("Образец", "Sample", "Үлгі"), null, { }) { photo { store.samples.add(it) } }
            }
            if (can.refs > 0) Text(tr("Образец: лицо, вещь или место, которые должны остаться теми же.", "A sample is a face, a thing or a place that must stay the same.", "Үлгі: өзгермеуі керек бет, зат не орын."), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }

        if (store.source?.first != "edit") Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(14.dp), Arrangement.spacedBy(10.dp)) {
            Text(tr("Режиссёр", "Director", "Режиссёр"), fontWeight = FontWeight.SemiBold)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (group in store.groups) { val on = store.tricks.filter { it.group == group.id && it.id in store.picked }; Chip(if (on.isEmpty()) group.name else on.joinToString(", ") { it.name }, on.isNotEmpty()) { onSheet(group.id) } }
            }
        }

        Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(6.dp)) {
            PlateRow(Lucide.Clapper, model.name, listOfNotNull(tr("до ", "up to ", "ең көбі ") + "${can.seconds.maxOrNull() ?: 0} " + tr("с", "s", "с"), can.sharp.lastOrNull(), if (can.audio) tr("со звуком", "with sound", "дыбыспен") else null, tr("${model.daily} в сутки", "${model.daily} a day", "тәулігіне ${model.daily}")).joinToString(", ")) { onSheet("models") }
            if (store.source?.first != "edit") Column(Modifier.padding(horizontal = 8.dp).padding(bottom = 8.dp), Arrangement.spacedBy(10.dp)) {
                Picks(can.seconds.let { all -> if (all.size > 12) all.filter { it % 5 == 0 || it == all.first() || it == all.last() || it == 8 || it == 4 } else all }.map { "$it" to "$it " + tr("с", "s", "с") }, "${store.seconds}") { store.seconds = it.toInt() }
                if (store.source == null && store.after == null) Picks(can.shapes.map { it to it }, store.shape, { Box(Modifier.size(shapeSize(it).first, shapeSize(it).second).border(1.5.dp, LocalPalette.current.muted, RoundedCornerShape(3.dp))) }) { store.shape = it }
                if (can.sharp.size > 1) Picks(can.sharp.map { it to if (it == "4k") "4K" else it }, store.sharp) { store.sharp = it }
                if (can.audio) Tick(tr("Со звуком", "With sound", "Дыбыспен"), store.audio) { store.audio = it }
            }
        }
        if (can.negative || can.seed) Text(tr("Ещё: чего не должно быть, номер варианта", "More: what must not be there, the seed", "Тағы: не болмауы керек, нұсқа нөмірі"), Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onSheet("more") }.padding(horizontal = 8.dp, vertical = 12.dp), color = p.accentText, fontSize = 14.sp, lineHeight = 20.sp)
        val many = if (store.board) store.scenes.count { it.trim().length >= 3 } else 1
        IconButton(Icons.Spark, when { store.busy == "send" -> tr("Отправляю…", "Sending…", "Жіберілуде…"); store.source?.first == "edit" -> tr("Изменить ролик", "Change the clip", "Роликті өзгерту"); store.source != null -> tr("Продлить ролик", "Extend the clip", "Роликті ұзарту"); store.board -> tr("Снять сцены: ", "Make the scenes: ", "Сахналарды түсіру: ") + many; else -> tr("Создать ролик", "Make the clip", "Ролик жасау") }, Modifier.fillMaxWidth(), enabled = store.ready && (!model.premium || store.premium), busy = store.busy == "send") { store.send { } }
        if (model.premium && !store.premium) Text(tr("Эта модель доступна с Premium.", "This model comes with Premium.", "Бұл модель Premium-мен қолжетімді."), color = p.muted, fontSize = 14.sp)
    }
}
private fun shapeSize(shape: String): Pair<Dp, Dp> { val ratio = shapeOf(shape); return if (ratio >= 1) 18.dp to (18 / ratio).coerceAtLeast(7f).dp else (18 * ratio).coerceAtLeast(7f).dp to 18.dp }
@Composable
private fun String.picture(): (@Composable () -> Unit)? {
    val address = this
    if (address.isEmpty()) return null
    val loader = LocalPictures.current
    return { if (loader != null) AsyncImage(remember(address) { decodeData(address) }, null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}
@Composable
private fun Slot(name: String, picture: (@Composable () -> Unit)?, onClear: () -> Unit, onPick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.width(92.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(92.dp).clip(RoundedCornerShape(20.dp)).background(p.soft).border(1.dp, p.line, RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClickLabel = name, onClick = onPick), Alignment.Center) {
            if (picture == null) Glyph(Icons.Plus, 24.dp, p.accentText) else { picture(); Box(Modifier.align(Alignment.TopEnd).size(38.dp).clickable(role = Role.Button, onClick = onClear).semantics { contentDescription = tr("Убрать: ", "Remove: ", "Алып тастау: ") + name }, Alignment.Center) { Box(Modifier.size(24.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)), Alignment.Center) { Glyph(Icons.Close, 13.dp, Color.White) } } }
        }
        Text(name, color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun Scene(title: String?, text: String, onChange: (String) -> Unit, hint: String, tall: Dp, thinking: Boolean, onImprove: () -> Unit, onRemove: (() -> Unit)?) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(start = 16.dp, end = 6.dp, top = if (title == null) 14.dp else 4.dp, bottom = 4.dp)) {
        if (title != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), color = p.muted, fontSize = 14.sp); if (onRemove != null) RoundButton(Icons.Close, tr("Убрать сцену", "Remove the scene", "Сахнаны алып тастау"), onRemove) else Spacer(Modifier.height(36.dp)) }
        BasicTextField(text, { onChange(it.take(4_000)) }, Modifier.fillMaxWidth().padding(end = 10.dp).heightIn(min = tall).semantics { contentDescription = title ?: hint }, textStyle = TextStyle(color = p.fg, fontSize = 16.sp, lineHeight = 23.sp), cursorBrush = SolidColor(p.accent), maxLines = 12,
            decorationBox = { inner -> Box { if (text.isEmpty()) Text(hint, color = p.faint, fontSize = 16.sp, lineHeight = 23.sp); inner() } })
        Row(Modifier.fillMaxWidth(), Arrangement.End, Alignment.CenterVertically) {
            if (thinking) Box(Modifier.size(48.dp), Alignment.Center) { Spinner(22.dp) }
            else Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(text.trim().length >= 3, role = Role.Button, onClick = onImprove).padding(horizontal = 12.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { val ink = if (text.trim().length >= 3) p.accentText else p.faint; Glyph(Lucide.Wand, 17.dp, ink); Text(tr("Описать подробнее", "Describe in detail", "Толығырақ сипаттау"), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
    }
}
@Composable
internal fun Chip(text: String, on: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.heightIn(min = 44.dp).clip(CircleShape).background(if (on) p.accent.copy(alpha = .22f) else p.soft).border(1.dp, if (on) p.accent.copy(alpha = .5f) else p.hair, CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, 15.dp, p.accentText)
        Text(text, Modifier.widthIn(max = 240.dp), color = if (on) p.fg else p.muted, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun Picks(all: List<Pair<String, String>>, now: String, icon: (@Composable (String) -> Unit)? = null, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for ((id, name) in all) { val on = id == now
        Row(Modifier.height(44.dp).clip(RoundedCornerShape(14.dp)).background(if (on) p.accent else p.soft).clickable(role = Role.RadioButton) { onPick(id) }.semantics { selected = on }.padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { if (icon != null) icon(id); Text(name, color = if (on) p.accentFg else p.fg, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium) }
    } }
}
@Composable
internal fun Tick(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Checkbox) { onChange(!on) }.semantics(true) { selected = on }.padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).clip(RoundedCornerShape(9.dp)).background(if (on) p.accent else p.soft).border(1.dp, if (on) p.accent else p.line, RoundedCornerShape(9.dp)), Alignment.Center) { if (on) Glyph(Icons.Check, 16.dp, p.accentFg) }
        Text(text, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun ModelList(store: StudioStore, onClose: () -> Unit) = Sheet(tr("Модель видео", "Video model", "Бейне моделі"), onClose) {
    val p = LocalPalette.current
    for (model in store.models.orEmpty()) { val can = model.can; val on = model.id == store.model?.id
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(20.dp)).background(if (on) p.tint else p.soft).clickable(role = Role.RadioButton) { store.choose(model); onClose() }.semantics { selected = on }.padding(14.dp), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(model.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold); if (model.premium) Tag("Premium", p.accentText); if (on) Glyph(Icons.Check, 19.dp, p.accentText, Modifier.padding(start = 8.dp)) }
            Text(listOfNotNull("${can.seconds.minOrNull() ?: 0}–${can.seconds.maxOrNull() ?: 0} " + tr("с", "s", "с"), can.sharp.joinToString("/"), if (can.first) tr("первый кадр", "first frame", "бірінші кадр") else null, if (can.last) tr("последний кадр", "last frame", "соңғы кадр") else null, if (can.refs > 0) tr("образцы: ", "samples: ", "үлгілер: ") + can.refs else null, if (can.audio) tr("звук", "sound", "дыбыс") else null, if (can.edit) tr("правка", "editing", "өңдеу") else null, if (can.extend) tr("продление", "extension", "ұзарту") else null, tr("${model.daily} в сутки", "${model.daily} a day", "тәулігіне ${model.daily}")).joinToString(", "), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}
@Composable
private fun Director(store: StudioStore, first: String, onClose: () -> Unit) = Sheet(tr("Режиссёр", "Director", "Режиссёр"), onClose, scroll = false) {
    val p = LocalPalette.current
    var group by remember { mutableStateOf(first) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), Arrangement.spacedBy(6.dp)) { for (one in store.groups) Chip(one.name, one.id == group) { group = one.id } }
    LazyVerticalGrid(GridCells.Adaptive(140.dp), Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 460.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(store.tricks.filter { it.group == group }, key = { it.id }) { trick -> val on = trick.id in store.picked
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).background(if (on) p.accent.copy(alpha = .22f) else p.soft).border(1.dp, if (on) p.accent else Color.Transparent, RoundedCornerShape(18.dp)).clickable(role = Role.Checkbox) { store.turn(trick) }.semantics { selected = on }.padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Text(trick.name, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); if (on) Glyph(Icons.Check, 16.dp, p.accentText) }
        }
    }
    MainButton(if (store.picked.isEmpty()) tr("Готово", "Done", "Дайын") else tr("Готово, выбрано: ", "Done, chosen: ", "Дайын, таңдалды: ") + store.picked.size, Modifier.padding(top = 12.dp).fillMaxWidth(), onClick = onClose)
}
@Composable
private fun MoreSheet(store: StudioStore, onClose: () -> Unit) = Sheet(tr("Точные настройки", "Fine settings", "Нақты баптаулар"), onClose) {
    val can = store.model?.can ?: return@Sheet
    if (can.negative) Line(tr("Чего не должно быть", "What must not be there", "Не болмауы керек"), store.negative, tr("текст, лишние люди", "text, extra people", "мәтін, артық адамдар")) { store.negative = it.take(500) }
    if (can.seed) { Line(tr("Номер варианта", "Seed", "Нұсқа нөмірі"), store.seed, tr("Пусто: каждый раз новый", "Empty: a new one each time", "Бос: әр жолы жаңа"), kind = KeyboardType.Number) { store.seed = it.filter(Char::isDigit).take(9) }; Text(tr("С тем же номером и теми же словами получится похожий ролик.", "The same number and words give a similar clip.", "Сол нөмір және сол сөздер ұқсас ролик береді."), Modifier.padding(horizontal = 12.dp), color = LocalPalette.current.muted, fontSize = 14.sp, lineHeight = 19.sp) }
    MainButton(tr("Готово", "Done", "Дайын"), Modifier.padding(top = 14.dp).fillMaxWidth(), onClick = onClose)
}

// ---------- the clips ----------

@Composable
private fun Cover(clip: Clip, modifier: Modifier) {
    val p = LocalPalette.current
    val loader = LocalPictures.current
    Box(modifier.background(p.soft), Alignment.Center) { if (clip.done && loader != null) AsyncImage(LocalWire.current.picture(clip.cover), null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Glyph(Lucide.Clapper, 24.dp, p.faint) }
}
private fun stateWord(clip: Clip) = when { clip.waits -> tr("Ждёт прошлую сцену", "Waits for the scene before", "Алдыңғы сахнаны күтуде"); clip.state == "queued" -> tr("В очереди", "In the queue", "Кезекте"); clip.state == "running" -> tr("Снимаю…", "Making…", "Түсірілуде…"); clip.state == "failed" -> tr("Не получилось", "It did not work", "Болмады"); else -> "" }
@Composable
private fun ClipCard(clip: Clip, choosing: Boolean, at: Int, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().plate(p, round = 22.dp).clickable(role = Role.Button, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), Alignment.Center) {
            Cover(clip, Modifier.fillMaxSize())
            if (clip.going) Column(Modifier.fillMaxSize().background(p.elev), Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Spinner(36.dp); Text(stateWord(clip), Modifier.padding(horizontal = 10.dp), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center) }
            if (clip.state == "failed") Column(Modifier.fillMaxSize().background(p.elev), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Glyph(Lucide.Info, 26.dp, p.danger); Text(clip.error.ifEmpty { stateWord(clip) }, Modifier.padding(horizontal = 12.dp), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            if (clip.done && !choosing) Box(Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Glyph(Icons.Play, 22.dp, Color.White) }
            if (clip.done) Text("${clip.seconds} " + tr("с", "s", "с"), Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 8.dp, vertical = 2.dp), color = Color.White, fontSize = 12.sp, lineHeight = 16.sp)
            if (clip.star) Box(Modifier.align(Alignment.TopStart).padding(8.dp).size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Glyph(Icons.Heart, 14.dp, Color.White) }
            if (choosing && clip.done) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp).clip(CircleShape).background(if (at >= 0) p.accent else Color.Black.copy(alpha = .5f)).border(1.5.dp, Color.White, CircleShape), Alignment.Center) { if (at >= 0) Text("${at + 1}", color = p.accentFg, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        }
        Text(clip.prompt.ifEmpty { tr("Склейка", "Joined", "Біріктірілген") }, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun ClipSheet(store: StudioStore, clip: Clip, onClose: () -> Unit, onPlay: () -> Unit) = Sheet(null, onClose) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val scope = rememberCoroutineScope()
    var sure by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val model = store.models?.firstOrNull { it.id == clip.model }
    if (clip.done) Box(Modifier.fillMaxWidth(), Alignment.Center) { Box(Modifier.heightIn(max = 340.dp).aspectRatio(clip.ratio, clip.ratio < 1f).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClickLabel = tr("Смотреть", "Play", "Көру"), onClick = onPlay), Alignment.Center) { Cover(clip, Modifier.fillMaxSize()); Box(Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Glyph(Icons.Play, 30.dp, Color.White) } } }
    Text(clip.prompt.ifEmpty { tr("Склейка роликов", "Joined clips", "Біріктірілген роликтер") }, Modifier.padding(top = 14.dp), fontSize = 16.sp, lineHeight = 23.sp, maxLines = 8, overflow = TextOverflow.Ellipsis)
    Text(listOfNotNull(model?.name ?: clip.model, "${clip.seconds} " + tr("с", "s", "с"), clip.shape, clip.sharp, listTime(clip.at)).joinToString(", "), Modifier.padding(top = 4.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    if (clip.state != "done") Text(clip.error.ifEmpty { stateWord(clip) }, Modifier.padding(top = 10.dp), color = if (clip.state == "failed") p.danger else p.accentText)
    if (clip.presets.isNotEmpty()) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (id in clip.presets) store.tricks.firstOrNull { it.id == id }?.let { Tag(it.name, p.accentText) } }
    Spacer(Modifier.height(10.dp))
    if (clip.done) {
        ActionRow(Icons.Save, tr("Сохранить в галерею", "Save to the gallery", "Галереяға сақтау")) { scope.launch { save(context, wire, clip.file) } }
        ActionRow(Icons.Share, if (loading) tr("Готовлю файл…", "Preparing the file…", "Файл дайындалуда…") else tr("Поделиться видео", "Share the video", "Бейнемен бөлісу")) { if (!loading) { loading = true; scope.launch { try { ChatFiles.hand(context, ChatFiles.get(context, wire, clip.file), clip.file, true) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { loading = false } } } }
        ActionRow(Lucide.SkipNext, tr("Продолжить с последнего кадра", "Go on from the last frame", "Соңғы кадрдан жалғастыру"), note = tr("Новый ролик начнётся там, где кончился этот", "A new clip begins where this one ended", "Жаңа ролик осы аяқталған жерден басталады")) { store.goOn(clip); onClose() }
        if (model?.can?.extend == true && clip.mode != "join") ActionRow(Icons.Forward, tr("Продлить этот ролик", "Extend this clip", "Осы роликті ұзарту")) { store.change("extend", clip); onClose() }
        if (model?.can?.edit == true && clip.mode != "join") ActionRow(Icons.Edit, tr("Изменить словами", "Change with words", "Сөзбен өзгерту")) { store.change("edit", clip); onClose() }
        ActionRow(if (clip.star) Icons.Heart else Icons.HeartLine, if (clip.star) tr("Убрать из избранного", "Remove from favourites", "Таңдаулыдан алып тастау") else tr("В избранное", "Add to favourites", "Таңдаулыға")) { store.star(clip) }
    }
    if (clip.mode != "join") ActionRow(Icons.Again, tr("Повторить с правками", "Repeat with changes", "Өзгертіп қайталау")) { store.repeat(clip); onClose() }
    if (!clip.going) ActionRow(Icons.Trash, if (sure) tr("Точно? Нажмите ещё раз", "Sure? Tap again", "Шынымен бе? Тағы басыңыз") else tr("Удалить", "Delete", "Өшіру"), true) { if (sure) { store.remove(clip); onClose() } else sure = true }
}
