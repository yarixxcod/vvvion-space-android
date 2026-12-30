package space.vvvion.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val FaceMood.title get() = when (this) {
    FaceMood.CALM -> tr("Спокойствие", "Calm", "Сабыр"); FaceMood.THINK -> tr("Думает", "Thinking", "Ойланады"); FaceMood.TALK -> tr("Говорит", "Speaking", "Сөйлейді")
    FaceMood.JOY -> tr("Радуется", "Happy", "Қуанады"); FaceMood.OOPS -> tr("Огорчён", "Upset", "Мұңды")
}

/** The figure itself: it has a side, turns after the finger and stands on its shadow. [turnX] and [turnY] are degrees. */
@Composable
internal fun FaceFigure(kind: AiFaceKind, mood: FaceMood, clock: State<Float>, turnX: () -> Float, turnY: () -> Float, modifier: Modifier = Modifier) = FaceFigure(Skin(kind), mood, clock, turnX, turnY, modifier)
@Composable
internal fun FaceFigure(skin: Skin, mood: FaceMood, clock: State<Float>, turnX: () -> Float, turnY: () -> Float, modifier: Modifier = Modifier) = Canvas(modifier.graphicsLayer {
    val pose = poseOf(mood, clock.value)
    transformOrigin = TransformOrigin(.5f, .86f); cameraDistance = 14f
    rotationY = turnX(); rotationX = turnY(); rotationZ = pose.lean
    translationY = -pose.up * size.height; scaleX = pose.wide; scaleY = pose.tall
}) {
    val x = turnX(); val y = turnY(); val kind = skin.kind; val look = skin.look
    if (look != null) field { lookFigure(skin, look, mood, clock.value, x, y) } else field {
        // The side of the body: the same shape again and again, a little further back each time.
        val back = lerp(kind.shade, Color.Black, .35f)
        for (step in 12 downTo 1) translate(-x * step * .034f, y * step * .034f + step * .12f) { shell(kind, lerp(back, kind.shade, 1f - step / 12f)) }
        shell(kind)
        // The face goes further than the body, as on a ball.
        translate(x * .2f, -y * .2f) { looks(kind, mood, clock.value) }
        val light = Offset(44f + x * .7f, 38f - y * .7f)
        if (kind != AiFaceKind.Visor && kind != AiFaceKind.Pixel) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .3f), Color.Transparent), light, 20f), 20f, light)
    }
}

/** The floor the figure stands on: a round light that goes away into the dark, and its shadow. [lift] is how high the figure is. */
@Composable
internal fun FaceFloor(kind: AiFaceKind, modifier: Modifier, lift: () -> Float) = FaceFloor(Skin(kind), modifier, lift)
@Composable
internal fun FaceFloor(kind: Skin, modifier: Modifier, lift: () -> Float) = Canvas(modifier) {
    val middle = Offset(size.width / 2, size.height * .36f)
    val wide = size.width * .92f
    fun ring(part: Float) = Size(wide * part, wide * part * .3f)
    fun corner(one: Size) = Offset(middle.x - one.width / 2, middle.y - one.height / 2)
    scale(1f, .3f, middle) { drawCircle(Brush.radialGradient(0f to kind.light.copy(alpha = .62f), .45f to kind.middle.copy(alpha = .3f), 1f to Color.Transparent, center = middle, radius = wide * .62f), wide * .62f, middle) }
    for (step in 1..5) { val one = ring(.34f + step * .2f); drawOval(Color.White.copy(alpha = .13f - step * .02f), corner(one), one, style = Stroke(1.2.dp.toPx())) }
    val up = lift()
    val dark = ring(.46f * (1f - up * 1.3f))
    scale(1f, .3f, middle) { drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = .62f * (1f - up * 2f)), .6f to Color.Black.copy(alpha = .34f * (1f - up * 2f)), 1f to Color.Transparent, center = middle, radius = dark.width / 2), dark.width / 2, middle) }
}

/** An assistant on the whole screen. Its finger turns it, a touch makes it glad, the words below show every emotion. */
@Composable
internal fun FaceStage(setup: SetupStore, /** False for a guest: only to look. */ choose: Boolean, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    /** A ready face, or one of the looks of the account. */
    val first = remember { setup.skin }
    var kind by remember { mutableStateOf(first) }
    var card by remember { mutableStateOf(setup.look.takeIf { first.look != null }) }
    LaunchedEffect(Unit) { if (choose) setup.loadLooks() }
    val title = if (kind.look != null) card?.title.orEmpty().ifEmpty { tr("Мой облик", "My look", "Менің келбетім") } else kind.kind.title
    var mood by remember { mutableStateOf(FaceMood.CALM) }
    val clock = rememberClock(true)
    val turnX = remember { Animatable(0f) }; val turnY = remember { Animatable(0f) }
    val rise = remember { Animatable(0f) }
    LaunchedEffect(kind) { rise.snapTo(0f); rise.animateTo(1f, spring(.55f, 260f)) }
    LaunchedEffect(kind) { turnX.snapTo(-32f); turnX.animateTo(0f, spring(.5f, 90f)) }
    fun back() { scope.launch { turnX.animateTo(0f, spring(.42f, 130f)) }; scope.launch { turnY.animateTo(0f, spring(.42f, 130f)) } }
    val window = (androidx.compose.ui.platform.LocalView.current.parent as? DialogWindowProvider)?.window
    LaunchedEffect(window) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false } }
    val glow by animateColorAsState(lerp(kind.middle, Color(0xFF0C0D12), .45f), tween(420), label = "glow")
    val edge by animateColorAsState(lerp(kind.shade, Color(0xFF0C0D12), .72f), tween(420), label = "edge")
    Column(Modifier.fillMaxSize().drawWithContent { drawRect(Brush.radialGradient(0f to glow, .55f to edge, 1f to Color(0xFF0B0C10), center = Offset(size.width / 2, size.height * .34f), radius = size.maxDimension * .72f)); drawContent() }.tapBuzz(context).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = .13f)).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = tr("Закрыть", "Close", "Жабу") }, Alignment.Center) { Glyph(Icons.Close, 20.dp, Color.White) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
            detectDragGestures(onDragEnd = ::back, onDragCancel = ::back) { change, by -> change.consume(); scope.launch { turnX.snapTo((turnX.value + by.x / density * .42f).coerceIn(-48f, 48f)) }; scope.launch { turnY.snapTo((turnY.value - by.y / density * .22f).coerceIn(-20f, 20f)) } }
        }.pointerInput(Unit) { detectTapGestures { Buzz.tap(context); scope.launch { mood = FaceMood.JOY; delay(2_300); if (mood == FaceMood.JOY) mood = FaceMood.CALM } } }, Alignment.Center) {
            val side = minOf(maxWidth * .74f, maxHeight * .66f, 420.dp)
            val lift = { poseOf(mood, clock.value).up.coerceAtLeast(0f) }
            Box(Modifier.requiredSize(side * 1.9f, side * 1.75f).graphicsLayer { translationY = -size.height * .02f }, Alignment.TopCenter) {
                FaceFloor(kind, Modifier.padding(top = side * .5f).fillMaxWidth().height(side * 1.02f), lift)
                // The reflection: the same figure upside down, fading away from the feet.
                Box(Modifier.padding(top = side * .72f).size(side).graphicsLayer { alpha = .26f; compositingStrategy = CompositingStrategy.Offscreen; translationY = lift() * size.height }.drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to Color.Black, .42f to Color.Transparent), blendMode = BlendMode.DstIn) }) {
                    FaceFigure(kind, mood, clock, { turnX.value }, { -turnY.value }, Modifier.fillMaxSize().graphicsLayer { scaleY = -1f })
                }
                Box(Modifier.size(side).graphicsLayer { val part = rise.value; scaleX = .7f + .3f * part; scaleY = scaleX; alpha = part.coerceIn(0f, 1f); transformOrigin = TransformOrigin(.5f, .86f) }.semantics { contentDescription = title }) {
                    FaceFigure(kind, mood, clock, { turnX.value }, { turnY.value }, Modifier.fillMaxSize())
                    if (mood == FaceMood.JOY) Sparks(kind, clock)
                }
            }
        }
        Text(title, color = Color.White, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for (one in FaceMood.entries) {
            val on = mood == one
            Box(Modifier.heightIn(min = 46.dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 1f else .12f)).clickable(role = Role.Tab) { mood = one }.semantics { selected = on }.padding(horizontal = 17.dp), Alignment.Center) { Text(one.title, color = if (on) Color(0xFF14151A) else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
        } }
        if (choose) {
            Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for (one in setup.looks) key(one.id) {
                val on = kind.look != null && card?.id == one.id; val look = remember(one) { Skin(setup.face, one.code) }
                Box(Modifier.size(58.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = if (on) .26f else .09f)).clickable(role = Role.Tab) { mood = FaceMood.CALM; card = one; kind = look }.semantics { selected = on; contentDescription = one.title }, Alignment.Center) { AiFace(look, FaceMood.CALM, 44.dp) }
            }
            for (one in AiFaceKind.entries) {
                val on = kind.look == null && kind.kind == one
                Box(Modifier.size(58.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = if (on) .26f else .09f)).clickable(role = Role.Tab) { mood = FaceMood.CALM; kind = Skin(one) }.semantics { selected = on; contentDescription = one.title }, Alignment.Center) { AiFace(one, FaceMood.CALM, 44.dp) }
            } }
            val mine = if (kind.look != null) card?.id == setup.look?.id else setup.look == null && kind.kind == setup.face
            Box(Modifier.padding(16.dp).widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = if (mine) .14f else 1f)).clickable(!mine, role = Role.Button) { val picked = card; if (kind.look != null && picked != null) setup.wear(picked) else setup.wear(kind.kind); Buzz.done(context); onClose() }, Alignment.Center) { Text(if (mine) tr("Это лицо выбрано", "This face is chosen", "Бұл бет таңдалған") else tr("Выбрать", "Choose", "Таңдау"), color = if (mine) Color.White else Color(0xFF14151A), fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
        } else Spacer(Modifier.height(24.dp))
    }
}
/** Small pieces that fly up and to the sides at every jump. */
@Composable
internal fun Sparks(kind: AiFaceKind, clock: State<Float>) = Sparks(Skin(kind), clock)
@Composable
internal fun Sparks(kind: Skin, clock: State<Float>) = Canvas(Modifier.fillMaxSize()) {
    val inks = listOf(Color.White, kind.light, Color(0xFFFFE08A))
    for (at in 0 until 16) {
        val part = ((clock.value / 1.05f + at * .083f) % 1f)
        val angle = PI * (1.06 + .88 * ((at * 7) % 16) / 15.0)
        val far = size.width * (.3f + .34f * part)
        val x = size.width / 2 + (cos(angle) * far).toFloat(); val y = size.height * .5f + (sin(angle) * far).toFloat() + size.height * .22f * part * part
        val piece = (3.2f + at % 3).dp.toPx() * (1f - part * .5f)
        rotate(part * 300f + at * 40f, Offset(x, y)) { drawRoundRect(inks[at % 3].copy(alpha = (1f - part) * .95f), Offset(x - piece / 2, y - piece / 2), Size(piece, piece), androidx.compose.ui.geometry.CornerRadius(piece * .28f)) }
    }
}
