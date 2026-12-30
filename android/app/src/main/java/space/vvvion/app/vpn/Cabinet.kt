package space.vvvion.app.vpn

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import space.vvvion.app.*
import space.vvvion.app.Icons
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Two sums and the link they belong to go to the account. False: they will be sent again, together with what is added. */
internal fun reportTraffic(context: Context, link: String, source: String, up: Long, down: Long): Boolean = try {
    val wire = BackendWire(context)
    // Without an account there is nobody to tell; the sums wait on the phone.
    if (!wire.signedIn()) false else runBlocking { wire.post("/connect/usage", body("source" to source, "upload" to up, "download" to down, "link" to link)); true }
} catch (_: WireError) { false } catch (_: RuntimeException) { false }

internal data class Plan(val id: String, val title: String, val price: Long, val days: Int, val bytes: Long, val devices: Int, val current: Boolean, val open: Boolean, val reason: String)
internal data class Gadget(val id: String, val name: String, val link: String, val at: Long)
internal data class Cabinet(
    val active: Boolean, val blocked: Boolean, val verified: Boolean, val until: Long, val daysLeft: Int, val plan: String, val renews: Boolean, val balance: Long, val link: String?,
    /** Null: nothing was counted yet. */ val used: Long?, val total: Long, val days: List<Pair<String, Long>>, val most: Int, val trial: Pair<Int, Long>?, val plans: List<Plan>, val gadgets: List<Gadget>,
)
internal fun readCabinet(row: JSONObject) = Cabinet(row.optBoolean("active"), row.optBoolean("blocked"), row.optBoolean("verified", true), serverTime(row.optString("until")), row.optInt("daysLeft"), row.optString("plan"), row.optBoolean("autoRenew"), row.optLong("balance"), row.text("link"),
    if (row.isNull("usedBytes")) null else row.optLong("usedBytes"), row.optLong("trafficBytes"), row.optJSONArray("usageDays").each { it.optString("day") to it.optLong("upload") + it.optLong("download") }, row.optInt("deviceCap"),
    row.optJSONObject("trial")?.let { it.optInt("days") to it.optLong("trafficBytes") }, row.optJSONArray("plans").each { Plan(it.optString("id"), it.optString("title"), it.optLong("price"), it.optInt("days"), it.optLong("trafficBytes"), it.optInt("deviceCap"), it.optBoolean("current"), it.optBoolean("canSwitch", true), it.optString("reason")) },
    row.optJSONArray("devices").each { Gadget(it.optString("id"), it.optString("name"), it.optString("link"), serverTime(it.optString("lastPull"))) })

/** The subscription of the account, inside the same screen as the button that connects. */
internal class CabinetStore(private val wire: ChatWire, private val context: Context) {
    var now by mutableStateOf<Cabinet?>(null)
    var problem by mutableStateOf<String?>(null); private set
    /** An old server: the page of the site has all this. */
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(""); private set
    val guest get() = !wire.signedIn()
    suspend fun load() {
        if (guest) { now = null; return }
        try { now = readCabinet(wire.get("/connect/desk")); problem = null; missing = false }
        catch (error: WireError) { if (error.status == 404) missing = true; problem = error.message }
    }
    private var order = ""
    fun act(scope: CoroutineScope, action: String, vararg pairs: Pair<String, Any?>, done: () -> Unit = { }) {
        if (busy.isNotEmpty()) return
        busy = action
        if (order.isEmpty()) order = UUID.randomUUID().toString()
        val key = if (action == "buy") order else UUID.randomUUID().toString()
        scope.launch {
            try { wire.post("/connect/desk", body("action" to action, "order" to key, *pairs), key); order = ""; Buzz.done(context); load(); done() }
            catch (error: WireError) { if (!error.offline) order = ""; Buzz.fail(context); context.toast(error.message.orEmpty()) } finally { busy = "" }
        }
    }
    fun owns(link: String): Boolean { val token = VpnMeter.tokenOf(link) ?: return false; return VpnMeter.tokenOf(now?.link) == token || now?.gadgets.orEmpty().any { VpnMeter.tokenOf(it.link) == token } }
}
private fun day(at: Long) = SimpleDateFormat("d MMMM", Locale(chatLang())).format(Date(at))

/** What is left of the plan, how long it lasts, and what a person can do with it. [link]: the subscription this phone uses now. */
@Composable
internal fun CabinetCard(store: CabinetStore, link: String, onSheet: (String) -> Unit, onUse: (String) -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val now = store.now
    if (now == null) { if (!store.guest && !store.missing) Column(Modifier.fillMaxWidth().plate(p).padding(18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { if (store.problem == null) Spinner(28.dp) else { Text(store.problem.orEmpty(), color = p.muted, fontSize = 14.sp); MainButton(tr("Повторить", "Try again", "Қайталау"), quiet = true) { scope.launch { store.load() } } } }; return }
    Column(Modifier.fillMaxWidth().plate(p, if (now.active) p.ok else p.accent, 28.dp).padding(16.dp), Arrangement.spacedBy(14.dp)) {
        if (now.active || now.blocked) {
            val part = if (now.total > 0) (now.used ?: 0L).toFloat() / now.total else 0f
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Box(Modifier.size(96.dp), Alignment.Center) {
                    val ink = if (part > .92f) p.danger else p.accent
                    Canvas(Modifier.fillMaxSize()) { val wide = 9.dp.toPx(); val box = Size(size.width - wide, size.height - wide); val from = Offset(wide / 2, wide / 2); drawArc(p.fg.copy(alpha = .08f), 0f, 360f, false, from, box, style = Stroke(wide)); if (part > 0f) drawArc(ink, -90f, 360f * part.coerceIn(.01f, 1f), false, from, box, style = Stroke(wide, cap = StrokeCap.Round)) }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(if (now.total > 0) "${((1 - part.coerceIn(0f, 1f)) * 100).toInt()}%" else "∞", fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold); Text(tr("осталось", "left", "қалды"), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp) }
                }
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Text(now.plans.firstOrNull { it.id == now.plan }?.title ?: if (now.plan == "trial") tr("Пробный период", "Trial", "Сынақ мерзімі") else "Connect", fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
                    Text(sizeText(now.used ?: 0) + if (now.total > 0) tr(" из ", " of ", " / ") + sizeText(now.total) else "", fontSize = 15.sp, lineHeight = 20.sp)
                    Text(if (now.blocked) tr("Подписка остановлена", "The subscription is paused", "Жазылым тоқтатылған") else tr("До ", "Until ", "Мерзімі: ") + day(now.until) + ", " + now.daysLeft + " " + tr(ofMany(now.daysLeft, "день", "дня", "дней"), if (now.daysLeft == 1) "day" else "days", "күн"), color = if (now.blocked || now.daysLeft <= 3) p.danger else p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
            if (now.days.any { it.second > 0 }) Days(trafficDays(now.days))
            if (link.isNotEmpty() && !store.owns(link) || link.isEmpty()) now.link?.let { own -> MainButton(tr("Использовать на этом телефоне", "Use on this phone", "Осы телефонда қолдану"), Modifier.fillMaxWidth()) { onUse(own) } }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { IconButton(Icons.Again, tr("Продлить", "Renew", "Ұзарту"), Modifier.weight(1f)) { onSheet("plans") }; IconButton(Lucide.Screens, tr("Устройства", "Devices", "Құрылғылар"), Modifier.weight(1f), quiet = true) { onSheet("gadgets") } }
            if (now.plan != "trial") Tick(tr("Продлевать автоматически", "Renew automatically", "Автоматты ұзарту"), now.renews) { store.act(scope, "renew", "on" to it) }
        } else {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Mark(Lucide.Shield, p.accentText, 52.dp); Column(Modifier.weight(1f)) { Text(if (now.until > 0) tr("Подписка закончилась", "The subscription has ended", "Жазылым аяқталды") else tr("Подписка Connect", "Connect subscription", "Connect жазылымы"), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold); Text(tr("Одна подписка на телефон и компьютер", "One subscription for the phone and the computer", "Телефон мен компьютерге бір жазылым"), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp) } }
            now.trial?.let { (days, bytes) -> MainButton(if (store.busy == "trial") tr("Включаю…", "Turning on…", "Қосылуда…") else tr("Попробовать бесплатно: ", "Try for free: ", "Тегін көру: ") + "$days " + tr(ofMany(days, "день", "дня", "дней"), "days", "күн") + ", " + sizeText(bytes), Modifier.fillMaxWidth(), enabled = store.busy.isEmpty()) { store.act(scope, "trial") { store.now?.link?.let(onUse) } } }
            MainButton(tr("Выбрать тариф", "Choose a plan", "Тариф таңдау"), Modifier.fillMaxWidth(), quiet = now.trial != null) { onSheet("plans") }
        }
    }
}
/** The last fourteen days up to the last known one; a day without traffic is an empty one, not a missing one. */
internal fun twoWeeks(days: List<Pair<String, Long>>): List<Pair<String, Long>> {
    val style = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC"); isLenient = false }
    val known = days.associate { it.first.take(10) to it.second }
    val last = known.keys.maxOrNull()?.let { try { style.parse(it) } catch (_: java.text.ParseException) { null } } ?: return days.takeLast(14)
    return (13 downTo 0).map { back -> style.format(java.util.Date(last.time - back * 86_400_000L)).let { it to (known[it] ?: 0L) } }
}
/** Two weeks at most, and not a row of empty days before the first one with traffic; a week is shown even when it was used once. */
internal fun trafficDays(days: List<Pair<String, Long>>): List<Pair<String, Long>> {
    val all = twoWeeks(days)
    val first = all.indexOfFirst { it.second > 0 }
    return if (first < 0) all.takeLast(7) else all.drop(minOf(first, maxOf(0, all.size - 7)))
}
private fun weekday(date: String) = try { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(date)?.let { SimpleDateFormat("EE", Locale(chatLang())).format(it) }.orEmpty() } catch (_: java.text.ParseException) { "" }
private fun shortDay(date: String) = date.split('-').drop(1).reversed().joinToString(".")
/** Traffic by day: a column for each, and the size of the one that is touched. An empty day is a dot, not a column. */
@Composable
internal fun Days(days: List<Pair<String, Long>>) {
    val p = LocalPalette.current
    val top = days.maxOf { it.second }.coerceAtLeast(1)
    var picked by remember(days) { mutableIntStateOf(days.lastIndex) }
    val rise = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, androidx.compose.animation.core.tween(620, easing = Motion.ease)) }
    val (date, bytes) = days[picked.coerceIn(days.indices)]
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
            Column { Text(tr("Трафик за ", "Traffic, ", "Трафик, ") + shortDay(date), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp); Text(sizeText(bytes), fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold) }
            Text("${days.size} ${tr(ofMany(days.size, "день", "дня", "дней"), "days", "күн")}: " + sizeText(days.sumOf { it.second }), color = p.muted, fontSize = 13.sp, lineHeight = 21.sp)
        }
        Row(Modifier.fillMaxWidth().height(96.dp), Arrangement.spacedBy(if (days.size > 9) 4.dp else 8.dp)) { for ((at, one) in days.withIndex()) {
            val on = at == picked
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Tab) { picked = at }.semantics(true) { selected = on; contentDescription = shortDay(one.first) + ": " + sizeText(one.second) }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Canvas(Modifier.weight(1f).fillMaxWidth()) {
                    if (one.second <= 0) { drawCircle(p.fg.copy(alpha = .16f), 2.5.dp.toPx(), Offset(size.width / 2, size.height - 3.dp.toPx())); return@Canvas }
                    val wide = minOf(size.width, 30.dp.toPx()); val tall = (size.height * one.second / top * rise.value).coerceAtLeast(6.dp.toPx())
                    drawRoundRect(if (on) p.accent else p.accent.copy(alpha = .38f), Offset((size.width - wide) / 2, size.height - tall), Size(wide, tall), androidx.compose.ui.geometry.CornerRadius(minOf(wide / 2, 8.dp.toPx(), tall / 2)))
                }
                Text(if (days.size > 9) one.first.takeLast(2).trimStart('0') else weekday(one.first), color = if (on) p.fg else p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
            }
        } }
    }
}
@Composable
internal fun PlansSheet(store: CabinetStore, onTopUp: () -> Unit, onBought: () -> Unit, onClose: () -> Unit) = Sheet(tr("Тариф Connect", "Connect plan", "Connect тарифі"), onClose) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val now = store.now ?: return@Sheet
    var id by remember { mutableStateOf(now.plans.firstOrNull { it.current }?.id ?: now.plans.firstOrNull { it.open }?.id.orEmpty()) }
    for (plan in now.plans) { val on = plan.id == id
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(22.dp)).background(if (on) p.tint else p.soft).border(1.dp, if (on) p.accent else Color.Transparent, RoundedCornerShape(22.dp)).clickable(plan.open, role = Role.RadioButton) { id = plan.id }.semantics { selected = on }.padding(15.dp), Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(plan.title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (plan.open) p.fg else p.muted); CoinText(coins(plan.price), color = p.accentText, fontWeight = FontWeight.Bold) }
            Text(listOf("${plan.days} " + tr(ofMany(plan.days, "день", "дня", "дней"), "days", "күн"), if (plan.bytes > 0) sizeText(plan.bytes) else tr("без лимита", "no limit", "шексіз"), tr("устройств: ", "devices: ", "құрылғы: ") + plan.devices).joinToString(", "), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
            if (!plan.open && plan.reason.isNotEmpty()) Text(plan.reason, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
    val plan = now.plans.firstOrNull { it.id == id }
    val short = (plan?.price ?: 0) - now.balance
    Text(if (!now.verified) tr("Сначала подтвердите почту в профиле.", "Confirm the email in the profile first.", "Алдымен профильде поштаны растаңыз.") else if (short > 0) tr("Не хватает: ", "You are short of ", "Жетпейді: ") + vubles(short) else tr("В кошельке: ", "In the wallet: ", "Әмиянда: ") + vubles(now.balance), Modifier.padding(horizontal = 6.dp, vertical = 6.dp), color = if (short > 0 || !now.verified) p.danger else p.muted, fontSize = 14.sp)
    MainButton(when { store.busy == "buy" -> tr("Оформляю…", "Buying…", "Рәсімделуде…"); short > 0 -> tr("Пополнить кошелёк", "Top up the wallet", "Әмиянды толтыру"); plan?.current == true -> tr("Продлить", "Renew", "Ұзарту"); else -> tr("Оформить", "Buy", "Рәсімдеу") }, Modifier.padding(top = 6.dp).fillMaxWidth(), enabled = store.busy.isEmpty() && plan != null && plan.open && (short > 0 || now.verified)) { if (short > 0) { onClose(); onTopUp() } else store.act(scope, "buy", "plan" to id) { onClose(); onBought() } }
}
@Composable
internal fun GadgetsSheet(store: CabinetStore, onClose: () -> Unit) = Sheet(tr("Устройства", "Devices", "Құрылғылар"), onClose) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val now = store.now ?: return@Sheet
    var name by remember { mutableStateOf("") }
    var sure by remember { mutableStateOf("") }
    Text(tr("У каждого устройства своя ссылка: потерянное можно отключить, не трогая остальные.", "Each device has its own link: a lost one can be cut off alone.", "Әр құрылғының өз сілтемесі бар: жоғалғанын бөлек өшіруге болады."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    for (gadget in now.gadgets) Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.soft).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(gadget.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (gadget.at > 0) tr("Обновлялось ", "Updated ", "Жаңарды: ") + listTime(gadget.at) else tr("Ещё не подключалось", "Not connected yet", "Әлі қосылмаған"), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp) }
            RoundButton(Icons.Copy, tr("Скопировать ссылку", "Copy the link", "Сілтемені көшіру"), { copyText(context, gadget.link) })
            RoundButton(Icons.Share, tr("Отправить ссылку", "Send the link", "Сілтемені жіберу"), { ChatFiles.shareText(context, gadget.link) })
            RoundButton(Icons.Trash, tr("Отключить", "Cut off", "Ажырату"), { if (sure == gadget.id) store.act(scope, "device-drop", "id" to gadget.id) else sure = gadget.id }, tint = if (sure == gadget.id) p.danger else null)
        }
        if (sure == gadget.id) Text(tr("Нажмите корзину ещё раз, чтобы отключить", "Tap the bin again to cut it off", "Ажырату үшін себетті тағы басыңыз"), Modifier.padding(bottom = 8.dp), color = p.danger, fontSize = 13.sp)
    }
    if (now.gadgets.size < now.most) { Line(tr("Новое устройство", "New device", "Жаңа құрылғы"), name, tr("Ноутбук, планшет, телевизор", "Laptop, tablet, TV", "Ноутбук, планшет, теледидар")) { name = it.take(40) }; MainButton(tr("Добавить", "Add", "Қосу"), Modifier.padding(top = 8.dp).fillMaxWidth(), enabled = store.busy.isEmpty() && name.trim().length >= 2) { store.act(scope, "device-add", "name" to name.trim()) { name = "" } } }
    else Text(tr("Больше устройств по этому тарифу добавить нельзя: ", "The plan allows no more devices: ", "Тариф бойынша бұдан көп құрылғы қосылмайды: ") + now.most, Modifier.padding(top = 12.dp), color = p.muted, fontSize = 14.sp)
}
