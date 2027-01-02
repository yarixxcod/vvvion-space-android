package space.vvvion.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Android wakes the app: for an alarm, after a restart of the phone, and when its clock or its zone has been changed. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            RING -> { val id = intent.getStringExtra("id") ?: return; AlarmBook.ring(app, id)?.let { AlarmService.start(app, it) } }
            STOP -> AlarmService.end(app)
            LATER -> AlarmService.put(app)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                AlarmBook.arm(app)
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Widgets.renew(app) else if (intent.action == Intent.ACTION_BOOT_COMPLETED) Widgets.redraw(app)
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) try { Reminders.rearm(app) } catch (_: RuntimeException) { }
            }
        }
    }
    companion object { const val RING = "space.vvvion.app.ALARM"; const val STOP = "space.vvvion.app.ALARM_STOP"; const val LATER = "space.vvvion.app.ALARM_LATER" }
}

internal object AlarmNotes {
    private const val CHANNEL = "alarm_ring"
    const val NOTE = 4210
    private fun builder(app: Context): Notification.Builder {
        // The sound and the vibration are made by the service: they follow the choice of this very alarm.
        if (Build.VERSION.SDK_INT >= 26) app.getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(CHANNEL, tr("Будильник и таймер", "Alarm and timer", "Оятқыш пен таймер"), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC; setBypassDnd(true) })
        return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(app, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(app).setPriority(Notification.PRIORITY_MAX)).setSmallIcon(R.drawable.ic_stat_logo).setColor(AppNotifier.ACCENT).setVisibility(Notification.VISIBILITY_PUBLIC)
    }
    private fun act(app: Context, what: String) = PendingIntent.getBroadcast(app, 0, Intent(app, AlarmReceiver::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun title(row: Alarm) = row.label.ifEmpty { if (row.timer) tr("Таймер", "Timer", "Таймер") else tr("Будильник", "Alarm", "Оятқыш") }
    fun ringing(app: Context, row: Alarm): Notification {
        val show = PendingIntent.getActivity(app, 4202, Intent(app, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return builder(app).setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setContentTitle(title(row)).setContentText(if (row.timer) tr("Время вышло", "Time is up", "Уақыт бітті") else alarmClock(row)).setContentIntent(show).setFullScreenIntent(show, true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(app, R.drawable.ic_stat_logo), laterWord(row), act(app, AlarmReceiver.LATER)).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(app, R.drawable.ic_at_close), tr("Выключить", "Turn off", "Өшіру"), act(app, AlarmReceiver.STOP)).build()).build()
    }
    fun laterWord(row: Alarm) = if (row.timer) tr("Ещё минуту", "One more minute", "Тағы бір минут") else tr("Отложить на ${row.snooze} мин", "Snooze ${row.snooze} min", "${row.snooze} минутқа кейінге")
    fun missed(app: Context, row: Alarm, at: Long) {
        if (!AppNotifier.canNotify(app)) return
        val note = builder(app).setCategory(Notification.CATEGORY_MISSED_CALL).setAutoCancel(true).setContentTitle(if (row.timer) tr("Таймер закончился", "The timer was over", "Таймер бітті") else tr("Пропущен будильник", "Missed alarm", "Өткізілген оятқыш")).setContentText(clock(at) + if (row.label.isEmpty()) "" else ", " + row.label)
        try { app.getSystemService(NotificationManager::class.java)?.notify("alarm:" + row.id, NOTE + 1, note.build()) } catch (_: RuntimeException) { }
    }
}

/** The ringing itself. It lives in a service, so that neither the lock screen nor another app silences it. */
class AlarmService : Service() {
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private val hand = Handler(Looper.getMainLooper())
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val row = now
        // Android wants the notification even if there is nothing to ring for any more.
        val note = AlarmNotes.ringing(this, row ?: Alarm(""))
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(AlarmNotes.NOTE, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(AlarmNotes.NOTE, note) } catch (_: RuntimeException) { }
        if (row == null) { stopSelf(); return START_NOT_STICKY }
        quiet()
        sound(row)
        if (MainActivity.isForeground()) try { startActivity(Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: RuntimeException) { }
        val most = most(row)
        lock = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vvvion:alarm")?.apply { setReferenceCounted(false); acquire(most + 10_000) }
        val from = System.currentTimeMillis()
        hand.postDelayed({ AlarmNotes.missed(this, row, from); end(this) }, most)
        return START_NOT_STICKY
    }
    private fun sound(row: Alarm) {
        val audio = getSystemService(AudioManager::class.java)
        val talking = audio != null && audio.mode != AudioManager.MODE_NORMAL
        val kind = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        if (Build.VERSION.SDK_INT >= 26) focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(kind).build().also { audio?.requestAudioFocus(it) }
        val raw = when (row.sound) { "bell" -> R.raw.alarm_bell; "pulse" -> R.raw.alarm_pulse; "birds" -> R.raw.alarm_birds; else -> R.raw.alarm_dawn }
        player = open(Uri.parse("android.resource://$packageName/$raw"), kind) ?: open(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM), kind)
        val top = if (talking) .15f else 1f
        val began = System.currentTimeMillis()
        // From a whisper to the full voice in forty seconds.
        val rise = object : Runnable { override fun run() { val part = if (row.rising) ((System.currentTimeMillis() - began) / 40_000f).coerceIn(0f, 1f) else 1f; val loud = top * (.06f + .94f * part * part); try { player?.setVolume(loud, loud) } catch (_: IllegalStateException) { }; if (part < 1f) hand.postDelayed(this, 400) } }
        rise.run()
        if (row.buzz || player == null) buzz()
    }
    private fun open(from: Uri?, kind: AudioAttributes): MediaPlayer? { if (from == null) return null; val made = MediaPlayer(); return try { made.setAudioAttributes(kind); made.setDataSource(this, from); made.isLooping = true; made.prepare(); made.setVolume(.06f, .06f); made.start(); made } catch (_: java.io.IOException) { made.release(); null } catch (_: RuntimeException) { made.release(); null } }
    private fun buzz() {
        val motor = getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() } ?: return
        val beat = longArrayOf(0, 500, 300, 500, 1_200)
        try {
            if (Build.VERSION.SDK_INT >= 33) motor.vibrate(VibrationEffect.createWaveform(beat, 0), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            else if (Build.VERSION.SDK_INT >= 26) @Suppress("DEPRECATION") motor.vibrate(VibrationEffect.createWaveform(beat, 0), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            else @Suppress("DEPRECATION") motor.vibrate(beat, 0)
        } catch (_: RuntimeException) { }
    }
    private fun quiet() {
        hand.removeCallbacksAndMessages(null)
        player?.run { try { stop() } catch (_: IllegalStateException) { }; release() }; player = null
        try { getSystemService(Vibrator::class.java)?.cancel() } catch (_: RuntimeException) { }
        if (Build.VERSION.SDK_INT >= 26) focus?.let { getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) }; focus = null
        lock?.run { if (isHeld) release() }; lock = null
    }
    override fun onDestroy() { quiet(); super.onDestroy() }

    companion object {
        /** What rings at this moment; the screen follows it. */
        internal var now by mutableStateOf<Alarm?>(null); private set
        private fun most(row: Alarm) = if (row.timer) 3 * 60_000L else 10 * 60_000L
        internal fun start(app: Context, row: Alarm) {
            now = row
            val intent = Intent(app, AlarmService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent) else app.startService(intent) }
            // Android refused the service: at least the full-screen notification comes.
            catch (_: RuntimeException) {
                try { app.getSystemService(NotificationManager::class.java)?.notify(AlarmNotes.NOTE, AlarmNotes.ringing(app, row)) } catch (_: RuntimeException) { }
                // There is no service to count the time: the screen must not stay for ever.
                val from = System.currentTimeMillis()
                Handler(Looper.getMainLooper()).postDelayed({ if (now === row) { AlarmNotes.missed(app, row, from); end(app) } }, most(row))
            }
        }
        internal fun stop(app: Context) { now = null; app.stopService(Intent(app, AlarmService::class.java)); app.getSystemService(NotificationManager::class.java)?.cancel(AlarmNotes.NOTE) }
        internal fun end(app: Context) { stop(app); AlarmBook.pull(app) }
        internal fun put(app: Context) { val row = now; stop(app); if (row != null) AlarmBook.snooze(app, row, if (row.timer) 1 else row.snooze) }
        /** For the previews. */
        internal fun pretend(row: Alarm) { now = row }
    }
}

/** The screen that wakes up. It stands over the lock screen and shows nothing of the person but the name of the alarm. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AlarmService.now == null) { finish(); return }
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) } else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        setContentView(ComposeView(this).apply { setContent { ChatTheme(ChatPalette.Dark, null, null) {
            val row = AlarmService.now
            LaunchedEffect(row == null) { if (row == null) finish() }
            if (row != null) AlarmRingScreen(row, { AlarmService.put(this@AlarmActivity) }) { AlarmService.end(this@AlarmActivity) }
        } } })
    }
    /** The buttons of the volume put it off, as a sleeping hand expects. */
    override fun onKeyDown(code: Int, event: KeyEvent?): Boolean { if (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) { if (event?.repeatCount == 0) AlarmService.put(this); return true }; return super.onKeyDown(code, event) }
}

@Composable
internal fun AlarmRingScreen(row: Alarm, onLater: () -> Unit, onStop: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1_000) } }
    val wave by rememberInfiniteTransition(label = "ring").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600, easing = Motion.ease), RepeatMode.Restart), label = "wave")
    val lilac = Color(0xFFC4B5E8); val dawn = Color(0xFFF0C987)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF14101F), Color(0xFF2A1D3D), Color(0xFF5B3A56), Color(0xFF9A5F57))))) {
        Canvas(Modifier.fillMaxSize()) {
            val at = androidx.compose.ui.geometry.Offset(size.width / 2, size.height * .36f); val most = size.width * .62f
            for (k in 0..2) { val part = (wave + k / 3f) % 1f; drawCircle((if (row.timer) lilac else dawn).copy(alpha = (1 - part) * .16f), most * (.42f + part * .58f), at) }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
                Glyph(if (row.timer) Lucide.Timer else Icons.Bell, 44.dp, Color.White)
                Text(if (row.timer) timerClock(row.seconds.toLong()) else clock(now), Modifier.padding(top = 18.dp), color = Color.White, fontSize = 84.sp, lineHeight = 92.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false)
                Text(if (row.timer) tr("Время вышло", "Time is up", "Уақыт бітті") else AlarmNotes.title(row), color = Color.White, fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (row.timer && row.label.isNotEmpty()) Text(row.label, color = Color.White.copy(alpha = .8f), fontSize = 17.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().height(76.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f)).clickable(role = Role.Button, onClick = onLater), Alignment.Center) { Text(AlarmNotes.laterWord(row), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
                Box(Modifier.fillMaxWidth().height(76.dp).clip(CircleShape).background(Color.White).clickable(role = Role.Button, onClick = onStop), Alignment.Center) { Text(tr("Выключить", "Turn off", "Өшіру"), color = Color(0xFF2A1D3D), fontSize = 19.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
