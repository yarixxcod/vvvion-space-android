package space.vvvion.app

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4250Test {
    private val story by lazy { NvStory(JSONObject(File("src/debug/assets/novella/root.json").readText())) }
    private val test by lazy { JSONObject(javaClass.getResource("/novella-roads.json")!!.readText()) }
    private fun line(p: NvPlay, events: List<NvEvent>) = listOf(p.at, p.picks.size, NvPlay.STATS.joinToString(",") { "${p.stats[it]}" }, p.flags.size, p.wear, p.coat, p.bg, p.music, p.air, p.who, p.mood, p.duo, p.chapter, p.wins.joinToString("+"), p.ending, if (p.done) 1 else 0,
        events.joinToString("") { if (it.kind == "clue") "stat" else it.kind }).joinToString("|")

    /** novella-roads.json holds sixty readings made by the rules of the site: the app must stand on the same page after every touch. */
    @Test fun novellaWalksLikeTheSite() {
        val all = test.optJSONArray("all").words(); val roads = test.getJSONArray("roads")
        assertEquals(60, roads.length())
        for (n in 0 until roads.length()) {
            val road = roads.getJSONObject(n); val owned = if (road.getBoolean("owned")) all else emptyList(); val picks = road.optJSONArray("picks").words()
            var turn = story.start(); val lines = mutableListOf(line(turn.play, turn.events)); var used = 0
            while (!turn.play.done) { turn = story.forward(turn.play) ?: requireNotNull(story.choose(turn.play, picks[used++], owned)) { "road $n stops at ${turn.play.at}" }; lines += line(turn.play, turn.events) }
            road.optJSONArray("lines")?.let { right -> for (at in 0 until right.length()) assertEquals("road $n, page $at", right.getString(at), lines[at]) }
            assertEquals("road $n", road.getString("last"), lines.last()); assertEquals(road.getInt("sum"), lines.size); assertEquals("road $n", road.getInt("crc"), lines.joinToString("\n").hashCode())
            assertEquals(turn.play, story.replay(picks, owned, turn.play.at))
        }
    }
    @Test fun novellaKeepsPaidThingsClosed() {
        val at = story.steps.indexOfFirst { it.kind == "ask" && it.options.any { one -> one.cost > 0 } }; val paid = story.steps[at].options.first { it.cost > 0 }
        val here = NvPlay(at = at)
        assertNull(story.choose(here, paid.id, emptyList())); assertNotNull(story.choose(here, paid.id, listOf(paid.id)))
        assertNull(story.replay(listOf("nothing"), emptyList()))
        // Every timed or paid page has a way out for nothing.
        for (step in story.steps.filter { it.kind == "ask" }) assertTrue(step.question, step.options.any { it.cost == 0 && it.need.isEmpty() })
        assertEquals(10, story.pays["finish"]); assertEquals(5, story.pays["win-boat"]); assertTrue((story.loops["m-rain"] ?: 0.0) > 50)
    }
    @Test fun aVoiceIsAShortQuietSound() {
        val bytes = NovellaSounds.hum(112)
        assertEquals("RIFF", String(bytes, 0, 4)); assertEquals(44 + 22_050 * 80 / 1_000 * 2, bytes.size); assertTrue(bytes.drop(44).any { it.toInt() != 0 })
    }
}
