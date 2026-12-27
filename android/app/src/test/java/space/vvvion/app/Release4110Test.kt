package space.vvvion.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4110Test {
    private fun room(id: String, at: Long, pinned: Boolean = false, unread: Int = 0) = Room(id, false, id, "", at, unread, null, null, false, false, false, false, pinned)
    private fun turn(id: String, question: Boolean, text: String, error: String? = null) = AiTurn(id, question, text, 1, error = error)

    @Test fun pinnedChatsStandFirstAndGoBackToTheirPlace() {
        val all = listOf(room("a", 3), room("b", 2), room("c", 1))
        val pinned = turnedRooms(all, "c", "pin", true)
        assertEquals(listOf("c", "a", "b"), pinned.map { it.id })
        assertEquals(listOf("a", "b", "c"), turnedRooms(pinned, "c", "pin", false).map { it.id })
    }
    @Test fun aChatIsReadSilencedAndRemovedHereAtOnce() {
        val all = listOf(room("a", 3, unread = 5), room("b", 2))
        assertEquals(0, turnedRooms(all, "a", "unread", false)[0].unread)
        assertEquals(1, turnedRooms(all, "b", "unread", true)[1].unread)
        assertTrue(turnedRooms(all, "b", "mute", true)[1].muted)
        assertEquals(listOf("b"), turnedRooms(all, "a", "drop", true).map { it.id })
    }
    @Test fun theServerSaysWhatIsPinnedAndSilent() {
        val room = readRoom(JSONObject("""{"id":"r","kind":"dm","title":"A","at":"","pinned":true,"muted":true}"""))
        assertTrue(room.pinned && room.muted)
        assertFalse(readRoom(JSONObject("""{"id":"r"}""")).pinned)
    }
    @Test fun aQuestionThatNeverLeftThePhoneIsNotLost() {
        val server = listOf(turn("q1", true, "Раз"), turn("a1", false, "Два"))
        val failed = listOf(turn("q-x", true, "Три"), turn("x", false, "", "Нет сети"))
        assertEquals(listOf("q1", "a1", "q-x", "x"), keepUnsent(server + failed, server).map { it.id })
        // What was deleted elsewhere does not stay because it was here.
        assertEquals(listOf("q1"), keepUnsent(server, server.take(1)).map { it.id })
        assertEquals(listOf("q1", "a1", "q2", "x"), keepUnsent(server + failed, server + turn("q2", true, "Три")).map { it.id })
        assertEquals(server, keepUnsent(server + failed.last().copy(id = "a1"), server))
    }
    @Test fun aNoticeComesUnlessThePersonReallyReadsTheSite() {
        assertTrue(showsAway(false, "ai", -1))
        assertTrue(showsAway(true, "messages", 900_000))
        assertTrue(showsAway(true, "ai", 20_000))
        assertFalse(showsAway(true, "ai", 900_000))
        assertFalse(showsAway(true, "money", -1))
    }
}
