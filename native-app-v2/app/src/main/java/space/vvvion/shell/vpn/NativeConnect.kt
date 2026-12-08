package space.vvvion.shell.vpn

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import space.vvvion.shell.R
import java.text.DateFormat
import java.util.Date

private const val CABINET = "/?place=services&svc=vpn"
private const val MAX_LINK = 1024

@Composable
internal fun NativeConnect(
    onWeb: (String) -> Unit,
    subscriptionLink: String? = null,
    account: ConnectAccount? = null,
    onCanonicalLogin: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val store = remember(app) { VpnStore(app) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(VvVpnService.state()) }
    var problem by remember { mutableStateOf(VvVpnService.problem()) }
    var saved by remember { mutableStateOf(JSONObject()) }
    var profile by remember { mutableStateOf<VpnProfile?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(VpnSubscription.running()) }
    var feedback by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<VpnProfile?>(null) }
    var input by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectingAccount by remember { mutableStateOf(false) }
    var manualMode by remember { mutableStateOf(account == null) }
    var pendingAccount by remember { mutableStateOf<ConnectAccount.Prepared?>(null) }
    var accountConsent by remember { mutableStateOf(false) }

    DisposableEffect(account) {
        account?.visible(true)
        onDispose { account?.visible(false) }
    }
    LaunchedEffect(account) { account?.refresh(force = true) }
    LaunchedEffect(pendingAccount) {
        if (pendingAccount != null) {
            kotlinx.coroutines.delay(AccountVpnLease.START_WINDOW_MS)
            pendingAccount = null
        }
    }

    suspend fun reload() {
        try {
            val current = withContext(Dispatchers.IO) {
                val data = VpnCache.migrate(store.read())
                data to VpnCache.profile(data)
            }
            saved = current.first
            profile = current.second
            refreshing = VpnSubscription.running()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            feedback = R.string.vpn_native_storage_error
        } finally {
            loading = false
        }
    }

    DisposableEffect(app) {
        val session = VpnSession.Listener {
            state = it
            problem = VvVpnService.problem()
        }
        val refresh = VpnSubscription.Listener { scope.launch { reload() } }
        VvVpnService.addListener(session)
        VpnSubscription.addListener(refresh)
        // Read after registration so a change cannot fall into a window between read and subscribe.
        state = VvVpnService.state()
        problem = VvVpnService.problem()
        onDispose {
            VvVpnService.removeListener(session)
            VpnSubscription.removeListener(refresh)
        }
    }
    LaunchedEffect(app) {
        reload()
        if (VpnProfile.validUrl(saved.optString("url"))) {
            VpnSubscription.refresh(app, false)
            refreshing = VpnSubscription.running()
        }
    }
    LaunchedEffect(subscriptionLink) {
        if (subscriptionLink != null && subscriptionLink.length <= MAX_LINK &&
            VpnProfile.validUrl(subscriptionLink) && !VpnSession.active(state) && !busy) {
            input = subscriptionLink
            manualMode = true
            importing = true
        }
    }

    fun connect() {
        try {
            VvVpnService.connect(context)
        } catch (_: Exception) {
            feedback = R.string.vpn_problem_engine
        }
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK && !VpnSession.active(VvVpnService.state())) connect()
        else if (it.resultCode != Activity.RESULT_OK) feedback = R.string.vpn_permission_denied
    }
    val confirmAccount = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val prepared = pendingAccount
        pendingAccount = null
        accountConsent = false
        if (it.resultCode != Activity.RESULT_OK) {
            feedback = R.string.vpn_permission_denied
        } else if (prepared == null || account?.launch(prepared) != true) {
            // A recreated screen has no retained credential; never fall back to the manual profile.
            feedback = R.string.vpn_account_retry
        }
    }
    val active = VpnSession.active(state)
    val waiting = state == VpnSession.State.STARTING || state == VpnSession.State.RECONNECTING
    val hasLink = VpnProfile.validUrl(saved.optString("url"))
    val options = profile?.nodes.orEmpty()
    val selected = saved.optInt("selected", -1)
    val accountStatus = account?.status
    val currentAccountNode = accountStatus?.nodes?.firstOrNull { it.id == account?.selected }
    val accountEnabled = account != null && !manualMode
    val planIsActive = accountStatus?.access == ConnectAccountWire.Access.ACTIVE &&
        (accountStatus?.expiresAt ?: 0L) > System.currentTimeMillis()
    val title = stringResource(R.string.vpn_native_brand)
    val statusText = stringResource(VpnText.stateText(state))
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < .2f
    val cardSurface = if (dark) Color(0xFF141418) else scheme.surface
    val cardLine = if (dark) Color(0x1FFFFFFF) else scheme.outlineVariant
    val connectAccent = if (dark) Color(0xFF8B7CF6) else scheme.primary
    val connectInk = if (dark) Color(0xFF131021) else scheme.onPrimary
    val formatQuota = profile?.quota?.let { quota ->
        val total = quota.total()
        val up = quota.upload()
        val down = quota.download()
        if (total != null && up != null && down != null) {
            val remaining = (total - up.coerceIn(0L, total) - down.coerceIn(0L, total)).coerceAtLeast(0L)
            stringResource(R.string.vpn_quota_left, android.text.format.Formatter.formatFileSize(context, remaining),
                android.text.format.Formatter.formatFileSize(context, total))
        } else if (total != null) {
            stringResource(R.string.vpn_quota_unknown_usage, android.text.format.Formatter.formatFileSize(context, total))
        } else null
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                OutlinedCard(shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, cardLine),
                    colors = CardDefaults.outlinedCardColors(containerColor = cardSurface, contentColor = scheme.onSurface)) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        Text(statusText, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        if (waiting || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Button(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = connectAccent, contentColor = connectInk),
                            enabled = active || (!loading && !busy && if (accountEnabled)
                                planIsActive && currentAccountNode != null && account?.loading != true && account?.fault == null && !accountConsent
                                else options.isNotEmpty()),
                            onClick = {
                                feedback = 0
                                if (active) {
                                    VvVpnService.disconnect(context)
                                } else if (accountEnabled && account != null) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            val prepared = account.prepare() ?: return@launch
                                            val request = VpnService.prepare(context)
                                            if (request == null) {
                                                if (!account.launch(prepared)) feedback = R.string.vpn_account_retry
                                            } else {
                                                pendingAccount = prepared
                                                accountConsent = true
                                                confirmAccount.launch(request)
                                            }
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            pendingAccount = null
                                            accountConsent = false
                                            feedback = R.string.vpn_problem_permission
                                        } finally {
                                            busy = false
                                        }
                                    }
                                } else {
                                    try {
                                        val request = VpnService.prepare(context)
                                        if (request == null) connect() else consent.launch(request)
                                    } catch (_: Exception) {
                                        feedback = R.string.vpn_problem_permission
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(if (active) R.string.vpn_disconnect else R.string.vpn_connect))
                        }
                        VpnText.problem(context, problem)?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (feedback != 0) item {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Text(stringResource(feedback), Modifier.fillMaxWidth().padding(16.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (account != null) item {
                OutlinedCard(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, cardLine),
                    colors = CardDefaults.outlinedCardColors(containerColor = cardSurface, contentColor = scheme.onSurface)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.vpn_account_heading), style = MaterialTheme.typography.titleMedium)
                        if (account.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        accountStatus?.let { sub ->
                            val access = when (sub.access) {
                                ConnectAccountWire.Access.ACTIVE -> if (planIsActive) R.string.vpn_account_ready else R.string.vpn_account_expired
                                ConnectAccountWire.Access.MISSING -> R.string.vpn_account_none
                                ConnectAccountWire.Access.EXPIRED -> R.string.vpn_account_expired
                                ConnectAccountWire.Access.BLOCKED -> R.string.vpn_account_blocked
                                ConnectAccountWire.Access.QUOTA -> R.string.vpn_account_exhausted
                            }
                            Text(stringResource(access))
                            sub.plan?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                            sub.expiresAt?.let {
                                Text(stringResource(R.string.vpn_expires,
                                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))))
                            }
                            val limit = sub.limit
                            val remaining = sub.remaining
                            if (limit == null || remaining == null) Text(stringResource(R.string.vpn_account_quota_unknown))
                            else Text(stringResource(R.string.vpn_quota_left,
                                android.text.format.Formatter.formatFileSize(context, remaining),
                                android.text.format.Formatter.formatFileSize(context, limit)))
                            currentAccountNode?.let { node ->
                                Text(node.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                OutlinedButton(enabled = !active && !busy && !accountConsent && planIsActive, onClick = {
                                    query = ""; selectingAccount = true
                                }) { Text(stringResource(R.string.vpn_server_picker)) }
                            }
                        }
                        account.fault?.let { issue ->
                            val res = when (issue) {
                                ConnectFault.LOGIN -> R.string.vpn_account_canonical_required
                                ConnectFault.UNSUPPORTED -> R.string.vpn_account_api_unsupported
                                ConnectFault.NETWORK -> R.string.vpn_problem_network
                                ConnectFault.SERVER -> R.string.vpn_account_server_unavailable
                                ConnectFault.CANONICAL -> R.string.vpn_account_gateway
                                ConnectFault.TIMEOUT -> R.string.vpn_account_timeout
                                ConnectFault.SECURE -> R.string.vpn_account_secure
                                ConnectFault.RATE_LIMITED -> R.string.vpn_account_rate_limited
                                ConnectFault.DENIED -> R.string.vpn_account_denied
                                ConnectFault.INVALID, ConnectFault.STALE -> R.string.vpn_account_retry
                            }
                            Text(stringResource(res), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (account.fault == ConnectFault.LOGIN) {
                            if (onCanonicalLogin != null) OutlinedButton(onClick = onCanonicalLogin) {
                                Text(stringResource(R.string.vpn_account_signin))
                            }
                        } else {
                            TextButton(enabled = !account.loading && !busy, onClick = {
                                scope.launch { account.refresh(force = true) }
                            }) { Text(stringResource(R.string.vpn_refresh_now)) }
                        }
                        TextButton(enabled = !active && !busy && !accountConsent, onClick = {
                            manualMode = !manualMode
                        }) {
                            Text(stringResource(if (manualMode) R.string.vpn_account_mode else R.string.vpn_manual_mode))
                        }
                    }
                }
            }
            if (!loading && (manualMode || account == null)) item {
                OutlinedCard(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, cardLine),
                    colors = CardDefaults.outlinedCardColors(containerColor = cardSurface, contentColor = scheme.onSurface)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(if (hasLink) R.string.vpn_subscription else R.string.vpn_empty_title),
                            style = MaterialTheme.typography.titleMedium)
                        if (!hasLink) Text(stringResource(R.string.vpn_empty_body))
                        if (hasLink) {
                            Text(formatQuota ?: stringResource(R.string.vpn_no_quota))
                            profile?.quota?.expire()?.takeIf { it in 1..253402300799L }?.let {
                                Text(stringResource(R.string.vpn_expires,
                                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it * 1000))))
                            }
                            VpnText.updatedAgo(context, saved.optLong("updated"), System.currentTimeMillis())
                                .takeIf { it.isNotEmpty() }?.let { Text(it) }
                            VpnText.refreshError(context, saved.optString("refreshError"))?.let {
                                Text(it, color = MaterialTheme.colorScheme.error)
                            }
                            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                            OutlinedButton(enabled = !busy && !refreshing, onClick = {
                                VpnSubscription.refresh(app, true)
                                refreshing = VpnSubscription.running()
                            }) { Text(stringResource(R.string.vpn_refresh_now)) }
                        }
                        OutlinedButton(enabled = !busy && !active && !refreshing, onClick = {
                            input = ""
                            importing = true
                        }) {
                            Text(stringResource(if (hasLink) R.string.vpn_replace_link else R.string.vpn_paste_link))
                        }
                        TextButton(onClick = { onWeb(CABINET) }) { Text(stringResource(R.string.vpn_open_cabinet)) }
                        if (hasLink) TextButton(enabled = !busy && !active && !refreshing, onClick = { removing = true }) {
                            Text(stringResource(R.string.vpn_native_remove))
                        }
                    }
                }
            }
            if ((manualMode || account == null) && hasLink && options.isNotEmpty()) item {
                val server = options.getOrNull(selected)?.label()?.take(160) ?: stringResource(R.string.vpn_auto)
                OutlinedCard(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, cardLine),
                    colors = CardDefaults.outlinedCardColors(containerColor = cardSurface, contentColor = scheme.onSurface)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.vpn_server_picker), style = MaterialTheme.typography.titleMedium)
                        Text(server, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        OutlinedButton(enabled = !busy && !active && !refreshing, onClick = {
                            query = ""; selecting = true
                        }) { Text(stringResource(R.string.vpn_server)) }
                    }
                }
            }
            if ((manualMode || account == null) && hasLink && options.isEmpty() && profile != null) item {
                VpnText.status(context, profile, System.currentTimeMillis())?.let {
                    Text(it, Modifier.padding(4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                TextButton(onClick = {
                    try { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                    catch (_: Exception) { feedback = R.string.vpn_native_settings_error }
                }) { Text(stringResource(R.string.vpn_system)) }
            }
        }
    }

    if (importing) AlertDialog(
        onDismissRequest = {
            if (!busy) { importing = false; input = ""; preview = null }
        },
        title = { Text(stringResource(if (preview == null) R.string.vpn_import else R.string.vpn_import_preview)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (preview == null) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.take(MAX_LINK); feedback = 0 },
                        label = { Text(stringResource(R.string.vpn_paste_link)) },
                        enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        singleLine = true,
                    )
                } else {
                    val count = preview?.nodes?.size ?: 0
                    Text(stringResource(R.string.vpn_native_import_count, count))
                    preview?.let { VpnText.status(context, it, System.currentTimeMillis()) }?.let { Text(it) }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (feedback != 0) Text(stringResource(feedback), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && (preview == null || preview?.nodes?.isNotEmpty() == true),
                onClick = {
                    val url = input.trim()
                    if (!VpnProfile.validUrl(url)) {
                        feedback = R.string.vpn_bad_link
                    } else {
                        val candidate = preview
                        feedback = 0
                        busy = true
                        scope.launch {
                            try {
                                if (candidate == null) {
                                    preview = withContext(Dispatchers.IO) { VpnProfile.fetch(url, null) }
                                } else if (!VpnSession.active(VvVpnService.state())) {
                                    withContext(Dispatchers.IO) {
                                        store.edit { VpnCache.apply(it, url, candidate, true, System.currentTimeMillis()) }
                                    }
                                    importing = false
                                    input = ""
                                    preview = null
                                    reload()
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                feedback = R.string.vpn_bad_subscription
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            ) {
                Text(stringResource(if (preview == null) R.string.vpn_native_check else R.string.vpn_native_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { importing = false; input = ""; preview = null; feedback = 0 }) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )

    if (selectingAccount && account != null) AlertDialog(
        onDismissRequest = { selectingAccount = false },
        title = { Text(stringResource(R.string.vpn_server_picker)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it.take(100) },
                    label = { Text(stringResource(R.string.vpn_server_search)) }, singleLine = true)
                val optionsForQuery = account.status?.nodes.orEmpty()
                    .filter { it.name.contains(query, ignoreCase = true) }
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    if (optionsForQuery.isEmpty()) item {
                        Text(stringResource(R.string.vpn_server_no_matches), Modifier.padding(12.dp))
                    }
                    items(optionsForQuery, key = { it.id }) { node ->
                        ServerOption(node.name, currentAccountNode?.id == node.id) {
                            selectingAccount = false
                            account.choose(node.id)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { selectingAccount = false }) { Text(stringResource(android.R.string.cancel)) }
        },
    )

    if (selecting) AlertDialog(
        onDismissRequest = { selecting = false },
        title = { Text(stringResource(R.string.vpn_server_picker)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it.take(100) },
                    label = { Text(stringResource(R.string.vpn_server_search)) }, singleLine = true)
                fun select(index: Int) {
                    if (VpnSession.active(VvVpnService.state()) || VpnSubscription.running()) return
                    selecting = false
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                store.edit { data ->
                                    val current = VpnCache.profile(data).nodes
                                    val target = options.getOrNull(index)
                                    // A refreshed list must not redirect a selection to a different server.
                                    val resolved = if (target == null) -1 else current.indexOfFirst { item ->
                                        item.label() == target.label() && item.outbound().toString() == target.outbound().toString()
                                    }
                                    if (target == null || resolved >= 0) data.put("selected", resolved)
                                }
                            }
                            reload()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            feedback = R.string.vpn_native_storage_error
                        } finally {
                            busy = false
                        }
                    }
                }
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    item { ServerOption(stringResource(R.string.vpn_auto), selected == -1) { select(-1) } }
                    val entries = options.withIndex().filter { it.value.label().contains(query, ignoreCase = true) }
                    if (entries.isEmpty() && query.isNotBlank()) item {
                        Text(stringResource(R.string.vpn_server_no_matches), Modifier.padding(12.dp))
                    }
                    items(entries, key = { it.index }) { option ->
                        ServerOption(option.value.label().take(160), selected == option.index) { select(option.index) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { selecting = false }) { Text(stringResource(android.R.string.ok)) }
        },
    )

    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text(stringResource(R.string.vpn_native_remove_question)) },
        confirmButton = {
            TextButton(onClick = {
                removing = false
                if (!VpnSession.active(VvVpnService.state()) && !VpnSubscription.running()) {
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { store.clear() }
                            feedback = 0
                            reload()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            feedback = R.string.vpn_native_storage_error
                        } finally { busy = false }
                    }
                }
            }) { Text(stringResource(R.string.vpn_native_remove)) }
        },
        dismissButton = {
            TextButton(onClick = { removing = false }) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun ServerOption(label: String, current: Boolean, onSelect: () -> Unit) {
    TextButton(onClick = onSelect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = current, onClick = null, modifier = Modifier.padding(end = 10.dp))
            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
