package space.vvvion.shell

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import space.vvvion.shell.media.*
import java.util.UUID
import java.io.ByteArrayOutputStream
import java.io.IOException

internal fun JSONObject.sectionText(key: String): String =
    if (isNull(key)) "" else optString(key).takeUnless { it == "null" }.orEmpty()

internal fun JSONObject.sectionRows(key: String): List<JSONObject> = optJSONArray(key)?.let { arr ->
    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
} ?: emptyList()

internal fun LazyGridScope.sectionFull(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

private val compactCardShape = RoundedCornerShape(20.dp)
private val sectionCardShape = RoundedCornerShape(26.dp)

@Composable
internal fun SectionCard(title: String, details: String = "", content: @Composable ColumnScope.() -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Card(Modifier.fillMaxWidth(), shape = sectionCardShape,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow, contentColor = colors.onSurface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SectionJump(title: String, details: String = "", click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(onClick = click, modifier = Modifier.fillMaxWidth(), shape = compactCardShape,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer, contentColor = colors.onSurface)) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.headlineSmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SectionFailure(error: Throwable, login: () -> Unit, retry: () -> Unit) {
    val status = (error as? ApiFailure)?.status ?: 0
    val needsLogin = status == 401
    val label = when (status) {
        401 -> stringResource(R.string.native_section_login_required)
        403 -> stringResource(R.string.native_section_no_access)
        404 -> stringResource(R.string.native_section_unavailable)
        429 -> stringResource(R.string.native_section_rate_limited)
        400 -> stringResource(R.string.native_section_bad_request)
        in 500..599 -> stringResource(R.string.native_section_service_unavailable)
        else -> stringResource(R.string.native_section_connection_error)
    }
    SectionCard(label, if (needsLogin) stringResource(R.string.native_section_login_prompt) else stringResource(R.string.native_section_retry_prompt)) {
        OutlinedButton(onClick = if (needsLogin) login else retry) { Text(if (needsLogin) stringResource(R.string.native_section_sign_in) else stringResource(R.string.native_section_retry)) }
    }
}

@Composable
internal fun SectionsMore(data: JSONObject?, navigate: (String) -> Unit, login: () -> Unit) {
    val user = data?.optJSONObject("user")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (user != null) {
            SectionJump(user.sectionText("name").ifBlank { stringResource(R.string.native_section_brand_account) }, user.sectionText("handle")) { navigate("profile") }
        } else {
            SectionJump(stringResource(R.string.native_section_account), stringResource(R.string.native_section_account_note), login)
        }
        SectionJump(stringResource(R.string.next_settings)) { navigate("settings") }
        SectionJump(stringResource(R.string.shell_chat)) { navigate("chat") }
        SectionJump(stringResource(R.string.native_section_bank), stringResource(R.string.native_section_bank_note)) { navigate("bank") }
        SectionJump(stringResource(R.string.native_section_shop), stringResource(R.string.native_section_shop_note)) { navigate("shop") }
        SectionJump(stringResource(R.string.native_section_apps), stringResource(R.string.native_section_apps_note)) { navigate("apps") }
        SectionJump(stringResource(R.string.native_media_services), stringResource(R.string.native_media_services_note)) { navigate("services") }
        SectionJump(stringResource(R.string.native_section_disk), stringResource(R.string.native_section_disk_note)) { navigate("disk") }
        SectionJump(stringResource(R.string.native_media_mega), stringResource(R.string.native_media_mega_note)) { navigate("mega") }
        SectionJump(stringResource(R.string.native_media_player), stringResource(R.string.native_media_player_note)) { navigate("player") }
        SectionJump(stringResource(R.string.native_section_books), stringResource(R.string.native_section_books_note)) { navigate("books") }
        SectionJump(stringResource(R.string.native_section_widgets), stringResource(R.string.native_section_widgets_note)) { navigate("widgets") }
        SectionJump(stringResource(R.string.native_section_mirror), stringResource(R.string.native_section_mirror_note)) { navigate("connection") }
    }
}

internal class FeedMutation {
    var busy by mutableStateOf(false)
    var error by mutableStateOf<Int?>(null)
    var needsLogin by mutableStateOf(false)
    var attempt: Pair<String, String>? = null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedSectionPost(
    post: JSONObject, api: NativeApi, mutation: FeedMutation, scope: CoroutineScope,
    writable: Boolean, onLogin: () -> Unit, onWeb: () -> Unit,
    onWrite: suspend (String, JSONObject, String) -> Unit,
) {
    val postId = post.sectionText("id")
    var showComment by rememberSaveable(postId) { mutableStateOf(false) }
    var expanded by rememberSaveable(postId) { mutableStateOf(false) }
    var draft by remember(postId) { mutableStateOf("") }
    val busy = mutation.busy
    val error = mutation.error
    fun write(action: String, body: JSONObject, done: () -> Unit) {
        if (mutation.busy || !writable) return
        val tokenId = "$action:$body"
        val idempotency = mutation.attempt?.takeIf { it.first == tokenId }?.second ?: UUID.randomUUID().toString()
        mutation.attempt = tokenId to idempotency
        mutation.busy = true
        mutation.error = null
        mutation.needsLogin = false
        scope.launch {
            try { onWrite(action, body, idempotency); mutation.attempt = null; done() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val status = (e as? ApiFailure)?.status
                mutation.needsLogin = status == 401
                mutation.error = when (status) {
                    401 -> R.string.native_section_session_expired
                    403 -> R.string.native_section_action_unavailable
                    429 -> R.string.native_section_action_rate_limited
                    else -> R.string.native_section_action_error
                }
            }
            finally { mutation.busy = false }
        }
    }
    val liked = post.optBoolean("liked")
    val author = post.optJSONObject("author")?.sectionText("name").orEmpty().ifBlank { stringResource(R.string.native_section_community_member) }
    SectionCard(author, sectionDate(post.sectionText("createdAt"))) {
        val body = post.sectionText("text")
        if (body.isNotBlank()) {
            Text(if (expanded || body.length <= 1300) body else body.take(1300).trimEnd() + "…",
                style = MaterialTheme.typography.bodyLarge)
            if (body.length > 1300) TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) stringResource(R.string.native_section_collapse) else stringResource(R.string.native_section_read_more))
            }
        }
        post.sectionRows("media").take(4).forEach {
            val name = it.sectionText("name").ifBlank { stringResource(R.string.native_section_attachment) }
            val path = it.sectionText("url")
            if (it.sectionText("mime") in previewMimeTypes && path.isNotBlank()) {
                SectionImagePreview(api, path, name)
            } else {
                OutlinedButton(onClick = onWeb) { Text(name) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                enabled = writable && !busy && postId.isNotBlank(),
                onClick = { write("like", JSONObject().put("liked", !liked)) {} },
            ) { Text(if (liked) stringResource(R.string.native_section_liked_count, post.optInt("likes")) else stringResource(R.string.native_section_like_count, post.optInt("likes"))) }
            TextButton(onClick = { showComment = !showComment }, enabled = postId.isNotBlank()) {
                Text(stringResource(R.string.native_section_reply_count, post.optInt("comments")))
            }
        }
        if (showComment) {
            TextButton(onClick = onWeb) { Text(stringResource(R.string.native_section_read_discussion_web)) }
            OutlinedTextField(
                value = draft, onValueChange = { draft = it.take(2000) }, enabled = !busy,
                label = { Text(stringResource(R.string.native_section_your_reply)) }, modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = writable && !busy && draft.isNotBlank(),
                onClick = { write("comments", JSONObject().put("text", draft.trim())) { draft = ""; showComment = false } },
            ) { Text(stringResource(R.string.native_section_send)) }
        }
        if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (mutation.needsLogin) TextButton(onClick = onLogin) { Text(stringResource(R.string.native_section_sign_in)) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

private fun sectionDate(value: String) = if (value.isBlank()) "" else value.replace('T', ' ').take(16) +
    if ('T' in value && value.endsWith("Z")) " UTC" else ""

@Composable
private fun bytesLabel(bytes: Long): String = when {
    bytes < 1024 -> stringResource(R.string.native_section_unit_bytes, bytes)
    bytes < 1024L * 1024 -> stringResource(R.string.native_section_unit_kb, bytes / 1024)
    bytes < 1024L * 1024 * 1024 -> stringResource(R.string.native_section_unit_mb, bytes / (1024 * 1024))
    else -> stringResource(R.string.native_section_unit_gb, bytes / (1024 * 1024 * 1024))
}

internal fun LazyGridScope.SectionContents(
    page: String,
    data: JSONObject,
    disk: SectionDownloads?,
    folder: String,
    openFolder: (String) -> Unit,
    onWeb: () -> Unit,
    onDiskPreview: (NativeMediaFile) -> Unit,
) {
    when (page) {
        "services", "weather", "rates", "calendar" -> {
            val weather = data.optJSONObject("weather")
            val rates = data.sectionRows("rates")
            val calendar = data.sectionRows("calendar")
            if (page == "services" || page == "weather") item(key = "weather") {
                if (weather == null) {
                    SectionCard(stringResource(R.string.native_section_weather), stringResource(R.string.native_section_weather_unavailable))
                } else {
                    val now = weather.sectionText("temp").let { if (it.isEmpty()) "—" else "$it °C" }
                    SectionCard(
                        weather.sectionText("city").ifBlank { stringResource(R.string.native_section_weather) },
                        stringResource(R.string.native_section_weather_now, now),
                    ) {
                        Text(stringResource(R.string.native_section_weather_details, weather.sectionText("feels"), weather.sectionText("humidity")))
                        weather.sectionRows("days").forEach { day ->
                            Text("${day.sectionText("date")}  ·  ${day.sectionText("min")}° … ${day.sectionText("max")}°")
                        }
                    }
                }
            }
            if (page == "services" || page == "rates") item(key = "rates") {
                SectionCard(
                    stringResource(R.string.native_section_currency),
                    if (rates.isEmpty()) stringResource(R.string.native_section_currency_unavailable)
                    else stringResource(R.string.native_section_currency_per_unit, data.sectionText("ratesBase").ifBlank { "RUB" }),
                ) {
                    if (rates.isNotEmpty()) {
                        var showAll by rememberSaveable { mutableStateOf(false) }
                        rates.take(if (showAll) 24 else 4).forEach {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(it.sectionText("code"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                Text(it.sectionText("value"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (rates.size > 4) TextButton(onClick = { showAll = !showAll }) {
                            Text(stringResource(if (showAll) R.string.native_section_collapse else R.string.native_section_load_more))
                        }
                    }
                }
            }
            if (page != "services" && page != "calendar") return
            if (calendar.isEmpty()) {
                item(key = "calendar-empty") {
                    SectionCard(stringResource(R.string.native_section_calendar), stringResource(R.string.native_section_calendar_empty))
                }
            } else {
                sectionFull { SectionGroupHeading(stringResource(R.string.native_section_calendar)) }
                itemsIndexed(calendar, key = { index, event -> "event-$index-${event.sectionText("id")}" }) { _, event ->
                    SectionMetric(event.sectionText("title"), sectionDate(event.sectionText("at")))
                }
            }
        }
        "apps", "widgets" -> {
            val widgets = data.sectionRows("widgets")
            if (widgets.isEmpty()) sectionFull {
                SectionCard(stringResource(R.string.native_section_widgets_empty), stringResource(R.string.native_section_widgets_empty_note))
            }
            itemsIndexed(widgets) { _, widget ->
                val weather = widget.sectionText("kind") == "weather"
                SectionCard(
                    widget.sectionText("title").ifBlank { stringResource(R.string.native_section_widget) },
                    if (weather) widget.sectionText("subtitle") else widget.sectionText("value"),
                )
            }
        }
        "shop" -> {
            val balance = data.optJSONObject("wallet")?.sectionText("balance").orEmpty()
            if (balance.isNotBlank()) sectionFull {
                SectionCard(stringResource(R.string.native_section_your_balance), stringResource(R.string.native_section_vubli_amount, balance))
            }
            val items = data.sectionRows("items").filter { it.sectionText("title").isNotBlank() || it.sectionText("name").isNotBlank() }
            if (items.isEmpty()) sectionFull {
                SectionCard(stringResource(R.string.native_section_catalog_empty), stringResource(R.string.native_section_catalog_empty_note))
            }
            itemsIndexed(items) { _, item ->
                SectionCard(item.sectionText("title").ifBlank { item.sectionText("name") }, item.sectionText("note")) {
                    val price = item.sectionText("price")
                    if (price.isNotBlank()) Text(stringResource(R.string.native_section_vubli_amount, price))
                }
            }
        }
        "bank" -> {
            val invite = data.optJSONObject("invite")?.takeIf { it.sectionText("code").isNotBlank() }
            val balance: @Composable () -> Unit = {
                SectionCard(
                    stringResource(R.string.native_section_your_balance),
                    stringResource(R.string.native_section_vubli_amount, data.sectionText("balance")),
                ) {
                    data.optJSONObject("rate")?.sectionText("baseVubPerRub")?.takeIf { it.isNotBlank() }?.let {
                        Text(stringResource(R.string.native_section_base_rate, it))
                    }
                }
            }
            if (invite == null) sectionFull(balance) else {
                item(key = "balance") { balance() }
                item(key = "invitations") {
                    SectionCard(stringResource(R.string.native_section_invitations), invite.sectionText("code")) {
                        Text(stringResource(R.string.native_section_invite_earned, invite.sectionText("earned").ifBlank { "0" }))
                    }
                }
            }
            val history = data.sectionRows("history")
            sectionFull {
                if (history.isEmpty()) {
                    SectionCard(stringResource(R.string.native_section_history), stringResource(R.string.native_section_history_empty))
                } else SectionGroupHeading(stringResource(R.string.native_section_history))
            }
            itemsIndexed(history) { _, row ->
                SectionMetric(
                    row.sectionText("title").ifBlank { row.sectionText("kind") },
                    row.sectionText("amount") + " · " + sectionDate(row.sectionText("at")),
                )
            }
        }
        "disk" -> if (disk != null) SectionDisk(data, disk, folder, openFolder, onDiskPreview)
        "books" -> {
            val books = data.sectionRows("shelf")
            if (books.isEmpty()) sectionFull {
                SectionCard(stringResource(R.string.native_section_books_empty), stringResource(R.string.native_section_books_empty_note))
            }
            itemsIndexed(books) { _, book ->
                SectionCard(book.sectionText("title").ifBlank { stringResource(R.string.native_section_book_title_unknown) }, book.sectionText("author")) {
                    val format = book.sectionText("format").uppercase()
                    val ratio = book.optJSONObject("progress")?.optDouble("ratio", 0.0)?.coerceIn(0.0, 1.0) ?: 0.0
                    Text(listOf(format, stringResource(R.string.native_section_book_progress, (ratio * 100).toInt()))
                        .filter { it.isNotBlank() }.joinToString("  •  "))
                    LinearProgressIndicator(progress = { ratio.toFloat() }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = onWeb) { Text(stringResource(R.string.native_section_read_book)) }
                }
            }
        }
    }
}

@Composable
private fun SectionGroupHeading(title: String) {
    Text(
        title, Modifier.padding(horizontal = 4.dp, vertical = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun SectionMetric(name: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = compactCardShape,
        color = colors.surfaceContainerLow, contentColor = colors.onSurface) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val previewMimeTypes = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif")

@Composable
private fun SectionImagePreview(api: NativeApi, path: String, name: String) {
    var requested by remember(api, path) { mutableStateOf(false) }
    var bitmap by remember(api, path) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(api, path) { mutableStateOf(false) }
    LaunchedEffect(api, path, requested) {
        if (!requested) return@LaunchedEffect
        failed = false
        try {
            bitmap = withContext(Dispatchers.IO) {
                val out = object : ByteArrayOutputStream() {
                    override fun write(bytes: ByteArray, offset: Int, length: Int) {
                        if (length > 8 * 1024 * 1024 - size()) throw IOException("Preview limit")
                        super.write(bytes, offset, length)
                    }
                }
                api.download(path, out)
                val bytes = out.toByteArray()
                val meta = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, meta)
                if (meta.outMimeType !in previewMimeTypes || meta.outHeight !in 1..16_384 || meta.outWidth !in 1..16_384) {
                    throw IOException("Unsupported preview")
                }
                var sample = 1
                while (maxOf(meta.outHeight, meta.outWidth) / sample > 1024) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: throw IOException("Preview decoding failed")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { failed = true }
    }
    val image = bitmap
    if (image != null) {
        Image(image.asImageBitmap(), name, Modifier.fillMaxWidth().heightIn(max = 320.dp), contentScale = ContentScale.Fit)
    } else if (failed) {
        Text(stringResource(R.string.native_section_preview_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else if (requested) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        OutlinedButton(onClick = { requested = true }) { Text(stringResource(R.string.native_section_preview_file, name)) }
    }
}

internal class SectionDownloads(
    val api: NativeApi,
    val pending: Boolean,
    val busy: Boolean,
    val message: Int?,
    val openSaved: (() -> Unit)?,
    val save: (String, String, String) -> Unit,
)

@Composable
internal fun rememberSectionDownloads(api: NativeApi, refreshKey: Int): SectionDownloads {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingPath by rememberSaveable(api.origin, refreshKey) { mutableStateOf("") }
    var pendingMime by rememberSaveable(api.origin, refreshKey) { mutableStateOf("") }
    var saved by remember(api, refreshKey) { mutableStateOf<Pair<Uri, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val path = pendingPath
        val mime = pendingMime
        pendingPath = ""
        pendingMime = ""
        if (uri?.scheme != "content" || path.isBlank()) return@rememberLauncherForActivityResult
        saved = null
        busy = true
        message = null
        scope.launch {
            var completed = false
            try {
                withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val output = resolver.openOutputStream(uri, "w") ?: error("No stream")
                    output.use { api.download(path, it) }
                    completed = true
                }
                message = R.string.native_section_file_saved
                saved = uri to mime
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = R.string.native_section_download_failed
            } finally {
                if (!completed) withContext(Dispatchers.IO + NonCancellable) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                }
                busy = false
            }
        }
    }
    val openSaved = saved?.let { (uri, mime) ->
        {
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { context.startActivity(Intent.createChooser(view, null)) }
                .onFailure { message = R.string.native_media_no_handler }
            Unit
        }
    }
    return SectionDownloads(api, pendingPath.isNotBlank(), busy, message, openSaved) { path, name, mime ->
        if (pendingPath.isBlank() && !busy) {
            pendingPath = path
            pendingMime = mime.substringBefore(';').trim().lowercase()
                .takeIf { it.matches(Regex("[a-z0-9.+-]+/[a-z0-9.+-]+")) } ?: "application/octet-stream"
            runCatching { picker.launch(safeMediaName(name, "download")) }.onFailure {
                pendingPath = ""
                pendingMime = ""
                message = R.string.native_media_no_handler
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun LazyGridScope.SectionDisk(
    data: JSONObject,
    downloads: SectionDownloads,
    folder: String,
    selectFolder: (String) -> Unit,
    onPreview: (NativeMediaFile) -> Unit,
) {
    val usage = data.optJSONObject("usage")
    if (usage != null) {
        val used = usage.optLong("usedBytes")
        val limit = usage.optLong("limitBytes")
        sectionFull {
            SectionCard(stringResource(R.string.native_section_disk_space), if (limit > 0) stringResource(R.string.native_section_disk_used_of, bytesLabel(used), bytesLabel(limit)) else bytesLabel(used)) {
                if (limit > 0) LinearProgressIndicator(
                    progress = { (used.toDouble() / limit).coerceIn(0.0, 1.0).toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (folder != "/") sectionFull { OutlinedButton(onClick = { selectFolder("/") }, enabled = !downloads.busy) { Text(stringResource(R.string.native_section_disk_root)) } }
    if (downloads.busy) sectionFull { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    if (downloads.message != null) sectionFull {
        Text(stringResource(downloads.message), style = MaterialTheme.typography.bodyMedium)
    }
    downloads.openSaved?.let { action ->
        sectionFull { TextButton(onClick = action) { Text(stringResource(R.string.native_media_open_saved)) } }
    }
    val entries = data.sectionRows("entries")
    if (entries.isEmpty()) sectionFull { SectionCard(stringResource(R.string.native_section_folder_empty), stringResource(R.string.native_section_folder_empty_note)) }
    itemsIndexed(entries) { _, file ->
        val name = file.sectionText("name").ifBlank { stringResource(R.string.native_section_file) }
        val isFolder = file.sectionText("mime") == "inode/directory"
        if (isFolder) {
            SectionJump(name, stringResource(R.string.native_section_folder)) {
                val path = file.sectionText("path")
                if (!downloads.busy && path.startsWith("/") && !path.startsWith("//")) selectFolder(path)
            }
        } else {
            SectionCard(name, bytesLabel(file.optLong("size"))) {
                val path = nativeMediaPath(file.sectionText("url"), downloads.api.origin, mega = false)
                if (path != null) {
                    val entry = NativeMediaFile(path, name, file.sectionText("mime"), file.optLong("size"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (entry.kind.canPreview() || entry.kind == MediaKind.Audio) {
                            TextButton(onClick = { onPreview(entry) }) {
                                Text(stringResource(if (entry.kind == MediaKind.Audio) R.string.native_media_play else R.string.native_media_preview))
                            }
                        }
                        TextButton(
                            enabled = !downloads.busy && !downloads.pending,
                            onClick = { downloads.save(entry.path, entry.name, entry.mime) },
                        ) { Text(stringResource(R.string.native_section_save)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppearanceOptions(theme: String, setTheme: (String) -> Unit) {
    SectionCard(stringResource(R.string.native_section_appearance), stringResource(R.string.native_section_appearance_note)) {
        val options = buildList {
            add("system" to R.string.native_section_theme_system)
            add("light" to R.string.native_section_theme_light)
            add("dark" to R.string.native_section_theme_dark)
            add("amoled" to R.string.native_section_theme_amoled)
            add("classic" to R.string.next_brand)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add("dynamic" to R.string.native_section_theme_dynamic)
            }
        }
        Column(Modifier.selectableGroup()) {
            options.forEach { (key, label) ->
                val selected = theme.equals(key, ignoreCase = true)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected, onClick = { setTheme(key) }, role = Role.RadioButton),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RadioButton(selected = selected, onClick = null)
                    Text(stringResource(label))
                }
            }
        }
    }
}
