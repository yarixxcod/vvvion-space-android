package space.vvvion.shell

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import space.vvvion.shell.media.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NativeSections(
    screen: String, api: NativeApi, refreshKey: Int, onNavigate: (String) -> Unit,
    onLogin: () -> Unit, onWeb: (String) -> Unit, onTheme: (String) -> Unit, theme: String,
    bootstrap: JSONObject? = null,
) {
    val page = screen.lowercase().substringAfterLast('/')
    when (page) {
        "player" -> {
            NativePlayerSection(api, refreshKey, onDisk = { onNavigate("disk") }, onLogin = onLogin)
            return
        }
        "mega" -> {
            NativeMegaSection(api, refreshKey, onBrowse = { onWeb("/?place=disk") }, onLogin = onLogin)
            return
        }
    }
    val scope = rememberCoroutineScope()
    val mutations = remember(api, refreshKey) { mutableMapOf<String, FeedMutation>() }
    var cityInput by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable(refreshKey, api.origin) { mutableStateOf("/") }
    var reload by remember { mutableIntStateOf(0) }
    val path = when (page) {
        "feed" -> "/feed?limit=20"
        "services", "weather", "rates", "calendar" -> "/services?base=RUB" + if (city.isBlank()) "" else "&city=${Uri.encode(city)}"
        "apps", "widgets" -> "/apps/widgets"
        "shop" -> "/shop"
        "bank" -> "/bank"
        "disk" -> "/disk?path=${Uri.encode(folder)}"
        "books" -> "/play/books"
        "more", "profile" -> "/me"
        else -> null
    }
    var data by remember(api, path, refreshKey) { mutableStateOf<JSONObject?>(null) }
    var feed by remember(api, path, refreshKey) { mutableStateOf(emptyList<JSONObject>()) }
    var cursor by remember(api, path, refreshKey) { mutableStateOf("") }
    var busy by remember(api, path, refreshKey) { mutableStateOf(path != null) }
    var paging by remember(api, refreshKey) { mutableStateOf(false) }
    var failure by remember(api, path, refreshKey) { mutableStateOf<Throwable?>(null) }
    var actionFailure by remember(api, path, refreshKey) { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(api, bootstrap, path, refreshKey) {
        if (data != null || (failure as? ApiFailure)?.status in listOf(401, 403)) return@LaunchedEffect
        val snapshot = when (page) {
            "feed" -> bootstrap?.optJSONObject("feed")?.takeIf { bootstrap?.optBoolean("reset") == true }
            "services", "weather", "rates", "calendar" -> bootstrap?.optJSONObject("services")?.takeIf { city.isBlank() }
            "bank" -> bootstrap?.optJSONObject("bank")
            "disk" -> bootstrap?.optJSONObject("disk")?.takeIf { folder == "/" }
            "apps", "widgets" -> bootstrap?.optJSONArray("widgets")?.let { JSONObject().put("widgets", it) }
            else -> null
        }
        if (snapshot != null) {
            data = snapshot
            if (page == "feed") {
                feed = snapshot.sectionRows("items").filter { it.sectionText("id").isNotBlank() }.distinctBy { it.sectionText("id") }
                cursor = snapshot.sectionText("nextCursor")
            }
        }
    }
    LaunchedEffect(api, path, refreshKey, reload) {
        if (path == null) return@LaunchedEffect
        busy = true
        failure = null
        try {
            val payload = api.get(path)
            data = payload
            if (page == "feed") {
                feed = payload.sectionRows("items").filter { it.sectionText("id").isNotBlank() }.distinctBy { it.sectionText("id") }
                cursor = payload.sectionText("nextCursor")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
            if ((e as? ApiFailure)?.status in listOf(401, 403)) {
                data = null
                feed = emptyList()
                cursor = ""
            }
        } finally {
            busy = false
        }
    }

    val webPath = when(page) {
        "books", "play" -> "/?place=play"
        "weather", "rates", "calendar" -> "/?place=services"
        "messages" -> "/c/messages"
        "widgets" -> "/?place=apps"
        "more" -> "/"
        else -> "/?place=${Uri.encode(page)}"
    }
    val diskActions = if (page == "disk") key(api, refreshKey) { rememberSectionDownloads(api, refreshKey) } else null
    var diskPreview by remember(api, refreshKey) { mutableStateOf<NativeMediaFile?>(null) }
    diskPreview?.let { entry ->
        if (entry.kind == MediaKind.Audio) NativeAudioPreview(api, entry) { diskPreview = null }
        else NativeMediaPreview(api, entry, onSave = {
            diskPreview = null
            if (diskActions != null && !diskActions.pending && !diskActions.busy &&
                (entry.size ?: 0L) <= MEDIA_SAVE_LIMIT
            ) diskActions.save(entry.path, entry.name, entry.mime)
        }, onDismiss = { diskPreview = null })
    }
    val readableScale = LocalDensity.current.fontScale.coerceIn(1f, 1.3f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Use the body width after the shell's navigation rail, with larger cells for large text.
        val columns = when {
            page == "more" -> 1
            maxWidth >= 1000.dp * readableScale -> 3
            maxWidth >= 510.dp * readableScale -> 2
            else -> 1
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (page) {
                "services" -> {
                    sectionFull {
                        SectionJump(stringResource(R.string.shell_connect), stringResource(R.string.next_connect_intro)) { onNavigate("vpn") }
                    }
                    item { SectionJump(stringResource(R.string.native_section_weather)) { onNavigate("weather") } }
                    item { SectionJump(stringResource(R.string.native_section_currency)) { onNavigate("rates") } }
                    item { SectionJump(stringResource(R.string.native_section_calendar)) { onNavigate("calendar") } }
                }
                "play" -> {
                    sectionFull { SectionJump(stringResource(R.string.shell_books)) { onNavigate("books") } }
                    item { SectionJump(stringResource(R.string.native_media_player)) { onNavigate("player") } }
                }
                "messages" -> sectionFull {
                    SectionCard(stringResource(R.string.next_messages), stringResource(R.string.next_messages_note))
                }
                "settings" -> sectionFull { AppearanceOptions(theme, onTheme) }
            }
            if (page == "more" || page == "apps" || page == "widgets" || page == "weather") {
                sectionFull {
                    when(page) {
                        "more" -> SectionsMore(data, onNavigate, onLogin)
                        "apps", "widgets" -> SectionJump(stringResource(R.string.native_section_disk), stringResource(R.string.native_section_disk_short_note)) { onNavigate("disk") }
                        "weather" -> FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = cityInput, onValueChange = { cityInput = it.take(60) },
                                label = { Text(stringResource(R.string.native_section_city)) }, singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                            )
                            OutlinedButton(onClick = { city = cityInput.trim() }) { Text(stringResource(R.string.native_section_show_weather)) }
                        }
                    }
                }
            }
            if (busy) {
                sectionFull { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            val error = failure
            if (error != null && page != "more") {
                sectionFull { SectionFailure(error, onLogin) { reload++ } }
            }
            actionFailure?.let { msg ->
                sectionFull { SectionFailure(msg, onLogin) { actionFailure = null; reload++ } }
            }
            data?.let { payload ->
                if (page == "feed") {
                    if (feed.isEmpty()) sectionFull { SectionCard(stringResource(R.string.native_section_feed_empty), stringResource(R.string.native_section_feed_empty_note)) }
                    itemsIndexed(feed, key = { index, post -> post.sectionText("id").ifBlank { "#$index" } }) { _, post ->
                        val id = post.sectionText("id")
                        FeedSectionPost(post, api, mutations.getOrPut(id) { FeedMutation() }, scope, writable = !busy, onLogin = onLogin, onWeb = { onWeb(webPath) }, onWrite = { action, body, key ->
                            val result = api.post("/feed/${Uri.encode(id)}/$action", body, key)
                            val updated = JSONObject(post.toString())
                            if (action == "like") {
                                val liked = result.optBoolean("liked", body.optBoolean("liked"))
                                updated.put("liked", liked)
                                val delta = if (liked == post.optBoolean("liked")) 0 else if (liked) 1 else -1
                                updated.put("likes", result.optInt("likes", (post.optInt("likes") + delta).coerceAtLeast(0)))
                            } else {
                                updated.put("comments", result.optInt("comments", post.optInt("comments") + 1))
                            }
                            feed = feed.map { if (it.sectionText("id") == id) updated else it }
                        })
                    }
                    if (cursor.isNotBlank()) sectionFull {
                        OutlinedButton(
                            enabled = !busy && !paging && mutations.values.none { it.busy },
                            onClick = {
                                paging = true
                                actionFailure = null
                                scope.launch {
                                    try {
                                        val next = api.get("/feed?limit=20&cursor=${Uri.encode(cursor)}")
                                        feed = (feed + next.sectionRows("items").filter { it.sectionText("id").isNotBlank() }).distinctBy { it.sectionText("id") }
                                        cursor = next.sectionText("nextCursor")
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { actionFailure = e }
                                    finally { paging = false }
                                }
                            },
                        ) { Text(if (paging) stringResource(R.string.native_section_loading) else stringResource(R.string.native_section_load_more)) }
                    }
                } else if (page == "profile") {
                    payload.optJSONObject("user")?.let { user ->
                        sectionFull {
                            SectionCard(user.sectionText("name"), user.sectionText("handle"))
                            SectionJump(stringResource(R.string.next_settings)) { onNavigate("settings") }
                        }
                    }
                } else if (page != "more") {
                    SectionContents(page, payload, diskActions, folder, { folder = it }, { onWeb(webPath) },
                        onDiskPreview = { diskPreview = it })
                }
            }
            sectionFull {
                FlowRow(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (page in setOf("messages", "play", "books", "shop", "bank", "apps", "widgets", "calendar"))
                        TextButton(onClick = { onWeb(webPath) }) { Text(stringResource(R.string.native_section_open_web)) }
                    if (path != null && (data != null || page == "more")) {
                        TextButton(onClick = { reload++ }, enabled = !busy && !paging && mutations.values.none { it.busy }) { Text(stringResource(R.string.native_section_refresh)) }
                    }
                }
            }
        }
    }
}
