package space.vvvion.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Glass = Color(0xB31B1230)
private val GoldFill = Brush.verticalGradient(listOf(Color(0xFFFFDF86), Color(0xFFF3B640)))
private val GoldInk = Color(0xFF3A2204)
private fun hours(book: CareerBook, s: Career) = (book.awayMs(s) / CareerBook.HOUR).toInt()

/** "Карьера во Fusion Catering": the scene with Vova, and everything money can buy beside it. Always in the evening light, whatever the theme is. */
@Composable
internal fun CareerWindow(store: CareerStore, onClose: () -> Unit) {
    var story by remember { mutableStateOf("") }
    val context = LocalContext.current
    val sounds = remember { CareerSounds(context) }
    DisposableEffect(sounds) { onDispose { sounds.close() } }
    val show = remember { CareerShow(sounds) }
    val live = LocalShown.current
    val s = store.state
    val away = store.away
    LaunchedEffect(live) {
        if (!live) { store.leave(); return@LaunchedEffect }
        show.still = kotlinx.coroutines.currentCoroutineContext()[androidx.compose.ui.MotionDurationScale]?.scaleFactor == 0f
        store.flush(); store.open()
        if (store.state?.let { it.taps == 0L && it.branches == 0 } == true) story = "meet"
        var beat = 0
        var notes = store.state?.let(store.book::notesOpen)
        while (true) {
            delay(250); store.tick(); beat++
            if (beat % 28 == 0) store.flush()
            val now = store.state ?: continue
            if (beat % 8 == 0 && story.isEmpty() && store.away == null) show.live(now.stage)
            // A new note of Vova: he says so on the scene, and the tab of the book keeps a dot until it is opened.
            val open = store.book.notesOpen(now)
            if (notes != null && open > notes) { show.say(tr("Новая запись в книге", "A new note in the book", "Кітапта жаңа жазба"), .5f, .24f, true); show.play("page") }
            notes = open
        }
    }
    DisposableEffect(store) { onDispose { store.leave() } }
    fun back() { if (story.isNotEmpty()) story = "" else if (away != null) store.welcome() else onClose() }
    Dialog(::back, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false } }
        CompositionLocalProvider(LocalPalette provides ChatPalette.Dark, LocalContentColor provides ChatPalette.Dark.fg) {
            val p = LocalPalette.current
            Box(Modifier.fillMaxSize().background(p.bg)) {
                if (s == null) Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    GlassButton(Icons.Back, tr("К играм", "All games", "Ойындарға"), Modifier.padding(12.dp), onClose)
                    Box(Modifier.align(Alignment.Center).padding(24.dp)) { val scope = rememberCoroutineScope(); val trouble = store.trouble; if (trouble == null) Spinner(34.dp) else Hint(tr("Не загрузилось", "Did not load", "Жүктелмеді"), trouble, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.open() } } }
                } else {
                    val card = story.isNotEmpty() || away != null
                    BoxWithConstraints(Modifier.fillMaxSize().then(if (card) Modifier.clearAndSetSemantics { } else Modifier)) {
                        // On a tablet or a phone on its side the hall takes the whole screen and the desk lies over its right edge.
                        val wide = maxWidth >= 600.dp && maxWidth > maxHeight; val low = maxHeight < 480.dp
                        val desk = if (maxWidth >= 840.dp) 380.dp else 304.dp; val columns = if (maxWidth >= 600.dp) 2 else 1
                        if (wide) {
                            Scene(store, s, show, low, desk, onClose) { story = it }
                            Box(Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(10.dp).width(desk).fillMaxHeight().clip(RoundedCornerShape(28.dp)).background(p.bg.copy(alpha = .95f))) { Desk(store, s, show, 1) }
                        } else Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1.32f).fillMaxWidth()) { Scene(store, s, show, false, 0.dp, onClose) { story = it } }
                            Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()) { Desk(store, s, show, columns) }
                        }
                    }
                    val scope = rememberCoroutineScope()
                    if (story.isNotEmpty()) StoryCard(store, s, story, { if (story == "meet") { show.play("page"); show.walk(listOf(-.6f, 0f)) }; story = "" }) { act ->
                        if (store.perform(act)) { Buzz.done(context); show.play("up"); show.burst(listOf("coin", "bill"), 16); story = if (act.t == "branch") "meet" else ""
                            // In the new clothes he comes in from the door.
                            if (story.isEmpty()) scope.launch { show.walk(listOf(-.6f, 0f)); delay(2_200); show.feel("joy") } }
                    } else if (away != null) CareerCard(tr("Команда работала без вас", "The team worked without you", "Команда сізсіз жұмыс істеді"), 0, "", store::welcome) {
                        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { Image(painterResource(R.drawable.career_i_bill), null, Modifier.size(84.dp)); Text("+" + CareerBook.money(away), fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold) }
                        Text(tr("Смена длится до ${hours(store.book, s)} ч. Увеличьте её улучшением «Сменный график».", "A shift lasts up to ${hours(store.book, s)} h. “Shift schedule” makes it longer.", "Ауысым ${hours(store.book, s)} сағатқа дейін. Оны «Ауысым кестесі» ұзартады."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                        GoldButton(tr("Забрать", "Collect", "Алу"), Modifier.fillMaxWidth()) { store.welcome(); Buzz.done(context); show.play("coin"); show.feel("laugh"); show.burst(listOf("coin", "bill"), 14) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier.size(48.dp).clip(RoundedCornerShape(17.dp)).background(Glass).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, 21.dp, Color.White) }
@Composable
private fun GoldButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, coin: Boolean = false, note: String = "", onClick: () -> Unit) {
    val p = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    val ink = if (enabled) GoldInk else p.muted
    Row(modifier.heightIn(min = 48.dp).springy(touch, .95f).clip(RoundedCornerShape(17.dp)).then(if (enabled) Modifier.background(GoldFill) else Modifier.background(p.subtle)).clickable(touch, androidx.compose.material3.ripple(), enabled, role = Role.Button, onClick = onClick).then(if (note.isEmpty()) Modifier else Modifier.semantics { contentDescription = note }).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (coin) Image(painterResource(R.drawable.career_i_coin), null, Modifier.size(20.dp), alpha = if (enabled) 1f else .5f)
        Text(text, color = ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}
@Composable
private fun ThinBar(part: Float, ink: Color, modifier: Modifier = Modifier) = Box(modifier.height(8.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f))) { if (part > 0f) Box(Modifier.fillMaxWidth(part.coerceIn(.015f, 1f)).fillMaxHeight().clip(CircleShape).background(ink)) }

// ---------- the scene ----------

@Composable
private fun Scene(store: CareerStore, s: Career, show: CareerShow, low: Boolean, desk: Dp, onClose: () -> Unit, onStory: (String) -> Unit) {
    val context = LocalContext.current
    val book = store.book
    val here = book.stageOf(s)
    val beat = (s.taps % CareerBook.RUSH_EVERY).toInt(); val rush = beat >= CareerBook.RUSH_FROM
    fun hit(x: Float, y: Float) {
        val before = store.state ?: return
        val next = store.tap() ?: return
        val crit = next.taps % book.critEvery(before) == 0L
        show.say("+" + CareerBook.money(book.tapPay(before, next.taps)), x, y, crit)
        show.hop(crit, CareerBook.rushing(next.taps), next.taps)
        show.play(if (crit) "crit" else "tap", if (crit) .4f else .16f)
        // A touch of the head tickles.
        if (!crit && y < .14f && next.taps % 9 == 0L) show.feel("laugh") else if (crit && next.taps % 3 == 0L) show.feel("joy", true)
        if (CareerBook.rushing(next.taps) && next.taps % 12 == 0L) show.walk(listOf(0f, .09f, -.09f, 0f), 1.7f)
        if ((next.taps % CareerBook.RUSH_EVERY).toInt() == CareerBook.RUSH_FROM) { show.say(tr("Час пик!", "Rush hour!", "Қарбалас шақ!"), .5f, .2f, true); Buzz.done(context); show.play("rush") }
        else if (crit) Buzz.heavy(context) else { Buzz.tick(context); show.trickIn(next.taps, before.stage) }
    }
    Box(Modifier.fillMaxSize()) {
        Image(painterResource(careerRoom(here.room)), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x8C140B22), .3f to Color.Transparent, .72f to Color.Transparent, 1f to Color(0xA6140B22))))
        if (rush) Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Transparent, Color(0x73FF8A2A)))))
        Box(Modifier.fillMaxSize().padding(end = desk).then(if (desk > 0.dp) Modifier.safeDrawingPadding() else Modifier.statusBarsPadding().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)))) {
            CareerHero(show, s.stage, here.rig, tr("Работать", "Work", "Жұмыс істеу"), Modifier.fillMaxSize().padding(top = if (low) 104.dp else 124.dp, bottom = 38.dp), ::hit)
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    GlassButton(Icons.Back, tr("К играм", "All games", "Ойындарға"), onClick = onClose)
                    Row(Modifier.weight(1f, false).padding(horizontal = 8.dp).clip(RoundedCornerShape(19.dp)).background(Glass).padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 4.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.career_i_coin), null, Modifier.size(34.dp))
                        Column { Text(CareerBook.money(s.cash), color = Color.White, fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            val tap = CareerBook.money(book.perTap(s)); val rate = CareerBook.money(book.perSecond(s))
                            Text(tr("$tap за тап · $rate/с", "$tap a tap · $rate/s", "тапқа $tap · $rate/с"), color = Color.White.copy(alpha = .8f), fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    show.sounds?.let { sound -> GlassButton(if (sound.on) Lucide.Loud else Lucide.SoundOff, if (sound.on) tr("Выключить звук", "Sound off", "Дыбысты өшіру") else tr("Включить звук", "Sound on", "Дыбысты қосу"), onClick = sound::toggle) } ?: Spacer(Modifier.width(48.dp))
                }
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Glass).padding(horizontal = 12.dp, vertical = if (low) 6.dp else 9.dp), Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Text(here.name.now, Modifier.weight(1f), color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((if (book.ready(s)) "" else CareerBook.money(s.xp) + " / " + CareerBook.money(here.goal) + "   ") + "${s.stage}/${book.stages.size}" + if (s.branches > 0) tr(" · город ", " · city ", " · қала ") + (s.branches + 1) else "", color = Color.White.copy(alpha = .85f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1) }
                    ThinBar((s.xp / here.goal).toFloat(), Color(0xFFF7C659), Modifier.fillMaxWidth())
                }
                if (store.trouble != null) Text(tr("Нет связи. Прогресс отправится, когда она вернётся.", "No connection. Your progress will be sent when it is back.", "Байланыс жоқ. Қосылғанда прогресс жіберіледі."), Modifier.clip(RoundedCornerShape(14.dp)).background(Glass).padding(horizontal = 12.dp, vertical = 7.dp), color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                    if (store.clock() >= s.orderAt) { val vip = (s.orders + 1) % CareerBook.VIP_EVERY == 0
                        fun serve() { if (!store.perform(CareerAct("order"))) return; Buzz.done(context); show.play("order"); show.burst(listOf("bill", "coin"), if (vip) 12 else 5); show.walk(listOf(0f, -.3f, 0f), 1.25f); if (vip) show.feel("laugh") }
                        Row(Modifier.weight(1f, false).heightIn(min = 52.dp).clip(RoundedCornerShape(18.dp)).background(if (vip) Color(0xFFFFE6A6) else Color(0xFFFFF9EE)).clickable(role = Role.Button) { serve() }.padding(start = 8.dp, end = 14.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Image(painterResource(if (vip) R.drawable.career_i_cloche else R.drawable.career_i_etiquette), null, Modifier.size(34.dp))
                            Column { Text(book.orders[s.orders % book.orders.size].now, color = Color(0xFF2B1D12), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("+" + CareerBook.money(book.orderPay(s)), color = Color(0xFF1C6B3A), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold) }
                        } } else Spacer(Modifier.width(1.dp))
                    if (book.ready(s)) { val more = s.stage < book.stages.size; GoldButton(if (more) tr("Повышение!", "Promotion!", "Жоғарылау!") else tr("Новый город", "A new city", "Жаңа қала")) { onStory(if (more) "up" else "end") } }
                }
                Row(Modifier.fillMaxWidth().clip(CircleShape).background(if (rush) Color(0xCC8A3A0A) else Glass).padding(horizontal = 11.dp, vertical = 5.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    val power = book.rushPower(s).let { if (it % 1.0 == 0.0) "${it.toInt()}" else "$it" }
                    Text(if (rush) tr("Час пик ×$power", "Rush hour ×$power", "Қарбалас ×$power") else tr("До часа пик", "To the rush hour", "Қарбаласқа дейін"), color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
                    ThinBar(if (rush) 1f - (beat - CareerBook.RUSH_FROM).toFloat() / (CareerBook.RUSH_EVERY - CareerBook.RUSH_FROM) else beat.toFloat() / CareerBook.RUSH_FROM, if (rush) Color(0xFFFFC35A) else Color(0xFF9AD5FF), Modifier.weight(1f))
                }
            }
        }
    }
}

// ---------- the desk ----------

@Composable
private fun Desk(store: CareerStore, s: Career, show: CareerShow, columns: Int) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val book = store.book
    var tab by remember { mutableStateOf("team") }
    fun buy(kind: String, id: String) { if (store.perform(CareerAct(kind, id))) { Buzz.tap(context); show.burst(listOf(id), 3); show.play("buy"); show.feel("joy", kind == "buy") } }
    val notes = book.notesOpen(s)
    LaunchedEffect(tab, notes) { if (tab == "story") show.sounds?.reads(notes) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp)) {
            for ((id, icon, name) in listOf(Triple("team", Lucide.TrendUp, tr("Улучшения", "Upgrades", "Жақсарту")), Triple("wear", Lucide.Shirt, tr("Гардероб", "Wardrobe", "Гардероб")), Triple("shift", Lucide.Clipboard, tr("Смена", "Shift", "Ауысым")), Triple("story", Lucide.Book, tr("Книга", "Book", "Кітап")), Triple("top", Lucide.Trophy, tr("Рейтинг", "Top", "Рейтинг")))) {
                val dot = when (id) { "team" -> book.upgrades.any { it.stage <= s.stage && (s.up[it.id] ?: 0) < it.max && s.cash >= book.upgradeCost(s, it) }; "wear" -> book.gear.any { it.stage <= s.stage && it.id !in s.gear && s.cash >= book.gearCost(it) }; "shift" -> book.dayDone(s) && !s.paid; "story" -> notes > (show.sounds?.read ?: notes); else -> false }
                DeskTab(icon, name, tab == id, dot, Modifier.weight(1f)) { tab = id }
            }
        }
        key(tab) { Column(Modifier.weight(1f).fillMaxWidth().softTop().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp)) { when (tab) {
            "team" -> Goods(book.upgrades, columns) { one, place ->
                val level = s.up[one.id] ?: 0; val cost = book.upgradeCost(s, one)
                Good(one.id, one.name.now, if (one.stage > s.stage) from(book, one.stage) else effect(book, one, s), one.stage <= s.stage, level, level >= one.max, CareerBook.money(cost), s.cash >= cost, tr("Максимум", "Max", "Ең көп"), place) { buy("buy", one.id) }
            }
            "wear" -> {
                Text(tr("Каждая вещь навсегда даёт +10% ко всему доходу.", "Every thing adds 10% to all income for good.", "Әр зат барлық табысқа мәңгі +10% қосады.") + " ${s.gear.size}/${book.gear.size}", Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
                Goods(book.gear, columns) { one, place -> val cost = book.gearCost(one); Good(one.id, one.name.now, if (one.stage > s.stage) from(book, one.stage) else tr("+10% к доходу", "+10% income", "+10% табыс"), one.stage <= s.stage, 0, one.id in s.gear, CareerBook.money(cost), s.cash >= cost, tr("Ваше", "Yours", "Сіздікі"), place) { buy("gear", one.id) } }
            }
            "shift" -> ShiftPlan(book, s) { if (store.perform(CareerAct("day"))) { Buzz.done(context); show.play("up"); show.feel("joy", true); show.burst(listOf("coin", "bill"), 12) } }
            "story" -> CareerVolume(book, s, { show.feel(it) }) { show.play("page") }
            else -> TopTable(store)
        } } }
    }
}
@Composable
private fun DeskTab(icon: ImageVector, name: String, on: Boolean, dot: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(if (on) p.tint else Color.Transparent).clickable(role = Role.Tab, onClick = onClick).semantics { selected = on }) {
        Column(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(vertical = 7.dp, horizontal = 1.dp), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Glyph(icon, 21.dp, if (on) p.accentText else p.muted); Text(name, color = if (on) p.fg else p.muted, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (dot) Box(Modifier.align(Alignment.TopCenter).offset(13.dp, 6.dp).size(9.dp).clip(CircleShape).background(Color(0xFFFF6B5E)))
    }
}
@Composable
private fun <T> Goods(all: List<T>, columns: Int, one: @Composable (T, Modifier) -> Unit) { for (row in all.chunked(columns)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) { for (item in row) one(item, Modifier.weight(1f).fillMaxHeight()); if (row.size < columns) Spacer(Modifier.weight(1f)) } }
private fun from(book: CareerBook, stage: Int) = tr("Откроется: ", "Opens at: ", "Ашылады: ") + book.stages[stage - 1].name.now
private fun effect(book: CareerBook, one: CareerUpgrade, s: Career): String = when (one.kind) {
    "tap" -> { val part = Math.round(one.value * 100); tr("Тап сильнее на $part%", "A tap is $part% stronger", "Тап $part% күштірек") }
    "rate" -> { val more = CareerBook.money(book.perSecond(s.copy(up = s.up + (one.id to (s.up[one.id] ?: 0) + 1))) - book.perSecond(s)); tr("+$more в секунду", "+$more a second", "секундына +$more") }
    "crit" -> { val every = book.critEvery(s); tr("Чаевые ×8 на каждый $every-й тап", "A ×8 tip on every ${every}th tap", "Әр $every-тапқа ×8 шайпұл") }
    "rush" -> { val now = book.rushPower(s); tr("Час пик ×$now → ×${now + one.value}", "Rush hour ×$now → ×${now + one.value}", "Қарбалас ×$now → ×${now + one.value}") }
    else -> { val h = hours(book, s); tr("Без вас работают $h ч, станет больше на час", "The team works $h h alone, one hour more", "Сізсіз $h сағат, тағы бір сағат қосылады") }
}
private val Grey = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
@Composable
private fun Good(id: String, name: String, note: String, open: Boolean, level: Int, full: Boolean, cost: String, can: Boolean, have: String, modifier: Modifier, onBuy: () -> Unit) {
    val p = LocalPalette.current
    Row(modifier.heightIn(min = 68.dp).clip(RoundedCornerShape(20.dp)).background(if (open) p.elev else Color.Transparent).border(1.dp, p.hair, RoundedCornerShape(20.dp)).padding(8.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Box(Modifier.size(52.dp)) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(p.accent.copy(alpha = if (open) .14f else .06f)), Alignment.Center) { Image(painterResource(careerThing(id)), null, Modifier.size(41.dp), alpha = if (open) 1f else .45f, colorFilter = if (open) null else Grey) }
            if (level > 0) Text("$level", Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).widthIn(min = 22.dp).clip(CircleShape).background(p.fg).padding(horizontal = 5.dp, vertical = 2.dp), color = p.bg, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        Column(Modifier.weight(1f)) { Text(name, color = if (open) p.fg else p.muted, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(note, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        if (!open) Glyph(Icons.Lock, 17.dp, p.faint, Modifier.padding(end = 8.dp))
        else if (full) Row(Modifier.padding(end = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Glyph(Icons.Check, 15.dp, p.ok); Text(have, color = p.ok, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold) }
        else GoldButton(cost, Modifier.widthIn(min = 92.dp), can, true, "$name: $cost", onBuy)
    }
}

@Composable
private fun ShiftPlan(book: CareerBook, s: Career, onTake: () -> Unit) {
    val p = LocalPalette.current
    val names = listOf(tr("Поработать руками", "Work with your hands", "Қолмен жұмыс істеу"), tr("Выполнить заказы гостей", "Fill guests' orders", "Қонақ тапсырысын орындау"), tr("Купить улучшения или вещи", "Buy upgrades or things", "Жақсарту не зат сатып алу"))
    Column(Modifier.fillMaxWidth().plate(p, p.accent, 22.dp).padding(16.dp), Arrangement.spacedBy(14.dp)) {
        Text(tr("План смены", "Plan of the day", "Ауысым жоспары"), Modifier.semantics { heading() }, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
        CareerBook.DAY_GOALS.forEachIndexed { at, goal -> val now = minOf(goal, s.did[at]); val done = now >= goal
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(22.dp).clip(CircleShape).background(if (done) p.accent else p.soft), Alignment.Center) { if (done) Glyph(Icons.Check, 14.dp, p.accentFg) }; Text(names[at], Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp); Text("$now / $goal", color = p.muted, fontSize = 13.sp) }
                Bar(now.toFloat() / goal, p.accent, Modifier.height(5.dp))
            } }
        val sum = "${CareerBook.money(book.dayPay(s))} + ${vubles(CareerBook.DAY_VUB.toLong())}"
        GoldButton(if (s.paid) tr("Получено. Новый план завтра", "Collected. A new plan tomorrow", "Алынды. Жаңа жоспар ертең") else sum, Modifier.fillMaxWidth(), book.dayDone(s) && !s.paid, !s.paid, onClick = onTake)
    }
    Text(tr("Гости оставляют заказы на сцене примерно раз в минуту. Каждый седьмой гость важный и платит вчетверо больше.", "Guests leave orders on the scene about once a minute. Every seventh guest is important and pays four times more.", "Қонақтар минут сайын тапсырыс береді. Әр жетінші қонақ маңызды, төрт есе көп төлейді."), Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
private fun TopTable(store: CareerStore) {
    val p = LocalPalette.current
    LaunchedEffect(store) { store.loadTop() }
    val rows = store.leaders
    if (rows == null) Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { Spinner(28.dp) }
    else if (rows.isEmpty()) Text(tr("Пока никого. Станьте первым.", "Nobody yet. Be the first.", "Әзірге ешкім жоқ. Бірінші болыңыз."), Modifier.fillMaxWidth().padding(20.dp), color = p.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
    else for (row in rows) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (row.me) p.tint else p.elev).padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Text("${row.place}", Modifier.widthIn(min = 20.dp), color = if (row.place <= 3) p.accentText else p.muted, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center); Face(row.name, row.image, 38.dp, id = row.id)
        Column(Modifier.weight(1f)) { Text(row.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(store.book.stages[row.stage - 1].name.now + if (row.branches > 0) tr(", город ", ", city ", ", қала ") + (row.branches + 1) else "", color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        CareerFace(row.stage, 42.dp)
    }
}

// ---------- the cards of the story ----------

@Composable
private fun StoryCard(store: CareerStore, s: Career, story: String, onClose: () -> Unit, onAct: (CareerAct) -> Unit) {
    val p = LocalPalette.current
    val book = store.book
    val next = book.stages.getOrNull(s.stage)
    when {
        story == "up" && next != null -> CareerCard(next.title.now, s.stage + 1, next.room, onClose) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Text(next.name.now, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold); if (next.vub > 0) Tag("+" + vubles(next.vub.toLong()), p.accentText) }
            Text(next.text.now, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 26.sp)
            for ((pick, one) in listOf("a" to next.a, "b" to next.b)) if (one != null) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.soft).border(1.dp, p.edge, RoundedCornerShape(18.dp)).clickable(role = Role.Button) { onAct(CareerAct("up", pick = pick)) }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(2.dp)) {
                Text(one.text.now, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(when (one.gain) { "cash" -> "+" + CareerBook.money(next.base * 60); "heart" -> tr("Команда приносит на 4% больше", "The team earns 4% more", "Команда 4% көп табады"); else -> tr("Тап приносит на 4% больше", "A tap earns 4% more", "Тап 4% көп табады") }, color = p.accentText, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        story == "end" -> CareerCard(tr("Мечта сбылась", "The dream came true", "Арман орындалды"), book.stages.size, "palace", onClose) {
            Text((if (s.heart >= s.drive) book.endHeart else book.endDrive).now, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 26.sp)
            Text(tr("Можно открыть Fusion Catering в новом городе: путь начнётся со столба с объявлением, но весь доход навсегда вырастет на 25%.", "You can open Fusion Catering in a new city: the road starts at the lamp post again, but all income grows by 25% for good.", "Fusion Catering-ті жаңа қалада ашуға болады: жол қайта басталады, бірақ табыс мәңгі 25% өседі."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            GoldButton(tr("Открыть новый город", "Open a new city", "Жаңа қала ашу"), Modifier.fillMaxWidth()) { onAct(CareerAct("branch")) }
        }
        else -> CareerCard(book.stages[0].title.now, 1, book.stages[0].room, onClose) { Text(book.stages[0].text.now, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 26.sp); GoldButton(tr("Взяться за дело", "Get to work", "Іске кірісу"), Modifier.fillMaxWidth(), onClick = onClose) }
    }
}
/** A card over the game. On a wide screen the picture stands beside the words. */
@Composable
private fun CareerCard(title: String, stage: Int, room: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val quiet = remember { MutableInteractionSource() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xB80C0714)).clickable(quiet, null, onClickLabel = tr("Закрыть", "Close", "Жабу"), onClick = onClose).safeDrawingPadding().padding(16.dp), Alignment.Center) {
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight && stage > 0
        val words: @Composable (Modifier) -> Unit = { place -> Column(place.verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp)) { Text(title, Modifier.semantics { heading() }, fontFamily = if (stage > 0) FontFamily.Serif else null, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold); content() } }
        val shot: @Composable (Modifier) -> Unit = { place -> Box(place, Alignment.BottomCenter) { Image(painterResource(careerRoom(room)), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Image(painterResource(careerVova(stage)), null, Modifier.fillMaxWidth(.72f).fillMaxHeight().padding(top = 14.dp), Alignment.TopCenter, ContentScale.Crop) } }
        val frame = Modifier.clip(RoundedCornerShape(28.dp)).background(p.elev).border(1.dp, p.edge, RoundedCornerShape(28.dp)).clickable(quiet, null) { }
        if (wide) Row(frame.widthIn(max = 760.dp).heightIn(max = 460.dp).height(IntrinsicSize.Min)) { shot(Modifier.weight(.8f).fillMaxHeight()); words(Modifier.weight(1f)) }
        else Column(frame.widthIn(max = 440.dp)) { if (stage > 0) shot(Modifier.fillMaxWidth().height(190.dp)); words(Modifier.weight(1f, false).fillMaxWidth()) }
    }
}

// ---------- the door in the section "Игры" ----------

@Composable
internal fun CareerDoor(games: GamesStore, wide: Boolean, onPlay: () -> Unit) {
    val book = games.career.book
    val stage = games.career.state?.stage ?: 1
    val words: @Composable (Modifier) -> Unit = { place -> Column(place, Arrangement.spacedBy(10.dp)) {
        Text(tr("Карьера во Fusion Catering", "A career at Fusion Catering", "Fusion Catering мансабы"), color = Color.White, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
        Text(tr("Вова приехал в Петербург с одним пиджаком. Доведите его от студента до владельца компании: 15 должностей, магазин, выбор в сюжете и вубли за каждое повышение.", "Vova came to Petersburg with one jacket. Take him from a student to the owner of the company: 15 jobs, a shop, choices in the story and vubles for every promotion.", "Вова Петерборға жалғыз пиджакпен келді. Оны студенттен компания иесіне дейін жеткізіңіз: 15 қызмет, дүкен, оқиғадағы таңдау және әр жоғарылауға вубль."), color = Color.White.copy(alpha = .92f), fontSize = 15.sp, lineHeight = 21.sp)
        GoldButton(if (stage > 1) tr("Продолжить", "Continue", "Жалғастыру") else tr("Играть", "Play", "Ойнау"), Modifier.widthIn(min = 132.dp), onClick = onPlay)
    } }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).height(if (wide) 330.dp else 500.dp).clickable(role = Role.Button, onClick = onPlay)) {
        StillPicture(R.drawable.career_r_hall, Modifier.fillMaxSize(), ContentScale.Crop)
        if (wide) {
            Row(Modifier.align(Alignment.BottomEnd).fillMaxHeight().padding(top = 18.dp, end = 26.dp), Arrangement.spacedBy((-22).dp), Alignment.Bottom) { StillPicture(careerVova(stage), Modifier.fillMaxHeight(.86f).aspectRatio(680f / 880f), align = Alignment.BottomCenter); StillPicture(careerVova(15), Modifier.fillMaxHeight().aspectRatio(680f / 880f), align = Alignment.BottomCenter) }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF0160D28), .42f to Color(0xC4160D28), .72f to Color.Transparent)))
            words(Modifier.align(Alignment.CenterStart).fillMaxWidth(.54f).padding(26.dp))
        } else {
            StillPicture(careerVova(15), Modifier.align(Alignment.TopCenter).padding(top = 12.dp).height(400.dp), align = Alignment.TopCenter)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.38f to Color.Transparent, .62f to Color(0xF5160D28))))
            words(Modifier.align(Alignment.BottomStart).padding(20.dp))
        }
    }
    PartHead(tr("Путь Вовы", "Vova's road", "Вованың жолы"))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { book.stages.forEachIndexed { at, one -> val known = at < maxOf(3, stage) || at == book.stages.lastIndex
        Column(Modifier.width(84.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { CareerFace(at + 1, 68.dp, known); Text(if (known) one.name.now else "???", color = LocalPalette.current.muted, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis) } } }
}
