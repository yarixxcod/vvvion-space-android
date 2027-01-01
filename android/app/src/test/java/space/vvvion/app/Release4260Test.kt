package space.vvvion.app

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

class Release4260Test {
    private val zone = TimeZone.getTimeZone("Asia/Almaty")
    private fun at(text: String) = serverTime(text)

    @Test fun anAlarmKnowsItsNextMoment() {
        val now = at("2027-01-01T05:00:00Z") // Friday, ten in the morning in Almaty
        assertEquals("2027-01-01", onceDay(10, 30, now, zone)); assertEquals("2027-01-02", onceDay(10, 0, now, zone))
        val once = Alarm("a", hour = 7, minute = 30, day = "2027-01-02")
        assertEquals(at("2027-01-02T02:30:00Z"), nextRing(once, now, zone))
        assertEquals(0L, nextRing(once.copy(day = "2027-01-01"), now, zone)); assertEquals(0L, nextRing(once.copy(on = false), now, zone)); assertEquals(0L, nextRing(once.copy(day = null), now, zone))
        // On weekdays: after Friday comes Monday. Only on Fridays at the same minute: in a week.
        assertEquals(at("2027-01-04T02:30:00Z"), nextRing(once.copy(days = 31), now, zone))
        assertEquals(at("2027-01-08T05:00:00Z"), nextRing(Alarm("b", hour = 10, days = 16), now, zone))
        assertEquals(at("2027-01-03T05:00:00Z"), nextRing(Alarm("b", hour = 10, days = 64), now, zone))
        assertEquals(now + 5_000, nextRing(Alarm("t", true, seconds = 9, endsAt = now + 5_000), now, zone)); assertEquals(0L, nextRing(Alarm("t", true, endsAt = now), now, zone))
    }
    @Test fun anAlarmSurvivesTheWayToTheServerAndBack() {
        val row = Alarm("a", hour = 6, minute = 5, days = 3, label = "Поезд", sound = "birds", buzz = false, rising = false, snooze = 5)
        assertEquals(row, readAlarm(JSONObject(writeAlarm(row).toString())))
        val timer = Alarm("t", true, seconds = 60, endsAt = 1_800_000_000_123)
        assertEquals(timer.copy(hour = 0), readAlarm(JSONObject(writeAlarm(timer.copy(hour = 0)).toString())))
        assertNull(readAlarm(JSONObject("{}"))); assertEquals("dawn", readAlarm(JSONObject("""{"id":"x","sound":"no"}"""))!!.sound)
    }
    @Test fun onlyTheLastWordAboutAnAlarmIsSent() {
        fun word(id: String, action: String) = JSONObject().put("id", id).put("action", action)
        val save = word("a", "alarm-save"); val other = word("b", "alarm-save"); val drop = word("a", "alarm-drop"); val quiet = word("a", "alarm-quiet")
        assertEquals(listOf(other, drop), queued(queued(listOf(save), other), drop))
        // What was set without a network and has rung already is told whole.
        assertEquals(listOf(save, quiet), queued(listOf(save), quiet))
    }

    private class Server(val size: Int) { val got = ByteArray(size); @Volatile var have = 0; val asked = AtomicInteger() }
    private suspend fun carry(server: Server, from: ByteArray, at: Long, length: Long, onBytes: (Long) -> Unit, left: () -> Unit) {
        delay(3); onBytes(length); left(); delay(8)
        while (server.have < at) delay(1)
        from.copyInto(server.got, at.toInt(), at.toInt(), (at + length).toInt()); server.have = maxOf(server.have, (at + length).toInt())
    }
    @Test fun aFileGoesWithoutStopsAndWhole() = runBlocking {
        val file = ByteArray(1_000_003) { (it * 31 % 251).toByte() }; val server = Server(file.size); val seen = ArrayList<Going>()
        var going = 0; var most = 0
        streamOut(file.size.toLong(), piece = 100_000, have = { server.have.toLong() }, carry = { at, length, onBytes, left -> going++; most = maxOf(most, going); try { carry(server, file, at, length, onBytes, left) } finally { going-- } }) { seen += it }
        assertArrayEquals(file, server.got); assertTrue("pieces overlap: $most", most in 2..3)
        assertEquals(1f, seen.last().part); assertTrue(seen.zipWithNext().all { (a, b) -> b.sent >= a.sent })
    }
    @Test fun aBreakIsWaitedForAndARefusalIsNot() = runBlocking {
        val file = ByteArray(500_000) { it.toByte() }; val server = Server(file.size); var broken = 0; var waited = false
        streamOut(file.size.toLong(), piece = 100_000, rests = LongArray(4) { 1 }, have = { server.asked.incrementAndGet(); server.have.toLong() }, carry = { at, length, onBytes, left ->
            if (at == 200_000L && broken++ < 2) { delay(2); throw WireError(if (broken == 1) 0 else 409, "") }
            carry(server, file, at, length, onBytes, left)
        }) { if (it.waiting) waited = true }
        assertArrayEquals(file, server.got); assertTrue(waited); assertEquals(2, server.asked.get())
        for (status in listOf(403, 413, 507)) try { streamOut(10, have = { fail("asked after a refusal"); 0 }, carry = { _, _, _, _ -> throw WireError(status, "no") }) { }; fail("a refusal is lost") } catch (error: WireError) { assertEquals(status, error.status) }
    }
    @Test fun speedIsCountedOverSeconds() {
        val pace = StreamPace(); assertEquals(0L, pace.at(0, 0)); assertEquals(0L, pace.at(200, 999)); assertEquals(5_000L, pace.at(1_000, 5_000))
        for (n in 2..20) pace.at(n * 1_000L, 5_000L + n * 100)
        assertEquals(100L, pace.at(21_000, 7_100))
    }

    @Test fun aCrashTellsThePlaceAndNotTheWords() {
        val text = traceOf(IllegalStateException("письмо Айгерим", IllegalArgumentException("секрет")))
        assertTrue(text.startsWith("java.lang.IllegalStateException\nat space.vvvion.app.Release4260Test.")); assertTrue("Caused by: java.lang.IllegalArgumentException" in text)
        assertFalse("Айгерим" in text || "секрет" in text)
        val record = "----- pid 1 -----\n\"Signal Catcher\" daemon\n  at x.Y.z(Y.java:1)\n\n\"main\" prio=5 tid=1 Blocked\n  | group=\"main\"\n  at space.vvvion.app.A.b(A.kt:7)\n  - waiting to lock\n  native: #00 pc 00 /apex/com.android.runtime/lib64/bionic/libc.so (syscall+28)\n\n\"other\"\n  at q.W.e(W.java:2)"
        assertEquals("at space.vvvion.app.A.b(A.kt:7)\nlibc.so (syscall+28)", mainFrames(record.lineSequence()))
    }
    @Test fun theChartAndTheHiddenGamesAreRead() {
        val chart = readChart(JSONObject("""{"week":[{"src":"/api/music/abcdefgh","file":"f.mp3","title":"","artist":"A","plays":3,"move":null},{"src":"/api/music/b2345678","title":"B","artist":"","plays":1,"move":-2}],"all":[]}"""))
        assertEquals(listOf(null, -2), chart.week.map { it.move }); assertEquals("f.mp3", chart.week[0].song.title); assertEquals("https://vvvion.space/api/music/abcdefgh", chart.week[0].song.url)
        assertEquals("trivia", siteGame("quiz")); assertEquals("snake", siteGame("snake")); assertEquals("999", countText(999))
    }
    @Test fun whatIsSealedOpensOnlyWithItsKey() {
        fun key(n: Int) = Seal(javax.crypto.spec.SecretKeySpec(ByteArray(32) { n.toByte() }, "AES"))
        val words = "Привет, Айгерим".toByteArray(); val sealed = key(1).close(words)
        assertArrayEquals(words, key(1).open(sealed)); assertFalse(String(sealed).contains("Айгерим"))
        try { key(2).open(sealed); fail("opened by a strange key") } catch (_: java.security.GeneralSecurityException) { }
    }
}
