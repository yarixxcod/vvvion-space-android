package space.vvvion.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs

/** [beat] changes with every move: the rounds themselves are plain objects. */
@Composable
internal fun GameBoard(run: Run, beat: Int, live: Boolean, play: (String) -> Boolean) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { key(run) { when (run) {
    is SnakeRun -> SnakeBoard(run, beat, live, play); is TilesRun -> TilesBoard(run, beat, live, play); is GardenRun -> GardenBoard(run, beat, live, play)
    is BlocksRun -> BlocksBoard(run, beat, live, play); is MineRun -> MineBoard(run, beat, live, play); is SlideRun -> SlideBoard(run, beat, live, play)
} } }

/** A finger that leads: every [step] of its way is a move, a touch without a way is a tap. One touch gives moves while [onMove] says that it may go on. */
private fun Modifier.leads(key: Any, step: Float, onTap: (Offset) -> Unit = {}, onMove: (String, Offset) -> Boolean): Modifier = pointerInput(key) { awaitEachGesture {
    val down = awaitFirstDown()
    var from = down.position; var moved = false; var goes = true
    down.consume()
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) { if (!moved) onTap(down.position); break }
        val way = change.position - from
        change.consume()
        if (maxOf(abs(way.x), abs(way.y)) >= step && goes) { goes = onMove(if (abs(way.x) > abs(way.y)) (if (way.x > 0) "r" else "l") else if (way.y > 0) "d" else "u", down.position); from = change.position; moved = true }
    }
} }
/** The game waits while the app is not in front. */
@Composable
private fun pause(live: Boolean): MutableState<Boolean> {
    val paused = remember { mutableStateOf(false) }
    val front = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(front, live) { if (!live) paused.value = false else if (!front) paused.value = true }
    return paused
}
@Composable
private fun PauseButton(paused: MutableState<Boolean>) = IconButton(if (paused.value) Icons.Play else Icons.Pause, if (paused.value) tr("Продолжить", "Resume", "Жалғастыру") else tr("Пауза", "Pause", "Кідірту"), quiet = !paused.value) { paused.value = !paused.value }
@Composable
private fun Keys(all: List<Triple<String, ImageVector, String>>, on: Boolean, act: (String) -> Unit) { val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for ((move, icon, name) in all) Box(Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(18.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(18.dp)).clickable(enabled = on, role = Role.Button) { act(move) }.semantics { contentDescription = name }, Alignment.Center) { Glyph(icon, 22.dp, if (on) p.fg else p.faint) } } }
@Composable
private fun arrows() = listOf(Triple("l", Icons.Back, tr("Влево", "Left", "Солға")), Triple("u", Icons.Up, tr("Вверх", "Up", "Жоғары")), Triple("d", Icons.Down, tr("Вниз", "Down", "Төмен")), Triple("r", Icons.Send, tr("Вправо", "Right", "Оңға")))
@Composable
private fun Modifier.field(): Modifier { val p = LocalPalette.current; return clip(RoundedCornerShape(26.dp)).background(p.elev).border(1.dp, p.hair, RoundedCornerShape(26.dp)) }

@Composable
private fun SnakeBoard(run: SnakeRun, beat: Int, live: Boolean, play: (String) -> Boolean) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val paused = pause(live)
    val running = live && !paused.value
    val turns = remember { ArrayDeque<String>() }
    LaunchedEffect(running) { turns.clear(); while (running) { delay(maxOf(90L, 165L - run.apples * 3)); val before = run.apples; if (!play(turns.removeFirstOrNull() ?: run.way.mark)) break; if (run.apples != before) Buzz.tick(context) } }
    // Two quick turns in one step are both kept, so a sharp corner does not eat a swipe.
    fun aim(move: String) { if (turns.size < 2 && turns.lastOrNull() != move) turns.addLast(move) }
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.toPx() }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).field().padding(10.dp).leads(running, step) { move, _ -> if (running) aim(move); true }.semantics { contentDescription = tr("Змейка, яблок: ", "Snake, apples: ", "Жылан, алма: ") + run.apples }) {
        beat.let { }
        val c = size.width / SnakeRun.SIDE
        for (y in 0 until SnakeRun.SIDE) for (x in 0 until SnakeRun.SIDE) if ((x + y) % 2 == 0) drawRoundRect(p.soft, Offset(x * c, y * c), Size(c, c), CornerRadius(c * .18f))
        val (ax, ay) = run.apple
        drawCircle(p.danger, c * .36f, Offset((ax + .5f) * c, (ay + .55f) * c))
        drawLine(p.ok, Offset((ax + .5f) * c, (ay + .25f) * c), Offset((ax + .74f) * c, (ay + .06f) * c), c * .11f, StrokeCap.Round)
        val path = Path().apply { run.body.forEachIndexed { at, (x, y) -> val to = Offset((x + .5f) * c, (y + .5f) * c); if (at == 0) moveTo(to.x, to.y) else lineTo(to.x, to.y) } }
        drawPath(path, if (run.dead) p.faint else p.accent, style = Stroke(c * .74f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val (hx, hy) = run.body[0]
        for (side in listOf(-1, 1)) drawCircle(p.accentFg, c * .09f, Offset((hx + .5f + run.way.dx * .14f + run.way.dy * .17f * side) * c, (hy + .5f + run.way.dy * .14f + run.way.dx * .17f * side) * c))
    }
    Keys(arrows(), running, ::aim)
    if (live) PauseButton(paused)
}

private val TILE = listOf(0L to 0L, 0xFFECE7F4 to 0xFF46385F, 0xFFD8E6F7 to 0xFF24425F, 0xFF8FC1EE to 0xFF10314E, 0xFF4F8FD6 to 0xFFFFFFFF, 0xFF2FA79A to 0xFF04231F, 0xFF5FB558 to 0xFF0D2B0B, 0xFFC9C13C to 0xFF332F03, 0xFFEEA63A to 0xFF3B2400, 0xFFE8743B to 0xFF2D1000, 0xFFD8486A to 0xFFFFFFFF, 0xFF8B5CF6 to 0xFFFFFFFF)
@Composable
private fun TilesBoard(run: TilesRun, beat: Int, live: Boolean, play: (String) -> Boolean) {
    val p = LocalPalette.current
    val context = LocalContext.current
    fun act(move: String) { if (live && play(move)) Buzz.tick(context) }
    val board = remember(beat) { run.board }
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
    Column(Modifier.fillMaxWidth().field().padding(10.dp).leads(live, step) { move, _ -> act(move); false }, Arrangement.spacedBy(8.dp)) { for (y in 0..3) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (x in 0..3) {
        val value = board[y * 4 + x]
        val pop = remember { Animatable(1f) }
        var before by remember { mutableIntStateOf(value) }
        LaunchedEffect(value) { if (value > before) { pop.snapTo(if (before == 0) .6f else 1.14f); pop.animateTo(1f, Motion.lively()) }; before = value }
        val (paper, ink) = TILE[if (value == 0) 0 else minOf(11, Integer.numberOfTrailingZeros(value))]
        Box(Modifier.weight(1f).aspectRatio(1f).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(RoundedCornerShape(18.dp)).background(if (value == 0) p.soft else Color(paper)), Alignment.Center) { if (value > 0) Text("$value", color = Color(ink), fontSize = if (value >= 1024) 21.sp else 28.sp, fontWeight = FontWeight.Bold) }
    } } }
    Keys(arrows(), live, ::act)
}

private val PLANT = listOf(Lucide.Sun to 0xFFE0A030L, Lucide.Leaf to 0xFF3FA873L, Lucide.Flower to 0xFFDB5F91L, Lucide.Moon to 0xFF4C86D9L, Icons.Spark to 0xFF8D67DBL)
@Composable
private fun GardenBoard(run: GardenRun, beat: Int, live: Boolean, play: (String) -> Boolean) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var picked by remember { mutableStateOf<Int?>(null) }
    var miss by remember { mutableStateOf(false) }
    val side = GardenRun.SIDE
    val board = remember(beat) { run.board }
    fun swap(a: Int, b: Int) { picked = null; miss = !play(pair(a) + pair(b)); if (miss) Buzz.fail(context) else Buzz.tap(context) }
    fun select(at: Int) { val from = picked; miss = false; if (from == null || from == at) picked = if (from == at) null else at else if (abs(from % side - at % side) + abs(from / side - at / side) == 1) swap(from, at) else picked = at }
    var wide by remember { mutableIntStateOf(1) }
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 18.dp.toPx() }
    fun cell(at: Offset) = (at.y * side / wide).toInt().coerceIn(0, side - 1) * side + (at.x * side / wide).toInt().coerceIn(0, side - 1)
    Box(Modifier.fillMaxWidth().field().padding(10.dp)) { Column(Modifier.fillMaxWidth().leads(live, step, { if (live) select(cell(it)) }) { move, from -> if (live) { val at = cell(from); val way = Heading.of(move)!!; val x = at % side + way.dx; val y = at / side + way.dy; if (x in 0 until side && y in 0 until side) swap(at, y * side + x) }; false }.onSizeChanged { wide = maxOf(1, it.width) }, Arrangement.spacedBy(6.dp)) {
        for (y in 0 until side) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (x in 0 until side) { val at = y * side + x; val (icon, color) = PLANT[board[at]]; val ink by animateColorAsState(Color(color), label = "plant")
            Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = if (p.light) .2f else .26f)).then(if (picked == at) Modifier.border(2.5.dp, p.accent, RoundedCornerShape(14.dp)) else Modifier).semantics { contentDescription = "${y + 1}:${x + 1}" }, Alignment.Center) { Glyph(icon, 25.dp, if (p.light) androidx.compose.ui.graphics.lerp(ink, Color.Black, .3f) else androidx.compose.ui.graphics.lerp(ink, Color.White, .3f)) } } }
    } }
    Text(if (miss) tr("Этот обмен не собирает ряд", "That swap makes no line", "Бұл ауыстыру қатар жинамайды") else tr("Ходов осталось: ", "Moves left: ", "Қалған жүріс: ") + remember(beat) { run.turns }, color = p.muted, fontSize = 14.sp)
}

private val BLOCK = listOf(0L, 0xFF22D3EE, 0xFFFBBF24, 0xFF8B5CF6, 0xFFF97316, 0xFF3B82F6, 0xFF10B981, 0xFFF43F5E)
@Composable
private fun BlocksBoard(run: BlocksRun, beat: Int, live: Boolean, play: (String) -> Boolean) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val paused = pause(live)
    val running = live && !paused.value
    fun act(move: String) { if (running && play(move) && move == "p") Buzz.tap(context) }
    LaunchedEffect(running) { while (running) { delay(maxOf(190L, 660L - run.lines / 4 * 45)); if (!play("d")) break } }
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 26.dp.toPx() }
    val view = remember(beat) { run.view }; val ghost = remember(beat) { run.ghost }; val next = remember(beat) { run.next }; val lines = remember(beat) { run.lines }
    // A drop ends the touch, so the next piece is not dropped by the same finger.
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
        Canvas(Modifier.widthIn(max = 236.dp).weight(1f, false).aspectRatio(BlocksRun.COLS / BlocksRun.ROWS.toFloat()).field().padding(8.dp).leads(running, step, { act("t") }) { move, _ -> act(if (move == "d") "p" else if (move == "u") "t" else move); move != "d" }.semantics { contentDescription = tr("Поле блоков", "Blocks board", "Блоктар алаңы") }) {
            val c = size.width / BlocksRun.COLS; val gap = c * .05f
            view.forEachIndexed { y, line -> line.forEachIndexed { x, color -> val at = Offset(x * c + gap, y * c + gap); val box = Size(c - gap * 2, c - gap * 2); val round = CornerRadius(c * .2f)
                if (color != 0) drawRoundRect(Color(BLOCK[color]), at, box, round) else if (y * BlocksRun.COLS + x in ghost) drawRoundRect(p.accent.copy(alpha = .6f), at, box, round, style = Stroke(c * .07f)) else drawRoundRect(p.soft, at, box, round) } }
        }
        Column(Modifier.width(70.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            Text(tr("Дальше", "Next", "Келесі"), color = p.muted, fontSize = 13.sp)
            Column(Modifier.size(70.dp).field(), Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { if (next == null) Text("?", color = p.muted) else for (line in next.second) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { for (on in line) Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(if (on != 0) Color(BLOCK[next.first + 1]) else Color.Transparent)) } }
            Text(tr("Линии", "Lines", "Қатар"), Modifier.padding(top = 8.dp), color = p.muted, fontSize = 13.sp); Text("$lines", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (live) RoundButton(if (paused.value) Icons.Play else Icons.Pause, if (paused.value) tr("Продолжить", "Resume", "Жалғастыру") else tr("Пауза", "Pause", "Кідірту"), { paused.value = !paused.value }, on = paused.value)
        }
    }
    Keys(listOf(Triple("l", Icons.Back, tr("Влево", "Left", "Солға")), Triple("t", Lucide.Spin, tr("Повернуть", "Rotate", "Бұру")), Triple("r", Icons.Send, tr("Вправо", "Right", "Оңға")), Triple("p", Lucide.Drop, tr("Сбросить", "Drop", "Тастау"))), running, ::act)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MineBoard(run: MineRun, beat: Int, live: Boolean, play: (String) -> Boolean) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var flags by remember { mutableStateOf(false) }
    val cells = remember(beat) { run.cells }
    fun flag(at: Int) { if (live && play("f" + pair(at))) Buzz.heavy(context) }
    val inks = listOf(p.fg, p.accentText, p.ok, p.danger, Hue.Amber.ink(p), p.danger, p.danger, p.danger, p.danger)
    Column(Modifier.fillMaxWidth().field().padding(8.dp), Arrangement.spacedBy(4.dp)) { for (y in 0 until MineRun.SIDE) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (x in 0 until MineRun.SIDE) { val at = y * MineRun.SIDE + x; val cell = cells[at]
        val paper by animateColorAsState(if (!cell.open) p.fg.copy(alpha = .17f) else if (cell.mine) p.danger else p.well, label = "cell")
        Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(9.dp)).background(paper).combinedClickable(enabled = live, role = Role.Button, onLongClick = { flag(at) }) { if (flags || cell.flag) flag(at) else play("o" + pair(at)) }
            .semantics { contentDescription = "${y + 1}:${x + 1} " + if (cell.flag) tr("флажок", "flag", "жалауша") else if (!cell.open) tr("закрыто", "closed", "жабық") else if (cell.mine) tr("мина", "mine", "мина") else "${cell.near}" }, Alignment.Center) {
            if (cell.flag && !cell.open) Glyph(Icons.Flag, 16.dp, p.accentText) else if (cell.open && cell.mine) Glyph(Lucide.Ring, 14.dp, p.onDanger) else if (cell.open && cell.near > 0) Text("${cell.near}", color = inks[cell.near], fontSize = 16.sp, fontWeight = FontWeight.Bold)
        } } } }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(tr("Мин осталось: ", "Mines left: ", "Қалған мина: ") + maxOf(0, MineRun.MINES - cells.count { it.flag }), color = p.muted, fontSize = 15.sp); Chip(tr("Флажок", "Flag", "Жалауша"), flags, Icons.Flag) { flags = !flags } }
}

@Composable
private fun SlideBoard(run: SlideRun, beat: Int, live: Boolean, play: (String) -> Boolean) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val board = remember(beat) { run.board }
    Column(Modifier.widthIn(max = 360.dp).fillMaxWidth().field().padding(10.dp), Arrangement.spacedBy(7.dp)) { for (y in 0..3) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { for (x in 0..3) { val at = y * 4 + x; val tile = board[at]
        if (tile == 0) Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(17.dp)).background(p.well))
        else Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(17.dp)).background(if (tile == at + 1) p.tint else p.soft).border(1.dp, p.hair, RoundedCornerShape(17.dp)).clickable(enabled = live, role = Role.Button) { if (play(pair(at))) Buzz.tick(context) }, Alignment.Center) { Text("$tile", color = if (tile == at + 1) p.accentText else p.fg, fontSize = 24.sp, fontWeight = FontWeight.SemiBold) } } } }
    Text(tr("Ходы: ", "Moves: ", "Жүріс: ") + remember(beat) { run.steps }, color = p.muted, fontSize = 14.sp)
}
