package space.vvvion.shell

import android.content.Context
import android.util.AtomicFile
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.Reader
import java.net.URI
import java.net.URL
import java.util.UUID
import kotlin.coroutines.resume
import javax.net.ssl.HttpsURLConnection

class ApiFailure(val status: Int, val code: String, message: String, val redirectOrigin: String? = null) : IOException(message)
data class ChatEvent(val id: String?, val delta: String?, val done: Boolean, val messageId: String?,
    val code: String?, val error: String?, val input: Int?, val output: Int?,
    val toolStep: ChatToolStep? = null, val sources: List<ChatSource> = emptyList(), val image: String? = null)
data class ChatToolStep(val id: String, val label: String, val status: String, val detail: String?)
data class ChatSource(val title: String, val url: String)

data class NativeMediaInfo(val mimeType: String?, val contentDisposition: String?, val sizeBytes: Long?)

class NativeApi(context: Context, val origin: String = MAIN) {
    companion object {
        const val MAIN = "https://vvvion.space"
        const val MIRROR = "https://rus.vvvion.space"
        private const val PREFIX = "/api/mobile/v1"
        private const val JSON_LIMIT = 4 * 1024 * 1024
        private val PUBLIC_PATHS = setOf("/config", "/models")
        private val cacheLock = Any()
        private val keyFormat = Regex("[A-Za-z0-9._:-]{8,128}")
    }

    init { require(origin == MAIN || origin == MIRROR) }
    private val cacheRoot = File(context.applicationContext.cacheDir, "mobile-v1-public")
    private data class Snapshot(val etag: String?, val value: JSONObject)
    private fun cacheFile(path: String) = AtomicFile(File(cacheRoot,
        (if (origin == MAIN) "main" else "mirror") + path.replace('/', '-') + ".json"))

    private fun readSnapshot(path: String): Snapshot? = synchronized(cacheLock) {
        if (path !in PUBLIC_PATHS) return@synchronized null
        try {
            val json = parseJson(cacheFile(path).openRead().use { readBounded(it, JSON_LIMIT + 2048) })
            Snapshot(json.stringOrNull("etag"), json.getJSONObject("data"))
        } catch (_: IOException) { null } catch (_: JSONException) { null }
    }

    private fun saveSnapshot(path: String, etag: String?, value: JSONObject) = synchronized(cacheLock) {
        try {
            cacheRoot.mkdirs()
            val file = cacheFile(path)
            val output = file.startWrite()
            try {
                output.write(JSONObject().put("etag", etag?.takeIf { it.length <= 512 })
                    .put("data", value).toString().toByteArray(Charsets.UTF_8))
                file.finishWrite(output)
            } catch (e: Exception) { file.failWrite(output); throw e }
        } catch (_: IOException) { /* Public snapshot is an optimization. */ }
    }

    suspend fun cached(path: String): JSONObject? = withContext(Dispatchers.IO) { readSnapshot(path)?.value }
    suspend fun cacheBytes(): Long = withContext(Dispatchers.IO) { cacheRoot.listFiles()?.sumOf { it.length() } ?: 0L }
    suspend fun clearCache() = withContext(Dispatchers.IO) { synchronized(cacheLock) { cacheRoot.listFiles()?.forEach { it.delete() } } }

    suspend fun get(path: String, publicCache: Boolean = false): JSONObject = withContext(Dispatchers.IO) {
        val isPublic = path in PUBLIC_PATHS
        val wantCache = publicCache && isPublic
        val snapshot = if (wantCache) readSnapshot(path) else null
        val conn = open(endpoint(path), "GET", "application/json", !isPublic)
        try {
            snapshot?.etag?.let { conn.setRequestProperty("If-None-Match", it) }
            val status = response(conn, !isPublic)
            if (status == 304 && snapshot != null) return@withContext snapshot.value
            val value = readJsonResponse(conn, status)
            if (wantCache) {
                val directives = conn.getHeaderField("Cache-Control").orEmpty().split(',')
                    .map { it.trim().substringBefore('=').lowercase() }
                if ("public" in directives && "private" !in directives && "no-store" !in directives)
                    saveSnapshot(path, conn.getHeaderField("ETag"), value)
                else synchronized(cacheLock) { cacheFile(path).delete() }
            }
            value
        } finally { conn.disconnect() }
    }

    suspend fun post(path: String, body: JSONObject, key: String = UUID.randomUUID().toString()): JSONObject =
        withContext(Dispatchers.IO) {
            val conn = open(endpoint(path), "POST", "application/json", true)
            try {
                writeBody(conn, body.toString().toByteArray(Charsets.UTF_8), key)
                readJsonResponse(conn, response(conn, true))
            } finally { conn.disconnect() }
        }


    private fun canonicalSessionCookie(): String? = canonicalSessionFromHeader(
        CookieManager.getInstance().getCookie("$MAIN/"))

    fun connectSessionStamp(): String? = canonicalSessionCookie()?.let(::canonicalSessionDigest)

    suspend fun connectMe(): JSONObject = canonicalRequest("$PREFIX/me")
    suspend fun connectStatus(): JSONObject = canonicalRequest("$PREFIX/connect/status")
    suspend fun connectConfig(serverId: String): JSONObject {
        require(serverId.isNotBlank() && serverId.length <= 160)
        return canonicalRequest("$PREFIX/connect/config", JSONObject().put("serverId", serverId))
    }

    suspend fun signOutCanonical(): Unit = withContext(Dispatchers.IO) {
        val session = canonicalSessionCookie() ?: return@withContext
        val result = canonicalRequest("/api/auth/sign-out", JSONObject(), session)
        if (!result.optBoolean("success", false))
            throw ApiFailure(0, "sign_out_unconfirmed", "Cannot confirm sign out")
        val manager = CookieManager.getInstance()
        withContext(Dispatchers.Main.immediate) {
            if (canonicalSessionCookie() != session)
                throw ApiFailure(409, "session_changed", "Session changed during sign out")
            // Expire only this canonical host's Better Auth session cookies.
            val names = manager.getCookie("$MAIN/").orEmpty().split(';').map { it.trim().substringBefore('=') }
                .filter { it == AUTH_COOKIE || it == "__Host-grok-auth.dont_remember" ||
                    it == "__Host-grok-auth.session_data" || AUTH_CHUNK.matches(it) }.distinct()
            for (name in names.filterNot { it == AUTH_COOKIE } + AUTH_COOKIE) {
                val current = canonicalSessionCookie()
                if (current != session)
                    throw ApiFailure(409, "session_changed", "Session changed during sign out")
                kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
                    manager.setCookie("$MAIN/", "$name=; Path=/; Max-Age=0; Secure; HttpOnly; SameSite=Lax") {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
            }
        }
        manager.flush()
        if (canonicalSessionCookie() != null)
            throw ApiFailure(0, "sign_out_unconfirmed", "Cannot clear local session")
    }

    private suspend fun canonicalRequest(path: String, body: JSONObject? = null, expectedSession: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val session = canonicalSessionCookie() ?: throw ApiFailure(401, "unauthorized", "Sign in required")
            if (expectedSession != null && session != expectedSession)
                throw ApiFailure(409, "session_changed", "Session changed")
            val url = safeDownloadUrl(MAIN, path)
            val conn = open(url, if (body == null) "GET" else "POST", "application/json", true, session, true)
            try {
                if (body != null) {
                    val payload = body.toString().toByteArray(Charsets.UTF_8)
                    conn.doOutput = true
                    conn.setFixedLengthStreamingMode(payload.size)
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(payload) }
                }
                val status = response(conn, false)
                if (status !in 200..299) {
                    val error = failure(conn, status)
                    throw ApiFailure(status, error.code, "HTTP $status")
                }
                val result = readJsonResponse(conn, status)
                currentCoroutineContext().ensureActive()
                if (canonicalSessionCookie() != session)
                    throw ApiFailure(409, "session_changed", "Session changed during request")
                result
            } finally { conn.disconnect() }
        }

    suspend fun inspectMedia(path: String): NativeMediaInfo = withContext(Dispatchers.IO) {
        val url = safeDownloadUrl(origin, path)
        require(MEGA_FILE.matches(url.path) && (url.query == null || url.query == "proxy=1"))
        val conn = open(URL("$origin${url.path}?proxy=1"), "HEAD", "*/*", true)
        try {
            val status = response(conn, true)
            if (status != 200) throw failure(conn, status)
            NativeMediaInfo(conn.contentType?.substringBefore(';')?.trim(),
                conn.getHeaderField("Content-Disposition"), conn.contentLengthLong.takeIf { it >= 0 })
        } finally { conn.disconnect() }
    }

    suspend fun stopChat(chatId: String) { post("/chat/stop", JSONObject().put("chatId", chatId)) }

    suspend fun download(path: String, sink: OutputStream): Unit = withContext(Dispatchers.IO) {
        val conn = open(safeDownloadUrl(origin, path), "GET", "*/*", true)
        try {
            val status = response(conn, true)
            if (status != 200) throw failure(conn, status)
            val limit = 200L * 1024 * 1024
            if (conn.contentLengthLong > limit) throw ApiFailure(413, "file_too_large", "File is too large")
            conn.inputStream.use { input ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > limit) throw ApiFailure(413, "file_too_large", "File is too large")
                    sink.write(buffer, 0, count)
                }
            }
        } finally { conn.disconnect() }
    }

    private fun endpoint(path: String) = safeDownloadUrl(origin, PREFIX + validateRelative(path))

    private fun open(url: URL, method: String, accept: String, cookies: Boolean,
                     fixedCookie: String? = null, useFixedCookie: Boolean = false): HttpsURLConnection =
        (url.openConnection() as HttpsURLConnection).apply {
            instanceFollowRedirects = false
            useCaches = false
            requestMethod = method
            connectTimeout = 5_000
            readTimeout = if (accept == "text/event-stream") 24_000 else 8_000
            setRequestProperty("User-Agent", "VVVionNative/1.0")
            setRequestProperty("Accept", accept)
            setRequestProperty("X-VVVion-App", "1")
            if (method == "POST") {
                val requestOrigin = "${url.protocol}://${url.host}"
                setRequestProperty("Origin", requestOrigin)
                setRequestProperty("Referer", "$requestOrigin/")
            }
            if (cookies) (if (useFixedCookie) fixedCookie else cookie(url))?.let {
                setRequestProperty("Cookie", it)
            }
        }

    private fun cookie(url: URL): String? = CookieManager.getInstance().getCookie(url.toString())
        ?.takeUnless { '\r' in it || '\n' in it }
        ?.split(';')?.map { it.trim() }?.filter {
            val name = it.substringBefore('=')
            name == "__Host-vvvion_mobile_guest" || name == "vvvion_guest" ||
                name == "__Host-grok-auth.session_token" || name == "grok-auth.session_token"
        }?.joinToString("; ")?.takeUnless { it.isBlank() }

    private fun response(conn: HttpsURLConnection, cookies: Boolean): Int {
        val status = conn.responseCode
        if (status in 300..399 && status != 304) {
            val proposed = conn.getHeaderField("Location")
            val allowed = if (!cookies && conn.requestMethod == "GET" && conn.url.path == PREFIX + "/config" &&
                origin == MAIN && proposed == MIRROR + PREFIX + "/config") MIRROR else null
            throw ApiFailure(status, "unexpected_redirect", "Unexpected API redirect", allowed)
        }
        if (cookies) {
            val headers = conn.headerFields.entries.filter { it.key?.equals("Set-Cookie", true) == true }
                .flatMap { it.value }.flatMap { it.split(Regex(",(?=\\s*[A-Za-z0-9_-]+=)")) }
                .map { it.trim() }.filter { isHostOnlyCookie(it) }
            if (headers.isNotEmpty()) CookieManager.getInstance().apply {
                headers.forEach { setCookie(conn.url.toString(), it) }
                flush()
            }
        }
        return status
    }

    private fun writeBody(conn: HttpsURLConnection, body: ByteArray, key: String) {
        require(keyFormat.matches(key))
        if (body.size > JSON_LIMIT) throw ApiFailure(413, "request_too_large", "Request is too large")
        conn.doOutput = true
        conn.setFixedLengthStreamingMode(body.size)
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.setRequestProperty("Idempotency-Key", key)
        conn.outputStream.use { it.write(body) }
    }

    private fun readJsonResponse(conn: HttpsURLConnection, status: Int): JSONObject {
        if (status !in 200..299) throw failure(conn, status)
        if (status == 204) return JSONObject()
        val type = conn.contentType.orEmpty().substringBefore(';').trim()
        if (!type.equals("application/json", true) && !type.endsWith("+json", true))
            throw ApiFailure(status, "bad_content_type", "Invalid API response")
        return conn.inputStream.use { parseJson(readBounded(it, JSON_LIMIT)) }
    }

    private fun failure(conn: HttpsURLConnection, status: Int): ApiFailure {
        val body = try { conn.errorStream?.use { parseJson(readBounded(it, 8192)) } }
                   catch (_: IOException) { null }
        return ApiFailure(status, body?.stringOrNull("code")?.take(100) ?: "http_$status",
            body?.stringOrNull("message")?.take(600) ?: "HTTP $status")
    }

    suspend fun streamChat(body: JSONObject, key: String, onEvent: suspend (ChatEvent) -> Unit): Unit =
        withContext(Dispatchers.IO) {
            val url = endpoint("/chat")
            val request = body.toString().toByteArray(Charsets.UTF_8)
            var session = cookie(url)
            var lastId: String? = null
            var attempt = 0
            var finished = false
            var reportedError = false
            var delivering = false
            val seen = LinkedHashSet<String>()
            while (true) {
                currentCoroutineContext().ensureActive()
                if (attempt > 0 && cookie(url) != session)
                    throw ApiFailure(401, "session_changed", "Session changed while streaming")
                val conn = open(url, "POST", "text/event-stream", true, session, true)
                try {
                    lastId?.let { conn.setRequestProperty("Last-Event-ID", it) }
                    writeBody(conn, request, key)
                    val status = response(conn, true)
                    if (status !in 200..299) throw failure(conn, status)
                    if (!conn.contentType.orEmpty().substringBefore(';').trim().equals("text/event-stream", true))
                        throw ApiFailure(status, "bad_content_type", "Invalid stream response")
                    if (attempt == 0) session = cookie(url)
                    conn.inputStream.reader(Charsets.UTF_8).buffered().use { reader ->
                        val decoder = SseDecoder(reader)
                        while (!finished) {
                            currentCoroutineContext().ensureActive()
                            val frame = decoder.next() ?: break
                            val id = frame.id
                            if (id != null && id in seen) continue
                            val event = frame.chatEvent()
                            if (id != null) {
                                if (seen.size >= 4096) seen.remove(seen.first())
                                seen.add(id)
                                lastId = id
                            }
                            reportedError = reportedError || event.error != null
                            finished = event.done
                            delivering = true
                            withContext(Dispatchers.Main.immediate) { onEvent(event) }
                            delivering = false
                        }
                    }
                    if (finished || reportedError) return@withContext
                    throw IOException("Stream closed before completion")
                } catch (e: IOException) {
                    if (e is ApiFailure || delivering || attempt > 0 || lastId == null || finished || reportedError) throw e
                } finally { conn.disconnect() }
                attempt++
                delay(3_000)
            }
        }
}

private fun JSONObject.stringOrNull(key: String) = opt(key) as? String
private fun parseJson(text: String): JSONObject = try { JSONObject(text) }
catch (_: JSONException) { throw ApiFailure(0, "bad_json", "Invalid API JSON") }

private fun readBounded(input: InputStream, limit: Int): String {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        if (out.size() + n > limit) throw ApiFailure(0, "response_too_large", "API response is too large")
        out.write(buf, 0, n)
    }
    return out.toString("UTF-8")
}

private val pathEscapes = Regex("%(?:00|0a|0d|25|2e|2f|5c)", RegexOption.IGNORE_CASE)
internal fun validateRelative(path: String): String {
    require(path.startsWith('/') && !path.startsWith("//") && path.length <= 8192)
    val uri = URI.create(path)
    require(!uri.isAbsolute && uri.rawAuthority == null && uri.rawFragment == null)
    val rawPath = uri.rawPath ?: throw IllegalArgumentException("Missing API path")
    require("//" !in rawPath && rawPath == uri.normalize().rawPath && pathEscapes.find(rawPath) == null)
    return path
}

internal fun safeDownloadUrl(origin: String, path: String): URL {
    require(origin == NativeApi.MAIN || origin == NativeApi.MIRROR)
    val relative = if (path.startsWith("$origin/")) path.removePrefix(origin) else path
    require(validateRelative(relative).startsWith("/api/"))
    return URL(origin + relative)
}

internal fun isHostOnlyCookie(header: String): Boolean = header.split(';').drop(1)
    .none { it.substringBefore('=').trim().equals("Domain", true) }

internal data class SseFrame(val id: String?, val type: String?, val data: String) {
    fun chatEvent(): ChatEvent {
        val json = parseJson(data)
        val usage = json.optJSONObject("usage")
        val code = json.stringOrNull("code")
        val error = if (type == "error") json.stringOrNull("message") ?: "Stream error" else null
        val step = if (type == "step") {
            val stepId = json.stringOrNull("id")
            val label = json.stringOrNull("label")
            val status = json.stringOrNull("status")
            if (stepId.isNullOrBlank() || label.isNullOrBlank() || status !in setOf("running", "done", "error")) null
            else ChatToolStep(stepId.take(120), label.take(160), status.orEmpty(), json.stringOrNull("detail")?.take(300))
        } else null
        val sources = if (type == "sources") json.sectionRows("sources").take(8).mapNotNull { row ->
            val url = row.stringOrNull("url")?.let(::safeChatUrl) ?: return@mapNotNull null
            ChatSource(row.stringOrNull("title")?.take(160).orEmpty().ifBlank { url }, url)
        } else emptyList()
        return ChatEvent(id, json.stringOrNull("delta"), json.optBoolean("done"), json.stringOrNull("messageId"),
            code, error, (usage?.opt("in") as? Number)?.toInt(), (usage?.opt("out") as? Number)?.toInt(),
            toolStep = step, sources = sources,
            image = if (type == "image") json.stringOrNull("url") else null)
    }
}

internal class SseDecoder(reader: Reader) {
    private val source = if (reader is java.io.BufferedReader) reader else reader.buffered()
    private val maxFrame = 256 * 1024
    private val validId = Regex("[A-Za-z0-9._:-]{1,160}")
    private var firstLine = true

    fun next(): SseFrame? {
        var id: String? = null
        var type: String? = null
        val data = StringBuilder()
        var hasData = false
        while (true) {
            val line = readLine() ?: return null
            if (line.isEmpty()) {
                if (hasData) return SseFrame(id, type, data.toString())
                id = null; type = null
                continue
            }
            if (line.startsWith(':')) continue
            val field = line.substringBefore(':')
            val value = line.substringAfter(':', "").removePrefix(" ")
            when (field) {
                "id" -> id = value.takeIf(validId::matches)
                "event" -> type = value
                "data" -> {
                    if (data.length + value.length + 1 > maxFrame)
                        throw ApiFailure(0, "stream_event_too_large", "Stream event is too large")
                    if (hasData) data.append('\n')
                    data.append(value)
                    hasData = true
                }
            }
        }
    }

    private fun readLine(): String? {
        val out = StringBuilder()
        while (true) {
            val next = source.read()
            if (next < 0) return null
            val c = next.toChar()
            if (firstLine) {
                firstLine = false
                if (c == '\uFEFF') continue
            }
            if (c == '\n') return out.toString()
            if (c == '\r') {
                source.mark(1)
                if (source.read() != '\n'.code) source.reset()
                return out.toString()
            }
            if (out.length >= maxFrame) throw ApiFailure(0, "stream_line_too_large", "Stream line is too large")
            out.append(c)
        }
    }
}

private const val AUTH_COOKIE = "__Host-grok-auth.session_token"
private val AUTH_CHUNK = Regex("__Host-grok-auth[.]session_data[.][0-9]{1,3}")
private val MEGA_FILE = Regex("/api/mega/[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")
internal fun canonicalSessionFromHeader(header: String?): String? {
    if (header == null || '\r' in header || '\n' in header) return null
    val cookies = header.split(';').map { it.trim() }.filter { it.substringBefore('=') == AUTH_COOKIE }
    return cookies.singleOrNull()?.takeIf { piece ->
        val value = piece.substringAfter('=', "")
        value.length in 1..2048 && value.all { it in '!'..'~' && it != ',' && it != '"' && it != '\\' }
    }
}
internal fun canonicalSessionDigest(cookie: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(cookie.toByteArray(Charsets.UTF_8)).joinToString("") { byte -> (byte.toInt() and 255).toString(16).padStart(2, '0') }
