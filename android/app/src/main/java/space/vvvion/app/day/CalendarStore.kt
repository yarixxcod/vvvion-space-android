package space.vvvion.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** One happening of an event: a day of a series is one too. [start] and [end] are moments; of a whole-day event only the dates matter. */
internal data class CalEvent(val id: String, val title: String, val start: Long, val end: Long, val whole: Boolean, val place: String, val notes: String, val rule: String?, val color: String, val zone: String)
internal data class CalDraft(
    val id: String = "", val title: String = "", val start: Long, val end: Long, val whole: Boolean = false, val place: String = "", val notes: String = "", val rule: String? = null, val color: String = "",
    /** Minutes before; -1 none. */ val remind: Int = 15, /** The day of a series that was opened; 0 for a new event. */ val occurrence: Long = 0, val series: Boolean = false,
)

internal fun readEvents(rows: JSONArray?): List<CalEvent> = rows.each { row -> val start = serverTime(row.optString("startsAt")); val end = serverTime(row.optString("endsAt")); val id = row.optString("id")
    if (id.isEmpty() || start <= 0 || end <= start) null else CalEvent(id, row.optString("title"), start, end, row.optBoolean("allDay"), row.text("location").orEmpty(), row.text("notes").orEmpty(), row.text("rrule"), row.text("color").orEmpty(), row.optString("tz")) }.sortedWith(compareBy({ !it.whole }, { it.start }))

// ---------- days ----------

private fun calendarOf(at: Long, zone: TimeZone) = Calendar.getInstance(zone, Locale.ROOT).apply { timeInMillis = at }
/** Midnight of the day this moment belongs to. */
internal fun dayStart(at: Long, zone: TimeZone = TimeZone.getDefault()): Long = calendarOf(at, zone).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
/** Days are added by the calendar and not by 24 hours: one of them may have 23 or 25. */
internal fun dayPlus(at: Long, days: Int, zone: TimeZone = TimeZone.getDefault()): Long = calendarOf(at, zone).apply { add(Calendar.DATE, days) }.timeInMillis
internal fun monthStart(at: Long, zone: TimeZone = TimeZone.getDefault()): Long = calendarOf(dayStart(at, zone), zone).apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
internal fun monthPlus(at: Long, months: Int, zone: TimeZone = TimeZone.getDefault()): Long = calendarOf(monthStart(at, zone), zone).apply { add(Calendar.MONTH, months) }.timeInMillis
/** The whole weeks a month stands in: 28 to 42 days. [first]: 1 when a week begins on Monday, 0 on Sunday. */
internal fun monthDays(month: Long, first: Int = 1, zone: TimeZone = TimeZone.getDefault()): List<Long> {
    val day = calendarOf(month, zone).get(Calendar.DAY_OF_WEEK) - 1 // Sunday is 0
    val before = (day - first + 7) % 7
    val from = dayPlus(month, -before, zone); val next = monthPlus(month, 1, zone)
    return generateSequence(0) { it + 7 }.takeWhile { dayPlus(from, it, zone) < next }.flatMap { week -> (0..6).map { dayPlus(from, week + it, zone) } }.toList()
}
/** The same date in another zone: a holiday of the 1st of January is on the 1st wherever the phone is. */
private fun sameDate(at: Long, from: TimeZone, to: TimeZone): Long { val was = calendarOf(at, from); return calendarOf(0, to).apply { clear(); set(was.get(Calendar.YEAR), was.get(Calendar.MONTH), was.get(Calendar.DAY_OF_MONTH)) }.timeInMillis }
/** The first day of an event and the day after its last one, by the clock of the phone. */
internal fun CalEvent.days(here: TimeZone = TimeZone.getDefault()): LongRange {
    if (!whole) return dayStart(start, here)..dayStart(end - 1, here)
    val own = if (zone.isEmpty()) here else TimeZone.getTimeZone(zone)
    return sameDate(start, own, here)..sameDate(end - 1, own, here)
}
internal fun onDay(events: List<CalEvent>, day: Long, zone: TimeZone = TimeZone.getDefault()): List<CalEvent> = events.filter { day in it.days(zone) }

/** The rules a person picks from; anything else stays as it was made on the site. */
internal val REPEATS = listOf("", "FREQ=DAILY", "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", "FREQ=WEEKLY", "FREQ=MONTHLY", "FREQ=YEARLY")
internal val REMINDERS = listOf(-1, 0, 10, 30, 60, 1440)
/** A free hour begins with the next whole half of an hour, and at nine for another day. */
internal fun freshDraft(day: Long, now: Long, remind: Int, zone: TimeZone = TimeZone.getDefault()): CalDraft {
    val start = if (dayStart(now, zone) == day) (now / 1_800_000 + 1) * 1_800_000 else calendarOf(day, zone).apply { set(Calendar.HOUR_OF_DAY, 9) }.timeInMillis
    return CalDraft(start = start, end = start + 3_600_000, remind = remind)
}
/** Windows of a day a person is awake in: a gap at three in the morning helps nobody. */
internal fun awake(windows: List<LongRange>, day: Long, now: Long, minutes: Int, zone: TimeZone = TimeZone.getDefault()): List<LongRange> {
    val from = maxOf(calendarOf(day, zone).apply { set(Calendar.HOUR_OF_DAY, 8) }.timeInMillis, now); val to = calendarOf(day, zone).apply { set(Calendar.HOUR_OF_DAY, 22) }.timeInMillis
    return windows.mapNotNull { val a = maxOf(it.first, from); val b = minOf(it.last, to); if (b - a >= minutes * 60_000L) a..b else null }
}

/** The calendar of the account: the same events as on the site, from the agent and from the bot. */
internal class CalendarStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("calendar", Context.MODE_PRIVATE)
    var month by mutableStateOf(monthStart(System.currentTimeMillis())); private set
    var day by mutableStateOf(dayStart(System.currentTimeMillis()))
    var events by mutableStateOf<List<CalEvent>?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    /** A server without this answer: the page of the site shows the calendar. */
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var first by mutableIntStateOf(prefs.getInt("first", 1)); private set
    var remind by mutableIntStateOf(prefs.getInt("remind", 15)); private set
    /** The event a notification or a link leads to. */
    var wanted by mutableStateOf<String?>(null)
    private val known = HashMap<Long, List<CalEvent>>()

    fun turn(by: Int) { month = monthPlus(month, by); val now = System.currentTimeMillis(); day = if (monthStart(now) == month) dayStart(now) else month; events = known[month]; scope.launch { load() } }
    fun today() { val now = System.currentTimeMillis(); month = monthStart(now); day = dayStart(now); events = known[month]; scope.launch { load() } }
    fun pick(at: Long) { day = at; if (monthStart(at) != month) { month = monthStart(at); events = known[month]; scope.launch { load() } } }

    suspend fun load() {
        val asked = month
        val days = monthDays(asked, first)
        if (events == null) events = known[asked] ?: prefs.getString("month", null)?.takeIf { prefs.getLong("at", 0) == asked }?.let { try { readEvents(JSONArray(it)) } catch (_: JSONException) { null } }
        try {
            val row = wire.get("/calendar?from=${escape(NativeCalendarContract.iso(days.first()))}&to=${escape(NativeCalendarContract.iso(dayPlus(days.last(), 1)))}")
            val next = readEvents(row.optJSONArray("events"))
            known[asked] = next
            row.optJSONObject("prefs")?.let { first = it.optInt("week", 1); remind = it.optInt("reminder", 15) }
            if (asked == month) { events = next; problem = null }
            // This month is seen at once the next time, and without a network too.
            if (asked == monthStart(System.currentTimeMillis())) prefs.edit().putLong("at", asked).putString("month", row.optJSONArray("events")?.toString()?.takeIf { it.length < 300_000 }).putInt("first", first).putInt("remind", remind).apply()
            missing = false
        } catch (error: WireError) { if (error.status == 404) missing = true; if (asked == month) problem = error.message }
    }
    private suspend fun again() { known.clear(); load() }

    /** The event with its reminders: the list does not carry them. */
    suspend fun open(id: String, occurrence: CalEvent?): CalDraft? = try {
        val row = wire.get("/calendar?event=" + escape(id)).optJSONObject("event")
        if (row == null) null else {
            val start = occurrence?.start ?: serverTime(row.optString("startsAt")); val end = occurrence?.end ?: serverTime(row.optString("endsAt"))
            val bells = row.optJSONArray("reminders").each { it.optInt("minutesBefore", -1) }
            CalDraft(id, row.optString("title"), start, end, row.optBoolean("allDay"), row.text("location").orEmpty(), row.text("notes").orEmpty(), row.text("rrule"), row.text("color").orEmpty(), bells.firstOrNull() ?: -1, start, row.text("rrule") != null)
        }
    } catch (error: WireError) { context.toast(error.message.orEmpty()); null }
    suspend fun understand(phrase: String): CalDraft? = try {
        val row = wire.post("/calendar", body("action" to "parse", "phrase" to phrase, "tz" to TimeZone.getDefault().id)).optJSONObject("draft")
        val start = serverTime(row?.optString("startsAt").orEmpty()); val end = serverTime(row?.optString("endsAt").orEmpty())
        if (row == null || start <= 0 || end <= start) null else CalDraft(title = row.optString("title"), start = start, end = end, whole = row.optBoolean("allDay"), rule = row.text("rrule"), remind = remind)
    } catch (error: WireError) { context.toast(error.message.orEmpty()); null }
    suspend fun free(at: Long, minutes: Int): List<LongRange>? = try {
        wire.get("/calendar?free=1&minutes=$minutes&from=${escape(NativeCalendarContract.iso(at))}&to=${escape(NativeCalendarContract.iso(dayPlus(at, 1)))}").optJSONArray("windows").each { serverTime(it.optString("startsAt"))..serverTime(it.optString("endsAt")) }.let { awake(it, at, System.currentTimeMillis(), minutes) }
    } catch (error: WireError) { context.toast(error.message.orEmpty()); null }

    /** [scope]: "this", "this_and_future" or "all" for a day of a series. */
    fun save(draft: CalDraft, which: String, done: () -> Unit) = act({
        val fresh = draft.id.isEmpty()
        val request = body("action" to if (fresh) "create" else "update", "title" to draft.title.trim(), "starts_at" to NativeCalendarContract.iso(draft.start), "ends_at" to NativeCalendarContract.iso(draft.end), "all_day" to draft.whole,
            "location" to draft.place.trim(), "notes" to draft.notes.trim(), "color" to draft.color.ifEmpty { null }, "reminders" to JSONArray().apply { if (draft.remind >= 0) put(JSONObject().put("minutes_before", draft.remind)) })
        if (fresh || draft.whole) request.put("tz", TimeZone.getDefault().id)
        if (which != "this") request.put("rrule", draft.rule ?: JSONObject.NULL)
        if (!fresh) { request.put("id", draft.id).put("scope", which); if (draft.occurrence > 0) request.put("occurrence_at", NativeCalendarContract.iso(draft.occurrence)) }
        val answer = wire.post("/calendar", request)
        if (!fresh) Reminders.cancel(context, NativeCalendarContract.reminderId(draft.id, draft.occurrence))
        bell(answer.optString("id"), draft)
    }, done)
    fun remove(draft: CalDraft, which: String, done: () -> Unit) = act({
        wire.post("/calendar", body("action" to "remove", "id" to draft.id, "scope" to which, "occurrence_at" to NativeCalendarContract.iso(draft.occurrence)))
        Reminders.cancel(context, NativeCalendarContract.reminderId(draft.id, draft.occurrence))
    }, done)
    private fun act(work: suspend () -> Unit, done: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch { try { work(); Buzz.done(context); done(); again() } catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()) } finally { busy = false } }
    }
    /** The phone reminds by itself too, so that a notice comes without a network; the one from the server has the same name and does not double it. */
    private fun bell(id: String, draft: CalDraft) {
        if (draft.remind < 0 || !NativeCalendarContract.eventId(id)) return
        val at = draft.start - draft.remind * 60_000L; val name = NativeCalendarContract.reminderId(id, draft.start)
        if (at <= System.currentTimeMillis() || !ReminderPolicy.validId(name)) return
        Reminders.schedule(context, JSONObject().put("id", name).put("at", at).put("title", draft.title.trim()).put("channel", AppNotifier.CH_CALENDAR).put("url", NativeCalendarContract.WEB + "&event=" + id).toString())
    }
}
