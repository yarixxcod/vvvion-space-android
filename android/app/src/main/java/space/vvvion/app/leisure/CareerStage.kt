package space.vvvion.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.random.Random

/** The pictures are named one by one, so that the shrinker sees every one of them. */
internal fun careerThing(id: String): Int = when (id) {
    "bill" -> R.drawable.career_i_bill; "bow" -> R.drawable.career_i_bow; "case" -> R.drawable.career_i_case; "cloche" -> R.drawable.career_i_cloche; "coffee" -> R.drawable.career_i_coffee
    "contacts" -> R.drawable.career_i_contacts; "cup" -> R.drawable.career_i_cup; "etiquette" -> R.drawable.career_i_etiquette; "fleet" -> R.drawable.career_i_fleet; "glass" -> R.drawable.career_i_glass
    "gloves" -> R.drawable.career_i_gloves; "hands" -> R.drawable.career_i_hands; "headset" -> R.drawable.career_i_headset; "helper" -> R.drawable.career_i_helper; "kitchen" -> R.drawable.career_i_kitchen
    "luck" -> R.drawable.career_i_luck; "notebook" -> R.drawable.career_i_notebook; "pin" -> R.drawable.career_i_pin; "schedule" -> R.drawable.career_i_schedule; "shaker" -> R.drawable.career_i_shaker
    "smile" -> R.drawable.career_i_smile; "tablet" -> R.drawable.career_i_tablet; "tongs" -> R.drawable.career_i_tongs; "towel" -> R.drawable.career_i_towel; "tray" -> R.drawable.career_i_tray
    "venue" -> R.drawable.career_i_venue; "waiters" -> R.drawable.career_i_waiters; "watch" -> R.drawable.career_i_watch; else -> R.drawable.career_i_coin
}
internal fun careerRoom(id: String): Int = when (id) { "yard" -> R.drawable.career_r_yard; "kitchen" -> R.drawable.career_r_kitchen; "office" -> R.drawable.career_r_office; "palace" -> R.drawable.career_r_palace; else -> R.drawable.career_r_hall }
private val VOVA = intArrayOf(R.drawable.career_v01, R.drawable.career_v02, R.drawable.career_v03, R.drawable.career_v04, R.drawable.career_v05, R.drawable.career_v06, R.drawable.career_v07, R.drawable.career_v08, R.drawable.career_v09, R.drawable.career_v10, R.drawable.career_v11, R.drawable.career_v12, R.drawable.career_v13, R.drawable.career_v14, R.drawable.career_v15)
internal fun careerVova(stage: Int): Int = VOVA[(stage - 1).coerceIn(VOVA.indices)]

/** A picture of the app read away from the frame: a list of them does not stumble. */
@Composable
internal fun StillPicture(id: Int, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit, align: Alignment = Alignment.Center, filter: ColorFilter? = null) {
    val pictures = LocalPictures.current
    if (pictures != null) AsyncImage(id, null, pictures, modifier, alignment = align, contentScale = scale, colorFilter = filter)
    else Image(painterResource(id), null, modifier, align, scale, colorFilter = filter)
}

/** Where the figure is bent: sizes, a lean in degrees and a shift in parts of its height. */
internal class CareerPose(val wide: Float = 1f, val tall: Float = 1f, val lean: Float = 0f, val side: Float = 0f, val up: Float = 0f)
private val REST = CareerPose()
/** The own gesture of every place: how he moves, what flies out of his hands and from where (parts of the figure). */
private class CareerTrick(val move: List<CareerPose>, val prop: String, val x: Float, val y: Float, val word: CareerWords? = null)
private val TIRED = listOf(REST, CareerPose(1.02f, .95f), CareerPose(.99f, 1.02f), REST)
private val LIFT = listOf(REST, CareerPose(1.06f, .9f), CareerPose(.97f, 1.05f, up = .03f), REST)
private val SHINE = listOf(REST, CareerPose(lean = -2f), CareerPose(lean = 2f), REST)
private val SWING = listOf(REST, CareerPose(lean = -3f, side = -.03f), CareerPose(lean = 3f, side = .03f), REST)
private val BOW = listOf(REST, CareerPose(1.01f, .95f, 5f), CareerPose(1.01f, .95f, 5f), REST)
private val SHAKE = listOf(REST, CareerPose(lean = -3f), CareerPose(lean = 3f), CareerPose(lean = -3f), CareerPose(lean = 3f), REST)
private val RAISE = listOf(REST, CareerPose(1.03f, .96f), CareerPose(.98f, 1.04f, up = .025f), CareerPose(up = .02f), REST)
private val TRICKS = listOf(
    CareerTrick(TIRED, "cup", .66f, .62f), CareerTrick(LIFT, "bill", .62f, .38f), CareerTrick(SHINE, "✦", .49f, .45f), CareerTrick(SWING, "tray", .4f, .47f), CareerTrick(SHINE, "✦", .58f, .4f),
    CareerTrick(BOW, "glass", .26f, .26f), CareerTrick(SHAKE, "shaker", .27f, .26f), CareerTrick(SHAKE, "tongs", .24f, .28f), CareerTrick(BOW, "notebook", .36f, .55f),
    CareerTrick(RAISE, "headset", .5f, .16f, CareerWords("Банкет готов!", "The banquet is ready!", "Банкет дайын!")), CareerTrick(RAISE, "tablet", .3f, .38f), CareerTrick(RAISE, "cloche", .22f, .26f),
    CareerTrick(RAISE, "↗", .58f, .4f), CareerTrick(RAISE, "✦", .68f, .52f), CareerTrick(RAISE, "pin", .28f, .22f, CareerWords("За мечту!", "To the dream!", "Арман үшін!")),
)

/** How the whole body feels, for how long, and what is heard. */
private class CareerFeeling(val move: List<CareerPose>, val ms: Int, val loud: Float)
private val FEELINGS = mapOf(
    "laugh" to CareerFeeling(listOf(REST) + List(5) { listOf(CareerPose(1.01f, .985f, if (it % 2 == 0) -1.6f else 1.6f, up = .016f), CareerPose(.995f, 1.01f)) }.flatten() + REST, 1_500, .5f),
    "joy" to CareerFeeling(listOf(REST, CareerPose(1.06f, .92f), CareerPose(.96f, 1.05f, up = .09f), CareerPose(1.05f, .94f), CareerPose(.98f, 1.03f, 2f, up = .05f), REST), 1_300, .45f),
    "cry" to CareerFeeling(listOf(REST) + List(4) { listOf(CareerPose(1.02f, .955f), CareerPose(1.012f, .97f)) }.flatten() + listOf(CareerPose(1.02f, .95f), REST), 2_600, .4f),
)

/** What flies over the scene: a sum, a word or a thing. [x] and [y] are parts of it. */
private class CareerFly(val key: Long, val words: String, val thing: Int, val x: Float, val y: Float, val drift: Float, val big: Boolean)

/** Everything that moves on the scene. It knows nothing of the rules. */
@Stable
internal class CareerShow(val sounds: CareerSounds? = null) {
    /** What his face shows: "laugh", "joy", "cry" or nothing. */
    var mood by mutableStateOf(""); private set
    var felt by mutableIntStateOf(0); private set
    /** The points of a walk in parts of his width; the last one is where he stands. */
    var road = listOf(0f); private set
    var pace = 1f; private set
    var walks by mutableIntStateOf(0); private set
    var walking by mutableStateOf(false)
    private var lastShow = 0L
    var poses by mutableStateOf(listOf(REST)); private set
    /** Grows with every movement: the figure starts it anew. */
    var turn by mutableIntStateOf(0); private set
    var length = 160; private set
    var flash = 0f; private set
    /** Animations are off in Android: only the sums are shown. */
    var still by mutableStateOf(false)
    var lastTap = System.currentTimeMillis()
    private var next = 0L
    private var nextTrick = 18L
    private val air = mutableStateListOf<CareerFly>()
    private val flying: List<CareerFly> get() = air

    fun move(all: List<CareerPose>, ms: Int, light: Float = 0f) { if (still) return; poses = all; length = ms; flash = light; turn++ }
    private fun fly(words: String, thing: Int, x: Float, y: Float, spread: Float, big: Boolean) { if (air.size < 26) air += CareerFly(next++, words, thing, x, y, (Random.nextFloat() - .5f) * spread, big) }
    fun say(words: String, x: Float, y: Float, big: Boolean = false) = fly(words, 0, x, y, 60f, big)
    fun burst(things: List<String>, count: Int) { if (!still) for (at in 0 until count) fly("", careerThing(things[at % things.size]), .3f + Random.nextFloat() * .4f, .35f + Random.nextFloat() * .35f, 260f, false) }
    fun play(name: String, loud: Float = .5f) { sounds?.play(name, loud) }
    fun feel(next: String, quiet: Boolean = false) { val how = FEELINGS[next] ?: return; mood = next; felt++; move(how.move, how.ms); if (!quiet) play(next, how.loud) }
    fun calmDown() { mood = "" }
    val feelingMs get() = FEELINGS[mood]?.ms ?: 0
    fun walk(points: List<Float>, speed: Float = 1f) { if (still || walking) return; road = points; pace = speed; walks++ }
    val roadMs get() = (road.zipWithNext { a, b -> abs(b - a) }.sum() * 3_400).coerceAtLeast(1_100f) / pace
    /** Nobody taps: he lives by himself. He walks about, does what his place does, and a tired beginner may even cry. */
    fun live(stage: Int) {
        val now = System.currentTimeMillis()
        if (now - lastTap < 7_000 || now - lastShow < 8_000) return
        lastShow = now
        val luck = Random.nextFloat()
        if (luck < .55f) { val side = (if (Random.nextBoolean()) 1 else -1) * (.14f + Random.nextFloat() * .12f); walk(listOf(0f, side, side * -.6f, 0f)) }
        else if (luck < .8f) trick(stage)
        else feel(if (stage <= 4 && luck > .9f) "cry" else "laugh", now - lastTap > 60_000)
    }
    fun trick(stage: Int) {
        val one = TRICKS[(stage - 1).coerceIn(TRICKS.indices)]
        move(one.move, 760)
        if (one.prop.length == 1) say(one.prop, one.x, one.y, true) else if (!still) fly("", careerThing(one.prop), one.x, one.y, 60f, false)
        one.word?.let { say(it.now, .5f, .14f, true) }
    }
    fun hop(crit: Boolean, rush: Boolean, taps: Long) {
        lastTap = System.currentTimeMillis()
        if (crit) { burst(listOf("bill", "coin"), 3); move(listOf(CareerPose(1.12f, .88f), CareerPose(.94f, 1.1f, up = .05f), REST), 400, .35f) }
        else move(listOf(CareerPose(1.08f, .92f), CareerPose(.96f, 1.05f, if (!rush) 0f else if (taps % 2 == 0L) -3f else 3f, up = .02f), REST), 165)
    }
    /** From time to time a tap ends with the gesture of the place. */
    fun trickIn(taps: Long, stage: Int) { if (taps < nextTrick) return; val first = nextTrick == 18L; nextTrick = taps + 22 + Random.nextInt(14); if (!first || taps < 40) trick(stage) }

    @Composable
    fun Air(size: IntSize, modifier: Modifier = Modifier) = Box(modifier.clearAndSetSemantics { }) { for (one in flying) key(one.key) { Flight(one, size) { air.remove(one) } } }
    @Composable
    private fun Flight(one: CareerFly, size: IntSize, onEnd: () -> Unit) {
        val way = remember { Animatable(0f) }
        LaunchedEffect(Unit) { way.animateTo(1f, tween(if (one.big) 1_000 else 760, easing = LinearEasing)); if (still) kotlinx.coroutines.delay(420); onEnd() }
        Box(Modifier.graphicsLayer {
            val at = if (still) .25f else way.value; val out = 1f - (1f - at) * (1f - at)
            val rise = if (one.thing == 0) -out * 96f else if (at < .35f) -at / .35f * 62f else -62f + (at - .35f) / .65f * 96f
            translationX = one.x * size.width - this.size.width / 2 + one.drift * out * density
            translationY = one.y * size.height - this.size.height / 2 + rise * density
            val grow = (at / .2f).coerceAtMost(1f); scaleX = .6f + .5f * grow; scaleY = scaleX
            alpha = if (still) 1f else if (at < .15f) at / .15f else if (at < .6f) 1f else (1f - at) / .4f
        }) {
            if (one.thing != 0) Image(painterResource(one.thing), null, Modifier.size(46.dp))
            else Text(one.words, color = if (one.big) Color(0xFFFFE08A) else Color.White, fontSize = if (one.big) 28.sp else 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, style = TextStyle(shadow = Shadow(Color(0xCC1A0E2E), blurRadius = 9f)))
        }
    }
}

/** Vova himself. Every finger that comes down is one tap, several at once count too. */
@Composable
internal fun CareerHero(show: CareerShow, stage: Int, rig: CareerRig, label: String, modifier: Modifier = Modifier, onTap: (Float, Float) -> Unit) {
    val hit by rememberUpdatedState(onTap)
    val way = remember { Animatable(1f) }
    val come = remember { Animatable(1f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var seen by remember { mutableIntStateOf(stage) }
    LaunchedEffect(show.turn) { if (show.turn > 0) { way.snapTo(0f); way.animateTo(1f, tween(show.length, easing = FastOutSlowInEasing)) } }
    LaunchedEffect(stage) { if (stage != seen) { seen = stage; come.snapTo(0f); come.animateTo(1f, androidx.compose.animation.core.spring(.5f, 260f)) } }
    val feeling = remember { Animatable(0f) }
    LaunchedEffect(show.felt) { if (show.mood.isNotEmpty()) coroutineScope { val ms = show.feelingMs; feeling.snapTo(0f); launch { feeling.animateTo(ms.toFloat(), tween(ms, easing = LinearEasing)) }; delay(ms.toLong()); show.calmDown() } }
    val road = remember { Animatable(0f) }
    LaunchedEffect(show.walks) {
        if (show.walks == 0) return@LaunchedEffect
        show.walking = true
        try { coroutineScope { val steps = launch { while (true) { show.play("step", .22f); delay((280 / show.pace).toLong()) } }; road.snapTo(0f); road.animateTo(1f, tween(show.roadMs.toInt(), easing = LinearEasing)); steps.cancel() } } finally { show.walking = false }
    }
    val bones = remember(rig) { CareerBones(rig) }
    val picture = painterResource(careerVova(stage))
    val breath = if (show.still) null else rememberInfiniteTransition(label = "breath").animateFloat(0f, 1f, infiniteRepeatable(tween(1_900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    Box(modifier.onSizeChanged { size = it }.pointerInput(Unit) {
        awaitPointerEventScope { while (true) { val event = awaitPointerEvent(); if (event.type == PointerEventType.Press) for (one in event.changes) if (one.changedToDown()) { one.consume(); hit(one.position.x / size.width.coerceAtLeast(1), (one.position.y / size.height.coerceAtLeast(1) - .06f).coerceAtLeast(.08f)) } } }
    }.clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick(label) { hit(.5f, .36f); true } }, Alignment.BottomCenter) {
        val flash = show.flash
        val lit = remember(flash, show.turn) { if (flash == 0f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(1f + flash, 1f + flash, 1f + flash * .6f, 1f) }) }
        val hot by remember { derivedStateOf { way.value < .75f } }
        Canvas(Modifier.heightIn(max = 760.dp).fillMaxHeight().aspectRatio(680f / 880f).graphicsLayer {
            transformOrigin = TransformOrigin(.5f, .98f)
            val all = show.poses; val at = way.value * (all.size - 1); val from = at.toInt().coerceIn(0, all.lastIndex); val a = all[from]; val b = all[(from + 1).coerceAtMost(all.lastIndex)]; val part = at - from
            fun mix(x: Float, y: Float) = x + (y - x) * part
            val air = breath?.value ?: 0f; val here = come.value
            scaleX = mix(a.wide, b.wide) * (1f - .006f * air) * (.6f + .4f * here); scaleY = mix(a.tall, b.tall) * (1f + .012f * air) * (.6f + .4f * here)
            val gone = if (!show.walking) 0f else { val points = show.road; val on = road.value * (points.size - 1); val old = on.toInt().coerceIn(0, points.lastIndex); points[old] + (points[(old + 1).coerceAtMost(points.lastIndex)] - points[old]) * (on - old) }
            rotationZ = mix(a.lean, b.lean); translationX = mix(a.side, b.side) * this.size.height + gone * this.size.width; translationY = -mix(a.up, b.up) * this.size.height
            alpha = here.coerceIn(0f, 1f)
        }) { bones.draw(this, picture, if (hot) lit else null, if (show.walking) road.value * show.roadMs * show.pace / 560f else null, show.mood, if (show.still) 400f else feeling.value) }
        show.Air(size, Modifier.matchParentSize())
    }
}
/** The head of Vova at a place, cut from the whole figure. [known] false: only a shadow. */
@Composable
internal fun CareerFace(stage: Int, size: Dp, known: Boolean = true) = Box(Modifier.size(size).clip(RoundedCornerShape(size * .32f)).background(LocalPalette.current.accent.copy(alpha = .16f)).clearAndSetSemantics { }, Alignment.TopCenter) {
    StillPicture(careerVova(stage), Modifier.fillMaxSize().graphicsLayer { transformOrigin = TransformOrigin(.5f, .02f); scaleX = 2f; scaleY = 2f; alpha = if (known) 1f else .4f }, ContentScale.Crop, Alignment.TopCenter, if (known) null else ColorFilter.tint(Color.Black))
}
