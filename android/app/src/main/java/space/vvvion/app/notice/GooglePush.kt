package space.vvvion.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Notifications of Google. The app itself tells the server its address at Google, and the server answers over Google at once with a silent
 * word. Only a word that really came means that notifications reach this phone.
 */
internal object GooglePush {
    private const val FOR = "g_for"
    private const val AT = "g_at"
    private const val READY = "g_ready"
    private const val HEARD = "g_heard"
    private const val DAY = 24 * 60 * 60_000L
    private const val PAUSE = 30 * 60_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val turn = Mutex()
    private var tries = 0

    private fun prefs(context: Context) = context.getSharedPreferences("notices", Context.MODE_PRIVATE)
    private fun mark(token: String) = Integer.toHexString(token.hashCode()) + token.length
    fun works(context: Context): Boolean = PushStore.token(context).let { token ->
        val kept = prefs(context)
        token.isNotEmpty() && kept.getBoolean(READY, false) && kept.getString(HEARD, "") == mark(token)
    }

    @JvmStatic fun settle(context: Context, force: Boolean) {
        val app = context.applicationContext
        scope.launch { turn.withLock { try { tell(app, force) } catch (_: WireError) { } catch (_: RuntimeException) { } } }
    }
    private suspend fun tell(app: Context, force: Boolean) {
        val kept = prefs(app)
        val wire = BackendWire(app)
        if (!wire.signedIn()) {
            // The next person of this phone gets another address, and nothing of the last one stays in it.
            if (kept.contains(FOR)) { kept.edit().remove(FOR).remove(AT).remove(READY).remove(HEARD).apply(); PushStore.forget(app); Talks.clear(app) }
            return
        }
        if (!PushStore.available()) { if (!kept.contains(FOR)) kept.edit().putString(FOR, "-").apply(); return }
        val token = PushStore.token(app)
        if (token.isEmpty()) { PushStore.init(app); return }
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        val name = mark(token) + "/" + wire.who().hashCode() + "/" + version
        val passed = System.currentTimeMillis() - kept.getLong(AT, 0)
        val pause = if (works(app)) DAY else PAUSE
        if (!force && kept.getString(FOR, "") == name && passed in 0 until pause) return
        kept.edit().putString(FOR, name).putLong(AT, System.currentTimeMillis()).apply()
        val answer = try { wire.post("/account", body("action" to "push-token", "token" to token, "version" to version)) } catch (error: WireError) {
            // The network was away: in a minute it is tried again, not after the whole pause.
            kept.edit().putLong(AT, System.currentTimeMillis() - pause + 60_000).apply()
            if (error.offline && tries < 5) { tries++; scope.launch { kotlinx.coroutines.delay(61_000); settle(app, false) } }
            throw error
        }
        tries = 0
        kept.edit().putBoolean(READY, answer.optBoolean("ready")).apply()
    }
    /** The silent word of the server came over Google. */
    fun heard(context: Context) {
        val token = PushStore.token(context)
        if (token.isEmpty()) return
        prefs(context).edit().putString(HEARD, mark(token)).putBoolean(READY, true).apply()
    }

    /** Google may bring one notification twice: the second copy is not shown. */
    @Synchronized fun first(context: Context, n: String?): Boolean {
        if (n.isNullOrEmpty() || n.length > 64) return true
        val seen = prefs(context).getString("seen", "").orEmpty().split(',').filter { it.isNotEmpty() }
        if (n in seen) return false
        prefs(context).edit().putString("seen", (seen + n).takeLast(80).joinToString(",")).apply()
        return true
    }

    /** "Read" in the shade: the newest page of a chat, once asked for, is read. Blocks; the system gives a receiver ten seconds. */
    @JvmStatic fun read(context: Context, room: String): Boolean = runBlocking {
        try { withTimeoutOrNull(8_000) { BackendWire(context).get("/circle/room?id=" + escape(room)); true } == true } catch (_: WireError) { false }
    }
}
