package space.vvvion.app

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
import java.io.File

/** What is known about a picture or a video of a chat, so that a message keeps its size when it scrolls back. */
private class Shot(val ratio: Float, val seconds: Int = 0, val frame: Bitmap? = null)
private val shots = object : LinkedHashMap<String, Shot>(64, .75f, true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Shot>?) = size > 160 }

/** The size of one picture in a message: whole if it can be, never a narrow strip and never taller than the screen. */
internal fun shotSize(ratio: Float, widest: Float = 268f, tallest: Float = 380f): Pair<Float, Float> {
    val shape = ratio.coerceIn(.5f, 2.2f)
    val width = minOf(widest, tallest * shape)
    return width to width / shape
}
/** How many pictures stand in every row of an album. */
internal fun albumRows(count: Int): List<Int> = when (count) { 0 -> emptyList(); 1 -> listOf(1); 2 -> listOf(2); 3 -> listOf(1, 2); 4 -> listOf(2, 2); 5 -> listOf(2, 3); 6 -> listOf(3, 3); 7 -> listOf(2, 2, 3); 8 -> listOf(2, 3, 3); 9 -> listOf(3, 3, 3); else -> listOf(2, 2, 3, 3) }

internal fun remoteAddress(wire: ChatWire, file: ChatFile) = wire.picture(file.url ?: "/api/mobile/v1/circle/file?id=${file.id}")
internal fun fileAddress(wire: ChatWire, file: ChatFile): Any = file.local?.let(::File) ?: remoteAddress(wire, file)

private const val ALBUM = 280
/** Pictures and videos of a message: one in its own shape, several as an album. */
@Composable
internal fun Shots(store: RoomStore, row: Message, files: List<ChatFile>, bare: Boolean, stamp: @Composable () -> Unit) {
    val context = LocalContext.current
    val wire = LocalWire.current
    var picture by remember { mutableStateOf<Int?>(null) }
    var video by remember { mutableStateOf<ChatFile?>(null) }
    val pictures = files.filter { it.picture }
    fun open(file: ChatFile) { if (file.video) video = file else picture = pictures.indexOf(file) }
    val sending: (ChatFile) -> Float? = { file -> if (row.local && row.sending != null && row.files.indexOf(file) >= row.sendingFile) if (row.files.indexOf(file) == row.sendingFile) row.sending else 0f else null }
    Box {
        if (files.size == 1) {
            val file = files[0]
            var ratio by remember(file.id) { mutableFloatStateOf(shots[file.id]?.ratio ?: if (file.video) 1.4f else .8f) }
            val (width, height) = shotSize(ratio)
            ShotTile(file, Modifier.size(width.dp, height.dp).clip(RoundedCornerShape(if (bare) 18.dp else 14.dp)), sending(file), row.waiting, { store.discard(row) }, { ratio = it }, null) { open(file) }
        } else Column(Modifier.width(ALBUM.dp).clip(RoundedCornerShape(if (bare) 18.dp else 14.dp)), Arrangement.spacedBy(3.dp)) {
            var from = 0
            for (count in albumRows(files.size)) {
                val line = files.subList(from, minOf(files.size, from + count))
                from += count
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { for (file in line) ShotTile(file, Modifier.weight(1f).height((ALBUM / count * when (count) { 1 -> .62f; 2 -> 1f; else -> 1.12f }).dp), sending(file), row.waiting, { store.discard(row) }, { }, null) { open(file) } }
            }
        }
        if (bare) Box(Modifier.align(Alignment.BottomEnd).padding(7.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)).padding(horizontal = 8.dp, vertical = 1.dp)) { stamp() }
    }
    picture?.let { first -> FullPicture(pictures.map { fileAddress(wire, it) }, first, { at -> store.scope.launch { save(context, wire, pictures[at]) } }) { picture = null } }
    video?.let { file -> VideoScreen(file, { store.scope.launch { save(context, wire, file) } }) { video = null } }
}

@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ShotTile(file: ChatFile, modifier: Modifier, sending: Float?, waiting: Boolean, onStop: () -> Unit, onRatio: (Float) -> Unit, onTwice: (() -> Unit)? = null, onOpen: () -> Unit) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    val pictures = LocalPictures.current
    var ready by remember(file.id) { mutableStateOf(false) }
    Box(modifier.background(p.soft).combinedClickable(role = Role.Image, onClickLabel = tr("Открыть", "Open", "Ашу"), onDoubleClick = onTwice, onClick = onOpen).semantics { contentDescription = file.name }, Alignment.Center) {
        if (file.video) {
            val shot by produceState(shots[file.id]?.takeIf { it.frame != null }, file.id) { if (value == null) value = readFrame(wire, file)?.also { shots[file.id] = it; onRatio(it.ratio) } }
            val frame = shot?.frame
            if (frame != null) Image(remember(frame) { frame.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(p.accent.copy(alpha = .28f), p.ok.copy(alpha = .16f)))))
            if (sending == null) Box(Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)), Alignment.Center) { Glyph(Icons.Play, 25.dp, Color.White) }
            Text(listOf(shot?.seconds?.takeIf { it > 0 }?.let(::duration).orEmpty(), sizeText(file.size)).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.align(Alignment.TopStart).padding(7.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)).padding(horizontal = 8.dp, vertical = 2.dp), color = Color.White, fontSize = 11.5.sp, lineHeight = 15.sp)
        } else {
            if (pictures != null) AsyncImage(fileAddress(wire, file), null, pictures, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { done ->
                ready = true
                val size = done.painter.intrinsicSize
                if (size.width > 0 && size.height > 0) { val ratio = size.width / size.height; shots[file.id] = Shot(ratio); onRatio(ratio) }
            }, onError = { ready = true })
            if (!ready && sending == null) Spinner(26.dp)
        }
        if (sending != null) Ring(sending, waiting, onStop)
    }
}

/** The first frame, the shape and the length of a video. Only the needed bytes are read. */
private suspend fun readFrame(wire: ChatWire, file: ChatFile): Shot? = withContext(Dispatchers.IO) {
    val reader = MediaMetadataRetriever()
    try {
        if (file.local != null) reader.setDataSource(file.local) else reader.setDataSource(remoteAddress(wire, file), wire.headers())
        val turned = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?.let { it % 180 != 0 } == true
        val width = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toFloatOrNull() ?: 16f
        val height = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toFloatOrNull() ?: 9f
        val raw = reader.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        val frame = raw?.let { val scale = minOf(1f, 720f / maxOf(it.width, it.height)); if (scale < 1f) Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1), (it.height * scale).toInt().coerceAtLeast(1), true) else it }
        Shot(if (turned) height / width else width / height, ((reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000).toInt(), frame)
    } catch (_: RuntimeException) { null } catch (_: java.io.IOException) { null } finally { try { reader.release() } catch (_: Exception) { } }
}

internal suspend fun save(context: android.content.Context, wire: ChatWire, file: ChatFile) = try {
    val ok = ChatFiles.save(context, ChatFiles.get(context, wire, file), file)
    context.toast(if (ok) if (file.picture || file.video) tr("Сохранено в галерею", "Saved to the gallery", "Галереяға сақталды") else tr("Файл в папке «Загрузки»", "Saved to Downloads", "Файл «Жүктеулер» қалтасында") else tr("Не удалось сохранить", "Could not save", "Сақтау мүмкін болмады"))
} catch (error: WireError) { context.toast(error.message.orEmpty()) }

@Composable
internal fun Ring(ratio: Float?, waiting: Boolean, onStop: () -> Unit) = Box(Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).clickable(role = Role.Button, onClick = onStop).semantics { contentDescription = tr("Остановить загрузку", "Stop the upload", "Жүктеуді тоқтату") }, Alignment.Center) {
    if (waiting || ratio == null || ratio <= 0f || ratio >= 1f) CircularProgressIndicator(Modifier.size(40.dp), Color.White, 2.dp) else CircularProgressIndicator({ ratio }, Modifier.size(40.dp), Color.White, 2.dp, Color.White.copy(alpha = .2f))
    Glyph(Icons.Close, 16.dp, Color.White)
}

/** A video over the whole screen. It plays while it loads. */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoScreen(file: ChatFile, onSave: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val wire = LocalWire.current
    val voice = LocalVoice.current
    var ratio by remember { mutableFloatStateOf(shots[file.id]?.ratio ?: 1.78f) }
    var playing by remember { mutableStateOf(true) }
    var waiting by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var at by remember { mutableFloatStateOf(0f) }
    var total by remember { mutableFloatStateOf(0f) }
    var tools by remember { mutableStateOf(true) }
    val player = remember {
        voice.stop()
        val source = (if (file.url != null) wire.siteClient else wire.client)?.let { DefaultDataSource.Factory(context, OkHttpDataSource.Factory(it)) } ?: DefaultDataSource.Factory(context)
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(source)).setHandleAudioBecomingNoisy(true).build().apply {
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(size: VideoSize) { if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height }
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) { waiting = state == Player.STATE_BUFFERING; if (state == Player.STATE_ENDED) tools = true }
                override fun onPlayerError(error: PlaybackException) { failed = true; waiting = false }
            })
            setMediaItem(MediaItem.fromUri(file.local?.let { Uri.fromFile(File(it)) } ?: Uri.parse(remoteAddress(wire, file))))
            prepare()
            play()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player) { while (true) { at = player.currentPosition / 1000f; total = (player.duration.takeIf { it > 0 } ?: 0) / 1000f; delay(200) } }
    LaunchedEffect(tools, playing) { if (tools && playing) { delay(3_000); tools = false } }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures(onTap = { tools = !tools }) }, Alignment.Center) {
            AndroidView({ view -> TextureView(view).apply { surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                private var surface: Surface? = null
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) { surface = Surface(texture).also(player::setVideoSurface) }
                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) { }
                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) { }
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { player.clearVideoSurface(surface); surface?.release(); surface = null; return true }
            } } }, Modifier.aspectRatio(ratio.coerceIn(.3f, 4f)))
            if (failed) Text(tr("Видео не открылось. Сохраните его и откройте в другом приложении.", "The video did not open. Save it and open it in another app.", "Бейне ашылмады. Сақтап, басқа қолданбада ашыңыз."), Modifier.padding(32.dp), color = Color.White)
            else if (waiting) Spinner(44.dp, Color.White)
            if (tools || !playing) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .65f), Color.Transparent))).safeDrawingPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(Icons.Close, tr("Закрыть", "Close", "Жабу"), onClose, tint = Color.White)
                    Text(file.name, Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    RoundButton(Icons.Save, tr("Сохранить", "Save", "Сақтау"), onSave, tint = Color.White)
                }
                if (!waiting && !failed) Box(Modifier.size(68.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)).clickable(role = Role.Button) { if (playing) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }
                    .semantics { contentDescription = if (playing) tr("Пауза", "Pause", "Кідірту") else tr("Смотреть", "Play", "Көру") }, Alignment.Center) { Glyph(if (playing) Icons.Pause else Icons.Play, 32.dp, Color.White) }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .65f)))).safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Text(duration(at.toInt()), color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    Slider(at.coerceIn(0f, maxOf(total, .1f)), { at = it; player.seekTo((it * 1000).toLong()) }, Modifier.weight(1f), valueRange = 0f..maxOf(total, .1f), colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = .3f)))
                    Text(duration(total.toInt()), color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

/** A song in a chat: a cover, the name and a line to seek. It is not a voice message and has no transcript. */
@Composable
internal fun MusicCard(store: RoomStore, file: ChatFile, row: Message) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val voice = LocalVoice.current
    var ready by remember(file.id) { mutableStateOf<File?>(null) }
    var loading by remember(file.id) { mutableStateOf<Float?>(null) }
    val on = voice.playing == file.id
    val part = if (on && voice.total > 0) (voice.at / voice.total).coerceIn(0f, 1f) else 0f
    fun play(from: Float = 0f) { store.scope.launch {
        val here = ready ?: run { loading = 0f; try { ChatFiles.get(context, wire, file) { loading = it }.also { ready = it } } catch (error: WireError) { context.toast(error.message.orEmpty()); null } finally { loading = null } } ?: return@launch
        voice.toggle(file.id, here, from)
    } }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(17.dp)).background(Brush.linearGradient(listOf(p.accent, p.ok))).clickable(!row.local || file.local != null, role = Role.Button) { play() }
            .semantics { contentDescription = (if (on && !voice.paused) tr("Пауза", "Pause", "Кідірту") else tr("Слушать", "Play", "Тыңдау")) + ": " + file.name }, Alignment.Center) {
            val load = loading
            if (load != null) { if (load > 0f) CircularProgressIndicator({ load }, Modifier.size(30.dp), p.accentFg, 2.5.dp, p.accentFg.copy(alpha = .25f)) else Spinner(28.dp, p.accentFg) } else Glyph(if (on && !voice.paused) Icons.Pause else Icons.Play, 25.dp, p.accentFg)
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(file.name.substringBeforeLast('.'), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (on) Box(Modifier.fillMaxWidth().height(18.dp).pointerInput(file.id) { detectTapGestures { voice.seek(file.id, it.x / size.width * voice.total) } }, Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(p.hair)) { Box(Modifier.fillMaxWidth(part).fillMaxHeight().clip(CircleShape).background(p.accent)) }
            }
            Text(if (on) "${duration(voice.at.toInt())} / ${duration(voice.total.toInt())}" else listOf(tr("Музыка", "Music", "Музыка"), file.extension.uppercase(), sizeText(file.size)).filter { it.isNotEmpty() }.joinToString(" · "), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (!row.local) RoundButton(Icons.Save, tr("Скачать", "Download", "Жүктеу") + ": " + file.name, { store.scope.launch { save(context, wire, file) } })
    }
}
