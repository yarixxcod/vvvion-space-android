package space.vvvion.shell.media

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import space.vvvion.shell.ApiFailure
import space.vvvion.shell.NativeApi
import space.vvvion.shell.R
import space.vvvion.shell.SectionCard
import space.vvvion.shell.SectionFailure
import space.vvvion.shell.rememberSectionDownloads

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativeMegaSection(api: NativeApi, refreshKey: Int, onBrowse: () -> Unit, onLogin: () -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember(api) { mutableStateOf("") }
    var selected by remember(api, refreshKey) { mutableStateOf<NativeMediaFile?>(null) }
    var preview by remember(api, refreshKey) { mutableStateOf<NativeMediaFile?>(null) }
    var busy by remember(api) { mutableStateOf(false) }
    var invalid by remember(api) { mutableStateOf(false) }
    var error by remember(api, refreshKey) { mutableStateOf<Throwable?>(null) }
    val fallbackName = stringResource(R.string.native_media_file)
    val downloads = key(api, refreshKey) { rememberSectionDownloads(api, refreshKey) }
    fun inspect() {
        val path = nativeMediaPath(input, api.origin, mega = true)
        invalid = path == null
        if (path == null || busy) return
        busy = true
        selected = null
        error = null
        scope.launch {
            try {
                val headers = api.inspectMedia(path)
                selected = NativeMediaFile(
                    path, mediaDispositionName(headers.contentDisposition, fallbackName),
                    headers.mimeType.orEmpty(), headers.sizeBytes,
                )
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e }
            finally { busy = false }
        }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard(stringResource(R.string.native_media_mega_files), stringResource(R.string.native_media_mega_no_listing)) {
                Button(onClick = onBrowse) { Text(stringResource(R.string.native_media_mega_browse)) }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(512); invalid = false; error = null; selected = null },
                    enabled = !busy, isError = invalid,
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.native_media_mega_url)) },
                    supportingText = if (invalid) {
                        { Text(stringResource(R.string.native_media_mega_bad_url)) }
                    } else null,
                )
                OutlinedButton(onClick = ::inspect, enabled = !busy && input.isNotBlank()) {
                    Text(stringResource(R.string.native_media_mega_inspect))
                }
            }
        }
        if (busy || downloads.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        downloads.message?.let { status -> item { Text(stringResource(status)) } }
        downloads.openSaved?.let { action ->
            item { TextButton(onClick = action) { Text(stringResource(R.string.native_media_open_saved)) } }
        }
        error?.let { issue -> item { SectionFailure(issue, onLogin, ::inspect) } }
        selected?.let { entry ->
            item {
                SectionCard(entry.name) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (entry.kind.canPreview() || entry.kind == MediaKind.Audio) {
                            TextButton(onClick = { preview = entry }) {
                                Text(stringResource(if (entry.kind == MediaKind.Audio) R.string.native_media_play else R.string.native_media_preview))
                            }
                        }
                        TextButton(onClick = { downloads.save(entry.path, entry.name, entry.mime) },
                            enabled = !downloads.busy && !downloads.pending && (entry.size ?: 0L) <= MEDIA_SAVE_LIMIT) {
                            Text(stringResource(R.string.native_media_save))
                        }
                    }
                    if ((entry.size ?: 0L) > MEDIA_SAVE_LIMIT) Text(stringResource(R.string.native_media_web_for_large))
                }
            }
        }
    }
    preview?.let { entry ->
        if (entry.kind == MediaKind.Audio) NativeAudioPreview(api, entry) { preview = null }
        else NativeMediaPreview(api, entry, onSave = {
            preview = null
            if (!downloads.busy && !downloads.pending && (entry.size ?: 0L) <= MEDIA_SAVE_LIMIT) {
                downloads.save(entry.path, entry.name, entry.mime)
            }
        }, onDismiss = { preview = null })
    }
}
