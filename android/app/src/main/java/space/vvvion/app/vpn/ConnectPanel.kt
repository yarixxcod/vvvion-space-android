package space.vvvion.app.vpn

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import space.vvvion.app.*
import space.vvvion.app.Icons
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One server of the list. [index] is its number in the subscription, -1 for the automatic choice. */
class ConnectServer(@JvmField val index: Int, @JvmField val name: String, @JvmField val detail: String)
class ConnectNotice(@JvmField val text: String, @JvmField val danger: Boolean, @JvmField val action: String?, @JvmField val run: Runnable?)
/** Everything the screen shows about the saved subscription and its settings. */
class ConnectView {
    @JvmField var linked = false
    /** The address of the saved subscription. */ @JvmField var link = ""
    @JvmField var selected = -1
    @JvmField var serverName = ""
    @JvmField var servers: List<ConnectServer> = emptyList()
    @JvmField var skipped: List<ConnectServer> = emptyList()
    @JvmField var notices: List<ConnectNotice> = emptyList()
    @JvmField var problem: String? = null
    @JvmField var mode = 0
    @JvmField var direct: List<String> = emptyList()
    @JvmField var proxied: List<String> = emptyList()
    @JvmField var apps = ""
    @JvmField var dns = ""
    @JvmField var quota = ""
    @JvmField var spent = -1f
    @JvmField var expires = ""
    @JvmField var expired = false
    @JvmField var updated = ""
    @JvmField var updating = false
    @JvmField var system = ""
}

class ConnectPanel(private val view: ComposeView, tokens: String?, light: Boolean, private val actions: Actions) {
    interface Actions {
        fun close()
        fun power()
        fun refresh()
        fun enterLink()
        fun pick(index: Int)
        fun mode(value: Int)
        fun dns()
        fun apps()
        fun system()
        fun licenses()
        fun cabinet()
        /** Takes the subscription of the account for this phone. */ fun use(link: String) { }
        fun wallet() { cabinet() }
        fun sites(direct: Boolean, list: List<String>)
        /** Milliseconds to a server while the VPN is off. Not on the main thread. */ fun ping(index: Int): Int
        fun clearJournal()
    }
    private var shown by mutableStateOf(ConnectView())
    private var state by mutableStateOf(VpnSession.State.OFF)
    private var watch by mutableStateOf(VpnWatch.EMPTY)
    /** Bytes down and up for the last minute, a pair for every second. */ private val pulse = mutableStateListOf<Pair<Long, Long>>()
    private var journal by mutableStateOf<List<VpnJournal.Event>>(emptyList())
    private var pings by mutableStateOf<Map<Int, Int>>(emptyMap())
    private var measuring by mutableIntStateOf(0)
    private val palette = ChatPalette.parse(tokens, light)

    /** The account signed in inside this app. Null in the preview. */
    internal var cabinet by mutableStateOf<CabinetStore?>(if (view.context is MainActivity) CabinetStore(BackendWire(view.context), view.context) else null)

    /** The card of the account says all this better than a notice. */
    fun knowsAccount() = cabinet?.let { !it.missing && !it.guest } == true

    init { view.setContent { PanelTheme(palette) { Screen() } } }

    fun show(next: ConnectView) { if (next.servers.map { it.name } != shown.servers.map { it.name }) pings = emptyMap(); shown = next }
    fun state(next: VpnSession.State) { if (VpnSession.active(next) != VpnSession.active(state)) pings = emptyMap(); state = next }
    internal fun watched(next: Any) { if (next is VpnWatch.View) { watch = next; if (next.delays().isNotEmpty()) pings = next.delays() } }
    /** Only for the preview. */ internal fun pulse(all: List<Pair<Long, Long>>) { pulse.clear(); pulse.addAll(all) }
    internal fun journal(next: List<*>) { journal = next.filterIsInstance<VpnJournal.Event>() }
    fun feed(next: Any?) { when (next) { is VpnWatch.View -> watched(next); is List<*> -> journal(next) } }

    private suspend fun measure() {
        if (measuring > 0) return
        measuring = 1
        try {
            if (VpnSession.active(state)) { VpnWatch.test(); delay(6_000) }
            else for (part in shown.servers.map { it.index }.chunked(6)) coroutineScope {
                val found = part.map { index -> async(Dispatchers.IO) { index to actions.ping(index) } }.awaitAll()
                pings = pings + found
            }
        } finally { measuring = 0 }
    }

    // ---------- the screen ----------

    @Composable
    private fun Screen() {
        val p = LocalPalette.current
        val now = shown
        var sheet by remember { mutableStateOf("") }
        var tries by remember { mutableIntStateOf(0) }
        val active = VpnSession.active(state)
        val account = cabinet?.takeIf { !it.missing && !it.guest }
        LaunchedEffect(cabinet, active) { cabinet?.load() }
        LaunchedEffect(tries, active, now.servers.size) { if (now.servers.isNotEmpty() && (tries > 0 || !active)) measure() }
        // The header stays where it is: scrolled away with the rest it was cut in the middle by the edge of the screen.
        Column(Modifier.fillMaxSize().background(p.bg), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 14.dp).height(66.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    IsleButton(Lucide.Left, tr("Назад", "Back", "Артқа"), actions::close)
                    Box(Modifier.weight(1f)) { Box(Modifier.height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(horizontal = 17.dp), Alignment.Center) { Text("VVVion Connect", Modifier.semantics { heading() }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) } }
                    if (now.linked) IsleButton(Icons.Again, tr("Обновить подписку", "Update the subscription", "Жазылымды жаңарту"), actions::refresh)
                }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 14.dp).padding(top = 8.dp, bottom = 28.dp), Arrangement.spacedBy(12.dp)) {
                Hero(now, active)
                WhySilent()
                for (notice in now.notices) Notice(notice)
                if (account != null) CabinetCard(account, now.link, { sheet = it }, actions::use)
                if (now.linked) {
                    ServerCard(now, active, { sheet = "servers" }) { sheet = "check" }
                    RouteCard(now, { sheet = it })
                    JournalCard { sheet = "journal" }
                }
                if (account == null || now.linked && !account.owns(now.link)) SubscriptionCard(now) else if (now.linked) Card { Setting(Icons.Again, tr("Список серверов", "The list of servers", "Серверлер тізімі"), now.updated) { actions.refresh() }; Setting(Lucide.Link, tr("Другая подписка", "Another subscription", "Басқа жазылым"), tr("Вставить ссылку", "Paste a link", "Сілтемені қою"), actions::enterLink) } else Card { Setting(Lucide.Link, tr("Своя подписка", "Your own subscription", "Өз жазылымыңыз"), tr("Вставить ссылку любого сервиса", "Paste a link of any service", "Кез келген қызметтің сілтемесін қою"), actions::enterLink) }
                Card { 
                    Setting(Lucide.Web, "DNS", now.dns, actions::dns)
                    Setting(Lucide.Shield, tr("Постоянный VPN", "Always-on VPN", "Тұрақты VPN"), now.system, actions::system)
                    Setting(Icons.Code, tr("Лицензии и исходный код", "Licences and source code", "Лицензиялар және бастапқы код"), "sing-box", actions::licenses)
                }
            }
            }
            Box(Modifier.fillMaxWidth().height(10.dp).background(Brush.verticalGradient(listOf(p.bg, p.bg.copy(alpha = 0f)))))
            }
        }
        when (sheet) {
            "servers" -> ServerSheet(now, { tries++ }) { sheet = "" }
            "direct" -> SitesSheet(true, now.direct) { sheet = "" }
            "proxied" -> SitesSheet(false, now.proxied) { sheet = "" }
            "journal" -> JournalSheet { sheet = "" }
            "check" -> CheckSheet(active) { sheet = "" }
            "plans" -> account?.let { store -> PlansSheet(store, actions::wallet, { if (!now.linked) store.now?.link?.let(actions::use) else actions.refresh() }) { sheet = "" } }
            "gadgets" -> account?.let { GadgetsSheet(it) { sheet = "" } }
        }
    }

    @Composable
    private fun Hero(now: ConnectView, active: Boolean) {
        val p = LocalPalette.current
        val waiting = state == VpnSession.State.STARTING || state == VpnSession.State.RECONNECTING
        val on = state == VpnSession.State.ON
        val tone by animateColorAsState(when (state) { VpnSession.State.ON -> p.ok; VpnSession.State.ERROR -> p.danger; VpnSession.State.OFF -> p.faint; else -> p.accent }, tween(420), label = "tone")
        val fill by animateFloatAsState(if (on) 1f else 0f, tween(620, easing = Motion.ease), label = "fill")
        val turning = if (waiting) rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(1_100, easing = LinearEasing)), label = "turn") else null
        val touch = remember { MutableInteractionSource() }
        val word = if (active) tr("Отключить", "Disconnect", "Ажырату") else if (now.linked) tr("Подключить", "Connect", "Қосу") else tr("Добавить подписку", "Add a subscription", "Жазылым қосу")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Brush.verticalGradient(listOf(lerp(p.elev, tone, .16f), p.elev))).border(1.dp, lerp(p.line, tone, .3f), RoundedCornerShape(30.dp)).padding(vertical = 26.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(176.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val wide = 5.dp.toPx()
                    val box = Size(size.width - wide, size.height - wide)
                    val from = Offset(wide / 2, wide / 2)
                    drawArc(p.fg.copy(alpha = .08f), 0f, 360f, false, from, box, style = Stroke(wide))
                    if (turning != null) drawArc(tone, turning.value - 90f, 84f, false, from, box, style = Stroke(wide, cap = StrokeCap.Round))
                    else if (fill > 0f) drawArc(tone, -90f, 360f * fill, false, from, box, style = Stroke(wide, cap = StrokeCap.Round))
                }
                Box(Modifier.size(138.dp).springy(touch, .95f).clip(CircleShape).background(lerp(lerp(p.isle, p.accent, if (active) 0f else .9f), tone, if (active) .2f else 0f))
                    .clickable(touch, ripple(), role = Role.Button, onClick = actions::power).semantics { contentDescription = word }, Alignment.Center) {
                    Glyph(if (now.linked) POWER else Icons.Plus, 50.dp, if (active) tone else p.accentFg)
                }
            }
            Spacer(Modifier.height(16.dp))
            AnimatedContent(state, transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(120))) }, label = "state") { value ->
                Text(when (value) {
                    VpnSession.State.ON -> tr("Подключено", "Connected", "Қосылды"); VpnSession.State.STARTING -> tr("Подключаюсь", "Connecting", "Қосылуда"); VpnSession.State.RECONNECTING -> tr("Восстанавливаю связь", "Reconnecting", "Байланыс қалпына келуде")
                    VpnSession.State.ERROR -> tr("Не получилось", "It did not work", "Болмады"); else -> if (now.linked) tr("Отключено", "Disconnected", "Өшірулі") else tr("Подписки пока нет", "No subscription yet", "Әзірге жазылым жоқ")
                }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
            }
            val current = now.servers.firstOrNull { it.index == watch.current() }?.name
            Text(when {
                state == VpnSession.State.ERROR -> now.problem.orEmpty()
                on -> (if (now.selected < 0 && current != null) tr("Авто", "Auto", "Авто") + " · " + current else now.serverName)
                active -> now.serverName
                now.linked -> tr("Интернет идёт напрямую", "The Internet goes directly", "Интернет тікелей жүреді")
                else -> tr("Возьмите её из аккаунта VVVion или вставьте ссылку", "Take it from your VVVion account or paste a link", "Оны VVVion аккаунтынан алыңыз немесе сілтемені қойыңыз")
            }, Modifier.padding(top = 3.dp), color = if (state == VpnSession.State.ERROR) p.danger else p.muted, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
            AnimatedVisibility(on) {
                val began = remember(journal, state) { journal.lastOrNull { it.kind() == VpnJournal.Kind.ON }?.at() ?: 0L }
                var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) { while (true) { tick = System.currentTimeMillis(); pulse.add(watch.down() to watch.up()); while (pulse.size > PULSE) pulse.removeAt(0); delay(1_000) } }
                DisposableEffect(Unit) { onDispose { pulse.clear() } }
                Column(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(14.dp)) {
                Pulse(pulse, ::speed)
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    Fact(Icons.Down, speed(watch.down()), tr("Приём", "Down", "Қабылдау"), p.accent)
                    Fact(Icons.Up, speed(watch.up()), tr("Отдача", "Up", "Жіберу"), p.ok)
                    Fact(CLOCK, if (began == 0L) "…" else clock(tick - began), tr("На связи", "Online", "Байланыста"))
                }
                }
            }
        }
    }
    /** The tunnel stands, the traffic does not go: say what the engine complains about instead of a turning circle. */
    @Composable
    private fun WhySilent() {
        var why by remember { mutableStateOf(VpnReason.NONE to "") }
        val silent = state == VpnSession.State.RECONNECTING
        LaunchedEffect(silent) { while (silent) { why = VvVpnService.reason() to VvVpnService.complaint(); delay(1_000) }; why = VpnReason.NONE to "" }
        val (reason, line) = why
        AnimatedVisibility(silent && reason != VpnReason.NONE) {
            val p = LocalPalette.current
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.danger.copy(alpha = .1f)).border(1.dp, p.danger.copy(alpha = .32f), RoundedCornerShape(20.dp)).padding(15.dp), Arrangement.spacedBy(8.dp)) {
                Text(when (reason) {
                    VpnReason.NAME -> tr("Не удаётся узнать адрес сервера. Провайдер мешает DNS, пробую другие.", "The address of the server cannot be found. The provider interferes with DNS, trying others.", "Сервер мекенжайы табылмады. Провайдер DNS-ке кедергі жасап тұр, басқаларын байқап көремін.")
                    VpnReason.SILENT -> tr("Сервер не отвечает. Скорее всего, эту сеть режет провайдер или сервер выключен. Попробуйте другой сервер.", "The server is silent. Most likely the provider blocks it or it is switched off. Try another server.", "Сервер жауап бермейді. Провайдер бұғаттаған немесе сервер өшірулі болуы мүмкін. Басқа серверді байқап көріңіз.")
                    VpnReason.REFUSED -> tr("Сервер отказал в соединении: на этом порту ничего не работает.", "The server refused the connection: nothing works on this port.", "Сервер қосылудан бас тартты: бұл портта ештеңе жұмыс істемейді.")
                    VpnReason.RESET -> tr("Соединение обрывают по дороге. Попробуйте сервер с другим протоколом.", "The connection is cut on the way. Try a server with another protocol.", "Байланыс жолда үзіледі. Басқа хаттамалы серверді байқап көріңіз.")
                    VpnReason.PASSWORD -> tr("Сервер не принял ключ. Обновите подписку.", "The server did not accept the key. Update the subscription.", "Сервер кілтті қабылдамады. Жазылымды жаңартыңыз.")
                    VpnReason.CERTIFICATE -> tr("Сертификат сервера не совпал с подпиской. Обновите её, а если не поможет, отпечаток на сервере устарел.", "The certificate of the server does not match the subscription. Update it; if that does not help, the fingerprint on the server is out of date.", "Сервер сертификаты жазылымға сәйкес емес. Оны жаңартыңыз; көмектеспесе, сервердегі таңба ескірген.")
                    VpnReason.REALITY -> tr("Сервер не узнал ключ Reality. Обновите подписку.", "The server did not recognise the Reality key. Update the subscription.", "Сервер Reality кілтін танымады. Жазылымды жаңартыңыз.")
                    else -> tr("Сервер ответил не так, как ждёт приложение. Проверьте его настройки.", "The server answered in an unexpected way. Check its settings.", "Сервер күтпеген жауап берді. Оның баптауларын тексеріңіз.")
                }, fontSize = 15.sp, lineHeight = 21.sp)
                if (line.isNotEmpty()) Text(line, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        }
    }

    @Composable
    private fun Fact(icon: ImageVector, value: String, name: String, tint: Color? = null) = Column(Modifier.widthIn(min = 84.dp).clearAndSetSemantics { contentDescription = "$name: $value" }, horizontalAlignment = Alignment.CenterHorizontally) {
        val p = LocalPalette.current
        Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Glyph(icon, 15.dp, tint ?: p.accentText); Text(value, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        Text(name, color = p.muted, fontSize = 13.sp, lineHeight = 16.sp)
    }

    @Composable
    private fun Notice(notice: ConnectNotice) {
        val p = LocalPalette.current
        val tone = if (notice.danger) p.danger else p.accent
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tone.copy(alpha = .1f)).border(1.dp, tone.copy(alpha = .32f), RoundedCornerShape(20.dp)).padding(15.dp), Arrangement.spacedBy(10.dp)) {
            Text(notice.text, fontSize = 15.sp, lineHeight = 21.sp)
            if (notice.action != null && notice.run != null) MainButton(notice.action) { notice.run.run() }
        }
    }

    @Composable
    private fun ServerCard(now: ConnectView, active: Boolean, onPick: () -> Unit, onCheck: () -> Unit) = Card {
        val p = LocalPalette.current
        val at = if (now.selected >= 0) now.selected else watch.current().takeIf { active } ?: -1
        val ping = if (at >= 0) pings[at] else pings.values.filter { it > 0 }.minOrNull()
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(now.servers.isNotEmpty(), role = Role.Button, onClick = onPick).padding(8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(p.tint), Alignment.Center) { Glyph(if (now.selected < 0) Icons.Spark else Lucide.Pin, 21.dp, p.accentText) }
            Column(Modifier.weight(1f)) {
                Text(now.serverName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (now.selected < 0) tr("Самый быстрый сервер", "The fastest server", "Ең жылдам сервер") else now.servers.firstOrNull { it.index == now.selected }?.detail.orEmpty(), color = p.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PingBadge(ping, measuring > 0)
            Glyph(Lucide.Next, 18.dp, p.muted)
        }
        Setting(Lucide.Waves, tr("Проверить сайты", "Check the sites", "Сайттарды тексеру"), tr("Что открывается прямо сейчас и как быстро", "What opens right now and how fast", "Қазір не ашылады және қаншалықты жылдам"), onCheck)
    }

    @Composable
    private fun RouteCard(now: ConnectView, onSheet: (String) -> Unit) = Card {
        val p = LocalPalette.current
        CardTitle(tr("Что пускать через VPN", "What goes through the VPN", "VPN арқылы не өтеді"))
        val names = listOf(tr("Всё", "Everything", "Бәрі"), tr("Кроме своих", "Except local", "Жергіліктіден басқа"), tr("Только блок.", "Blocked only", "Тек бұғатталған"))
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(17.dp)).background(p.soft).padding(4.dp)) {
            names.forEachIndexed { index, name ->
                val chosen = now.mode == index
                Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(if (chosen) lerp(p.isle, p.wash, if (p.light) .3f else .25f) else Color.Transparent).clickable(role = Role.RadioButton) { actions.mode(index) }.semantics { selected = chosen }.padding(horizontal = 4.dp), Alignment.Center) {
                    Text(name, color = if (chosen) p.fg else p.muted, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                }
            }
        }
        Text(when (now.mode) {
            1 -> tr("Сайты России и Казахстана открываются напрямую, остальные через VPN.", "Sites of Russia and Kazakhstan open directly, the rest through the VPN.", "Ресей мен Қазақстан сайттары тікелей, қалғаны VPN арқылы ашылады.")
            2 -> tr("Через VPN идут только заблокированные сайты, остальное напрямую.", "Only blocked sites go through the VPN, the rest directly.", "VPN арқылы тек бұғатталған сайттар, қалғаны тікелей өтеді.")
            else -> tr("Весь интернет идёт через VPN.", "The whole Internet goes through the VPN.", "Бүкіл интернет VPN арқылы өтеді.")
        }, Modifier.padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 4.dp), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        val none = tr("Список пуст", "The list is empty", "Тізім бос")
        Setting(Lucide.Plane, tr("Сайты напрямую", "Sites that go directly", "Тікелей сайттар"), now.direct.joinToString(", ", limit = 3) { VpnSites.shown(it) }.ifEmpty { none }) { onSheet("direct") }
        Setting(Lucide.Key, tr("Сайты всегда через VPN", "Sites always through the VPN", "Әрқашан VPN арқылы"), now.proxied.joinToString(", ", limit = 3) { VpnSites.shown(it) }.ifEmpty { none }) { onSheet("proxied") }
        Setting(Lucide.Screens, tr("Приложения", "Apps", "Қолданбалар"), now.apps, actions::apps)
    }

    // ---------- the journal ----------

    @Composable
    private fun JournalCard(onOpen: () -> Unit) = Card {
        val p = LocalPalette.current
        val now = remember(journal, state) { System.currentTimeMillis() }
        val live = VpnSession.active(state)
        val sum = remember(journal, now) { VpnJournal.summary(journal, now - DAY, now, live) }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Связь за сутки", "The last 24 hours", "Соңғы тәулік"), fontWeight = FontWeight.SemiBold)
                Text(when {
                    journal.isEmpty() -> tr("Здесь появятся обрывы и их причины", "Breaks and their reasons will appear here", "Мұнда үзілістер мен себептері шығады")
                    sum.drops() == 0 -> tr("Без обрывов", "No breaks", "Үзіліссіз") + if (sum.upMs() > 0) " · " + span(sum.upMs()) else ""
                    else -> tr("Обрывов", "Breaks", "Үзіліс") + ": ${sum.drops()} · " + cause(sum.mainCause())
                }, color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
            }
            Glyph(Lucide.Next, 18.dp, p.muted)
        }
        if (journal.isNotEmpty()) DayLine(journal, now, live)
    }
    /** A day by the hour: a column is the traffic of the hour (or, for a subscription of another service, how much of it was online), a red mark is a break. */
    @Composable
    private fun DayLine(events: List<VpnJournal.Event>, now: Long, live: Boolean) {
        val p = LocalPalette.current
        val bytes by produceState(sampleHours ?: emptyMap(), events, live) { while (sampleHours == null) { value = withContext(Dispatchers.IO) { VpnMeter.hours(view.context) }; delay(30_000) } }
        val hours = remember(events, now, live, bytes) { byHour(stretches(events, now - DAY, now, live), bytes, now) }
        val top = hours.maxOf { it.bytes }
        val busiest = hours.maxBy { it.bytes }
        val style = remember { SimpleDateFormat("HH:mm", Locale.ROOT) }
        val rise = remember { Animatable(0f) }
        LaunchedEffect(Unit) { rise.animateTo(1f, tween(620, easing = Motion.ease)) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp).clearAndSetSemantics { contentDescription = tr("Связь по часам", "The connection by the hour", "Байланыс сағат бойынша") }) {
            Canvas(Modifier.fillMaxWidth().height(78.dp)) {
                val step = size.width / hours.size; val wide = (step - 3.dp.toPx()).coerceAtLeast(2f); val head = 9.dp.toPx(); val room = size.height - head
                for ((at, hour) in hours.withIndex()) {
                    val left = step * at + (step - wide) / 2
                    if (hour.online <= 0f && hour.broken <= 0f) { drawCircle(p.fg.copy(alpha = .16f), 1.8.dp.toPx(), Offset(left + wide / 2, size.height - 2.dp.toPx())); continue }
                    // The root keeps a quiet hour visible beside a film; an online hour is never lower than a small step.
                    val part = if (top > 0) .14f + .86f * kotlin.math.sqrt(hour.bytes.toFloat() / top) else .14f + .86f * hour.online
                    val tall = (room * part * rise.value).coerceAtLeast(3.dp.toPx())
                    if (hour.online > 0f) drawRoundRect(Brush.verticalGradient(listOf(p.ok, lerp(p.ok, p.elev, .45f)), size.height - tall, size.height), Offset(left, size.height - tall), Size(wide, tall), CornerRadius(minOf(wide / 2, 4.dp.toPx())))
                    if (hour.broken > 0f) drawCircle(p.danger, minOf(3.dp.toPx(), wide / 2), Offset(left + wide / 2, (if (hour.online > 0f) size.height - tall else size.height) - 5.dp.toPx()))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 5.dp), Arrangement.SpaceBetween) { for (part in 0..2) Text(if (part == 2) tr("сейчас", "now", "қазір") else style.format(Date(now - DAY + DAY / 2 * part)), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp) }
            Text(if (top > 0) tr("Высота столбика: трафик за час. Больше всего в ", "The height is the traffic of the hour. Most at ", "Бағана биіктігі: сағаттық трафик. Ең көбі ") + style.format(Date(busiest.from)) + ", " + sizeText(top) else tr("Высота столбика: сколько минут часа была связь", "The height is how much of the hour was online", "Бағана биіктігі: сағаттың қанша минуты байланыста болды"), Modifier.padding(top = 4.dp), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
    /** Only for the preview. */ internal var sampleHours: Map<Long, Long>? = null
    @Composable
    private fun JournalSheet(onClose: () -> Unit) = Sheet(tr("Как держалась связь", "How the connection held", "Байланыс қалай болды"), onClose) {
        val p = LocalPalette.current
        var days by remember { mutableIntStateOf(1) }
        val now = remember { System.currentTimeMillis() }
        val live = VpnSession.active(state)
        val from = now - DAY * days
        val sum = remember(journal, days) { VpnJournal.summary(journal, from, now, live) }
        Row(Modifier.clip(RoundedCornerShape(15.dp)).background(p.soft).padding(3.dp)) { for ((value, name) in listOf(1 to tr("Сутки", "Day", "Тәулік"), 7 to tr("Неделя", "Week", "Апта"), 30 to tr("Месяц", "Month", "Ай"))) Pill(name, days == value) { days = value } }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
            Stat(span(sum.upMs()), tr("на связи", "online", "байланыста")); Stat("${sum.drops()}", tr("обрывов", "breaks", "үзіліс")); Stat(if (sum.drops() == 0) "0" else span(sum.downMs() / sum.drops()), tr("в среднем до связи", "average recovery", "орташа қалпына келу"))
        }
        if (sum.causes().isNotEmpty()) {
            Text(tr("Почему рвалось", "Why it broke", "Неге үзілді"), Modifier.padding(bottom = 6.dp), fontWeight = FontWeight.SemiBold)
            for ((why, count) in sum.causes().entries.sortedByDescending { it.value }) Column(Modifier.padding(bottom = 9.dp)) {
                Row { Text(cause(why), Modifier.weight(1f), fontSize = 15.sp); Text("$count", color = p.muted, fontSize = 15.sp) }
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(p.soft)) { Box(Modifier.fillMaxWidth(count.toFloat() / sum.drops()).fillMaxHeight().clip(CircleShape).background(p.accent)) }
            }
            Text(advice(sum.mainCause()), Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.tint).padding(13.dp), fontSize = 14.sp, lineHeight = 20.sp)
        }
        Text(tr("События", "Events", "Оқиғалар"), Modifier.padding(top = 16.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold)
        val rows = journal.filter { it.at() >= from }.asReversed().take(80)
        if (rows.isEmpty()) Text(tr("За это время ничего не было", "Nothing happened in this time", "Бұл уақытта ештеңе болмады"), Modifier.padding(vertical = 10.dp), color = p.muted)
        for (event in rows) Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
            val (name, tone) = when (event.kind()) {
                VpnJournal.Kind.ON -> tr("Подключено", "Connected", "Қосылды") to p.ok; VpnJournal.Kind.BACK -> tr("Связь вернулась", "The connection is back", "Байланыс оралды") to p.ok
                VpnJournal.Kind.LOST -> tr("Обрыв", "A break", "Үзіліс") to p.danger; VpnJournal.Kind.FAIL -> tr("Не подключилось", "Did not connect", "Қосылмады") to p.danger; else -> tr("Отключено", "Disconnected", "Өшірілді") to p.faint
            }
            Box(Modifier.padding(top = 7.dp).size(9.dp).clip(CircleShape).background(tone))
            Column(Modifier.weight(1f)) {
                Text(name + if (event.kind() == VpnJournal.Kind.BACK) tr(" через ", " after ", " · ") + span(event.ms()) else "", fontSize = 15.sp, lineHeight = 20.sp)
                Text(listOf(if (event.cause() == VpnJournal.Cause.NONE) "" else cause(event.cause()), event.server().ifEmpty { tr("Авто", "Auto", "Авто") }, when (event.net()) { "wifi" -> "Wi-Fi"; "mobile" -> tr("мобильная сеть", "mobile network", "мобильді желі"); else -> "" }).filter { it.isNotEmpty() }.joinToString(" · "), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Text(SimpleDateFormat(if (days == 1) "HH:mm" else "dd.MM HH:mm", Locale.ROOT).format(Date(event.at())), color = p.faint, fontSize = 13.sp)
        }
        if (journal.isNotEmpty()) ActionRow(Icons.Trash, tr("Очистить журнал", "Clear the journal", "Журналды тазалау"), true) { actions.clearJournal(); onClose() }
        Text(tr("Журнал хранится только на этом телефоне. В нём нет адресов и открытых сайтов.", "The journal is kept only on this phone. It has no addresses and no visited sites.", "Журнал тек осы телефонда сақталады. Онда мекенжайлар мен ашылған сайттар жоқ."), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = p.faint, fontSize = 13.sp, lineHeight = 17.sp)
    }
    @Composable
    private fun RowScope.Stat(value: String, name: String) { val p = LocalPalette.current; Column(Modifier.weight(1f).clip(RoundedCornerShape(17.dp)).background(p.soft).padding(12.dp)) { Text(value, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1); Text(name, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp) } }

    // ---------- sheets ----------

    @Composable
    private fun ServerSheet(now: ConnectView, onMeasure: () -> Unit, onClose: () -> Unit) = Sheet(null, onClose, scroll = false) {
        val p = LocalPalette.current
        var find by remember { mutableStateOf("") }
        var fast by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Серверы", "Servers", "Серверлер"), Modifier.weight(1f).semantics { heading() }, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Pill(tr("Быстрые сверху", "Fastest first", "Жылдамы жоғарыда"), fast) { fast = !fast }
            RoundButton(Icons.Again, tr("Измерить пинг", "Measure the ping", "Пингті өлшеу"), onMeasure, enabled = measuring == 0) { if (measuring > 0) Spinner(26.dp) }
        }
        if (now.servers.size > 7) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(46.dp).clip(CircleShape).background(p.soft).padding(horizontal = 15.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(Lucide.Find, 18.dp, p.muted); Field(find, { find = it.take(60) }, tr("Название или протокол", "Name or protocol", "Атауы не протокол"), Modifier.weight(1f)) }
        val rows = now.servers.filter { find.isBlank() || (it.name + " " + it.detail).contains(find.trim(), true) }.let { list -> if (fast) list.sortedBy { pings[it.index]?.takeIf { ms -> ms > 0 } ?: Int.MAX_VALUE } else list }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            if (find.isBlank()) item(key = "auto") { ServerRow(ConnectServer(-1, tr("Автоматически", "Automatic", "Автоматты"), tr("Самый быстрый, меняется сам", "The fastest one, changes by itself", "Ең жылдамы, өзі ауысады")), now.selected < 0, pings.values.filter { it > 0 }.minOrNull()) { actions.pick(-1); onClose() } }
            items(rows, key = { it.index }) { ServerRow(it, it.index == now.selected, pings[it.index], VpnSession.active(state) && watch.current() == it.index) { actions.pick(it.index); onClose() } }
            if (now.skipped.isNotEmpty()) item(key = "skipped") { Text(tr("Приложение не умеет", "Not supported by the app", "Қолданба қолдамайды") + ": " + now.skipped.joinToString(", ") { it.name + if (it.detail.isEmpty()) "" else " (${it.detail})" }, Modifier.padding(12.dp), color = p.faint, fontSize = 13.sp, lineHeight = 18.sp) }
            if (rows.isEmpty() && find.isNotBlank()) item(key = "none") { Text(tr("Такого сервера нет", "No such server", "Мұндай сервер жоқ"), Modifier.padding(16.dp), color = p.muted) }
        }
    }
    @Composable
    private fun ServerRow(server: ConnectServer, on: Boolean, ping: Int?, working: Boolean = false, onClick: () -> Unit) {
        val p = LocalPalette.current
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(17.dp)).background(if (on) p.tint else Color.Transparent).clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).border(if (on) 7.dp else 2.dp, if (on) p.accent else p.line, CircleShape))
            Column(Modifier.weight(1f)) { Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(server.detail + if (working) " · " + tr("работает сейчас", "in use now", "қазір жұмыс істеуде") else "", color = if (working) p.ok else p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            PingBadge(ping, measuring > 0 && ping == null)
        }
    }
    /** The number speaks for itself; the bars repeat it for a quick look. */
    @Composable
    private fun PingBadge(ping: Int?, busy: Boolean) {
        val p = LocalPalette.current
        if (ping == null) { if (busy) Spinner(16.dp); return }
        val level = when { ping <= 0 -> 0; ping < 120 -> 3; ping < 280 -> 2; else -> 1 }
        val tone = if (level == 0) p.danger else if (level == 1) p.muted else p.ok
        Row(Modifier.clearAndSetSemantics { contentDescription = if (ping <= 0) tr("не отвечает", "no answer", "жауап жоқ") else "$ping ms" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Canvas(Modifier.size(14.dp, 13.dp)) { for (bar in 0..2) { val tall = size.height * (.4f + .3f * bar); drawRoundRect(if (bar < level) tone else p.fg.copy(alpha = .16f), Offset(bar * 5.2.dp.toPx(), size.height - tall), Size(3.4.dp.toPx(), tall), CornerRadius(1.5.dp.toPx())) } }
            Text(if (ping <= 0) tr("нет ответа", "no answer", "жауап жоқ") else "$ping ${tr("мс", "ms", "мс")}", color = if (level == 0) p.danger else p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
        }
    }
    @Composable
    private fun SitesSheet(direct: Boolean, saved: List<String>, onClose: () -> Unit) = Sheet(if (direct) tr("Сайты напрямую", "Sites that go directly", "Тікелей сайттар") else tr("Сайты всегда через VPN", "Sites always through the VPN", "Әрқашан VPN арқылы"), onClose) {
        val p = LocalPalette.current
        var list by remember { mutableStateOf(saved) }
        var text by remember { mutableStateOf("") }
        var wrong by remember { mutableStateOf(false) }
        fun put(next: List<String>) { list = next; actions.sites(direct, next) }
        fun add() { val found = VpnSites.read(text); wrong = found.isEmpty(); if (found.isNotEmpty()) { put((list + found).distinct().take(VpnSites.MAX)); text = "" } }
        Text(if (direct) tr("Эти сайты откроются без VPN, как обычно. Удобно для банков, госуслуг и доставки.", "These sites open without the VPN. Handy for banks and government services.", "Бұл сайттар VPN-сіз ашылады. Банктер мен мемлекеттік қызметтерге ыңғайлы.") else tr("Эти сайты пойдут через VPN при любой настройке выше.", "These sites go through the VPN whatever is chosen above.", "Бұл сайттар кез келген баптауда VPN арқылы өтеді."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        Row(Modifier.padding(vertical = 12.dp).fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(p.soft).border(1.dp, if (wrong) p.danger else p.hair, RoundedCornerShape(25.dp)).padding(start = 17.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(text, { text = it.take(4_000); wrong = false }, "example.com", Modifier.weight(1f).padding(vertical = 12.dp), lines = 3, capital = false)
            AccentButton(Icons.Plus, tr("Добавить", "Add", "Қосу"), ::add, enabled = text.isNotBlank())
        }
        if (wrong) Text(tr("Это не похоже на адрес сайта", "This does not look like a site", "Бұл сайт мекенжайына ұқсамайды"), color = p.danger, fontSize = 14.sp)
        for (site in list) Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(VpnSites.shown(site), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); RoundButton(Icons.Close, tr("Убрать", "Remove", "Алып тастау") + ": " + site, { put(list - site) }) }
        val ideas = (if (direct) listOf("gosuslugi.ru", "sberbank.ru", "tbank.ru", "kaspi.kz", "egov.kz") else listOf("instagram.com", "youtube.com", "discord.com", "chatgpt.com")) - list.toSet()
        if (ideas.isNotEmpty()) @OptIn(ExperimentalLayoutApi::class) FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(7.dp), Arrangement.spacedBy(7.dp)) {
            for (site in ideas) Row(Modifier.heightIn(min = 40.dp).clip(CircleShape).border(1.dp, p.line, CircleShape).clickable(role = Role.Button) { put(list + site) }.padding(horizontal = 13.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Glyph(Icons.Plus, 14.dp, p.accentText); Text(site, fontSize = 14.sp) }
        }
        Text(tr("Поддомены входят сами. Изменения сработают после переподключения.", "Subdomains are included. Changes apply after reconnecting.", "Ішкі домендер өзі кіреді. Өзгерістер қайта қосылғаннан кейін іске қосылады."), Modifier.padding(top = 12.dp), color = p.faint, fontSize = 13.sp, lineHeight = 17.sp)
    }
    @Composable
    private fun CheckSheet(active: Boolean, onClose: () -> Unit) = Sheet(tr("Проверка сайтов", "Site check", "Сайттарды тексеру"), onClose) {
        val p = LocalPalette.current
        var run by remember { mutableIntStateOf(0) }
        var found by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
        LaunchedEffect(run) { found = emptyMap(); coroutineScope { for ((_, address) in CHECKS) async { val ms = withContext(Dispatchers.IO) { visit(address) }; found = found + (address to ms) } } }
        Text(if (active) tr("Проверяю через VPN и с вашими правилами.", "Checked through the VPN and with your rules.", "VPN арқылы, ережелеріңізбен тексеремін.") else tr("VPN выключен, проверяю обычный интернет.", "The VPN is off, checking the usual Internet.", "VPN өшірулі, әдеттегі интернетті тексеремін."), Modifier.padding(bottom = 8.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        for ((name, address) in CHECKS) Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.weight(1f)); PingBadge(found[address], true) }
        MainButton(tr("Проверить ещё раз", "Check again", "Қайта тексеру"), Modifier.padding(top = 10.dp).fillMaxWidth(), enabled = found.size == CHECKS.size, quiet = true) { run++ }
    }

    // ---------- the subscription ----------

    @Composable
    private fun SubscriptionCard(now: ConnectView) = Card {
        val p = LocalPalette.current
        CardTitle(if (cabinet?.guest == false) tr("Подключённая подписка", "The subscription in use", "Қосылған жазылым") else tr("Подписка", "Subscription", "Жазылым"))
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
            if (!now.linked) {
                MainButton(tr("Вставить ссылку", "Paste a link", "Сілтемені қою"), Modifier.fillMaxWidth()) { actions.enterLink() }
                MainButton(tr("Открыть Connect на сайте", "Open Connect on the site", "Connect-ті сайтта ашу"), Modifier.fillMaxWidth(), quiet = true) { actions.cabinet() }
                return@Column
            }
            Text(now.quota, fontSize = 15.sp, lineHeight = 21.sp)
            if (now.spent >= 0f) Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(p.soft)) { Box(Modifier.fillMaxWidth(now.spent.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(if (now.spent > .92f) p.danger else p.accent)) }
            if (now.expires.isNotEmpty()) Text(now.expires, color = if (now.expired) p.danger else p.muted, fontSize = 14.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (now.updating) Spinner(14.dp); Text(now.updated, color = p.muted, fontSize = 14.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MainButton(tr("Заменить ссылку", "Replace the link", "Сілтемені ауыстыру"), quiet = true) { actions.enterLink() }; MainButton(tr("Продлить", "Renew", "Ұзарту"), quiet = true) { actions.cabinet() } }
        }
    }

    // ---------- small parts ----------

    @Composable
    private fun Card(content: @Composable ColumnScope.() -> Unit) { val p = LocalPalette.current; Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(p.elev).border(1.dp, p.line, RoundedCornerShape(26.dp)).padding(8.dp), content = content) }
    @Composable
    private fun CardTitle(text: String) = Text(text, Modifier.padding(start = 12.dp, top = 8.dp, bottom = 10.dp).semantics { heading() }, fontWeight = FontWeight.SemiBold)
    @Composable
    private fun Setting(icon: ImageVector, name: String, value: String, onClick: () -> Unit) {
        val p = LocalPalette.current
        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Glyph(icon, 20.dp, p.accentText)
            Column(Modifier.weight(1f)) { Text(name, fontSize = 16.sp, lineHeight = 21.sp); if (value.isNotEmpty()) Text(value, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Glyph(Lucide.Next, 17.dp, p.faint)
        }
    }

    private class HourOf(val from: Long, val online: Float, val broken: Float, val bytes: Long)
    private class Stretch(val from: Long, val to: Long, val on: Boolean)
    private companion object {
        const val DAY = 86_400_000L
        const val HOUR_MS = 3_600_000L
        private val POWER by lazy { ImageVector.Builder("power", 24.dp, 24.dp, 24f, 24f).apply { for (path in listOf("M12 3v9", "M18.4 6.600a9 9 0 1 1-12.800 0")) addPath(androidx.compose.ui.graphics.vector.addPathNodes(path), stroke = androidx.compose.ui.graphics.SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) }.build() }
        private val CLOCK by lazy { ImageVector.Builder("clock", 24.dp, 24.dp, 24f, 24f).apply { for (path in listOf("M2 12a10 10 0 1 0 20 0a10 10 0 1 0-20 0", "M12 6v6l4 2")) addPath(androidx.compose.ui.graphics.vector.addPathNodes(path), stroke = androidx.compose.ui.graphics.SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) }.build() }
        private val CHECKS = listOf("VVVion" to "https://vvvion.space/robots.txt", "Google" to "https://www.google.com/generate_204", "YouTube" to "https://www.youtube.com/generate_204", "Telegram" to "https://telegram.org/robots.txt", "Instagram" to "https://www.instagram.com/robots.txt", "ChatGPT" to "https://chatgpt.com/robots.txt", "Яндекс" to "https://ya.ru/robots.txt")
        private val HTTP by lazy { okhttp3.OkHttpClient.Builder().callTimeout(9, TimeUnit.SECONDS).followRedirects(false).build() }

        /** How long a site takes to answer; the first connection is counted too, as it is for a person. */
        private fun visit(address: String): Int = try {
            val start = System.nanoTime()
            HTTP.newCall(okhttp3.Request.Builder().url(address).header("User-Agent", "Mozilla/5.0").build()).execute().use { it.code }
            ((System.nanoTime() - start) / 1_000_000).toInt().coerceAtLeast(1)
        } catch (_: java.io.IOException) { -1 }

        /** Twenty-four hours up to this one: which part of each was online and which was broken. */
        private fun byHour(parts: List<Stretch>, bytes: Map<Long, Long>, now: Long): List<HourOf> = (23 downTo 0).map { back ->
            val hour = now / HOUR_MS - back; val from = hour * HOUR_MS; val to = from + HOUR_MS
            fun share(on: Boolean) = parts.filter { it.on == on }.sumOf { (minOf(it.to, to) - maxOf(it.from, from)).coerceAtLeast(0) }.toFloat() / HOUR_MS
            HourOf(from, share(true), share(false), bytes[hour] ?: 0L)
        }
        private fun stretches(events: List<VpnJournal.Event>, from: Long, now: Long, live: Boolean): List<Stretch> {
            val out = ArrayList<Stretch>()
            var start = -1L
            var on = false
            fun close(at: Long) { if (start >= 0 && at > from) out += Stretch(maxOf(start, from), at, on); start = -1 }
            for (event in events) when (event.kind()) {
                VpnJournal.Kind.ON, VpnJournal.Kind.BACK -> { close(event.at()); start = event.at(); on = true }
                VpnJournal.Kind.LOST -> { close(event.at()); start = event.at(); on = false }
                else -> close(event.at())
            }
            if (live) close(now)
            return out
        }
        fun speed(bytes: Long): String = when { bytes < 1_000 -> "0"; bytes < 1_000_000 -> "${bytes / 1_000} ${tr("КБ/с", "KB/s", "КБ/с")}"; else -> String.format(Locale.ROOT, "%.1f ", bytes / 1_000_000.0) + tr("МБ/с", "MB/s", "МБ/с") }
        fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.ROOT, s / 60, s % 60) }
        fun span(ms: Long): String { val s = ms / 1000; return when { s < 60 -> "$s ${tr("с", "s", "с")}"; s < 3600 -> "${s / 60} ${tr("мин", "min", "мин")}"; else -> "${s / 3600} ${tr("ч", "h", "сағ")}" + if (s / 60 % 60 > 0) " ${s / 60 % 60} ${tr("мин", "min", "мин")}" else "" } }
        private fun cause(value: VpnJournal.Cause): String = when (value) {
            VpnJournal.Cause.USER -> tr("отключили вы", "you turned it off", "сіз өшірдіңіз"); VpnJournal.Cause.NETWORK_GONE -> tr("пропала сеть телефона", "the phone lost its network", "телефон желісі жоғалды")
            VpnJournal.Cause.NETWORK_CHANGED -> tr("сменилась сеть", "the network changed", "желі ауысты"); VpnJournal.Cause.NO_INTERNET -> tr("в сети не было интернета", "the network had no Internet", "желіде интернет болмады")
            VpnJournal.Cause.SERVER -> tr("сервер не отвечал", "the server did not answer", "сервер жауап бермеді"); VpnJournal.Cause.OTHER_VPN -> tr("включился другой VPN", "another VPN started", "басқа VPN қосылды")
            VpnJournal.Cause.SYSTEM -> tr("остановил Android", "stopped by Android", "Android тоқтатты"); VpnJournal.Cause.PERMISSION -> tr("нет разрешения на VPN", "no VPN permission", "VPN рұқсаты жоқ")
            VpnJournal.Cause.ENGINE -> tr("не запустился движок", "the engine did not start", "қозғалтқыш іске қосылмады"); else -> tr("причина неизвестна", "unknown reason", "себебі белгісіз")
        }
        private fun advice(value: VpnJournal.Cause): String = when (value) {
            VpnJournal.Cause.SERVER -> tr("Чаще всего молчал сервер. Выберите «Автоматически» или сервер с меньшим пингом.", "Mostly the server was silent. Choose “Automatic” or a server with a lower ping.", "Көбіне сервер үндемеді. «Автоматты» не пингі аз серверді таңдаңыз.")
            VpnJournal.Cause.NETWORK_CHANGED -> tr("Телефон переходил между Wi-Fi и мобильной сетью. Это нормально, связь возвращается сама.", "The phone moved between Wi-Fi and mobile. This is normal, the connection comes back by itself.", "Телефон Wi-Fi мен мобильді желі арасында ауысты. Бұл қалыпты, байланыс өзі оралады.")
            VpnJournal.Cause.NETWORK_GONE, VpnJournal.Cause.NO_INTERNET -> tr("Дело в самой сети, а не в VPN: проверьте Wi-Fi или сигнал оператора.", "It is the network and not the VPN: check the Wi-Fi or the mobile signal.", "Мәселе VPN-де емес, желіде: Wi-Fi не оператор сигналын тексеріңіз.")
            else -> tr("Если повторяется, обновите подписку и подключитесь ещё раз.", "If it repeats, update the subscription and connect again.", "Қайталанса, жазылымды жаңартып, қайта қосылыңыз.")
        }
    }
}

/** The look of the native chats for screens that need neither an account nor the network of the site. */
@Composable
private fun PanelTheme(palette: ChatPalette, content: @Composable () -> Unit) = ChatTheme(palette, null, null) { Box(Modifier.tapBuzz(LocalContext.current)) { content() } }
