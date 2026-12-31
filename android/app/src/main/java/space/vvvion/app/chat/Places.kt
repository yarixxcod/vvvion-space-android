package space.vvvion.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.disk.DiskCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan
import kotlin.math.cos

/** A point of the world as a part of the whole flat map: 0..1 from the left and from the top. */
internal fun mapX(lon: Double) = (lon + 180) / 360
internal fun mapY(lat: Double): Double { val r = lat.coerceIn(-85.0, 85.0) * PI / 180; return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 }
internal fun mapLon(x: Double) = x * 360 - 180
internal fun mapLat(y: Double) = atan(sinh(PI * (1 - 2 * y))) * 180 / PI

/** Pictures of the map of OpenStreetMap: free, without a key, and kept in the phone so that a place is not asked for twice. */
internal object MapTiles {
    @Volatile private var made: ImageLoader? = null
    fun loader(context: Context): ImageLoader = made ?: synchronized(this) { made ?: ImageLoader.Builder(context.applicationContext)
        .okHttpClient(OkHttpClient.Builder().addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", "VVVion-Android (+https://vvvion.space)").build()) }.build())
        .diskCache { DiskCache.Builder().directory(File(context.cacheDir, "map")).maxSizeBytes(40L * 1024 * 1024).build() }.respectCacheHeaders(false).crossfade(true).build().also { made = it } }
}

internal class MapSpot(lat: Double, lon: Double, zoom: Float) {
    var x by mutableDoubleStateOf(mapX(lon)); var y by mutableDoubleStateOf(mapY(lat)); var zoom by mutableFloatStateOf(zoom)
    val lat get() = mapLat(y); val lon get() = mapLon(x)
    fun go(lat: Double, lon: Double, near: Float = 16f) { x = mapX(lon); y = mapY(lat); zoom = near }
}
private const val TILE_DP = 190f

/** The map with a pin in its middle. [moves]: it is dragged under the pin and pinched. */
@Composable
internal fun MapView(spot: MapSpot, moves: Boolean, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val loader = remember { MapTiles.loader(context) }
    BoxWithConstraints(modifier.background(p.soft).clipToBounds().semantics { contentDescription = tr("Карта", "Map", "Карта") }.then(if (!moves) Modifier else Modifier.pointerInput(spot) {
        detectTransformGestures { _, pan, pinch, _ ->
            val whole = TILE_DP.dp.toPx() * 2.0.pow(spot.zoom.toDouble())
            spot.x = (spot.x - pan.x / whole).let { it - floor(it) }
            spot.y = (spot.y - pan.y / whole).coerceIn(.02, .98)
            if (pinch != 1f) spot.zoom = (spot.zoom + ln(pinch) / ln(2f)).coerceIn(3f, 19f)
        }
    }), Alignment.Center) {
        val density = LocalDensity.current
        val wide = with(density) { maxWidth.toPx() }
        val high = with(density) { maxHeight.toPx() }
        val level = floor(spot.zoom + .001f).toInt().coerceIn(2, 19)
        val count = 1 shl level
        val side = with(density) { TILE_DP.dp.toPx() } * 2f.pow(spot.zoom - level)
        val cx = spot.x * count
        val cy = spot.y * count
        val left = floor(cx - wide / 2 / side).toInt()
        val right = floor(cx + wide / 2 / side).toInt()
        val top = floor(cy - high / 2 / side).toInt()
        val bottom = floor(cy + high / 2 / side).toInt()
        Box(Modifier.fillMaxSize()) {
            for (ty in top..bottom) if (ty in 0 until count) for (tx in left..right) key(level, tx, ty) {
                AsyncImage("https://tile.openstreetmap.org/$level/${((tx % count) + count) % count}/$ty.png", null, loader,
                    Modifier.offset { IntOffset(floor(wide / 2 + (tx - cx) * side).roundToInt(), floor(high / 2 + (ty - cy) * side).roundToInt()) }.requiredSize(with(density) { (side + 1f).toDp() }), contentScale = ContentScale.FillBounds)
            }
        }
        // The tip of the pin shows the place.
        Glyph(PIN, 40.dp, Color(0xFFD93A4A), Modifier.offset(y = (-19).dp))
        Text("© OpenStreetMap", Modifier.align(Alignment.BottomEnd).background(Color.White.copy(alpha = .82f), RoundedCornerShape(topStart = 7.dp)).padding(horizontal = 6.dp), color = Color(0xFF333333), fontSize = 10.sp, lineHeight = 14.sp)
    }
}
private val PIN by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("PlacePin", 24.dp, 24.dp, 24f, 24f).addPath(androidx.compose.ui.graphics.vector.addPathNodes("M12 1.5a8 8 0 0 0-8 8c0 6 8 13 8 13s8-7 8-13a8 8 0 0 0-8-8zM12 6.4a3.1 3.1 0 1 1 0 6.2 3.1 3.1 0 0 1 0-6.2z"),
        androidx.compose.ui.graphics.PathFillType.EvenOdd, fill = androidx.compose.ui.graphics.SolidColor(Color.Black)).build()
}

internal fun openMap(context: Context, lat: Double, lon: Double) {
    val point = "%.5f,%.5f".format(Locale.ROOT, lat, lon)
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$point?q=$point"))) }
    catch (_: ActivityNotFoundException) { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://yandex.ru/maps/?pt=%.5f,%.5f&z=16&l=map".format(Locale.ROOT, lon, lat)))) } catch (_: ActivityNotFoundException) { } }
}

/** Where the phone is, with the services of Android alone. */
internal object WhereAmI {
    fun allowed(context: Context) = listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION).any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    @SuppressLint("MissingPermission")
    suspend fun now(context: Context): Location? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        if (!allowed(context)) return null
        val ways = try { manager.getProviders(true) } catch (_: RuntimeException) { emptyList<String>() }
        val last = ways.mapNotNull { try { manager.getLastKnownLocation(it) } catch (_: RuntimeException) { null } }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 60_000 && last.accuracy < 60) return last
        val fresh = withTimeoutOrNull(12_000) { suspendCancellableCoroutine<Location?> { wait ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) { manager.removeUpdates(this); if (wait.isActive) wait.resume(location) }
                @Deprecated("Needed below Android 10") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) { }
                override fun onProviderEnabled(provider: String) { }
                override fun onProviderDisabled(provider: String) { }
            }
            var asked = false
            for (way in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)) if (way in ways) try { manager.requestLocationUpdates(way, 0L, 0f, listener, Looper.getMainLooper()); asked = true } catch (_: RuntimeException) { }
            if (!asked) wait.resume(null)
            wait.invokeOnCancellation { try { manager.removeUpdates(listener) } catch (_: RuntimeException) { } }
        } }
        return fresh ?: last
    }
    /** The street, if this phone knows how to name places. */
    suspend fun name(context: Context, lat: Double, lon: Double): String = withContext(Dispatchers.IO) {
        try { @Suppress("DEPRECATION") Geocoder(context, Locale.forLanguageTag(chatLang())).getFromLocation(lat, lon, 1)?.firstOrNull()?.getAddressLine(0).orEmpty() } catch (_: IOException) { "" } catch (_: RuntimeException) { "" }
    }
}
