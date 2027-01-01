package space.vvvion.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4280Test {
    @Test fun theLookIsChosenInTheAppAndThePhoneDecidesOnlyWhenAsked() {
        assertTrue(lightNow("system", true)); assertFalse(lightNow("system", false))
        assertTrue(lightNow("light", false)); assertFalse(lightNow("dark", true))
    }
    @Test fun everyPaletteIsReadBackByTheOtherWindows() {
        for (paper in listOf("plain", "warm", "edge", "mesh", "cosmos", "aurora", "ocean", "dusk", "graphite")) for (light in listOf(true, false)) {
            val palette = paperPalette(paper, light)
            assertEquals(palette, ChatPalette.parse(palette.record(), light))
            assertNotEquals(palette.bg, palette.fg)
            if (paper != "plain") assertNotEquals(paperPalette("plain", light), palette)
        }
        assertEquals(ChatPalette.Dark, paperPalette("plain", false)); assertEquals(ChatPalette.Light, paperPalette("no such paper", true))
        assertEquals("#f4f2ee", hexOf(paperPalette("plain", true).bg))
    }
    @Test fun whatIsWorthReadingWithoutANetworkIsKept() {
        for (path in listOf("/music", "/music?what=catalog", "/music?what=list&id=1", "/music?what=lyrics&track=a", "/circle/wall", "/circle/wall?id=1", "/calendar?from=2027-01-01&to=2027-01-08", "/projects", "/storage?place=disk", "/article?url=x")) assertTrue(path, readsLater(path))
        for (path in listOf("/music?what=now&by=1", "/music?what=wave", "/bank", "/login", "/apikeys", "/storage?place=find&q=a", "/calls?id=1", "/search?q=a", "/circle/rooms")) assertFalse(path, readsLater(path))
    }
    @Test fun withoutANetworkTheMusicWaitsAndABadSongDoesNot() {
        assertTrue(PlayerRetryPolicy.networkGone(PlayerRetryPolicy.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, 0))
        assertFalse(PlayerRetryPolicy.networkGone(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 503)); assertFalse(PlayerRetryPolicy.networkGone(3001, 0))
        assertEquals(4, PlayerRetryPolicy.retries(false)); assertEquals(60, PlayerRetryPolicy.retries(true))
        assertEquals(30_000L, PlayerRetryPolicy.waitMs(20, true)); assertEquals(8_000L, PlayerRetryPolicy.waitMs(20, false))
    }
    @Test fun theMusicTakesAQuarterOfTheFreePlace() {
        val mb = 1024L * 1024
        assertEquals(512 * mb, PlayerCache.room(600 * mb, 0)); assertEquals(1024 * mb, PlayerCache.room(3_096 * mb, 1_000 * mb)); assertEquals(4096 * mb, PlayerCache.room(500_000 * mb, 0))
    }
    @Test fun theLengthOfASongOutlivesTheApp() {
        val kept = PlayerStore.Saved().apply { items.add(PlayerStore.Entry("a", "https://vvvion.space/api/music/abcdefgh", "A", "B", "", "")); positionMs = 5_000; lengthMs = 192_000 }
        assertEquals(192_000L, PlayerStore.parse(PlayerStore.toJson(kept)).lengthMs)
        assertEquals(0L, PlayerStore.parse("""{"items":[{"id":"a","url":"https://vvvion.space/a"}],"index":0,"pos":1}""").lengthMs)
    }
    @Test fun aSongOfTheCardHasItsAlbumAndYear() {
        val song = readSongs(JSONObject("""{"songs":[{"src":"/api/music/abcdefgh","file":"a.mp3","title":"A","artist":"B","album":"C","year":2024,"seconds":201}]}""").optJSONArray("songs")).single()
        assertEquals("C", song.album); assertEquals(2024, song.year); assertEquals(201, song.seconds)
    }
}
