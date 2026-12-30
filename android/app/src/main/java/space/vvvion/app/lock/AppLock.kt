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
class VvApp : Application() { override fun onCreate() { super.onCreate(); AppLock.watch(this) } }

/** After so many wrong codes in a row the next one waits: half a minute, a minute, five, and then a quarter of an hour. */
internal fun lockWait(fails: Int): Long = when { fails < 5 || fails % 5 != 0 && fails < 20 -> 0; fails < 10 -> 30_000; fails < 15 -> 60_000; fails < 20 -> 300_000; else -> 900_000 }
/** How long is left to wait. The clock counts from the start of the phone: after a restart the whole wait begins again, and changing the time of the phone does not help. */
internal fun lockLeft(wait: Long, from: Long, now: Long): Long = if (wait <= 0) 0 else if (now < from) wait else (wait - (now - from)).coerceAtLeast(0)
/** Whether the app asks for the code after it was left for so long. "At once" still forgives a glance away of a few seconds. */
internal fun lockDue(away: Long, after: Int): Boolean = away >= if (after <= 0) 3_000L else after * 60_000L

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
    /** The person was sent away by the app itself, for a photo or a file, and comes back with it. */
    private var errand = 0L

    internal fun watch(application: Application) {
        app = application; ready = true
        on = prefs.contains("mark"); locked = on
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (free(activity)) return
                if (open++ == 0 && on && !locked && left > 0) { val away = SystemClock.elapsedRealtime() - left; if (lockDue(away, after) && !(errand > 0 && SystemClock.elapsedRealtime() - errand < 10 * 60_000L)) locked = true }
                errand = 0
                cover(activity)
            }
            override fun onActivityResumed(activity: Activity) {
                if (free(activity)) return
                hideRecents(activity, false)
                cover(activity)
                if (locked) activity.startActivity(Intent(activity, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            override fun onActivityPaused(activity: Activity) { if (!free(activity)) hideRecents(activity, true) }
            override fun onActivityStopped(activity: Activity) { if (free(activity)) return; open = (open - 1).coerceAtLeast(0); if (open == 0) left = SystemClock.elapsedRealtime() }
            override fun onActivityCreated(activity: Activity, state: Bundle?) { }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) { }
            override fun onActivityDestroyed(activity: Activity) { covers.remove(activity) }
        })
    }
    /** A call and the screen of the code itself are seen without the code. */
    private fun free(activity: Activity) = activity is LockActivity || activity is CallActivity

    private val covers = java.util.WeakHashMap<Activity, ColorDrawable>()
    /** Until the code is right the screen under the lock shows one colour, even in the moment before the lock stands over it. */
    private fun cover(activity: Activity) {
        val decor: View = activity.window?.decorView ?: return
        val old = covers[activity]
        if (locked && old == null) covers[activity] = ColorDrawable(0xFF0B0B0D.toInt()).apply { setBounds(0, 0, 10_000, 10_000); (decor as android.view.ViewGroup).overlay.add(this) }
        else if (!locked && old != null) { (decor as android.view.ViewGroup).overlay.remove(old); covers.remove(activity) }
    }
    /** The picture in the list of open apps. A screenshot that the person takes in the app is still possible. */
    private fun hideRecents(activity: Activity, paused: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) { activity.setRecentsScreenshotEnabled(!on); return }
        if (activity is DesktopQrActivity) return
        if (on && paused) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    @JvmStatic fun errand() { errand = SystemClock.elapsedRealtime() }

    // ---------- the settings ----------

    /** Minutes; 0 is at once. */
    var after: Int
        get() = prefs.getInt("after", 1)
        set(value) = prefs.edit().putInt("after", value).apply()
    var finger: Boolean
        get() = prefs.getBoolean("finger", false)
        set(value) = prefs.edit().putBoolean("finger", value).apply()
    var quiet: Boolean
        get() = prefs.getBoolean("quiet", false)
        set(value) = prefs.edit().putBoolean("quiet", value).apply()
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
    internal fun unlock() { prefs.edit().putInt("fails", 0).putLong("wait", 0).apply(); locked = false; left = 0 }
    internal fun off() { prefs.edit().clear().commit(); on = false; locked = false }
    /** For the pictures of the screens in the tests. */
    internal fun show(state: Boolean) { on = state }
}
