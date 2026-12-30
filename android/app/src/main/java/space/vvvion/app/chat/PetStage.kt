package space.vvvion.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val Night = Color(0xFF0B0C10)
@Composable
internal fun FoodPicture(id: String, size: Dp, modifier: Modifier = Modifier) = Image(painterResource(foodPicture(id)), null, modifier.size(size))

/** A piece on its way: from the hand to the mouth, and there it goes in three bites. */
private class Meal(val id: String, val from: Offset) { val way = Animatable(0f); val eaten = Animatable(0f) }

/** The home of the pet on the whole screen: the food is thrown to it from the tray or carried by a finger. */
@Composable
internal fun PetHome(store: PetStore, money: MoneyStore, kind: AiFaceKind, onWear: (AiFaceKind) -> Unit, onShop: () -> Unit, onTopUp: () -> Unit, onClose: () -> Unit) {
    // The back gesture leaves the panel of the looks first, then the home itself.
    Dialog({ if (store.panel) store.panel = false else onClose() }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { PetRoom(store, money, kind, onWear, onShop, onTopUp, onClose) }
}
@Composable
private fun PetRoom(store: PetStore, money: MoneyStore, kind: AiFaceKind, onWear: (AiFaceKind) -> Unit, onShop: () -> Unit, onTopUp: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // While a piece is being eaten the numbers wait: joy grows when the meal is over.
    var before by remember { mutableStateOf<Pet?>(null) }
    val pet = before ?: store.now
    val clock = rememberClock(true)
    // While a look is drawn its parts grow one by one; then it is whole and stays with the account.
    val births = remember(store.drawing) { mutableStateMapOf<Int, Float>() }
    val sketch = store.sketch
    LaunchedEffect(sketch) { val some = sketch ?: return@LaunchedEffect; var turn = 0; for (at in some.parts.indices) if (at !in births) births[at] = clock.value + .09f * turn++ }
    val worn = store.now?.look
    val face = remember(kind, worn, sketch, births) { if (sketch != null) Skin(kind, sketch) { at -> if (clock.value == 0f) 1f else births[at]?.let { ((clock.value - it) / .55f).coerceIn(0f, 1f) } ?: 0f } else Skin(kind, worn) }
    val looks = store.panel
    val live by rememberUpdatedState(LocalShown.current)
    val drawing = store.drawing ?: store.now?.drawing
    LaunchedEffect(drawing) { if (drawing != null) store.follow() }
    var mood by remember { mutableStateOf<FaceMood?>(null) }
    var wants by remember { mutableStateOf(false) }
    var chews by remember { mutableStateOf(false) }
    var meal by remember { mutableStateOf<Meal?>(null) }
    var plus by remember { mutableStateOf(0 to 0) }
    var gift by remember { mutableStateOf<PetGift?>(null) }
    var pick by remember { mutableStateOf<String?>(null) }
    var way by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<Pair<String, Offset>?>(null) }
    var body by remember { mutableStateOf(Rect.Zero) }
    var tray by remember { mutableStateOf(Rect(0f, Float.MAX_VALUE, 0f, Float.MAX_VALUE)) }
    val turnX = remember { Animatable(0f) }; val turnY = remember { Animatable(0f) }
    val still = remember(clock) { { clock.value == 0f } }
    fun mouth() = Offset(body.center.x, body.top + body.height * face.lips)
    fun back() { scope.launch { turnX.animateTo(0f, spring(.42f, 130f)) }; scope.launch { turnY.animateTo(0f, spring(.42f, 130f)) } }
    LaunchedEffect(store) { store.load(); while (true) { delay(120_000); if (live && !store.busy) store.load() } }
    suspend fun glad(ms: Long) { mood = FaceMood.JOY; delay(ms); if (mood == FaceMood.JOY) mood = null }
    LaunchedEffect(store.turned) { if (store.turned > 0) glad(2_800) }
    suspend fun taken(next: Pet, ms: Long) { if (next.gained > 0) plus = next.gained to plus.second + 1; Buzz.done(context); glad(if (next.gifts.isEmpty()) ms else 700); next.gifts.firstOrNull()?.let { gift = it; money.loadPurse() } }
    fun feed(id: String, from: Offset) {
        val now = store.now ?: return
        val food = now.foods.firstOrNull { it.id == id } ?: return
        if (store.busy || meal != null) return
        if (food.count < 1) { pick = id; return }
        if (now.full) { context.toast(tr("Он сыт и доволен. Приходите попозже", "It is full and happy. Come back later", "Ол тоқ әрі риза. Кейінірек келіңіз")); scope.launch { glad(1_200) }; return }
        scope.launch {
            val one = Meal(id, from)
            meal = one; wants = true; before = now.copy(foods = now.foods.map { if (it.id == id) it.copy(count = it.count - 1) else it })
            // The answer of the server and the meal go side by side: nobody waits for the network to see the bite.
            val next = coroutineScope {
                val answer = async { store.act(false, "action" to "feed", "food" to id) }
                one.way.animateTo(1f, tween(520, easing = LinearEasing))
                wants = false; chews = true
                for (bite in 1..3) { Buzz.tap(context); one.eaten.animateTo(bite.toFloat(), tween(140)); if (!still()) delay(130) }
                answer.await()
            }
            meal = null; chews = false; wants = false; before = null
            if (next != null) taken(next, 1_500)
        }
    }
    fun stroke() {
        Buzz.tap(context)
        scope.launch { glad(1_700) }
        val now = store.now ?: return
        if (now.strokes < 1 || now.full || store.busy) return
        scope.launch { store.act(true, "action" to "stroke")?.let { if (it.gained > 0) plus = it.gained to plus.second + 1; it.gifts.firstOrNull()?.let { one -> gift = one } } }
    }

    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    LaunchedEffect(window) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false } }
    val glow by animateColorAsState(lerp(face.middle, Color(0xFF0C0D12), .45f), tween(420), label = "glow")
    val edge by animateColorAsState(lerp(face.shade, Color(0xFF0C0D12), .72f), tween(420), label = "edge")
    val usual = if (drawing != null && sketch == null) FaceMood.THINK else if (pet?.mood == "sad") FaceMood.OOPS else FaceMood.CALM
    val shown = if (chews || wants) FaceMood.TALK else mood ?: usual
    Box(Modifier.fillMaxSize().drawWithContent { drawRect(Brush.radialGradient(0f to glow, .55f to edge, 1f to Night, center = Offset(size.width / 2, size.height * .4f), radius = size.maxDimension * .72f)); drawContent() }) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
          // On a tablet or a phone on its side the pet stands at the left, and everything about it at the right.
          val wide = maxWidth >= 640.dp && maxWidth > maxHeight
          val room = maxHeight; val half = minOf(maxWidth * .5f, 460.dp)
          val stage: @Composable (Modifier) -> Unit = { place ->
            BoxWithConstraints(place.pointerInput(Unit) {
                detectDragGestures(onDragEnd = ::back, onDragCancel = ::back) { change, by -> change.consume(); scope.launch { turnX.snapTo((turnX.value + by.x / density * .42f).coerceIn(-48f, 48f)) }; scope.launch { turnY.snapTo((turnY.value - by.y / density * .2f).coerceIn(-18f, 18f)) } }
            }.pointerInput(Unit) { detectTapGestures { stroke() } }, Alignment.Center) {
                val side = minOf(maxWidth * .62f, maxHeight * .62f, 360.dp)
                val lift = { poseOf(shown, clock.value).up.coerceAtLeast(0f) }
                Box(Modifier.requiredSize(side * 1.9f, side * 1.75f).graphicsLayer { translationY = size.height * .06f }, Alignment.TopCenter) {
                    FaceFloor(face, Modifier.padding(top = side * .5f).fillMaxWidth().height(side * 1.02f), lift)
                    Box(Modifier.padding(top = side * .72f).size(side).graphicsLayer { alpha = .26f; compositingStrategy = CompositingStrategy.Offscreen; translationY = lift() * size.height }.drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to Color.Black, .55f to Color.Transparent), blendMode = BlendMode.DstIn) }) {
                        FaceFigure(face, shown, clock, { turnX.value }, { -turnY.value }, Modifier.fillMaxSize().graphicsLayer { scaleY = -1f })
                    }
                    Box(Modifier.size(side).onGloballyPositioned { body = it.boundsInRoot() }.graphicsLayer {
                        transformOrigin = TransformOrigin(.5f, .86f)
                        // It chews with the whole body and stretches towards what is carried to it.
                        val beat = if (chews) sin(clock.value * 22f) else 0f
                        scaleX = 1f + .025f * beat; scaleY = 1f - .03f * beat + if (wants) .03f else 0f
                    }.semantics { contentDescription = pet?.name.orEmpty().ifEmpty { tr("Вион", "Vion", "Вион") } }) {
                        FaceFigure(face, shown, clock, { turnX.value }, { turnY.value }, Modifier.fillMaxSize())
                        if (shown == FaceMood.JOY) Sparks(face, clock)
                    }
                }
                key(plus.second) { if (plus.first > 0) Gained(plus.first, Modifier.align(Alignment.TopCenter)) }
            }
          }
          Row(Modifier.fillMaxSize()) {
           if (wide && pet != null) stage(Modifier.weight(1f).fillMaxHeight())
           Column(if (wide && pet != null) Modifier.width(half).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            PetHead(pet, { way = true }, onClose)
            if (pet == null) { Box(Modifier.weight(1f), Alignment.Center) { if (store.problem == null) Spinner(30.dp, Color.White) else Column(Modifier.padding(32.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                Text(if (store.missing) tr("Вион появится, когда сервер обновится", "The vion comes when the server is updated", "Сервер жаңарғанда вион пайда болады") else store.problem.orEmpty(), color = Color.White, textAlign = TextAlign.Center)
                WhiteButton(null, tr("Повторить", "Try again", "Қайталау"), Modifier, true) { store.refresh() }
            } }; return@Column }
            if (wide) Spacer(Modifier.weight(1f)) else stage(Modifier.weight(1f).fillMaxWidth())
            // The editor never takes the pet away from the screen: on a low one it scrolls by itself.
            if (looks) { Box(Modifier.heightIn(max = if (wide) room * .74f else room * .6f).verticalScroll(rememberScrollState())) { LookPanel(store, kind, onWear) { store.panel = false } }; return@Column }
            Row(Modifier.fillMaxWidth().onGloballyPositioned { tray = it.boundsInRoot() }.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
                pet.treat?.let { id -> Tile(id, tr("Подарок", "Gift", "Сыйлық"), 0, false, true, tr("Бесплатное угощение на сегодня: ", "The free treat of today: ", "Бүгінгі тегін тағам: ") + foodTitle(id), Modifier.clickable(role = Role.Button) { store.change("action" to "treat") }) }
                for (food in pet.tray) key(food.id) {
                    var box by remember { mutableStateOf(Rect.Zero) }
                    val ready by rememberUpdatedState(food.count > 0 && !store.busy && meal == null && !pet.full)
                    Tile(food.id, if (food.count > 0) "+${food.joy}" else coins(food.price ?: 0), food.count, pet.favorite == food.id, false, foodTitle(food.id) + if (food.count > 0) ", ${food.count}" else tr(", купить", ", buy", ", сатып алу"),
                        Modifier.onGloballyPositioned { box = it.boundsInRoot() }.pointerInput(food.id) {
                            detectVerticalDragGestures({ at -> if (ready) { held = food.id to box.topLeft + at; wants = true } }, {
                                val now = held; held = null; back()
                                if (now != null && !tray.contains(now.second) && now.second.y < tray.bottom) feed(now.first, now.second) else wants = false
                            }, { held = null; wants = false; back() }) { change, _ ->
                                if (held != null) { change.consume(); val at = box.topLeft + change.position; held = food.id to at; val to = mouth()
                                    scope.launch { turnX.snapTo(((at.x - to.x) / density * .16f).coerceIn(-34f, 34f)) }; scope.launch { turnY.snapTo((-(at.y - to.y) / density * .06f).coerceIn(-14f, 14f)) } }
                            }
                        }.clickable(role = Role.Button) { feed(food.id, Offset(box.center.x, box.top + box.height * .4f)) })
                }
            }
            Row(Modifier.widthIn(max = 540.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
                WhiteButton(Lucide.Bag, tr("Еда", "Food", "Тағам"), Modifier.weight(1f), true, onShop)
                WhiteButton(Lucide.Wand, tr("Внешность", "Look", "Келбеті"), Modifier.weight(1f), false) { store.panel = true }
            }
           }
          }
        }
        // Over everything: what flies, what is in the hand, and the crumbs.
        meal?.let { Flight(it, face, clock, ::mouth) }
        held?.let { (id, at) -> FoodPicture(id, 96.dp, Modifier.graphicsLayer { translationX = at.x - size.width / 2; translationY = at.y - size.height * .7f; rotationZ = 4f * sin(clock.value * 5f) }) }
        AnimatedVisibility(gift != null, enter = fadeIn() + scaleIn(spring(.6f, 300f), .86f), exit = fadeOut()) { gift?.let { GiftCard(it, face) { gift = null } } }
    }
    if (pet != null && way) WaySheet(store, pet) { way = false }
    pet?.foods?.firstOrNull { it.id == pick && it.price != null }?.let { food -> FoodSheet(money, food, pet.favorite == food.id, pet.balance, { pick = null; onTopUp() }, { store.refresh() }) { pick = null } }
}

@Composable
private fun PetHead(pet: Pet?, onWay: () -> Unit, onClose: () -> Unit) = Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 8.dp), Arrangement.spacedBy(10.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        Text(pet?.name?.ifEmpty { null } ?: tr("Вион", "Vion", "Вион"), Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(pet != null, role = Role.Button, onClick = onWay).semantics { heading() }, color = Color.White, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (pet != null) Row(Modifier.heightIn(min = 46.dp).clip(CircleShape).background(Color.White.copy(alpha = .13f)).clickable(role = Role.Button, onClick = onWay).padding(horizontal = 15.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Glyph(Icons.Spark, 16.dp, Color.White); Text(tr("День ", "Day ", "Күн ") + pet.day + tr(" из ", " of ", " / ") + pet.days, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        Box(Modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = .13f)).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = tr("Закрыть", "Close", "Жабу") }, Alignment.Center) { Glyph(Icons.Close, 20.dp, Color.White) }
    }
    if (pet == null) return@Column
    val joy by animateFloatAsState(pet.joy / 100f, spring(.7f, 220f), label = "joy")
    Column(Modifier.padding(end = 6.dp).semantics(true) { }, Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Glyph(Lucide.HeartFull, 16.dp, Color.White); Text(tr("Радость", "Joy", "Қуаныш"), Modifier.weight(1f), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Text("${Math.round(pet.joy)}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        Canvas(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape)) {
            drawRect(Color.White.copy(alpha = .14f))
            drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFFFF9F7A), Color(0xFFFFD36B), Color(0xFFA8EC9A)), endX = size.width), size = Size(size.width * joy.coerceIn(0f, 1f), size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
            // The notch says where a good day begins.
            drawRect(Night.copy(alpha = .66f), Offset(size.width * pet.good / 100f - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        }
        Text(petHint(pet), color = Color.White.copy(alpha = .82f), fontSize = 14.sp, lineHeight = 19.sp)
    }
}
internal fun petHint(pet: Pet): String {
    val left = kotlin.math.ceil(pet.good - pet.joy).toInt()
    return when {
        pet.cared -> tr("День ${pet.day} засчитан. До завтра!", "Day ${pet.day} is counted. See you tomorrow!", "${pet.day}-күн есептелді. Ертеңге дейін!")
        // It does not eat while it is full, so the advice is to come later, and when.
        left <= 0 && pet.full -> { val hours = kotlin.math.ceil((pet.joy - 97f) / 1.5f).toInt().coerceAtLeast(1); tr("Он сыт. Угостите через $hours ч, и день засчитан", "It is full. Feed it in $hours h and the day counts", "Ол тоқ. $hours сағаттан кейін тамақ беріңіз, күн есептеледі") }
        left <= 0 -> tr("Угостите его чем-нибудь, и день засчитан", "Give it something to eat and the day counts", "Бірдеңе жегізіңіз, күн есептеледі")
        else -> tr("До хорошего дня ещё $left радости", "$left more joy makes a good day", "Жақсы күнге дейін тағы $left қуаныш")
    }
}
@Composable
internal fun WhiteButton(icon: ImageVector?, text: String, modifier: Modifier, main: Boolean, onClick: () -> Unit) {
    val ink = if (main) Color(0xFF14151A) else Color.White
    Row(modifier.heightIn(min = 54.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = if (main) 1f else .13f)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp), Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { if (icon != null) Glyph(icon, 19.dp, ink); Text(text, color = ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
@Composable
private fun Tile(id: String, note: String, count: Int, loved: Boolean, free: Boolean, said: String, modifier: Modifier) = Box(Modifier.width(86.dp).clip(RoundedCornerShape(23.dp)).background(Color.White.copy(alpha = if (free) 1f else .12f)).then(modifier).semantics(true) { contentDescription = said }) {
    val ink = if (free) Color(0xFF14151A) else Color.White
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 9.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
        FoodPicture(id, 60.dp, Modifier.graphicsLayer { alpha = if (free || count > 0) 1f else .45f })
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { if (!free && count == 0) Glyph(Icons.Plus, 12.dp, ink); CoinText(note, color = ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
    if (count > 0) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).heightIn(min = 23.dp).widthIn(min = 23.dp).clip(CircleShape).background(Color.White).padding(horizontal = 6.dp), Alignment.Center) { Text("$count", color = Color(0xFF14151A), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold) }
    if (loved) Glyph(Lucide.HeartFull, 14.dp, Color(0xFFFF8FA3), Modifier.align(Alignment.TopStart).padding(9.dp))
}
/** The piece goes along a curve, turns a little and is bitten away from its corner; crumbs fly with every bite. */
@Composable
private fun Flight(meal: Meal, face: Skin, clock: State<Float>, mouth: () -> Offset) {
    FoodPicture(meal.id, 96.dp, Modifier.graphicsLayer {
        val t = meal.way.value; val to = mouth(); val top = minOf(meal.from.y, to.y) - 110.dp.toPx()
        val mid = Offset((meal.from.x + to.x) / 2, top)
        val a = 1 - t
        val at = meal.from * (a * a) + mid * (2 * a * t) + to * (t * t)
        val part = 1f - meal.eaten.value / 3f
        translationX = at.x - size.width / 2; translationY = at.y - size.height / 2
        val grow = (.7f + .45f * sin(PI.toFloat() * t) + .15f * t) * (.35f + .65f * part)
        scaleX = grow; scaleY = grow; alpha = if (part <= .02f) 0f else 1f; rotationZ = -16f * sin(PI.toFloat() * t) + 6f * t
        clip = true; shape = Bitten(meal.eaten.value)
    })
    Canvas(Modifier.fillMaxSize()) {
        val eaten = meal.eaten.value
        if (eaten <= 0f) return@Canvas
        val to = mouth(); val part = eaten % 1f
        if (part == 0f && eaten < 3f) return@Canvas
        for (at in 0 until 9) {
            val angle = PI * (.05 + .9 * at / 8.0); val far = (14f + 34f * part + at % 3 * 6f).dp.toPx()
            val x = to.x + (cos(angle) * far).toFloat(); val y = to.y + (sin(angle) * far * .6f).toFloat() + 26.dp.toPx() * part * part
            val piece = (3 + at % 3).dp.toPx()
            rotate(part * 240f + at * 50f, Offset(x, y)) { drawRoundRect(if (at % 2 == 0) Color(0xFFFFD9A0) else face.light, Offset(x - piece / 2, y - piece / 2), Size(piece, piece), androidx.compose.ui.geometry.CornerRadius(piece * .3f), alpha = (1f - part).coerceIn(0f, 1f)) }
        }
    }
}
/** The piece without what is already bitten off: round bites from the upper right side. */
private class Bitten(private val bites: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val whole = androidx.compose.ui.graphics.Path().apply { addRect(Rect(Offset.Zero, size)) }
        if (bites <= 0f) return androidx.compose.ui.graphics.Outline.Generic(whole)
        val gone = androidx.compose.ui.graphics.Path()
        for ((at, spot) in listOf(Offset(.92f, .2f), Offset(.68f, .1f), Offset(.86f, .56f)).withIndex()) { val r = size.width * .3f * (bites - at).coerceIn(0f, 1f); if (r > 0f) gone.addOval(Rect(Offset(size.width * spot.x, size.height * spot.y), r)) }
        return androidx.compose.ui.graphics.Outline.Generic(androidx.compose.ui.graphics.Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, whole, gone))
    }
}
@Composable
private fun Gained(sum: Int, modifier: Modifier) {
    val go = remember { Animatable(0f) }
    LaunchedEffect(Unit) { go.animateTo(1f, tween(1_500)) }
    Text("+$sum", modifier.graphicsLayer { val t = go.value; alpha = if (t < .15f) t / .15f else if (t > .6f) ((1f - t) / .4f).coerceIn(0f, 1f) else 1f; translationY = (30f - 60f * t).dp.toPx(); val s = if (t < .2f) .6f + 2f * t else 1f; scaleX = s; scaleY = s }, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
}
internal fun daysOfCare(days: Int) = "$days " + tr(ofMany(days, "день", "дня", "дней") + " заботы", if (days == 1) "day of care" else "days of care", "күн қамқорлық")
@Composable
private fun GiftCard(gift: PetGift, face: Skin, onClose: () -> Unit) = Box(Modifier.fillMaxSize().background(Night.copy(alpha = .74f)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { }.padding(24.dp), Alignment.Center) {
    Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(Color.White).padding(24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        AiFace(face, FaceMood.JOY, 104.dp, alive = true)
        Text(daysOfCare(gift.day), color = Color(0xFF14151A), fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text((if (gift.premium > 0) tr("Premium на ${gift.premium} дней уже включён.", "Premium for ${gift.premium} days is on.", "Premium ${gift.premium} күнге қосылды.") else tr("В кошелёк пришло ", "In the wallet: ", "Әмиянға түсті: ") + vubles(gift.vubli) + ".")
            + if (gift.badge != null) tr(" Бейдж появился в вашем профиле.", " The badge is in your profile.", " Белгі профиліңізде пайда болды.") else "", color = Color(0xFF3A3B44), fontSize = 16.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF14151A)).clickable(role = Role.Button, onClick = onClose), Alignment.Center) { Text(tr("Отлично", "Great", "Керемет"), color = Color.White, fontWeight = FontWeight.SemiBold) }
    }
}

/** The way of thirty days: what is given and when, the name and the evening reminder. */
@Composable
internal fun WaySheet(store: PetStore, pet: Pet, onClose: () -> Unit) = Sheet(tr("Дни заботы", "Days of care", "Қамқорлық күндері"), onClose) {
    val p = LocalPalette.current
    var name by remember(pet.name) { mutableStateOf(pet.name) }
    Text(tr("Покормите виона и доведите радость до ${pet.good}: день засчитан. Пропуски прощаются, пока есть дни отдыха. Сейчас их ${pet.rests}.", "Feed the vion and bring its joy to ${pet.good}: the day counts. Missed days are forgiven while there are days of rest. Now there are ${pet.rests}.", "Вионды тамақтандырып, қуанышын ${pet.good}-ге жеткізіңіз: күн есептеледі. Демалыс күндері болса, өткізіп алу кешіріледі. Қазір ${pet.rests}."), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
    Bar(pet.day.toFloat() / pet.days.coerceAtLeast(1), p.accent, Modifier.padding(vertical = 14.dp))
    for (mark in pet.marks) Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).semantics(true) { }, Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(if (mark.done) p.accent else p.soft), Alignment.Center) { if (mark.done) Glyph(Icons.Check, 19.dp, p.accentFg) else Text("${mark.day}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        Column(Modifier.weight(1f)) {
            Text(if (mark.premium > 0) tr("Premium на ${mark.premium} дней", "Premium for ${mark.premium} days", "Premium ${mark.premium} күнге") else vubles(mark.vubli), fontWeight = FontWeight.Medium)
            if (mark.badge != null) Text(tr("и бейдж «", "and the badge “", "және белгі «") + careTitle(mark.day) + tr("»", "”", "»"), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        }
        Text(tr("день ", "day ", "күн ") + mark.day, color = p.muted, fontSize = 14.sp)
    }
    Text(if (pet.verified) tr("Premium за заботу даётся раз в три месяца, в остальные круги вместо него 300 вублей.", "Premium for care comes once in three months; the other rounds give 300 vubles instead.", "Қамқорлық үшін Premium үш айда бір рет беріледі, басқа айналымдарда оның орнына 300 вубль.")
        else tr("Чтобы получить Premium, а не 300 вублей, подтвердите почту: Профиль, Данные и безопасность.", "Confirm your email in the profile to get Premium instead of 300 vubles.", "300 вубльдің орнына Premium алу үшін профильде поштаны растаңыз."), Modifier.padding(vertical = 8.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    Line(tr("Имя виона", "Name of the vion", "Вионның аты"), name, tr("Вион", "Vion", "Вион")) { name = it.take(16) }
    if (name.trim() != pet.name) MainButton(tr("Сохранить имя", "Save the name", "Атты сақтау"), Modifier.padding(top = 8.dp).fillMaxWidth(), !store.busy) { store.change("action" to "name", "name" to name.trim()) }
    Tick(tr("Напоминать вечером, если серия под угрозой", "Remind me in the evening if the streak is at risk", "Серия үзілуі мүмкін болса, кешке еске салу"), pet.remind) { store.change("action" to "remind", "on" to it) }
}

/** One kind of food: how many, what it costs, and the purchase itself. */
@Composable
internal fun FoodSheet(money: MoneyStore, food: Food, loved: Boolean, balance: Long, onTopUp: () -> Unit, onBought: (Int) -> Unit, onClose: () -> Unit) = Sheet(null, onClose) {
    val p = LocalPalette.current
    var count by remember(food.id) { mutableIntStateOf(10) }
    val total = foodCost(food.price ?: 0, count); val short = total > balance
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        FoodPicture(food.id, 96.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(foodTitle(food.id), Modifier.semantics { heading() }, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
            Text(tr("Радость +${food.joy} за штуку", "+${food.joy} joy each", "Бір данасы +${food.joy} қуаныш") + if (loved) tr(", любимое угощение", ", the favourite treat", ", сүйікті тағамы") else "", color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
            Text(tr("В запасе: ", "In stock: ", "Қорда: ") + food.count, color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        StepButton("−", tr("Меньше", "Less", "Азырақ"), count > 1) { count-- }
        Slider(count.toFloat(), { count = Math.round(it).coerceIn(1, FOOD_AT_ONCE) }, Modifier.weight(1f).semantics { contentDescription = tr("Сколько штук", "How many", "Неше дана") }, valueRange = 1f..FOOD_AT_ONCE.toFloat(), colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.soft))
        StepButton("+", tr("Больше", "More", "Көбірек"), count < FOOD_AT_ONCE) { count++ }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { for (some in listOf(1, 10, 50, 100)) {
        val on = count == some
        Column(Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).background(if (on) p.accent else p.soft).clickable(role = Role.RadioButton) { count = some }.semantics { selected = on }, Arrangement.Center, Alignment.CenterHorizontally) {
            Text("$some", color = if (on) p.accentFg else p.fg, fontWeight = FontWeight.SemiBold); if (foodDiscount(some) > 0) Text("−${foodDiscount(some)}%", color = if (on) p.accentFg.copy(alpha = .8f) else p.muted, fontSize = 13.sp, lineHeight = 16.sp)
        }
    } }
    Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) { Text("$count " + tr("шт.", "pcs", "дана"), color = p.muted, fontSize = 14.sp); CoinText(coins(total), fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold) }
        CoinText(tr("В кошельке ", "In the wallet ", "Әмиянда ") + coins(balance), color = if (short) p.danger else p.muted, fontSize = 14.sp)
    }
    MainButton(if (short) tr("Пополнить кошелёк", "Top up the wallet", "Әмиянды толтыру") else if (money.busy) tr("Покупаю…", "Buying…", "Сатып алынуда…") else tr("Купить", "Buy", "Сатып алу"), Modifier.padding(top = 14.dp).fillMaxWidth(), !money.busy) { if (short) onTopUp() else money.buyFood(food.id, count) { onBought(count); onClose() } }
}
@Composable
private fun StepButton(sign: String, said: String, on: Boolean, onClick: () -> Unit) { val p = LocalPalette.current; Box(Modifier.size(48.dp).clip(CircleShape).background(p.soft).clickable(on, role = Role.Button, onClick = onClick).semantics { contentDescription = said }, Alignment.Center) { Text(sign, color = if (on) p.fg else p.faint, fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium) } }

/** The pet in one row: how it feels and how far the way of care has gone. */
@Composable
internal fun PetCard(store: PetStore, kind: AiFaceKind, onClick: () -> Unit) {
    val pet = store.now ?: return
    val face = remember(kind, pet.look) { Skin(kind, pet.look) }
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().plate(p, face.light, 26.dp).clickable(role = Role.Button, onClick = onClick).padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        AiFace(face, if (pet.mood == "sad") FaceMood.OOPS else if (pet.mood == "calm") FaceMood.CALM else FaceMood.JOY, 60.dp, alive = false)
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(pet.name.ifEmpty { tr("Мой вион", "My vion", "Менің вионым") }, Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(tr("День ", "Day ", "Күн ") + pet.day, color = p.muted, fontSize = 14.sp) }
            Bar(pet.joy / 100f, p.accent)
            Text(petHint(pet), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2)
        }
        Glyph(Lucide.Next, 17.dp, p.faint)
    }
}
