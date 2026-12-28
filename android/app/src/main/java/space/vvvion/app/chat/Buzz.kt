package space.vvvion.app

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext

/**
 * Every touch the app answers with. The switch of the phone "vibrate on touch" is off on many phones and silenced everything here,
 * so the app has a switch of its own and drives the motor itself.
 */
internal object Buzz {
    private const val PREF = "touchBuzz"
    private const val TYPING = "assistantResponseHaptics"
    private var last = 0L
    private var typed = 0L

    private fun prefs(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    @JvmStatic fun on(c: Context) = prefs(c).getBoolean(PREF, true)
    fun set(c: Context, on: Boolean) = prefs(c).edit().putBoolean(PREF, on).apply()
    @JvmStatic fun typingOn(c: Context) = prefs(c).getBoolean(TYPING, true)
    fun setTyping(c: Context, on: Boolean) = prefs(c).edit().putBoolean(TYPING, on).apply()

    /** The motor belongs to another process: asking it may take milliseconds, and the frame does not wait. */
    private val hand = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "vv-buzz").apply { isDaemon = true } }
    private val known = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
    private inline fun later(crossinline work: () -> Unit) = try { hand.execute { try { work() } catch (_: RuntimeException) { } } } catch (_: java.util.concurrent.RejectedExecutionException) { }

    /** [effect]: a crisp effect the maker of the phone has tuned; without it a short pulse of [ms] and [power]. */
    private fun play(c: Context, effect: Int, ms: Long, power: Int) = later {
        val motor = c.applicationContext.getSystemService(Vibrator::class.java)
        if (motor != null && motor.hasVibrator()) drive(motor, effect, ms, power)
    }
    private fun drive(motor: Vibrator, effect: Int, ms: Long, power: Int) {
        try {
            if (Build.VERSION.SDK_INT < 26) { @Suppress("DEPRECATION") motor.vibrate(ms); return }
            val tuned = Build.VERSION.SDK_INT >= 30 && known.getOrPut(effect) { motor.areAllEffectsSupported(effect) == Vibrator.VIBRATION_EFFECT_SUPPORT_YES }
            val wave = if (tuned) VibrationEffect.createPredefined(effect) else VibrationEffect.createOneShot(ms, if (motor.hasAmplitudeControl()) power else VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= 33) motor.vibrate(wave, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
            else @Suppress("DEPRECATION") motor.vibrate(wave, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        } catch (_: RuntimeException) { }
    }
    private fun may(c: Context, rest: Long): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - last < rest || !on(c)) return false
        last = now
        return true
    }
    @JvmStatic fun tick(c: Context) { if (may(c, 40)) play(c, 2 /* EFFECT_TICK */, 10, 60) }
    @JvmStatic fun tap(c: Context) { if (may(c, 40)) play(c, 0 /* EFFECT_CLICK */, 18, 110) }
    @JvmStatic fun heavy(c: Context) { if (may(c, 40)) play(c, 5 /* EFFECT_HEAVY_CLICK */, 32, 190) }
    /** Something went through: two light steps, the second one firmer. */
    @JvmStatic fun done(c: Context) { if (may(c, 60)) wave(c, longArrayOf(0, 14, 70, 26), intArrayOf(0, 90, 0, 190)) }
    @JvmStatic fun fail(c: Context) { if (may(c, 60)) wave(c, longArrayOf(0, 30, 60, 30, 60, 40), intArrayOf(0, 170, 0, 170, 0, 220)) }
    private fun wave(c: Context, times: LongArray, power: IntArray) = later { c.applicationContext.getSystemService(Vibrator::class.java)?.let { ripple(it, times, power) } }
    private fun ripple(motor: Vibrator, times: LongArray, power: IntArray) {
        if (!motor.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT < 26) { @Suppress("DEPRECATION") motor.vibrate(times, -1); return }
            val wave = if (motor.hasAmplitudeControl()) VibrationEffect.createWaveform(times, power, -1) else VibrationEffect.createWaveform(times, -1)
            if (Build.VERSION.SDK_INT >= 33) motor.vibrate(wave, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA)) else motor.vibrate(wave)
        } catch (_: RuntimeException) { }
    }
    /** The answer of a model is being written: a barely felt patter, never a buzz. */
    @JvmStatic fun typing(c: Context) {
        val now = SystemClock.uptimeMillis()
        if (now - typed < 80 || now - last < 90 || !typingOn(c)) return
        typed = now
        later { c.applicationContext.getSystemService(Vibrator::class.java)?.let(::patter) }
    }
    private const val PATTER = .4f
    private var soft: Boolean? = null
    /** Weaker than the tick of a button: a part of the lightest movement the motor knows, or a very short faint pulse. */
    private fun patter(motor: Vibrator) {
        if (!motor.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= 30) {
            val known = soft ?: motor.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK).also { soft = it }
            if (known) {
                val wave = VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, PATTER).compose()
                if (Build.VERSION.SDK_INT >= 33) motor.vibrate(wave, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA)) else motor.vibrate(wave)
                return
            }
        }
        if (Build.VERSION.SDK_INT >= 26 && motor.hasAmplitudeControl()) { motor.vibrate(VibrationEffect.createOneShot(7, 26)); return }
        // A motor that knows only one strength is made softer by shorter and rarer touches.
        rough = !rough
        if (rough) if (Build.VERSION.SDK_INT >= 26) motor.vibrate(VibrationEffect.createOneShot(4, VibrationEffect.DEFAULT_AMPLITUDE)) else @Suppress("DEPRECATION") motor.vibrate(4)
    }
    private var rough = false
    /** The names the site uses. */
    @JvmStatic fun named(c: Context, type: String?) = when (type) {
        "medium" -> tap(c); "heavy" -> heavy(c); "success" -> done(c); "error", "warning" -> fail(c); else -> tick(c)
    }
}

/** A touch for every button inside, without asking each of them: a tap that something has taken is felt, a scroll is not. */
internal fun Modifier.tapBuzz(context: Context): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(false, PointerEventPass.Initial)
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id } ?: break
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            if (change.pressed) continue
            if (change.isConsumed && change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) Buzz.tick(context)
            break
        }
    }
}
/** Long presses and the like of Compose go the same way. */
@Composable
internal fun rememberBuzz(): HapticFeedback {
    val context = LocalContext.current
    return remember(context) { object : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { if (hapticFeedbackType == HapticFeedbackType.LongPress) Buzz.heavy(context) else Buzz.tick(context) } } }
}
