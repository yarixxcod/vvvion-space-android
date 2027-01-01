package space.vvvion.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** An alarm clock or a timer: the same as src/lib/alarm/alarm.ts of the site. [days]: bits from Monday (1) to Sunday (64), 0 is once, on [day]. */
internal data class Alarm(
    val id: String, val timer: Boolean = false, val hour: Int = 7, val minute: Int = 0, val days: Int = 0, val day: String? = null, val seconds: Int = 0, /** When a running timer is over; 0 while it stands. */ val endsAt: Long = 0,
    val label: String = "", val sound: String = "dawn", val buzz: Boolean = true, val rising: Boolean = true, val snooze: Int = 10, val on: Boolean = true,
)
internal val ALARM_SOUNDS = listOf("dawn", "bell", "pulse", "birds")
internal fun readAlarm(row: JSONObject): Alarm? { val id = row.optString("id"); return if (id.isEmpty()) null else Alarm(id, row.optString("kind") == "timer", row.optInt("hour"), row.optInt("minute"), row.optInt("days"), row.text("day"), row.optInt("seconds"),
    serverTime(row.optString("endsAt")), row.optString("label"), row.optString("sound", "dawn").takeIf { it in ALARM_SOUNDS } ?: "dawn", row.optBoolean("buzz", true), row.optBoolean("rising", true), row.optInt("snooze", 10).coerceIn(1, 30), row.optBoolean("on", true)) }
internal fun readAlarms(rows: JSONArray?): List<Alarm> = rows.each(::readAlarm)
internal fun writeAlarm(row: Alarm): JSONObject = JSONObject().put("id", row.id).put("kind", if (row.timer) "timer" else "alarm").put("hour", row.hour).put("minute", row.minute).put("days", row.days).put("day", row.day ?: JSONObject.NULL).put("seconds", row.seconds)
    .put("endsAt", if (row.endsAt > 0) NativeCalendarContract.iso(row.endsAt) else JSONObject.NULL).put("label", row.label).put("sound", row.sound).put("buzz", row.buzz).put("rising", row.rising).put("snooze", row.snooze).put("on", row.on)

private fun wall(at: Long, zone: TimeZone) = Calendar.getInstance(zone, Locale.ROOT).apply { timeInMillis = at }
/** This hour and minute on a day [step] days after the one of [now]. */
private fun moment(now: Long, step: Int, hour: Int, minute: Int, zone: TimeZone) = wall(now, zone).apply { add(Calendar.DATE, step); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
/** The day an alarm that rings once belongs to: today if the time is still ahead, otherwise tomorrow. */
internal fun onceDay(hour: Int, minute: Int, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val at = moment(now, 0, hour, minute, zone).let { if (it.timeInMillis > now) it else moment(now, 1, hour, minute, zone) }
    return "%04d-%02d-%02d".format(Locale.ROOT, at.get(Calendar.YEAR), at.get(Calendar.MONTH) + 1, at.get(Calendar.DAY_OF_MONTH))
}
/** The next moment it rings, or 0. */
internal fun nextRing(row: Alarm, now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
    if (!row.on) return 0
    if (row.timer) return if (row.endsAt > now) row.endsAt else 0
    if (row.days == 0) {
        val (y, m, d) = row.day?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 } ?: return 0
        val at = Calendar.getInstance(zone, Locale.ROOT).apply { clear(); set(y, m - 1, d, row.hour, row.minute) }.timeInMillis
        return if (at > now) at else 0
    }
    for (step in 0..7) {
        val at = moment(now, step, row.hour, row.minute, zone)
        // Sunday is 1 in Java and the last bit here.
        if (row.days and (1 shl ((at.get(Calendar.DAY_OF_WEEK) + 5) % 7)) != 0 && at.timeInMillis > now) return at.timeInMillis
    }
    return 0
}
internal fun alarmClock(row: Alarm) = "%02d:%02d".format(Locale.ROOT, row.hour, row.minute)
internal fun timerClock(seconds: Long): String { val all = seconds.coerceAtLeast(0); return if (all >= 3600) "%d:%02d:%02d".format(Locale.ROOT, all / 3600, all / 60 % 60, all % 60) else "%02d:%02d".format(Locale.ROOT, all / 60, all % 60) }
internal fun timerLeft(row: Alarm, now: Long) = (row.endsAt - now + 999) / 1_000
internal fun weekdays() = listOf(tr("пн", "Mo", "дс"), tr("вт", "Tu", "сс"), tr("ср", "We", "ср"), tr("чт", "Th", "бс"), tr("пт", "Fr", "жм"), tr("сб", "Sa", "сн"), tr("вс", "Su", "жс"))
internal fun daysName(row: Alarm): String = when (row.days) { 0 -> tr("Один раз", "Once", "Бір рет"); 127 -> tr("Каждый день", "Every day", "Күн сайын"); 31 -> tr("По будням", "On weekdays", "Жұмыс күндері"); 96 -> tr("По выходным", "At weekends", "Демалыс күндері")
    else -> weekdays().filterIndexed { at, _ -> row.days and (1 shl at) != 0 }.joinToString(" ") }
internal fun soundName(id: String) = when (id) { "bell" -> tr("Звонок", "Bell", "Қоңырау"); "pulse" -> tr("Сигнал", "Signal", "Сигнал"); "birds" -> tr("Птицы", "Birds", "Құстар"); else -> tr("Рассвет", "Dawn", "Таң") }
/** "через 7 ч 20 мин". */
internal fun untilWords(ms: Long): String { val minutes = ((ms + 59_999) / 60_000).coerceAtLeast(1); val days = minutes / 1440; val hours = minutes % 1440 / 60; val rest = minutes % 60
    return listOfNotNull(if (days > 0) tr("$days дн.", "$days d", "$days күн") else null, if (hours > 0) tr("$hours ч", "$hours h", "$hours сағ") else null, if (rest > 0 && days == 0L) tr("$rest мин", "$rest min", "$rest мин") else null).joinToString(" ") }

/** What has changed here and has not reached the server yet. A newer word about the same alarm takes the place of the older one. */
internal fun queued(before: List<JSONObject>, next: JSONObject): List<JSONObject> = before.filter { it.optString("id") != next.optString("id") || next.optString("action") == "alarm-quiet" } + next
