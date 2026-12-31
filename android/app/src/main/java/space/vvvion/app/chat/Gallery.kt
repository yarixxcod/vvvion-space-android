package space.vvvion.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** A photo or a video of the phone. */
internal data class Snap(val id: Long, val video: Boolean, val mime: String, val seconds: Int, val album: Long, val albumName: String) {
    val uri: Uri get() = ContentUris.withAppendedId(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}
internal enum class Sight { NONE, SOME, ALL }

internal object Gallery {
    val wanted: Array<String> get() = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    fun sight(context: Context): Sight {
        fun has(name: String) = context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
        return when {
            has(wanted[0]) -> Sight.ALL
            Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Sight.SOME
            Build.VERSION.SDK_INT >= 33 && has(Manifest.permission.READ_MEDIA_VIDEO) -> Sight.SOME
            else -> Sight.NONE
        }
    }
    /** The newest first. A phone with a huge gallery gives as many as anybody scrolls through. */
    suspend fun read(context: Context): List<Snap> = withContext(Dispatchers.IO) {
        val out = ArrayList<Snap>()
        try {
            val columns = arrayOf("_id", "media_type", "mime_type", "duration", "bucket_id", "bucket_display_name")
            context.contentResolver.query(MediaStore.Files.getContentUri("external"), columns, "media_type in (1,3)", null, "date_added desc, _id desc")?.use { rows ->
                while (rows.moveToNext() && out.size < 6_000) out += Snap(rows.getLong(0), rows.getInt(1) == 3, rows.getString(2).orEmpty(), (rows.getLong(3) / 1000).toInt(), rows.getLong(4), rows.getString(5).orEmpty())
            }
        } catch (_: RuntimeException) { }
        out
    }
    private val kept = object : LruCache<Long, Bitmap>((Runtime.getRuntime().maxMemory() / 10).toInt()) { override fun sizeOf(key: Long, value: Bitmap) = value.byteCount }
    fun ready(id: Long): Bitmap? = kept.get(id)
    /** The small picture the system keeps for every photo and video. */
    suspend fun small(context: Context, snap: Snap): Bitmap? = kept.get(snap.id) ?: withContext(Dispatchers.IO) {
        try {
            val made = if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(snap.uri, Size(320, 320), null)
            else @Suppress("DEPRECATION") if (snap.video) MediaStore.Video.Thumbnails.getThumbnail(context.contentResolver, snap.id, MediaStore.Video.Thumbnails.MINI_KIND, null) else MediaStore.Images.Thumbnails.getThumbnail(context.contentResolver, snap.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
            made?.also { kept.put(snap.id, it) }
        } catch (_: IOException) { null } catch (_: RuntimeException) { null }
    }
}

@Composable
internal fun SnapArt(snap: Snap, modifier: Modifier) {
    val context = LocalContext.current
    val art by produceState(Gallery.ready(snap.id), snap.id) { if (value == null) value = Gallery.small(context, snap) }
    val now = art
    Box(modifier.background(LocalPalette.current.soft)) { if (now != null) Image(remember(now) { now.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}
