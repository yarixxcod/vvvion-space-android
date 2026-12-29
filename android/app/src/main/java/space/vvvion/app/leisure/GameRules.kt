package space.vvvion.app

/*
 * The rules of the games, move by move the same as in src/lib/games of the site: the server repeats every round from its seed and the
 * list of moves and counts the prize itself. Any difference here would make a round void, so GameRulesTest replays rounds of the site.
 */

/** mulberry32. */
internal fun seeded(seed: Long): () -> Double {
    var a = seed.toInt()
    return {
        a += 0x6d2b79f5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        ((t xor (t ushr 14)).toLong() and 0xffffffffL) / 4294967296.0
    }
}
private typealias Dice = () -> Double
private fun Dice.upTo(count: Int) = (this() * count).toInt()
internal fun <T> mixed(items: MutableList<T>, dice: Dice): MutableList<T> { for (i in items.size - 1 downTo 1) { val j = dice.upTo(i + 1); val one = items[i]; items[i] = items[j]; items[j] = one }; return items }

internal enum class Heading(val mark: String, val dx: Int, val dy: Int) { Up("u", 0, -1), Down("d", 0, 1), Left("l", -1, 0), Right("r", 1, 0);
    fun against(other: Heading) = dx + other.dx == 0 && dy + other.dy == 0
    companion object { fun of(mark: String) = entries.firstOrNull { it.mark == mark } }
}

/** One round. [play] answers false when the move is impossible or changes nothing: such a move is never written down. */
internal abstract class Run(val game: String, private val width: Int, private val limit: Int, seed: Long) {
    protected val dice: Dice = seeded(seed)
    private val moves = StringBuilder()
    val log get() = moves.toString()
    abstract val score: Int
    protected abstract val ended: Boolean
    open val won get() = false
    val over get() = ended || moves.length / width >= limit
    protected abstract fun make(move: String): Boolean
    fun play(move: String): Boolean {
        if (move.length != width || moves.length / width >= limit || ended || !make(move)) return false
        moves.append(move)
        return true
    }
    companion object {
        val GAMES = listOf("snake", "tiles", "mine", "garden", "blocks", "slide")
        fun of(game: String, seed: Long): Run = when (game) {
            "snake" -> SnakeRun(seed); "mine" -> MineRun(seed); "tiles" -> TilesRun(seed); "garden" -> GardenRun(seed); "blocks" -> BlocksRun(seed); else -> SlideRun(seed)
        }
    }
}
private fun cell(text: String, size: Int) = if (text.length == 2 && text[0] in '0'..'9' && text[1] in '0'..'9') text.toInt().takeIf { it < size } ?: -1 else -1
internal fun pair(n: Int) = n.toString().padStart(2, '0')

// ---------- snake ----------

internal class SnakeRun(seed: Long) : Run("snake", 1, 20_000, seed) {
    var body = listOf(4 to 6, 3 to 6, 2 to 6); private set
    var way = Heading.Right; private set
    var apples = 0; private set
    var dead = false; private set
    var apple = place(); private set
    override val score get() = apples
    override val ended get() = dead
    private fun place(): Pair<Int, Int> {
        val taken = body.toSet()
        val free = ArrayList<Pair<Int, Int>>()
        for (y in 0 until SIDE) for (x in 0 until SIDE) if (x to y !in taken) free += x to y
        return if (free.isEmpty()) body[0] else free[dice.upTo(free.size)]
    }
    override fun make(move: String): Boolean {
        val asked = Heading.of(move) ?: return false
        if (!way.against(asked)) way = asked
        val head = body[0].first + way.dx to body[0].second + way.dy
        if (head.first !in 0 until SIDE || head.second !in 0 until SIDE) { dead = true; return true }
        val eats = head == apple
        val next = listOf(head) + if (eats) body else body.dropLast(1)
        if (next.drop(1).any { it == head }) { dead = true; return true }
        body = next
        if (eats) { apples++; apple = place() }
        return true
    }
    companion object { const val SIDE = 13 }
}

// ---------- mines ----------

internal class Plot(val mine: Boolean = false, val near: Int = 0, val open: Boolean = false, val flag: Boolean = false) { fun with(open: Boolean = this.open, flag: Boolean = this.flag) = Plot(mine, near, open, flag) }
internal class MineRun(seed: Long) : Run("mine", 3, 600, seed) {
    var cells = List(SIDE * SIDE) { Plot() }; private set
    private var armed = false
    var boom = false; private set
    override val score get() = cells.count { it.open && !it.mine }
    private val clear get() = cells.all { it.mine || it.open }
    override val ended get() = boom || armed && clear
    override val won get() = armed && !boom && clear
    private fun around(at: Int): List<Int> { val x = at % SIDE; val y = at / SIDE; return (-1..1).flatMap { dy -> (-1..1).mapNotNull { dx -> if (dx == 0 && dy == 0 || x + dx !in 0 until SIDE || y + dy !in 0 until SIDE) null else (y + dy) * SIDE + x + dx } } }
    private fun lay(safe: Int) {
        val banned = around(safe) + safe
        val mines = mixed(cells.indices.filter { it !in banned }.toMutableList(), dice).take(MINES).toSet()
        cells = cells.mapIndexed { at, old -> Plot(at in mines, if (at in mines) 0 else around(at).count { it in mines }, false, old.flag) }
    }
    override fun make(move: String): Boolean {
        val at = cell(move.drop(1), cells.size)
        val it = cells.getOrNull(at) ?: return false
        if (it.open || boom) return false
        if (move[0] == 'f') { cells = cells.mapIndexed { i, one -> if (i == at) one.with(flag = !one.flag) else one }; return true }
        if (move[0] != 'o' || it.flag) return false
        if (!armed) { lay(at); armed = true }
        if (cells[at].mine) { cells = cells.map { one -> if (one.mine) one.with(open = true) else one }; boom = true; return true }
        val next = cells.toMutableList()
        val stack = ArrayDeque(listOf(at))
        while (stack.isNotEmpty()) {
            val now = stack.removeLast()
            val one = next[now]
            if (one.open || one.flag || one.mine) continue
            next[now] = one.with(open = true)
            if (one.near == 0) stack.addAll(around(now))
        }
        cells = next
        return true
    }
    companion object { const val SIDE = 9; const val MINES = 10 }
}

// ---------- 2048 ----------

internal class TilesRun(seed: Long) : Run("tiles", 1, 6_000, seed) {
    var board = spawn(spawn(List(16) { 0 })); private set
    override var score = 0; private set
    override val won get() = board.any { it >= 2048 }
    override val ended get() = 0 !in board && Heading.entries.all { shift(board, it).first == board }
    private fun spawn(from: List<Int>): List<Int> {
        val empty = from.indices.filter { from[it] == 0 }
        if (empty.isEmpty()) return from
        val at = empty[minOf(empty.size - 1, dice.upTo(empty.size))]
        val value = if (dice() < .9) 2 else 4
        return from.toMutableList().also { it[at] = value }
    }
    private fun shift(from: List<Int>, way: Heading): Pair<List<Int>, Int> {
        val next = from.toMutableList()
        var got = 0
        for (line in 0..3) {
            val places = (0..3).map { step -> when (way) { Heading.Left -> line * 4 + step; Heading.Right -> line * 4 + 3 - step; Heading.Up -> step * 4 + line; Heading.Down -> (3 - step) * 4 + line } }
            val values = places.map { from[it] }.filter { it != 0 }
            val merged = ArrayList<Int>()
            var i = 0
            while (i < values.size) { if (values.getOrNull(i + 1) == values[i]) { merged += values[i] * 2; got += values[i] * 2; i += 2 } else merged += values[i++] }
            places.forEachIndexed { step, place -> next[place] = merged.getOrElse(step) { 0 } }
        }
        return next to got
    }
    override fun make(move: String): Boolean {
        val (next, got) = shift(board, Heading.of(move) ?: return false)
        if (next == board) return false
        board = spawn(next)
        score += got
        return true
    }
}

// ---------- star garden ----------

internal class GardenRun(seed: Long) : Run("garden", 4, TURNS, seed) {
    var board = plant(); private set
    var turns = TURNS; private set
    override var score = 0; private set
    override val ended get() = turns == 0
    private fun matches(on: List<Int>): Set<Int> {
        val hits = HashSet<Int>()
        for (row in 0 until SIDE) for (col in 0 until SIDE) { val i = row * SIDE + col
            for (step in intArrayOf(1, SIDE)) if ((if (step == 1) col else row) <= SIDE - 3 && on[i + step] == on[i] && on[i + step * 2] == on[i]) { hits += i; hits += i + step; hits += i + step * 2 }
        }
        return hits
    }
    private fun swap(on: List<Int>, a: Int, b: Int): MutableList<Int>? {
        if (a !in on.indices || b !in on.indices || kotlin.math.abs(a / SIDE - b / SIDE) + kotlin.math.abs(a % SIDE - b % SIDE) != 1) return null
        val next = on.toMutableList(); next[a] = on[b]; next[b] = on[a]
        return next.takeIf { matches(it).isNotEmpty() }
    }
    private fun alive(on: List<Int>) = on.indices.any { swap(on, it, it + 1) != null || swap(on, it, it + SIDE) != null }
    private fun plant(): List<Int> {
        repeat(12) {
            val next = ArrayList<Int>()
            for (i in 0 until SIDE * SIDE) {
                val found = (0..4).filter { c -> !(i % SIDE >= 2 && next[i - 1] == c && next[i - 2] == c) && !(i >= SIDE * 2 && next[i - SIDE] == c && next[i - SIDE * 2] == c) }
                next += found[dice.upTo(found.size)]
            }
            if (alive(next)) return next
        }
        return listOf(0, 1, 0, 2, 3, 4, 1, 0, 2, 3, 4, 0, 2, 3, 4, 0, 1, 2, 3, 4, 0, 1, 2, 3, 4, 0, 1, 2, 3, 4, 0, 1, 2, 3, 4, 0)
    }
    override fun make(move: String): Boolean {
        if (turns == 0) return false
        var next = swap(board, cell(move.take(2), 36), cell(move.drop(2), 36)) ?: return false
        for (combo in 1..8) {
            val hits = matches(next)
            if (hits.isEmpty()) break
            score += hits.size * combo
            for (col in 0 until SIDE) {
                var write = SIDE - 1
                for (row in SIDE - 1 downTo 0) if (row * SIDE + col !in hits) next[write-- * SIDE + col] = next[row * SIDE + col]
                while (write >= 0) next[write-- * SIDE + col] = minOf(4, dice.upTo(5))
            }
        }
        board = if (matches(next).isNotEmpty() || !alive(next)) plant() else next
        turns--
        return true
    }
    companion object { const val SIDE = 6; const val TURNS = 12 }
}

// ---------- blocks ----------

internal class Block(val kind: Int, val shape: List<List<Int>>, val x: Int, val y: Int) { fun at(x: Int, y: Int, shape: List<List<Int>> = this.shape) = Block(kind, shape, x, y) }
internal class BlocksRun(seed: Long) : Run("blocks", 1, 40_000, seed) {
    var field = List(ROWS) { List(COLS) { 0 } }; private set
    private var bag = emptyList<Int>()
    var piece = draw(); private set
    override var score = 0; private set
    var lines = 0; private set
    var full = false; private set
    override val ended get() = full
    private fun draw(): Block {
        if (bag.isEmpty()) bag = mixed(SHAPES.indices.toMutableList(), dice)
        val kind = bag.first()
        bag = bag.drop(1)
        return Block(kind, SHAPES[kind], (COLS - SHAPES[kind][0].size) / 2, 0)
    }
    private fun fits(on: List<List<Int>>, it: Block) = it.shape.indices.all { y -> it.shape[y].indices.all { x -> it.shape[y][x] == 0 || it.x + x in 0 until COLS && it.y + y in 0 until ROWS && on[it.y + y][it.x + x] == 0 } }
    private fun painted(on: List<List<Int>>, it: Block) = on.map { line -> line.toMutableList() }.also { next -> it.shape.forEachIndexed { y, line -> line.forEachIndexed { x, on -> if (on != 0) next[it.y + y][it.x + x] = it.kind + 1 } } }
    /** The field with the falling piece on it. */
    val view get() = if (full) field else painted(field, piece)
    /** Where the piece would land. */
    val ghost: Set<Int> get() { if (full) return emptySet(); var low = piece; while (fits(field, low.at(low.x, low.y + 1))) low = low.at(low.x, low.y + 1); return low.shape.flatMapIndexed { y, line -> line.mapIndexedNotNull { x, on -> if (on != 0) (low.y + y) * COLS + low.x + x else null } }.toSet() }
    /** Null: the bag is not drawn yet. */
    val next get() = bag.firstOrNull()?.let { it to SHAPES[it] }
    override fun make(move: String): Boolean {
        when (move) {
            "l", "r" -> { val to = piece.at(piece.x + if (move == "l") -1 else 1, piece.y); if (!fits(field, to)) return false; piece = to; return true }
            "t" -> {
                val turned = piece.shape[0].indices.map { x -> piece.shape.map { it[x] }.reversed() }
                for ((dx, dy) in KICKS) { val to = piece.at(piece.x + dx, piece.y + dy, turned); if (fits(field, to)) { piece = to; return true } }
                return false
            }
            "d", "p" -> { }
            else -> return false
        }
        var low = piece
        while (fits(field, low.at(low.x, low.y + 1))) { low = low.at(low.x, low.y + 1); if (move == "d") { piece = low; return true } }
        val left = painted(field, low).filter { line -> line.any { it == 0 } }
        val cleared = ROWS - left.size
        field = List(cleared) { List(COLS) { 0 } } + left
        piece = draw()
        score += PAY.getOrElse(cleared) { 800 }
        lines += cleared
        full = !fits(field, piece)
        return true
    }
    companion object {
        const val COLS = 8; const val ROWS = 14
        private val PAY = listOf(0, 100, 300, 500, 800)
        private val KICKS = listOf(0 to 0, -1 to 0, 1 to 0, -2 to 0, 2 to 0, 0 to -1, 0 to -2)
        private val SHAPES = listOf("1111", "11/11", "010/111", "10/10/11", "01/01/11", "011/110", "110/011").map { it.split("/").map { line -> line.map(Char::digitToInt) } }
    }
}

// ---------- fifteen ----------

internal class SlideRun(seed: Long) : Run("slide", 2, 4_000, seed) {
    private val goal = List(16) { (it + 1) % 16 }
    var board = shuffled(); private set
    var steps = 0; private set
    private fun near(at: Int) = listOfNotNull((at - 1).takeIf { at % 4 > 0 }, (at + 1).takeIf { at % 4 < 3 }, (at - 4).takeIf { at > 3 }, (at + 4).takeIf { at < 12 })
    private fun slid(on: List<Int>, at: Int): List<Int>? { val gap = on.indexOf(0); if (at !in near(gap)) return null; return on.toMutableList().also { it[gap] = on[at]; it[at] = 0 } }
    private fun shuffled(): List<Int> {
        var next = goal
        var before = -1
        repeat(51) { val gap = next.indexOf(0); val choices = near(gap).filter { it != before }; next = slid(next, choices[dice.upTo(choices.size)])!!; before = gap }
        return next
    }
    override val ended get() = board == goal
    override val won get() = ended
    override val score get() = if (ended) maxOf(1, 500 - steps * 2) else 0
    override fun make(move: String): Boolean { board = slid(board, cell(move, 16)) ?: return false; steps++; return true }
}

// ---------- without prizes ----------

internal fun switched(board: List<Boolean>, at: Int): List<Boolean> { val x = at % 5; val y = at / 5; return board.mapIndexed { i, on -> if (kotlin.math.abs(i % 5 - x) + kotlin.math.abs(i / 5 - y) <= 1) !on else on } }
internal fun newLights(dice: Dice = { Math.random() }): List<Boolean> { var board = List(25) { false }; repeat(12) { board = switched(board, dice.upTo(25)) }; return if (board.any { it }) board else switched(board, 12) }

// ---------- what is paid (src/lib/games/rewards.ts) ----------

internal class Prize(val cap: Int, val steps: List<Pair<Int, Int>>, val win: Boolean = false)
internal val PRIZES = mapOf(
    "snake" to Prize(40, listOf(5 to 2, 12 to 5, 20 to 9, 32 to 15)), "mine" to Prize(40, listOf(71 to 8), true), "tiles" to Prize(40, listOf(2000 to 2, 5000 to 5, 10000 to 9, 20000 to 15)),
    "garden" to Prize(30, listOf(80 to 2, 130 to 5, 200 to 9)), "blocks" to Prize(40, listOf(400 to 2, 1200 to 5, 3000 to 9, 7000 to 15)), "slide" to Prize(30, listOf(1 to 6), true),
)
internal val DAILY_GOALS = mapOf("tiles" to 8000, "garden" to 160, "blocks" to 3000, "snake" to 25)
internal const val DAILY_TRIES = 3
internal val STREAK_PAYS = listOf(3, 3, 5, 5, 8, 8, 20)
internal val LEAGUE_PAYS = listOf(300, 200, 100, 40)
internal const val LEAGUE_LEAST = 3
