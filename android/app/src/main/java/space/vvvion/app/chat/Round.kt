package space.vvvion.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.ExperimentalPersistentRecording
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import java.io.File

/** Whether the chats are what the person sees now: nothing plays by itself behind another screen. */
internal val LocalShown = compositionLocalOf { true }

private val ROUND = Regex("^circle(?:-(\\d{1,2}))?\\.(?:webm|mp4)$", RegexOption.IGNORE_CASE)
private const val LIMIT = 60
/** A round video message: the site marks it by the name, "circle-23.mp4" is 23 seconds long. */
internal val ChatFile.round get() = video && ROUND.matches(name)
internal fun roundSeconds(name: String) = ROUND.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0
internal fun roundName(seconds: Float) = "circle-${Math.round(seconds).coerceIn(1, LIMIT)}.mp4"

/** The one circle that is heard. */
private var loud by mutableStateOf<String?>(null)

@Composable
internal fun Arc(part: Float, tint: Color, width: Dp = 3.5.dp, modifier: Modifier = Modifier.fillMaxSize()) = Canvas(modifier) {
    val line = width.toPx()
    val box = Size(size.width - line, size.height - line)
    drawArc(Color.White.copy(alpha = .25f), 0f, 360f, false, Offset(line / 2, line / 2), box, style = Stroke(line))
    drawArc(tint, -90f, 360f * part.coerceIn(0f, 1f), false, Offset(line / 2, line / 2), box, style = Stroke(line, cap = StrokeCap.Round))
}

/** A video that fills its box and gives the surface back in time. */
@Composable
internal fun Screen(player: Player, modifier: Modifier) = AndroidView({ view -> TextureView(view).apply { surfaceTextureListener = object : TextureView.SurfaceTextureListener {
    private var surface: Surface? = null
    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) { surface = Surface(texture).also(player::setVideoSurface) }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) { }
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) { }
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { player.clearVideoSurface(surface); surface?.release(); surface = null; return true }
} } }, modifier)

/** What tells a film from a photo in a grid of small pictures: the play sign, and for a round message its length too. */
@Composable
internal fun BoxScope.FilmMark(file: ChatFile) {
    Box(Modifier.align(Alignment.Center).size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Glyph(Icons.Play, 19.dp, Color.White) }
    val length = if (file.round) roundSeconds(file.name) else 0
    if (length > 0) Text(duration(length), Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 7.dp, vertical = 1.dp), color = Color.White, fontSize = 11.sp, lineHeight = 15.sp)
}

/** Plays silently while it is on the screen; a tap starts it again with sound. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RoundNote(store: RoomStore, file: ChatFile, row: Message, onLong: () -> Unit, stamp: @Composable () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val wire = LocalWire.current
    val voice = LocalVoice.current
    val shown = LocalShown.current
    val sending = if (row.local) row.sending else null
    var asked by remember(file.id) { mutableStateOf(file.local != null || file.size < 12_000_000) }
    var failed by remember(file.id) { mutableStateOf(false) }
    val here by produceState<File?>(null, file.id, asked, failed) { if (asked && !failed) value = try { ChatFiles.get(context, wire, file) } catch (_: WireError) { failed = true; null } }
    val heard = loud == file.id
    var ratio by remember(file.id) { mutableFloatStateOf(1f) }
    var playing by remember(file.id) { mutableStateOf(false) }
    var at by remember(file.id) { mutableFloatStateOf(0f) }
    var total by remember(file.id) { mutableFloatStateOf(roundSeconds(file.name).toFloat()) }
    val size by animateDpAsState(if (heard) 272.dp else 212.dp, androidx.compose.animation.core.spring(.7f, 420f), label = "round")
    val player = here?.let { ready -> remember(ready) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(size: VideoSize) { if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height }
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && loud == file.id) loud = null }
                override fun onPlayerError(error: PlaybackException) { failed = true }
            })
            setMediaItem(MediaItem.fromUri(Uri.fromFile(ready)))
            prepare()
        }
    } }
    DisposableEffect(player) { onDispose { player?.release(); if (loud == file.id) loud = null } }
    LaunchedEffect(player, heard, shown) {
        val it = player ?: return@LaunchedEffect
        if (!shown) { it.pause(); if (heard) loud = null; return@LaunchedEffect }
        it.volume = if (heard) 1f else 0f
        it.repeatMode = if (heard) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        if (heard) { voice.stop(); it.seekTo(0) } else if (it.playbackState == Player.STATE_ENDED) it.seekTo(0)
        it.play()
    }
    LaunchedEffect(player, heard) { while (heard && player != null) { at = player.currentPosition / 1000f; if (player.duration > 0) total = player.duration / 1000f; delay(60) } }
    Column(horizontalAlignment = if (row.mine) Alignment.End else Alignment.Start) {
        Box(Modifier.size(size).clip(CircleShape).background(p.soft).combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onLongClick = onLong) {
            when {
                sending != null -> Unit
                row.problem != null -> store.retry(row)
                failed -> failed = false
                !asked -> asked = true
                player == null -> Unit
                !heard -> loud = file.id
                player.isPlaying -> player.pause()
                else -> player.play()
            }
        }.semantics { contentDescription = tr("Видеосообщение, нажмите, чтобы слушать", "Video message, tap to hear it", "Бейнехабар, тыңдау үшін басыңыз") }, Alignment.Center) {
            if (player != null) Screen(player, if (ratio >= 1f) Modifier.requiredSize(size * ratio, size) else Modifier.requiredSize(size, size / ratio))
            else if (failed || !asked) Glyph(if (failed) Icons.Again else Icons.Save, 30.dp, p.accentText) else Spinner(30.dp)
            if (heard) Arc(if (total > 0) at / total else 0f, Color.White)
            if (heard && !playing && player != null) Box(Modifier.size(54.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)), Alignment.Center) { Glyph(Icons.Play, 26.dp, Color.White) }
            if (sending != null) Ring(sending, row.waiting) { store.discard(row) }
        }
        Row(Modifier.width(size).padding(horizontal = 10.dp, vertical = 2.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(duration((if (heard) maxOf(0f, total - at) else total).toInt()), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace)
            stamp()
        }
    }
}

/** One round message while it is filmed: held by the finger, or locked and filmed with free hands. */
internal class RoundTake {
    var on by mutableStateOf(false); private set
    var locked by mutableStateOf(false)
    var front by mutableStateOf(true)
    var both by mutableStateOf(false)
    var seconds by mutableFloatStateOf(0f)
    var filming by mutableStateOf(false)
    var failed by mutableStateOf(false)
    /** Filmed to the end of the minute and not sent yet. */ var done by mutableStateOf<Picked?>(null)
    var recording: Recording? = null
    var keep = false
    fun start() { recording = null; keep = false; done = null; failed = false; filming = false; seconds = 0f; locked = false; front = true; on = true }
    fun cancel() { keep = false; on = false }
    /** True: the message goes out as soon as the camera has written its last frame. */
    fun finish(onSend: (Picked) -> Unit): Boolean {
        val ready = done
        if (ready != null) { keep = true; onSend(ready); on = false; return true }
        if (!filming || seconds < .8f) { cancel(); return false }
        keep = true
        recording?.stop()
        return true
    }
    fun end() { on = false }
}

/** The big circle over the messages. The camera can be turned while it films, the recording goes on. */
@androidx.annotation.OptIn(ExperimentalPersistentRecording::class)
@SuppressLint("MissingPermission")   // The caller has asked for the camera and the microphone.
@Composable
internal fun RoundStage(take: RoundTake, owner: LifecycleOwner, onSend: (Picked) -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val voice = LocalVoice.current
    val shown = LocalShown.current
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val film = remember { VideoCapture.withOutput(Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).setTargetVideoEncodingBitRate(1_100_000).build()) }
    val file = remember { File(ChatFiles.folder(context, "out"), "${System.nanoTime()}-circle.mp4") }
    var camera by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var gone by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        voice.stop()
        val ready = ProcessCameraProvider.getInstance(context)
        ready.addListener({ if (!gone) try { camera = ready.get() } catch (_: Exception) { take.failed = true } }, ContextCompat.getMainExecutor(context))
        onDispose {
            gone = true
            take.recording?.stop()
            take.recording = null
            if (!take.keep) file.delete()
            try { camera?.unbindAll() } catch (_: Exception) { }
        }
    }
    LaunchedEffect(camera, take.front) {
        val ready = camera ?: return@LaunchedEffect
        try {
            val face = ready.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
            take.both = face && ready.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
            ready.unbindAll()
            ready.bindToLifecycle(owner, if (take.front && face) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }, film)
            if (take.recording != null || take.done != null) return@LaunchedEffect
            take.recording = film.output.prepareRecording(context, FileOutputOptions.Builder(file).setDurationLimitMillis(LIMIT * 1000L).build()).withAudioEnabled().asPersistentRecording().start(ContextCompat.getMainExecutor(context)) { event ->
                if (!gone) when (event) {
                    is VideoRecordEvent.Start -> take.filming = true
                    is VideoRecordEvent.Status -> take.seconds = event.recordingStats.recordedDurationNanos / 1e9f
                    is VideoRecordEvent.Finalize -> {
                        take.recording = null
                        take.filming = false
                        if (event.hasError()) android.util.Log.w("VVRound", "finalize ${event.error}", event.cause)
                        val length = event.recordingStats.recordedDurationNanos / 1e9f
                        val whole = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED || event.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
                        val ready = Picked(file, roundName(length), "video/mp4")
                        when {
                            !whole || file.length() == 0L -> { take.failed = true; take.keep = false }
                            take.keep -> { onSend(ready); take.end() }
                            // A full minute goes out only when the person says so.
                            else -> { take.done = ready; take.locked = true }
                        }
                    }
                    else -> Unit
                }
            }
        } catch (error: Exception) { android.util.Log.w("VVRound", "camera", error); take.failed = true }
    }
    // Another app or a locked screen: what was filmed waits for the person.
    LaunchedEffect(shown) { if (!shown && take.filming) take.recording?.stop() }
    val grow = remember { androidx.compose.animation.core.Animatable(.55f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, androidx.compose.animation.core.spring(.62f, 340f)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(p.bg.copy(alpha = .88f)).clickable(remember { MutableInteractionSource() }, null) { }, Alignment.Center) {
        val side = minOf(maxWidth * .84f, maxHeight * .84f, 360.dp)
        Box(Modifier.size(side).graphicsLayer { scaleX = grow.value; scaleY = grow.value }.clip(CircleShape).background(p.soft), Alignment.Center) {
            if (take.failed) Text(tr("Камера не включилась. Закройте другие приложения с камерой и попробуйте ещё раз.", "The camera did not start. Close other apps that use it and try again.", "Камера қосылмады. Камераны қолданып тұрған қолданбаларды жауып, қайталаңыз."), Modifier.padding(40.dp), color = p.fg, fontSize = 15.sp, lineHeight = 21.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            else { AndroidView({ view }, Modifier.fillMaxSize()); if (!take.filming && take.done == null) Spinner(36.dp, Color.White); Arc(take.seconds / LIMIT, Color(0xFFFF4D5E), 4.dp) }
        }
    }
}
