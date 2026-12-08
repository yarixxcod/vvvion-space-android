package space.vvvion.shell

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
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
    var responseClockMs = 0L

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
    onLogin: () -> Unit, onWeb: (String) -> Unit, onComposerFocus: (Boolean) -> Unit = {},
) {
    val focusCallback by rememberUpdatedState(onComposerFocus)
    DisposableEffect(session) { onDispose { focusCallback(false) } }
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
            session.responseClockMs = SystemClock.elapsedRealtime()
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

        val busy = job != null || stopping
        val scrollScope = rememberCoroutineScope()
        val latestId = turns.lastOrNull()?.id
        var jumpRequest by remember { mutableIntStateOf(0) }
        val reduceMotion = LocalContext.current.let { context ->
            remember(context) {
                android.provider.Settings.Global.getFloat(context.contentResolver,
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            }
        }
        var followTail by rememberSaveable { mutableStateOf(false) }
        val tailGesture = remember(listState) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) followTail = false
                    return Offset.Zero
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && consumed.y + available.y < 0f && !listState.canScrollForward) {
                        followTail = true
                    }
                    return Offset.Zero
                }
            }
        }
        val canJump by remember(listState) { derivedStateOf { listState.canScrollForward && !followTail } }

        // A new send, down tap, or manually returning to the end opts in.
        // Buffered updates avoid issuing one scroll per token and direct user scrolling takes priority.
        LaunchedEffect(jumpRequest) {
            if (jumpRequest > 0 && turns.isNotEmpty()) {
                followTail = true
                listState.scrollToItem(turns.size)
            }
        }
        LaunchedEffect(session, listState, reduceMotion) {
            snapshotFlow { listState.layoutInfo.let { layout ->
                val tail = layout.visibleItemsInfo.lastOrNull()
                Triple(tail?.index, tail?.size, tail?.offset?.let { it - layout.viewportEndOffset })
            } to turns.lastOrNull()?.answer?.length }.conflate().collect {
                delay(85)
                if (followTail && turns.isNotEmpty() && !listState.isScrollInProgress && listState.canScrollForward) {
                    val currentTail = listState.layoutInfo.visibleItemsInfo.lastOrNull()
                    if (reduceMotion || currentTail == null || currentTail.index < turns.lastIndex) {
                        listState.scrollToItem(turns.size)
                    } else {
                        listState.animateScrollToItem(turns.size)
                    }
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Use the real available height after IME insets, not the device orientation.
            val compactHeight = maxHeight < 300.dp
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(if (compactHeight) 2.dp else 6.dp)) {
                ChatModelHeader(
                    modelName = models.firstOrNull { it.id == selected }?.label
                        ?: stringResource(R.string.native_chat_model),
                    modelEnabled = models.isNotEmpty() && !busy,
                    canReset = turns.isNotEmpty() && !busy,
                    onModel = { modelQuery = ""; modelSheet = true },
                    onReset = { resetDialog = true },
                    onLogin = onLogin,
                )
                if (models.isEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(if (catalogLoading) R.string.native_chat_loading else R.string.native_chat_unavailable),
                            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        if (!catalogLoading) TextButton(onClick = { catalogAttempt++ }) { Text(stringResource(R.string.native_chat_refresh)) }
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (turns.isEmpty()) {
                        if (!compactHeight) ChatEmptyState { draft = it }
                    } else {
                        LazyColumn(Modifier.fillMaxSize().nestedScroll(tailGesture), state = listState,
                            contentPadding = PaddingValues(top = 12.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
                            items(turns, key = { it.id }) { turn ->
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                                    Surface(Modifier.align(Alignment.End).widthIn(max = 540.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        shape = RoundedCornerShape(topStart = 21.dp, topEnd = 21.dp, bottomEnd = 6.dp, bottomStart = 21.dp)) {
                                        SelectionContainer { Text(turn.prompt, Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
                                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp)) }
                                    }
                                    val latest = turn.id == latestId
                                    val streaming = busy && latest
                                    if (turn.answer.isNotEmpty()) {
                                        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                                            SelectionContainer {
                                                NativeChatAnswer(turn.answer, streaming, onWeb = { onWeb("/") })
                                            }
                                            if (!streaming) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    ChatIconButton("copy", stringResource(R.string.native_chat_copy_answer)) {
                                                        clipboard.setText(AnnotatedString(turn.answer))
                                                    }
                                                    if (latest && turn.complete && selected.isNotBlank()) {
                                                        ChatIconButton("retry", stringResource(R.string.native_chat_retry)) {
                                                            send(turn.prompt, turn.id)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (streaming) ChatTyping(stopping, turn.answer.isNotEmpty(), session.responseClockMs, reduceMotion)
                                }
                            }
                            item(key = "chat-bottom") { Spacer(Modifier.height(16.dp)) }
                        }
                        if (canJump) {
                            val jumpLabel = stringResource(R.string.chat_redesign_jump)
                            FilledTonalIconButton(
                                onClick = {
                                    scrollScope.launch {
                                        followTail = true
                                        val index = turns.size
                                        if (reduceMotion) listState.scrollToItem(index) else listState.animateScrollToItem(index)
                                    }
                                },
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).size(48.dp)
                                    .semantics { contentDescription = jumpLabel },
                            ) { ChatGlyph("down") }
                        }
                    }
                }

                error?.let {
                    Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (loginNeeded) TextButton(onClick = onLogin) { Text(stringResource(R.string.native_chat_login)) }
                retryTurn?.let { id ->
                    TextButton(enabled = selected.isNotBlank() && !busy, onClick = {
                        turns.lastOrNull()?.takeIf { it.id == id }?.let { send(it.prompt, id) }
                    }) { Text(stringResource(R.string.native_chat_retry)) }
                }
                ChatComposer(
                    draft, { if (it.length <= NativeDraftLimit) draft = it },
                    busy, stopping, draft.isNotBlank() && selected.isNotBlank(),
                    compact = compactHeight,
                    onFocus = { focusCallback(it) },
                    onWeb = { onWeb("/") },
                    onAction = {
                        if (busy) stop()
                        else if (draft.isNotBlank() && selected.isNotBlank()) {
                            send(draft.trim())
                            jumpRequest++
                        }
                    },
                )
                Spacer(Modifier.height(2.dp))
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


@Composable
private fun ChatModelHeader(
    modelName: String, modelEnabled: Boolean, canReset: Boolean,
    onModel: () -> Unit, onReset: () -> Unit, onLogin: () -> Unit,
) {
    val selectModel = stringResource(R.string.native_chat_model_title)
    val color = MaterialTheme.colorScheme
    val pill = RoundedCornerShape(24.dp)
    Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(pill)
                .background(color.surfaceContainerHigh)
                .clickable(enabled = modelEnabled, role = Role.Button, onClickLabel = selectModel, onClick = onModel)
                .padding(start = 9.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(painterResource(R.drawable.vv_brand_mark), null, Modifier.size(26.dp), contentScale = ContentScale.Fit)
            Text(modelName, Modifier.weight(1f),
                color = color.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            CompositionLocalProvider(LocalContentColor provides color.onSurfaceVariant) {
                ChatGlyph("chevron", Modifier.size(17.dp))
            }
        }
        ChatIconButton("new", stringResource(R.string.native_chat_new), enabled = canReset, action = onReset)
        ChatIconButton("account", stringResource(R.string.chat_redesign_account), action = onLogin)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatEmptyState(onSuggestion: (String) -> Unit) {
    val suggestions = listOf(
        R.string.chat_redesign_suggest_learn, R.string.chat_redesign_suggest_plan, R.string.chat_redesign_suggest_write,
    )
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Text(stringResource(R.string.chat_redesign_welcome),
                color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                suggestions.forEach { id ->
                    val prompt = stringResource(id)
                    SuggestionChip(onClick = { onSuggestion(prompt) },
                        label = { Text(prompt, style = MaterialTheme.typography.bodyMedium) },
                        modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            Text(stringResource(R.string.native_chat_privacy), textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ChatComposer(
    draft: String, onDraft: (String) -> Unit, busy: Boolean, stopping: Boolean, canSend: Boolean,
    onFocus: (Boolean) -> Unit, onWeb: () -> Unit, onAction: () -> Unit, compact: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val enabled = if (busy) !stopping else canSend
    val actionName = stringResource(if (busy) R.string.native_chat_stop else R.string.native_chat_send)
    val inputHint = stringResource(R.string.native_chat_input)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp),
        color = scheme.surfaceContainerHigh, contentColor = scheme.onSurface) {
        Row(Modifier.padding(horizontal = 5.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            ChatIconButton("attach", stringResource(R.string.native_chat_web), action = onWeb)
            BasicTextField(
                value = draft, onValueChange = onDraft,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .onFocusChanged { onFocus(it.isFocused) }
                    .semantics { contentDescription = inputHint },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface, lineHeight = 24.sp),
                cursorBrush = SolidColor(scheme.primary), singleLine = compact, maxLines = if (compact) 1 else 4,
                decorationBox = { input ->
                    Box(Modifier.fillMaxWidth().padding(vertical = if (compact) 5.dp else 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) Text(inputHint, color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clearAndSetSemantics { })
                        input()
                    }
                },
            )
            IconButton(
                onClick = onAction, enabled = enabled, modifier = Modifier.size(48.dp)
                    .semantics { contentDescription = actionName },
            ) {
                val glyphColor = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant
                Surface(Modifier.size(36.dp), shape = CircleShape,
                    color = if (enabled) scheme.primary else scheme.surfaceContainerHighest, contentColor = glyphColor) {
                    Box(contentAlignment = Alignment.Center) {
                        ChatGlyph(if (busy) "stop" else "send", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatTyping(stopping: Boolean, received: Boolean, startedMs: Long, reduceMotion: Boolean) {
    val colors = MaterialTheme.colorScheme
    val emphasis = if (stopping) colors.onSurfaceVariant else colors.primary
    var elapsed by remember(startedMs) { mutableLongStateOf(0L) }
    LaunchedEffect(startedMs) {
        while (startedMs > 0) {
            elapsed = ((SystemClock.elapsedRealtime() - startedMs) / 1000).coerceAtLeast(0)
            delay(1000)
        }
    }
    val status = when {
        stopping -> R.string.native_chat_stopping
        received -> R.string.chat_redesign_receiving
        else -> R.string.chat_redesign_waiting
    }
    val frame = if (!reduceMotion && !stopping) {
        val transition = rememberInfiniteTransition(label = "response shimmer")
        transition.animateFloat(
            initialValue = -0.5f, targetValue = 1.5f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 1450, easing = LinearEasing)),
            label = "response highlight",
        )
    } else null
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(36.dp, 3.dp).clip(CircleShape)) {
            drawRect(colors.surfaceContainerHighest)
            val fraction = frame?.value
            if (fraction == null) {
                drawRect(emphasis, size = Size(size.width * .42f, size.height))
            } else {
                val head = size.width * fraction
                val band = size.width * .45f
                drawRect(Brush.horizontalGradient(
                    0f to emphasis.copy(alpha = 0f), .5f to emphasis, 1f to emphasis.copy(alpha = 0f),
                    startX = head - band, endX = head + band,
                ))
            }
        }
        Text(stringResource(status), Modifier.weight(1f, fill = false)
            .semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        if (startedMs > 0 && elapsed >= 2L) {
            Text(stringResource(R.string.chat_redesign_elapsed, elapsed.coerceAtMost(86_400L)),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

@Composable
private fun ChatIconButton(
    glyph: String, description: String, enabled: Boolean = true, action: () -> Unit,
) {
    IconButton(onClick = action, enabled = enabled,
        modifier = Modifier.size(48.dp).semantics { contentDescription = description }) {
        ChatGlyph(glyph)
    }
}

@Composable
private fun ChatGlyph(glyph: String, modifier: Modifier = Modifier.size(22.dp)) {
    val color = LocalContentColor.current
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        fun p(x: Float, y: Float) = Offset(x * scale, y * scale)
        fun segment(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(color, p(x1, y1), p(x2, y2), strokeWidth = scale * 1.8f, cap = StrokeCap.Round)
        }
        fun trace(path: Path.() -> Unit) {
            drawPath(Path().apply(path), color, style = Stroke(width = scale * 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        when (glyph) {
            "send" -> {
                segment(12f, 19f, 12f, 5f); segment(6f, 11f, 12f, 5f); segment(12f, 5f, 18f, 11f)
            }
            "down" -> {
                segment(12f, 5f, 12f, 19f); segment(6f, 13f, 12f, 19f); segment(12f, 19f, 18f, 13f)
            }
            "chevron" -> {
                segment(6f, 9f, 12f, 15f); segment(12f, 15f, 18f, 9f)
            }
            "stop" -> drawRoundRect(color, topLeft = p(6f, 6f), size = Size(12f * scale, 12f * scale),
                cornerRadius = CornerRadius(2f * scale))
            "new" -> {
                segment(5f, 12f, 19f, 12f); segment(12f, 5f, 12f, 19f)
            }
            "account" -> {
                drawCircle(color, center = p(12f, 7.5f), radius = 3.2f * scale, style = Stroke(1.8f * scale))
                trace { moveTo(5f * scale, 20f * scale)
                    cubicTo(5f * scale, 12f * scale, 19f * scale, 12f * scale, 19f * scale, 20f * scale) }
            }
            "attach" -> trace {
                moveTo(9f * scale, 14f * scale)
                lineTo(15f * scale, 8f * scale)
                cubicTo(17f * scale, 6f * scale, 19f * scale, 8f * scale, 17f * scale, 10f * scale)
                lineTo(10f * scale, 17f * scale)
                cubicTo(6f * scale, 21f * scale, 2f * scale, 17f * scale, 6f * scale, 13f * scale)
                lineTo(14f * scale, 5f * scale)
                cubicTo(19f * scale, 0f, 24f * scale, 6f * scale, 19f * scale, 11f * scale)
                lineTo(11f * scale, 19f * scale)
            }
            "copy" -> {
                drawRoundRect(color, topLeft = p(9f, 8f), size = Size(11f * scale, 13f * scale),
                    cornerRadius = CornerRadius(1.7f * scale), style = Stroke(1.8f * scale))
                trace { moveTo(5f * scale, 15f * scale); lineTo(5f * scale, 3f * scale); lineTo(15f * scale, 3f * scale) }
            }
            "retry" -> {
                drawArc(color, 0f, 300f, false, topLeft = p(5f, 5f), size = Size(14f * scale, 14f * scale),
                    style = Stroke(width = 1.8f * scale, cap = StrokeCap.Round))
                segment(15.5f, 8f, 20f, 8f); segment(20f, 3.5f, 20f, 8f)
            }
        }
    }
}
