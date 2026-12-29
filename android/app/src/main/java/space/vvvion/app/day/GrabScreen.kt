package space.vvvion.app

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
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
import org.json.JSONObject

internal data class GrabChoice(val id: String, val kind: String, val label: String, val hint: String, val bytes: Long)
internal data class GrabFound(val id: String, val site: String, val title: String, val author: String, val seconds: Int, val cover: String, val count: Int, val choices: List<GrabChoice>)
internal data class GrabFile(val name: String, val bytes: Long, val mime: String, val kind: String, val url: String)
internal data class GrabTask(val id: String, val state: String, val pct: Int, val loaded: Long, val total: Long, val speed: Long, val title: String, val error: String, val files: List<GrabFile>) { val live get() = state == "wait" || state == "load" || state == "join" }
internal fun readFound(row: JSONObject) = GrabFound(row.optString("look"), row.optString("siteName"), row.optString("title"), row.optString("author"), row.optInt("seconds"), row.optString("cover"), row.optInt("count", 1),
    row.optJSONArray("options").each { GrabChoice(it.optString("id"), it.optString("kind"), it.optString("label"), it.optString("hint"), it.optLong("bytes")) })
internal fun readGrab(row: JSONObject) = GrabTask(row.optString("task"), row.optString("state"), row.optInt("pct"), row.optLong("loaded"), row.optLong("total"), row.optLong("speed"), row.optString("title"), row.optString("error"),
    row.optJSONArray("files").each { one -> one.text("url")?.takeIf { it.startsWith("/api/grab?") }?.let { GrabFile(one.optString("name"), one.optLong("bytes"), one.optString("mime"), one.optString("kind"), it) } })
/** The first address in what a person shared: apps put words around it. */
internal fun linkIn(text: String): String? = Regex("https?://[^\\s<>\"']+").find(text)?.value?.trimEnd('.', ',', ')', '!', '?')

/** Downloading by a link: the server finds and takes the file, the phone saves it. */
internal class GrabStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("grab", Context.MODE_PRIVATE)
    var link by mutableStateOf("")
    var looking by mutableStateOf(false); private set
    var found by mutableStateOf<GrabFound?>(null); private set
    var task by mutableStateOf<GrabTask?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    var missing by mutableStateOf(false); private set
    private var asking: Job? = null
    private var watching: Job? = null

    fun find(text: String = link) {
        val address = linkIn(text) ?: text.trim()
        link = address
        if (address.isEmpty()) return
        asking?.cancel(); problem = null; found = null; looking = true
        if (task?.live != true) drop()
        asking = scope.launch {
            try { found = readFound(wire.post("/grab", body("action" to "look", "url" to address))) }
            catch (error: WireError) { if (error.status == 404) missing = true else problem = error.message }
            looking = false
        }
    }
    fun take(choice: GrabChoice) {
        val from = found ?: return
        if (task?.live == true) return
        problem = null
        scope.launch { try { val next = readGrab(wire.post("/grab", body("action" to "take", "look" to from.id, "option" to choice.id))); task = next; keep(next.id); watch() } catch (error: WireError) { problem = error.message } }
    }
    private fun keep(id: String) = prefs.edit().putString("task", id).apply()
    private fun drop() { watching?.cancel(); task = null; keep("") }
    /** The download goes on without the app: after a return its state is asked again. */
    fun wake() { val id = task?.id ?: prefs.getString("task", "").orEmpty(); if (id.isNotEmpty() && watching?.isActive != true && task?.state != "done") { if (task == null) task = GrabTask(id, "wait", 0, 0, 0, 0, "", "", emptyList()); watch() } }
    fun rest() { watching?.cancel() }
    private fun watch() {
        watching?.cancel()
        watching = scope.launch {
            var fails = 0
            while (true) {
                val id = task?.id ?: return@launch
                try {
                    val next = readGrab(wire.get("/grab?task=" + escape(id))); fails = 0
                    if (next.state == "error") { problem = next.error; drop(); return@launch }
                    task = next
                    if (next.state == "done") { Buzz.done(context); return@launch }
                } catch (error: WireError) { fails++; if (error.status == 410 || error.status == 404 || fails > 20) { if (error.status !in setOf(404, 410)) problem = error.message; drop(); return@launch } }
                delay(900L + fails * 700)
            }
        }
    }
    fun stop() { val id = task?.id; drop(); if (id != null) scope.launch { try { wire.post("/grab", body("action" to "stop", "task" to id)) } catch (_: WireError) { } } }
    fun clear() { asking?.cancel(); looking = false; link = ""; found = null; problem = null; if (task?.live != true) drop() }
    internal fun lay(next: GrabFound?, now: GrabTask?) { found = next; task = now; link = "https://rutube.ru/video/1" }
}
private val PLACES = listOf("YouTube", "Instagram", "TikTok", "ВКонтакте", "Telegram", "X", "Pinterest", "Rutube", "Одноклассники", "Дзен", "Facebook", "Threads", "Reddit", "Bluesky", "Twitch", "Kick", "Vimeo", "Dailymotion", "SoundCloud", "Bandcamp", "Tumblr", "Snapchat", "Likee", "Coub", "Yappy", "LinkedIn", "Bilibili", "Imgur", "9GAG", "Flickr", "Streamable", "Rumble", "TED")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GrabScreen(store: GrabStore, low: Dp) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val shown = LocalShown.current
    val pictures = LocalPictures.current
    DisposableEffect(shown) { if (shown) store.wake(); onDispose { store.rest() } }
    fun paste() { val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty(); if (clip.isBlank()) context.toast(tr("В буфере обмена пусто", "The clipboard is empty", "Алмасу буфері бос")) else store.find(clip) }
    Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = low + 16.dp), Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().plate(p, p.accent, 30.dp).padding(14.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(20.dp)).background(p.well).border(1.dp, p.line, RoundedCornerShape(20.dp)).padding(start = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Glyph(Lucide.Link, 18.dp, p.muted)
                Field(store.link, { store.link = it.take(4_000) }, tr("Ссылка на пост или видео", "Link to a post or a video", "Пост не бейне сілтемесі"), Modifier.weight(1f), capital = false)
                if (store.link.isNotEmpty()) RoundButton(Icons.Close, tr("Очистить", "Clear", "Тазалау"), store::clear)
            }
            if (store.link.isBlank()) IconButton(Icons.Copy, tr("Вставить ссылку", "Paste the link", "Сілтемені қою"), Modifier.fillMaxWidth(), onClick = ::paste)
            else IconButton(Lucide.Find, tr("Найти", "Find", "Табу"), Modifier.fillMaxWidth(), busy = store.looking) { store.find() }
            if (store.looking) Text(tr("Открываю запись. Это занимает до полуминуты.", "Opening the post. It takes up to half a minute.", "Жазбаны ашып жатырмын. Жарты минутқа дейін."), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        }
        store.problem?.let { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.danger.copy(alpha = .1f)).border(1.dp, p.danger.copy(alpha = .3f), RoundedCornerShape(22.dp)).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }) { Text(it, fontSize = 15.sp, lineHeight = 21.sp) } }
        if (store.missing) Hint(tr("Нужно обновить сервер", "The server needs an update", "Серверді жаңарту керек"), null)
        store.task?.takeIf { it.live }?.let { Progress(it, store::stop) }
        store.task?.takeIf { it.state == "done" }?.let { done -> for (file in done.files) Ready(file, done.id); Text(tr("Файл ждёт на сервере 20 минут, потом удаляется.", "The file waits on the server for 20 minutes and is then deleted.", "Файл серверде 20 минут күтеді, кейін жойылады."), Modifier.padding(horizontal = 6.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
        store.found?.let { one ->
            Column(Modifier.fillMaxWidth().plate(p, round = 28.dp)) {
                if (one.cover.startsWith("/api/grab?") && pictures != null) AsyncImage(SITE + one.cover, null, pictures, Modifier.fillMaxWidth().heightIn(max = 300.dp).background(p.soft), contentScale = ContentScale.FillWidth)
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(6.dp)) {
                    Text(one.title, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(listOf(one.site, one.author, if (one.seconds > 0) long(one.seconds) else "", if (one.count > 1) tr("файлов: ", "files: ", "файл: ") + one.count else "").filter { it.isNotEmpty() }.joinToString(", "), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                    for ((kind, icon, name) in listOf(Triple("video", Lucide.Clapper, tr("Видео", "Video", "Бейне")), Triple("audio", Lucide.Music, tr("Только звук", "Sound only", "Тек дыбыс")), Triple("photo", Lucide.Photo, tr("Фото", "Photos", "Фото")))) {
                        val rows = one.choices.filter { it.kind == kind }
                        if (rows.isEmpty()) continue
                        Row(Modifier.padding(top = 10.dp, bottom = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(icon, 17.dp, p.accentText); Text(name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
                        for (pair in rows.chunked(2)) Row(Modifier.padding(bottom = 2.dp), Arrangement.spacedBy(8.dp)) { for (choice in pair) {
                            val free = store.task?.live != true
                            Column(Modifier.weight(1f).heightIn(min = 60.dp).clip(RoundedCornerShape(18.dp)).background(p.soft).clickable(free, role = Role.Button) { store.take(choice) }.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.Center) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Text(choice.label, color = if (free) p.fg else p.faint, fontWeight = FontWeight.SemiBold, fontSize = 16.sp); if (kind == "video" && choice.hint.isNotEmpty()) Text(choice.hint, color = p.accentText, fontSize = 12.sp) }
                                Text(if (choice.bytes > 0) "≈ " + sizeText(choice.bytes) else choice.hint.ifEmpty { tr("размер узнаем", "size unknown", "көлемі белгісіз") }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
                            }
                        }; if (pair.size == 1) Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (store.found == null && store.task == null && !store.looking) {
            PartHead(tr("Откуда можно скачать", "Where from", "Қайдан жүктеуге болады"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (name in PLACES) Text(name, Modifier.clip(CircleShape).background(p.soft).padding(horizontal = 12.dp, vertical = 7.dp), color = p.muted, fontSize = 14.sp) }
            Text(tr("Видео, звук, фото и альбомы из открытых записей, файл до 700 МБ. Закрытые записи и то, что сеть показывает только после входа, не скачаются. Берите то, на что у вас есть право.", "Videos, sound, photos and albums from public posts, up to 700 MB a file. Private posts will not download. Take what you have the right to.", "Ашық жазбалардан бейне, дыбыс, фото, файл 700 МБ-қа дейін. Жабық жазбалар жүктелмейді. Құқығыңыз бар материалды ғана алыңыз."), Modifier.padding(4.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}
private fun long(seconds: Int) = if (seconds >= 3_600) "%d:%02d:%02d".format(seconds / 3_600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
private fun Progress(task: GrabTask, onStop: () -> Unit) {
    val p = LocalPalette.current
    val part by androidx.compose.animation.core.animateFloatAsState(task.pct / 100f, androidx.compose.animation.core.tween(700), label = "part")
    Column(Modifier.fillMaxWidth().plate(p, p.accent, 28.dp).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(when (task.state) { "wait" -> tr("Жду очереди", "Waiting in line", "Кезекте"); "join" -> tr("Собираю файл", "Putting the file together", "Файлды құрап жатырмын"); else -> tr("Скачиваю", "Downloading", "Жүктеп жатырмын") }, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Text("${task.pct}%", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"))
        }
        Bar(part, p.accent)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(listOf(if (task.loaded > 0) sizeText(task.loaded) + (if (task.total > task.loaded) tr(" из ", " of ", " / ") + sizeText(task.total) else "") else "", if (task.speed > 0) sizeText(task.speed) + tr("/с", "/s", "/с") else "").filter { it.isNotEmpty() }.joinToString(", "), Modifier.weight(1f), color = p.muted, fontSize = 14.sp)
            MainButton(tr("Остановить", "Stop", "Тоқтату"), quiet = true, onClick = onStop)
        }
    }
}
@Composable
private fun Ready(file: GrabFile, task: String) {
    val p = LocalPalette.current
    val host = LocalHost.current
    val wire = LocalWire.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pictures = LocalPictures.current
    var open by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val mine = remember(file) { ChatFile("grab" + (task + file.url).hashCode().toUInt(), file.name, file.mime, file.bytes, url = file.url + "&view=1") }
    fun save() { host.download(SITE + file.url, file.name, file.mime); context.toast(tr("Сохраняю в «Загрузки»", "Saving to Downloads", "«Жүктеулерге» сақтап жатырмын")) }
    Column(Modifier.fillMaxWidth().plate(p, p.ok, 28.dp).padding(14.dp), Arrangement.spacedBy(12.dp)) {
        if (file.kind == "photo" && pictures != null) AsyncImage(SITE + file.url + "&view=1", file.name, pictures, Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(20.dp)).background(p.soft).clickable(role = Role.Image) { open = true }, contentScale = ContentScale.FillWidth)
        Row(Modifier.fillMaxWidth().then(if (file.kind == "photo") Modifier else Modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { open = true }), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (file.kind != "photo") Mark(Icons.Play, p.ok, 52.dp)
            Column(Modifier.weight(1f)) { Text(file.name, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(sizeText(file.bytes), color = p.muted, fontSize = 13.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(Lucide.Fetch, tr("Сохранить", "Save", "Сақтау"), Modifier.weight(1f)) { save() }
            IconButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), Modifier.weight(1f), quiet = true, busy = sending) {
                // A big film is better sent from the gallery: it would lie in the phone twice.
                if (file.bytes > 90_000_000) { save(); return@IconButton }
                sending = true
                scope.launch { try { val local = ChatFiles.get(context, wire, mine); ChatFiles.hand(context, local, mine, true) } catch (error: java.io.IOException) { context.toast(error.message ?: tr("Не получилось", "It did not work", "Болмады")) } finally { sending = false } }
            }
        }
    }
    if (open) { if (file.kind == "photo") FullPicture(listOf(SITE + file.url + "&view=1"), 0, { save() }) { open = false } else VideoScreen(mine, ::save) { open = false } }
}
