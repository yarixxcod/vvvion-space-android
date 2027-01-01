package space.vvvion.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

internal class GameNote(val icon: ImageVector, val hue: Hue, val name: String, val unit: String, val help: String)
internal fun gameNote(id: String): GameNote { val points = tr("Очки", "Score", "Ұпай"); return when (id) {
    "snake" -> GameNote(Lucide.Worm, Hue.Green, tr("Змейка", "Snake", "Жылан"), tr("Яблоки", "Apples", "Алма"), tr("Собирайте яблоки и не задевайте стены и хвост. Ведите пальцем по полю или жмите кнопки. Чем длиннее змейка, тем она быстрее.", "Eat apples, avoid the walls and the tail. Swipe the board or use the buttons. The longer the snake, the faster it goes.", "Алма жинап, қабырға мен құйрыққа соғылмаңыз. Алаңды сырғытыңыз не түймелерді басыңыз."))
    "tiles" -> GameNote(Icons.Grid, Hue.Amber, tr("2048: Орбита", "2048: Orbit", "2048: Орбита"), points, tr("Соединяйте одинаковые числа и дойдите до 2048. Двигайте поле пальцем.", "Merge equal numbers and reach 2048. Swipe the board.", "Бірдей сандарды біріктіріп, 2048-ге жетіңіз. Алаңды сырғытыңыз."))
    "garden" -> GameNote(Lucide.Flower, Hue.Rose, tr("Звёздный сад", "Star Garden", "Жұлдызды бақ"), points, tr("12 ходов. Меняйте соседние фишки и собирайте ряды от трёх. Цепочки дороже.", "12 moves. Swap neighbours to line up three or more. Chains are worth more.", "12 жүріс. Көрші белгілерді ауыстырып, үштен көп қатар жинаңыз. Тізбек қымбатырақ."))
    "blocks" -> GameNote(Lucide.Shapes, Hue.Blue, tr("Орбитальные блоки", "Orbital Blocks", "Орбита блоктары"), points, tr("Заполняйте ряды. Палец в стороны двигает блок, вниз сбрасывает, нажатие поворачивает.", "Fill the rows. Swipe sideways to move, down to drop, tap to rotate.", "Қатарларды толтырыңыз. Жанға сырғыту жылжытады, төмен тастайды, басу бұрады."))
    "mine" -> GameNote(Icons.Flag, Hue.Violet, tr("Сапёр", "Mines", "Сапёр"), tr("Открыто", "Opened", "Ашылды"), tr("Откройте все клетки без мин. Первый ход безопасный, удержание ставит флажок.", "Open every cell without a mine. The first tap is safe, a hold puts a flag.", "Минасыз ұяшықтың бәрін ашыңыз. Алғашқы жүріс қауіпсіз, басып тұрсаңыз жалауша қойылады."))
    "slide" -> GameNote(Lucide.Swap, Hue.Green, tr("Пятнашки", "Fifteen Puzzle", "Он бес"), points, tr("Расставьте числа от 1 до 15 по порядку. Меньше ходов, больше очков.", "Put 1 to 15 in order. Fewer moves, more points.", "1-ден 15-ке дейін ретімен қойыңыз. Жүріс аз болса, ұпай көп."))
    "stall" -> GameNote(Lucide.Store, Hue.Amber, tr("Прилавок", "The Stall", "Сөре"), points, tr("Соединяйте вещи и сдавайте заказы", "Merge things and fill orders", "Заттарды біріктіріп, тапсырыс беріңіз"))
    "memory" -> GameNote(Icons.Spark, Hue.Violet, tr("Созвездия памяти", "Memory Stars", "Жад жұлдыздары"), points, tr("Найдите восемь пар", "Find eight pairs", "Сегіз жұп табыңыз"))
    "lights" -> GameNote(Lucide.Bulb, Hue.Amber, tr("Погаси звёзды", "Lights Out", "Жұлдыздарды сөндір"), points, tr("Погасите все огни", "Put out every light", "Барлық шамды сөндіріңіз"))
    else -> GameNote(Lucide.AskCard, Hue.Blue, tr("Космоквиз", "Space Quiz", "Ғарыш викторинасы"), points, tr("Восемь вопросов о космосе", "Eight questions about space", "Ғарыш туралы сегіз сұрақ"))
} }
private fun lasts(until: Long): String { val minutes = maxOf(1, ((until - System.currentTimeMillis() + 59_999) / 60_000).toInt()); val days = minutes / 1440; val hours = minutes % 1440 / 60
    return if (days > 0) tr("$days дн. $hours ч", "$days d $hours h", "$days күн $hours сағ") else if (hours > 0) tr("$hours ч ${minutes % 60} мин", "$hours h ${minutes % 60} min", "$hours сағ ${minutes % 60} мин") else tr("$minutes мин", "$minutes min", "$minutes мин") }

@Composable
internal fun GamesRoom(store: LeisureStore, low: Dp) {
    val games = store.games
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 640.dp; val columns = if (maxWidth >= 900.dp) 5 else if (wide) 4 else 2
        Refreshable({ games.load() }, Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = low + 16.dp), Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip(tr("Игры", "Games", "Ойындар"), games.part == "big") { games.part = "big" }; Chip(tr("Мини-игры", "Mini games", "Шағын ойындар"), games.part == "mini") { games.part = "mini" } }
            if (games.part == "big") {
                val seen = listOf("novella", "career").filter(games::shows)
                for (id in seen) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { if (id == "novella") NovellaDoor(wide) { games.open = "novella" } else CareerDoor(games, wide) { games.open = "career" }; HideRow(games, id) }
                if (seen.isEmpty()) Hint(tr("Большие игры на доработке", "The big games are being improved", "Үлкен ойындар жетілдірілуде"), tr("Загляните в мини-игры", "Try the mini games", "Шағын ойындарды көріңіз"))
            }
            else {
                val arena = games.arena
                if (arena == null) RoomWait(games.trouble) { scope.launch { games.load() } }
                else if (wide) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { DayRun(arena, Modifier.weight(1f).fillMaxHeight()) { games.open = "daily" }; StreakCard(arena, Modifier.weight(1f).fillMaxHeight()) }
                else { DayRun(arena, Modifier.fillMaxWidth()) { games.open = "daily" }; StreakCard(arena, Modifier.fillMaxWidth()) }
                PartHead(tr("Все мини-игры", "All mini games", "Барлық шағын ойын"))
                for (row in MINI.filter(games::shows).chunked(columns)) Doors(row, columns, games)
                if (arena != null) LeagueCard(arena, games)
            }
        } }
    }
}
private val MINI = listOf("stall", "snake", "tiles", "mine", "garden", "blocks", "slide", "memory", "lights", "quiz")
/** Only for the admins: a game that is being worked on is taken away from everybody else. */
@Composable
private fun HideRow(games: GamesStore, id: String) {
    if (!games.admin) return
    val p = LocalPalette.current
    val away = siteGame(id) in games.hidden
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { games.hide(id, !away) }.padding(horizontal = 13.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(if (away) Icons.Eye else Icons.Hide, 16.dp, if (away) p.accentText else p.muted)
        Text(if (away) tr("Скрыта, показать всем", "Hidden, show to all", "Жасырын, бәріне көрсету") else tr("Скрыть от людей", "Hide from people", "Адамдардан жасыру"), color = if (away) p.accentText else p.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2)
    }
}
/** One family of covers for every small game, the same as on the site. */
internal fun gameCover(id: String): Int = when (id) { "stall" -> R.drawable.game_stall; "snake" -> R.drawable.game_snake; "tiles" -> R.drawable.game_tiles; "mine" -> R.drawable.game_mine; "garden" -> R.drawable.game_garden; "blocks" -> R.drawable.game_blocks; "slide" -> R.drawable.game_slide; "memory" -> R.drawable.game_memory; "lights" -> R.drawable.game_lights; else -> R.drawable.game_trivia }
@Composable
private fun Doors(ids: List<String>, columns: Int, games: GamesStore) = Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { val p = LocalPalette.current
    for (id in ids) { val note = gameNote(id)
        Column(Modifier.weight(1f).fillMaxHeight().plate(p, round = 24.dp).clickable(role = Role.Button) { games.open = id }) {
            StillPicture(gameCover(id), Modifier.fillMaxWidth().aspectRatio(1.18f), ContentScale.Crop)
            Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp), Arrangement.spacedBy(2.dp)) { Text(note.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val side = PRIZES[id]?.let { tr("до ${it.cap} в сутки", "up to ${it.cap} a day", "тәулігіне ${it.cap} дейін") } ?: if (id == "stall") games.purse?.let { tr("сегодня ${it.today} из ${it.cap}", "today ${it.today} of ${it.cap}", "бүгін ${it.cap} ішінен ${it.today}") }.orEmpty() else note.help
                if (side.isNotEmpty()) Text(side, color = p.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            HideRow(games, id)
        } }
    repeat(columns - ids.size) { Spacer(Modifier.weight(1f)) }
}
@Composable
private fun DayRun(arena: Arena, modifier: Modifier, onPlay: () -> Unit) {
    val p = LocalPalette.current
    val note = gameNote(arena.game)
    Column(modifier.plate(p, p.accent).padding(18.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) {
            Text(tr("Забег дня, новый через ", "Run of the day, next in ", "Күн жарысы, келесісіне ") + lasts(arena.endsAt), color = p.accentText, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
            Text(note.name, fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
        }; StillPicture(gameCover(arena.game), Modifier.size(92.dp).clip(RoundedCornerShape(24.dp)), ContentScale.Crop) }
        Text(tr("Одно и то же поле для всех. В зачёт идёт лучшая попытка.", "The same board for everyone. Your best try counts.", "Бәріне бірдей алаң. Ең үздік әрекет есептеледі."), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            IconButton(Icons.Play, if (arena.tries > 0) tr("Играть", "Play", "Ойнау") else tr("До завтра", "Until tomorrow", "Ертеңге дейін"), enabled = arena.tries > 0, onClick = onPlay)
            Column { Text(tr("Попытки: ", "Tries: ", "Әрекет: ") + "${arena.tries} / $DAILY_TRIES", fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium); Text(if (arena.best == null) tr("Цель: ", "Goal: ", "Мақсат: ") + (DAILY_GOALS[arena.game] ?: 0) else tr("Ваш рекорд: ", "Your best: ", "Рекордыңыз: ") + arena.best, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp) }
        }
    }
}
@Composable
private fun StreakCard(arena: Arena, modifier: Modifier) {
    val p = LocalPalette.current
    val now = arena.streak
    val step = if (now.doneToday) (now.days - 1).coerceAtLeast(0) % 7 else now.days % 7
    Column(modifier.plate(p).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { Glyph(Lucide.Flame, 21.dp, if (now.days > 0) p.accentText else p.faint); Text(if (now.days > 0) tr("Серия: ${now.days} дн.", "${now.days}-day streak", "Қатарынан ${now.days} күн") else tr("Начните серию сегодня", "Start a streak today", "Серияны бүгін бастаңыз"), Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold); if (now.freezes > 0) Tag(tr("заморозка", "freeze", "мұздату") + if (now.freezes > 1) " × ${now.freezes}" else "", Hue.Blue.ink(p)) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) { STREAK_PAYS.forEachIndexed { at, pay -> val on = if (now.doneToday) at <= step else at < step; val next = !now.doneToday && at == step
            Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(if (on) p.tint else p.soft).then(if (next) Modifier.border(1.5.dp, p.accent, RoundedCornerShape(13.dp)) else Modifier).padding(vertical = 9.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) { if (on) Glyph(Icons.Check, 15.dp, p.accentText) else Glyph(Lucide.Gift, 15.dp, p.faint); Text("+$pay", fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold) } } }
        for (quest in arena.quests) Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(if (quest.done) p.accent else p.soft), Alignment.Center) { if (quest.done) Glyph(Icons.Check, 14.dp, p.accentFg) }
                Text(when (quest.id) { "daily" -> tr("Сыграть забег дня", "Play the run of the day", "Күн жарысын ойнау"); "variety" -> tr("Сыграть в две разные игры", "Play two different games", "Екі түрлі ойын ойнау"); else -> tr("Набрать ${quest.goal} очков лиги за забег", "Score ${quest.goal} league points in a run", "Жарыста ${quest.goal} лига ұпайын жинау") }, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 19.sp)
                Text("+${quest.pay}", color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (!quest.done && quest.goal > 1) Bar(quest.now.toFloat() / quest.goal, p.accent, Modifier.height(4.dp))
        }
    }
}
@Composable
private fun LeagueCard(arena: Arena, games: GamesStore) {
    val p = LocalPalette.current
    var table by remember { mutableStateOf("today") }
    var busy by remember { mutableStateOf(false) }
    PartHead(tr("Лига недели", "Weekly league", "Апта лигасы"))
    Column(Modifier.fillMaxWidth().plate(p).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        arena.prize?.let { (place, amount) -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.tint).padding(14.dp), Arrangement.spacedBy(10.dp)) { Text(tr("Прошлая неделя: $place место. Ваш приз ", "Last week: place $place. Your prize is ", "Өткен апта: $place-орын. Жүлдеңіз ") + vubles(amount.toLong()), fontSize = 15.sp, lineHeight = 21.sp); IconButton(Lucide.Trophy, tr("Забрать", "Take it", "Алу"), Modifier.fillMaxWidth(), busy = busy) { busy = true; games.takePrize { busy = false } } } }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { Chip(tr("Сегодня", "Today", "Бүгін"), table == "today") { table = "today" }; Chip(tr("Неделя", "Week", "Апта"), table == "week") { table = "week" } }
        val rows = if (table == "today") arena.today else arena.week
        if (rows.isEmpty()) Text(tr("Пока никто не сыграл. Станьте первым.", "Nobody has played yet. Be the first.", "Әзірге ешкім ойнаған жоқ. Бірінші болыңыз."), Modifier.fillMaxWidth().padding(16.dp), color = p.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        for (row in rows) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (row.me) p.tint else Color.Transparent).padding(horizontal = 8.dp, vertical = 7.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            Text("${row.place}", Modifier.widthIn(min = 22.dp), color = if (row.place <= 3) p.accentText else p.muted, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center); Face(row.name, row.image, 34.dp, id = row.id)
            Text(row.name + if (row.me) tr(" (вы)", " (you)", " (сіз)") else "", Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${row.score}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(tr("До итогов ${lasts(arena.weekEnds)}. Призы: ${LEAGUE_PAYS.take(3).joinToString(", ")} вублей, места 4–10 по ${LEAGUE_PAYS[3]}. Нужно хотя бы $LEAGUE_LEAST участника.", "${lasts(arena.weekEnds)} to go. Prizes: ${LEAGUE_PAYS.take(3).joinToString(", ")} vubles, places 4–10 get ${LEAGUE_PAYS[3]}. At least $LEAGUE_LEAST players are needed.", "Қорытындыға ${lasts(arena.weekEnds)}. Жүлде: ${LEAGUE_PAYS.take(3).joinToString(", ")} вубль, 4–10 орын ${LEAGUE_PAYS[3]}. Кемінде $LEAGUE_LEAST қатысушы керек."), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

// ---------- one game ----------

@Composable
internal fun GameWindow(store: LeisureStore, id: String, onClose: () -> Unit) {
    if (id == "novella") { NovellaWindow(store.games.novella, onClose); return }
    if (id == "career") { CareerWindow(store.games.career, onClose); return }
    val name = gameNote(if (id == "daily") store.games.arena?.game ?: "tiles" else id).name
    WindowPage(name, onClose, true) { when (id) { "stall" -> StallGame(store.games); "memory" -> MemoryGame(store.games); "lights" -> LightsGame(store.games); "quiz" -> QuizGame(store.games); else -> RunGame(store.games, id, onClose) } }
}
/** A round as it goes: "ready", "opening", "play", "checking", "done". */
@Composable
private fun RunGame(games: GamesStore, id: String, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val daily = id == "daily"
    val game = remember { if (daily) games.arena?.game ?: "tiles" else id }
    val note = gameNote(game)
    var run by remember { mutableStateOf(Run.of(game, 1)) }
    var beat by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf("ready") }
    var ticket by remember { mutableStateOf("") }
    var trouble by remember { mutableStateOf<String?>(null) }
    var end by remember { mutableStateOf<RunEnd?>(null) }
    val tries = games.arena?.tries ?: 0
    fun start() { if (phase == "opening" || phase == "checking") return; end = null; trouble = null; phase = "opening"; scope.launch {
        try { val (key, name, seed) = games.start(id); ticket = key; run = Run.of(name.ifEmpty { game }, seed) }
        catch (error: WireError) {
            if (daily) { trouble = error.message; phase = "ready"; return@launch }
            // Playing is still possible, only without the prize.
            ticket = ""; run = Run.of(game, kotlin.random.Random.nextLong(0, 1L shl 32)); trouble = tr("Играем без наград: сервер сейчас не отвечает.", "Playing without prizes: the server is not answering.", "Сыйақысыз ойнаймыз: сервер жауап бермей тұр.")
        }
        beat++; phase = "play"
    } }
    fun finish() {
        if (run.log.isEmpty() && !run.over) { phase = "ready"; return }
        if (ticket.isEmpty()) { phase = "done"; return }
        phase = "checking"; trouble = null
        scope.launch { try { val done = games.close(ticket, run.log); ticket = ""; end = done; if (done.rewards.isNotEmpty()) Buzz.done(context) } catch (error: WireError) { trouble = error.message }; phase = "done" }
    }
    fun play(move: String): Boolean { if (phase != "play" || !run.play(move)) return false; beat++; if (run.over) finish(); return true }
    // Leaving in the middle still counts what was scored.
    DisposableEffect(Unit) { onDispose { if (phase == "play" && ticket.isNotEmpty() && run.score > 0) games.leave(ticket, run.log) } }
    val live = phase == "play"
    val score = remember(beat, run, phase) { run.score }
    val prize = PRIZES.getValue(game)
    val aim = prize.steps.firstOrNull { score < it.first }
    Column(Modifier.fillMaxSize().then(if (live) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(horizontal = 16.dp).padding(bottom = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column { Text(note.unit, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp); Text("$score", fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold) }
            if (live) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ticket.isNotEmpty() && aim != null) Column(horizontalAlignment = Alignment.End) { Text(if (prize.win) tr("За победу", "For a win", "Жеңіс үшін") else tr("До награды: ", "To the prize: ", "Сыйақыға дейін: ") + (aim.first - score), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp); CoinText("+" + coins(aim.second.toLong()), color = p.accentText, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold) }
                RoundButton(Icons.Stop, tr("Завершить", "Finish", "Аяқтау"), ::finish)
            } else if (daily) Text(tr("Осталось попыток: ", "Tries left: ", "Қалған әрекет: ") + tries, color = p.muted, fontSize = 14.sp)
        }
        if (live && ticket.isNotEmpty() && aim != null && !prize.win) Bar(score.toFloat() / aim.first, p.accent, Modifier.widthIn(max = 460.dp).height(4.dp))
        Box(Modifier.widthIn(max = 460.dp).fillMaxWidth(), Alignment.Center) {
            GameBoard(run, beat, live, ::play)
            if (phase == "ready" || phase == "opening") Box(Modifier.matchParentSize().clip(RoundedCornerShape(26.dp)).background(p.bg.copy(alpha = .86f)), Alignment.Center) { Column(Modifier.padding(22.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                StillPicture(gameCover(game), Modifier.size(104.dp).clip(RoundedCornerShape(28.dp)), ContentScale.Crop)
                Text(note.help, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
                IconButton(Icons.Play, if (daily && tries == 0) tr("Новый забег завтра", "A new run tomorrow", "Жаңа жарыс ертең") else tr("Начать", "Start", "Бастау"), enabled = !daily || tries > 0, busy = phase == "opening", onClick = ::start)
            } }
        }
        trouble?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = p.danger, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center) }
        if (phase == "checking") Row(Modifier.padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Spinner(20.dp); Text(tr("Сервер проверяет раунд…", "The server is checking the round…", "Сервер кезеңді тексеруде…"), color = p.muted, fontSize = 14.sp) }
        if (phase == "done") Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().plate(p, p.accent).padding(18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            val done = end
            Text(if (run.won) tr("Победа!", "You won!", "Жеңіс!") else if (done?.best == true) tr("Лучший результат дня", "Your best today", "Күннің үздік нәтижесі") else tr("Раунд завершён", "Round complete", "Кезең аяқталды"), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
            if (done != null) {
                if (done.points != null) Text(tr("Очки лиги: ", "League points: ", "Лига ұпайы: ") + done.points + (done.place?.let { tr(", место сегодня: ", ", place today: ", ", бүгінгі орын: ") + it } ?: ""), color = p.muted, fontSize = 14.sp)
                for (one in done.rewards) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.soft).padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(when (one.kind) { "streak" -> Lucide.Flame; "quest" -> Lucide.Gift; "league" -> Lucide.Trophy; else -> Icons.Spark }, 18.dp, p.accentText); Text(when (one.kind) { "run" -> tr("За раунд", "For the round", "Кезең үшін"); "streak" -> tr("За серию дней", "For the streak", "Серия үшін"); else -> tr("Задание дня", "Daily quest", "Күн тапсырмасы") }, Modifier.weight(1f), fontSize = 15.sp); Text("+" + vubles(one.amount.toLong()), fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                if (done.rewards.isEmpty()) Text(if (done.capped) tr("Награды за последние 24 часа уже получены. Играть можно дальше.", "You already got the prizes of the last 24 hours. You can keep playing.", "Соңғы 24 сағаттың сыйақысы алынды. Ойнай беруге болады.") else tr("До награды не хватило совсем немного.", "Not quite enough for a prize this time.", "Сыйақыға сәл жетпеді."), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
            }
            if (trouble != null && ticket.isNotEmpty()) IconButton(Icons.Again, tr("Отправить ещё раз", "Send again", "Қайта жіберу"), Modifier.fillMaxWidth(), onClick = ::finish)
            if (!daily || tries > 0) IconButton(Lucide.Spin, tr("Ещё раз", "Play again", "Тағы да"), Modifier.fillMaxWidth(), quiet = trouble != null && ticket.isNotEmpty(), onClick = ::start)
            MainButton(tr("К играм", "All games", "Ойындарға"), Modifier.fillMaxWidth(), quiet = true, onClick = onClose)
        }
    }
}
