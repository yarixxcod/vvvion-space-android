package space.vvvion.shell.media

import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.net.URLDecoder

internal const val MEDIA_AUDIO_LIMIT = 48L * 1024 * 1024
internal const val MEDIA_TEXT_LIMIT = 512L * 1024
internal const val MEDIA_PDF_LIMIT = 20L * 1024 * 1024
internal const val MEDIA_IMAGE_LIMIT = 8L * 1024 * 1024
internal const val MEDIA_SAVE_LIMIT = 200L * 1024 * 1024

private val ownerDisk = Regex("/api/disk/[A-Za-z0-9_-]{16,64}")
private val ownerMega = Regex("/api/mega/[A-Fa-f0-9]{8}(?:-[A-Fa-f0-9]{4}){3}-[A-Fa-f0-9]{12}")
private val previewImages = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif")
private val audioExtensions = setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "amr", "mka")
private val textExtensions = setOf("txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm", "css", "js", "log", "yaml", "yml")

internal enum class MediaKind { Text, Pdf, Image, Audio, Other }

internal data class NativeMediaFile(val path: String, val name: String, val mime: String, val size: Long? = null) {
    val kind: MediaKind get() {
        val content = mime.substringBefore(';').trim().lowercase()
        val extension = name.substringAfterLast('.', "").lowercase()
        return when {
            content == "application/pdf" || extension == "pdf" -> MediaKind.Pdf
            content in previewImages -> MediaKind.Image
            content.startsWith("audio/") || extension in audioExtensions -> MediaKind.Audio
            content.startsWith("text/") || content == "application/json" || content == "application/xml" ||
                extension in textExtensions -> MediaKind.Text
            else -> MediaKind.Other
        }
    }
}

/** Accept only actual owned-file routes on the selected origin. Do not retain share capabilities,
 * fragments, redirects, separate storage hosts or room query parameters. */
internal fun nativeMediaPath(raw: String, origin: String, mega: Boolean): String? {
    val src = raw.trim().takeIf { it.length in 1..512 && !it.startsWith("//") } ?: return null
    val uri = runCatching { URI(src) }.getOrNull() ?: return null
    if (uri.rawFragment != null || uri.rawUserInfo != null) return null
    if (uri.isAbsolute) {
        val site = URI(origin)
        if (uri.scheme != "https" || uri.host != site.host || uri.port != -1) return null
    } else if (uri.rawAuthority != null) return null
    val path = uri.rawPath ?: return null
    if (mega) {
        if (!ownerMega.matches(path) || uri.rawQuery !in listOf(null, "proxy=1", "dl=1")) return null
        // The documented proxy flag keeps the credentialed request on the chosen app origin.
        return "$path?proxy=1"
    }
    return path.takeIf { ownerDisk.matches(it) && uri.rawQuery == null }
}

internal fun safeMediaName(raw: String, fallback: String): String =
    raw.substringAfterLast('/').substringAfterLast('\\')
        .filterNot { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
        .trim().take(180).takeUnless { it.isBlank() || it == "." || it == ".." } ?: fallback

internal fun mediaDispositionName(header: String?, fallback: String): String {
    val raw = header?.take(2_048) ?: return fallback
    val encoded = Regex("""(?:^|;)\s*filename\*=UTF-8''([^;]+)""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
    val plain = Regex("""(?:^|;)\s*filename="([^"]*)" """.trim(), RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
    val decoded = encoded?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
    return safeMediaName(decoded ?: plain.orEmpty(), fallback)
}

internal class MediaLimitExceeded : IOException("Media limit exceeded")

internal class MediaBoundedOutput(sink: OutputStream, private val limit: Long) : FilterOutputStream(sink) {
    private var count = 0L
    private fun reserve(length: Int) {
        if (length.toLong() > limit - count) throw MediaLimitExceeded()
        count += length
    }
    override fun write(value: Int) {
        reserve(1)
        out.write(value)
    }
    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        require(offset >= 0 && length >= 0 && offset <= bytes.size - length)
        reserve(length)
        out.write(bytes, offset, length)
    }
}
