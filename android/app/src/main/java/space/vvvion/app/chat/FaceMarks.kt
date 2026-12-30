package space.vvvion.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import org.json.JSONObject

/** Who wears the check of an administrator and the gem of Premium. One list for every face of the app, the same as on the site. */
internal object FaceMarks {
    private var admins by mutableStateOf<Set<String>>(emptySet())
    private var premiums by mutableStateOf<Set<String>>(emptySet())
    fun admin(id: String?) = id != null && id in admins
    fun premium(id: String?) = id != null && id in premiums
    fun read(row: JSONObject?) {
        fun ids(key: String) = row?.optJSONArray(key)?.let { list -> (0 until list.length()).map(list::optString).filter(String::isNotEmpty).toSet() }
        ids("admins")?.let { if (it != admins) admins = it }
        ids("premiums")?.let { if (it != premiums) premiums = it }
    }
    /** The last known ones, so that the faces do not change a second after the start. */
    fun wake(context: Context) = context.getSharedPreferences("faceMarks", Context.MODE_PRIVATE).let { kept -> if (admins.isEmpty()) admins = kept.getStringSet("admins", null).orEmpty().toSet(); if (premiums.isEmpty()) premiums = kept.getStringSet("premiums", null).orEmpty().toSet() }
    fun keep(context: Context) = context.getSharedPreferences("faceMarks", Context.MODE_PRIVATE).edit().putStringSet("admins", admins).putStringSet("premiums", premiums).apply()
}

internal val Gold = Color(0xFFE0B030)
internal val Violet = Color(0xFF6E5AD6)
private val GoldLight = Color(0xFFFFE9A8)

internal fun faceRing(admin: Boolean, premium: Boolean): Brush? = when {
    admin -> Brush.sweepGradient(listOf(Color(0xFFFFE08A), Color(0xFFB8860B), Color(0xFFFFE08A)))
    premium -> Brush.sweepGradient(listOf(Color(0xFFF3EEFF), Violet, Color(0xFFF3EEFF)))
    else -> null
}
/** How big the marks of a face are: readable on a small one, not heavy on a big one. */
internal fun markSize(face: Dp): Dp = max(face * if (face > 80.dp) .27f else .38f, 13.dp)

/** The marks lie over the edge of the face and hang a little outside of it, so nothing above may cut the face to a circle. */
@Composable
internal fun BoxScope.FaceBadges(admin: Boolean, premium: Boolean, face: Dp, back: Color = LocalPalette.current.bg, check: Boolean = true) {
    if (face < 24.dp) return
    val mark = markSize(face)
    val out = mark * .16f
    val edge = if (face > 80.dp) 2.5.dp else 1.5.dp
    val high = admin || !check
    if (premium) Box(Modifier.align(if (high) Alignment.TopStart else Alignment.BottomEnd).offset(if (high) -out else out, if (high) -out else out).rotate(12f).size(mark).clip(RoundedCornerShape(mark * .28f)).background(back).padding(edge)
        .clip(RoundedCornerShape(mark * .2f)).background(Brush.verticalGradient(listOf(Color(0xFFF3EEFF), Color(0xFF9B87EE), Violet))).semantics { contentDescription = "Premium" }, Alignment.Center) { Glyph(Icons.Spark, mark * .56f, Color.White) }
    if (admin && check) Box(Modifier.align(Alignment.BottomEnd).offset(out, out).size(mark).clip(CircleShape).background(back).padding(edge)
        .clip(CircleShape).background(Brush.verticalGradient(listOf(GoldLight, Gold))).semantics { contentDescription = tr("Администратор", "Administrator", "Әкімші") }, Alignment.Center) { Glyph(Icons.Check, mark * .58f, Color(0xFF3B2A00)) }
}
