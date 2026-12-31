package space.vvvion.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Release4230Test {
    private val rules = TopRules(true, emptyList(), 50, 50_000, listOf(Tariff(0, 10.0), Tariff(2_000, 10.2), Tariff(5_000, 10.4), Tariff(10_000, 10.6)), "f2-1")

    @Test fun sumsAreRound() {
        assertEquals(listOf(500L, 1_000L, 5_000L, 25_500L, 52_000L, 106_000L), listOf(50, 100, 500, 2_500, 5_000, 10_000).map(rules::vubli))
        for (rub in 50..12_000 step 7) assertEquals("$rub", 0L, rules.vubli(rub) % 10)
        assertEquals("one payment of ten thousand gives more than two of five", true, rules.vubli(10_000) > 2 * rules.vubli(5_000))
    }
    @Test fun theBonusIsNamedApart() {
        assertEquals(0L, rules.extra(500)); assertEquals(500L, rules.extra(2_500)); assertEquals(2_000L, rules.extra(5_000))
        assertEquals(2_000 to 2, rules.better(700)); assertEquals(10_000 to 6, rules.better(6_000)); assertNull(rules.better(10_000))
    }
    @Test fun weatherKeepsOnlyHoursAhead() {
        fun day(date: String) = JSONObject().put("date", date).put("maxtempC", "-2").put("mintempC", "-9").put("hourly", JSONArray().apply { for (h in 0..21 step 3) put(JSONObject().put("time", "${h * 100}").put("tempC", "-$h").put("weatherCode", if (h == 12) "113" else "326")) })
        val row = JSONObject(Widgets.ahead(JSONArray().put(day("2026-12-31")).put(day("2027-01-01")), 16))
        val hours = row.getJSONArray("hours")
        assertEquals(listOf(18, 21, 0, 3, 6, 9), (0 until hours.length()).map { hours.getJSONObject(it).getInt("h") })
        assertEquals(2, row.getJSONArray("days").length()); assertEquals("the picture of a day is its noon", 113, row.getJSONArray("days").getJSONObject(0).getInt("c"))
        assertEquals("{}", JSONObject(Widgets.ahead(null, 3)).apply { remove("hours"); remove("days") }.toString())
    }
    @Test fun onlyChatsCanBeRead() {
        assertEquals("7d0c5a52-6f0e", Talks.room("/messages/7d0c5a52-6f0e")); assertNull(Talks.room("/?chat=7d0c5a52-6f0e")); assertNull(Talks.room("/messages/../x")); assertNull(Talks.room(null))
    }
}
