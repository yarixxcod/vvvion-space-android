package space.vvvion.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal data class Story(val id: String, val author: Person, val video: Boolean, val at: Long, val seen: Boolean)
/** The stories of one person, the oldest first, as they were told. */
internal data class StoryPile(val author: Person, val mine: Boolean, val stories: List<Story>) {
    val fresh get() = stories.any { !it.seen }
    /** Where to start: at the first one that was not seen, or from the beginning. */
    val first get() = stories.indexOfFirst { !it.seen }.coerceAtLeast(0)
}

/** Own stories first, then people with something new, then the rest; inside, the latest author is the first. */
internal fun storyPiles(answer: JSONObject): List<StoryPile> {
    val me = answer.optString("viewerId")
    val all = answer.optJSONArray("stories").each { row -> Story(row.optString("id"), readPerson(row.optJSONObject("author") ?: JSONObject()), row.optString("kind") == "video", serverTime(row.optString("createdAt")), row.optBoolean("seen")) }
    return all.groupBy { it.author.id }.map { (id, rows) -> StoryPile(rows[0].author, id == me, rows.sortedBy { it.at }) }
        .sortedWith(compareByDescending<StoryPile> { it.mine }.thenByDescending { it.fresh }.thenByDescending { it.stories.last().at })
}

internal class StoryStore(val people: PeopleStore) {
    var piles by mutableStateOf<List<StoryPile>>(emptyList()); private set
    /** The server already has stories for this app. */
    var ready by mutableStateOf(false); private set
    var sending by mutableStateOf(false); private set
    private var askedAt = 0L
    val scope get() = people.scope
    val wire get() = people.wire

    suspend fun refresh(now: Boolean = false) {
        if (!now && System.currentTimeMillis() - askedAt < 25_000) return
        askedAt = System.currentTimeMillis()
        try { piles = storyPiles(wire.get("/circle/stories")); ready = true } catch (_: WireError) { /* the row stays as it was */ }
    }
    fun saw(story: Story) {
        if (story.seen) return
        piles = piles.map { pile -> if (pile.author.id != story.author.id) pile else pile.copy(stories = pile.stories.map { if (it.id == story.id) it.copy(seen = true) else it }) }
        scope.launch { try { act("story-view", story) } catch (_: WireError) { } }
    }
    suspend fun act(action: String, story: Story, text: String? = null) = wire.post("/circle/act", body("action" to action, "storyId" to story.id, "text" to text))
    /** A photo passes the editor first: cut, colour, a word on top. Closing the editor cancels the story. */
    fun choose(context: Context, host: ChatHost, uri: Uri) {
        if (sending) return
        scope.launch {
            val taken = ChatFiles.take(context, uri)
            if (taken == null) { context.toast(tr("Файл не читается", "The file cannot be read", "Файл оқылмайды")); return@launch }
            if (editable(taken.mime)) host.edit(taken.file, false) { ready -> taken.file.delete(); if (ready != null) publish(context, edited(taken, ready)) } else publish(context, taken)
        }
    }
    private fun publish(context: Context, taken: Picked) {
        if (sending) return
        sending = true
        scope.launch {
            var ready: Picked? = null
            try {
                ready = storyFile(context, taken)
                wire.sendFile("/circle/stories", ready.file, ready.mime)
                context.toast(tr("История опубликована на 24 часа", "The story is up for 24 hours", "Сторис 24 сағатқа жарияланды"))
                refresh(true)
            } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { ready?.file?.delete(); sending = false }
        }
    }
}

private const val STORY_BYTES = 50L * 1024 * 1024
/** A photo is drawn anew, so its place and other hidden notes stay on the phone. A video goes as it is. */
private suspend fun storyFile(context: Context, taken: Picked): Picked = withContext(Dispatchers.IO) {
    try {
        if (taken.mime.startsWith("video/")) {
            if (taken.mime != "video/mp4" && taken.mime != "video/webm") throw WireError(400, tr("Подойдёт видео MP4 или WebM", "The video must be MP4 or WebM", "MP4 не WebM бейнесі жарайды"))
            if (taken.size > STORY_BYTES) throw WireError(413, tr("Видео больше 50 МБ", "The video exceeds 50 MB", "Бейне 50 МБ-тан үлкен"))
            val reader = MediaMetadataRetriever()
            val length = try { reader.setDataSource(taken.file.path); reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0 } catch (_: RuntimeException) { 0 } finally { try { reader.release() } catch (_: Exception) { } }
            if (length > 121_000) throw WireError(400, tr("Видео длиннее 2 минут", "The video is longer than 2 minutes", "Бейне 2 минуттан ұзын"))
            return@withContext taken
        }
        redraw(context, taken, 1920)
    } catch (error: WireError) { taken.file.delete(); throw error }
}
/** A photo drawn anew: upright, no larger than [most], without its place and other hidden notes. */
internal suspend fun redraw(context: Context, taken: Picked, most: Int): Picked = withContext(Dispatchers.IO) {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(taken.file.path, size)
        if (size.outWidth <= 0) throw WireError(400, tr("Это фото не открывается", "This photo does not open", "Бұл фото ашылмайды"))
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= most) sample *= 2
        val raw = BitmapFactory.decodeFile(taken.file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: throw WireError(400, tr("Это фото не открывается", "This photo does not open", "Бұл фото ашылмайды"))
        val turn = try { androidx.exifinterface.media.ExifInterface(taken.file.path).rotationDegrees } catch (_: java.io.IOException) { 0 }
        val scale = minOf(1f, most.toFloat() / maxOf(raw.width, raw.height))
        val ready = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, android.graphics.Matrix().apply { postScale(scale, scale); postRotate(turn.toFloat()) }, true)
        val target = File(ChatFiles.folder(context, "out"), "${System.nanoTime()}-photo.jpg")
        target.outputStream().use { ready.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        taken.file.delete()
        Picked(target, taken.name.substringBeforeLast('.').take(70).ifEmpty { "photo" } + ".jpg", "image/jpeg")
}

/** The row above the chats, as people know it: a plus that only adds, then one's own story and the stories of others, each with its own ring. */
@Composable
internal fun StoriesRow(store: StoryStore, me: Person?) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val host = LocalHost.current
    var open by remember { mutableStateOf<String?>(null) }
    var person by remember { mutableStateOf<Person?>(null) }
    val shown = LocalShown.current
    LaunchedEffect(shown) { while (shown) { store.refresh(); delay(30_000) } }
    if (!store.ready || me == null) return
    LazyRow(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentPadding = PaddingValues(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "add") {
            val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val label = tr("Добавить историю", "Add a story", "Сторис қосу")
            Column(Modifier.width(78.dp).springy(touch).clip(RoundedCornerShape(18.dp)).clickable(touch, null, !store.sending, role = Role.Button) { host.pickPhotos { uris -> uris.firstOrNull()?.let { store.choose(context, host, it) } } }.semantics { contentDescription = label }.padding(vertical = 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(72.dp), Alignment.Center) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(p.tint).border(1.dp, p.edge, CircleShape), Alignment.Center) { if (store.sending) Spinner(34.dp) else Glyph(Icons.Plus, 27.dp, p.accentText) }
                }
                Text(if (store.sending) tr("Публикую", "Posting", "Жариялануда") else tr("Добавить", "Add", "Қосу"), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
            }
        }
        items(store.piles, key = { it.author.id }) { pile ->
            StoryFace(pile, if (pile.mine) tr("Вы", "You", "Сіз") else pile.author.name.substringBefore(' '), Modifier.animateItem(androidx.compose.animation.core.tween(220), Motion.firm(), androidx.compose.animation.core.tween(140)), { HoldMenu(if (pile.mine) tr("Ваши истории", "Your stories", "Сіздің сторис") else pile.author.name, listTime(pile.stories.last().at), { Face(pile.author.name, pile.author.image, 48.dp) }, deeds = listOfNotNull(
                Deed(Icons.Play, tr("Смотреть", "Watch", "Көру")) { open = pile.author.id },
                if (pile.mine) Deed(Icons.Plus, tr("Добавить ещё", "Add another", "Тағы қосу")) { host.pickPhotos { uris -> uris.firstOrNull()?.let { store.choose(context, host, it) } } } else Deed(Lucide.Person, tr("Профиль", "Profile", "Профиль")) { person = pile.author },
                if (!pile.mine && pile.fresh) Deed(Icons.Check, tr("Отметить просмотренными", "Mark as seen", "Көрілді деп белгілеу")) { pile.stories.forEach(store::saw) } else null,
                if (pile.mine) Deed(Icons.Trash, tr("Удалить последнюю", "Delete the last one", "Соңғысын өшіру"), true, tr("Точно? Нажмите ещё раз", "Sure? Tap again", "Шынымен бе? Тағы басыңыз")) { store.scope.launch { try { store.act("story-delete", pile.stories.last()); store.refresh(true) } catch (error: WireError) { context.toast(error.message.orEmpty()) } } } else null,
            )) }) { open = pile.author.id }
        }
    }
    val start = open?.let { id -> store.piles.indexOfFirst { it.author.id == id } } ?: -1
    if (start >= 0) StoryScreen(store, start) { open = null }
    person?.let { who -> PersonSheet(store.people, Author(who, FaceMarks.admin(who.id), FaceMarks.premium(who.id))) { person = null } }
}

/** A face in a ring cut into as many pieces as there are stories; the seen ones are pale. */
@Composable
private fun StoryFace(pile: StoryPile, title: String, modifier: Modifier, menu: () -> HoldMenu?, onClick: () -> Unit) {
    val p = LocalPalette.current
    val label = if (pile.mine) tr("Ваша история", "Your story", "Сіздің сторис") else tr("История", "Story", "Сторис") + ": " + pile.author.name
    val seen = pile.stories.map { it.seen }
    val fill = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { fill.animateTo(1f, androidx.compose.animation.core.tween(620, easing = Motion.ease)) }
    Column(modifier.width(78.dp).clip(RoundedCornerShape(18.dp)).holds(menu, onClick = onClick).semantics { contentDescription = label }.padding(vertical = 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp), Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val line = 2.6.dp.toPx()
                val box = androidx.compose.ui.geometry.Size(size.width - line, size.height - line)
                val from = androidx.compose.ui.geometry.Offset(line / 2, line / 2)
                val step = 360f / seen.size
                val gap = if (seen.size > 1) 9f else 0f
                val bright = Brush.linearGradient(listOf(p.accent, Color(0xFFE28BC4), Color(0xFFF3B57A)), androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, 0f))
                val pale = androidx.compose.ui.graphics.SolidColor(p.fg.copy(alpha = .22f))
                seen.forEachIndexed { index, old -> drawArc(if (old) pale else bright, -90f + index * step + gap / 2, (step - gap) * fill.value, false, from, box, style = androidx.compose.ui.graphics.drawscope.Stroke(line, cap = androidx.compose.ui.graphics.StrokeCap.Round)) }
            }
            Face(pile.author.name, pile.author.image, 60.dp, id = pile.author.id, ring = false)
        }
        Text(title, color = if (pile.fresh) p.fg else p.muted, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (pile.fresh) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private const val PHOTO_MS = 5_000L

@OptIn(UnstableApi::class)
@Composable
private fun StoryScreen(store: StoryStore, start: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    val voice = LocalVoice.current
    val shown = LocalShown.current
    // The row may change its order while someone is watching: the pile under the finger must not.
    val order = remember { store.piles }
    var at by remember { mutableIntStateOf(start) }
    var step by remember { mutableIntStateOf(order[start].first) }
    val pile = order[at]
    val gone = remember { mutableStateListOf<String>() }
    val rows = pile.stories
    val story = rows[step.coerceIn(0, rows.lastIndex)]
    var held by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var words by remember { mutableStateOf("") }
    var ready by remember(story.id) { mutableStateOf(false) }
    var failed by remember(story.id) { mutableStateOf(false) }
    var part by remember(story.id) { mutableFloatStateOf(0f) }
    var mute by remember { mutableStateOf(false) }
    var viewers by remember(story.id) { mutableStateOf<Pair<Int, List<Person>>?>(null) }
    var showViewers by remember { mutableStateOf(false) }
    var sure by remember(story.id) { mutableStateOf(false) }
    val stopped = held || writing || showViewers || sure || !shown
    fun move(by: Int) {
        var pileAt = at
        var next = step + by
        while (true) {
            if (next < 0) { if (pileAt == 0) { step = 0; part = 0f; return }; pileAt--; next = order[pileAt].stories.lastIndex }
            else if (next > order[pileAt].stories.lastIndex) { if (pileAt == order.lastIndex) { onClose(); return }; pileAt++; next = if (by > 0) order[pileAt].first else 0 }
            else if (order[pileAt].stories[next].id in gone) next += by
            else break
        }
        at = pileAt; step = next
    }
    val scope = rememberCoroutineScope()
    val pull = remember { androidx.compose.animation.core.Animatable(0f) }
    val rise = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { voice.stop(); rise.animateTo(1f, androidx.compose.animation.core.spring(.78f, 420f)) }
    LaunchedEffect(ready, story.id) { if (ready) store.saw(story) }
    LaunchedEffect(story.id) { if (pile.mine) try { val answer = store.act("story-views", story); viewers = answer.optInt("count") to answer.optJSONArray("recent").each(::readPerson) } catch (_: WireError) { } }
    if (!story.video) LaunchedEffect(story.id, ready, stopped) {
        if (!ready || stopped) return@LaunchedEffect
        var before = System.currentTimeMillis()
        while (part < 1f) { delay(32); val now = System.currentTimeMillis(); part += (now - before) / PHOTO_MS.toFloat(); before = now }
        move(1)
    }
    val address = wire.picture("/api/mobile/v1/circle/story?id=${story.id}")
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The story follows the finger down and either flies away or springs back, by how far and how fast it was pulled.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (rise.value * (1f - pull.value / 1_400f)).coerceIn(0f, 1f))).graphicsLayer {
            translationY = pull.value
            val small = (.86f + .14f * rise.value) * (1f - pull.value / 6_000f).coerceIn(.8f, 1f)
            scaleX = small; scaleY = small; alpha = rise.value.coerceIn(0f, 1f)
            clip = true; shape = RoundedCornerShape(if (pull.value > 0f || rise.value < 1f) 28.dp else 0.dp)
        }.background(Color.Black)) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture {
                val speed = androidx.compose.ui.input.pointer.util.VelocityTracker()
                val down = awaitFirstDown()
                val began = System.currentTimeMillis()
                held = true
                var last = down
                while (true) { val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; last = change; speed.addPosition(change.uptimeMillis, change.position); val low = change.position.y - down.position.y; if (low > 12.dp.toPx() && low > kotlin.math.abs(change.position.x - down.position.x)) scope.launch { pull.snapTo(low) }; if (!change.pressed) break }
                held = false
                val moved = last.position - down.position
                val fast = speed.calculateVelocity().y
                val far = 60.dp.toPx()
                when {
                    pull.value > 0f && (pull.value > far * 2.2f || fast > 1_100f && moved.y > far * .5f) -> scope.launch { pull.animateTo(size.height.toFloat(), Motion.firm(), fast); onClose() }
                    pull.value > 0f -> scope.launch { pull.animateTo(0f, Motion.firm(), fast) }
                    moved.x < -far -> move(1)
                    moved.x > far -> move(-1)
                    System.currentTimeMillis() - began < 260 -> move(if (down.position.x < size.width * .33f) -1 else 1)
                }
            } }, Alignment.Center) {
                if (story.video) StoryVideo(address, story.id, stopped, mute, { ready = true }, { part = it }, { failed = true }) { move(1) }
                else if (pictures != null) AsyncImage(address, null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, onSuccess = { ready = true }, onError = { failed = true })
                if (failed) Text(tr("История не открылась", "The story did not open", "Сторис ашылмады"), color = Color.White) else if (!ready) Spinner(42.dp, Color.White)
            }
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .6f), Color.Transparent))).safeDrawingPadding().padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { rows.forEachIndexed { index, _ -> Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = .3f))) { Box(Modifier.fillMaxWidth(if (index < step) 1f else if (index == step) part.coerceIn(0f, 1f) else 0f).fillMaxHeight().background(Color.White)) } } }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Face(pile.author.name, pile.author.image, 38.dp, id = pile.author.id)
                    Column(Modifier.weight(1f)) {
                        Text(if (pile.mine) tr("Ваша история", "Your story", "Сіздің сторис") else pile.author.name, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listTime(story.at), color = Color.White.copy(alpha = .75f), fontSize = 12.sp, lineHeight = 15.sp)
                    }
                    if (story.video) RoundButton(if (mute) Icons.Hide else Lucide.Waves, if (mute) tr("Включить звук", "Sound on", "Дыбысты қосу") else tr("Выключить звук", "Sound off", "Дыбысты өшіру"), { mute = !mute }, tint = Color.White)
                    RoundButton(Icons.Close, tr("Закрыть", "Close", "Жабу"), onClose, tint = Color.White)
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f)))).imePadding().navigationBarsPadding().padding(12.dp)) {
                if (pile.mine) Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.heightIn(min = 46.dp).clip(CircleShape).clickable(role = Role.Button) { showViewers = true }.padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(Icons.People, 20.dp, Color.White); Text(tr("Просмотров", "Views", "Қаралым") + ": ${viewers?.first ?: "…"}", color = Color.White, fontSize = 15.sp) }
                    Spacer(Modifier.weight(1f))
                    if (sure) { Text(tr("Удалить?", "Delete?", "Жою керек пе?"), color = Color.White, fontSize = 15.sp); RoundButton(Icons.Close, tr("Нет", "No", "Жоқ"), { sure = false }, tint = Color.White) }
                    RoundButton(if (sure) Icons.Check else Icons.Trash, tr("Удалить историю", "Delete the story", "Стористі жою"), {
                        if (!sure) sure = true else store.scope.launch { try { store.act("story-delete", story); gone += story.id; store.refresh(true); sure = false; move(1) } catch (error: WireError) { context.toast(error.message.orEmpty()) } }
                    }, tint = Color.White)
                } else Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = .16f)).border(1.dp, Color.White.copy(alpha = .28f), RoundedCornerShape(24.dp)).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    StoryField(words, { words = it.take(3900) }, { writing = it }, Modifier.weight(1f).padding(vertical = 12.dp))
                    if (words.isNotBlank()) RoundButton(Icons.Send, tr("Отправить", "Send", "Жіберу"), {
                        val text = words.trim()
                        words = ""
                        store.scope.launch { try { store.act("story-reply", story, text); context.toast(tr("Ответ отправлен в личный чат", "The reply went to your direct chat", "Жауап жеке чатқа жіберілді")) } catch (error: WireError) { if (words.isEmpty()) words = text; context.toast(error.message.orEmpty()) } }
                    }, tint = Color.White)
                }
            }
        }
        if (showViewers) Sheet(tr("Кто смотрел", "Who watched", "Кім көрді"), { showViewers = false }) {
            val seen = viewers
            if (seen == null) Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { Spinner() }
            else if (seen.second.isEmpty()) Hint(null, tr("Пока никто не посмотрел", "Nobody has watched yet", "Әзірге ешкім көрмеді"))
            else for (who in seen.second) Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Face(who.name, who.image, 40.dp, id = who.id); Text(who.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun StoryField(value: String, onChange: (String) -> Unit, onFocus: (Boolean) -> Unit, modifier: Modifier) {
    val hint = tr("Ответить в личный чат", "Reply in a direct chat", "Жеке чатта жауап беру")
    androidx.compose.foundation.text.BasicTextField(value, onChange, modifier.onFocusChanged { onFocus(it.isFocused) }.semantics { contentDescription = hint }, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Start),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White), maxLines = 4, decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = Color.White.copy(alpha = .7f), fontSize = 16.sp, lineHeight = 22.sp); inner() } })
}


/** The clip of one story. It plays while it loads. */
@OptIn(UnstableApi::class)
@Composable
private fun StoryVideo(address: String, key: String, stopped: Boolean, mute: Boolean, onReady: () -> Unit, onPart: (Float) -> Unit, onFail: () -> Unit, onEnd: () -> Unit) {
    val context = LocalContext.current
    val wire = LocalWire.current
    var ratio by remember(key) { mutableFloatStateOf(.5625f) }
    val done by rememberUpdatedState(onEnd)
    val player = remember(key) {
        val source = wire.client?.let { DefaultDataSource.Factory(context, OkHttpDataSource.Factory(it)) } ?: DefaultDataSource.Factory(context)
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(source)).setHandleAudioBecomingNoisy(true).build().apply {
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(size: VideoSize) { if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) onReady() else if (state == Player.STATE_ENDED) done() }
                override fun onPlayerError(error: PlaybackException) { onFail() }
            })
            setMediaItem(MediaItem.fromUri(Uri.parse(address)))
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, stopped) { if (stopped) player.pause() else player.play() }
    LaunchedEffect(player, mute) { player.volume = if (mute) 0f else 1f }
    LaunchedEffect(player) { while (true) { if (player.duration > 0) onPart(player.currentPosition.toFloat() / player.duration); delay(60) } }
    Screen(player, Modifier.aspectRatio(ratio.coerceIn(.3f, 4f)))
}
