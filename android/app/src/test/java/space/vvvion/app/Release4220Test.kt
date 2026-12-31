package space.vvvion.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.TimeZone

class Release4220Test {
    @Before fun russian() { ownLang = "ru" }
    @After fun phone() { ownLang = "" }
    private val almaty = TimeZone.getTimeZone("Asia/Almaty")
    private fun at(text: String) = NativeCalendarContract.parseTime(text)

    @Test fun noCardOfAListStandsAlone() {
        assertEquals(listOf(3, 3, 3, 2, 2), evenRows((1..13).toList(), 3).map { it.size })
        assertEquals((1..13).toList(), evenRows((1..13).toList(), 3).flatten())
        assertEquals(listOf(2, 2), evenRows((1..4).toList(), 3).map { it.size }); assertEquals(listOf(1), evenRows(listOf(1), 3).map { it.size }); assertTrue(evenRows(emptyList<Int>(), 3).isEmpty())
    }
    @Test fun aMillionIsNotAThousandThousands() {
        assertEquals(listOf("+200 запросов", "+1 млн токенов · 24 ч"), boostParts("+200 запросов и +1000 тыс. токенов на 24 часа"))
        assertEquals("the words of a newer server are shown as they are", listOf("Что-то новое"), boostParts("Что-то новое"))
        assertEquals("2\u00a0500\u00a0" + COIN, coins(2500).replace('\u202f', '\u00a0').replace(' ', '\u00a0'))
    }
    @Test fun wrongCodesWaitLongerAndLonger() {
        assertEquals(listOf(0L, 0L, 30_000L, 0L, 60_000L, 300_000L, 900_000L, 900_000L), listOf(1, 4, 5, 6, 10, 15, 20, 21).map(::lockWait))
        assertEquals(20_000L, lockLeft(30_000, 1_000, 11_000)); assertEquals(0L, lockLeft(30_000, 1_000, 60_000)); assertEquals("a restart of the phone begins the wait again", 30_000L, lockLeft(30_000, 900_000, 5_000)); assertEquals(0L, lockLeft(0, 5, 1))
        assertTrue("at once means at once", lockDue(0, 0)); assertTrue("a closed app always asks", lockDue(0, 30, closed = true)); assertFalse(lockDue(59_000, 1)); assertTrue(lockDue(60_000, 1)); assertFalse(lockDue(60_000, 5))
        for (easy in listOf("0000", "1234", "9876", "654321")) assertTrue(easy, easyCode(easy))
        for (good in listOf("2580", "1357", "1123")) assertFalse(good, easyCode(good))
    }
    @Test fun aMonthStandsInWholeWeeks() {
        val month = monthStart(at("2026-12-31T10:00:00.000Z"), almaty)
        val days = monthDays(month, 1, almaty)
        assertEquals(35, days.size); assertEquals(dayStart(at("2026-11-30T05:00:00.000Z"), almaty), days.first()); assertEquals(dayStart(at("2027-01-03T05:00:00.000Z"), almaty), days.last())
        assertEquals("February that begins on Monday", 28, monthDays(monthStart(at("2027-02-10T00:00:00.000Z"), almaty), 1, almaty).size)
        assertEquals("a week from Sunday", dayStart(at("2026-11-29T05:00:00.000Z"), almaty), monthDays(month, 0, almaty).first())
        val berlin = TimeZone.getTimeZone("Europe/Berlin")
        assertEquals("a day of 23 hours is still one day", 23 * 3_600_000L, dayPlus(dayStart(at("2027-03-28T10:00:00.000Z"), berlin), 1, berlin) - dayStart(at("2027-03-28T10:00:00.000Z"), berlin))
    }
    @Test fun eventsStandOnTheirDays() {
        val events = readEvents(JSONArray("""[
            {"id":"a","title":"Ночь","startsAt":"2026-12-31T17:00:00.000Z","endsAt":"2026-12-31T21:00:00.000Z","tz":"Asia/Almaty","allDay":false,"rrule":null},
            {"id":"b","title":"Праздник","startsAt":"2026-12-31T21:00:00.000Z","endsAt":"2027-01-01T21:00:00.000Z","tz":"Europe/Moscow","allDay":true,"rrule":"FREQ=YEARLY"},
            {"id":"","title":"x","startsAt":"2026-12-31T17:00:00.000Z","endsAt":"2026-12-31T21:00:00.000Z"},{"id":"c","title":"x","startsAt":"2026-12-31T17:00:00.000Z","endsAt":"2026-12-31T17:00:00.000Z"}]"""))
        assertEquals(listOf("b", "a"), events.map { it.id })
        val old = dayStart(at("2026-12-31T10:00:00.000Z"), almaty); val new = dayPlus(old, 1, almaty)
        assertEquals(listOf("a"), onDay(events, old, almaty).map { it.id })
        assertEquals("a holiday of Moscow is on the same date in Almaty, and the night goes on", listOf("b", "a"), onDay(events, new, almaty).map { it.id })
        assertTrue(onDay(events, dayPlus(new, 1, almaty), almaty).isEmpty())
        assertEquals("FREQ=YEARLY", events[0].rule); assertNull(events[1].rule)
    }
    @Test fun freeHoursAreHoursOfADay() {
        val day = dayStart(at("2026-12-31T10:00:00.000Z"), almaty); val hour = 3_600_000L
        val gaps = listOf(day..day + 10 * hour, day + 11 * hour..day + 11 * hour + 1_800_000, day + 20 * hour..day + 24 * hour)
        assertEquals(listOf(day + 8 * hour..day + 10 * hour, day + 20 * hour..day + 22 * hour), awake(gaps, day, 0, 60, almaty))
        assertEquals("what has passed is not free any more", listOf(day + 20 * hour..day + 22 * hour), awake(gaps, day, day + 12 * hour, 60, almaty))
        assertEquals(day + 9 * hour, freshDraft(day, day - hour, 15, almaty).start); assertEquals(day + 13 * hour, freshDraft(day, day + 12 * hour + 1_900_000, 15, almaty).start)
    }
    @Test fun theCalendarOpensInTheApp() {
        assertEquals(ChatPlace.Inner("calendar"), chatPlace("https://vvvion.space/?place=services&svc=calendar"))
        assertEquals(ChatPlace.Inner("calendar", item = "abc_1"), chatPlace("/?place=services&svc=calendar&event=abc_1"))
        assertNull(chatPlace("/?place=services&svc=calendar&other=1"))
    }
    @Test fun whatMerelyHappenedIsNotAFailure() = assertEquals("exoRetry 8, renderKilled 1", diagTroubles(JSONObject().put("counters", JSONObject().put("bundleMiss", 3511).put("exoRetry", 8).put("renderKilled", 1).put("dlOk", 4)).toString()))
}
