package space.vvvion.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.pow
import kotlin.math.sqrt

/** One voice message sounds at a time, whichever chat it is in. */
internal class VoicePlayback(private val scope: CoroutineScope) {
    var playing by mutableStateOf<String?>(null); private set
    var paused by mutableStateOf(false); private set
    /** Seconds from the beginning. */
    var at by mutableFloatStateOf(0f); private set
    var total by mutableFloatStateOf(0f); private set
    var speed by mutableFloatStateOf(1f); private set
    private var player: MediaPlayer? = null
    private var clock: Job? = null

    fun toggle(id: String, file: File, from: Float = 0f) {
        val now = player
        if (playing == id && now != null) {
            if (paused) { now.start(); applySpeed(now) } else now.pause()
            paused = !paused
            tick()
            return
        }
        stop()
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(file.path)
                prepare()
                setOnCompletionListener { stop() }
                if (from > 0) seekTo((from * 1000).toInt())
                start()
                applySpeed(this)
            }
            playing = id; paused = false
            total = (player?.duration ?: 0).coerceAtLeast(0) / 1000f
            tick()
        } catch (_: IOException) { stop() } catch (_: IllegalStateException) { stop() }
    }
    fun seek(id: String, seconds: Float) { if (playing == id) { player?.seekTo((seconds * 1000).toInt()); at = seconds } }
    fun nextSpeed() { speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }; player?.let { if (!paused && playing != null) applySpeed(it) } }
    private fun applySpeed(player: MediaPlayer) { try { player.playbackParams = player.playbackParams.setSpeed(speed) } catch (_: IllegalStateException) { } catch (_: IllegalArgumentException) { } }
    private fun tick() {
        clock?.cancel()
        clock = scope.launch { while (isActive && !paused) { val now = player ?: break; at = now.currentPosition / 1000f; delay(100) } }
    }
    fun stop() {
        clock?.cancel(); clock = null
        player?.run { try { release() } catch (_: RuntimeException) { } }
        player = null; playing = null; paused = false; at = 0f
    }
}

/** Records speech. Opus where Android can write it, AAC on older phones. */
internal class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var began = 0L
    val opus = Build.VERSION.SDK_INT >= 29
    val mime = if (opus) "audio/ogg" else "audio/mp4"
    val name = if (opus) "voice.ogg" else "voice.m4a"

    fun start(): Boolean {
        cancel()
        val target = File(ChatFiles.folder(context, "voice"), "${System.currentTimeMillis()}-$name")
        @Suppress("DEPRECATION")
        val made = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        return try {
            made.setAudioSource(MediaRecorder.AudioSource.MIC)
            if (opus && Build.VERSION.SDK_INT >= 29) { made.setOutputFormat(MediaRecorder.OutputFormat.OGG); made.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS); made.setAudioSamplingRate(48_000); made.setAudioEncodingBitRate(32_000) }
            else { made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); made.setAudioSamplingRate(44_100); made.setAudioEncodingBitRate(64_000) }
            made.setAudioChannels(1)
            made.setOutputFile(target.path)
            made.prepare()
            made.start()
            recorder = made; file = target; began = SystemClock.elapsedRealtime()
            true
        } catch (_: IOException) { made.release(); target.delete(); false } catch (_: RuntimeException) { made.release(); target.delete(); false }
    }
    val seconds get() = if (recorder == null) 0 else ((SystemClock.elapsedRealtime() - began) / 1000).toInt()

    /** The recording, or null when it is too short to hold a word. */
    fun finish(): Picked? {
        val made = recorder ?: return null
        val target = file
        val long = SystemClock.elapsedRealtime() - began > 700
        recorder = null; file = null
        val ok = try { made.stop(); true } catch (_: RuntimeException) { false }
        made.release()
        if (!ok || !long || target == null || target.length() < 400) { target?.delete(); return null }
        return Picked(target, name, mime)
    }
    fun cancel() {
        recorder?.run { try { stop() } catch (_: RuntimeException) { }; release() }
        recorder = null
        file?.delete(); file = null
    }
}

internal const val WAVE_BARS = 32
/** The real loudness of a recording, and its length in seconds. */
internal suspend fun readWave(file: File): Pair<FloatArray, Float>? = withContext(Dispatchers.Default) {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return@withContext null
        val format = extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        val levels = ArrayList<Float>()
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { it.configure(format, null, null, 0); it.start() }
        val info = MediaCodec.BufferInfo()
        var fed = false
        var last = 0L
        val deadline = SystemClock.elapsedRealtime() + 6_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!fed) {
                val slot = codec.dequeueInputBuffer(5_000)
                if (slot >= 0) {
                    val size = extractor.readSampleData(codec.getInputBuffer(slot)!!, 0)
                    if (size < 0) { codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                    else { codec.queueInputBuffer(slot, 0, size, extractor.sampleTime, 0); extractor.advance() }
                }
            }
            val slot = codec.dequeueOutputBuffer(info, 5_000)
            if (slot >= 0) {
                val samples = codec.getOutputBuffer(slot)!!.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                var sum = 0.0
                var n = 0
                while (samples.hasRemaining()) { val v = samples.get() / 32768.0; sum += v * v; n++ }
                if (n > 0) levels.add(sqrt(sum / n).toFloat())
                last = maxOf(last, info.presentationTimeUs)
                codec.releaseOutputBuffer(slot, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        if (levels.isEmpty()) null else waveOf(levels) to last / 1_000_000f
    } catch (_: IOException) { null } catch (_: RuntimeException) { null }
    finally { try { codec?.release() } catch (_: RuntimeException) { }; extractor.release() }
}
internal fun waveOf(levels: List<Float>, bars: Int = WAVE_BARS): FloatArray {
    val raw = FloatArray(bars) { index ->
        val from = index * levels.size / bars
        val to = maxOf(from + 1, (index + 1) * levels.size / bars)
        levels.subList(minOf(from, levels.size - 1), minOf(to, levels.size)).average().toFloat()
    }
    val top = raw.max().coerceAtLeast(.0001f)
    return FloatArray(bars) { (raw[it] / top).pow(.8f).coerceIn(.12f, 1f) }
}
