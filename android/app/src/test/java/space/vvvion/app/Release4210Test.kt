package space.vvvion.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4210Test {
    @Test fun theNearerLimitIsShown() {
        val limits = readLimitsOf(JSONObject("""{"premium":true,"requests":{"used":25,"limit":250},"tokens":{"used":900000,"limit":1800000},"freesAt":5,"boostUntil":0}"""))!!
        assertEquals(50, limits.percent); assertTrue(limits.premium); assertEquals(5L, limits.freesAt)
        assertNull(readLimitsOf(null)); assertNull(readLimitsOf(JSONObject("""{"requests":{"used":1,"limit":null},"tokens":{"used":1,"limit":null}}""")))
        // Spent over the limit is still a full ring, not a second round.
        assertEquals(100, readLimitsOf(JSONObject("""{"requests":{"used":60,"limit":50},"tokens":{"used":0,"limit":null}}"""))!!.percent)
        assertTrue(shortCount(1_240_000).startsWith("1.2")); assertTrue(shortCount(300_000).startsWith("300")); assertEquals("999", shortCount(999))
    }
    @Test fun theDataForTheSupportStaysUnderTheQuestion() {
        val facts = supportText(listOf("App" to "4.21.0", "Empty" to "", "Android" to "16"))
        assertEquals("App: 4.21.0\nAndroid: 16", facts)
        assertEquals("Help\n\n—\n$facts", withFacts("Help", facts)); assertEquals("Help", withFacts("Help", ""))
        val long = "q".repeat(3_980)
        assertEquals(long, withFacts(long, facts)); assertEquals(4_000, withFacts("q".repeat(3_900), "f".repeat(900)).length)
        assertEquals("loadError 2, renderCrash 1", diagTroubles("""{"counters":{"renderCrash":1,"dlOk":9,"loadError":2,"audioError":0}}""")); assertEquals("", diagTroubles("broken"))
    }
    @Test fun theServiceTellsAboutItself() {
        val about = readAbout(JSONObject("""{"about":{"lead":"L","blocks":[{"title":"A","paragraphs":["1","2"]},{"title":"","paragraphs":["x"]}],"faq":[{"q":"Q","a":"A"}],"legal":[]}}"""))!!
        assertEquals(1, about.parts.size); assertEquals(listOf("1", "2"), about.parts[0].lines); assertEquals("Q", about.faq[0].title); assertTrue(about.legal.isEmpty())
        assertNull("a server that is not updated", readAbout(JSONObject("{}")))
    }
    @Test fun onlyWhatChangedIsSaved() {
        val account = readAccount(JSONObject("""{"person":{"id":"u","name":"Анна","image":null,"handle":"anna","gifts":[]},"facts":{"city":"Алматы"},"mail":{"email":"a@b.c","verified":false}}"""))
        assertNotNull(account)
        val draft = ProfileDraft(account!!)
        assertTrue(draft.steps(account).isEmpty()); assertNull(draft.wrong())
        draft.name = "Анна К"; draft.birth = "2000-01-02"
        assertEquals(listOf("name", "facts"), draft.steps(account).map { it.first { pair -> pair.first == "action" }.second })
        draft.handle = "1a"; assertNotNull(draft.wrong()); draft.handle = ""; assertNull(draft.wrong())
        draft.reset(account); assertTrue(draft.steps(account).isEmpty())
        assertEquals("anna_1", handleTyped(" @Anna_1! ")); assertFalse(shareLine("Анна", "").contains("@"))
    }
}
