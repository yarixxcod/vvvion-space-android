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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    val size by animateDpAsState(if (heard) 272.dp else 212.dp, label = "round")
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

/** Films at once, up to a minute. "Send" sends right away. */
@SuppressLint("MissingPermission")   // The caller has asked for the camera and the microphone.
@Composable
internal fun RoundRecorder(owner: LifecycleOwner, onSend: (Picked) -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val voice = LocalVoice.current
    var front by remember { mutableStateOf(true) }
    var both by remember { mutableStateOf(false) }
    var seconds by remember { mutableFloatStateOf(0f) }
    var filming by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val job = remember { Filming() }
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FILL_CENTER } }
    fun finish(send: Boolean) { job.send = send; job.recording?.stop() ?: onClose(); if (!send) onClose() }

    DisposableEffect(front) {
        var gone = false
        voice.stop()
        seconds = 0f
        filming = false
        val file = File(ChatFiles.folder(context, "out"), "${System.nanoTime()}-circle.mp4")
        val ready = ProcessCameraProvider.getInstance(context)
        ready.addListener({
            if (gone) return@addListener
            try {
                val camera = ready.get()
                val face = camera.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                both = face && camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).setTargetVideoEncodingBitRate(1_100_000).build()
                val film = VideoCapture.withOutput(recorder)
                camera.unbindAll()
                camera.bindToLifecycle(owner, if (front && face) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, preview, film)
                job.recording = recorder.prepareRecording(context, FileOutputOptions.Builder(file).setDurationLimitMillis(LIMIT * 1000L).build()).withAudioEnabled().start(ContextCompat.getMainExecutor(context)) { event ->
                    if (!gone) when (event) {
                        is VideoRecordEvent.Start -> filming = true
                        is VideoRecordEvent.Status -> seconds = event.recordingStats.recordedDurationNanos / 1e9f
                        is VideoRecordEvent.Finalize -> {
                            job.recording = null
                            filming = false
                            val length = event.recordingStats.recordedDurationNanos / 1e9f
                            val whole = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED || event.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE
                            when {
                                !whole || file.length() == 0L -> { failed = true; file.delete() }
                                length < .8f -> { file.delete(); context.toast(tr("Запись слишком короткая", "Recording is too short", "Жазба тым қысқа")); onClose() }
                                // A full minute goes out only when the person says so.
                                job.send -> { onSend(Picked(file, roundName(length), "video/mp4")); onClose() }
                                else -> job.done = Picked(file, roundName(length), "video/mp4")
                            }
                        }
                        else -> Unit
                    }
                }
            } catch (_: Exception) { failed = true }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            gone = true
            job.recording?.stop()
            job.recording = null
            if (!job.send) file.delete()
            if (ready.isDone) try { ready.get().unbindAll() } catch (_: Exception) { }
        }
    }
    Dialog({ finish(false) }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(p.bg.copy(alpha = .93f)).safeDrawingPadding(), Arrangement.Center, Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth(.84f).widthIn(max = 360.dp).aspectRatio(1f).clip(CircleShape).background(p.soft), Alignment.Center) {
                if (failed) Text(tr("Камера не включилась. Закройте другие приложения с камерой и попробуйте ещё раз.", "The camera did not start. Close other apps that use it and try again.", "Камера қосылмады. Камераны қолданып тұрған қолданбаларды жауып, қайталаңыз."), Modifier.padding(40.dp), color = p.fg, fontSize = 15.sp, lineHeight = 21.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                else { AndroidView({ view }, Modifier.fillMaxSize()); if (!filming && job.done == null) Spinner(36.dp, Color.White); Arc(seconds / LIMIT, Color(0xFFFF4D5E), 4.dp) }
            }
            Row(Modifier.padding(vertical = 22.dp).height(24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (filming) Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFFF4D5E)))
                if (!failed) Text("${duration(seconds.toInt())} / ${duration(LIMIT)}", color = p.fg, fontFamily = FontFamily.Monospace)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                IsleButton(Icons.Trash, tr("Удалить", "Discard", "Жою"), { finish(false) })
                if (both && filming) IsleButton(Icons.Again, tr("Другая камера, запись начнётся заново", "The other camera, recording starts over", "Басқа камера, жазу қайта басталады"), { job.send = false; front = !front })
                val can = filming && seconds >= .8f || job.done != null
                Box(Modifier.size(66.dp).clip(CircleShape).background(if (can) p.accent else p.accent.copy(alpha = .4f)).clickable(can, role = Role.Button) { job.done?.let { onSend(it); job.send = true; onClose() } ?: finish(true) }
                    .semantics { contentDescription = tr("Отправить", "Send", "Жіберу") }, Alignment.Center) { Glyph(Icons.Send, 27.dp, p.accentFg) }
            }
        }
    }
}
private class Filming { var recording: Recording? = null; var send = false; var done by mutableStateOf<Picked?>(null) }
