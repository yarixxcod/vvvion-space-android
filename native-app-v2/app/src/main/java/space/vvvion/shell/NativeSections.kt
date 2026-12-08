package space.vvvion.shell

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun NativeSections(
    screen: String, api: NativeApi, refreshKey: Int, onNavigate: (String) -> Unit,
    onLogin: () -> Unit, onWeb: (String) -> Unit, onTheme: (String) -> Unit, theme: String,
    bootstrap: JSONObject? = null,
) {
    val page = screen.lowercase().substringAfterLast('/')
    val scope = rememberCoroutineScope()
    val mutations = remember(api, refreshKey) { mutableMapOf<String, FeedMutation>() }
    var cityInput by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable(refreshKey, api.origin) { mutableStateOf("/") }
    var reload by remember { mutableIntStateOf(0) }
    val path = when (page) {
        "feed" -> "/feed?limit=20"
        "services" -> "/services?base=RUB" + if (city.isBlank()) "" else "&city=${Uri.encode(city)}"
        "apps", "widgets" -> "/apps/widgets"
        "shop" -> "/shop"
        "bank" -> "/bank"
        "disk" -> "/disk?path=${Uri.encode(folder)}"
        "books" -> "/play/books"
        "more" -> "/me"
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
            "services" -> bootstrap?.optJSONObject("services")?.takeIf { city.isBlank() }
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

    val title = when(page) {
        "feed" -> "Лента"
        "services" -> "Сервисы"
        "apps", "widgets" -> "Приложения"
        "shop" -> "Магазин"
        "bank" -> "Банк"
        "disk" -> "Диск"
        "books" -> "Читальня"
        else -> "Ещё"
    }
    val details = when(page) {
        "feed" -> "Записи сообщества и обсуждения"
        "services" -> "Погода, курсы и ближайшие события"
        "apps", "widgets" -> "Виджеты и инструменты VVVion"
        "shop" -> "Каталог VVVion и ваш баланс"
        "bank" -> "Вубли и история операций"
        "disk" -> "Ваши файлы и папки"
        "books" -> "Личная полка и прогресс чтения"
        else -> "Аккаунт, оформление и разделы VVVion"
    }
    val webPath = when(page) {
        "books" -> "/?place=play"
        "widgets" -> "/?place=apps"
        "more" -> "/"
        else -> "/?place=${Uri.encode(page)}"
    }
    val diskActions = if (page == "disk") key(api, refreshKey) { rememberSectionDownloads(api, refreshKey) } else null
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionHero(title, details) }
        if (page == "more" || page == "apps" || page == "widgets" || page == "services") {
            item {
                when(page) {
                    "more" -> SectionsMore(data, theme, onTheme, onNavigate, onLogin)
                    "apps", "widgets" -> SectionJump("Диск", "Файлы и папки") { onNavigate("disk") }
                    "services" -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = cityInput, onValueChange = { cityInput = it.take(60) },
                            label = { Text("Город для погоды") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(onClick = { city = cityInput.trim() }) { Text("Показать погоду") }
                    }
                }
            }
        }
        if (busy) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        val error = failure
        if (error != null && page != "more") {
            item { SectionFailure(error, onLogin) { reload++ } }
        }
        actionFailure?.let { msg ->
            item { SectionFailure(msg, onLogin) { actionFailure = null; reload++ } }
        }
        data?.let { payload ->
            if (page == "feed") {
                if (feed.isEmpty()) item { SectionCard("Лента пуста", "Здесь появятся записи сообщества.") }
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
                if (cursor.isNotBlank()) item {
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
                    ) { Text(if (paging) "Загружаем…" else "Показать ещё") }
                }
            } else if (page != "more") {
                SectionContents(page, payload, diskActions, folder, { folder = it }, { onWeb(webPath) })
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextButton(onClick = { onWeb(webPath) }) { Text("Открыть сайт") }
                if (path != null && (data != null || page == "more")) {
                    TextButton(onClick = { reload++ }, enabled = !busy && !paging && mutations.values.none { it.busy }) { Text("Обновить") }
                }
            }
        }
    }
}
