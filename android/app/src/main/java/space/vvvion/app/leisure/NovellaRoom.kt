package space.vvvion.app

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val NvGold = Color(0xFFE8C480)
private val GoldInk = Color(0xFF221604)
private val Wine = Color(0xFFA8324A)
private val Paper = Color(0xFFF5F2EC)
private val Night = Color(0xFF0E121E)
private val Deep = Color(0xFF0B0D15)
private val WET = setOf("canal", "courtyard", "balcony", "roof", "dawn")
private const val SPEED = 27L

private fun personName(who: String, look: NvLook) = when (who) { "alisa" -> look.name; "dmitry" -> tr("Дмитрий", "Dmitry", "Дмитрий"); "kirill" -> tr("Кирилл", "Kirill", "Кирилл"); "elena" -> tr("Елена", "Elena", "Елена"); "viktor" -> tr("Виктор Резник", "Viktor Reznik", "Виктор Резник"); "anna" -> tr("Анна", "Anna", "Анна"); "sasha" -> tr("Саша", "Sasha", "Саша"); else -> who }
private fun statName(id: String) = when (id) { "trust" -> tr("Доверие", "Trust", "Сенім"); "passion" -> tr("Страсть", "Passion", "Құмарлық"); "style" -> tr("Характер", "Character", "Мінез"); "truth" -> tr("Тайна", "Mystery", "Құпия"); else -> tr("Кирилл", "Kirill", "Кирилл") }
private fun dressName(id: String) = when (id) { "trench" -> tr("Плащ и водолазка", "Trench coat", "Плащ"); "emerald" -> tr("Изумрудный шёлк", "Emerald silk", "Изумруд жібек"); "velvet" -> tr("Чёрный бархат и жемчуг", "Black velvet and pearls", "Қара барқыт пен меруерт"); else -> tr("Вишнёвое кружево", "Cherry lace", "Шие түсті шілтер") }
private fun hairs() = listOf(Triple("chestnut", tr("Каштановые", "Chestnut", "Қызыл қоңыр"), Color(0xFF6B4332)), Triple("black", tr("Чёрные", "Black", "Қара"), Color(0xFF23232C)), Triple("copper", tr("Медные", "Copper", "Мыс түсті"), Color(0xFFB0471F)), Triple("blonde", tr("Светлые", "Blonde", "Ақшыл"), Color(0xFFC5A27E)))
private fun eyes() = listOf(Triple("green", tr("Зелёные", "Green", "Жасыл"), Color(0xFF7F8F4B)), Triple("blue", tr("Голубые", "Blue", "Көк"), Color(0xFF5B9BD0)), Triple("brown", tr("Карие", "Brown", "Қой көз"), Color(0xFF6E4526)))
private val ENDINGS = listOf("two", "frame", "house", "key")
private val WINS = listOf("boat", "night", "frame", "alone")
private fun ending(id: String) = when (id) {
    "two" -> tr("Белая ночь на двоих", "A white night for two", "Екеуге арналған ақ түн") to tr("Довериться Дмитрию в последний момент", "Trust Dmitry at the last moment", "Соңғы сәтте Дмитрийге сену")
    "frame" -> tr("Кадр на первую полосу", "A front page shot", "Бірінші беттегі кадр") to tr("Позвать на помощь камеру Кирилла", "Call for Kirill's camera", "Кириллдің камерасын шақыру")
    "house" -> tr("Хозяйка дома", "The lady of the house", "Үйдің иесі") to tr("Найти признание и прочесть его вслух", "Find the confession and read it out", "Мойындауды тауып, дауыстап оқу")
    else -> tr("Копия и оригинал", "The copy and the original", "Көшірме мен түпнұсқа") to tr("Иногда отступить не значит проиграть", "To step back is not always to lose", "Шегіну әрдайым жеңілу емес")
}
private fun prize(id: String) = when (id) {
    "boat" -> tr("Спасённый кораблик", "The rescued boat", "Құтқарылған қайық") to tr("Помочь мальчику на набережной", "Help the boy on the embankment", "Жағалаудағы балаға көмектесу")
    "night" -> tr("Ни одной прямой линии", "Not one straight line", "Бірде-бір түзу сызықсыз") to tr("Провести ночь с Дмитрием", "Spend the night with Dmitry", "Түнді Дмитриймен өткізу")
    "frame" -> tr("Достоевский отвернулся", "Dostoevsky looked away", "Достоевский теріс айналды") to tr("Снять с Кирилла камеру", "Take the camera off Kirill", "Кириллдің камерасын шешу")
    else -> tr("Одна со свечой", "Alone with a candle", "Шаммен жалғыз") to tr("Найти ступень без чужой помощи", "Find the step without help", "Баспалдақты көмексіз табу")
}
private class NvNote(val id: Int, val text: String, val gold: Boolean)

/** Everything on the table while the book is open. */
private class NvTable(val store: NovellaStore, val sounds: NovellaSounds, private val context: Context, private val scope: CoroutineScope) {
    /** "title", "adult", "look" or "play". */
    var screen by mutableStateOf("title")
    /** "", "menu", "chapters", "prizes", "log" or "look". */
    var panel by mutableStateOf("")
    var typed by mutableStateOf(false)
    var sure by mutableStateOf("")
    var busy by mutableStateOf(false)
    var flash by mutableIntStateOf(0)
    var walk by mutableIntStateOf(0)
    var trying by mutableStateOf("trench")
    val notes = mutableStateListOf<NvNote>()
    val log = mutableStateListOf<Pair<String, String>>()
    private var count = 0
    val play get() = store.play
    val step get() = play?.let { store.story?.steps?.getOrNull(it.at) }
    fun say(text: String) = text.replace("{name}", store.look.name)

    fun note(text: String, gold: Boolean = false) { val one = NvNote(++count, text, gold); while (notes.size > 2) notes.removeAt(0); notes += one; scope.launch { delay(3_200); notes.remove(one) } }
    fun keep(now: NvPlay?, look: NvLook? = null, adult: Boolean = false, done: () -> Unit = {}) { scope.launch { val vub = store.keep(now, look, adult) ?: return@launch
        if (vub > 0) { note(tr("+$vub вублей на счёт", "+$vub Vubli", "Шотқа +$vub вубль"), true); sounds.once("s-coin") }; done() } }
    private fun happen(events: List<NvEvent>) { for (one in events) when (one.kind) {
        "sfx" -> if (one.id == "flash") flash++ else { sounds.once(one.id, if (one.id == "s-thunder") .85f else .65f); if (one.id == "s-thunder") flash++
            when (one.id) { "s-heart" -> Buzz.tap(context); "s-knock", "s-phone", "s-thunder" -> Buzz.heavy(context) } }
        "walk" -> { walk++; sounds.once("s-steps", .4f) }
        "come" -> sounds.once("s-steps", .3f)
        "stat", "clue" -> { note(if (one.kind == "clue") tr("Новая улика", "A new clue", "Жаңа айғақ") else "${statName(one.id)} ${if (one.n > 0) "+" else "−"}${kotlin.math.abs(one.n)}"); sounds.once("s-stat", .4f) }
        "win" -> { note(prize(one.id).first, true); sounds.once("s-win"); Buzz.done(context) }
        "ending" -> sounds.once("s-win")
    } }
    private fun enter(next: NvPlay, events: List<NvEvent>) {
        val step = store.story?.steps?.getOrNull(next.at) ?: return
        store.play = next; typed = false; sure = ""; store.dirty = true
        if (step.kind == "wear") trying = if (next.wear in step.items) next.wear else step.items.first()
        happen(events)
        if (step.kind == "say" || step.kind == "think") {
            if (log.size > 160) log.removeRange(0, 40)
            log += (if (step.kind == "say") step.who else "alisa") to step.text
            if (step.voice.isNotEmpty()) sounds.once("v-${when (step.who) { "sasha" -> "c"; "alisa", "elena", "anna" -> "f"; else -> "m" }}-${step.voice}")
        }
        sounds.circle("m", next.music); sounds.circle("a", next.air)
    }
    fun next() {
        val now = play ?: return
        if (panel.isNotEmpty()) return
        if (!typed && (step?.kind == "say" || step?.kind == "think")) { typed = true; return }
        val made = store.story?.forward(now) ?: return
        enter(made.play, made.events)
        if (made.play.done || made.play.chapter != now.chapter) keep(made.play)
    }
    fun take(id: String, cost: Int, item: String) {
        if (busy || play == null) return
        if (cost > 0 && item !in store.owned) {
            if (sure != item) { sure = item; Buzz.tap(context); return }
            busy = true
            scope.launch { try { if (store.buy(item)) { sounds.once("s-coin"); Buzz.done(context); chosen(id) } } finally { busy = false; sure = "" } }
        } else chosen(id)
    }
    private fun chosen(id: String) {
        val now = play ?: return; val step = step ?: return
        val made = store.story?.choose(now, id, store.owned) ?: return
        Buzz.tick(context); sounds.once(if (step.kind == "wear") "s-silk" else "s-tap")
        val hint = step.options.firstOrNull { it.id == id }?.hint.orEmpty()
        enter(made.play, made.events)
        if (hint.isNotEmpty()) note(hint)
        keep(made.play)
    }
    /** Silence is an answer too. */
    fun late() { val now = play ?: return; store.story?.options(now)?.lastOrNull { (one, closed) -> !closed && one.cost == 0 }?.let { take(it.first.id, 0, "") } }
    fun go(from: NvPlay?) {
        val all = store.story ?: return
        log.clear(); store.earned = 0; panel = ""
        if (from != null) enter(from, emptyList()) else { val fresh = all.start(); enter(fresh.play, fresh.events); keep(fresh.play) }
        screen = "play"
    }
    fun begin() { panel = ""; store.play = null; screen = if (store.adult) "look" else "adult" }
    fun toChapter(n: Int) {
        val all = store.story ?: return; val road = play ?: store.saved ?: return; val mark = road.marks[n] ?: return
        val there = all.replay(road.picks.take(mark), store.owned, all.steps.indexOfFirst { it.kind == "chapter" && it.n == n }) ?: return
        go(there); keep(there)
    }
    fun leave() { store.leave(); panel = ""; screen = "title"; sounds.circle("m", "m-rain"); sounds.circle("a", "") }
    fun shut() { if (panel == "look") keep(null, store.look); panel = "" }
    fun turnAuto() = store.turnAuto()
}

/** "Белая ночь": a visual novel for adults, the whole screen, always in its own dusk. */
@Composable
internal fun NovellaWindow(store: NovellaStore, onClose: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val sounds = remember { NovellaSounds(context, store.files) }
    val table = remember { NvTable(store, sounds, context, scope) }
    var still by remember { mutableStateOf(false) }
    val live = LocalShown.current
    DisposableEffect(sounds) { sounds.warm(); onDispose { store.leave(); store.play = null; sounds.close() } }
    LaunchedEffect(live) {
        still = kotlinx.coroutines.currentCoroutineContext()[androidx.compose.ui.MotionDurationScale]?.scaleFactor == 0f
        sounds.rest(!live)
        if (!live) { store.leave(); return@LaunchedEffect }
        if (store.story == null || store.play == null) store.open()
        store.story?.let { sounds.loops = it.loops; if (table.screen == "title") sounds.circle("m", "m-rain") }
        while (true) { delay(12_000); if (store.dirty) store.play?.let { table.keep(it) } }
    }
    fun back() { if (table.panel.isNotEmpty()) table.shut() else if (table.screen != "title") table.leave() else onClose() }
    Dialog(::back, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false } }
        // A story is read without touching the screen for a while.
        DisposableEffect(window) { window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
        CompositionLocalProvider(LocalPalette provides ChatPalette.Dark, LocalContentColor provides Paper) {
            BoxWithConstraints(Modifier.fillMaxSize().background(Deep), Alignment.Center) {
                val all = store.story
                if (all == null || store.balance == null) {
                    Round(Icons.Back, tr("К играм", "All games", "Ойындарға"), Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(12.dp), onClick = onClose)
                    Box(Modifier.padding(24.dp)) { val trouble = store.trouble; if (trouble == null) Spinner(34.dp, NvGold) else Hint(tr("Не загрузилось", "Did not load", "Жүктелмеді"), trouble, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { store.open(); store.story?.let { sounds.loops = it.loops; sounds.circle("m", "m-rain") } } } }
                } else {
                    val now = store.play.takeIf { table.screen == "play" }; val bg = now?.bg?.ifEmpty { null } ?: "canal"
                    val narrow = maxWidth.value / maxHeight.value < .7f; val wide = if (narrow) maxWidth else maxOf(maxHeight * .6f, minOf(maxWidth, 440.dp))
                    if (!narrow) { NvScene(store.files, bg, 0, true, Modifier.fillMaxSize().blur(28.dp)); Box(Modifier.fillMaxSize().background(Deep.copy(alpha = .62f))) }
                    BoxWithConstraints(Modifier.width(wide).fillMaxHeight().clipToBounds().background(Deep)) { Stage(table, all, now, bg, still, live, maxWidth, maxHeight, onClose) }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Stage(table: NvTable, all: NvStory, now: NvPlay?, bg: String, still: Boolean, live: Boolean, width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp, onClose: () -> Unit) {
    val store = table.store; val step = if (now == null) null else table.step
    val text = if (step?.kind == "say" || step?.kind == "think") table.say(step.text) else ""
    val speaker = when (step?.kind) { "say" -> step.who; "think" -> "alisa"; else -> "" }
    val covered = table.panel.isNotEmpty()
    // The next pages are fetched before they are asked for.
    LaunchedEffect(now?.at, store.look) { if (now != null) for (one in all.steps.subList(now.at, minOf(all.steps.size, now.at + 14))) when (one.kind) {
        "bg" -> store.files.picture("bg-${one.id}")
        "say" -> if (one.who.isNotEmpty()) { store.files.picture(bodyOf(one.who, now.wear, now.coat, store.look)); store.files.picture("face-" + faceOf(one.who, now.coat)) }
        "body" -> if (one.who != "alisa") store.files.picture("${one.who}-${one.id}")
    } }
    val people = when {
        table.screen == "title" -> listOf(NvPerson("dmitry", "", "shirt", "passion", NvPlace.Right), NvPerson("alisa", "velvet", "", "passion", NvPlace.Left))
        table.screen == "look" -> listOf(NvPerson("alisa", "trench", "", "smile", NvPlace.One))
        now == null -> emptyList()
        now.duo.isNotEmpty() -> listOf(NvPerson(now.duo, now.wear, now.coat, if (speaker == now.duo) now.mood else if (now.duo == "dmitry" || now.duo == "kirill") "passion" else "calm", NvPlace.Right, !table.typed && speaker == now.duo), NvPerson("alisa", now.wear, now.coat, if (speaker == "alisa") now.mood else "passion", NvPlace.Left, !table.typed && step?.kind == "say" && speaker == "alisa"))
        step?.kind == "wear" -> listOf(NvPerson("alisa", table.trying, now.coat, "smile", NvPlace.One))
        now.who.isNotEmpty() -> listOf(NvPerson(now.who, now.wear, now.coat, now.mood, if (now.who == "alisa") NvPlace.OneLeft else NvPlace.OneRight, !table.typed && step?.kind == "say" && speaker == now.who))
        else -> emptyList()
    }
    val high = if (table.screen == "look") .74f else if (step?.kind == "wear") .72f else .86f; val lift = if (table.screen == "look") .30f else if (step?.kind == "wear") .27f else 0f
    // The next words come by themselves when that is asked for.
    if (store.auto && live && !covered && table.typed) LaunchedEffect(now?.at) { delay(1_100 + text.length * 28L); table.next() }
    if (store.auto && live && !covered && step?.kind == "chapter") LaunchedEffect(now?.at) { delay(2_600); table.next() }
    Box(Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)) {
        NvScene(store.files, bg, if (table.screen == "play" && now != null && all.steps.subList(maxOf(0, now.at - 6), now.at + 1).any { it.kind == "bg" && it.walk }) table.walk else 0, still, Modifier.fillMaxSize())
        if (bg in WET && !still && live && (now == null || now.air.isNotEmpty())) NvRain(now?.air == "a-storm")
        for (one in people) key(one.who) { NvActor(store.files, all.faces, one, store.look, bg, width, height, high, lift, still) }
        NvShade(now != null && now.duo.isNotEmpty())
        NvFlash(table.flash)
        if (now != null && step != null) when (step.kind) {
            "say", "think" -> Words(table, step, text, speaker, now.at, still, live && !covered)
            "chapter" -> ChapterPage(step, table::next)
            "ask" -> Choices(table, step, now, live && !covered)
            "wear" -> Wardrobe(table, all, step)
            "finish" -> Final(table, now)
        } else when (table.screen) { "title" -> Title(table); "adult" -> Adult(table); "look" -> Looks(table) }
        Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val home = table.screen == "title"
            Round(Icons.Back, if (home) tr("К играм", "All games", "Ойындарға") else tr("На обложку", "To the cover", "Мұқабаға")) { if (home) onClose() else table.leave() }
            CoinText(coins(store.balance ?: 0), Modifier.clip(CircleShape).background(Night.copy(alpha = .72f)).border(1.dp, NvGold.copy(alpha = .33f), CircleShape).padding(horizontal = 14.dp, vertical = 9.dp), NvGold, 16.sp, 21.sp, FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Round(if (table.sounds.on) Lucide.Loud else Lucide.SoundOff, tr("Звук", "Sound", "Дыбыс"), said = if (table.sounds.on) tr("включён", "on", "қосулы") else tr("выключен", "off", "өшірулі")) { table.sounds.toggle() }
                if (now != null) Round(Icons.Menu, tr("Меню истории", "Story menu", "Оқиға мәзірі")) { table.panel = "menu" }
            }
        }
        Column(Modifier.fillMaxWidth().safeDrawingPadding().padding(top = 70.dp, start = 16.dp, end = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            for (one in table.notes) key(one.id) { Rise(-12) { Text(one.text, Modifier.clip(RoundedCornerShape(19.dp)).background(Night.copy(alpha = .9f)).border(1.dp, if (one.gold) NvGold else Color.White.copy(alpha = .18f), RoundedCornerShape(19.dp)).padding(horizontal = 15.dp, vertical = 7.dp), color = if (one.gold) NvGold else Paper, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = if (one.gold) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center) } }
        }
    }
    if (covered) Panel(table, all, now)
}

@Composable
private fun Rise(from: Int = 18, modifier: Modifier = Modifier, content: @Composable () -> Unit) = AnimatedVisibility(remember { MutableTransitionState(false) }.apply { targetState = true }, modifier, fadeIn(tween(280)) + slideInVertically(tween(340)) { from * 3 }) { content() }
@Composable
private fun Round(icon: ImageVector, label: String, modifier: Modifier = Modifier, said: String = "", onClick: () -> Unit) = Box(modifier.size(48.dp).clip(CircleShape).background(Night.copy(alpha = .72f)).border(1.dp, Color.White.copy(alpha = .12f), CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label; if (said.isNotEmpty()) stateDescription = said }, Alignment.Center) { Glyph(icon, 21.dp, Paper) }
@Composable
private fun GoldKey(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Box(modifier.fillMaxWidth().heightIn(min = 52.dp).springy(touch, .97f).graphicsLayer { alpha = if (enabled) 1f else .6f }.clip(RoundedCornerShape(21.dp)).background(Brush.verticalGradient(listOf(Color(0xFFF0D49A), Color(0xFFD9AD5E)))).clickable(touch, ripple(), enabled, role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), Alignment.Center) { CoinText(text, Modifier, GoldInk, 17.sp, 22.sp, FontWeight.Bold) }
}
@Composable
private fun QuietKey(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Row(modifier.heightIn(min = 48.dp).springy(touch, .97f).clip(RoundedCornerShape(21.dp)).background(Night.copy(alpha = .72f)).border(1.dp, Color.White.copy(alpha = .18f), RoundedCornerShape(21.dp)).clickable(touch, ripple(), role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { if (icon != null) Glyph(icon, 19.dp, Paper); Text(text, color = Paper, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold) }
}
@Composable
private fun Price(sum: Int) = CoinText(coins(sum.toLong()), Modifier.clip(CircleShape).background(Color(0xFF1A1006)).padding(horizontal = 10.dp, vertical = 4.dp), NvGold, 15.sp, 20.sp, FontWeight.Bold)
@Composable
private fun Mine() = Text(tr("ваш", "yours", "сіздікі"), Modifier.clip(CircleShape).background(Color(0xFF1F5A3C)).padding(horizontal = 10.dp, vertical = 3.dp), color = Color(0xFFDFF7E8), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
@Composable
private fun Big(text: String, size: Int = 23) = Text(text, Modifier.semantics { heading() }, color = Paper, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = (size * 1.2f).sp)

// ---------- the pages of the story ----------

/** The words appear one after another, with the voice of the one who speaks. A touch shows them at once. */
@Composable
private fun BoxScope.Words(table: NvTable, step: NvStep, text: String, speaker: String, at: Int, still: Boolean, live: Boolean) {
    var shown by remember(at) { mutableIntStateOf(0) }
    LaunchedEffect(at, live) {
        if (!live || table.typed) return@LaunchedEffect
        if (still) { table.typed = true; return@LaunchedEffect }
        while (shown < text.length) { delay(SPEED); if (table.typed) break; shown++; if (step.kind == "say" && step.who.isNotEmpty() && shown % 4 == 0 && text.getOrNull(shown)?.isLetter() == true) table.sounds.murmur(step.who) }
        table.typed = true
    }
    val seen = if (table.typed) text.length else minOf(shown, text.length)
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = tr("Дальше", "Next", "Әрі қарай"), role = Role.Button, onClick = table::next))
    Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        val left = speaker == "alisa"; val think = step.kind == "think"; val shape = RoundedCornerShape(22.dp)
        Box(Modifier.padding(top = 17.dp).fillMaxWidth().heightIn(min = 124.dp).clip(shape).background(Night.copy(alpha = if (speaker.isEmpty()) .78f else .88f)).border(1.dp, if (speaker.isEmpty()) Color.White.copy(alpha = .11f) else if (think) NvGold.copy(alpha = .5f) else NvGold.copy(alpha = .3f), shape).padding(start = 18.dp, end = 18.dp, top = 23.dp, bottom = 24.dp)) {
            Text(remember(text, seen) { buildAnnotatedString { append(text.take(seen)); if (seen < text.length) withStyle(SpanStyle(Color.Transparent)) { append(text.drop(seen)) } } },
                color = if (speaker.isEmpty()) Color(0xFFE6E1D8) else Paper, fontSize = 17.sp, lineHeight = 25.sp, fontStyle = if (think) FontStyle.Italic else FontStyle.Normal)
        }
        if (speaker.isNotEmpty()) Text(personName(speaker, table.store.look) + if (think) "  " + tr("мысли", "thinking", "ойы") else "", Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd).padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)).background(if (left) NvGold else Wine).padding(horizontal = 15.dp, vertical = 6.dp), color = if (left) GoldInk else Color.White, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
        if (table.typed) Glyph(Icons.Down, 18.dp, NvGold, Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 5.dp))
    }
}
@Composable
private fun ChapterPage(step: NvStep, onNext: () -> Unit) = Rise(0) { Column(Modifier.fillMaxSize().background(Deep.copy(alpha = .85f)).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onNext).padding(32.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Text(step.name, color = NvGold, fontSize = 17.sp, lineHeight = 23.sp)
    Text(step.title, color = Paper, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, lineHeight = 43.sp, textAlign = TextAlign.Center)
    Text(tr("Нажмите, чтобы продолжить", "Tap to go on", "Жалғастыру үшін басыңыз"), Modifier.padding(top = 22.dp), color = Paper.copy(alpha = .75f), fontSize = 14.sp, lineHeight = 19.sp)
} }
@Composable
private fun BoxScope.Choices(table: NvTable, step: NvStep, now: NvPlay, live: Boolean) = Rise(modifier = Modifier.align(Alignment.BottomCenter)) {
    val store = table.store; val all = store.story ?: return@Rise
    val clock = remember(now.at) { Animatable(1f) }; val timed = step.seconds > 0 && store.timers
    // Time does not go while a panel is open, and a phone without animations counts it by itself.
    if (timed && live) LaunchedEffect(now.at, now.picks.size) { val from = System.currentTimeMillis(); val whole = (step.seconds * 1_000 * clock.value).toLong(); launch { clock.animateTo(0f, tween(whole.toInt(), easing = LinearEasing)) }; delay(whole - (System.currentTimeMillis() - from)); if (!table.busy) table.late() }
    Column(Modifier.safeDrawingPadding().padding(top = 64.dp).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp), Arrangement.spacedBy(9.dp)) {
        Text(table.say(step.question), Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp)).background(Night.copy(alpha = .88f)).padding(horizontal = 16.dp, vertical = 13.dp), fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        if (timed) Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f)).drawBehind { drawRect(NvGold, size = Size(size.width * clock.value, size.height)) })
        for ((one, closed) in all.options(now)) key(one.id) {
            val mine = one.cost > 0 && one.id in store.owned; val paid = one.cost > 0 && !mine; val sure = table.sure == one.id; val shape = RoundedCornerShape(19.dp); val ink = if (paid) Color.White else Color(0xFF1D1726)
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).graphicsLayer { alpha = if (closed) .62f else 1f }.clip(shape).then(if (paid) Modifier.background(Brush.horizontalGradient(listOf(Color(0xFF7C2036), Wine))) else Modifier.background(Paper.copy(alpha = .94f))).then(if (paid) Modifier.border(if (sure) 2.dp else 1.dp, if (sure) NvGold else NvGold.copy(alpha = .7f), shape) else Modifier)
                .clickable(enabled = !closed && !table.busy, role = Role.Button) { table.take(one.id, one.cost, one.id) }.padding(horizontal = 18.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (closed) tr("Для этого нужно было другое прошлое", "This needs another past", "Бұл үшін өткен басқаша болуы керек еді") else table.say(one.text), color = ink, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                    if (sure) Text(tr("Нажмите ещё раз: спишется ${one.cost} вублей, выбор останется вашим навсегда", "Tap again to pay ${one.cost} Vubli; it stays yours", "Тағы басыңыз: ${one.cost} вубль алынады, таңдау сізде қалады"), Modifier.padding(top = 3.dp), color = ink, fontSize = 13.sp, lineHeight = 18.sp)
                }
                if (closed) Glyph(Icons.Lock, 17.dp, ink) else if (mine) Mine() else if (paid) Price(one.cost)
            }
        }
    }
}
@Composable
private fun BoxScope.Wardrobe(table: NvTable, all: NvStory, step: NvStep) = Rise(modifier = Modifier.align(Alignment.BottomCenter)) {
    val store = table.store; val cost = all.dresses[table.trying]?.cost ?: 0; val item = "wear-${table.trying}"; val ours = cost == 0 || item in store.owned
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(Night.copy(alpha = .95f)).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 12.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp)) {
        Text(if (step.id == "night") tr("Что надеть этой ночью?", "What to wear tonight?", "Бүгін түнде не киесіз?") else tr("В чём войти к врагу?", "What to wear to the enemy?", "Жауға не киіп барасыз?"), Modifier.fillMaxWidth(), fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) { for (id in step.items) {
            val on = table.trying == id; val shape = RoundedCornerShape(18.dp); val price = all.dresses[id]?.cost ?: 0
            Column(Modifier.width(112.dp).fillMaxHeight().clip(shape).background(if (on) Color(0xFF241A2C) else Color.White.copy(alpha = .06f)).border(1.5.dp, if (on) NvGold else Color.White.copy(alpha = .14f), shape).clickable(role = Role.RadioButton) { table.trying = id; table.sure = ""; table.sounds.once("s-silk", .4f) }.semantics { selected = on }.padding(7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                val picture = novellaPicture(store.files, "alisa-$id-${store.look.hair}")
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha = .08f))) { if (picture != null) androidx.compose.foundation.Image(picture, null, Modifier.fillMaxSize(), alignment = androidx.compose.ui.BiasAlignment(0f, .56f), contentScale = ContentScale.Crop) }
                Text(dressName(id), fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
                if (price > 0) { if ("wear-$id" in store.owned) Mine() else Price(price) }
            }
        } }
        GoldKey(if (ours) tr("Надеть", "Put on", "Кию") else if (table.sure == item) tr("Точно купить за", "Sure to pay", "Сатып аласыз ба") + " ${coins(cost.toLong())}?" else tr("Купить за", "Buy for", "Сатып алу") + " " + coins(cost.toLong()), enabled = !table.busy) { table.take(table.trying, cost, item) }
    }
}
@Composable
private fun Final(table: NvTable, now: NvPlay) = Rise(0) { Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x660B0D15), .45f to Color(0xF20B0D15), 1f to Color(0xF20B0D15))).safeDrawingPadding().padding(top = 64.dp).verticalScroll(rememberScrollState(), reverseScrolling = false).padding(horizontal = 18.dp).padding(bottom = 18.dp), Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
    val store = table.store
    Text(tr("Конец первой истории", "The end of the first story", "Бірінші оқиғаның соңы"), color = NvGold, fontSize = 15.sp, lineHeight = 20.sp)
    Big(ending(now.ending).first, 33)
    for (id in NvPlay.STATS) { val n = now.stats[id] ?: 0; Row(Modifier.fillMaxWidth().semantics(true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Text(statName(id), Modifier.width(96.dp), fontSize = 16.sp, lineHeight = 21.sp)
        Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(Color.White.copy(alpha = .12f))) { Box(Modifier.fillMaxHeight().fillMaxWidth((n / 14f).coerceIn(0f, 1f)).clip(CircleShape).background(Brush.horizontalGradient(listOf(Wine, NvGold)))) }; Text("$n", Modifier.width(24.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.End) } }
    if (store.earned > 0) CoinText(tr("Заработано за этот проход: ", "Earned this time: ", "Осы жолы табылды: ") + coins(store.earned.toLong()), Modifier, NvGold, 16.sp, 21.sp, FontWeight.Bold)
    Text(tr("Концовок открыто: ${store.endings.size} из ${ENDINGS.size}. Вернитесь к любой главе и поступите иначе. Купленное остаётся вашим.", "Endings found: ${store.endings.size} of ${ENDINGS.size}. Go back to any chapter and choose otherwise. What you bought stays yours.", "Ашылған соңы: ${store.endings.size} / ${ENDINGS.size}. Кез келген тарауға оралып, басқаша таңдаңыз."), fontSize = 16.sp, lineHeight = 23.sp)
    GoldKey(tr("Выбрать главу", "Choose a chapter", "Тарау таңдау")) { table.panel = "chapters" }
    QuietKey(tr("Концовки и награды", "Endings and prizes", "Соңдары мен сыйлықтар"), Lucide.Trophy, Modifier.fillMaxWidth()) { table.panel = "prizes" }
} }

// ---------- before the story ----------

@Composable
private fun BoxScope.Title(table: NvTable) {
    val saved = table.store.saved; val begun = saved != null && (saved.at > 0 || saved.picks.isNotEmpty())
    Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
        Text(tr("Белая ночь", "White Night", "Ақ түн"), Modifier.semantics { heading() }, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 52.sp, lineHeight = 54.sp, letterSpacing = (-1).sp)
        Text(tr("Дом на Мойке, украденная картина и двое мужчин, одному из которых нельзя верить. 18+, около получаса, четыре концовки.", "A house on the Moika, a stolen painting and two men, one of whom should not be trusted. 18+, about half an hour, four endings. The story is in Russian.", "Мойкадағы үй, ұрланған сурет және екі ер адам. 18+, жарты сағаттай, төрт түрлі соңы бар. Оқиға орыс тілінде."), Modifier.padding(bottom = 4.dp), fontSize = 16.sp, lineHeight = 23.sp)
        if (begun) GoldKey(if (saved!!.done) tr("Открыть финал", "Open the ending", "Соңын ашу") else tr("Продолжить", "Continue", "Жалғастыру")) { table.go(saved) } else GoldKey(tr("Начать", "Begin", "Бастау"), onClick = table::begin)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (begun) QuietKey(tr("Главы", "Chapters", "Тараулар"), Lucide.Book, Modifier.weight(1f)) { table.panel = "chapters" }; QuietKey(tr("Награды", "Prizes", "Сыйлықтар"), Lucide.Trophy, Modifier.weight(1f)) { table.panel = "prizes" } }
    }
}
@Composable
private fun BoxScope.Sheet(content: @Composable ColumnScope.() -> Unit) = Rise(modifier = Modifier.align(Alignment.BottomCenter)) { val shape = RoundedCornerShape(26.dp)
    Box(Modifier.safeDrawingPadding().padding(top = 60.dp).padding(12.dp)) { Column(Modifier.fillMaxWidth().clip(shape).background(Night.copy(alpha = .93f)).border(1.dp, NvGold.copy(alpha = .3f), shape).verticalScroll(rememberScrollState()).padding(18.dp), Arrangement.spacedBy(13.dp), content = content) } }
@Composable
private fun BoxScope.Adult(table: NvTable) = Sheet {
    Big("18+", 30)
    Text(tr("Это романтическая история для взрослых: в ней есть чувственные сцены и угрозы. Продолжая, вы подтверждаете, что вам исполнилось 18 лет.", "This is a romance for adults with sensual scenes and threats. By going on you confirm that you are 18 or older.", "Бұл ересектерге арналған романтикалық оқиға. Жалғастыру арқылы 18 жасқа толғаныңызды растайсыз."), fontSize = 16.sp, lineHeight = 24.sp)
    GoldKey(tr("Мне есть 18", "I am 18 or older", "18-ге толдым")) { table.keep(null, adult = true) { if (table.store.adult) table.screen = "look" } }
    QuietKey(tr("Назад", "Back", "Артқа"), null, Modifier.fillMaxWidth()) { table.screen = "title" }
}
@Composable
private fun BoxScope.Looks(table: NvTable) = Sheet {
    Big(tr("Кто вернётся в Петербург?", "Who comes back to Petersburg?", "Петербургке кім оралады?"))
    LookForm(table)
    GoldKey(tr("Войти в историю", "Enter the story", "Оқиғаға кіру")) { table.keep(null, table.store.look); table.go(null) }
}
@Composable
private fun LookForm(table: NvTable) {
    val store = table.store; val look = store.look; var name by remember { mutableStateOf(look.name) }
    Text(tr("Имя героини", "Her name", "Кейіпкердің аты"), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp)).background(Color.White.copy(alpha = .08f)).border(1.dp, Color.White.copy(alpha = .3f), RoundedCornerShape(15.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Field(name, { name = it.filter { sign -> sign.isLetter() || sign == ' ' || sign == '-' }.take(16); store.look = store.look.copy(name = name.trim().ifEmpty { "Алиса" }) }, tr("Имя героини", "Her name", "Кейіпкердің аты"), Modifier.fillMaxWidth()) }
    Swatches(tr("Волосы", "Hair", "Шашы"), hairs(), look.hair) { store.look = store.look.copy(hair = it); table.sounds.once("s-tap", .4f) }
    Swatches(tr("Глаза", "Eyes", "Көзі"), eyes(), look.eyes) { store.look = store.look.copy(eyes = it); table.sounds.once("s-tap", .4f) }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(title: String, all: List<Triple<String, String, Color>>, now: String, onPick: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(title, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { for ((id, name, ink) in all) { val on = id == now
        Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (on) NvGold.copy(alpha = .15f) else Color.Transparent).border(1.5.dp, if (on) NvGold else Color.White.copy(alpha = .18f), CircleShape).clickable(role = Role.RadioButton) { onPick(id) }.semantics { selected = on }.padding(start = 9.dp, end = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Box(Modifier.size(27.dp).clip(CircleShape).background(ink).border(1.dp, Color.White.copy(alpha = .4f), CircleShape)); Text(name, fontSize = 14.sp, lineHeight = 19.sp) } } }
}

// ---------- the menu ----------

@Composable
private fun Line(icon: ImageVector, title: String, small: String = "", smallFirst: Boolean = false, enabled: Boolean = true, lit: Boolean = false, onClick: (() -> Unit)? = null, side: (@Composable () -> Unit)? = null) { val shape = RoundedCornerShape(19.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).graphicsLayer { alpha = if (enabled) 1f else .5f }.clip(shape).background(if (lit) NvGold.copy(alpha = .14f) else Color.White.copy(alpha = .07f)).then(if (lit) Modifier.border(1.dp, NvGold.copy(alpha = .45f), shape) else Modifier).then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Glyph(icon, 20.dp, if (lit) NvGold else Paper)
        Column(Modifier.weight(1f)) { val note: @Composable () -> Unit = { if (small.isNotEmpty()) Text(small, color = Paper.copy(alpha = .8f), fontSize = 13.sp, lineHeight = 18.sp) }
            if (smallFirst) note(); Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold); if (!smallFirst) note() }
        side?.invoke()
    } }
@Composable
private fun Switch(icon: ImageVector, title: String, on: Boolean, onTurn: () -> Unit) = Line(icon, title, onClick = onTurn) { Text(if (on) tr("вкл", "on", "қосулы") else tr("выкл", "off", "өшірулі"), color = NvGold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
@Composable
private fun Panel(table: NvTable, all: NvStory, now: NvPlay?) {
    val store = table.store; val touch = remember { MutableInteractionSource() }
    Rise(0) { Box(Modifier.fillMaxSize().background(Deep).clickable(touch, null, onClick = { }).safeDrawingPadding()) {
        val title = when (table.panel) { "menu" -> tr("Белая ночь", "White Night", "Ақ түн"); "look" -> tr("Имя и внешность", "Name and looks", "Аты мен келбеті"); "log" -> tr("Что было сказано", "What was said", "Не айтылды"); "chapters" -> tr("Главы", "Chapters", "Тараулар"); else -> tr("Концовки и награды", "Endings and prizes", "Соңдары мен сыйлықтар") }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Big(title) }; Round(Icons.Close, tr("Закрыть", "Close", "Жабу"), onClick = table::shut) }
            if (table.panel == "log") {
                val list = rememberLazyListState(maxOf(0, table.log.size - 1))
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 18.dp), list, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (table.log.isEmpty()) item { Text(tr("Пока ничего.", "Nothing yet.", "Әзірге ештеңе жоқ."), fontSize = 16.sp) }
                    items(table.log.toList()) { (who, words) -> Column { if (who.isNotEmpty()) Text(personName(who, store.look), color = NvGold, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold); Text(table.say(words), fontSize = 16.sp, lineHeight = 23.sp) } }
                }
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 24.dp), Arrangement.spacedBy(9.dp)) { when (table.panel) {
                "menu" -> {
                    Line(Lucide.Book, tr("Главы", "Chapters", "Тараулар"), onClick = { table.panel = "chapters" })
                    Line(Lucide.Shirt, tr("Имя и внешность", "Name and looks", "Аты мен келбеті"), onClick = { table.panel = "look" })
                    Line(Lucide.Lines, tr("Что было сказано", "What was said", "Не айтылды"), onClick = { table.panel = "log" })
                    Line(Lucide.Trophy, tr("Концовки и награды", "Endings and prizes", "Соңдары мен сыйлықтар"), onClick = { table.panel = "prizes" })
                    Switch(Lucide.SkipNext, tr("Листать само", "Turn pages by itself", "Өзі парақтасын"), store.auto) { store.turnAuto() }
                    Switch(Lucide.Timer, tr("Выборы на время", "Timed choices", "Уақытқа таңдау"), store.timers) { store.turnTimers() }
                    if (now != null) Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(7.dp)) { for (pair in NvPlay.STATS.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { for (id in pair) Row(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .06f)).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.SpaceBetween) { Text(statName(id), fontSize = 15.sp, lineHeight = 20.sp); Text("${now.stats[id] ?: 0}", color = NvGold, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold) } } }
                }
                "look" -> LookForm(table)
                "chapters" -> {
                    Text(tr("Вернуться можно бесплатно. Выборы после этой главы сделаете заново.", "Going back is free. The choices after that chapter are made again.", "Оралу тегін. Осы тараудан кейінгі таңдаулар қайта жасалады."), Modifier.padding(bottom = 4.dp), color = Paper.copy(alpha = .85f), fontSize = 16.sp, lineHeight = 23.sp)
                    for (one in all.steps.filter { it.kind == "chapter" }) { val open = (now ?: store.saved)?.marks?.containsKey(one.n) == true; Line(if (open) Lucide.Book else Icons.Lock, if (open) one.title else "•  •  •", one.name, true, open, onClick = { table.toChapter(one.n) }) }
                    QuietKey(tr("Начать с самого начала", "Start from the very beginning", "Басынан бастау"), Icons.Again, Modifier.fillMaxWidth().padding(top = 4.dp), table::begin)
                }
                else -> {
                    val pays = all.pays
                    Text(tr("Каждая глава приносит ${pays["chapter"]} вублей, первый финал ${pays["finish"]}, все четыре концовки ещё ${pays["all"]}. Награда даётся один раз.", "Each chapter brings ${pays["chapter"]} Vubli, the first ending ${pays["finish"]}, all four endings ${pays["all"]} more. Each prize is given once.", "Әр тарау ${pays["chapter"]} вубль, бірінші финал ${pays["finish"]}, төрт соңы түгел болса тағы ${pays["all"]}. Сыйлық бір рет беріледі."), Modifier.padding(bottom = 4.dp), color = Paper.copy(alpha = .85f), fontSize = 16.sp, lineHeight = 23.sp)
                    for (id in ENDINGS) { val open = id in store.endings; val (name, how) = ending(id); Line(Lucide.Book, if (open) name else tr("Закрытая концовка", "A hidden ending", "Жабық соңы"), how, lit = open) { Price(pays["ending"] ?: 0) } }
                    for (id in WINS) { val (name, how) = prize(id); Line(Lucide.Trophy, name, how, lit = id in store.wins) { Price(pays["win-$id"] ?: 0) } }
                }
            } }
        }
    } }
}

/** The way into the story from the list of games. */
@Composable
internal fun NovellaDoor(wide: Boolean, onPlay: () -> Unit) = Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).height(if (wide) 330.dp else 470.dp).background(Deep).clickable(role = Role.Button, onClick = onPlay)) {
    StillPicture(R.drawable.novella_canal, Modifier.fillMaxSize(), ContentScale.Crop)
    val pair: @Composable (Modifier) -> Unit = { place -> Box(place) { StillPicture(R.drawable.novella_dmitry, Modifier.align(Alignment.BottomEnd).fillMaxHeight().aspectRatio(2 / 3f), align = Alignment.BottomCenter); StillPicture(R.drawable.novella_alisa, Modifier.align(Alignment.BottomStart).fillMaxHeight(.94f).aspectRatio(2 / 3f), align = Alignment.BottomCenter) } }
    val words: @Composable (Modifier) -> Unit = { place -> Column(place, Arrangement.spacedBy(9.dp)) {
        Text(tr("Белая ночь", "White Night", "Ақ түн"), color = Paper, fontFamily = FontFamily.Serif, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
        Text(tr("Новелла для взрослых. Дом на Мойке, украденная картина и выборы, от которых зависит всё. 18+", "A visual novel for adults: a stolen painting and choices that decide everything. 18+, in Russian", "Ересектерге арналған новелла: ұрланған сурет және бәрін шешетін таңдаулар. 18+, орыс тілінде"), color = Paper, fontSize = 15.sp, lineHeight = 21.sp)
        Box(Modifier.widthIn(min = 132.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(19.dp)).background(NvGold).padding(horizontal = 22.dp), Alignment.Center) { Text(tr("Открыть", "Open", "Ашу"), color = GoldInk, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
    } }
    if (wide) { pair(Modifier.align(Alignment.BottomEnd).padding(top = 14.dp, end = 26.dp).fillMaxHeight().width(330.dp)); Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF00B0D15), .42f to Color(0xB80B0D15), .72f to Color.Transparent))); words(Modifier.align(Alignment.CenterStart).fillMaxWidth(.5f).padding(26.dp)) }
    else { pair(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).height(400.dp).width(330.dp)); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.36f to Color.Transparent, .66f to Color(0xF50B0D15)))); words(Modifier.align(Alignment.BottomStart).padding(20.dp)) }
}
