package space.vvvion.shell

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class CanonicalAccount(val id: String, val name: String, val handle: String?)

@Composable
internal fun NativeSignIn(
    api: NativeApi,
    onSignedIn: () -> Unit,
    onWebLogin: () -> Unit,
    modifier: Modifier = Modifier,
    onSignedOut: () -> Unit = {},
) {
    var account by remember(api) { mutableStateOf<CanonicalAccount?>(null) }
    var checking by remember(api) { mutableStateOf(true) }
    var signingOut by remember(api) { mutableStateOf(false) }
    var problem by remember(api) { mutableIntStateOf(0) }
    var check by remember(api) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api, check) {
        checking = true
        problem = 0
        account = null
        try {
            val user = api.connectMe().optJSONObject("user")
            val id = user?.optString("id")?.takeIf { it.isNotBlank() }
            if (user != null && id != null) {
                val handle = (user.opt("handle") as? String)?.takeIf { it.isNotBlank() }
                account = CanonicalAccount(id, user.optString("name"), handle)
            } else problem = R.string.native_auth_check_error
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiFailure) {
            if (e.status != 401) problem = R.string.native_auth_check_error
        } catch (_: Exception) {
            problem = R.string.native_auth_check_error
        } finally {
            checking = false
        }
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            NativeBrandMark(Modifier.size(46.dp))
            Text(stringResource(R.string.native_auth_title), style = MaterialTheme.typography.headlineSmall)
            val active = account
            when {
                checking -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.native_auth_checking))
                }
                active != null -> {
                    if (active.name.isNotBlank()) Text(active.name, style = MaterialTheme.typography.titleLarge)
                    active.handle?.let { Text("@" + it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(stringResource(R.string.native_auth_active))
                    if (problem != 0) Text(stringResource(problem), color = MaterialTheme.colorScheme.error)
                    Button(onClick = onSignedIn, enabled = !signingOut, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.native_auth_return))
                    }
                    OutlinedButton(
                        enabled = !signingOut,
                        onClick = {
                            signingOut = true
                            problem = 0
                            scope.launch {
                                try {
                                    api.signOutCanonical()
                                    account = null
                                    onSignedOut()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    problem = R.string.native_auth_sign_out_error
                                } finally {
                                    signingOut = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(if (signingOut) R.string.native_auth_signing_out else R.string.native_auth_sign_out)) }
                }
                else -> {
                    Text(stringResource(R.string.native_auth_explainer), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (problem != 0) Text(stringResource(problem), color = MaterialTheme.colorScheme.error)
                    Button(onClick = onWebLogin, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.native_auth_continue))
                    }
                    if (problem != 0) OutlinedButton(onClick = { check++ }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.native_auth_retry))
                    }
                }
            }
        }
    }
}
