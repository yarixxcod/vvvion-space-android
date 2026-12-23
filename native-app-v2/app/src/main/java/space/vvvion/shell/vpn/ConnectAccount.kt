package space.vvvion.shell.vpn

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import space.vvvion.shell.ApiFailure
import space.vvvion.shell.NativeApi

internal enum class ConnectFault {
    LOGIN, UNSUPPORTED, NETWORK, SERVER, INVALID, STALE, CANONICAL, TIMEOUT, SECURE, RATE_LIMITED, DENIED
}

private val deniedSubscriptionCodes = setOf(
    "account_restricted", "subscription_missing", "subscription_expired", "subscription_blocked", "quota_exhausted",
)

internal fun connectFault(error: Throwable): ConnectFault {
    // ApiFailure is itself an IOException. Check its HTTP/API code first.
    if (error is ApiFailure) return when {
        error.code == "session_changed" -> ConnectFault.STALE
        error.status == 401 -> ConnectFault.LOGIN
        error.code in setOf("canonical_required", "invalid_origin", "unexpected_redirect") ||
            error.status in 300..399 -> ConnectFault.CANONICAL
        error.code in deniedSubscriptionCodes -> ConnectFault.DENIED
        error.code == "server_unavailable" || error.code == "config_unavailable" -> ConnectFault.SERVER
        error.status == 404 -> ConnectFault.UNSUPPORTED
        error.status == 429 -> ConnectFault.RATE_LIMITED
        error.status >= 500 -> ConnectFault.SERVER
        error.status == 403 -> ConnectFault.DENIED
        else -> ConnectFault.INVALID
    }
    return when (error) {
        is javax.net.ssl.SSLException -> ConnectFault.SECURE
        is java.net.SocketTimeoutException -> ConnectFault.TIMEOUT
        is java.io.IOException -> ConnectFault.NETWORK
        else -> ConnectFault.INVALID
    }
}

internal class ConnectAccount internal constructor(private val context: Context, private val api: NativeApi) {
    private val requests = Mutex()
    private var generation = 0L
    private var verified: Owner? = null
    private var activeServer: String? = null
    private var activeProof: String? = null
    private var shown = false
    private var closed = false
    var status by mutableStateOf<ConnectAccountWire.Status?>(null)
        private set
    var fault by mutableStateOf<ConnectFault?>(null)
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set

    private data class Owner(val actor: String, val stamp: String)
    internal class Prepared internal constructor(
        internal val profile: ConnectAccountWire.Profile,
        internal val stamp: String,
        internal val launchProof: String,
        internal val serverId: String,
        internal val generation: Long,
        internal val preparedAt: Long,
    )

    fun visible(value: Boolean) { shown = value }

    fun choose(id: String) {
        if (status?.nodes?.any { it.id == id } != true || VvVpnService.accountRunning()) return
        selected = id
        fault = null
    }

    fun close() {
        closed = true
        reset()
    }

    fun invalidateIdentity() {
        reset()
    }

    suspend fun refresh(force: Boolean = false) {
        if (closed) return
        checkStamp()
        if (!force && !shown && !VvVpnService.accountRunning()) return
        if (!requests.tryLock()) return
        try {
            loading = status == null
            val epoch = generation
            try {
                val (owner, current) = read(epoch)
                accept(owner, current)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                handle(error, epoch)
            }
        } finally {
            loading = false
            requests.unlock()
        }
    }

    suspend fun prepare(): Prepared? = requests.withLock {
        if (closed) return@withLock null
        checkStamp()
        val wanted = selected
        val epoch = generation
        loading = true
        try {
            val (owner, current) = read(epoch)
            accept(owner, current)
            if (current.access != ConnectAccountWire.Access.ACTIVE || wanted == null || wanted != selected) {
                return@withLock null
            }
            val server = current.nodes.firstOrNull { it.id == wanted } ?: return@withLock null
            val response = api.connectConfig(server.id)
            requireCurrent(owner.stamp, epoch)
            val key = ConnectAccountWire.profile(response, server, current.expiresAt ?: return@withLock null,
                System.currentTimeMillis())
            requireCurrent(owner.stamp, epoch)
            return@withLock Prepared(key, owner.stamp, java.util.UUID.randomUUID().toString(),
                server.id, epoch, SystemClock.elapsedRealtime())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            handle(error, epoch)
            return@withLock null
        } finally {
            loading = false
        }
    }

    fun launch(prepared: Prepared): Boolean {
        checkStamp()
        if (closed || generation != prepared.generation || selected != prepared.serverId ||
            verified?.stamp != prepared.stamp || api.connectSessionStamp() != prepared.stamp ||
            SystemClock.elapsedRealtime() - prepared.preparedAt >= AccountVpnLease.START_WINDOW_MS ||
            System.currentTimeMillis() >= prepared.profile.expiresAt) {
            fault = ConnectFault.STALE
            return false
        }
        val ok = VvVpnService.connectAccount(context, prepared.profile.value, prepared.launchProof, prepared.profile.expiresAt)
        if (ok) { activeServer = prepared.serverId; activeProof = prepared.launchProof }
        return ok
    }

    private suspend fun read(epoch: Long): Pair<Owner, ConnectAccountWire.Status> {
        val stamp = api.connectSessionStamp() ?: throw ApiFailure(401,"unauthorized","Connect login required")
        val who = ConnectAccountWire.actor(api.connectMe())
        requireCurrent(stamp, epoch)
        val profile = ConnectAccountWire.status(api.connectStatus())
        requireCurrent(stamp, epoch)
        return Owner(who, stamp) to profile
    }

    private fun checkStamp() {
        val previous = verified ?: return
        if (api.connectSessionStamp() != previous.stamp) reset()
    }

    private fun requireCurrent(stamp: String, epoch: Long) {
        if (closed || generation != epoch || api.connectSessionStamp() != stamp) throw StaleConnectResponse()
    }

    private fun accept(owner: Owner, current: ConnectAccountWire.Status) {
        if (verified != null && verified != owner) reset()
        verified = owner
        status = current
        fault = null
        val original = selected
        selected = original?.takeIf { id -> current.nodes.any { it.id == id } }
            ?: current.nodes.firstOrNull()?.id
        if (current.access != ConnectAccountWire.Access.ACTIVE ||
            (current.expiresAt ?: 0L) <= System.currentTimeMillis()) {
            invalidateTunnel()
        } else if (VvVpnService.accountRunning()) {
            val active = activeServer
            val proof = activeProof
            if (proof == null || current.nodes.none { it.id == active } ||
                !VvVpnService.renewAccount(proof, current.expiresAt!!)) invalidateTunnel()
        }
    }

    private fun handle(error: Exception, epoch: Long) {
        if (closed || generation != epoch) return
        if (error is StaleConnectResponse) {
            reset()
            fault = ConnectFault.STALE
            return
        }
        val failure = error as? ApiFailure
        val classified = connectFault(error)
        when {
            classified in setOf(ConnectFault.LOGIN, ConnectFault.UNSUPPORTED, ConnectFault.DENIED, ConnectFault.STALE) -> reset()
            classified == ConnectFault.CANONICAL -> {
                // Keep manual profiles untouched, but never present account data as fresh after
                // canonical routing rejected verification.
                reset()
            }
            failure?.code in setOf("server_unavailable", "config_unavailable") -> {
                if (activeServer != null && activeServer == selected) invalidateTunnel()
                status = null
            }
        }
        fault = classified
    }

    private fun reset() {
        generation++
        verified = null
        selected = null
        status = null
        fault = null
        invalidateTunnel()
    }

    private fun invalidateTunnel() {
        activeServer = null
        activeProof = null
        VvVpnService.invalidateAccount()
    }

    private class StaleConnectResponse : Exception()
}

private class ConnectAccountViewModel(val controller: ConnectAccount) : ViewModel() {
    override fun onCleared() = controller.close()
}

private tailrec fun Context.activityOwner(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext.activityOwner()
    else -> null
}

@Composable
internal fun rememberConnectAccount(api: NativeApi, resumeSignal: Any?, sessionEpoch: Any?): ConnectAccount {
    val context = LocalContext.current
    val owner = context.activityOwner()
    val app = context.applicationContext
    val controller = remember(owner, app) {
        if (owner == null) ConnectAccount(app, api)
        else ViewModelProvider(owner, object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return ConnectAccountViewModel(ConnectAccount(app, api)) as T
            }
        })[ConnectAccountViewModel::class.java].controller
    }
    DisposableEffect(controller, owner == null) { onDispose { if (owner == null) controller.close() } }
    // A soft refresh is not a logout. Revoke when the canonical stamp or verified
    // actor changes, not when the activity is recreated or a mirror refreshes.
    LaunchedEffect(controller, sessionEpoch, resumeSignal) { controller.refresh() }
    LaunchedEffect(controller) {
        while (true) {
            delay(20_000)
            controller.refresh()
        }
    }
    return controller
}
