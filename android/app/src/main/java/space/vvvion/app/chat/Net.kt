package space.vvvion.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Whether this phone has a network now. What waited for it hears when it is back. */
internal object Net {
    var on by mutableStateOf(true); private set
    /** What the line over the screen says after the network came back: "" nothing, "busy" the sections are being read, "done" they are fresh. */
    var back by mutableStateOf("")
    private val main = Handler(Looper.getMainLooper())
    private val waiting = LinkedHashSet<() -> Unit>()
    private var started = false

    fun start(context: Context) {
        if (started) return
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        started = true
        on = manager.activeNetwork != null
        try {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { main.post { change(true) } }
                override fun onLost(network: Network) { main.post { change(manager.activeNetwork != null) } }
            })
        } catch (_: RuntimeException) { on = true }
    }
    private fun change(now: Boolean) {
        val returned = now && !on
        on = now
        if (!now) back = ""
        if (returned) for (call in waiting.toList()) call()
    }
    /** Called on the main thread every time the network comes back. */
    fun hear(call: () -> Unit) { waiting += call }
    fun forget(call: () -> Unit) { waiting -= call }
}
