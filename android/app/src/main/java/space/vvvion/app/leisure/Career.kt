package space.vvvion.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/*
 * "Карьера во Fusion Catering": the rules of the tapper, the same as on the site (src/lib/career/career.ts, career.json).
 * The app runs them at once, the server runs them again and its answer is the truth.
 */
internal class CareerWords(private val ru: String, private val en: String, private val kk: String) { val now get() = tr(ru, en, kk) }
internal class CareerChoice(val gain: String, val text: CareerWords)
internal class CareerStage(val name: CareerWords, val base: Double, val goal: Double, val vub: Int, val room: String, val title: CareerWords, val text: CareerWords, val a: CareerChoice?, val b: CareerChoice?, val rig: CareerRig, val pages: List<CareerPage>)
internal class CareerUpgrade(val id: String, val kind: String, val stage: Int, val value: Double, val cost: Double, val grow: Double, val max: Int, val name: CareerWords)
internal class CareerGear(val id: String, val stage: Int, val cost: Double, val name: CareerWords)

/** [xp]: earned at this place. [at]: the moment the sums belong to. [room]: taps the server still believes. */
internal data class Career(
    val stage: Int = 1, val xp: Double = 0.0, val cash: Double = 0.0, val total: Double = 0.0, val taps: Long = 0,
    val up: Map<String, Int> = emptyMap(), val gear: List<String> = emptyList(), val heart: Int = 0, val drive: Int = 0, val branches: Int = 0,
    val at: Long, val room: Double = 60.0, val orders: Int = 0, val orderAt: Long, val day: String = "", val did: List<Int> = listOf(0, 0, 0), val paid: Boolean = false,
)
/** [t]: "buy" or "gear" with [id], "up" with [pick], "order", "day" or "branch". */
internal data class CareerAct(val t: String, val id: String = "", val pick: String = "") { fun json(): JSONObject = body("t" to t, "id" to id.ifEmpty { null }, "pick" to pick.ifEmpty { null }) }
internal data class CareerLeader(val place: Int, val id: String, val name: String, val image: String?, val stage: Int, val branches: Int, val me: Boolean)

internal class CareerBook(row: JSONObject) {
    private fun words(row: JSONObject) = CareerWords(row.optString("ru"), row.optString("en"), row.optString("kk"))
    private fun choice(row: JSONObject?) = row?.let { CareerChoice(it.optString("gain"), words(it.getJSONObject("text"))) }
    private fun rig(row: JSONObject): CareerRig {
        fun many(key: String) = row.getJSONArray(key).let { all -> List(all.length()) { all.getDouble(it).toFloat() } }
        fun one(key: String) = row.getDouble(key).toFloat()
        fun ink(key: String) = row.getString(key).removePrefix("#").toInt(16) or (0xFF shl 24)
        return CareerRig(one("hip"), one("l"), one("r"), one("mid"), one("foot"), many("eyes"), many("mouth"), ink("skin"), ink("lip"))
    }
    val stages: List<CareerStage> = row.getJSONArray("stages").each { CareerStage(words(it.getJSONObject("name")), it.getDouble("base"), it.getDouble("goal"), it.optInt("vub"), it.optString("room"), words(it.getJSONObject("title")), words(it.getJSONObject("text")), choice(it.optJSONObject("a")), choice(it.optJSONObject("b")), rig(it.getJSONObject("rig")), it.getJSONArray("pages").each { page -> CareerPage(page.getString("mood"), words(page)) }) }
    val upgrades: List<CareerUpgrade> = row.getJSONArray("upgrades").each { CareerUpgrade(it.getString("id"), it.getString("kind"), it.getInt("stage"), it.getDouble("value"), it.getDouble("cost"), it.getDouble("grow"), it.getInt("max"), words(it.getJSONObject("name"))) }
    val gear: List<CareerGear> = row.getJSONArray("gear").each { CareerGear(it.getString("id"), it.getInt("stage"), it.getDouble("cost"), words(it.getJSONObject("name"))) }
    val orders: List<CareerWords> = row.getJSONArray("orders").each { words(it) }
    val endHeart = words(row.getJSONObject("ends").getJSONObject("heart")); val endDrive = words(row.getJSONObject("ends").getJSONObject("drive"))

    fun stageOf(s: Career) = stages[s.stage - 1]
    private fun level(s: Career, id: String) = s.up[id] ?: 0
    private fun sum(s: Career, kind: String): Double { var all = 0.0; for (one in upgrades) if (one.kind == kind) all += level(s, one.id) * one.value * if (kind == "rate") stages[one.stage - 1].base else 1.0; return all }
    private fun boost(s: Career) = (1 + .1 * s.gear.size) * (1 + .25 * s.branches)
    fun perTap(s: Career) = stageOf(s).base * (1 + sum(s, "tap")) * boost(s) * (1 + .04 * s.drive)
    fun perSecond(s: Career) = sum(s, "rate") * boost(s) * (1 + .04 * s.heart)
    fun critEvery(s: Career) = (CRIT_EVERY - sum(s, "crit")).toInt()
    fun rushPower(s: Career) = RUSH_POWER + sum(s, "rush")
    /** How long the team works without Vova. */
    fun awayMs(s: Career) = ((2 + sum(s, "shift")) * HOUR).toLong()
    /** What the tap number [taps] brings. */
    fun tapPay(s: Career, taps: Long) = perTap(s) * (if (taps % critEvery(s) == 0L) CRIT_POWER else 1.0) * if (rushing(taps)) rushPower(s) else 1.0
    fun upgradeCost(s: Career, one: CareerUpgrade) = floor(one.cost * stages[one.stage - 1].base * one.grow.pow(level(s, one.id)) + .5)
    fun gearCost(one: CareerGear) = one.cost * stages[one.stage - 1].base
    fun orderPay(s: Career) = (perTap(s) * 25 + perSecond(s) * 45) * if ((s.orders + 1) % VIP_EVERY == 0) 4 else 1
    fun dayPay(s: Career) = perTap(s) * 150 + perSecond(s) * 300
    fun dayDone(s: Career) = DAY_GOALS.indices.all { s.did[it] >= DAY_GOALS[it] }
    fun ready(s: Career) = s.xp >= stageOf(s).goal
    /** How many notes of the chapter [at] can be read. */
    fun pagesOpen(s: Career, at: Int) = if (at < s.stage - 1 || s.branches > 0) PAGE_AT.size else if (at == s.stage - 1) PAGE_AT.count { s.xp >= stageOf(s).goal * it } else 0
    fun notesOpen(s: Career) = stages.indices.sumOf { pagesOpen(s, it) }

    private fun earn(s: Career, amount: Double) = s.copy(xp = s.xp + amount, cash = s.cash + amount, total = s.total + amount)
    private fun did(s: Career, at: Int) = s.did.mapIndexed { place, n -> if (place == at) n + 1 else n }

    /** The sums up to this moment: the team first, then the taps that are believed. */
    fun settle(old: Career, now: Long, taps: Long): Career {
        val passed = max(0L, now - old.at)
        val day = utcDay(now)
        val room = min(ROOM, old.room + passed / 1000.0 * TAPS_A_SECOND)
        val count = max(0L, min(taps, floor(room).toLong()))
        var gained = perSecond(old) * min(passed, awayMs(old)) / 1000
        if (count > 0) {
            val one = perTap(old); val every = critEvery(old); val rush = rushPower(old)
            for (n in old.taps + 1..old.taps + count) gained += one * (if (n % every == 0L) CRIT_POWER else 1.0) * if (rushing(n)) rush else 1.0
        }
        val same = old.day == day
        return earn(old, gained).copy(at = max(now, old.at), room = room - count, taps = old.taps + count, day = day, did = if (same) listOf(old.did[0] + count.toInt(), old.did[1], old.did[2]) else listOf(count.toInt(), 0, 0), paid = same && old.paid)
    }

    /** Null: it cannot be done now, so nothing changes. */
    fun act(s: Career, what: CareerAct, now: Long, random: () -> Double = { kotlin.random.Random.nextDouble() }): Career? = when (what.t) {
        "buy" -> upgrades.firstOrNull { it.id == what.id }?.let { one ->
            val cost = upgradeCost(s, one)
            if (one.stage > s.stage || level(s, one.id) >= one.max || s.cash < cost) null else s.copy(cash = s.cash - cost, up = s.up + (one.id to level(s, one.id) + 1), did = did(s, 2))
        }
        "gear" -> gear.firstOrNull { it.id == what.id }?.let { one -> if (one.stage > s.stage || one.id in s.gear || s.cash < gearCost(one)) null else s.copy(cash = s.cash - gearCost(one), gear = s.gear + one.id, did = did(s, 2)) }
        "up" -> stages.getOrNull(s.stage)?.let { next ->
            val pick = if (what.pick == "b") next.b else next.a
            val grown = s.copy(stage = s.stage + 1, xp = 0.0)
            if (pick == null || !ready(s)) null else when (pick.gain) { "cash" -> grown.copy(cash = grown.cash + next.base * 60); "heart" -> grown.copy(heart = s.heart + 1); else -> grown.copy(drive = s.drive + 1) }
        }
        "order" -> if (now < s.orderAt) null else earn(s, orderPay(s)).copy(orders = s.orders + 1, orderAt = now + ORDER_GAP + floor(random() * ORDER_GAP).toLong(), did = did(s, 1))
        "day" -> if (!dayDone(s) || s.paid) null else earn(s, dayPay(s)).copy(paid = true)
        // A new city starts from the lamp post again, but everything earns more for good.
        "branch" -> if (s.stage < stages.size || !ready(s)) null else Career(at = now, orderAt = s.orderAt, total = s.total, taps = s.taps, orders = s.orders, branches = s.branches + 1, room = s.room, day = s.day, did = s.did, paid = s.paid)
        else -> null
    }

    fun read(row: JSONObject): Career = Career(
        row.optInt("stage", 1).coerceIn(1, stages.size), row.sum("xp"), row.sum("cash"), row.sum("total"), row.optLong("taps"),
        row.optJSONObject("up").let { all -> upgrades.mapNotNull { one -> all?.optInt(one.id)?.takeIf { it > 0 }?.let { one.id to min(it, one.max) } }.toMap() },
        row.optJSONArray("gear").let { all -> val own = (0 until (all?.length() ?: 0)).map { all!!.optString(it) }; gear.map { it.id }.filter { it in own } },
        row.optInt("heart"), row.optInt("drive"), row.optInt("branches"), row.optLong("at"), row.sum("room"), row.optInt("orders"), row.optLong("orderAt"), row.optString("day"),
        row.optJSONArray("did").let { all -> List(3) { all?.optInt(it) ?: 0 } }, row.optBoolean("paid"),
    )
    private fun JSONObject.sum(key: String) = optDouble(key, 0.0).let { if (it.isNaN()) 0.0 else max(0.0, it) }

    companion object {
        const val TAPS_A_SECOND = 14; const val ROOM = 2_800.0
        const val RUSH_EVERY = 200; const val RUSH_FROM = 150; const val RUSH_POWER = 3.0
        const val CRIT_EVERY = 20; const val CRIT_POWER = 8.0
        val DAY_GOALS = listOf(400, 5, 3)
        /** The parts of the bar where Vova writes a note. */
        val PAGE_AT = listOf(.3, .65)
        const val DAY_VUB = 10; const val ORDER_GAP = 40_000L; const val VIP_EVERY = 7; const val HOUR = 3_600_000L
        fun rushing(taps: Long) = taps % RUSH_EVERY >= RUSH_FROM

        private var known: CareerBook? = null
        fun of(context: Context): CareerBook = known ?: CareerBook(JSONObject(context.resources.openRawResource(R.raw.career).bufferedReader().use { it.readText() })).also { known = it }

        private var dayAt = Long.MIN_VALUE; private var dayText = ""
        /** Asked at every tap, so the text of a day is made once. */
        fun utcDay(now: Long): String {
            val at = Math.floorDiv(now, 86_400_000L)
            if (at != dayAt) { dayText = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(now)); dayAt = at }
            return dayText
        }
        private val STEPS = listOf(1e15 to listOf(" квдрлн", "Q", " квдрлн"), 1e12 to listOf(" трлн", "T", " трлн"), 1e9 to listOf(" млрд", "B", " млрд"), 1e6 to listOf(" млн", "M", " млн"), 1e4 to listOf(" тыс.", "K", " мың"))
        /** 12 340 000 reads as "12,3 млн". */
        fun money(value: Double, lang: String = chatLang()): String {
            val step = STEPS.firstOrNull { value >= it.first } ?: return java.text.NumberFormat.getIntegerInstance(if (lang == "en") Locale.US else Locale("ru", "RU")).format(floor(value))
            val part = value / if (step.first == 1e4) 1e3 else step.first
            val text = if (part >= 100) "%.0f".format(Locale.ROOT, floor(part)) else (floor(part * 10) / 10).let { if (it % 1.0 == 0.0) "%.0f".format(Locale.ROOT, it) else "%.1f".format(Locale.ROOT, it) }
            return if (lang == "en") text + step.second[1] else text.replace('.', ',') + step.second[if (lang == "kk") 2 else 0]
        }
    }
}

/** The game answers a finger at once, and every few seconds the server counts it again. What was tapped while its answer travelled is laid on top. */
internal class CareerStore(private val home: LeisureStore, private val paid: () -> Unit) {
    private class Batch(val id: String, val taps: Int, val acts: List<CareerAct>)
    val book by lazy { CareerBook.of(home.context) }
    var state by mutableStateOf<Career?>(null); private set
    /** What the team brought while nobody looked. */
    var away by mutableStateOf<Double?>(null); private set
    var trouble by mutableStateOf<String?>(null); private set
    var leaders by mutableStateOf<List<CareerLeader>?>(null); private set
    private var shift = 0L
    private var taps = 0
    private var acts = emptyList<CareerAct>()
    private var sent: Batch? = null
    private var busy = false
    private var soon: Job? = null
    /** Another account has another career: a late answer of the old one is dropped. */
    private var owner = 0

    fun clock() = System.currentTimeMillis() + shift
    private fun take(row: JSONObject) {
        shift = row.optLong("now", clock()) - System.currentTimeMillis()
        var next = book.settle(book.read(row.optJSONObject("state") ?: return), clock(), taps.toLong())
        for (one in acts) next = book.act(next, one, clock()) ?: next
        state = next
        val vub = row.optInt("vub")
        if (vub > 0) { paid(); home.context.toast("+" + vubles(vub.toLong())) }
    }
    suspend fun open() {
        val mine = owner
        try {
            val row = home.tell("career-open")
            if (mine != owner) return
            take(row); trouble = null
            row.optDouble("away", 0.0).takeIf { it > 0 }?.let { away = it }
        } catch (error: WireError) { if (mine == owner) trouble = error.message }
    }
    suspend fun flush() {
        if (busy || state == null) return
        val batch = sent ?: if (taps == 0 && acts.isEmpty()) return else Batch(java.util.UUID.randomUUID().toString().filter { it != '-' }, taps, acts).also { sent = it; taps = 0; acts = emptyList() }
        val mine = owner
        busy = true
        try {
            val row = home.tell("career", "batch" to batch.id, "taps" to batch.taps, "acts" to JSONArray().apply { batch.acts.forEach { put(it.json()) } })
            if (mine != owner) return
            sent = null; take(row); trouble = null
        } catch (error: WireError) { /* The batch stays with its number: sent again, it is counted once. */ if (mine == owner) trouble = error.message } finally { if (mine == owner) busy = false }
    }
    /** The screen goes away, the sending does not. */
    fun leave() { home.scope.launch { flush() } }
    fun tick() { state = state?.let { book.settle(it, clock(), 0) } }
    fun tap(): Career? {
        val old = state ?: return null
        val next = book.settle(old, clock(), 1)
        if (next.taps == old.taps) return null
        taps++; state = next
        return next
    }
    fun perform(what: CareerAct): Boolean {
        val next = book.act(book.settle(state ?: return false, clock(), 0), what, clock()) ?: return false
        acts = acts + what; state = next
        soon?.cancel(); soon = home.scope.launch { delay(300); flush() }
        return true
    }
    fun welcome() { away = null }
    suspend fun loadTop() { try { leaders = home.ask("career-top").optJSONArray("leaders").each { CareerLeader(it.optInt("place"), it.optString("id"), it.optString("name"), it.text("image"), it.optInt("stage", 1).coerceIn(1, book.stages.size), it.optInt("branches"), it.optBoolean("me")) } } catch (error: WireError) { home.context.toast(error.message.orEmpty()); if (leaders == null) leaders = emptyList() } }
    fun forget() { owner++; soon?.cancel(); state = null; away = null; trouble = null; leaders = null; taps = 0; acts = emptyList(); sent = null; busy = false }
}
