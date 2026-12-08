package space.vvvion.shell

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import java.io.ByteArrayOutputStream
import java.io.IOException

internal fun JSONObject.sectionText(key: String): String =
    if (isNull(key)) "" else optString(key).takeUnless { it == "null" }.orEmpty()

internal fun JSONObject.sectionRows(key: String): List<JSONObject> = optJSONArray(key)?.let { arr ->
    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
} ?: emptyList()

@Composable
internal fun SectionHero(title: String, details: String) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(32.dp), color = colors.primaryContainer) {
        Box(Modifier.fillMaxWidth()) {
            androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                drawRect(Brush.horizontalGradient(listOf(colors.primaryContainer,
                    androidx.compose.ui.graphics.lerp(colors.primaryContainer, colors.surfaceContainerHigh, .48f))))
                val center = androidx.compose.ui.geometry.Offset(size.width * .93f, size.height * .25f)
                repeat(3) { ring ->
                    drawCircle(colors.onPrimaryContainer.copy(alpha = .1f), size.height * (.32f + ring * .15f), center,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
                }
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 17.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("VVVION SPACE", style = MaterialTheme.typography.labelSmall,
                    color = colors.onPrimaryContainer)
                Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                    color = colors.onPrimaryContainer)
                Text(details, style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
            }
        }
    }
}

@Composable
internal fun SectionCard(title: String, details: String = "", content: @Composable ColumnScope.() -> Unit = {}) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
            if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SectionJump(title: String, details: String = "", click: () -> Unit) {
    Card(onClick = click, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun SectionFailure(error: Throwable, login: () -> Unit, retry: () -> Unit) {
    val status = (error as? ApiFailure)?.status ?: 0
    val needsLogin = status == 401
    val label = when (status) {
        401 -> "Нужен вход в VVVion"
        403 -> "Нет доступа"
        404 -> "Раздел недоступен"
        429 -> "Слишком много запросов"
        400 -> "Запрос не принят"
        in 500..599 -> "Сервис временно недоступен"
        else -> "Не удалось подключиться"
    }
    SectionCard(label, if (needsLogin) "Войдите, чтобы увидеть свои данные." else "Можно повторить запрос.") {
        OutlinedButton(onClick = if (needsLogin) login else retry) { Text(if (needsLogin) "Войти" else "Повторить") }
    }
}

@Composable
internal fun SectionsMore(data: JSONObject?, theme: String, setTheme: (String) -> Unit, navigate: (String) -> Unit, login: () -> Unit) {
    val user = data?.optJSONObject("user")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (user != null) {
            SectionCard(user.sectionText("name").ifBlank { "Аккаунт VVVion" }, user.sectionText("handle"))
        } else {
            SectionJump("Аккаунт", "Войти или продолжить как гость", login)
        }
        SectionCard("Оформление", "Цвета нативного интерфейса") {
            listOf("system" to "Как в системе", "light" to "Светлая", "dark" to "Тёмная", "amoled" to "AMOLED").forEach { (key, label) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = theme.equals(key, ignoreCase = true), onClick = { setTheme(key) })
                    Text(label)
                }
            }
        }
        SectionJump("Банк", "Баланс и операции") { navigate("bank") }
        SectionJump("Магазин", "Каталог VVVion") { navigate("shop") }
        SectionJump("Приложения", "Инструменты VVVion") { navigate("apps") }
        SectionJump("Диск", "Своё хранилище") { navigate("disk") }
        SectionJump("Читальня", "Книги и прогресс") { navigate("books") }
        SectionJump("Виджеты", "Баланс и города") { navigate("widgets") }
        SectionJump("Сайт и зеркало", "Проверка API и публичный кэш") { navigate("connection") }
    }
}

internal class FeedMutation {
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var needsLogin by mutableStateOf(false)
    var attempt: Pair<String, String>? = null
}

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
        mutation.error = ""
        mutation.needsLogin = false
        scope.launch {
            try { onWrite(action, body, idempotency); mutation.attempt = null; done() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val status = (e as? ApiFailure)?.status
                mutation.needsLogin = status == 401
                mutation.error = when (status) {
                    401 -> "Сессия истекла. Войдите снова."
                    403 -> "Это действие недоступно для аккаунта."
                    429 -> "Слишком много запросов. Повторите позже."
                    else -> "Не удалось сохранить. Можно повторить."
                }
            }
            finally { mutation.busy = false }
        }
    }
    val liked = post.optBoolean("liked")
    val author = post.optJSONObject("author")?.sectionText("name").orEmpty().ifBlank { "Участник" }
    SectionCard(author, sectionDate(post.sectionText("createdAt"))) {
        val body = post.sectionText("text")
        if (body.isNotBlank()) {
            Text(if (expanded || body.length <= 1300) body else body.take(1300).trimEnd() + "…",
                style = MaterialTheme.typography.bodyLarge)
            if (body.length > 1300) TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Свернуть" else "Читать дальше")
            }
        }
        post.sectionRows("media").take(4).forEach {
            val name = it.sectionText("name").ifBlank { "Вложение" }
            val path = it.sectionText("url")
            if (it.sectionText("mime") in previewMimeTypes && path.isNotBlank()) {
                SectionImagePreview(api, path, name)
            } else {
                OutlinedButton(onClick = onWeb) { Text(name) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                enabled = writable && !busy && postId.isNotBlank(),
                onClick = { write("like", JSONObject().put("liked", !liked)) {} },
            ) { Text(if (liked) "Нравится · ${post.optInt("likes")}" else "Лайк · ${post.optInt("likes")}") }
            TextButton(onClick = { showComment = !showComment }, enabled = postId.isNotBlank()) {
                Text("Ответы · ${post.optInt("comments")}")
            }
        }
        if (showComment) {
            TextButton(onClick = onWeb) { Text("Читать обсуждение на сайте") }
            OutlinedTextField(
                value = draft, onValueChange = { draft = it.take(2000) }, enabled = !busy,
                label = { Text("Ваш ответ") }, modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = writable && !busy && draft.isNotBlank(),
                onClick = { write("comments", JSONObject().put("text", draft.trim())) { draft = ""; showComment = false } },
            ) { Text("Отправить") }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        if (mutation.needsLogin) TextButton(onClick = onLogin) { Text("Войти") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

private fun sectionDate(value: String) = if (value.isBlank()) "" else value.replace('T', ' ').take(16) +
    if ('T' in value && value.endsWith("Z")) " UTC" else ""

private fun bytesLabel(bytes: Long): String = when {
    bytes < 1024 -> "$bytes Б"
    bytes < 1024L * 1024 -> "${bytes / 1024} КБ"
    bytes < 1024L * 1024 * 1024 -> "${bytes / (1024 * 1024)} МБ"
    else -> "${bytes / (1024 * 1024 * 1024)} ГБ"
}

internal fun LazyListScope.SectionContents(page: String, data: JSONObject, disk: SectionDownloads?, folder: String, openFolder: (String) -> Unit, onWeb: () -> Unit) {
        when (page) {
            "services" -> {
                val weather = data.optJSONObject("weather")
                item {
                if (weather == null) {
                    SectionCard("Погода", "Выберите город. Если город уже выбран, прогноз пока недоступен.")
                } else {
                    val now = weather.sectionText("temp").let { if (it.isEmpty()) "—" else "$it °C" }
                    SectionCard(weather.sectionText("city").ifBlank { "Погода" }, "Сейчас $now") {
                        Text("Ощущается: ${weather.sectionText("feels")} °C  •  Влажность: ${weather.sectionText("humidity")}%")
                        weather.sectionRows("days").forEach { day ->
                            Text("${day.sectionText("date")}  ·  ${day.sectionText("min")}° … ${day.sectionText("max")}°")
                        }
                    }
                }
                }
                val rates = data.sectionRows("rates")
                item { SectionCard("Курсы валют", if (rates.isEmpty()) "Курсы временно недоступны" else
                    "За 1 ${data.sectionText("ratesBase").ifBlank { "RUB" }}") {
                    rates.take(24).forEach { SectionMetric(it.sectionText("code"), it.sectionText("value")) }
                } }
                val calendar = data.sectionRows("calendar")
                item { SectionCard("Календарь на неделю", if (calendar.isEmpty()) "Нет ближайших событий" else "") }
                itemsIndexed(calendar) { _, event ->
                    SectionMetric(event.sectionText("title"), sectionDate(event.sectionText("at")))
                }
            }
            "apps", "widgets" -> {
                val widgets = data.sectionRows("widgets")
                if (widgets.isEmpty()) item { SectionCard("Нет виджетов", "Добавьте город в веб-версии VVVion.") }
                itemsIndexed(widgets) { _, widget ->
                    val weather = widget.sectionText("kind") == "weather"
                    SectionCard(widget.sectionText("title").ifBlank { "Виджет" },
                        if (weather) widget.sectionText("subtitle") else widget.sectionText("value"))
                }
            }
            "shop" -> {
                val balance = data.optJSONObject("wallet")?.sectionText("balance").orEmpty()
                if (balance.isNotBlank()) item { SectionCard("Ваш баланс", "$balance Вубли") }
                val items = data.sectionRows("items")
                if (items.isEmpty()) item { SectionCard("Каталог пуст", "Новые предложения появятся здесь.") }
                itemsIndexed(items) { _, it ->
                    val name = it.sectionText("title").ifBlank { it.sectionText("name") }
                    if (name.isNotBlank()) SectionCard(name, it.sectionText("note")) {
                        val price = it.sectionText("price")
                        if (price.isNotBlank()) Text("$price Вубли")
                    }
                }
            }
            "bank" -> {
                item { SectionCard("Ваш баланс", data.sectionText("balance") + " Вубли") {
                    data.optJSONObject("rate")?.sectionText("baseVubPerRub")?.takeIf { it.isNotBlank() }?.let {
                        Text("Базовый курс: $it Вубли за 1 ₽")
                    }
                }
                }
                data.optJSONObject("invite")?.takeIf { it.sectionText("code").isNotBlank() }?.let { invite ->
                    item { SectionCard("Приглашения", invite.sectionText("code")) {
                        Text("Начислено: ${invite.sectionText("earned").ifBlank { "0" }} Вубли")
                    }
                }
                }
                val history = data.sectionRows("history")
                item { SectionCard("История операций", if (history.isEmpty()) "Пока нет операций" else "") }
                itemsIndexed(history) { _, row ->
                    SectionMetric(row.sectionText("title").ifBlank { row.sectionText("kind") },
                        row.sectionText("amount") + " · " + sectionDate(row.sectionText("at")))
                }
            }
            "disk" -> if (disk != null) SectionDisk(data, disk, folder, openFolder)
            "books" -> {
                val books = data.sectionRows("shelf")
                if (books.isEmpty()) item { SectionCard("Полка пуста", "Добавьте книгу в веб-версии.") }
                itemsIndexed(books) { _, book ->
                    SectionCard(book.sectionText("title").ifBlank { "Без названия" }, book.sectionText("author")) {
                        val format = book.sectionText("format").uppercase()
                        val ratio = book.optJSONObject("progress")?.optDouble("ratio", 0.0)?.coerceIn(0.0, 1.0) ?: 0.0
                        Text(listOf(format, "${(ratio * 100).toInt()} % прочитано").filter { it.isNotBlank() }.joinToString("  •  "))
                        LinearProgressIndicator(progress = ratio.toFloat(), modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = onWeb) { Text("Перейти к чтению") }
                    }
                }
            }
        }
}

@Composable
private fun SectionMetric(name: String, value: String) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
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
        Text("Предпросмотр недоступен", color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else if (requested) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        OutlinedButton(onClick = { requested = true }) { Text("Показать: $name") }
    }
}

internal class SectionDownloads(val api: NativeApi, val pending: Boolean, val busy: Boolean, val message: String, val save: (String, String) -> Unit)

@Composable
internal fun rememberSectionDownloads(api: NativeApi, refreshKey: Int): SectionDownloads {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingPath by rememberSaveable(api.origin, refreshKey) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val path = pendingPath
        pendingPath = ""
        if (uri == null || path.isBlank()) return@rememberLauncherForActivityResult
        busy = true
        message = ""
        scope.launch {
            var completed = false
            try {
                withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val output = resolver.openOutputStream(uri, "w") ?: error("No stream")
                    output.use { api.download(path, it) }
                    completed = true
                }
                message = "Файл сохранён"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Не удалось скачать файл"
            } finally {
                if (!completed) withContext(Dispatchers.IO + NonCancellable) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                }
                busy = false
            }
        }
    }
    return SectionDownloads(api, pendingPath.isNotBlank(), busy, message) { path, name ->
        pendingPath = path
        picker.launch(name.substringAfterLast('/').substringAfterLast('\\').ifBlank { "download" })
    }
}

private fun LazyListScope.SectionDisk(data: JSONObject, downloads: SectionDownloads, folder: String, selectFolder: (String) -> Unit) {
    val usage = data.optJSONObject("usage")
    if (usage != null) {
        val used = usage.optLong("usedBytes")
        val limit = usage.optLong("limitBytes")
        item { SectionCard("Место на диске", bytesLabel(used) + if (limit > 0) " из " + bytesLabel(limit) else "") {
            if (limit > 0) LinearProgressIndicator(
                progress = (used.toDouble() / limit).coerceIn(0.0, 1.0).toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    }
    if (folder != "/") item { OutlinedButton(onClick = { selectFolder("/") }, enabled = !downloads.busy) { Text("В корень диска") } }
    if (downloads.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    if (downloads.message.isNotBlank()) item { Text(downloads.message, style = MaterialTheme.typography.bodyMedium) }
    val entries = data.sectionRows("entries")
    if (entries.isEmpty()) item { SectionCard("Папка пуста", "Загруженные файлы появятся здесь.") }
    itemsIndexed(entries) { _, file ->
        val name = file.sectionText("name").ifBlank { "Файл" }
        val isFolder = file.sectionText("mime") == "inode/directory"
        if (isFolder) {
            SectionJump(name, "Папка") {
                val path = file.sectionText("path")
                if (!downloads.busy && path.startsWith("/") && !path.startsWith("//")) selectFolder(path)
            }
        } else {
            SectionCard(name, bytesLabel(file.optLong("size"))) {
                val url = file.sectionText("url")
                val thumb = file.sectionText("thumb")
                if (thumb.isNotBlank() && file.sectionText("mime") in previewMimeTypes) SectionImagePreview(downloads.api, thumb, name)
                if (url.isNotBlank()) TextButton(
                    enabled = !downloads.busy && !downloads.pending,
                    onClick = { downloads.save(url, name) },
                ) { Text("Сохранить") }
            }
        }
    }
}
