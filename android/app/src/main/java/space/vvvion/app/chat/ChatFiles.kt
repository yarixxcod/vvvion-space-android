package space.vvvion.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Files of the native chats on this phone: a private cache, the Downloads folder and other apps. */
internal object ChatFiles {
    private const val ROOT = "chat-files"
    private const val KEEP_MS = 3L * 24 * 60 * 60 * 1000
    private const val KEEP_BYTES = 300L * 1024 * 1024

    fun folder(context: Context, name: String) = File(File(context.cacheDir, ROOT), name).apply { mkdirs() }
    private fun safe(name: String) = name.replace(Regex("[^\\p{L}\\p{N}._ ()-]"), "").trim().takeLast(80).ifEmpty { "file" }

    /** The downloaded copy of a file from a chat. */
    suspend fun get(context: Context, wire: ChatWire, file: ChatFile, onProgress: (Float) -> Unit = {}): File {
        file.local?.let { path -> File(path).takeIf { it.isFile }?.let { return it } }
        val target = File(folder(context, "in/" + file.id.replace(Regex("[^A-Za-z0-9-]"), "")), safe(file.name))
        if (target.length() > 0) { target.setLastModified(System.currentTimeMillis()); return target }
        if (file.url != null) wire.fetch(wire.picture(file.url), target) else wire.download("/circle/file?id=${escape(file.id)}", target, onProgress)
        return target
    }

    /** Copies what the person picked: the other app may take its address back before the file is sent. */
    suspend fun take(context: Context, uri: Uri): Picked? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            var name = ""
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0).orEmpty() }
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            if (name.isEmpty()) name = "file." + (android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin")
            val target = File(folder(context, "out"), "${System.nanoTime()}-${safe(name)}")
            resolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it, 64 * 1024) } } ?: return@withContext null
            // The server knows text files by "text/plain", whatever this phone calls them.
            val kind = if (ChatFile("", name, "", 0).readable && !mime.startsWith("image/")) "text/plain" else mime
            if (target.length() > 0) Picked(target, name.take(80), kind) else { target.delete(); null }
        } catch (_: IOException) { null } catch (_: RuntimeException) { null }
    }

    suspend fun save(context: Context, source: File, file: ChatFile): Boolean = withContext(Dispatchers.IO) {
        var sink: FileSink? = null
        try {
            sink = FileSink.open(context, safe(file.name), file.mime.ifEmpty { "application/octet-stream" })
            pour(source, sink)
            sink.finish()
            true
        } catch (_: IOException) { sink?.abort(); false } catch (_: RuntimeException) { sink?.abort(); false }
    }
    /** A text made here goes to "Downloads" under a name a person gave or would give. */
    suspend fun keepText(context: Context, name: String, text: String): Boolean {
        val file = File(folder(context, "export"), System.nanoTime().toString())
        withContext(Dispatchers.IO) { file.writeText(text) }
        return try { keepFile(context, file, name) } finally { file.delete() }
    }
    suspend fun keepFile(context: Context, file: File, name: String): Boolean {
        val done = save(context, file, ChatFile("", name, webMime(name), file.length()))
        if (done) Buzz.done(context) else Buzz.fail(context)
        context.toast(if (done) tr("Файл в папке «Загрузки»", "Saved to Downloads", "Файл «Жүктеулер» қалтасында") else tr("Не удалось сохранить", "Could not save", "Сақтау мүмкін болмады"))
        return done
    }
    private fun pour(source: File, sink: FileSink) = source.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) { val n = input.read(buffer); if (n < 0) break; sink.write(buffer, 0, n) }
    }

    /** Hands a copy to another app: a viewer, or the share sheet. */
    suspend fun hand(context: Context, source: File, file: ChatFile, share: Boolean) {
        val uri = withContext(Dispatchers.IO) {
            var sink: FileSink? = null
            try { sink = FileSink.openShare(context, safe(file.name), file.mime); pour(source, sink); sink.finish() } catch (_: IOException) { sink?.abort(); null }
        } ?: return context.toast(tr("Файл не открывается", "Could not open the file", "Файлды ашу мүмкін болмады"))
        val type = file.mime.ifEmpty { "*/*" }
        val intent = if (share) Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
        else Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { context.startActivity(intent) }
        catch (_: ActivityNotFoundException) { if (share) context.toast(tr("Нет подходящего приложения", "No suitable app", "Қолайлы қолданба жоқ")) else hand(context, source, file, true) }
    }

    fun shareText(context: Context, text: String) = context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Runs once at the start, away from the screen. */
    fun tidy(context: Context) {
        val files = File(context.cacheDir, ROOT).walkBottomUp().filter { it.isFile }.sortedByDescending { it.lastModified() }.toList()
        var total = 0L
        for (file in files) {
            total += file.length()
            if (total > KEEP_BYTES || System.currentTimeMillis() - file.lastModified() > KEEP_MS) file.delete()
        }
    }
}
