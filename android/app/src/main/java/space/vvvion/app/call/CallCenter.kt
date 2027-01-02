package space.vvvion.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person as Caller
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

internal data class CallPeer(val id: String, val name: String, val image: String?)
internal data class CallInfo(val id: String, val roomId: String, val video: Boolean, val state: String, val reason: String?, val mine: Boolean, val peer: CallPeer)
internal fun readCall(row: JSONObject): CallInfo {
    val peer = row.optJSONObject("peer") ?: JSONObject()
    return CallInfo(row.optString("id"), row.optString("roomId"), row.optBoolean("video"), row.optString("state"), row.text("reason"), row.optBoolean("mine"), CallPeer(peer.optString("id"), peer.optString("name"), peer.text("image")))
}
/** The notification carries its call: Android may have closed the app while it was ringing. */
private fun writeCall(call: CallInfo) = JSONObject().put("id", call.id).put("roomId", call.roomId).put("video", call.video).put("state", call.state).put("mine", call.mine).put("peer", JSONObject().put("id", call.peer.id).put("name", call.peer.name).put("image", call.peer.image ?: JSONObject.NULL)).toString()
internal enum class CallPhase { INCOMING, DIALING, CONNECTING, TALKING, WEAK, OVER }
/** What the screen of a call shows. */
internal data class CallLook(
    val call: CallInfo, val phase: CallPhase, val microphone: Boolean = true, val camera: Boolean = false, val peerMicrophone: Boolean = true, val peerCamera: Boolean = false,
    /** When the talk began, by the clock that never jumps. */ val since: Long = 0, val loud: Boolean = false, val front: Boolean = true,
    /** What both sides compare aloud. */ val signs: List<ProofSign>? = null,
)

/** One call at a time for the whole app. It lives longer than any screen: the talk goes on while the person walks around the app. */
internal object CallCenter {
    const val EXTRA = "call"
    private const val WHOLE = "callWhole"
    private const val CHANNEL = "calls_1"
    private const val QUIET = "calls_now"
    const val NOTE = 4100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var look by mutableStateOf<CallLook?>(null); private set
    var line: CallLine? = null; private set
    private var wire: ChatWire? = null
    private var hearing: Job? = null
    private var ending: Job? = null
    private var ringing: Job? = null
    /** A call that has already ended here: a late notification must not ring again. */
    private var past = ""

    fun wire(context: Context): ChatWire = wire ?: BackendWire(context.applicationContext).also { wire = it }
    /** The screen previews and the tests put sample answers behind it. */
    fun pretend(sample: ChatWire, shown: CallLook?) { wire = sample; look = shown }
    fun device(context: Context): String {
        val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)
        return prefs.getString("callDevice", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("callDevice", it).apply() }
    }
    fun patch(change: CallLook.() -> CallLook) { look = look?.change() }
    val busy get() = look != null && look?.phase != CallPhase.OVER

    // ---------- a call from this phone ----------

    fun dial(context: Context, roomId: String, peerId: String, name: String, image: String?, video: Boolean) {
        val app = context.applicationContext
        if (busy) { open(context); return }
        ending?.cancel()
        look = CallLook(CallInfo("", roomId, video, "ringing", null, true, CallPeer(peerId, name, image)), CallPhase.DIALING, camera = video, loud = video)
        context.startActivity(screen(context).putExtra(EXTRA, "dial"))
    }
    fun begin(context: Context) {
        val now = look ?: return
        if (now.phase != CallPhase.DIALING || line != null) return
        val app = context.applicationContext
        val mine = CallLine(app, wire(app), scope, true, now.camera)
        line = mine
        CallService.start(app)
        scope.launch {
            try {
                val answer = wire(app).post("/calls", body("action" to "start", "roomId" to now.call.roomId, "video" to now.call.video, "device" to device(app)))
                val call = readCall(answer.getJSONObject("call"))
                if (mine.over) { hush(app, call.id); return@launch }
                patch { copy(call = call) }
                mine.id = call.id
                mine.mine = call.mine
                if (call.state == "ended") mine.finish(call.reason ?: "busy") else mine.follow(answer)
            } catch (error: WireError) { app.toast(error.message.orEmpty()); mine.finish("failed") }
            catch (_: org.json.JSONException) { mine.finish("failed") }
        }
    }
    private fun hush(app: Context, id: String) = scope.launch { try { wire(app).post("/calls", body("action" to "end", "id" to id, "device" to device(app))) } catch (_: WireError) { } }

    // ---------- a call to this phone ----------

    /** From the server through a notification: the app may have been closed. */
    fun pushed(context: Context, id: String, roomId: String, name: String, image: String?, video: Boolean) {
        val app = context.applicationContext
        scope.launch {
            if (id == past || busy) return@launch
            ring(app, CallInfo(id, roomId, video, "ringing", null, false, CallPeer("", name, image)))
            check(app, id)
        }
    }
    /** The call may have ended while the notification was on its way. */
    private suspend fun check(app: Context, id: String) {
        try { val now = wire(app).get("/calls").optJSONObject("call")?.let(::readCall); if (now?.id != id) silence(app, id) else if (look?.call?.id == id) patch { copy(call = now) } } catch (_: WireError) { }
    }
    /** A button of the notification opens the app that was closed meanwhile: the call is taken from the notification itself. */
    fun revive(context: Context, intent: Intent) {
        if (look != null) return
        val call = carried(intent) ?: return
        if (call.mine || call.id.isEmpty() || call.id == past) return
        val app = context.applicationContext
        look = CallLook(call, CallPhase.INCOMING, camera = call.video, peerCamera = call.video, loud = call.video)
        ringing?.cancel()
        ringing = scope.launch { launch { check(app, call.id) }; delay(47_000); silence(app, call.id) }
    }
    private fun carried(intent: Intent): CallInfo? = intent.getStringExtra(WHOLE)?.let { try { readCall(JSONObject(it)) } catch (_: org.json.JSONException) { null } }
    /** "Decline" or "End" in the notification. [done]: the server knows, or cannot be told. */
    fun refuse(context: Context, intent: Intent, done: () -> Unit) {
        val call = if (look == null) carried(intent) else null
        if (call == null) { hangUp(context); done(); return }
        val app = context.applicationContext
        past = call.id
        CallNotes.clear(app)
        hush(app, call.id).invokeOnCompletion { done() }
    }
    private fun ring(app: Context, call: CallInfo) {
        if (call.id == past || busy) return
        ending?.cancel()
        look = CallLook(call, CallPhase.INCOMING, camera = call.video, peerCamera = call.video, loud = call.video)
        CallNotes.incoming(app, call, null)
        ringing?.cancel()
        ringing = scope.launch {
            launch { CallNotes.face(app, wire(app), call.peer.image)?.let { if (look?.call?.id == call.id && look?.phase == CallPhase.INCOMING) CallNotes.incoming(app, call, it) } }
            delay(47_000)
            silence(app, call.id)
        }
        if (MainActivity.isForeground()) try { app.startActivity(screen(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: RuntimeException) { }
    }
    /** The other side gave up, or it was answered elsewhere. */
    fun silence(context: Context, id: String) {
        val app = context.applicationContext
        scope.launch {
            if (look?.call?.id != id || look?.phase != CallPhase.INCOMING) { if (look == null) CallNotes.clear(app); return@launch }
            ringing?.cancel()
            past = id
            CallNotes.clear(app)
            look = null
        }
    }
    /** [CallActivity] has the microphone by now. */
    fun answer(context: Context, video: Boolean) {
        val now = look ?: return
        if (now.phase != CallPhase.INCOMING || line != null) return
        val app = context.applicationContext
        ringing?.cancel()
        CallNotes.clear(app)
        patch { copy(phase = CallPhase.CONNECTING, camera = video, loud = video) }
        val mine = CallLine(app, wire(app), scope, false, video)
        mine.id = now.call.id
        line = mine
        CallService.start(app)
        scope.launch {
            try {
                val answer = wire(app).post("/calls", body("action" to "answer", "id" to now.call.id, "device" to device(app)))
                patch { copy(call = readCall(answer.getJSONObject("call"))) }
                if (!mine.over) mine.follow(answer)
            } catch (error: WireError) { app.toast(error.message.orEmpty()); mine.finish("failed") }
            catch (_: org.json.JSONException) { mine.finish("failed") }
        }
    }

    // ---------- the end ----------

    fun hangUp(context: Context) {
        val app = context.applicationContext
        val now = look ?: return
        ringing?.cancel()
        CallNotes.clear(app)
        past = now.call.id
        if (now.call.id.isNotEmpty()) hush(app, now.call.id)
        val talk = line
        if (talk != null) talk.finish("done") else look = null
    }
    /** [CallLine] calls it once, when everything it held is let go. */
    fun over(app: Context, reason: String) {
        line = null
        past = look?.call?.id.orEmpty()
        CallService.stop(app)
        CallNotes.clear(app)
        patch { copy(phase = CallPhase.OVER, call = call.copy(state = "ended", reason = call.reason ?: reason)) }
        ending?.cancel()
        ending = scope.launch { delay(if (reason == "failed" || reason == "elsewhere") 400 else 1_900); if (look?.phase == CallPhase.OVER) look = null }
    }

    // ---------- while the app is open ----------

    /** Hears a call at once, also where notifications of Google do not come. */
    fun listen(context: Context, on: Boolean) {
        if (on == (hearing?.isActive == true)) return
        hearing?.cancel()
        if (!on) return
        val app = context.applicationContext
        hearing = scope.launch {
            var tired = 0
            while (isActive) {
                val began = System.currentTimeMillis()
                val known = look?.takeIf { it.phase == CallPhase.INCOMING }?.call?.id.orEmpty()
                try {
                    if (!wire(app).signedIn()) { delay(5_000); continue }
                    val call = wire(app).get("/calls?wait=1&known=$known").optJSONObject("call")?.let(::readCall)
                    if (call != null && call.id != known) ring(app, call) else if (call == null && known.isNotEmpty()) silence(app, known)
                    tired = if (System.currentTimeMillis() - began < 1_000) tired + 1 else 0
                } catch (error: WireError) {
                    // A server without calls, or no account here.
                    if (error.status == 404 || error.status == 403) return@launch
                    tired = minOf(tired + 2, 10)
                }
                if (tired > 0) delay(tired * 2_000L)
            }
        }
    }

    fun screen(context: Context) = Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    fun open(context: Context) = context.startActivity(screen(context).apply { if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })

    /** Notifications of calls: the ringing one and the quiet one of a talk. */
    object CallNotes {
        fun channels(app: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val manager = app.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, tr("Входящие звонки", "Incoming calls", "Кіріс қоңыраулар"), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 700, 500, 700, 1100)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            })
            manager.createNotificationChannel(NotificationChannel(QUIET, tr("Текущий звонок", "Current call", "Ағымдағы қоңырау"), NotificationManager.IMPORTANCE_LOW))
        }
        private fun activity(app: Context, what: String, code: Int, call: CallInfo? = null) = PendingIntent.getActivity(app, code, screen(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA, what).apply { if (call != null) putExtra(WHOLE, writeCall(call)) }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        private fun end(app: Context, call: CallInfo) = PendingIntent.getBroadcast(app, 4103, Intent(app, CallReceiver::class.java).putExtra(WHOLE, writeCall(call)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        private fun builder(app: Context, channel: String): Notification.Builder {
            channels(app)
            return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(app, channel) else @Suppress("DEPRECATION") Notification.Builder(app)).setSmallIcon(R.drawable.ic_stat_logo).setColor(AppNotifier.ACCENT).setCategory(Notification.CATEGORY_CALL).setOngoing(true)
        }
        private fun name(call: CallInfo) = call.peer.name.ifBlank { "VVVion" }
        private fun what(call: CallInfo) = if (call.video) tr("Входящий видеозвонок", "Incoming video call", "Кіріс бейнеқоңырау") else tr("Входящий звонок", "Incoming call", "Кіріс қоңырау")

        fun incoming(app: Context, call: CallInfo, face: android.graphics.Bitmap?) {
            val take = activity(app, "answer", 4101, call)
            val show = activity(app, "show", 4102, call)
            val note = builder(app, CHANNEL).setContentTitle(name(call)).setContentText(what(call)).setContentIntent(show).setFullScreenIntent(show, true).setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(face != null)
            if (Build.VERSION.SDK_INT >= 26) note.setTimeoutAfter(47_000)
            if (Build.VERSION.SDK_INT >= 31) note.setStyle(Notification.CallStyle.forIncomingCall(Caller.Builder().setName(name(call)).setImportant(true).apply { if (face != null) setIcon(Icon.createWithBitmap(face)) }.build(), end(app, call), take).setIsVideo(call.video))
            else {
                if (face != null) note.setLargeIcon(face)
                note.addAction(Notification.Action.Builder(Icon.createWithResource(app, R.drawable.ic_at_close), tr("Отклонить", "Decline", "Қабылдамау"), end(app, call)).build())
                note.addAction(Notification.Action.Builder(Icon.createWithResource(app, R.drawable.ic_at_reply), tr("Ответить", "Answer", "Жауап беру"), take).build())
                if (Build.VERSION.SDK_INT < 26) @Suppress("DEPRECATION") note.setPriority(Notification.PRIORITY_MAX).setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)).setVibrate(longArrayOf(0, 700, 500, 700))
            }
            // The melody goes on until someone answers, declines or gives up.
            val ready = note.build().apply { flags = flags or Notification.FLAG_INSISTENT }
            if (AppNotifier.canNotify(app)) try { app.getSystemService(NotificationManager::class.java)?.notify(NOTE, ready) } catch (_: RuntimeException) { }
        }
        fun talking(app: Context): Notification {
            val now = look
            val call = now?.call ?: CallInfo("", "", false, "", null, true, CallPeer("", "VVVion", null))
            val note = builder(app, QUIET).setContentTitle(name(call)).setContentText(tr("Идёт звонок", "Call in progress", "Қоңырау жүріп жатыр")).setContentIntent(activity(app, "show", 4102)).setOnlyAlertOnce(true)
            if (now != null && now.since > 0) note.setUsesChronometer(true).setWhen(System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtime() - now.since)).setShowWhen(true)
            if (Build.VERSION.SDK_INT >= 31) note.setStyle(Notification.CallStyle.forOngoingCall(Caller.Builder().setName(name(call)).setImportant(true).build(), end(app, call)))
            else note.addAction(Notification.Action.Builder(Icon.createWithResource(app, R.drawable.ic_at_close), tr("Завершить", "End", "Аяқтау"), end(app, call)).build())
            return note.build()
        }
        fun clear(app: Context) = app.getSystemService(NotificationManager::class.java)?.cancel(NOTE)
        suspend fun face(app: Context, wire: ChatWire, image: String?): android.graphics.Bitmap? {
            if (image.isNullOrEmpty()) return null
            val file = java.io.File(ChatFiles.folder(app, "in"), "caller-" + image.hashCode().toUInt())
            return try { if (file.length() == 0L) wire.fetch(wire.picture(image), file); android.graphics.BitmapFactory.decodeFile(file.path) } catch (_: WireError) { null }
        }
    }
}

/** "Decline" and "End" of the notifications. */
class CallReceiver : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) { val waiting = goAsync(); CallCenter.refuse(context, intent) { waiting.finish() } } }
