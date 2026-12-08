package space.vvvion.shell.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import space.vvvion.shell.ApiFailure
import space.vvvion.shell.NativeApi
import space.vvvion.shell.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

private sealed interface PreviewData {
    data class Text(val text: String, val truncated: Boolean) : PreviewData
    data class Image(val bitmap: Bitmap) : PreviewData
    data class Pdf(val file: File) : PreviewData
}

internal fun MediaKind.canPreview() = this == MediaKind.Text || this == MediaKind.Image || this == MediaKind.Pdf

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativeMediaPreview(
    api: NativeApi,
    entry: NativeMediaFile,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var data by remember(api, entry) { mutableStateOf<PreviewData?>(null) }
    var failure by remember(api, entry) { mutableStateOf<Int?>(null) }
    LaunchedEffect(api, entry) {
        var temp: File? = null
        try {
            val limit = when (entry.kind) {
                MediaKind.Text -> MEDIA_TEXT_LIMIT
                MediaKind.Image -> MEDIA_IMAGE_LIMIT
                MediaKind.Pdf -> MEDIA_PDF_LIMIT
                else -> return@LaunchedEffect
            }
            if ((entry.size ?: 0L) > limit) throw MediaLimitExceeded()
            data = withContext(Dispatchers.IO) {
                if (entry.kind == MediaKind.Pdf) {
                    val file = File.createTempFile("vvvion-preview-", ".pdf", context.cacheDir)
                    temp = file
                    file.outputStream().use { api.download(entry.path, MediaBoundedOutput(it, limit)) }
                    PreviewData.Pdf(file)
                } else {
                    val out = ByteArrayOutputStream()
                    api.download(entry.path, MediaBoundedOutput(out, limit))
                    val bytes = out.toByteArray()
                    if (entry.kind == MediaKind.Text) {
                        val decoded = Charsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
                        if ('\u0000' in decoded) throw IOException("Binary text")
                        // Keep Compose layout/accessibility bounded independently of the transport byte cap.
                        PreviewData.Text(decoded.take(24_000), decoded.length > 24_000)
                    } else {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        if (bounds.outWidth !in 1..16_384 || bounds.outHeight !in 1..16_384 ||
                            bounds.outMimeType !in listOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif")
                        ) throw IOException("Unsupported raster")
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1400) sample *= 2
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                            ?: throw IOException("Invalid raster")
                        PreviewData.Image(bitmap)
                    }
                }
            }
            awaitCancellation() // PDF remains private and available only for this dialog.
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = if (e is MediaLimitExceeded || (e as? ApiFailure)?.status == 413) R.string.native_media_large
                else R.string.native_media_preview_error
        } finally {
            temp?.let { withContext(NonCancellable + Dispatchers.IO) { it.delete() } }
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        val colors = MaterialTheme.colorScheme
        Surface(
            shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerHigh, contentColor = colors.onSurface,
            modifier = Modifier.fillMaxWidth().heightIn(max = 680.dp),
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 3)
                val result = data
                val errorId = failure
                if (errorId != null) {
                    Text(stringResource(errorId), color = colors.onSurfaceVariant)
                } else when (result) {
                    is PreviewData.Text -> {
                        if (result.truncated) Text(stringResource(R.string.native_media_text_excerpt), style = MaterialTheme.typography.bodySmall)
                        SelectionContainer(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                            Text(result.text.ifBlank { stringResource(R.string.native_media_empty_document) },
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                        }
                    }
                    is PreviewData.Image -> Image(result.bitmap.asImageBitmap(), entry.name, Modifier.weight(1f, fill = false).fillMaxWidth())
                    is PreviewData.Pdf -> PdfPagePreview(result.file, Modifier.weight(1f, fill = false))
                    null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.native_media_close)) }
                    Button(onClick = onSave) { Text(stringResource(R.string.native_media_save)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PdfPagePreview(file: File, modifier: Modifier) {
    var page by remember(file) { mutableIntStateOf(0) }
    var count by remember(file) { mutableIntStateOf(0) }
    var image by remember(file, page) { mutableStateOf<Bitmap?>(null) }
    var fail by remember(file, page) { mutableStateOf(false) }
    LaunchedEffect(file, page) {
        try {
            val drawn = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        renderer.openPage(page).use { pdfPage ->
                            val factor = minOf(1.7f, 1152f / pdfPage.width, 1600f / pdfPage.height)
                            val result = Bitmap.createBitmap(
                                (pdfPage.width * factor).toInt().coerceAtLeast(1),
                                (pdfPage.height * factor).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
                            )
                            result.eraseColor(android.graphics.Color.WHITE)
                            pdfPage.render(result, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            result to renderer.pageCount
                        }
                    }
                }
            }
            image = drawn.first
            count = drawn.second
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { fail = true }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (fail) Text(stringResource(R.string.native_media_preview_error))
        else if (image == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else Image(image!!.asImageBitmap(), stringResource(R.string.native_media_pdf_page, page + 1, count),
            Modifier.weight(1f, fill = false).fillMaxWidth())
        if (count > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { page-- }, enabled = page > 0) { Text(stringResource(R.string.native_media_previous)) }
                Text(stringResource(R.string.native_media_pdf_page, page + 1, count))
                TextButton(onClick = { page++ }, enabled = page + 1 < count) { Text(stringResource(R.string.native_media_next)) }
            }
        }
    }
}
