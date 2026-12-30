package space.vvvion.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Release4200Test {
    private fun tags(cover: String?) = SongTags("", "", "", "", cover?.let(::File), NO_TINT)

    @Test fun `a song wears the cover of its album or playlist`() {
        val own = SITE + "/api/music/one"; val lead = SITE + "/api/music/two"; val picture = SITE + "/api/music/cover?id=1&v=2"
        val all = mapOf(own to tags("own"), lead to tags("lead"), picture to tags("list"))
        assertEquals("list", wornBy(Song("a", own, "", "", "", art = "/api/music/cover?id=1&v=2"), all)?.cover?.path)
        assertEquals("own", wornBy(Song("a", own, "", "", "", spare = "/api/music/two"), all)?.cover?.path)
        assertEquals("lead", wornBy(Song("a", own, "", "", "", spare = "/api/music/two"), all + (own to tags(null)))?.cover?.path)
        assertEquals("a cover that has not come yet hides nothing", "own", wornBy(Song("a", own, "", "", "", art = "/api/music/later"), all)?.cover?.path)
    }
    @Test fun `songs of the site bring their clothes along`() {
        val songs = readSongs(JSONArray("""[{"src":"/api/music/one","file":"one.mp3","title":"","artist":"A","art":"/api/music/two"},{"src":"/api/music/one","file":"again"},{"src":"https://radio.plaza.one/mp3","file":"Radio"}]"""))
        assertEquals(2, songs.size)
        assertEquals("one.mp3", songs[0].title); assertEquals("/api/music/two", songs[0].art); assertEquals("", songs[0].spare)
        assertEquals("https://radio.plaza.one/mp3", songs[1].url)
    }
    /** career-road.json is a road played by the rules of the site: the app must come to the same sums at every step. */
    @Test fun `the career counts exactly as the server does`() {
        val book = CareerBook(JSONObject(File("src/main/res/raw/career.json").readText()))
        val road = JSONObject(javaClass.getResource("/career-road.json")!!.readText())
        var s = book.read(road.getJSONObject("start")); var now = s.at
        fun near(name: String, at: Int, want: Double, got: Double) = assertEquals("$name at step $at", want, got, maxOf(1e-6, kotlin.math.abs(want) * 1e-9))
        road.getJSONArray("steps").let { all -> for (at in 0 until all.length()) { val step = all.getJSONObject(at)
            if (step.optBoolean("gift")) { s = s.copy(xp = step.getDouble("xp"), cash = step.getDouble("cash")); continue }
            now += step.getLong("wait"); s = book.settle(s, now, step.getLong("taps"))
            step.optJSONObject("act")?.let { act -> val next = book.act(s, CareerAct(act.getString("t"), act.optString("id"), act.optString("pick")), now) { step.getDouble("half") }; assertEquals("step $at", step.getBoolean("ok"), next != null); s = next ?: s }
            assertEquals(step.getInt("stage"), s.stage); assertEquals(step.getLong("taken"), s.taps); assertEquals(step.getLong("orderAt"), s.orderAt); assertEquals(step.getString("day"), s.day); assertEquals(step.getBoolean("paid"), s.paid)
            assertEquals((0..2).map { step.getJSONArray("did").getInt(it) }, s.did)
            near("cash", at, step.getDouble("cash"), s.cash); near("xp", at, step.getDouble("xp"), s.xp); near("total", at, step.getDouble("total"), s.total); near("room", at, step.getDouble("room"), s.room); near("tap", at, step.getDouble("tap"), book.perTap(s)); near("rate", at, step.getDouble("rate"), book.perSecond(s))
        } }
        road.getJSONArray("money").let { all -> for (at in 0 until all.length()) { val row = all.getJSONArray(at); assertEquals(row.getString(1), CareerBook.money(row.getDouble(0), "ru").replace(Regex("[\\s\\u00a0\\u202f]"), " ")); assertEquals(row.getString(2), CareerBook.money(row.getDouble(0), "en")) } }
    }
    @Test fun `the mark follows the queue and the wave asks in time`() {
        assertEquals(queueMark(listOf("a", "b")), queueMark(listOf("a", "b")))
        assertNotEquals(queueMark(listOf("a", "b")), queueMark(listOf("b", "a"))); assertNotEquals(queueMark(listOf("ab")), queueMark(listOf("a", "b")))
        assertTrue(waveHungry(17, 20)); assertFalse(waveHungry(16, 20))
    }
}
