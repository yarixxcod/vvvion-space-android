package space.vvvion.shell.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import space.vvvion.shell.ApiFailure
import space.vvvion.shell.NativeApi
import space.vvvion.shell.R
import space.vvvion.shell.SectionCard
import space.vvvion.shell.SectionFailure
import space.vvvion.shell.SectionJump
import space.vvvion.shell.sectionRows
import space.vvvion.shell.sectionText
import java.io.File

private sealed interface AudioSource {
    data class Remote(val entry: NativeMediaFile) : AudioSource
    data class Local(val uri: Uri) : AudioSource
}

@Composable
internal fun NativePlayerSection(api: NativeApi, refreshKey: Int, onDisk: () -> Unit, onLogin: () -> Unit) {
    var tracks by remember(api) { mutableStateOf(emptyList<NativeMediaFile>()) }
    var selected by remember(api) { mutableStateOf<AudioSource?>(null) }
    var loading by remember(api, refreshKey) { mutableStateOf(true) }
    var error by remember(api, refreshKey) { mutableStateOf<Throwable?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val localPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri?.scheme == "content") selected = AudioSource.Local(uri)
    }
    LaunchedEffect(api, refreshKey, retry) {
        loading = true
        error = null
        try {
            tracks = api.get("/disk?path=%2F").sectionRows("entries")
                .mapNotNull { item ->
                    val path = nativeMediaPath(item.sectionText("url"), api.origin, mega = false) ?: return@mapNotNull null
                    NativeMediaFile(path, item.sectionText("name"), item.sectionText("mime"), item.optLong("size"))
                }
                .filter { it.kind == MediaKind.Audio }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            error = e
            if ((e as? ApiFailure)?.status in listOf(401, 403)) {
                tracks = emptyList()
                if (selected is AudioSource.Remote) selected = null
            }
        } finally { loading = false }
    }
    // Keep playback mounted outside rows so the player doesn't reset when scrolling.
    Column(Modifier.fillMaxSize()) {
        val audio = selected
        if (audio != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                AudioControls(api, audio)
                TextButton(onClick = { selected = null }) { Text(stringResource(R.string.native_media_close)) }
            }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Button(onClick = { localPicker.launch(arrayOf("audio/*")) }) {
                    Text(stringResource(R.string.native_media_device_audio))
                }
            }
            item {
                SectionJump(stringResource(R.string.native_media_disk_audio), stringResource(R.string.native_media_browse_folders), onDisk)
            }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { failure -> item { SectionFailure(failure, onLogin) { retry++ } } }
            if (!loading && error == null && tracks.isEmpty()) item {
                SectionCard(stringResource(R.string.native_media_no_disk_audio))
            }
            itemsIndexed(tracks, key = { index, track -> "$index-${track.path}" }) { _, track ->
                SectionJump(track.name, stringResource(R.string.native_media_play)) { selected = AudioSource.Remote(track) }
            }
        }
    }
}

@Composable
internal fun NativeAudioPreview(api: NativeApi, entry: NativeMediaFile, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(entry.name, maxLines = 3) },
        text = { AudioControls(api, AudioSource.Remote(entry), showTitle = false) },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.native_media_close)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioControls(api: NativeApi, source: AudioSource, showTitle: Boolean = true) {
    val context = LocalContext.current
    val fallbackName = stringResource(R.string.native_media_device_track)
    val player = remember(api, source) { MediaPlayer() }
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    val attrs = remember {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }
    var ready by remember(player) { mutableStateOf(false) }
    var playing by remember(player) { mutableStateOf(false) }
    var duration by remember(player) { mutableIntStateOf(0) }
    var position by remember(player) { mutableIntStateOf(0) }
    var scrubPosition by remember(player) { mutableStateOf<Float?>(null) }
    var error by remember(player) { mutableStateOf<Int?>(null) }
    var active by remember(player) { mutableStateOf(true) }
    fun pause() {
        if (active && ready && playing) runCatching { player.pause() }
        playing = false
    }
    val focusRequest = remember(player) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change -> if (change < 0) pause() }, Handler(Looper.getMainLooper()))
            .build()
    }
    DisposableEffect(player) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                pause()
                audioManager?.abandonAudioFocusRequest(focusRequest)
            }
        }
        owner?.lifecycle?.addObserver(observer)
        player.setAudioAttributes(attrs)
        player.setOnPreparedListener {
            if (active) {
                duration = it.duration.coerceAtLeast(0)
                ready = true
            }
        }
        player.setOnCompletionListener {
            if (active) {
                playing = false
                position = 0
                audioManager?.abandonAudioFocusRequest(focusRequest)
            }
        }
        player.setOnErrorListener { _, _, _ ->
            if (active) {
                error = R.string.native_media_audio_error
                playing = false
                ready = false
                audioManager?.abandonAudioFocusRequest(focusRequest)
            }
            true
        }
        onDispose {
            active = false
            owner?.lifecycle?.removeObserver(observer)
            audioManager?.abandonAudioFocusRequest(focusRequest)
            player.release()
        }
    }
    LaunchedEffect(player) {
        var temp: File? = null
        try {
            when (source) {
                is AudioSource.Local -> player.setDataSource(context, source.uri)
                is AudioSource.Remote -> {
                    if ((source.entry.size ?: 0L) > MEDIA_AUDIO_LIMIT) throw MediaLimitExceeded()
                    val file = withContext(Dispatchers.IO) {
                        val cache = File.createTempFile("vvvion-audio-", ".media", context.cacheDir)
                        temp = cache
                        cache.outputStream().use { api.download(source.entry.path, MediaBoundedOutput(it, MEDIA_AUDIO_LIMIT)) }
                        cache
                    }
                    player.setDataSource(file.path)
                }
            }
            player.prepareAsync()
            awaitCancellation()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = if (e is MediaLimitExceeded) R.string.native_media_large else R.string.native_media_audio_error }
        finally { temp?.let { withContext(NonCancellable + Dispatchers.IO) { it.delete() } } }
    }
    LaunchedEffect(player, playing) {
        while (playing && active) {
            position = runCatching { player.currentPosition }.getOrDefault(position)
            delay(350)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showTitle) Text((source as? AudioSource.Remote)?.entry?.name?.ifBlank { fallbackName } ?: fallbackName,
            style = MaterialTheme.typography.titleMedium, maxLines = 2)
        val message = error
        if (message != null) Text(stringResource(message), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            if (duration > 0) {
                Slider(
                    value = (scrubPosition ?: position.toFloat()).coerceIn(0f, duration.toFloat()),
                    onValueChange = { scrubPosition = it },
                    onValueChangeFinished = {
                        scrubPosition?.let { runCatching { player.seekTo(it.toInt()) }; position = it.toInt() }
                        scrubPosition = null
                    },
                    valueRange = 0f..duration.toFloat(),
                )
                Text(stringResource(R.string.native_media_elapsed, audioTime(position), audioTime(duration)),
                    style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = {
                if (playing) {
                    pause()
                    audioManager?.abandonAudioFocusRequest(focusRequest)
                } else {
                    val focus = audioManager?.requestAudioFocus(focusRequest)
                    if (focus == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                        runCatching { player.start() }
                            .onSuccess { playing = true }
                            .onFailure {
                                error = R.string.native_media_audio_error
                                audioManager?.abandonAudioFocusRequest(focusRequest)
                            }
                    } else error = R.string.native_media_audio_error
                }
            }) { Text(stringResource(if (playing) R.string.native_media_pause else R.string.native_media_play)) }
        }
    }
}

private fun audioTime(ms: Int): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
