package space.vvvion.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One limit of the last 24 hours. A null [limit]: this one is not counted. */
internal data class AiBudget(val used: Long, val limit: Long?) { val share: Float? get() = limit?.let { if (it > 0) used.toFloat() / it else 1f } }
internal data class AiLimits(val premium: Boolean, val requests: AiBudget, val tokens: AiBudget, /** When the oldest spending is forgotten, ms; 0: nothing is spent. */ val freesAt: Long, /** The end of the bought pack; 0: none. */ val boostUntil: Long) {
    /** The nearer of the two limits: it is the one that stops the talk. */
    val share: Float get() = listOfNotNull(requests.share, tokens.share).maxOrNull() ?: 0f
    val percent: Int get() = Math.round(share * 100).coerceIn(0, 100)
}

/** Null when the server said nothing, or when neither limit is set. */
internal fun readLimitsOf(row: JSONObject?): AiLimits? {
    fun budget(name: String) = row?.optJSONObject(name)?.let { AiBudget(it.optLong("used"), if (it.isNull("limit")) null else it.optLong("limit")) }
    val requests = budget("requests") ?: return null
    val tokens = budget("tokens") ?: return null
    if (requests.limit == null && tokens.limit == null) return null
    return AiLimits(row!!.optBoolean("premium"), requests, tokens, row.optLong("freesAt"), row.optLong("boostUntil"))
}

/** 1 240 000 as "1.2 млн": the exact number says nothing in a small row. */
internal fun shortCount(value: Long): String {
    fun tenth(part: Double) = String.format(Locale.US, "%.1f", part).removeSuffix(".0")
    return when {
        value >= 999_950 -> tenth(value / 1_000_000.0) + tr(" млн", "M", " млн")
        value >= 1_000 -> tenth(value / 1_000.0) + tr(" тыс.", "K", " мың")
        else -> value.toString()
    }
}

@Composable
private fun LimitArc(share: Float, size: Dp, width: Dp) {
    val p = LocalPalette.current
    val part by animateFloatAsState(share.coerceIn(0f, 1f), label = "limit")
    val ink = if (share >= 1f) p.danger else if (share >= .8f) Color(0xFFD9902F) else p.accent
    val track = p.fg.copy(alpha = .16f)
    Canvas(Modifier.size(size)) {
        val line = width.toPx()
        val box = Size(this.size.width - line, this.size.height - line)
        drawArc(track, 0f, 360f, false, Offset(line / 2, line / 2), box, style = Stroke(line))
        if (part > 0f) drawArc(ink, -90f, 360f * part.coerceAtLeast(.03f), false, Offset(line / 2, line / 2), box, style = Stroke(line, cap = StrokeCap.Round))
    }
}

@Composable
internal fun LimitButton(limits: AiLimits, onOpen: () -> Unit) {
    val spoken = tr("Лимиты ИИ: использовано ${limits.percent}%", "AI limits: ${limits.percent}% used", "ЖИ лимиттері: ${limits.percent}% пайдаланылды")
    Box(Modifier.size(width = 40.dp, height = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onOpen).semantics { contentDescription = spoken }, Alignment.Center) { LimitArc(limits.share, 20.dp, 2.5.dp) }
}

@Composable
internal fun LimitsSheet(store: AiStore, onShop: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    LaunchedEffect(Unit) { store.readLimits() }
    val limits = store.limits ?: return
    Sheet(tr("Лимиты ИИ", "AI limits", "ЖИ лимиттері"), onClose) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) { LimitArc(limits.share, 92.dp, 9.dp); Text("${limits.percent}%", fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold) }
            Column(Modifier.weight(1f)) {
                Text(if (limits.premium) "Premium" else "Free", fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
                Text(tr("Использовано за последние 24 часа", "Used in the last 24 hours", "Соңғы 24 сағатта пайдаланылды"), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
            }
        }
        LimitRow(tr("Запросы", "Requests", "Сұраулар"), limits.requests)
        LimitRow(tr("Токены", "Tokens", "Токендер"), limits.tokens)
        val clock = SimpleDateFormat("EEE, HH:mm", Locale.getDefault())
        Text(listOfNotNull(
            tr("Лимит возвращается постепенно: каждый вопрос перестаёт считаться через сутки.", "The limit comes back gradually: a question stops counting after a day.", "Лимит біртіндеп қайтады: әр сұрақ бір тәуліктен кейін есептелмейді."),
            if (limits.freesAt > 0) tr("Первая часть вернётся: ", "The first part returns: ", "Бірінші бөлігі қайтады: ") + clock.format(Date(limits.freesAt)) + "." else null,
            if (limits.boostUntil > 0) tr("Купленный пакет действует до: ", "Your pack lasts until: ", "Сатып алынған топтама мерзімі: ") + clock.format(Date(limits.boostUntil)) + "." else null,
        ).joinToString(" "), Modifier.padding(top = 14.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        MainButton(if (limits.premium) tr("Докупить лимит", "Get more", "Лимит қосып алу") else tr("Premium и дополнительный лимит", "Premium and extra limit", "Premium және қосымша лимит"), Modifier.padding(top = 16.dp).fillMaxWidth(), onClick = onShop)
    }
}

@Composable
private fun LimitRow(name: String, budget: AiBudget) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(name, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            Text(budget.limit?.let { shortCount(budget.used) + " / " + shortCount(it) } ?: tr("без лимита", "no limit", "лимитсіз"), color = p.muted, fontSize = 15.sp, lineHeight = 20.sp)
        }
        budget.share?.let { share -> Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(p.fg.copy(alpha = .12f))) { Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(if (share >= 1f) p.danger else p.accent)) } }
    }
}
