package space.vvvion.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** The visual novel "Белая ночь". The story, the faces and the prices come from the site; the rules repeat src/lib/novella/novella.ts there. */
internal class NvOption(row: JSONObject) {
    val id: String = row.optString("id"); val text: String = row.optString("t"); val go = row.optInt("go"); val cost = row.optInt("cost")
    val add: Map<String, Int> = row.optJSONObject("add").numbers(); val set: List<String> = row.optJSONArray("set").words()
    val hint: String = row.optString("hint"); val once = row.optBoolean("once"); val after = row.optInt("after"); val need: String = row.optString("need")
}
private fun JSONObject?.numbers(): Map<String, Int> = if (this == null) emptyMap() else keys().asSequence().associateWith { optInt(it) }
internal class NvStep(row: JSONObject) {
    val kind: String = row.optString("k"); val who: String = row.optString("w"); val mood: String = row.optString("e").ifEmpty { "calm" }; val text: String = row.optString("t"); val voice: String = row.optString("v")
    val id: String = row.optString("id"); val music: String = row.optString("m"); val air: String = row.optString("a"); val walk = row.optBoolean("walk")
    val stat: String = row.optString("s"); val n = row.optInt("n"); val clue = row.optBoolean("clue"); val flag: String = row.optString("f"); val condition: String = row.optString("c"); val go = row.optInt("go", -1)
    val name: String = row.optString("name"); val title: String = row.optString("title"); val question: String = row.optString("q"); val seconds = row.optInt("sec")
    val options: List<NvOption> = row.optJSONArray("o").each(::NvOption); val items: List<String> = row.optJSONArray("items").words()
    val stops get() = kind == "say" || kind == "think" || kind == "ask" || kind == "wear" || kind == "chapter" || kind == "finish"
}
internal data class NvLook(val name: String = "Алиса", val hair: String = "chestnut", val eyes: String = "green") { fun json(): JSONObject = body("name" to name, "hair" to hair, "eyes" to eyes) }
internal data class NvPlay(
    val at: Int = -1, val picks: List<String> = emptyList(), val stats: Map<String, Int> = STATS.associateWith { 0 }, val flags: Set<String> = emptySet(), val wear: String = "trench", val coat: String = "coat",
    val bg: String = "", val music: String = "", val air: String = "", val who: String = "", val mood: String = "calm", val duo: String = "",
    val chapter: Int = 0, val marks: Map<Int, Int> = emptyMap(), val wins: List<String> = emptyList(), val ending: String = "", val done: Boolean = false,
) { companion object { val STATS = listOf("trust", "passion", "style", "truth", "kirill") } }
/** What happened between two stops: a sound, somebody who came, a point won. */
internal class NvEvent(val kind: String, val id: String = "", val n: Int = 0)
internal class NvTurn(val play: NvPlay, val events: List<NvEvent>)
internal class NvDress(val cost: Int, val add: Map<String, Int>)

internal class NvStory(root: JSONObject) {
    val version = root.optJSONObject("story")?.optInt("v") ?: 1
    val steps: List<NvStep> = root.optJSONObject("story")?.optJSONArray("steps").each(::NvStep)
    val dresses: Map<String, NvDress> = root.optJSONObject("dresses").let { all -> all?.keys()?.asSequence()?.associateWith { id -> all.getJSONObject(id).let { NvDress(it.optInt("cost"), it.optJSONObject("add").numbers()) } } ?: emptyMap() }
    val pays: Map<String, Int> = root.optJSONObject("pays").let { all -> all.numbers().filterKeys { it != "wins" } + all?.optJSONObject("wins").numbers().mapKeys { "win-" + it.key } }
    val loops: Map<String, Double> = root.optJSONObject("loops").let { all -> all?.keys()?.asSequence()?.associateWith { all.optDouble(it) } ?: emptyMap() }
    val faces: Map<String, NvFace> = root.optJSONObject("faces").let { all -> all?.keys()?.asSequence()?.associateWith { NvFace(all.getJSONObject(it)) } ?: emptyMap() }

    fun holds(play: NvPlay, condition: String): Boolean = condition.split("|").any { one ->
        val more = one.split(">=")
        if (more.size == 2) (play.stats[more[0]] ?: 0) >= (more[1].toIntOrNull() ?: Int.MAX_VALUE) else if (one.startsWith("wear=")) play.wear == one.drop(5) else one in play.flags
    }
    private fun grown(stats: Map<String, Int>, add: Map<String, Int>, events: MutableList<NvEvent>) = stats.toMutableMap().also { all -> for ((stat, n) in add) { all[stat] = (all[stat] ?: 0) + n; events += NvEvent("stat", stat, n) } }
    private fun run(from: NvPlay, start: Int, events: MutableList<NvEvent>): NvPlay {
        var play = from
        var at = start
        repeat(2_000) {
            val step = steps.getOrNull(at) ?: return play
            play = play.copy(at = at)
            when (step.kind) {
                "bg" -> { play = play.copy(bg = step.id, music = step.music.ifEmpty { play.music }, air = step.air, who = "", duo = ""); if (step.walk) events += NvEvent("walk") }
                "sfx" -> events += NvEvent("sfx", step.id)
                "come" -> { play = play.copy(who = step.who, mood = "calm"); events += NvEvent("come", step.who) }
                "leave" -> play = play.copy(who = "", duo = "")
                "duo" -> play = play.copy(duo = step.who, who = step.who)
                "solo" -> play = play.copy(duo = "")
                "body" -> play = if (step.who == "alisa") play.copy(wear = step.id) else play.copy(coat = step.id)
                "add" -> { play = play.copy(stats = play.stats + (step.stat to (play.stats[step.stat] ?: 0) + step.n)); events += NvEvent(if (step.clue) "clue" else "stat", step.stat, step.n) }
                "set" -> play = play.copy(flags = play.flags + step.flag)
                "win" -> { if (step.id !in play.wins) play = play.copy(wins = play.wins + step.id); events += NvEvent("win", step.id) }
                "ending" -> { play = play.copy(ending = step.id); events += NvEvent("ending", step.id) }
                "chapter" -> play = play.copy(chapter = step.n, marks = play.marks + (step.n to play.picks.size))
                "finish" -> play = play.copy(done = true)
                "say" -> if (step.who.isNotEmpty()) play = play.copy(who = step.who, mood = step.mood, duo = if (play.duo.isNotEmpty() && step.who != "alisa" && step.who != play.duo) "" else play.duo)
                "if" -> if (holds(play, step.condition)) { at = step.go; return@repeat }
                "go" -> { at = step.go; return@repeat }
            }
            if (step.stops) return play
            at++
        }
        return play
    }
    fun start(): NvTurn { val events = mutableListOf<NvEvent>(); return NvTurn(run(NvPlay(), 0, events), events) }
    fun forward(play: NvPlay): NvTurn? {
        val step = steps.getOrNull(play.at) ?: return null
        if (step.kind == "ask" || step.kind == "wear" || step.kind == "finish") return null
        val events = mutableListOf<NvEvent>(); return NvTurn(run(play, play.at + 1, events), events)
    }
    /** The options on the screen, each with a mark whether it is closed. */
    fun options(play: NvPlay): List<Pair<NvOption, Boolean>> {
        val step = steps.getOrNull(play.at)?.takeIf { it.kind == "ask" } ?: return emptyList()
        val looked = step.options.count { it.once && it.id in play.picks }
        return step.options.filter { !(it.once && it.id in play.picks) && looked >= it.after }.map { it to (it.need.isNotEmpty() && !holds(play, it.need)) }
    }
    fun choose(play: NvPlay, id: String, owned: Collection<String>): NvTurn? {
        val step = steps.getOrNull(play.at) ?: return null
        val events = mutableListOf<NvEvent>()
        if (step.kind == "wear") {
            val dress = dresses[id] ?: return null
            if (id !in step.items || (dress.cost > 0 && "wear-$id" !in owned)) return null
            var next = play.copy(wear = id, picks = play.picks + id)
            if ("worn-$id" !in next.flags) next = next.copy(flags = next.flags + "worn-$id", stats = grown(next.stats, dress.add, events))
            return NvTurn(run(next, play.at + 1, events), events)
        }
        val (one, closed) = options(play).firstOrNull { it.first.id == id } ?: return null
        if (closed || (one.cost > 0 && id !in owned)) return null
        return NvTurn(run(play.copy(picks = play.picks + id, stats = grown(play.stats, one.add, events), flags = play.flags + one.set), one.go, events), events)
    }
    fun replay(picks: List<String>, owned: Collection<String>, at: Int = -1): NvPlay? {
        var play = start().play
        for (pick in picks) { while (true) play = forward(play)?.play ?: break; play = choose(play, pick, owned)?.play ?: return null }
        if (at < 0 || play.at == at) return play
        var far = play
        while (true) { far = forward(far)?.play ?: break; if (far.at == at) return far }
        return play
    }
}
internal class NvFace(row: JSONObject) {
    private fun JSONArray?.ints() = IntArray(this?.length() ?: 0) { this!!.optInt(it) }
    val size = row.optJSONArray("size").ints(); val face = row.optJSONArray("face").ints(); val eyes = row.optJSONArray("eyes").ints(); val mouth = row.optJSONArray("mouth").ints()
    val row = row.optInt("row"); val colors = row.optJSONArray("colors").words(); val moods = row.optJSONArray("emotions").words()
}

/** One save for the site and the app. Only the choices are sent; the server walks the road itself, pays and sells. */
internal class NovellaStore(private val home: LeisureStore, private val paid: () -> Unit) {
    private val prefs = home.context.getSharedPreferences("novella", Context.MODE_PRIVATE)
    val files = NovellaFiles(home.context, home.wire)
    var story by mutableStateOf<NvStory?>(null); private set
    var play by mutableStateOf<NvPlay?>(null)
    var saved by mutableStateOf<NvPlay?>(null); private set
    var look by mutableStateOf(NvLook())
    var adult by mutableStateOf(false); private set
    var owned by mutableStateOf(emptyList<String>()); private set
    var wins by mutableStateOf(emptyList<String>()); private set
    var endings by mutableStateOf(emptyList<String>()); private set
    var balance by mutableStateOf<Long?>(null); private set
    var trouble by mutableStateOf<String?>(null); private set
    var earned by mutableIntStateOf(0)
    var auto by mutableStateOf(prefs.getBoolean("auto", false)); private set
    var timers by mutableStateOf(prefs.getBoolean("timers", true)); private set
    /** The place on the screen is newer than the kept one. */
    var dirty = false
    private var owner = 0

    fun turnAuto() { auto = !auto; prefs.edit().putBoolean("auto", auto).apply() }
    fun turnTimers() { timers = !timers; prefs.edit().putBoolean("timers", timers).apply() }
    private fun take(row: JSONObject, all: NvStory) {
        row.optJSONObject("look")?.let { look = NvLook(it.optString("name", "Алиса"), it.optString("hair", "chestnut"), it.optString("eyes", "green")) }
        adult = row.optBoolean("adult"); owned = row.optJSONArray("owned").words(); wins = row.optJSONArray("wins").words(); endings = row.optJSONArray("endings").words(); balance = row.optLong("balance")
        saved = row.optJSONObject("save")?.let { all.replay(it.optJSONArray("picks").words(), owned, it.optInt("at", -1)) }
        val vub = row.optInt("vub")
        if (vub > 0) { earned += vub; paid() }
    }
    suspend fun open() {
        val mine = owner
        try {
            val all = story ?: NvStory(home.ask("novella")).also { require(it.steps.isNotEmpty()); files.version = it.version }
            val row = home.tell("novella-open")
            if (mine != owner) return
            take(row, all); story = all; trouble = null
        } catch (error: WireError) { if (mine == owner) trouble = error.message } catch (_: RuntimeException) { if (mine == owner) trouble = tr("История не открылась. Попробуйте позже", "The story did not open. Try later", "Оқиға ашылмады. Кейінірек көріңіз") }
    }
    /** The number of Vubli this road has just brought, null when the server did not answer. */
    suspend fun keep(now: NvPlay?, look: NvLook? = null, adult: Boolean = false): Int? {
        val all = story ?: return null
        val mine = owner
        dirty = false
        return try {
            val row = home.tell("novella-keep", "picks" to now?.let { JSONArray(it.picks) }, "at" to now?.at, "look" to look?.json(), "adult" to if (adult) true else null)
            if (mine != owner) return null
            take(row, all); row.optInt("vub")
        } catch (error: WireError) { dirty = true; if (error.status in 400..499) home.context.toast(error.message.orEmpty()); null }
    }
    suspend fun buy(id: String): Boolean {
        val all = story ?: return false
        return try { take(home.tell("novella-buy", "id" to id), all); paid(); true } catch (error: WireError) { home.context.toast(error.message.orEmpty()); false }
    }
    /** The screen goes away, the sending does not. */
    fun leave() { val now = play; if (dirty && now != null) home.scope.launch { keep(now) } }
    fun forget() { owner++; story = null; play = null; saved = null; look = NvLook(); adult = false; owned = emptyList(); wins = emptyList(); endings = emptyList(); balance = null; trouble = null; earned = 0; dirty = false }
}
