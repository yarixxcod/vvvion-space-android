package space.vvvion.shell

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
    val tools = mutableStateOf(NativeAgentTools())
    var stopJob: Job? = null
    val display = mutableStateMapOf<String, ChatTurnDisplay>()
    val activity = mutableStateMapOf<String, ChatActivity>()

    fun close() {
        job.value?.cancel()
        stopJob?.cancel()
        turns.clear()
        display.clear()
        activity.clear()
        tools.value = NativeAgentTools()
        draft.value = ""
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NativeChat(
    api: NativeApi, session: NativeChatSession, scope: CoroutineScope,
    onLogin: () -> Unit, onWeb: (String) -> Unit, onCircle: () -> Unit,
    onComposerFocus: (Boolean) -> Unit = {},
) {
    val focusCallback by rememberUpdatedState(onComposerFocus)
    DisposableEffect(session) { onDispose { focusCallback(false) } }
    ProvideTextStyle(androidx.compose.ui.text.TextStyle(fontFamily = chatInter)) {
    key(session) {
        val turns = session.turns
        var chatId by session.chatId
        var draft by session.draft
        var models by session.models
        var selected by session.selected
        var catalogLoading by session.catalogLoading
        var catalogAttempt by remember { mutableIntStateOf(0) }
        var modelMenu by remember { mutableStateOf(false) }
        var agentMenu by remember { mutableStateOf(false) }
        var tools by session.tools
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
            if (replacing == null && turns.size >= 50) {
                val removed = turns.removeAt(0).id
                session.display.remove(removed)
                session.activity.remove(removed)
            }
            val index = if (replacing == null) turns.size else turns.indexOfLast { it.id == replacing }
            if (index < 0 || (replacing != null && index != turns.lastIndex)) return
            val previous = turns.take(index)
            val model = selected
            val generationChatId = chatId
            val generationTools = tools
            val turn = NativeTurn(UUID.randomUUID().toString(), prompt)
            if (replacing == null) turns.add(turn) else {
                session.display.remove(turns[index].id)
                session.activity.remove(turns[index].id)
                turns[index] = turn
            }
            session.display[turn.id] = ChatTurnDisplay(models.firstOrNull { it.id == model }?.label ?: model,
                started = SystemClock.elapsedRealtime())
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
                    val body = withContext(Dispatchers.Default) { chatPayload(previous, prompt, model, generationChatId, generationTools) }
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
                        if (event.toolStep != null || event.sources.isNotEmpty() || event.image != null) {
                            val previousActivity = session.activity[turn.id] ?: ChatActivity()
                            session.activity[turn.id] = previousActivity.update(event, api.origin)
                        }
                        if (event.done) done = true
                    } }
                    if (done && streamError == null && (output.isNotBlank() || session.activity[turn.id]?.image != null)) {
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
                    session.display[turn.id]?.let { show ->
                        session.display[turn.id] = show.copy(finished = SystemClock.elapsedRealtime())
                    }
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
            val palette = chatPrototypePalette()
            Column(Modifier.fillMaxSize().background(palette.canvas).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (compactHeight) 2.dp else 4.dp)) {
                ChatModelHeader(
                    modelName = models.firstOrNull { it.id == selected }?.label
                        ?: stringResource(R.string.native_chat_model),
                    modelEnabled = models.isNotEmpty() && !busy,
                    canReset = turns.isNotEmpty() && !busy,
                    menuOpen = modelMenu,
                    onModel = { modelQuery = ""; modelMenu = !modelMenu },
                    onDismiss = { modelMenu = false },
                    modelContent = {
                        OutlinedTextField(value = modelQuery, onValueChange = { modelQuery = it.take(100) },
                            placeholder = { Text(stringResource(R.string.native_chat_model_search)) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 54.dp),
                            shape = RoundedCornerShape(12.dp))
                        val filtered = remember(models, modelQuery) { models.filter {
                            it.label.contains(modelQuery.trim(), ignoreCase = true) || it.id.contains(modelQuery.trim(), ignoreCase = true)
                        } }
                        if (filtered.isEmpty()) Text(stringResource(R.string.native_chat_model_no_results),
                            Modifier.padding(12.dp), color = palette.muted)
                        filtered.forEach { model ->
                            DropdownMenuItem(
                                text = { Text(model.label + if (model.premium) " · Premium" else "", fontSize = 14.sp) },
                                onClick = { selected = model.id; modelMenu = false },
                                leadingIcon = { ChatModelLogo(model.label, Modifier.size(17.dp), palette.lavender) },
                                trailingIcon = { if (selected == model.id) ChatGlyph("check", Modifier.size(16.dp)) },
                            )
                        }
                    },
                    onReset = { resetDialog = true },
                    onLogin = onLogin,
                    onCircle = onCircle,
                )
                if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
                    HorizontalDivider(color = palette.line)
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
                            contentPadding = PaddingValues(top = 18.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            items(turns, key = { it.id }) { turn ->
                                val latest = turn.id == latestId
                                val streaming = busy && latest
                                val display = session.display[turn.id]
                                val shape = RoundedCornerShape(topStart = 19.dp, topEnd = 19.dp,
                                    bottomEnd = 6.dp, bottomStart = 19.dp)
                                BoxWithConstraints(Modifier.fillMaxWidth()) {
                                    val bubbleWidth = maxWidth * .82f
                                    Column(Modifier.fillMaxWidth()) {
                                        Surface(Modifier.align(Alignment.End).widthIn(max = bubbleWidth),
                                            color = palette.bubble, contentColor = palette.ink, shape = shape,
                                            border = BorderStroke(1.dp, palette.line)) {
                                            SelectionContainer {
                                                Text(turn.prompt, Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                    fontSize = 15.sp, lineHeight = 23.sp)
                                            }
                                        }
                                        Spacer(Modifier.height(19.dp))
                                        val modelLabel = display?.model ?: stringResource(R.string.chat_proto_assistant)
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ChatModelLogo(modelLabel, Modifier.size(17.dp), palette.lavender)
                                            Text(modelLabel, color = palette.ink, fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        if (display != null) {
                                            ChatProgress(display, streaming, stopping && latest, turn.answer.isNotBlank(),
                                                failed = latest && error != null,
                                                reduced = reduceMotion)
                                            if (turn.answer.isNotEmpty()) Spacer(Modifier.height(12.dp))
                                        }
                                        session.activity[turn.id]?.let { ChatActivityCard(it, api) }
                                        if (turn.answer.isNotEmpty()) {
                                            SelectionContainer {
                                                NativeChatAnswer(turn.answer, streaming, onWeb = { onWeb("/") },
                                                    onCopyCode = { clipboard.setText(AnnotatedString(it)) })
                                            }
                                            if (!streaming) {
                                                var vote by rememberSaveable(turn.id) { mutableIntStateOf(0) }
                                                Row(Modifier.padding(top = 4.dp)) {
                                                    ChatIconButton("copy", stringResource(R.string.native_chat_copy_answer)) {
                                                        clipboard.setText(AnnotatedString(turn.answer))
                                                    }
                                                    if (latest && turn.complete && selected.isNotBlank()) {
                                                        ChatIconButton("retry", stringResource(R.string.native_chat_retry)) {
                                                            send(turn.prompt, turn.id)
                                                        }
                                                    }
                                                    ChatIconButton("up", stringResource(R.string.chat_proto_like), chosen = vote == 1) {
                                                        vote = if (vote == 1) 0 else 1
                                                    }
                                                    ChatIconButton("downvote", stringResource(R.string.chat_proto_dislike), chosen = vote == -1) {
                                                        vote = if (vote == -1) 0 else -1
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item(key = "chat-bottom") { Spacer(Modifier.height(16.dp)) }
                        }
                        if (canJump) {
                            val jumpLabel = stringResource(R.string.chat_redesign_jump)
                            Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp).size(48.dp),
                                shape = CircleShape, color = palette.panel, contentColor = palette.ink,
                                border = BorderStroke(1.dp, palette.line), shadowElevation = 6.dp) {
                                IconButton(
                                    onClick = {
                                        scrollScope.launch {
                                            followTail = true
                                            val index = turns.size
                                            if (reduceMotion) listState.scrollToItem(index) else listState.animateScrollToItem(index)
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize().semantics { contentDescription = jumpLabel },
                                ) { ChatGlyph("down", Modifier.size(19.dp)) }
                            }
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
                    onTools = { agentMenu = true },
                    onAction = {
                        if (busy) stop()
                        else if (draft.isNotBlank() && selected.isNotBlank()) {
                            send(draft.trim())
                            jumpRequest++
                        }
                    },
                )
                if (!compactHeight) Text(stringResource(if (busy) R.string.chat_proto_live_label else R.string.chat_proto_memory_label),
                    Modifier.fillMaxWidth().padding(bottom = 3.dp), color = palette.muted,
                    fontSize = 10.5.sp, lineHeight = 13.sp, textAlign = TextAlign.Center)
            }
        }

        if (agentMenu) {
            AlertDialog(
                onDismissRequest = { agentMenu = false },
                title = { Text(stringResource(R.string.next_agent)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        AgentSwitch(R.string.next_web, tools.web) { tools = tools.copy(web = it) }
                        AgentSwitch(R.string.next_image, tools.image) { tools = tools.copy(image = it) }
                        AgentSwitch(R.string.next_files, tools.files) { tools = tools.copy(files = it) }
                    }
                },
                confirmButton = { TextButton(onClick = { agentMenu = false }) { Text(stringResource(android.R.string.ok)) } },
            )
        }
        if (resetDialog) {
            AlertDialog(onDismissRequest = { resetDialog = false },
                title = { Text(stringResource(R.string.native_chat_reset_title)) },
                text = { Text(stringResource(R.string.native_chat_reset_body)) },
                dismissButton = { TextButton(onClick = { resetDialog = false }) { Text(stringResource(R.string.native_chat_cancel)) } },
                confirmButton = { TextButton(onClick = {
                    turns.clear()
                    session.display.clear()
                    session.activity.clear()
                    tools = NativeAgentTools()
                    chatId = UUID.randomUUID().toString()
                    draft = ""
                    error = null
                    retryTurn = null
                    loginNeeded = false
                    resetDialog = false
                }) { Text(stringResource(R.string.native_chat_start)) } })
        }
    }
}

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatModelHeader(
    modelName: String, modelEnabled: Boolean, canReset: Boolean, menuOpen: Boolean,
    onModel: () -> Unit, onDismiss: () -> Unit, modelContent: @Composable ColumnScope.() -> Unit,
    onReset: () -> Unit, onLogin: () -> Unit, onCircle: () -> Unit,
) {
    val prompt = stringResource(R.string.native_chat_model_title)
    val palette = chatPrototypePalette()
    val pill = RoundedCornerShape(50)
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.widthIn(max = 230.dp).heightIn(min = 48.dp)
                .clip(pill).clickable(enabled = modelEnabled, role = Role.Button, onClickLabel = prompt, onClick = onModel),
                contentAlignment = Alignment.CenterStart) {
                Surface(color = if (menuOpen) palette.active else palette.panel, contentColor = palette.ink,
                    border = BorderStroke(1.dp, palette.line), shape = pill) {
                    Row(Modifier.heightIn(min = 40.dp).padding(start = 7.dp, end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(26.dp).background(palette.logo, CircleShape), contentAlignment = Alignment.Center) {
                            ChatModelLogo(modelName, Modifier.size(17.dp), palette.lavender)
                        }
                        // Intrinsic width leaves a quiet gap between the pill and actions on phones.
                        Text(modelName, Modifier.weight(1f, fill = false), fontSize = 13.sp, lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        CompositionLocalProvider(LocalContentColor provides palette.muted) {
                            ChatGlyph("chevron", Modifier.size(15.dp))
                        }
                    }
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = onDismiss, modifier = Modifier.widthIn(max = 288.dp).heightIn(max = 400.dp),
                shape = RoundedCornerShape(17.dp), containerColor = palette.panel,
                border = BorderStroke(1.dp, palette.line), content = modelContent)
        }
        ChatIconButton("new", stringResource(R.string.native_chat_new), enabled = canReset, action = onReset)
        ChatIconButton("account", stringResource(R.string.chat_redesign_account), action = onLogin)
        IconButton(onClick = onCircle, modifier = Modifier.size(48.dp)) {
            val label = stringResource(R.string.next_messages)
            Box(Modifier.semantics { contentDescription = label }) { OrbitGlyph("messages") }
        }
    }
}

@Composable
private fun ChatEmptyState(onSuggestion: (String) -> Unit) {
    val palette = chatPrototypePalette()
    val fontScale = LocalDensity.current.fontScale
    val suggestions = listOf(
        Triple("bulb", R.string.chat_proto_idea_learn, R.string.chat_redesign_suggest_learn),
        Triple("feather", R.string.chat_proto_idea_write, R.string.chat_redesign_suggest_write),
        Triple("list", R.string.chat_proto_idea_plan, R.string.chat_redesign_suggest_plan),
        Triple("code", R.string.chat_proto_idea_code, R.string.chat_proto_prompt_code),
    )
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val stack = maxWidth < 315.dp || fontScale >= 1.6f
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(top = 10.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            ChatWelcomeOrbit(Modifier.size(117.dp, 102.dp), palette)
            Spacer(Modifier.height(13.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(5.dp).background(palette.lavender, CircleShape))
                Text("VVVION SPACE", color = palette.lavender, fontSize = 10.sp, lineHeight = 12.sp,
                    letterSpacing = 2.2.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(9.dp))
            Text(stringResource(R.string.chat_redesign_welcome), color = palette.ink, textAlign = TextAlign.Center,
                fontSize = 29.sp, lineHeight = 34.sp, letterSpacing = (-1.05).sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.chat_proto_welcome_copy), Modifier.widthIn(max = 275.dp),
                color = palette.muted, textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(23.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.chunked(if (stack) 1 else 2).forEach { items ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items.forEach { (icon, labelId, promptId) ->
                            val label = stringResource(labelId)
                            val prompt = stringResource(promptId)
                            Surface(onClick = { onSuggestion(prompt) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = RoundedCornerShape(12.dp), color = palette.panel, contentColor = palette.ink,
                                border = BorderStroke(1.dp, palette.line)) {
                                Row(Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CompositionLocalProvider(LocalContentColor provides palette.lavender) {
                                        ChatGlyph(icon, Modifier.size(17.dp))
                                    }
                                    Text(label, Modifier.weight(1f), fontSize = 12.sp, lineHeight = 16.sp,
                                        fontWeight = FontWeight.Medium)
                                    CompositionLocalProvider(LocalContentColor provides palette.muted) {
                                        ChatGlyph("right", Modifier.size(13.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatComposer(
    draft: String, onDraft: (String) -> Unit, busy: Boolean, stopping: Boolean, canSend: Boolean,
    onFocus: (Boolean) -> Unit, onTools: () -> Unit, onAction: () -> Unit, compact: Boolean,
) {
    val palette = chatPrototypePalette()
    val enabled = if (busy) !stopping else canSend
    var focused by remember { mutableStateOf(false) }
    val actionName = stringResource(if (busy) R.string.native_chat_stop else R.string.native_chat_send)
    val inputHint = stringResource(R.string.chat_proto_input)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        color = palette.panel, contentColor = palette.ink,
        border = BorderStroke(1.dp, if (focused) palette.lavender.copy(alpha = .42f) else palette.line)) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            ChatIconButton("spark", stringResource(R.string.next_agent), action = onTools)
            BasicTextField(
                value = draft, onValueChange = onDraft,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
                    .semantics { contentDescription = inputHint },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.ink, fontFamily = chatInter, fontSize = 16.sp, lineHeight = 24.sp),
                cursorBrush = SolidColor(palette.accent), singleLine = compact, maxLines = if (compact) 1 else 4,
                decorationBox = { input ->
                    Box(Modifier.fillMaxWidth().padding(vertical = if (compact) 5.dp else 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) Text(inputHint, color = palette.muted,
                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = chatInter), modifier = Modifier.clearAndSetSemantics { })
                        input()
                    }
                },
            )
            IconButton(
                onClick = onAction, enabled = enabled, modifier = Modifier.size(48.dp)
                    .semantics { contentDescription = actionName },
            ) {
                val glyphColor = if (enabled) palette.accentInk else palette.lavender
                Surface(Modifier.size(36.dp), shape = CircleShape,
                    color = if (enabled) palette.accent else palette.logo, contentColor = glyphColor) {
                    Box(contentAlignment = Alignment.Center) {
                        ChatGlyph(if (busy) "stop" else "send", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatIconButton(
    glyph: String, description: String, enabled: Boolean = true, chosen: Boolean = false, action: () -> Unit,
) {
    val palette = chatPrototypePalette()
    IconButton(onClick = action, enabled = enabled,
        modifier = Modifier.size(48.dp).semantics { contentDescription = description },
        colors = IconButtonDefaults.iconButtonColors(contentColor = if (chosen) palette.lavender else palette.muted,
            disabledContentColor = palette.muted.copy(alpha = .62f))) {
        ChatGlyph(glyph, Modifier.size(19.dp))
    }
}

@Composable
internal fun ChatGlyph(glyph: String, modifier: Modifier = Modifier.size(22.dp)) {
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
                trace { moveTo(11f*scale,5f*scale); lineTo(4f*scale,5f*scale); lineTo(4f*scale,20f*scale)
                    lineTo(20f*scale,20f*scale); lineTo(20f*scale,13f*scale) }
                trace { moveTo(9f*scale,15f*scale); lineTo(10f*scale,11f*scale); lineTo(18f*scale,3f*scale)
                    lineTo(21f*scale,6f*scale); lineTo(13f*scale,14f*scale); close() }
            }
            "check" -> { segment(4f,12f,9f,17f); segment(9f,17f,20f,6f) }
            "right" -> { segment(4f,12f,20f,12f); segment(14f,6f,20f,12f); segment(20f,12f,14f,18f) }
            "list" -> { for (y in listOf(6f,12f,18f)) { segment(7f,y,21f,y); drawCircle(color, scale, p(3f,y)) } }
            "code" -> { segment(8f,6f,3f,12f); segment(3f,12f,8f,18f); segment(16f,6f,21f,12f)
                segment(21f,12f,16f,18f); segment(14f,4f,10f,20f) }
            "bulb" -> {
                trace { moveTo(9f*scale,16f*scale); cubicTo(9f*scale,13f*scale,6f*scale,13f*scale,6f*scale,9f*scale)
                    cubicTo(6f*scale,1f*scale,18f*scale,1f*scale,18f*scale,9f*scale)
                    cubicTo(18f*scale,13f*scale,15f*scale,13f*scale,15f*scale,16f*scale) }
                segment(9f,19f,15f,19f); segment(10f,22f,14f,22f)
            }
            "feather" -> {
                trace { moveTo(4f*scale,20f*scale); cubicTo(5f*scale,8f*scale,12f*scale,1f*scale,19f*scale,3f*scale)
                    cubicTo(23f*scale,6f*scale,17f*scale,17f*scale,7f*scale,18f*scale) }
                segment(3f,22f,16f,9f)
            }
            "spark" -> {
                trace { moveTo(12f*scale,2f*scale); quadraticTo(13f*scale,10f*scale,22f*scale,12f*scale)
                    quadraticTo(13f*scale,13f*scale,12f*scale,22f*scale)
                    quadraticTo(10f*scale,13f*scale,2f*scale,12f*scale); quadraticTo(10f*scale,10f*scale,12f*scale,2f*scale); close() }
                segment(19f,1f,19f,6f); segment(16.5f,3.5f,21.5f,3.5f)
            }
            "up", "downvote" -> {
                rotate(if (glyph == "downvote") 180f else 0f) {
                    trace { moveTo(8f*scale,10f*scale); lineTo(12f*scale,4f*scale); lineTo(14f*scale,4f*scale)
                        lineTo(14f*scale,10f*scale); lineTo(20f*scale,10f*scale); lineTo(18f*scale,20f*scale)
                        lineTo(8f*scale,20f*scale); close() }
                    drawRoundRect(color, topLeft = p(3f,10f), size = Size(5f*scale,10f*scale), style = Stroke(scale*1.75f))
                }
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
