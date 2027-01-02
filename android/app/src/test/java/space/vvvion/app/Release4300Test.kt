package space.vvvion.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4300Test {
    @Test fun songsOfASubscriptionAreNotKeptOnThePhone() {
        assertTrue(PlayerCache.passing("/api/yandex/101")); assertFalse(PlayerCache.passing("/api/music/abcdefgh")); assertFalse(PlayerCache.passing(null))
        for (path in listOf("/music?what=online", "/music?what=online-find&q=a", "/music?what=find&q=a", "/music?what=online-songs&pick=liked")) assertFalse(path, readsLater(path))
    }
    @Test fun theSongTravelsBetweenThePlayers() { assertTrue(travels("/api/yandex/101")); assertFalse(travels("/api/other/101")) }
    @Test fun nobodyElseSeesTheCatalogue() {
        assertNull(readOnline(JSONObject("""{"on":false,"chart":[],"fresh":[],"liked":0}"""))); assertNull(readOnline(JSONObject("{}")))
        val shelf = readOnline(JSONObject("""{"on":true,"liked":3,"chart":[{"src":"/api/yandex/101","file":"a.mp3","title":"Маяк","artist":"Лея"}],"fresh":[{"id":"5","name":"Берег","artist":"Лея","image":""}]}"""))!!
        assertEquals("Маяк", shelf.chart.single().title); assertEquals(SITE + "/api/yandex/101", shelf.chart.single().url); assertEquals("5", shelf.fresh.single().id)
    }
}
