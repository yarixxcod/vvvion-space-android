package space.vvvion.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4310Test {
    @Test fun theAssistantPlaysOnlySongsOfTheSite() {
        val (songs, wave) = readPlayed("""{"name":"Грусть","wave":false,"songs":[{"src":"/api/music/abcdefgh","file":"a.mp3","title":"Маяк","artist":"Лея"},{"src":"https://example.com/a.mp3","file":"b.mp3","title":"Чужая","artist":""}]}""")!!
        assertEquals("Маяк", songs.single().title); assertEquals(false, wave)
        assertTrue(readPlayed("""{"wave":true,"songs":[{"src":"/api/yandex/1","file":"a.mp3","title":"A","artist":"B"}]}""")!!.second)
        assertNull(readPlayed("""{"songs":[]}""")); assertNull(readPlayed("broken"))
    }
    @Test fun theSkyFollowsTheWeather() {
        assertEquals(R.drawable.widget_sky_day, Widgets.sky(113, 12)); assertEquals(R.drawable.widget_sky_night, Widgets.sky(113, 23)); assertEquals(R.drawable.widget_sky_rain, Widgets.sky(296, 12)); assertEquals(R.drawable.widget_sky_cloud, Widgets.sky(122, 23))
    }
}
