package space.vvvion.shell

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class NativeChatModel(val id: String, val label: String, val premium: Boolean)

/** One in-memory transcript per signed-in owner and origin, independent of the selected tab. */
internal class NativeChatSession {
    val turns = mutableStateListOf<NativeTurn>()
    val chatId = mutableStateOf(UUID.randomUUID().toString())
    val draft = mutableStateOf("")
    val models = mutableStateOf<List<NativeChatModel>>(emptyList())
    val selected = mutableStateOf("")
    val catalogLoading = mutableStateOf(true)
    val job = mutableStateOf<Job?>(null)
    val stopping = mutableStateOf(false)
    val error = mutableStateOf<Int?>(null)
    val loginNeeded = mutableStateOf(false)
    val retryTurn = mutableStateOf<String?>(null)
    var stopJob: Job? = null

    fun close() {
        job.value?.cancel()
        stopJob?.cancel()
        turns.clear()
        draft.value = ""
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NativeChat(
    api: NativeApi, session: NativeChatSession, scope: CoroutineScope,
    onLogin: () -> Unit, onWeb: (String) -> Unit,
) {
    key(session) {
        val turns = session.turns
        var chatId by session.chatId
        var draft by session.draft
        var models by session.models
        var selected by session.selected
        var catalogLoading by session.catalogLoading
        var catalogAttempt by remember { mutableIntStateOf(0) }
        var modelSheet by remember { mutableStateOf(false) }
        var resetDialog by remember { mutableStateOf(false) }
        var job by session.job
        var stopping by session.stopping
        var error by session.error
        var loginNeeded by session.loginNeeded
        var retryTurn by session.retryTurn
        val listState = rememberLazyListState()
        val clipboard = LocalClipboardManager.current
        var modelQuery by remember { mutableStateOf("") }

        LaunchedEffect(catalogAttempt) {
            fun applyCatalog(catalog: JSONObject) {
                val entries = catalog.optJSONArray("models") ?: JSONArray()
                models = (0 until entries.length()).mapNotNull { i ->
                    val entry = entries.optJSONObject(i) ?: return@mapNotNull null
                    if (entry.optString("type") != "chat") return@mapNotNull null
                    val id = entry.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    NativeChatModel(id, entry.optString("displayName").ifBlank { id }, entry.optBoolean("premium"))
                }.distinctBy { it.id }
                if (models.none { it.id == selected }) {
                    val default = catalog.optString("default")
                    selected = models.firstOrNull { it.id == default }?.id ?: models.firstOrNull()?.id.orEmpty()
                }
            }
            catalogLoading = true
            try {
                if (models.isEmpty()) api.cached("/models")?.let(::applyCatalog)
                applyCatalog(api.get("/models", publicCache = true))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the last known public model list across a temporary outage.
            } finally {
                catalogLoading = false
            }
        }

        fun send(prompt: String, replacing: String? = null) {
            if (job != null || stopping || selected.isBlank() || prompt.isBlank()) return
            if (replacing == null && turns.size >= 50) turns.removeAt(0)
            val index = if (replacing == null) turns.size else turns.indexOfLast { it.id == replacing }
            if (index < 0 || (replacing != null && index != turns.lastIndex)) return
            val previous = turns.take(index)
            val model = selected
            val generationChatId = chatId
            val turn = NativeTurn(UUID.randomUUID().toString(), prompt)
            if (replacing == null) turns.add(turn) else turns[index] = turn
            draft = ""
            error = null
            loginNeeded = false
            retryTurn = null
            job = scope.launch {
                var done = false
                var streamError: String? = null
                var clipped = false
                val output = StringBuilder()
                try {
                    // The client may resume the same generation. Only a user action starts a new key.
                    val body = withContext(Dispatchers.Default) { chatPayload(previous, prompt, model, generationChatId) }
                    api.streamChat(body, turn.id) { event -> withContext(Dispatchers.Main.immediate) {
                        if (!event.code.isNullOrBlank() || !event.error.isNullOrBlank()) {
                            streamError = event.code ?: "stream_error"
                        }
                        event.delta?.let { delta ->
                            val count = minOf(delta.length, 96_000 - output.length)
                            if (count < delta.length) clipped = true
                            if (count > 0) {
                                output.append(delta, 0, count)
                                turns[index] = turn.copy(answer = output.toString())
                            }
                        }
                        if (event.done) done = true
                    } }
                    if (done && streamError == null && output.isNotBlank()) {
                        turns[index] = turns[index].copy(complete = !clipped)
                        if (clipped) error = R.string.native_chat_clipped
                    } else {
                        loginNeeded = streamError in setOf("unauthorized", "account_required") ||
                            (streamError == "forbidden" && models.none { it.id == selected && it.premium })
                        error = when (streamError) {
                            "unauthorized", "account_required" -> R.string.native_chat_need_login
                            "forbidden" -> R.string.native_chat_access
                            "rate_limited" -> R.string.native_chat_limit
                            else -> R.string.native_chat_incomplete
                        }
                        retryTurn = turn.id.takeUnless { loginNeeded }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiFailure) {
                    loginNeeded = e.status == 401
                    error = when (e.status) {
                        401 -> R.string.native_chat_need_login
                        403 -> R.string.native_chat_feature_access
                        429 -> R.string.native_chat_pick_other
                        else -> R.string.native_chat_incomplete
                    }
                    retryTurn = turn.id.takeUnless { loginNeeded }
                } catch (_: Exception) {
                    error = R.string.native_chat_disconnect
                    retryTurn = turn.id
                } finally {
                    job = null
                }
            }
        }

        fun stop() {
            if (stopping) return
            val active = job ?: return
            val activeChatId = chatId
            val lastId = turns.lastOrNull()?.id
            stopping = true
            active.cancel()
            session.stopJob = scope.launch {
                try {
                    api.stopChat(activeChatId)
                    error = R.string.native_chat_stopped
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Isolate the next request from a server job we couldn't confirm stopped.
                    chatId = UUID.randomUUID().toString()
                    error = R.string.native_chat_stop_unconfirmed
                } finally {
                    retryTurn = lastId
                    stopping = false
                }
            }
        }

        LaunchedEffect(turns.size) {
            if (turns.isNotEmpty()) listState.scrollToItem(turns.size)
        }

        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.native_chat_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.native_chat_subtitle), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalButton(
                    onClick = { modelQuery = ""; modelSheet = true },
                    modifier = Modifier.widthIn(max = 170.dp).heightIn(min = 48.dp),
                    enabled = models.isNotEmpty() && job == null && !stopping,
                ) {
                    Text(models.firstOrNull { it.id == selected }?.label ?: stringResource(R.string.native_chat_model),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (turns.isNotEmpty()) {
                TextButton(onClick = { resetDialog = true }, enabled = job == null && !stopping) { Text(stringResource(R.string.native_chat_new)) }
            }
            if (models.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (catalogLoading) stringResource(R.string.native_chat_loading) else stringResource(R.string.native_chat_unavailable),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                    if (!catalogLoading) TextButton(onClick = { catalogAttempt++ }) { Text(stringResource(R.string.native_chat_refresh)) }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    if (turns.isEmpty()) {
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.native_chat_welcome), style = MaterialTheme.typography.headlineSmall)
                                Text(stringResource(R.string.native_chat_privacy))
                            }
                        }
                    }
                }
                items(turns, key = { it.id }) { turn ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Surface(Modifier.align(Alignment.End).widthIn(max = 540.dp),
                            color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp)) {
                            SelectionContainer { Text(turn.prompt, Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                                style = MaterialTheme.typography.bodyLarge) }
                        }
                        if (turn.answer.isNotEmpty()) {
                            val streaming = (job != null || stopping) && turns.lastOrNull()?.id == turn.id
                            Surface(Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                                color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(24.dp)) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SelectionContainer {
                                        NativeChatAnswer(turn.answer, streaming, onWeb = { onWeb("/") })
                                    }
                                    if (!streaming) {
                                        TextButton(onClick = { clipboard.setText(AnnotatedString(turn.answer)) },
                                            modifier = Modifier.heightIn(min = 48.dp)) {
                                            Text(stringResource(R.string.native_chat_copy_answer))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (job != null || stopping) {
                Text(if (stopping) stringResource(R.string.native_chat_stopping) else stringResource(R.string.native_chat_working),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            error?.let {
                Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (loginNeeded) TextButton(onClick = onLogin) { Text(stringResource(R.string.native_chat_login)) }
            retryTurn?.let { id ->
                TextButton(enabled = selected.isNotBlank() && job == null && !stopping, onClick = {
                    turns.lastOrNull()?.takeIf { it.id == id }?.let { send(it.prompt, id) }
                }) { Text(stringResource(R.string.native_chat_retry)) }
            }
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(26.dp)) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    OutlinedTextField(
                        value = draft, onValueChange = { if (it.length <= NativeDraftLimit) draft = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.native_chat_input)) },
                        minLines = 1, maxLines = 4, shape = RoundedCornerShape(18.dp),
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { onWeb("/") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.native_chat_web))
                        }
                        if (job != null || stopping) {
                            OutlinedButton(onClick = ::stop, enabled = !stopping, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.native_chat_stop))
                            }
                        } else {
                            Button(onClick = { send(draft.trim()) }, enabled = draft.isNotBlank() && selected.isNotBlank(),
                                modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.native_chat_send))
                            }
                        }
                    }
                }
            }
        }

        if (resetDialog) {
            AlertDialog(onDismissRequest = { resetDialog = false },
                title = { Text(stringResource(R.string.native_chat_reset_title)) },
                text = { Text(stringResource(R.string.native_chat_reset_body)) },
                dismissButton = { TextButton(onClick = { resetDialog = false }) { Text(stringResource(R.string.native_chat_cancel)) } },
                confirmButton = { TextButton(onClick = {
                    turns.clear()
                    chatId = UUID.randomUUID().toString()
                    draft = ""
                    error = null
                    retryTurn = null
                    loginNeeded = false
                    resetDialog = false
                }) { Text(stringResource(R.string.native_chat_start)) } })
        }
        if (modelSheet) {
            ModalBottomSheet(onDismissRequest = { modelSheet = false }) {
                Text(stringResource(R.string.native_chat_model_title), Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = modelQuery, onValueChange = { modelQuery = it.take(100) },
                    label = { Text(stringResource(R.string.native_chat_model_search)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(16.dp))
                val filter = modelQuery.trim()
                val filtered = remember(models, filter) { models.filter {
                    filter.isEmpty() || it.label.contains(filter, ignoreCase = true) || it.id.contains(filter, ignoreCase = true)
                } }
                if (filtered.isEmpty()) Text(stringResource(R.string.native_chat_model_no_results),
                    Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(filtered, key = { it.id }) { model ->
                        TextButton(onClick = { selected = model.id; modelSheet = false },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(model.label + if (model.premium) " · Premium" else "", Modifier.weight(1f))
                            if (model.id == selected) Text(stringResource(R.string.native_chat_selected))
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
