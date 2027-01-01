package space.vvvion.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4270Test {
    @Test fun theAppTakenOutOfMemoryUnderAPickerIsTheSameVisit() {
        assertFalse("nobody was sent away", sameVisit(0, 5_000))
        assertTrue(sameVisit(1_000, 60_000))
        assertFalse("too long ago", sameVisit(1_000, 1_000 + REBORN_MS))
        // The phone was started anew: its clock begins from zero.
        assertFalse(sameVisit(900_000, 20_000))
    }
    @Test fun anAddressSaysWhetherThePhotoMoves() {
        assertEquals("/api/avatar/u1?v=17987616000001&play=1", faceClip("/api/avatar/u1?v=17987616000001"))
        assertEquals("https://vvvion.space/api/avatar/u1?v=17987616000001&play=1", faceClip("https://vvvion.space/api/avatar/u1?v=17987616000001"))
        for (still in listOf(null, "", "/api/avatar/u1?v=1798761600000", "https://example.com/api/avatar/u1?v=17987616000001")) assertNull(faceClip(still))
        assertTrue(movingMime("image/gif") && movingMime("video/mp4")); assertFalse(movingMime("image/jpeg"))
    }
    @Test fun theTermOfAnEmptyAccountIsRead() {
        val person = """"person":{"id":"me","name":"Я"}"""
        assertNull(readAccount(JSONObject("{$person}")).away)
        val away = readAccount(JSONObject("""{$person,"away":{"months":6,"due":"2027-07-01T09:00:00Z"}}""")).away!!
        assertEquals(6, away.months); assertTrue(away.due > 0); assertFalse(away.kept)
        assertEquals(Away(0, 0, true), readAccount(JSONObject("""{$person,"away":{"months":0,"due":null,"kept":true}}""")).away)
    }
    @Test fun aRoundMessageIsKnownByItsName() {
        assertTrue(ChatFile("1", "circle-12.mp4", "video/mp4", 1).round); assertFalse(ChatFile("1", "film.mp4", "video/mp4", 1).round)
        assertEquals(12, roundSeconds("circle-12.mp4"))
    }
}
