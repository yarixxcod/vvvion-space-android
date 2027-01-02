package space.vvvion.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.TimeZone

/**
 * The alarms of the account on this phone. They are kept here and given to Android as real alarms, so they ring without a network and with the app closed.
 * A change is made here at once and told to the server as soon as it answers; what the agent or the site has set comes with a silent push or at the next opening.
 */
internal object AlarmBook {
    private const val PREFS = "alarms"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val turn = Mutex()
    var rows by mutableStateOf<List<Alarm>>(emptyList()); private set
    /** Put off by hand: when it rings again. */
    var later by mutableStateOf<Map<String, Long>>(emptyMap()); private set
    private var todo: List<JSONObject> = emptyList()
    /** What Android was asked to wake us for. */
    private var armed: Map<String, Long> = emptyMap()
    private var awake = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun moments(text: String?): Map<String, Long> = try { JSONObject(text ?: "{}").let { all -> all.keys().asSequence().associateWith { all.optLong(it) } } } catch (_: JSONException) { emptyMap() }
    private fun list(text: String?): JSONArray = try { JSONArray(text ?: "[]") } catch (_: JSONException) { JSONArray() }
    @Synchronized fun wake(context: Context) {
        if (awake) return
        awake = true
        val prefs = prefs(context)
        rows = readAlarms(list(prefs.getString("rows", null))); later = moments(prefs.getString("later", null)); armed = moments(prefs.getString("armed", null)); todo = list(prefs.getString("todo", null)).each { it }
    }
    private fun keep(context: Context) = prefs(context).edit().putString("rows", JSONArray(rows.map(::writeAlarm)).toString()).putString("later", JSONObject(later).toString()).putString("armed", JSONObject(armed).toString()).putString("todo", JSONArray(todo).toString()).apply()

    // ---------- Android ----------

    private fun door(context: Context, id: String) = PendingIntent.getBroadcast(context, 0, Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.RING).setData(Uri.parse("vvalarm://" + Uri.encode(id))).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun screen(context: Context) = PendingIntent.getActivity(context, 4201, Intent(Intent.ACTION_VIEW, Uri.parse("$SITE/?place=services&svc=alarm"), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    /** Every alarm gets its next moment. What should have rung while the phone was off is told about. */
    @Synchronized fun arm(context: Context) {
        val app = context.applicationContext
        wake(app)
        val manager = app.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        later = later.filter { (id, at) -> at > now && rows.any { it.id == id } }
        // Due at this very moment and not delivered yet: it is not taken away from under the hand of Android.
        val due = armed.filter { (id, at) -> at in now - 90_000..now && rows.any { it.id == id } }
        val next = rows.associate { row -> row.id to if (row.id in due) now + 1_000 else later[row.id] ?: nextRing(row, now) }.filterValues { it > 0 }
        for ((id, at) in armed) if (at < now - 90_000) rows.firstOrNull { it.id == id }?.let { row ->
            AlarmNotes.missed(app, row, at)
            if (!next.containsKey(id)) over(row)
        }
        for (id in armed.keys - next.keys) manager.cancel(door(app, id))
        for ((id, at) in next) {
            val ring = door(app, id)
            try { manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, screen(app)), ring) }
            // Android 12 lets the person take the exact alarms away: better late than never.
            catch (_: SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, ring) }
        }
        armed = next
        keep(app)
    }
    /** Changed by the person at the very moment it was due: the old ring is called off, only the new time counts. */
    private fun unset(context: Context, id: String) { if (id in armed) { context.applicationContext.let { it.getSystemService(AlarmManager::class.java)?.cancel(door(it, id)) }; armed = armed - id } }
    fun exact(context: Context) = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() != false

    /** It is time: what rings once goes off. Null: this alarm is gone. */
    @Synchronized fun ring(context: Context, id: String): Alarm? {
        wake(context)
        val row = rows.firstOrNull { it.id == id }
        armed = armed - id; later = later - id
        if (row != null) over(row)
        arm(context)
        return row
    }
    private fun over(row: Alarm) {
        if (!row.timer && row.days != 0) return
        rows = rows.map { if (it.id == row.id) it.copy(on = false, endsAt = 0) else it }
        todo = queued(todo, JSONObject().put("action", "alarm-quiet").put("quiet", true).put("id", row.id))
    }
    @Synchronized fun snooze(context: Context, row: Alarm, minutes: Int) { wake(context); if (rows.none { it.id == row.id }) return; later = later + (row.id to System.currentTimeMillis() + minutes * 60_000L); arm(context) }

    // ---------- changes ----------

    fun save(context: Context, row: Alarm) {
        synchronized(this) {
            // Before any change: what lies on the phone would otherwise be read over it.
            wake(context)
            val now = System.currentTimeMillis()
            val ready = if (row.timer) row.copy(endsAt = if (row.on) now + row.seconds * 1_000L else 0) else if (row.days != 0) row.copy(day = null) else if (row.day != null && nextRing(row.copy(on = true), now) > 0) row else row.copy(day = onceDay(row.hour, row.minute, now))
            rows = (rows.filter { it.id != row.id } + ready).sortedWith(compareBy({ it.timer }, { it.hour }, { it.minute }))
            later = later - row.id; unset(context, row.id)
            todo = queued(todo, writeAlarm(ready).put("action", "alarm-save").put("tz", TimeZone.getDefault().id))
            arm(context)
        }
        pull(context)
    }
    fun drop(context: Context, id: String) {
        synchronized(this) { wake(context); rows = rows.filter { it.id != id }; later = later - id; unset(context, id); todo = queued(todo, JSONObject().put("action", "alarm-drop").put("id", id)); arm(context) }
        pull(context)
    }
    /** The next ring after "later" is not wanted any more. */
    fun calm(context: Context, id: String) { synchronized(this) { wake(context); later = later - id; unset(context, id); arm(context) } }

    // ---------- the server ----------

    fun pull(context: Context) { val app = context.applicationContext; scope.launch { sync(app) } }
    /** From a push: the process may be put to sleep right after it, so the answer is waited for here. */
    fun hear(context: Context) { val app = context.applicationContext; if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) pull(app) else runBlocking { withTimeoutOrNull(9_000) { sync(app) } } }
    suspend fun sync(app: Context, wire: ChatWire = CallCenter.wire(app)) {
        wake(app)
        if (!wire.signedIn()) return
        turn.withLock {
            try {
                while (true) {
                    val first = synchronized(this) { todo.firstOrNull() } ?: break
                    try { wire.post("/calendar", first) }
                    catch (error: WireError) { if (error.passing || error.status == 401) return; if (first.optString("action") == "alarm-save" && error.message != null) scope.launch { app.toast(error.message.orEmpty()) } }
                    synchronized(this) { todo = todo.filter { it !== first }; keep(app) }
                }
                val answer = wire.get("/calendar?what=alarms")
                // A server without alarms: they live on this phone alone.
                if (!answer.has("alarms")) return
                synchronized(this) { if (todo.isEmpty()) { rows = readAlarms(answer.optJSONArray("alarms")); arm(app) } }
            } catch (_: WireError) { }
        }
    }
    /** The alarms of one person do not ring for another one who has signed in here. */
    @Synchronized fun belongs(context: Context, owner: String) { val had = prefs(context).getString("owner", "").orEmpty(); if (had == owner) return; if (had.isNotEmpty()) wipe(context); prefs(context).edit().putString("owner", owner).apply() }
    /** Another person, or none: nobody wakes up by the alarms of the one before. */
    @Synchronized fun wipe(context: Context) { wake(context); AlarmService.stop(context); rows = emptyList(); later = emptyMap(); todo = emptyList(); arm(context); prefs(context).edit().clear().apply() }

    // ---------- the stopwatch ----------

    /** When it was started by the clock of the phone since its start; 0 while it stands. */
    var since by mutableStateOf(0L)
    var before by mutableStateOf(0L)
    var laps by mutableStateOf<List<Long>>(emptyList())
}
