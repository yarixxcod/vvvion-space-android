package space.vvvion.app

import android.os.PowerManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

private val NIGHT = Color(0xFF0E0D13)
private val INK = Color(0xFF15131C)
private val SNOW = Color.White

/** What the player screen needs from the place that holds it. [part] is 0 as the small bar and 1 as the whole screen. */
internal class MusicStage(val part: Animatable<Float, *>, val open: () -> Unit, val fold: () -> Unit, val drag: (Float) -> Unit, val drop: (Float) -> Unit, val openLink: (String) -> Unit, val place: (LayoutCoordinates) -> Unit) {
    /** The small bar on the screen, in pixels of the window. */
    var bar by mutableStateOf(Rect.Zero)
    var pads by mutableStateOf(PaddingValues(0.dp))
    var panel by mutableStateOf("cover")
    var adding by mutableStateOf<List<Song>?>(null)
    var artist by mutableStateOf<String?>(null)
}

private fun songClock(ms: Long): String { val all = ms / 1000; val m = all / 60; val s = (all % 60).toString().padStart(2, '0'); return if (m < 60) "$m:$s" else "${m / 60}:${(m % 60).toString().padStart(2, '0')}:$s" }
private fun noArtist() = tr("Неизвестный исполнитель", "Unknown artist", "Белгісіз орындаушы")

/** The time of the track, asked only by what shows it, so that the rest of the player is not drawn again. */
@Composable
private fun moment(store: MusicStore, every: Long): State<Long> = produceState(store.position(), store.playing, store.waiting, store.song?.id, every) { while (isActive) { value = store.position(); delay(if (store.playing) every else 400) } }

@Composable
internal fun Cover(store: MusicStore, song: Song, modifier: Modifier, radius: Dp, mark: Dp) {
    LaunchedEffect(song.url, song.art, song.spare) { store.describe(song) }
    val picture = store.face(song)?.cover
    val station = remember(song.url) { stationOf(song.url) }
    val shape = RoundedCornerShape(radius)
    if (picture != null) AsyncImage(picture, null, modifier.clip(shape), contentScale = ContentScale.Crop)
    else Box(modifier.clip(shape).background(if (station != null) Brush.linearGradient(listOf(Color(station.from), Color(station.to))) else SolidColor(Color(0xFF34313F))), Alignment.Center) {
        if (station != null) Text(station.mark, color = SNOW, fontSize = (mark.value * .8f).sp, fontWeight = FontWeight.Bold) else Glyph(Lucide.Music, mark, SNOW.copy(alpha = .72f))
    }
}

// ---------- the small bar ----------

@Composable
internal fun MiniPlayer(store: MusicStore, stage: MusicStage) {
    val p = LocalPalette.current
    val song = store.song ?: return
    val menu = rememberSongMenu(store)
    val shape = RoundedCornerShape(16.dp)
    val velocity = remember { VelocityTracker() }
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), Alignment.Center) { Row(Modifier.widthIn(max = 672.dp).fillMaxWidth().height(64.dp).onGloballyPositioned { stage.place(it) }.graphicsLayer { alpha = if (stage.part.value > 0f) 0f else 1f }
        .shadow(if (p.light) 6.dp else 9.dp, shape, clip = false).background(p.isle, shape).border(1.dp, p.isleLine, shape).clip(shape)
        .pointerInput(Unit) { detectDragGestures({ velocity.resetTracking() }, { stage.drop(velocity.calculateVelocity().y) }, { stage.drop(0f) }) { change, by -> change.consume(); velocity.addPosition(change.uptimeMillis, change.position); stage.drag(by.y) } }
        .holds({ menu(song, listOfNotNull(Deed(Lucide.Queue, tr("Открыть очередь", "Open the queue", "Кезекті ашу")) { stage.panel = "queue"; stage.open() }, Deed(Icons.Stop, tr("Закрыть плеер", "Close the player", "Ойнатқышты жабу")) { store.close() }), playing = true) }, sink = false) { stage.open() }
        .padding(start = 9.dp, end = 4.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        Cover(store, song, Modifier.size(46.dp), 12.dp, 18.dp)
        Column(Modifier.weight(1f).padding(start = 9.dp)) {
            Text(store.title(song), color = p.fg, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val by = store.artist(song)
            Text(if (MusicSync.elsewhere.isNotEmpty()) tr("Играет: ", "Playing on ", "Ойнап тұр: ") + MusicSync.elsewhere else if (store.trouble) tr("Не загрузился", "Did not load", "Жүктелмеді") else if (store.live) tr("Эфир", "Live", "Эфир") + " · " + by else by.ifEmpty { tr("Музыка", "Music", "Музыка") }, color = if (store.trouble) p.danger else p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            MiniLine(store, Modifier.padding(top = 5.dp))
        }
        val touch = remember { MutableInteractionSource() }
        Box(Modifier.padding(start = 6.dp).size(44.dp).springy(touch, .86f).clip(CircleShape).background(p.accent).clickable(touch, ripple(), role = Role.Button) { store.toggle() }.semantics { contentDescription = playName(store) }, Alignment.Center) {
            if (store.waiting) Spinner(20.dp, p.accentFg) else MorphGlyph(if (store.playing) Lucide.PauseFull else Lucide.PlayFull, 17.dp, p.accentFg)
        }
        RoundButton(Lucide.SkipNext, tr("Дальше", "Next", "Келесі"), { store.next() }, enabled = store.songs.size > 1, tint = if (store.songs.size > 1) p.muted else p.faint.copy(alpha = .4f))
        RoundButton(Icons.Close, tr("Закрыть плеер", "Close the player", "Ойнатқышты жабу"), { store.close() }, tint = p.muted)
    } }
}
@Composable
private fun MiniLine(store: MusicStore, modifier: Modifier) {
    val p = LocalPalette.current
    if (store.live) { Spacer(modifier.height(2.dp)); return }
    val at by moment(store, 250)
    Box(modifier.fillMaxWidth().height(2.dp).clip(CircleShape).drawBehind { drawRect(p.line); if (store.length > 0) drawRect(p.accent, size = Size(size.width * at / store.length, size.height)) })
}
private fun playName(store: MusicStore) = if (store.playing) tr("Пауза", "Pause", "Кідірту") else tr("Слушать", "Play", "Тыңдау")

// ---------- the whole screen ----------

/** Grows out of the small bar: its edge, its cover and its colours turn into the big ones and back, also under the finger. */
@Composable
internal fun FullPlayer(store: MusicStore, stage: MusicStage) {
    val song = store.song ?: return
    val tint by animateColorAsState(Color(store.face(song)?.tint ?: stationOf(song.url)?.to?.let { lerp(Color(it), Color.Black, .25f).let { c -> android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()) } } ?: NO_TINT), tween(600), label = "tint")
    val isle = LocalPalette.current.isle
    val outline = remember { Path() }
    var frame by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var art by remember { mutableStateOf(Rect.Zero) }
    val part = stage.part
    fun top(height: Float) = stage.bar.top.let { if (it <= 0f) height else it } * (1f - part.value)
    Box(Modifier.fillMaxSize().drawWithContent {
        val f = part.value
        if (f <= 0f) return@drawWithContent
        val from = if (stage.bar == Rect.Zero) Rect(0f, size.height, size.width, size.height) else stage.bar
        val box = Rect(from.left * (1 - f), from.top * (1 - f), from.right + (size.width - from.right) * f, from.bottom + (size.height - from.bottom) * f)
        val round = 16.dp.toPx() * (1 - f) + 30.dp.toPx() * 4 * f * (1 - f)
        outline.reset(); outline.addRoundRect(RoundRect(box, CornerRadius(round)))
        clipPath(outline) {
            drawRect(NIGHT)
            drawRect(Brush.verticalGradient(0f to tint, .48f to lerp(NIGHT, tint, .45f), 1f to NIGHT, startY = box.top, endY = box.top + size.height))
            // Close to the bar it takes the colour of the bar.
            if (f < .35f) drawRect(isle.copy(alpha = 1f - f / .35f))
            this@drawWithContent.drawContent()
        }
    }.pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }) {
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides SNOW) {
            // Everything except the cover fades in on the way.
            val fade = Modifier.graphicsLayer { alpha = ((part.value - .3f) / .6f).coerceIn(0f, 1f) }
            Column(Modifier.fillMaxSize().onGloballyPositioned { frame = it }.graphicsLayer { translationY = top(size.height) }.padding(stage.pads)) {
                Row(Modifier.fillMaxWidth().then(fade).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Key(Icons.ArrowDown, tr("Свернуть", "Minimise", "Жию"), 44.dp, 22.dp) { stage.fold() }
                    if (MusicSync.elsewhere.isNotEmpty()) Box(Modifier.weight(1f).padding(horizontal = 8.dp), Alignment.Center) { Row(Modifier.height(44.dp).clip(CircleShape).background(SNOW.copy(alpha = .12f)).clickable(role = Role.Button) { MusicSync.here() }.padding(start = 14.dp, end = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Glyph(Lucide.Device, 18.dp, SNOW)
                        Column(Modifier.weight(1f, fill = false)) { Text(MusicSync.elsewhere, color = SNOW.copy(alpha = .72f), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(tr("Слушать здесь", "Listen here", "Осында тыңдау"), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                    } } else Text(if (MusicSync.wave) tr("Моя волна", "My wave", "Менің толқыным") else tr("Сейчас играет", "Now playing", "Қазір ойнап тұр"), Modifier.weight(1f).padding(horizontal = 8.dp), color = SNOW.copy(alpha = .72f), fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Key(Icons.Close, tr("Закрыть", "Close", "Жабу"), 44.dp, 20.dp) { stage.fold(); store.close() }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val wide = maxWidth >= 860.dp
                    val low = maxHeight < 430.dp && !wide
                    val asked = if (store.live && stage.panel == "lyrics") "cover" else stage.panel
                    val panel = if (wide && asked == "cover") "queue" else asked
                    Row(Modifier.fillMaxSize().padding(horizontal = if (wide) 40.dp else 0.dp), Arrangement.spacedBy(48.dp, Alignment.CenterHorizontally)) {
                        Column(Modifier.widthIn(max = 512.dp).fillMaxHeight().weight(1f, fill = false).padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                            if (wide) Art(store, stage, song, Modifier.weight(1f)) { place, size -> frame?.let { art = Rect(it.localPositionOf(place, Offset.Zero), size) } }
                            else AnimatedContent(panel, Modifier.weight(1f).fillMaxWidth(), { (fadeIn(tween(240, 60)) + slideInVertically(tween(300, easing = Motion.ease)) { it / 14 }).togetherWith(fadeOut(tween(110))) using androidx.compose.animation.SizeTransform(clip = false) }, label = "panel") { now ->
                                if (now == "cover") Art(store, stage, song, Modifier.fillMaxSize()) { place, size -> frame?.let { art = Rect(it.localPositionOf(place, Offset.Zero), size) } }
                                else Box(Modifier.fillMaxSize().then(fade)) { Panel(now, store, stage, song) }
                            }
                            Column(fade) { Controls(store, stage, song, panel, big = wide || panel == "cover", low = low) }
                        }
                        if (wide) Box(Modifier.widthIn(max = 544.dp).fillMaxHeight().weight(1f, fill = false).then(fade).padding(top = 12.dp, bottom = 16.dp)) { AnimatedContent(panel, transitionSpec = { fadeIn(tween(220, 40)).togetherWith(fadeOut(tween(100))) }, label = "side") { Panel(it, store, stage, song) } }
                    }
                }
            }
            // The words of the bar leave as the screen grows.
            if (stage.bar != Rect.Zero) with(LocalDensity.current) {
                val p = LocalPalette.current
                Column(Modifier.graphicsLayer { translationX = stage.bar.left * (1 - part.value) + 64.dp.toPx(); translationY = stage.bar.top * (1 - part.value) + 11.dp.toPx(); alpha = (1f - part.value * 5f).coerceIn(0f, 1f) }.width((stage.bar.width.toDp() - 210.dp).coerceAtLeast(40.dp)).clearAndSetSemantics { }) {
                    Text(store.title(song), color = p.fg, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(store.artist(song), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Another panel has no big cover: the small one fades with the words.
                if (stage.panel != "cover") Cover(store, song, Modifier.graphicsLayer { translationX = stage.bar.left * (1 - part.value) + 9.dp.toPx(); translationY = stage.bar.top * (1 - part.value) + 9.dp.toPx(); alpha = (1f - part.value * 4f).coerceIn(0f, 1f) }.size(46.dp), 12.dp, 18.dp)
            }
            stage.artist?.let { ArtistSheet(store, it, stage.openLink) { stage.artist = null } }
            stage.adding?.let { AddSheet(store, it) { stage.adding = null } }
        }
    }
    LaunchedEffect(art, frame) { ArtPlace.at = art; ArtPlace.height = frame?.size?.height?.toFloat() ?: 0f }
}
/** Where the big cover stands; read while drawing it on its way from the bar. */
private object ArtPlace { var at = Rect.Zero; var height = 0f }

/** The cover follows the finger: sideways changes the track, down folds the player. */
@Composable
private fun Art(store: MusicStore, stage: MusicStage, song: Song, modifier: Modifier, onPlace: (LayoutCoordinates, Size) -> Unit) {
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    val breath by animateFloatAsState(if (store.playing) 1f else .9f, tween(350, easing = Motion.ease), label = "breath")
    var last by remember { mutableStateOf(store.index) }
    var swiped by remember { mutableStateOf(false) }
    LaunchedEffect(song.id, store.index) {
        val way = store.index.compareTo(last); last = store.index
        if (way != 0 && !swiped) { shift.snapTo(way * 220f); shift.animateTo(0f, Motion.firm()) }
        swiped = false
    }
    val velocity = remember { VelocityTracker() }
    BoxWithConstraints(modifier.pointerInput(Unit) {
        var axis = 0
        detectDragGestures({ axis = 0; velocity.resetTracking() }, {
            val v = velocity.calculateVelocity()
            if (axis == 2) stage.drop(v.y)
            else {
                val far = this.size.width.toFloat()
                val way = when { shift.value < -70.dp.toPx() || v.x < -900 && shift.value < 0 -> 1; shift.value > 70.dp.toPx() || v.x > 900 && shift.value > 0 -> -1; else -> 0 }
                scope.launch {
                    if (way != 0 && store.songs.size > 1) {
                        swiped = true
                        shift.animateTo(-way * far, tween(170, easing = Motion.ease))
                        if (way > 0) store.next() else store.back()
                        shift.snapTo(way * far * .8f)
                    }
                    shift.animateTo(0f, Motion.firm())
                }
            }
        }, { if (axis == 2) stage.drop(0f) else scope.launch { shift.animateTo(0f, Motion.firm()) } }) { change, by ->
            change.consume()
            velocity.addPosition(change.uptimeMillis, change.position)
            if (axis == 0) axis = if (abs(by.x) > abs(by.y)) 1 else 2
            if (axis == 1) scope.launch { shift.snapTo(shift.value + by.x) } else stage.drag(by.y)
        }
    }, Alignment.Center) {
        val side = minOf(maxWidth * .92f, maxHeight * .88f, 416.dp)
        Box(Modifier.size(side).onGloballyPositioned { onPlace(it, Size(it.size.width.toFloat(), it.size.height.toFloat())) }.graphicsLayer {
            val f = stage.part.value
            translationX = shift.value; rotationZ = shift.value / density / 40f
            alpha = 1f - (abs(shift.value) / (this.size.width * 1.4f)).coerceIn(0f, .7f)
            scaleX = breath; scaleY = breath
            val at = ArtPlace.at
            if (f < 1f && stage.bar != Rect.Zero && at != Rect.Zero) {
                // From the small cover of the bar to its own place.
                val small = 46.dp.toPx() / at.width
                val top = stage.bar.top * (1 - f)
                val now = small + (breath - small) * f
                scaleX = now; scaleY = now
                val fromX = stage.bar.left + 9.dp.toPx() + 23.dp.toPx(); val fromY = stage.bar.top + 9.dp.toPx() + 23.dp.toPx()
                translationX = (fromX - at.center.x) * (1 - f)
                translationY = fromY + (at.center.y - fromY) * f - (at.center.y + top)
            }
        }.shadow(28.dp, RoundedCornerShape(20.dp), clip = false)) { Cover(store, song, Modifier.fillMaxSize(), 20.dp, 56.dp) }
    }
}

@Composable
private fun Key(icon: ImageVector, label: String, box: Dp, size: Dp, modifier: Modifier = Modifier, tint: Color = SNOW, back: Color = Color.Transparent, enabled: Boolean = true, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Box(modifier.size(box).springy(touch, .86f).clip(CircleShape).background(back).clickable(touch, ripple(color = SNOW), enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { MorphGlyph(icon, size, tint) }
}

@Composable
private fun ColumnScope.Controls(store: MusicStore, stage: MusicStage, song: Song, panel: String, big: Boolean, low: Boolean) {
    LaunchedEffect(Unit) { store.load() }
    Row(Modifier.fillMaxWidth().padding(top = if (low) 4.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(store.title(song), Modifier.semantics { heading() }, fontSize = if (big) 24.sp else 18.sp, lineHeight = if (big) 29.sp else 23.sp, fontWeight = FontWeight.Bold, maxLines = if (big && !low) 2 else 1, overflow = TextOverflow.Ellipsis)
            val by = store.artist(song)
            if (store.live || by.isEmpty()) Text(by.ifEmpty { noArtist() }, color = SNOW.copy(alpha = .8f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Row(Modifier.fillMaxWidth()) { splitArtists(by).ifEmpty { listOf(by) }.forEachIndexed { at, name ->
                if (at > 0) Text(" · ", color = SNOW.copy(alpha = .6f), fontSize = 16.sp)
                Text(name, Modifier.weight(1f, fill = false).clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClickLabel = tr("Об исполнителе", "About the artist", "Орындаушы туралы")) { stage.artist = name }, color = SNOW.copy(alpha = .8f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } }
            val facts = listOf(store.album(song), store.tags[song.url]?.genre.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
            if (big && !low && facts.isNotEmpty()) Text(facts, Modifier.padding(top = 2.dp), color = SNOW.copy(alpha = .6f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (store.ready && !store.live) {
            val on = song.src in store.liked
            Key(if (on) Lucide.HeartFull else Lucide.Heart, tr("Любимое", "Liked", "Таңдаулы"), 44.dp, 22.dp, Modifier.semantics { selected = on }, if (on) Color(0xFFFFB3C1) else SNOW) { store.like(song) }
            Key(Lucide.ListAdd, tr("Добавить в плейлист", "Add to a playlist", "Плейлистке қосу"), 44.dp, 21.dp) { stage.adding = listOf(song) }
        }
    }
    if (store.trouble) Text(if (store.live) tr("Станция сейчас не отвечает. Попробуйте ещё раз или выберите другую.", "The station does not answer now. Try again or pick another.", "Станция қазір жауап бермейді. Қайталаңыз не басқасын таңдаңыз.")
        else tr("Трек не загрузился. Нажмите «Слушать», чтобы попробовать ещё раз.", "The track did not load. Press Play to try again.", "Трек жүктелмеді. Қайталау үшін «Тыңдау» түймесін басыңыз."), Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .35f)).padding(12.dp, 8.dp), fontSize = 14.sp, lineHeight = 20.sp)
    if (store.live) Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        val on = store.playing && !store.waiting
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (on) Color(0xFFFF4D5E) else SNOW.copy(alpha = .5f)))
        Text(if (store.waiting) tr("Подключаемся…", "Connecting…", "Қосылып жатырмыз…") else if (on) tr("В эфире", "Live", "Эфирде") else tr("Эфир на паузе", "Paused", "Эфир кідіртілді"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    } else Seek(store)
    Row(Modifier.fillMaxWidth().padding(top = if (low) 0.dp else 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        val dim = SNOW.copy(alpha = .56f)
        if (store.live) Spacer(Modifier.size(52.dp)) else Key(Lucide.Shuffle, tr("Перемешать", "Shuffle", "Араластыру"), 48.dp, 20.dp, Modifier.semantics { selected = store.shuffle }, if (store.shuffle) SNOW else dim, if (store.shuffle) SNOW.copy(alpha = .14f) else Color.Transparent) { store.mix() }
        Key(Lucide.SkipBack, tr("Назад", "Previous", "Алдыңғы"), 54.dp, 24.dp) { store.back() }
        val touch = remember { MutableInteractionSource() }
        val corner by animateDpAsState(if (store.playing) 24.dp else 34.dp, tween(280, easing = Motion.ease), label = "shape")
        Box(Modifier.size(68.dp).springy(touch, .9f).clip(RoundedCornerShape(corner)).background(SNOW).clickable(touch, ripple(color = INK), role = Role.Button) { store.toggle() }.semantics { contentDescription = playName(store) }, Alignment.Center) {
            if (store.waiting) Spinner(28.dp, INK) else MorphGlyph(if (store.playing) Lucide.PauseFull else Lucide.PlayFull, 26.dp, INK)
        }
        Key(Lucide.SkipNext, tr("Дальше", "Next", "Келесі"), 54.dp, 24.dp) { store.next() }
        if (store.live) Spacer(Modifier.size(52.dp)) else {
            val on = store.repeat != Player.REPEAT_MODE_OFF
            Key(if (store.repeat == Player.REPEAT_MODE_ONE) Lucide.RepeatOne else Lucide.Repeat, if (store.repeat == Player.REPEAT_MODE_ONE) tr("Повторять трек", "Repeating the track", "Тректі қайталау") else if (on) tr("Повторять всё", "Repeating all", "Барлығын қайталау") else tr("Повтор выключен", "Repeat is off", "Қайталау өшірулі"),
                48.dp, 20.dp, Modifier.semantics { selected = on }, if (on) SNOW else dim, if (on) SNOW.copy(alpha = .14f) else Color.Transparent) { store.turn() }
        }
    }
    if (!low) Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceAround) {
        fun pick(id: String) { stage.panel = if (stage.panel == id) "cover" else id }
        @Composable fun tool(id: String, icon: ImageVector, name: String) { val on = panel == id; Key(icon, name, 44.dp, 20.dp, Modifier.semantics { selected = on }, if (on) INK else SNOW.copy(alpha = .72f), if (on) SNOW else Color.Transparent) { pick(id) } }
        if (!store.live) tool("lyrics", Lucide.Captions, tr("Текст песни", "Lyrics", "Ән мәтіні"))
        tool("queue", Lucide.Queue, tr("Очередь", "Queue", "Кезек"))
        tool("lists", Lucide.Shelf, tr("Плейлисты", "Playlists", "Плейлисттер"))
        tool("sound", if (store.sleepAt != 0L) Lucide.Moon else Lucide.Sliders, if (store.sleepAt != 0L) tr("Звук, таймер сна включён", "Sound, sleep timer is on", "Дыбыс, ұйқы таймері қосулы") else tr("Звук и таймер сна", "Sound and sleep timer", "Дыбыс және ұйқы таймері"))
    }
}

@Composable
private fun Seek(store: MusicStore) {
    val at by moment(store, 200)
    var drag by remember { mutableFloatStateOf(-1f) }
    val length = store.length
    val shown = if (drag >= 0) (drag * length).toLong() else at
    val thick by animateDpAsState(if (drag >= 0) 9.dp else 5.dp, Motion.firm(), label = "rail")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(32.dp).pointerInput(store.song?.id) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (store.length <= 0) return@awaitEachGesture
                fun pick(x: Float) = (x / this.size.width).coerceIn(0f, 1f)
                down.consume(); drag = pick(down.position.x)
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    drag = pick(change.position.x); change.consume()
                    if (!change.pressed) { store.seek((drag * store.length).toLong()); break }
                }
                drag = -1f
            }
        }.drawBehind {
            val h = thick.toPx(); val y = (size.height - h) / 2; val r = CornerRadius(h / 2)
            drawRoundRect(SNOW.copy(alpha = .2f), Offset(0f, y), Size(size.width, h), r)
            if (length > 0) {
                drawRoundRect(SNOW.copy(alpha = .25f), Offset(0f, y), Size(size.width * (store.buffered().toFloat() / length).coerceIn(0f, 1f), h), r)
                val x = size.width * (shown.toFloat() / length).coerceIn(0f, 1f)
                drawRoundRect(SNOW, Offset(0f, y), Size(x, h), r)
                drawCircle(SNOW, if (drag >= 0) 10.dp.toPx() else 7.dp.toPx(), Offset(x, size.height / 2))
            }
        }.semantics {
            contentDescription = tr("Место в треке", "Position in the track", "Тректегі орны"); stateDescription = "${songClock(shown)} / ${songClock(length)}"
            progressBarRangeInfo = ProgressBarRangeInfo(if (length > 0) shown.toFloat() / length else 0f, 0f..1f)
            setProgress { value -> store.seek((value * store.length).toLong()); true }
        })
        val dim = SNOW.copy(alpha = .72f)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(songClock(shown), color = dim, fontSize = 13.sp, lineHeight = 17.sp, style = TextStyle(fontFeatureSettings = "tnum"))
            if (store.waiting) Text(tr("Загружаем…", "Loading…", "Жүктелуде…"), color = dim, fontSize = 13.sp, lineHeight = 17.sp)
            Text(if (length > 0) songClock(length) else "–:––", color = dim, fontSize = 13.sp, lineHeight = 17.sp, style = TextStyle(fontFeatureSettings = "tnum"))
        }
    }
}

// ---------- panels ----------

@Composable
private fun Panel(id: String, store: MusicStore, stage: MusicStage, song: Song) = when (id) {
    "lyrics" -> Lyrics(store, song)
    "sound" -> Sound(store)
    "lists" -> Lists(store)
    else -> QueuePanel(store, stage)
}

private fun Modifier.softEdges(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(0f to Color.Transparent, .1f to Color.Black, .88f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}

@Composable
private fun Lyrics(store: MusicStore, song: Song) {
    var words by remember(song.url) { mutableStateOf<SongText?>(null) }
    var lost by remember(song.url) { mutableStateOf(false) }
    val known = store.tags[song.url] != null || song.artist.isNotEmpty()
    LaunchedEffect(song.url, known, store.length > 0) {
        // The names from the file find the words better than the name of the file.
        if (!known) delay(4_000)
        try { words = store.words(song) } catch (_: WireError) { lost = true }
    }
    val text = words
    if (text != null && (text.lines.isNotEmpty() || text.plain.isNotEmpty())) { Column(Modifier.fillMaxSize()) { Meaning(store, song); Box(Modifier.weight(1f)) { Words(store, text) } }; return }
    if (text == null || text.lines.isEmpty() && text.plain.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Text(when { text?.music == true -> tr("Это инструментал, слов нет.", "Instrumental, no words here.", "Бұл аспаптық музыка, сөзі жоқ."); lost || text != null -> tr("Текст не нашёлся.", "No lyrics found.", "Мәтін табылмады."); else -> tr("Ищем текст…", "Looking for the lyrics…", "Мәтін ізделуде…") }, color = SNOW.copy(alpha = .72f), textAlign = TextAlign.Center)
        }
    }
}
/** What the song is about, told by a model once the person asks. */
@Composable
private fun Meaning(store: MusicStore, song: Song) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var text by remember(song.url) { mutableStateOf("") }
    var busy by remember(song.url) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(Modifier.height(44.dp).clip(CircleShape).background(SNOW.copy(alpha = .12f)).clickable(enabled = !busy, role = Role.Button) {
            if (text.isNotEmpty()) text = "" else { busy = true; scope.launch { try { text = store.meaning(song) } catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = false } } }
        }.padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            if (busy) Spinner(17.dp, SNOW) else Glyph(if (text.isEmpty()) Icons.Spark else Icons.Close, 17.dp, SNOW)
            Text(if (text.isEmpty()) tr("О чём песня", "What it is about", "Ән не туралы") else tr("Скрыть", "Hide", "Жасыру"), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        if (text.isNotEmpty()) Text(text, Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = .3f)).verticalScroll(rememberScrollState()).padding(16.dp, 13.dp), fontSize = 15.sp, lineHeight = 22.sp)
    }
}
@Composable
private fun Words(store: MusicStore, text: SongText) {
    if (text.lines.isEmpty()) { Text(text.plain, Modifier.fillMaxSize().softEdges().verticalScroll(rememberScrollState()).padding(vertical = 40.dp), color = SNOW.copy(alpha = .88f), fontSize = 17.sp, lineHeight = 28.sp); return }
    val at by moment(store, 90)
    val seconds = at / 1000f
    val now by remember(text) { derivedStateOf { text.lines.indexOfLast { it.at <= at / 1000f + .12f } } }
    val list = rememberLazyListState()
    var touched by remember { mutableLongStateOf(0L) }
    BoxWithConstraints(Modifier.fillMaxSize().softEdges()) {
        val height = constraints.maxHeight
        LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { if (it && touched >= 0) touched = System.currentTimeMillis() } }
        LaunchedEffect(now, height) {
            if (now < 0 || System.currentTimeMillis() - touched < 4_000) return@LaunchedEffect
            touched = -1
            try { list.animateScrollToItem(now, -(height * .3f).toInt()) } finally { touched = 0 }
        }
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = 60.dp, bottom = with(LocalDensity.current) { (height * .5f).toDp() })) {
            itemsIndexed(text.lines) { i, line ->
                val near = abs(i - now) == 1
                val color by animateColorAsState(SNOW.copy(alpha = if (i == now) 1f else if (near) .66f else .42f), tween(250), label = "line")
                val full = if (i == now && line.words.isNotEmpty()) buildAnnotatedString { line.words.forEachIndexed { w, word -> withStyle(SpanStyle(color = SNOW.copy(alpha = if (word.at <= seconds + .05f) 1f else .55f))) { append(if (w > 0) " " + word.text else word.text) } } } else buildAnnotatedString { append(line.text.ifEmpty { "♪" }) }
                Text(full, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { touched = 0; store.seek((line.at * 1000).toLong()) }.padding(vertical = 7.dp), color = color, fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private val ROW = 60.dp
@Composable
private fun QueuePanel(store: MusicStore, stage: MusicStage) {
    val list = rememberLazyListState((store.index - 2).coerceAtLeast(0))
    val row = with(LocalDensity.current) { ROW.toPx() }
    var from by remember { mutableIntStateOf(-1) }
    var finger by remember { mutableFloatStateOf(0f) }
    var grab by remember { mutableFloatStateOf(0f) }
    fun content(y: Float) = list.firstVisibleItemIndex * row + list.firstVisibleItemScrollOffset + y
    val to = if (from < 0) -1 else (content(finger) / row).toInt().coerceIn(0, store.songs.lastIndex.coerceAtLeast(0))
    LaunchedEffect(from >= 0) {
        // Near an edge the list goes on by itself.
        while (from >= 0) { val high = list.layoutInfo.viewportSize.height; if (finger < row * .8f) list.scrollBy(-9f) else if (finger > high - row * .8f) list.scrollBy(9f); withFrameNanos { } }
    }
    val count by rememberUpdatedState(store.songs.size)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Text(tr("Очередь", "Queue", "Кезек") + " · " + store.songs.size, Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.SemiBold)
            if (store.ready && !store.live) Row(Modifier.height(44.dp).clip(CircleShape).clickable(role = Role.Button) { stage.adding = store.songs }.padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Glyph(Lucide.ListAdd, 19.dp, SNOW.copy(alpha = .85f)); Text(tr("В плейлист", "To a playlist", "Плейлистке"), color = SNOW.copy(alpha = .85f), fontSize = 14.sp) }
            val rest = store.index < store.songs.lastIndex && !store.away
            Key(Icons.Trash, tr("Убрать всё, что дальше", "Clear what is next", "Келесілерін тазарту"), 44.dp, 19.dp, tint = SNOW.copy(alpha = if (rest) .85f else .35f), enabled = rest) { store.clearNext() }
        }
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Initial)
                if (store.away || down.position.x < size.width - 48.dp.toPx() || count < 2) return@awaitEachGesture
                val at = (content(down.position.y) / row).toInt()
                if (at !in 0 until count) return@awaitEachGesture
                down.consume(); finger = down.position.y; grab = content(finger) - at * row; from = at
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    finger = change.position.y; change.consume()
                    if (!change.pressed) { store.move(from, (content(finger) / row).toInt().coerceIn(0, count - 1)); break }
                }
                from = -1
            }
        }) {
            LazyColumn(Modifier.fillMaxSize(), list) {
                itemsIndexed(store.songs, key = { at, item -> item.id + ":" + store.songs.take(at).count { it.id == item.id } }) { at, item ->
                    val by = if (from < 0 || at == from) 0 else if (at in (from + 1)..to) -1 else if (at in to until from) 1 else 0
                    val move by animateFloatAsState(by * row, if (from < 0) androidx.compose.animation.core.snap() else tween(160), label = "aside")
                    QueueRow(store, item, at, Modifier.animateItem(fadeInSpec = null, placementSpec = if (from < 0) Motion.firm() else null).graphicsLayer { translationY = move; alpha = if (at == from) 0f else 1f })
                }
            }
            store.songs.getOrNull(from)?.let { item -> QueueRow(store, item, from, Modifier.graphicsLayer { translationY = finger - grab; scaleX = 1.02f; scaleY = 1.02f }.shadow(14.dp, RoundedCornerShape(14.dp)).background(Color(0xFF2D2938), RoundedCornerShape(14.dp))) }
        }
    }
}
@Composable
private fun QueueRow(store: MusicStore, item: Song, at: Int, modifier: Modifier) {
    val current = at == store.index
    val menu = rememberSongMenu(store)
    Row(modifier.fillMaxWidth().height(ROW).clip(RoundedCornerShape(14.dp)).background(if (current) SNOW.copy(alpha = .12f) else Color.Transparent).holds({ menu(item, listOf(Deed(Icons.Close, tr("Убрать из очереди", "Remove from the queue", "Кезектен алып тастау"), true) { store.drop(at) }), playing = current, onPlay = { store.jump(at) }) }, sink = false) { store.jump(at) }.semantics {
        selected = current
        customActions = listOfNotNull(if (at > 0) CustomAccessibilityAction(tr("Выше", "Up", "Жоғары")) { store.move(at, at - 1); true } else null, if (at < store.songs.lastIndex) CustomAccessibilityAction(tr("Ниже", "Down", "Төмен")) { store.move(at, at + 1); true } else null)
    }.padding(start = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box { Cover(store, item, Modifier.size(44.dp), 10.dp, 17.dp); if (current && store.playing) Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = .45f)), Alignment.Center) { Bars() } }
        Column(Modifier.weight(1f)) {
            Text(store.title(item), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(store.artist(item).ifEmpty { noArtist() }, color = SNOW.copy(alpha = .65f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!store.away) Row(verticalAlignment = Alignment.CenterVertically) {
            Key(Icons.Close, tr("Убрать из очереди", "Remove from the queue", "Кезектен алып тастау"), 40.dp, 17.dp, tint = SNOW.copy(alpha = .56f)) { store.drop(at) }
            Box(Modifier.size(40.dp, 44.dp), Alignment.Center) { Glyph(Lucide.Grip, 18.dp, SNOW.copy(alpha = .56f)) }
        }
    }
}
/** Three bars that dance while the track plays. */
@Composable
private fun Bars() {
    val turn = androidx.compose.animation.core.rememberInfiniteTransition(label = "bars")
    val all = listOf(620, 480, 740).map { turn.animateFloat(.25f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(it), androidx.compose.animation.core.RepeatMode.Reverse), label = "bar") }
    Box(Modifier.size(18.dp, 16.dp).drawBehind { all.forEachIndexed { at, high -> drawRoundRect(SNOW, Offset(at * 7.dp.toPx(), size.height * (1 - high.value)), Size(4.dp.toPx(), size.height * high.value), CornerRadius(2.dp.toPx())) } })
}

@Composable
private fun Chips(label: String, options: List<Pair<String, String>>, now: String, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = SNOW.copy(alpha = .72f), fontSize = 14.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((id, name) in options) {
                val on = id == now
                val touch = remember { MutableInteractionSource() }
                val back by animateColorAsState(if (on) SNOW else SNOW.copy(alpha = .1f), tween(180), label = "chip")
                Box(Modifier.height(44.dp).springy(touch).clip(CircleShape).background(back).clickable(touch, ripple(), role = Role.RadioButton) { onPick(id) }.semantics { selected = on }.padding(horizontal = 16.dp), Alignment.Center) { Text(name, color = if (on) INK else SNOW, fontSize = 15.sp) }
            }
        }
    }
}
@Composable
private fun Sound(store: MusicStore) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(20.dp)) {
        Chips(tr("Звучание", "Tone", "Дыбыс реңі"), listOf("flat" to tr("Как в файле", "As recorded", "Файлдағыдай"), "bass" to tr("Басы", "Bass", "Бас"), "vocal" to tr("Голос", "Vocals", "Дауыс"), "bright" to tr("Ярче", "Bright", "Айқын"), "warm" to tr("Теплее", "Warm", "Жылы"), "night" to tr("Ночь", "Night", "Түн")), store.preset, store::tone)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Switch) { store.level(!store.even) }.semantics { stateDescription = if (store.even) tr("Включено", "On", "Қосулы") else tr("Выключено", "Off", "Өшірулі") }.padding(vertical = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Ровная громкость", "Even loudness", "Біркелкі дауыс"), fontWeight = FontWeight.Medium)
                Text(tr("Тихие песни громче, громкие тише", "Quiet songs louder, loud ones quieter", "Баяу әндер қаттырақ, қаттылары баяуырақ"), color = SNOW.copy(alpha = .65f), fontSize = 13.sp, lineHeight = 17.sp)
            }
            val knob by animateDpAsState(if (store.even) 23.dp else 3.dp, Motion.firm(), label = "knob")
            Box(Modifier.size(48.dp, 28.dp).clip(CircleShape).background(if (store.even) SNOW else SNOW.copy(alpha = .2f))) { Box(Modifier.offset(x = knob, y = 3.dp).size(22.dp).clip(CircleShape).background(if (store.even) INK else SNOW)) }
        }
        Chips(tr("Скорость", "Speed", "Жылдамдық"), listOf("0.75", "1.0", "1.25", "1.5", "2.0").map { it to it.removeSuffix(".0") + "×" }, store.speed.toString()) { store.pace(it.toFloat()) }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(store.sleepAt) { while (true) { now = System.currentTimeMillis(); delay(15_000) } }
        val min = tr("мин", "min", "мин")
        val left = if (store.sleepAt > 0) ((store.sleepAt - now) / 60_000 + 1).coerceAtLeast(1) else 0
        Chips(if (left > 0) tr("Таймер сна, осталось", "Sleep timer, left", "Ұйқы таймері, қалды") + " $left $min" else tr("Таймер сна", "Sleep timer", "Ұйқы таймері"),
            listOf("0" to tr("Выкл", "Off", "Өшірулі")) + listOf(15, 30, 45, 60).map { "$it" to "$it $min" } + ("-1" to tr("До конца трека", "End of track", "Трек соңына дейін")), if (store.sleepAt == 0L) "0" else if (store.sleepAt < 0) "-1" else "") { store.sleep(it.toInt()) }
        if (!Battery.free(context)) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SNOW.copy(alpha = .1f)).clickable(role = Role.Button) { Battery.ask(context) }.padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Музыка сама останавливается?", "Does the music stop by itself?", "Музыка өзі тоқтай ма?"), fontWeight = FontWeight.Medium)
                Text(tr("Разрешите приложению работать без ограничений батареи.", "Let the app work without battery limits.", "Қолданбаға батарея шектеусіз жұмыс істеуге рұқсат беріңіз."), color = SNOW.copy(alpha = .7f), fontSize = 13.sp, lineHeight = 18.sp)
            }
            Glyph(Lucide.Next, 18.dp, SNOW.copy(alpha = .7f))
        }
    }
}

// ---------- playlists ----------

@Composable
private fun NewList(ink: Color, line: Color, button: Color, onButton: Color, onMake: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    fun make() { if (name.isNotBlank()) { onMake(name.trim()); name = "" } }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val hint = tr("Новый плейлист", "New playlist", "Жаңа плейлист")
        BasicTextField(name, { name = it.take(80) }, Modifier.weight(1f).height(44.dp).border(1.dp, line, CircleShape).padding(horizontal = 16.dp).semantics { contentDescription = hint }, textStyle = TextStyle(color = ink, fontSize = 16.sp), singleLine = true, cursorBrush = SolidColor(ink),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences, imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = androidx.compose.foundation.text.KeyboardActions { make() },
            decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (name.isEmpty()) Text(hint, color = ink.copy(alpha = .6f)); inner() } })
        Key(Icons.Plus, tr("Создать", "Create", "Құру"), 44.dp, 20.dp, tint = onButton, back = if (name.isBlank()) button.copy(alpha = .5f) else button, enabled = name.isNotBlank(), onClick = ::make)
    }
}
@Composable
private fun ListRow(store: MusicStore, list: SongList, note: String, ink: Color, modifier: Modifier = Modifier, menu: (() -> HoldMenu?)? = null, onClick: () -> Unit) = Row(modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(14.dp)).holds(menu, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    val face = list.face
    if (face != null) Cover(store, face, Modifier.size(44.dp), 12.dp, 17.dp) else Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha = .1f)), Alignment.Center) { Glyph(if (list.liked) Lucide.HeartFull else Lucide.Queue, 19.dp, ink) }
    Column(Modifier.weight(1f)) { Text(listName(list), color = ink, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); if (note.isNotEmpty()) Text(note, color = ink.copy(alpha = .7f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
internal fun listName(list: SongList) = if (list.liked) tr("Любимое", "Liked", "Таңдаулы") else list.name
@Composable
private fun Lists(store: MusicStore) {
    var open by remember { mutableStateOf<SongList?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val note = SNOW.copy(alpha = .8f)
    open?.let { ListSongs(store, it) { open = null }; return }
    if (!store.ready) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text(tr("Войдите, чтобы собирать плейлисты.", "Sign in to make playlists.", "Плейлист жасау үшін кіріңіз."), color = note, textAlign = TextAlign.Center) }; return }
    Column(Modifier.fillMaxSize()) {
        NewList(SNOW, SNOW.copy(alpha = .35f), SNOW, INK) { store.create(it, emptyList()) }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(store.lists, key = { _, list -> list.id }) { _, list -> ListRow(store, list, "${list.count} " + tr("тр.", if (list.count == 1) "track" else "tracks", "трек"), SNOW, Modifier.animateItem(), { HoldMenu(listName(list), "${list.count} " + tr("тр.", "tracks", "трек"), deeds = listOfNotNull(
                Deed(Lucide.PlayFull, tr("Слушать всё", "Play all", "Барлығын тыңдау")) { scope.launch { try { store.songsOf(list).takeIf { it.isNotEmpty() }?.let { store.play(it, 0) } } catch (error: WireError) { context.toast(error.message.orEmpty()) } } },
                Deed(Lucide.Queue, tr("Открыть", "Open", "Ашу")) { open = list },
                if (list.liked) null else Deed(Icons.Trash, tr("Удалить плейлист", "Delete the playlist", "Плейлистті жою"), true, tr("Точно? Нажмите ещё раз", "Sure? Tap again", "Шынымен бе? Тағы басыңыз")) { store.edit(list, "delete") },
            )) }) { open = list } }
        }
        if (store.lists.isEmpty()) Text(tr("Плейлистов пока нет.", "No playlists yet.", "Плейлист әлі жоқ."), Modifier.fillMaxWidth().padding(24.dp), color = note, textAlign = TextAlign.Center)
    }
}
@Composable
private fun ListSongs(store: MusicStore, list: SongList, onBack: () -> Unit) {
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var sure by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(list.id) { try { songs = store.songsOf(list) } catch (error: WireError) { context.toast(error.message.orEmpty()); onBack() } }
    val rows = songs
    val menu = rememberSongMenu(store)
    /** The whole playlist wears the cover of this song; asked again, every song has its own back. */
    fun wear(item: Song) {
        val off = item.art == item.src
        store.edit(list, "cover", items = if (off) emptyList() else listOf(item)) {
            songs = songs?.map { it.copy(art = if (off) "" else item.src) }
            context.toast(if (off) tr("У каждой песни снова своя обложка", "Every song has its own cover again", "Әр әннің өз мұқабасы қайтты") else tr("Обложка плейлиста обновлена", "Playlist cover updated", "Плейлист мұқабасы жаңартылды"))
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Key(Lucide.Left, tr("Назад", "Back", "Артқа"), 44.dp, 22.dp, onClick = onBack)
            Text(listName(list), Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!rows.isNullOrEmpty()) Key(Lucide.PlayFull, tr("Слушать всё", "Play all", "Барлығын тыңдау"), 44.dp, 18.dp) { store.play(rows, 0) }
            if (!list.liked) Row(Modifier.height(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = tr("Удалить плейлист", "Delete the playlist", "Плейлистті жою")) { if (sure) store.edit(list, "delete", done = onBack) else sure = true }.padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Glyph(Icons.Trash, 19.dp, SNOW); if (sure) Text(tr("Точно?", "Sure?", "Шынымен бе?"), fontSize = 14.sp) }
        }
        if (rows == null) Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner(28.dp, SNOW) }
        else if (rows.isEmpty()) Text(tr("Здесь пока пусто. Добавьте треки из меню файла или из плеера.", "Nothing here yet. Add tracks from the file menu or the player.", "Әзірге бос. Тректерді файл мәзірінен немесе ойнатқыштан қосыңыз."), Modifier.fillMaxWidth().padding(24.dp), color = SNOW.copy(alpha = .8f), textAlign = TextAlign.Center)
        else LazyColumn(Modifier.weight(1f)) { itemsIndexed(rows, key = { _, item -> item.src }) { at, item ->
            Row(Modifier.animateItem(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).holds({ menu(item, listOfNotNull(if (list.liked) null else Deed(Lucide.Photo, if (item.art == item.src) tr("Вернуть песням свои обложки", "Give songs their own covers", "Әндерге өз мұқабасын қайтару") else tr("Сделать обложкой плейлиста", "Use as the playlist cover", "Плейлист мұқабасы ету")) { wear(item) }, Deed(Icons.Close, tr("Убрать из плейлиста", "Remove from the playlist", "Плейлисттен алып тастау"), true) { songs = rows - item; store.edit(list, "remove", items = listOf(item)) }), onPlay = { store.play(rows, at) }) }) { store.play(rows, at) }.padding(horizontal = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Cover(store, item, Modifier.size(42.dp), 10.dp, 16.dp)
                    Column { Text(store.title(item), fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); store.artist(item).takeIf { it.isNotEmpty() }?.let { Text(it, color = SNOW.copy(alpha = .65f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                }
                Key(Icons.Close, tr("Убрать", "Remove", "Алып тастау"), 44.dp, 17.dp, tint = SNOW.copy(alpha = .7f)) { songs = rows - item; store.edit(list, "remove", items = listOf(item)) }
            }
        } }
    }
}
internal fun interface SongMenu { fun of(item: Song, more: List<Deed>, playing: Boolean, onPlay: (() -> Unit)?): HoldMenu }
private operator fun SongMenu.invoke(item: Song, more: List<Deed>, playing: Boolean = false, onPlay: (() -> Unit)? = null) = of(item, more, playing, onPlay)
/** What a hold on a song offers, in the queue, a playlist, the card of an artist and the small player alike. */
@Composable
internal fun rememberSongMenu(store: MusicStore, artist: Boolean = true): SongMenu {
    val context = LocalContext.current
    var adding by remember { mutableStateOf<Song?>(null) }
    var who by remember { mutableStateOf<String?>(null) }
    adding?.let { AddSheet(store, listOf(it)) { adding = null } }
    who?.let { ArtistSheet(store, it, { link -> openAddress(context, link) }) { who = null } }
    return remember(store) { SongMenu { item, more, playing, onPlay ->
        val radio = stationOf(item.url) != null
        val names = splitArtists(store.artist(item))
        val liked = item.src in store.liked
        HoldMenu(store.title(item), store.artist(item).ifEmpty { noArtist() }, { Cover(store, item, Modifier.size(48.dp), 12.dp, 18.dp) }, deeds = listOfNotNull(
            onPlay?.takeIf { !playing }?.let { Deed(Lucide.PlayFull, tr("Слушать", "Play", "Тыңдау"), run = it) },
            if (!playing && !radio && !store.live) Deed(Lucide.Queue, tr("Сыграть следующим", "Play next", "Келесі етіп ойнату")) { store.playNext(item) } else null,
            if (store.ready && !radio) Deed(if (liked) Lucide.HeartFull else Lucide.Heart, if (liked) tr("Убрать из любимого", "Remove from liked", "Таңдаулыдан алып тастау") else tr("В любимое", "Add to liked", "Таңдаулыға қосу")) { store.like(item) } else null,
            if (store.ready && !radio) Deed(Lucide.ListAdd, tr("Добавить в плейлист", "Add to a playlist", "Плейлистке қосу")) { adding = item } else null,
            names.firstOrNull()?.takeIf { artist && !radio }?.let { name -> Deed(Lucide.Person, tr("Об исполнителе", "About the artist", "Орындаушы туралы")) { who = name } },
        ) + more)
    } }
}
@Composable
private fun AddSheet(store: MusicStore, songs: List<Song>, onClose: () -> Unit) = Sheet(tr("Добавить в плейлист", "Add to a playlist", "Плейлистке қосу"), onClose) {
    val p = LocalPalette.current
    val context = LocalContext.current
    fun done() { onClose(); context.toast(tr("Добавлено в плейлист", "Added to the playlist", "Плейлистке қосылды")) }
    NewList(p.fg, p.line, p.accent, p.accentFg) { store.create(it, songs, ::done) }
    for (list in store.lists) ListRow(store, list, "${list.count}", p.fg) { store.edit(list, "add", items = songs, done = ::done) }
}

// ---------- the artist ----------

@Composable
internal fun ArtistSheet(store: MusicStore, name: String, onLink: (String) -> Unit, onClose: () -> Unit) = Sheet(null, onClose, edge = true) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var card by remember { mutableStateOf<ArtistCard?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(name) { try { card = store.card(name) } catch (error: WireError) { problem = error.message } }
    fun heart() { val now = card ?: return; val on = now.liked != true; card = now.copy(liked = on); scope.launch { try { store.heart(name, on) } catch (error: WireError) { card = card?.copy(liked = !on); context.toast(error.message.orEmpty()) } } }
    val menu = rememberSongMenu(store, artist = false)
    ArtistFace(card, problem, name, { songs, at -> store.play(songs, at); onClose() }, onLink, ::heart, { song -> LaunchedEffect(song.url) { store.describe(song) }; store.face(song)?.cover }, { songs, at -> menu(songs[at], emptyList(), onPlay = { store.play(songs, at); onClose() }) }, onClose) { store.title(it) }
}
/** Listeners as people say it: 1,2 млн. */
internal fun people(count: Int): String {
    fun part(value: Double) = String.format(java.util.Locale(chatLang()), if (value < 10) "%.1f" else "%.0f", value).removeSuffix(",0").removeSuffix(".0")
    return when { count >= 1_000_000 -> part(count / 1e6) + tr(" млн", "M", " млн"); count >= 1_000 -> part(count / 1e3) + tr(" тыс.", "K", " мың"); else -> "$count" }
}
/** "95 альбомов": the word agrees with the number. */
internal fun albumsOf(count: Int): String {
    val word = when { count % 100 in 11..14 -> "альбомов"; count % 10 == 1 -> "альбом"; count % 10 in 2..4 -> "альбома"; else -> "альбомов" }
    return tr("$count $word", if (count == 1) "1 album" else "$count albums", "$count альбом")
}
/** Hands the card of a musician to another app as a link to the site. */
private fun shareArtist(context: android.content.Context, title: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, "$title\n$SITE/?place=play&view=listen&artist=${escape(title)}")
    try { context.startActivity(android.content.Intent.createChooser(send, title).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: android.content.ActivityNotFoundException) { }
}
/** The three dots of a song: the same menu that opens when it is held. */
@Composable
private fun MenuDots(menu: () -> HoldMenu?) {
    var open by remember { mutableStateOf(false) }
    RoundButton(Lucide.Dots, tr("Действия", "Actions", "Әрекеттер"), { open = true }, tint = LocalPalette.current.muted)
    if (open) menu()?.let { HoldSheet(it) { open = false } } ?: SideEffect { open = false }
}
private val PORTRAIT = androidx.compose.ui.BiasAlignment(0f, -.6f)
/** The card of a musician: a big photo that melts into the sheet, the name over it, what to play, the songs and who it is. [cover] gives the picture of a song when its file has one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArtistFace(now: ArtistCard?, problem: String?, name: String, onPlay: (List<Song>, Int) -> Unit, onLink: (String) -> Unit, onHeart: () -> Unit = {}, cover: @Composable (Song) -> Any? = { null }, menu: (List<Song>, Int) -> HoldMenu? = { _, _ -> null }, onClose: () -> Unit = {}, title: (Song) -> String = { it.title }) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    val context = LocalContext.current
    var whole by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    val loader = LocalPictures.current
    val photo = now?.image?.ifEmpty { null }
    val side = Modifier.padding(horizontal = 18.dp)
    Box(Modifier.fillMaxWidth().height(if (now != null && photo == null) 230.dp else 372.dp).clipToBounds()) {
        Box(Modifier.fillMaxSize().padding(bottom = 1.dp).background(Brush.linearGradient(listOf(lerp(p.elev, p.accent, .5f), lerp(p.elev, p.ok, .28f)))), Alignment.Center) {
            Text((now?.title ?: name).take(1).uppercase(), color = Color.White.copy(alpha = .4f), fontSize = 110.sp, lineHeight = 120.sp, fontWeight = FontWeight.Bold)
            if (photo != null && loader != null) AsyncImage(wire.picture(photo), null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = PORTRAIT)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .2f), .2f to Color.Transparent, .42f to Color.Transparent, .78f to p.elev.copy(alpha = .76f), .985f to p.elev, 1f to p.elev)))
        Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(44.dp, 4.dp).clip(CircleShape).background(SNOW.copy(alpha = .6f)))
        Box(Modifier.align(Alignment.TopEnd).padding(14.dp).size(44.dp).clip(CircleShape).background(NIGHT.copy(alpha = .5f)).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = tr("Закрыть", "Close", "Жабу") }, Alignment.Center) { Glyph(Icons.Close, 20.dp, SNOW) }
        Column(Modifier.align(Alignment.BottomStart).then(side)) {
            Text(now?.title ?: name, Modifier.semantics { heading() }, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val facts = if (now == null) emptyList() else listOfNotNull(if (now.fans > 0) people(now.fans) + tr(" слушателей", " listeners", " тыңдаушы") else null, if (now.albums > 0) albumsOf(now.albums) else null)
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), Modifier.padding(top = 5.dp), color = p.muted, fontSize = 15.sp, lineHeight = 20.sp)
        }
    }
    if (now == null && problem == null) Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { Spinner(28.dp) }
    problem?.let { Text(it, side.padding(top = 16.dp), color = p.danger, fontSize = 14.sp) }
    if (now == null) return
    if (now.agent) Column(side.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.danger.copy(alpha = .1f)).border(1.dp, p.danger.copy(alpha = .5f), RoundedCornerShape(14.dp)).padding(14.dp, 10.dp)) {
        Text(tr("Иностранный агент", "Foreign agent", "Шетелдік агент"), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
        Text(tr("В реестре Минюста России", "In the register of the Russian Ministry of Justice", "Ресей Әділет министрлігінің тізілімінде"), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
    if (now.genres.isNotEmpty()) FlowRow(side.padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        for (genre in now.genres.take(4)) Text(genre, Modifier.border(1.dp, p.line, CircleShape).padding(horizontal = 14.dp, vertical = 7.dp), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
    }
    Row(side.padding(top = 18.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val some = now.songs.isNotEmpty()
        val touch = remember { MutableInteractionSource() }
        Row(Modifier.weight(1f).height(52.dp).springy(touch, .97f).graphicsLayer { alpha = if (some) 1f else .45f }.clip(CircleShape).background(p.accent).clickable(touch, ripple(), some, role = Role.Button) { onPlay(now.songs, 0) }, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Glyph(Lucide.PlayFull, 18.dp, p.accentFg)
            Text(tr("Слушать", "Play", "Тыңдау"), color = p.accentFg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        @Composable fun round(icon: ImageVector, label: String, tint: Color, on: Boolean, act: () -> Unit) {
            val press = remember { MutableInteractionSource() }
            Box(Modifier.size(52.dp).springy(press, .88f).graphicsLayer { alpha = if (on) 1f else .45f }.clip(CircleShape).border(1.dp, p.line, CircleShape).clickable(press, ripple(), on, role = Role.Button, onClick = act).semantics { contentDescription = label }, Alignment.Center) { MorphGlyph(icon, 21.dp, tint) }
        }
        round(Lucide.Shuffle, tr("Вперемешку", "Shuffle", "Араластыру"), p.fg, now.songs.size > 1) { onPlay(now.songs.shuffled(), 0) }
        if (now.liked != null) round(if (now.liked) Lucide.HeartFull else Lucide.Heart, if (now.liked) tr("Убрать из любимых", "Remove from favourites", "Сүйіктілерден алып тастау") else tr("Любимый исполнитель", "Favourite artist", "Сүйікті орындаушы"), if (now.liked) p.danger else p.fg, true, onHeart)
        round(Lucide.ShareAll, tr("Поделиться", "Share", "Бөлісу"), p.fg, true) { shareArtist(context, now.title) }
    }
    if (now.songs.isNotEmpty()) {
        Row(side.padding(top = 20.dp).fillMaxWidth().heightIn(min = 44.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(tr("Популярные треки", "Popular tracks", "Танымал тректер"), Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
            if (now.songs.size > FIRST_SONGS) Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { all = !all }.padding(start = 10.dp, top = 11.dp, bottom = 11.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { Text(if (all) tr("Свернуть", "Less", "Жию") else tr("Все", "All", "Барлығы"), color = p.accentText, fontSize = 15.sp, fontWeight = FontWeight.Medium); Glyph(Lucide.Next, 15.dp, p.accentText) }
        }
        now.songs.take(if (all) 200 else FIRST_SONGS).forEachIndexed { at, song ->
            val deeds = { menu(now.songs, at) }
            Row(Modifier.padding(horizontal = 10.dp).fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(16.dp)).holds(deeds) { onPlay(now.songs, at) }.padding(start = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${at + 1}", Modifier.width(22.dp), color = p.muted, fontSize = 15.sp, textAlign = TextAlign.Center)
                Box(Modifier.padding(start = 10.dp).size(56.dp).clip(RoundedCornerShape(12.dp)).background(p.soft), Alignment.Center) {
                    Glyph(Lucide.Music, 21.dp, p.faint)
                    val own = cover(song)
                    if (own != null) AsyncImage(own, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else if (photo != null && loader != null) AsyncImage(wire.picture(photo), null, loader, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = PORTRAIT)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(title(song), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(song.album.ifEmpty { song.artist.ifEmpty { now.title } }, song.year.takeIf { it > 0 }?.toString()).joinToString(" · "), Modifier.padding(top = 2.dp), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (song.seconds > 0) Text(songClock(song.seconds * 1000L), color = p.muted, fontSize = 14.sp)
                MenuDots(deeds)
            }
        }
    }
    val story = now.text.ifEmpty { now.line }
    if (story.isNotEmpty()) Column(side.padding(top = 18.dp).fillMaxWidth().border(1.dp, p.line, RoundedCornerShape(20.dp)).padding(18.dp, 16.dp)) {
        Text(tr("Об исполнителе", "About the artist", "Орындаушы туралы"), Modifier.semantics { heading() }, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        val long = story.length > 220
        Text(story, Modifier.padding(top = 7.dp), color = p.muted, fontSize = 15.sp, lineHeight = 22.sp, maxLines = if (long && !whole) 4 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        if (long || now.url.isNotEmpty()) Row(Modifier.padding(top = 3.dp), Arrangement.spacedBy(22.dp)) {
            if (long) Text(if (whole) tr("Свернуть", "Less", "Жию") else tr("Читать дальше", "Read more", "Толығырақ"), Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { whole = !whole }.padding(vertical = 12.dp), color = p.accentText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (now.url.isNotEmpty()) Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onLink(now.url) }.padding(vertical = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Text(if ("deezer.com" in now.url) "Deezer" else if ("discogs.com" in now.url) "Discogs" else tr("Википедия", "Wikipedia", "Уикипедия"), color = p.muted, fontSize = 15.sp)
                Glyph(Lucide.Away, 15.dp, p.muted)
            }
        }
    }
}
private const val FIRST_SONGS = 5

/** Phones of many makers stop music and messages to save the battery; the person can let the app go on. */
internal object Battery {
    fun free(context: android.content.Context) = context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false
    /** The list of Android: the person finds the app there and allows it. */
    fun ask(context: android.content.Context) {
        val own = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))
        for (intent in listOf(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), own)) try { context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: android.content.ActivityNotFoundException) { }
    }
}
