package space.vvvion.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** The process of the app: the code at the entrance looks after every screen of it. */
class VvApp : Application() {
    override fun onCreate() { super.onCreate(); Crashes.watch(this); AppLock.watch(this) }
    override fun startActivity(intent: Intent) { AppLock.errand(); super.startActivity(intent) }
    override fun startActivity(intent: Intent, options: Bundle?) { AppLock.errand(); super.startActivity(intent, options) }
}
/** A screen of the app that may send the person to a browser, to the settings of Android or to another app by itself. */
abstract class OwnScreen : androidx.activity.ComponentActivity() {
    @Suppress("OVERRIDE_DEPRECATION")
    override fun startActivityForResult(intent: Intent, code: Int, options: Bundle?) { AppLock.errand(); @Suppress("DEPRECATION") super.startActivityForResult(intent, code, options) }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { AppLock.home(); @Suppress("DEPRECATION") super.onActivityResult(code, result, data) }
}

/** After so many wrong codes in a row the next one waits: half a minute, a minute, five, and then a quarter of an hour. */
internal fun lockWait(fails: Int): Long = when { fails < 5 || fails % 5 != 0 && fails < 20 -> 0; fails < 10 -> 30_000; fails < 15 -> 60_000; fails < 20 -> 300_000; else -> 900_000 }
/** How long is left to wait. The clock counts from the start of the phone: after a restart the whole wait begins again, and changing the time of the phone does not help. */
internal fun lockLeft(wait: Long, from: Long, now: Long): Long = if (wait <= 0) 0 else if (now < from) wait else (wait - (now - from)).coerceAtLeast(0)
/** Whether the app asks for the code after it was left for so long. "At once" means every time it leaves the screen; a closed app asks whatever was chosen. */
internal fun lockDue(away: Long, after: Int, closed: Boolean = false): Boolean = closed || after <= 0 || away >= after * 60_000L
/** Being sent to a page, to the camera, to the files or to the settings by the app itself is not leaving it: for so long, and while the phone is not switched off. */
internal const val ERRAND_MS = 30 * 60_000L
/** The file picker is heavy, and Android may take the app out of memory under it. Coming back this soon is still the same errand. */
internal const val REBORN_MS = 10 * 60_000L
/** The window of another app sometimes comes in two steps, and this app is on top for a moment between them. Only after so long on top the errand is over. */
private const val SETTLED_MS = 1_500L
/** Whether a process that has just started is the same visit: the app was taken out of memory while the person chose a file. */
internal fun sameVisit(errand: Long, now: Long): Boolean = errand > 0 && now - errand in 0 until REBORN_MS
/** Whether coming back needs the code. [errand]: when the app itself sent the person away; 0: they left on their own. */
internal fun lockBack(left: Long, errand: Long, now: Long, after: Int): Boolean = !(errand > 0 && now - errand in 0 until ERRAND_MS) && lockDue(now - left, after)

/**
 * The code at the entrance of the app. The code itself is kept nowhere: only its trace, made with a key that never leaves this phone.
 * Music, Connect and calls go on behind the lock; an incoming call is answered without the code, and the chats stay closed.
 */
object AppLock {
    private const val KEY = "vv_app_lock"
    private lateinit var app: Application
    private val prefs by lazy { app.getSharedPreferences("app_lock", Context.MODE_PRIVATE) }
    private var ready = false
    /** The screen of the code stands over everything. */
    var locked by mutableStateOf(false); private set
    /** The switch of the settings, seen by the screens at once. */
    var on by mutableStateOf(false); private set
    private var open = 0
    private var left = 0L
    /** The screen of the code stands on top: what goes away under it was not left by the person. */
    private var gate = false
    /** The person was sent away by the app itself, for a photo or a file, and comes back with it. */
    private var errand = 0L
        set(value) { if (field != value) { field = value; if (on || value == 0L) prefs.edit().putLong("errand", value).apply() } }
    private val hand by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val settled = Runnable { errand = 0 }
    /** The process was born in the middle of an errand. It holds only if Android brings the old screen back. */
    private var reborn = false
    private var talking = false

    internal fun watch(application: Application) {
        app = application; ready = true
        on = prefs.contains("mark")
        val was = prefs.getLong("errand", 0)
        reborn = on && sameVisit(was, SystemClock.elapsedRealtime())
        locked = on && !reborn
        if (reborn) { errand = was; left = was } else if (was != 0L) prefs.edit().remove("errand").apply()
        // The phone was put away in the middle of an errand: it is over.
        androidx.core.content.ContextCompat.registerReceiver(application, object : android.content.BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) { errand = 0; talking = false } },
            android.content.IntentFilter(Intent.ACTION_SCREEN_OFF), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (activity is LockActivity) gate = true
                // A talk that began from the open app is a part of it, however long it is.
                if (activity is CallActivity) talking = !locked && (open > 0 || errand > 0)
                if (free(activity)) return
                if (open++ == 0 && on && !locked && left > 0) { if (lockBack(left, errand, SystemClock.elapsedRealtime(), after)) locked = true }
                cover(activity)
            }
            override fun onActivityResumed(activity: Activity) {
                if (free(activity)) return
                // Back from the errand, or it never left the app: the next leaving counts again.
                left = 0
                if (errand > 0) { hand.removeCallbacks(settled); hand.postDelayed(settled, SETTLED_MS) }
                veiled.remove(activity); recents(activity)
                cover(activity)
                if (locked) activity.startActivity(Intent(activity, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            override fun onActivityPaused(activity: Activity) { hand.removeCallbacks(settled); if (free(activity) || !on || errand > 0 || activity.isChangingConfigurations) return; veiled[activity] = true; cover(activity) }
            override fun onActivityStopped(activity: Activity) { if (activity is LockActivity) gate = false; if (activity is CallActivity && talking) { talking = false; if (errand > 0) errand = SystemClock.elapsedRealtime() }; if (free(activity)) return; open = (open - 1).coerceAtLeast(0); if (open == 0 && !gate && !activity.isChangingConfigurations) left = SystemClock.elapsedRealtime() }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (!reborn || free(activity)) return
                reborn = false
                // A new start and not a return: the app had been closed by the person.
                if (state == null) { errand = 0; left = 0; locked = on }
            }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) { }
            override fun onActivityDestroyed(activity: Activity) {
                covers.remove(activity); veiled.remove(activity)
                // Swiped away or closed with the back button. The process often lives on for the music, Connect or notices, so nothing else would ask for the code.
                if (on && activity is MainActivity && activity.isFinishing) locked = true
            }
        })
    }
    /** A call and the screen of the code itself are seen without the code. */
    private fun free(activity: Activity) = activity is LockActivity || activity is CallActivity || activity is AlarmActivity

    private val covers = java.util.WeakHashMap<Activity, ColorDrawable>()
    /** Left for a moment: the list of open apps takes its picture now. */
    private val veiled = java.util.WeakHashMap<Activity, Boolean>()
    /** Until the code is right the screen under the lock shows one colour, even in the moment before the lock stands over it. */
    private fun cover(activity: Activity) {
        val decor: View = activity.window?.decorView ?: return
        val old = covers[activity]
        val hide = locked || veiled[activity] == true
        if (hide && old == null) covers[activity] = ColorDrawable(0xFF0B0B0D.toInt()).apply { setBounds(0, 0, 10_000, 10_000); (decor as android.view.ViewGroup).overlay.add(this) }
        else if (!hide && old != null) { (decor as android.view.ViewGroup).overlay.remove(old); covers.remove(activity) }
    }
    /** The strict way to hide the picture in the list of open apps. Some phones refuse every screenshot of the app with it, so the person turns it on. */
    private fun recents(activity: Activity) {
        if (activity is DesktopQrActivity) return
        val hard = on && strict
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!hard)
        else if (hard) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    internal fun again(activity: Activity?) { activity?.let(::recents) }
    /** The answer of the picker, the camera or the question of Android is here: the errand is over at once. */
    @JvmStatic fun home() { if (errand > 0) { hand.removeCallbacks(settled); hand.postDelayed(settled, 300) } }
    /** Counts only while a screen of the app is open: what a service starts by itself opens no door. */
    @JvmStatic fun errand() {
        if (open <= 0 || locked) return
        errand = SystemClock.elapsedRealtime()
        // Nothing opened after all: the next leaving is an ordinary one.
        hand.removeCallbacks(settled); hand.postDelayed(settled, 8_000)
    }

    // ---------- the settings ----------

    /** Minutes; 0 is at once. */
    var after: Int
        get() = prefs.getInt("after", 0)
        set(value) = prefs.edit().putInt("after", value).apply()
    var finger: Boolean
        get() = prefs.getBoolean("finger", false)
        set(value) = prefs.edit().putBoolean("finger", value).apply()
    var quiet: Boolean
        get() = prefs.getBoolean("quiet", false)
        set(value) = prefs.edit().putBoolean("quiet", value).apply().also { if (ready) { Deck.draw(app, Deck.ALL); Widgets.renderBalance(app) } }
    /** No picture of the app in the list of open apps at all, at the price of screenshots. */
    var strict: Boolean
        get() = prefs.getBoolean("strict", false)
        set(value) = prefs.edit().putBoolean("strict", value).apply()
    val length: Int get() = prefs.getInt("length", 4)
    /** Notices say only that something came. Asked from services too, before any screen. */
    @JvmStatic fun hidesNotices(context: Context): Boolean = context.getSharedPreferences("app_lock", Context.MODE_PRIVATE).run { contains("mark") && getBoolean("quiet", false) }

    // ---------- the code ----------

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN).build()) }.generateKey()
    }
    /** Slow on purpose, and of no use on another phone. */
    private fun mark(code: String, salt: ByteArray): ByteArray {
        val slow = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(PBEKeySpec(code.toCharArray(), salt, 60_000, 256)).encoded
        return Mac.getInstance("HmacSHA256").run { init(key()); doFinal(slow) }
    }
    /** Not for the main thread. False: this phone could not keep the code. */
    internal fun put(code: String): Boolean = try {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit().putString("mark", Base64.encodeToString(mark(code, salt), Base64.NO_WRAP)).putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP)).putInt("length", code.length).putInt("fails", 0).putLong("wait", 0).commit()
    } catch (_: GeneralSecurityException) { false } catch (_: RuntimeException) { false }
    internal fun said() { on = prefs.contains("mark") }
    /** Not for the main thread. Null: the phone could not check it. */
    internal fun check(code: String): Boolean? {
        if (waiting() > 0) return false
        val right = try { MessageDigest.isEqual(Base64.decode(prefs.getString("mark", ""), Base64.NO_WRAP), mark(code, Base64.decode(prefs.getString("salt", ""), Base64.NO_WRAP))) } catch (_: GeneralSecurityException) { return null } catch (_: RuntimeException) { return null }
        if (right) prefs.edit().putInt("fails", 0).putLong("wait", 0).commit()
        else { val fails = prefs.getInt("fails", 0) + 1; prefs.edit().putInt("fails", fails).putLong("wait", lockWait(fails)).putLong("from", SystemClock.elapsedRealtime()).commit() }
        return right
    }
    internal fun waiting(): Long = lockLeft(prefs.getLong("wait", 0), prefs.getLong("from", 0), SystemClock.elapsedRealtime())
    internal fun unlock() { errand = 0; prefs.edit().putInt("fails", 0).putLong("wait", 0).apply(); locked = false; left = 0 }
    /** With the lock its rules go too, at once: screenshots are allowed and the widgets show their words again. */
    internal fun off() {
        prefs.edit().clear().commit(); on = false; locked = false
        hand.post { again(MainActivity.inst); Deck.draw(app, Deck.ALL); Widgets.renderBalance(app) }
    }
    /** For the pictures of the screens in the tests. */
    internal fun show(state: Boolean) { on = state }
}
