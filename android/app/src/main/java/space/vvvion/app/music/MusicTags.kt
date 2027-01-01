package space.vvvion.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** What a file says about itself, and the colour of its cover. */
internal data class SongTags(val title: String, val artist: String, val album: String, val genre: String, val cover: File?, val tint: Int)

/** The colour of the scene: the average of the cover weighted by saturation and darkened, so that white text stays readable (info.ts of the site). */
internal fun tintOf(pixels: IntArray): Int {
    var red = 0.0; var green = 0.0; var blue = 0.0; var total = 0.0
    for (pixel in pixels) {
        val r = pixel shr 16 and 255; val g = pixel shr 8 and 255; val b = pixel and 255
        val top = maxOf(r, g, b); val low = minOf(r, g, b)
        val weight = .05 + (if (top > 0) (top - low).toDouble() / top else 0.0) * (top / 255.0)
        red += r * weight; green += g * weight; blue += b * weight; total += weight
    }
    if (total == 0.0) return NO_TINT
    val r = red / total; val g = green / total; val b = blue / total
    val light = (.2126 * r + .7152 * g + .0722 * b) / 255
    val scale = if (light > .32) .32 / light else 1.0
    return (0xFF shl 24) or ((r * scale).toInt() shl 16) or ((g * scale).toInt() shl 8) or (b * scale).toInt()
}
internal const val NO_TINT = 0xFF2A2440.toInt()

/** Reads names and covers on the phone itself, so that the player does not depend on the page. Every file is read once and kept. */
@OptIn(UnstableApi::class)
internal class MusicTags(private val context: Context, private val fetch: suspend (String, File) -> Unit) {
    private val folder = File(context.noBackupFilesDir, "music-tags").apply { if (!exists()) File(context.cacheDir, "music-tags").renameTo(this); mkdirs() }
    private val turns = Semaphore(2)

    private fun name(url: String): String {
        val uri = Uri.parse(url)
        // Pictures differ by the query, files of music do not.
        val key = if (uri.path in PICTURES) uri.path + "?" + uri.query else PlayerCache.key(uri.path.orEmpty(), uri.getQueryParameter("r"))
        return MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(40)
    }

    suspend fun of(url: String): SongTags? = withContext(Dispatchers.IO) {
        if (!PlayerCache.keeps(Uri.parse(url))) return@withContext null
        val id = name(url)
        kept(id, url) ?: turns.withPermit { kept(id, url) ?: if (Uri.parse(url).path in PICTURES) picture(url, id) else if (SONG.matches(Uri.parse(url).path.orEmpty())) song(url, id) else read(url, id) }
    }
    /** A cover that is a picture of its own: that of a playlist or of a podcast. */
    private suspend fun picture(url: String, id: String): SongTags? {
        val raw = File(folder, "$id.part")
        try {
            fetch(url, raw)
            val tint = keep(raw.readBytes(), id) ?: return null
            return note(SongTags("", "", "", "", File(folder, "$id.jpg").takeIf { it.isFile }, tint), id)
        } catch (_: IOException) { return null } finally { raw.delete() }
    }
    /** A song of VVVion: an administrator may have given it other words and another cover than the file has. */
    private suspend fun song(url: String, id: String): SongTags? {
        val raw = File(folder, "$id.part")
        val passing = PlayerCache.passing(Uri.parse(url).path)
        try {
            val row = try { fetch(url.substringBefore('?') + "?info=1", raw); JSONObject(raw.readText()) } catch (_: JSONException) { null } catch (_: IOException) { null } ?: return kept(id, "") ?: if (passing) null else read(url, id)
            fun word(name: String) = if (row.isNull(name)) "" else row.optString(name).trim()
            val cover = word("cover").takeIf { it.startsWith("/api/") }
            var tint: Int? = null
            if (cover != null) try { fetch(SITE + cover, raw); tint = keep(raw.readBytes(), id) } catch (_: IOException) { }
            // The file is opened only for what the catalogue does not say.
            val file = if (passing || tint != null && word("title").isNotEmpty()) null else read(url, id, tint != null)
            return note(SongTags(word("title").ifEmpty { file?.title.orEmpty() }, word("artist").ifEmpty { file?.artist.orEmpty() }, word("album").ifEmpty { file?.album.orEmpty() }, word("genre").ifEmpty { file?.genre.orEmpty() }, File(folder, "$id.jpg").takeIf { it.isFile }, tint ?: file?.tint ?: NO_TINT), id)
        } finally { raw.delete() }
    }
    /** The picture is kept as it came; only a huge one becomes smaller. Returns the colour of it, or null when it is not a picture. */
    private fun keep(bytes: ByteArray, id: String): Int? {
        val picture = shrink(bytes) ?: return null
        val whole = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }.let { maxOf(it.outWidth, it.outHeight) <= COVER }
        try { File(folder, "$id.jpg").let { file -> if (whole) file.writeBytes(bytes) else file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 94, it) } } } catch (_: IOException) { }
        return Bitmap.createScaledBitmap(picture, 16, 16, true).let { small -> IntArray(256).also { small.getPixels(it, 0, 16, 0, 0, 16, 16) } }.let(::tintOf)
    }
    private fun note(tags: SongTags, id: String): SongTags {
        try { File(folder, "$id.json").writeText(JSONObject().put("title", tags.title).put("artist", tags.artist).put("album", tags.album).put("genre", tags.genre).put("tint", tags.tint).put("v", 2).toString()) } catch (_: IOException) { }
        tidy()
        return tags
    }

    /** [url] of a song of VVVion: its words and cover are asked about again in a day, in case they were changed on the site. */
    private fun kept(id: String, url: String): SongTags? {
        val note = File(folder, "$id.json")
        if (!note.isFile) return null
        return try {
            val row = JSONObject(note.readText())
            val ours = url.isNotEmpty() && SONG.matches(Uri.parse(url).path.orEmpty())
            if (ours && Net.on && (row.optInt("v") < 2 || System.currentTimeMillis() - note.lastModified() > 86_400_000L)) return null
            if (!ours) note.setLastModified(System.currentTimeMillis())
            SongTags(row.optString("title"), row.optString("artist"), row.optString("album"), row.optString("genre"), File(folder, "$id.jpg").takeIf { it.isFile }, row.optInt("tint", NO_TINT))
        } catch (_: JSONException) { note.delete(); null } catch (_: IOException) { null }
    }

    @Suppress("DEPRECATION")
    private fun read(url: String, id: String, dressed: Boolean = false): SongTags? {
        val meta = MediaMetadata.Builder()
        try {
            val groups = MetadataRetriever.retrieveMetadata(DefaultMediaSourceFactory(context).setDataSourceFactory(NativePlayerService.sources(context)), MediaItem.fromUri(url)).get(20, TimeUnit.SECONDS)
            for (group in 0 until groups.length) for (track in 0 until groups[group].length) groups[group].getFormat(track).metadata?.let { found -> for (at in 0 until found.length()) found[at].populateMediaMetadata(meta) }
        } catch (_: ExecutionException) { return null } catch (_: TimeoutException) { return null } catch (_: InterruptedException) { return null }
        val found = meta.build()
        fun clean(value: CharSequence?) = value?.toString().orEmpty().replace(Regex("\\s+"), " ").trim().take(200)
        val tint = if (dressed) null else found.artworkData?.let { keep(it, id) }
        return note(SongTags(clean(found.title), clean(found.artist).ifEmpty { clean(found.albumArtist) }, clean(found.albumTitle), clean(found.genre), File(folder, "$id.jpg").takeIf { (dressed || tint != null) && it.isFile }, tint ?: NO_TINT), id)
    }
    private fun shrink(bytes: ByteArray): Bitmap? {
        val box = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, box)
        if (box.outWidth <= 0) return null
        var step = 1
        while (maxOf(box.outWidth, box.outHeight) / (step * 2) >= COVER) step *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = step }) ?: return null
        val scale = COVER / maxOf(raw.width, raw.height).toFloat()
        return if (scale >= 1f) raw else Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
    }
    private fun tidy() {
        val all = folder.listFiles().orEmpty()
        if (all.size > 4_000) all.sortedBy { it.lastModified() }.take(all.size - 3_200).forEach { it.delete() }
    }
    fun forget() { Thread({ folder.listFiles()?.forEach { it.delete() } }, "music-tags-clear").start() }
    private companion object { const val COVER = 1600; val SONG = Regex("^/api/(?:music/[A-Za-z0-9_-]{8,80}|yandex/[0-9]{1,14})$"); val PICTURES = setOf("/api/music/cover", "/api/link-preview") }
}

// ---------- words of a song ----------

internal data class SongWord(val at: Float, val text: String)
internal data class SongLine(val at: Float, val text: String, val words: List<SongWord> = emptyList())
private val LRC_TIME = Regex("\\[(\\d+):(\\d+(?:\\.\\d+)?)]")
private val LRC_WORD = Regex("<(\\d+):(\\d+(?:\\.\\d+)?)>([^<]*)")
/** Words with their times, as src/lib/music/lrc.ts reads them. */
internal fun parseLrc(source: String): List<SongLine> = source.lineSequence().flatMap { raw ->
    val times = LRC_TIME.findAll(raw).map { it.groupValues[1].toFloat() * 60 + it.groupValues[2].toFloat() }.toList()
    val body = raw.replace(Regex("\\[[^]]+]"), "")
    val words = LRC_WORD.findAll(body).map { SongWord(it.groupValues[1].toFloat() * 60 + it.groupValues[2].toFloat(), it.groupValues[3].replace(Regex("\\s+"), " ").trim()) }.filter { it.text.isNotEmpty() }.toList()
    val text = if (words.isNotEmpty()) words.joinToString(" ") { it.text } else body.replace(Regex("<[^>]*>"), "").replace(Regex("\\s+"), " ").trim()
    if (text.isEmpty()) emptySequence() else times.asSequence().map { SongLine(it, text, words) }
}.sortedBy { it.at }.toList()

// ---------- radio ----------

internal class Station(val name: String, val mark: String, val from: Long, val to: Long)
/** The stations of the audio room by their addresses (src/lib/radio/stations.ts): letters and two colours instead of a cover. */
internal fun stationOf(url: String): Station? = when {
    "/rr_main" in url -> Station("Radio Record", "RR", 0xFFFF5A5F, 0xFFA3123A); "/phonk" in url -> Station("Phonk", "PH", 0xFF8B5CF6, 0xFF2E1065)
    "/groovesalad" in url -> Station("Groove Salad", "GS", 0xFF6EE7B7, 0xFF0F766E); "/chil" in url -> Station("Chill-Out", "CH", 0xFF7DD3FC, 0xFF1D4ED8)
    "/rock" in url -> Station("Record Rock", "RO", 0xFFFB923C, 0xFF7C2D12); "/gold" in url -> Station("Record Gold", "GO", 0xFFFCD34D, 0xFF92400E)
    "/russianhits" in url -> Station("Russian Hits", "RU", 0xFFF472B6, 0xFF831843); "/deep" in url -> Station("Deep", "DE", 0xFF818CF8, 0xFF1E1B4B)
    "radio.plaza.one" in url -> Station("Nightwave Plaza", "NP", 0xFFF0ABFC, 0xFF0E7490); "/dronezone" in url -> Station("Drone Zone", "DZ", 0xFF94A3B8, 0xFF0F172A)
    else -> null
}?.takeIf { !PlayerCache.keeps(Uri.parse(url)) }
