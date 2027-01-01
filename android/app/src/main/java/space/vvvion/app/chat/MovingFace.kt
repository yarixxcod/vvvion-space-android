package space.vvvion.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

private val MOVES = Regex("^(?:https://(?:www\\.|rus\\.)?vvvion\\.space)?/api/avatar/[\\w-]{1,128}\\?v=\\d{13}1$")
/** The address of the clip when the photo moves: the site says so by a 1 after the time of its saving. Null: an ordinary photo. */
internal fun faceClip(image: String?): String? = image?.takeIf { MOVES.matches(it) }?.let { "$it&play=1" }
internal fun movingMime(mime: String) = mime == "image/gif" || mime.startsWith("video/")
/** From this size on a moving photo plays by itself; smaller faces stay still unless the place asks for it. */
internal const val FACE_PLAYS = 80
private const val FACES_KEPT = 30

/** Each clip is read from the network once and then lies on the phone. */
private suspend fun clipFile(context: Context, wire: ChatWire, clip: String): File? = try {
    val folder = File(context.cacheDir, "faces").apply { mkdirs() }
    val file = File(folder, clip.replace(Regex("[^A-Za-z0-9]"), "_").takeLast(120) + ".mp4")
    if (file.length() > 0) file.setLastModified(System.currentTimeMillis()) else {
        val part = File(folder, "${System.nanoTime()}.part")
        try { wire.fetch(wire.picture(clip), part); if (part.length() <= 0 || !part.renameTo(file)) part.delete() } finally { if (part.exists() && !file.exists()) part.delete() }
        withContext(Dispatchers.IO) { folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(FACES_KEPT)?.forEach { it.delete() } }
    }
    file.takeIf { it.length() > 0 }
} catch (_: WireError) { null }

/** A silent loop over the still photo. Nothing is drawn until the first frame is there, so the photo is seen meanwhile. */
@Composable
internal fun MovingFace(clip: String, size: Dp) {
    val context = LocalContext.current
    val wire = LocalWire.current
    val shown = LocalShown.current
    if (remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }) return
    val file by produceState<File?>(null, clip) { value = clipFile(context, wire, clip) }
    val ready = file ?: return
    var drawn by remember(ready) { mutableStateOf(false) }
    var failed by remember(ready) { mutableStateOf(false) }
    if (failed) return
    val player = remember(ready) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            trackSelectionParameters = TrackSelectionParameters.Builder(context).setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { drawn = true }
                override fun onPlayerError(error: PlaybackException) { failed = true; ready.delete() }
            })
            setMediaItem(MediaItem.fromUri(Uri.fromFile(ready)))
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, shown) { if (shown) player.play() else player.pause() }
    Screen(player, Modifier.requiredSize(size).alpha(if (drawn) 1f else 0f))
}

/** The first seconds of a film without its sound, as they are: a minute of video is not sent for ten seconds of a face. Null: this phone could not cut it. */
internal suspend fun filmStart(source: File, into: File, seconds: Int = 10): File? = withContext(Dispatchers.IO) {
    val reader = MediaExtractor()
    var writer: MediaMuxer? = null
    try {
        reader.setDataSource(source.path)
        val track = (0 until reader.trackCount).firstOrNull { reader.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: return@withContext null
        val format = reader.getTrackFormat(track)
        reader.selectTrack(track)
        val out = MediaMuxer(into.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { writer = it }
        val to = out.addTrack(format)
        if (format.containsKey(MediaFormat.KEY_ROTATION)) out.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION))
        out.start()
        val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(1 shl 20, 32 shl 20) else 8 shl 20
        val buffer = ByteBuffer.allocate(size)
        val info = MediaCodec.BufferInfo()
        var first = -1L
        while (true) {
            val count = reader.readSampleData(buffer, 0)
            if (count < 0) break
            val at = reader.sampleTime
            if (first < 0) first = at
            if (at - first > seconds * 1_000_000L) break
            info.set(0, count, maxOf(0, at - first), if (reader.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            out.writeSampleData(to, buffer, info)
            reader.advance()
        }
        out.stop()
        into.takeIf { first >= 0 && it.length() > 0 }
    } catch (_: Exception) { into.delete(); null } finally { reader.release(); try { writer?.release() } catch (_: RuntimeException) { } }
}
