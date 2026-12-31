package space.vvvion.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One door for what the server tells, whichever way it came: over Google or over the app's own connection. */
internal object Notices {
    @JvmStatic fun receive(context: Context, data: Map<String, String>, title: String?, body: String?) {
        val app = context.applicationContext
        val call = data["call"]
        when (data["kind"]) {
            "call" -> { if (call != null) CallCenter.pushed(app, call, data["url"].orEmpty().removePrefix("/messages/"), data["title"].orEmpty(), data["icon"], data["video"] == "1"); return }
            "ping" -> { GooglePush.heard(app); return }
            // Read on another device.
            "read" -> { AppNotifier.cancel(app, data["id"].orEmpty()); Deck.touch(app, Deck.TALKS); return }
            "call_over" -> { if (call != null) CallCenter.silence(app, call); return }
        }
        if (!GooglePush.first(app, data["n"])) return
        val spec = NotifySpec.fromMap(data, title, body)
        if (spec.channel == AppNotifier.CH_MESSAGES) Deck.touch(app, Deck.TALKS) else if (spec.channel == AppNotifier.CH_MONEY) Deck.touch(app, Deck.MONEY)
        // A check asked for in the settings shows itself in every case.
        if (data["test"] != "1") {
            if (MainActivity.isForeground()) { MainActivity.ui { Banners.notice(spec) }; return }
            if (!showsAway(data["seen"] == "1", spec.channel, MainActivity.sinceFront())) return
        }
        // Quiet hours: it waits in the shade without a sound and a pop-up.
        spec.hush = data["quiet"] == "1"
        AppNotifier.show(app, spec)
    }
    fun missing(context: Context) = !AppNotifier.canNotify(context)
}

/**
 * Whether a notice is shown while the app is closed. [seen]: the server thinks the person is on the site now. The page inside this very app
 * counts as the site for half a minute after it was left, so that mark says nothing right after it; and a message always comes.
 */
internal fun showsAway(seen: Boolean, channel: String, sinceFront: Long) = !seen || channel == AppNotifier.CH_MESSAGES || channel == AppNotifier.CH_SECURITY || sinceFront in 0..60_000

/**
 * The app's own line for notifications: one quiet connection that the server writes into. While the app is open it always listens, and the
 * notices appear on top. In the background it goes on in [NoticeService] when notifications of Google cannot come to this phone.
 */
internal object NoticeLine {
    private const val PREFS = "notices"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null
    private var front = false
    private var held = false
    @Volatile var linked = false; private set
    private var network: ConnectivityManager.NetworkCallback? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    /** null: the app decides itself. */
    fun wish(context: Context): Boolean? = prefs(context).let { if (it.contains("always")) it.getBoolean("always", false) else null }
    fun wish(context: Context, on: Boolean) { prefs(context).edit().putBoolean("always", on).apply(); settle(context) }
    @JvmStatic fun needed(context: Context) = AppNotifier.canNotify(context) && (wish(context) ?: !GooglePush.works(context)) && BackendWire(context).signedIn()

    @JvmStatic fun front(context: Context, on: Boolean) { front = on; settle(context.applicationContext); if (on) GooglePush.settle(context, false) }
    fun held(context: Context, on: Boolean) { held = on; settle(context.applicationContext) }
    /** Something changed (the network, the clock): try at once and do not wait out the pause. */
    fun kick() { wake.trySend(Unit) }
    @Volatile private var talk: okhttp3.Call? = null
    @Volatile private var heardAt = 0L
    /** A line that is silent longer than the server ever is does not exist any more, whatever the phone thinks. */
    fun check() { if (linked && SystemClock.elapsedRealtime() - heardAt > SILENCE_MS) drop(); kick() }
    private fun drop() { linked = false; try { talk?.cancel() } catch (_: RuntimeException) { } }
    private const val SILENCE_MS = 105_000L

    fun settle(context: Context) {
        val app = context.applicationContext
        if (needed(app)) { if (front) NoticeService.start(app) } else if (held) NoticeService.stop(app)
        if (front || held) { if (job?.isActive != true) job = scope.launch { run(app) } else check() } else { job?.cancel(); job = null; linked = false }
        watch(app, front || held)
    }
    private fun watch(app: Context, on: Boolean) {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return
        if (on == (network != null)) return
        if (on) { val next = object : ConnectivityManager.NetworkCallback() {
            private var now: Network? = null
            // Another network: the old connection hangs in the air and would be missed only after minutes.
            override fun onAvailable(net: Network) { if (now != null && now != net) drop(); now = net; kick() }
            override fun onLost(net: Network) { if (now == net) { now = null; drop() } }
        }; try { manager.registerDefaultNetworkCallback(next); network = next } catch (_: RuntimeException) { } }
        else { network?.let { try { manager.unregisterNetworkCallback(it) } catch (_: RuntimeException) { } }; network = null }
    }

    private suspend fun run(app: Context) {
        val wire = BackendWire(app)
        // Longer than the pause between the beats of the server.
        val client = wire.http.newBuilder().readTimeout(SILENCE_MS, TimeUnit.MILLISECONDS).callTimeout(0, TimeUnit.SECONDS).build()
        var tired = 0
        while (scope.isActive) {
            if (!wire.signedIn()) { linked = false; withTimeoutOrNull(60_000) { wake.receive() }; continue }
            val began = SystemClock.elapsedRealtime()
            val status = listen(app, wire, client)
            linked = false
            // An older server has no such line.
            if (status == 404) return
            tired = if (SystemClock.elapsedRealtime() - began > 30_000) 0 else minOf(tired + 1, 6)
            val pause = if (status == 401 || status == 403) 300_000L else if (tired == 0) 300L else 1_500L shl tired
            withTimeoutOrNull(pause) { wake.receive() }
        }
    }
    private fun mark(wire: BackendWire) = "after:" + wire.who().hashCode()
    private suspend fun listen(app: Context, wire: BackendWire, client: okhttp3.OkHttpClient): Int {
        val key = mark(wire)
        val after = prefs(app).getString(key, "").orEmpty()
        val asked = wire.stream("/notices?tz=" + escape(java.util.TimeZone.getDefault().id) + if (after.isEmpty()) "" else "&after=$after")
        val call = client.newCall(asked)
        talk = call
        return try {
            runInterruptible(Dispatchers.IO) {
                call.execute().use { answer ->
                    if (!answer.isSuccessful) return@use answer.code
                    val source = answer.body?.source() ?: return@use 0
                    val frames = EventReader()
                    linked = true
                    heardAt = SystemClock.elapsedRealtime()
                    while (true) { val line = source.readUtf8Line() ?: break; heardAt = SystemClock.elapsedRealtime(); val event = frames.line(line) ?: continue; hear(app, key, event) }
                    200
                }
            }
        } catch (_: IOException) { 0 } finally { call.cancel() }
    }
    private fun hear(app: Context, key: String, event: ServerEvent) {
        val row = try { JSONObject(event.data) } catch (_: JSONException) { return }
        if (event.id.isNotEmpty()) prefs(app).edit().putString(key, event.id).apply()
        if (event.name == "hello") return
        if (event.name != "notice") return
        // The phone may fall asleep again before the notification is drawn.
        val lock = app.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vvvion:notice")
        try { lock?.acquire(6_000) } catch (_: RuntimeException) { }
        val data = HashMap<String, String>()
        for (name in row.keys()) data[name] = row.optString(name)
        Notices.receive(app, data, null, null)
    }
}

/** Keeps the line while the app is not on the screen. Its own notification is silent and can be folded away in the settings of Android. */
class NoticeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING) else startForeground(ID, note())
        } catch (_: RuntimeException) { stopSelf(); return START_NOT_STICKY }
        if (!NoticeLine.needed(this)) { stopSelf(); return START_NOT_STICKY }
        NoticeLine.held(this, true)
        arm(this)
        return START_STICKY
    }
    override fun onDestroy() { NoticeLine.held(this, false); super.onDestroy() }

    private fun note(): Notification {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(CHANNEL, tr("Связь для уведомлений", "Line for notifications", "Хабарландыру байланысы"), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 77, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this).setPriority(Notification.PRIORITY_MIN))
            .setSmallIcon(R.drawable.ic_stat_logo).setColor(AppNotifier.ACCENT).setContentTitle(tr("Уведомления включены", "Notifications are on", "Хабарландырулар қосулы"))
            .setContentText(tr("Сообщения и звонки приходят сразу", "Messages and calls come at once", "Хабарлар мен қоңыраулар бірден келеді")).setContentIntent(open).setOngoing(true).setShowWhen(false).build()
    }

    companion object {
        private const val ID = 7407
        private const val CHANNEL = "notice_line"
        fun start(context: Context) { try { if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(Intent(context, NoticeService::class.java)) else context.startService(Intent(context, NoticeService::class.java)) } catch (_: RuntimeException) { } }
        fun stop(context: Context) { context.stopService(Intent(context, NoticeService::class.java)); alarm(context)?.let { context.getSystemService(AlarmManager::class.java)?.cancel(it) } }
        private fun alarm(context: Context) = PendingIntent.getBroadcast(context, 78, Intent(context, NoticeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        /** A sleeping phone cuts connections: a rare alarm looks whether the line is alive. */
        internal fun arm(context: Context) { context.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 15 * 60_000L, alarm(context)) }
    }
}

/** After a restart of the phone, an update of the app and every quarter of an hour. */
class NoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(null, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        if (!NoticeLine.needed(context)) return
        val wait = goAsync()
        NoticeService.start(context)
        NoticeLine.check()
        NoticeService.arm(context)
        CoroutineScope(Dispatchers.Default).launch { delay(8_000); wait.finish() }
    }
}
