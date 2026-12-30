package space.vvvion.app

import org.json.JSONArray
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
    @Test fun `the mark follows the queue and the wave asks in time`() {
        assertEquals(queueMark(listOf("a", "b")), queueMark(listOf("a", "b")))
        assertNotEquals(queueMark(listOf("a", "b")), queueMark(listOf("b", "a"))); assertNotEquals(queueMark(listOf("ab")), queueMark(listOf("a", "b")))
        assertTrue(waveHungry(17, 20)); assertFalse(waveHungry(16, 20))
    }
}
