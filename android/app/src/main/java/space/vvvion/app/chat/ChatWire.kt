package space.vvvion.app

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** The answer of the server said no, or there was no answer at all ([status] 0). */
internal class WireError(val status: Int, message: String) : IOException(message) {
    /** The connection failed: the same step may be repeated. */
    val offline get() = status == 0 || status >= 500
}

internal data class ServerEvent(val name: String, val data: String, val id: String)

/** Everything the chats need from the outside. The device preview puts sample answers behind it. */
internal interface ChatWire {
    fun signedIn(): Boolean
    suspend fun get(path: String): JSONObject
    suspend fun post(path: String, body: JSONObject, key: String = UUID.randomUUID().toString()): JSONObject
    /** Server-sent events. With a body it is a POST, such as a question to a model. */
    fun events(path: String, body: JSONObject? = null, key: String = "", after: String = ""): Flow<ServerEvent>
    suspend fun download(path: String, into: File, onProgress: (Float) -> Unit = {})
    suspend fun transcribe(file: File, mime: String): String
    /** Speech for a short piece of text. */
    suspend fun speak(text: String, into: File) { throw WireError(0, "") }
    /** A sound made by request: the answer is the file itself, whatever it takes to make it. */
    suspend fun make(path: String, body: JSONObject, into: File) { throw WireError(0, "") }
    /** One file as the whole body of a request. */
    suspend fun send(path: String, bytes: ByteArray, mime: String): JSONObject = throw WireError(0, "")
    /** The same for a big file: it is read while it goes. */
    suspend fun sendFile(path: String, file: File, mime: String): JSONObject = throw WireError(0, "")
    /** A part of a file as the whole body. [onBytes]: how many bytes have left; [left]: all of them have, the answer is still on its way. */
    suspend fun piece(path: String, file: File, offset: Long, length: Long, onBytes: (Long) -> Unit, left: () -> Unit): JSONObject = throw WireError(0, "")
    /** A file of the site by its own address. */
    suspend fun fetch(address: String, into: File) { throw WireError(0, "") }
    /** A form with files, as the site sends a post. */
    suspend fun form(path: String, fields: Map<String, String>, files: List<Picked>, onProgress: (Float) -> Unit): JSONObject = throw WireError(0, "")
    /** Opens files of the site itself: it carries the account there and nowhere else. */
    val siteClient: OkHttpClient? get() = null
    /** For players that open an address themselves. */
    fun headers(): Map<String, String> = emptyMap()
    val client: OkHttpClient? get() = null
    /** The full address of a picture, and whether it needs the account. */
    fun picture(address: String): String
}

/** Without an account the server knows this phone by two cookies of its own address: they count the free questions. */
private class GuestJar(context: Context) : okhttp3.CookieJar {
    private val prefs = context.getSharedPreferences("guestChat", Context.MODE_PRIVATE)
    override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
        if (url.host != "backend.vvvion.space") return
        val edit = prefs.edit()
        for (cookie in cookies) if (cookie.name in NAMES) edit.putString(cookie.name, cookie.toString())
        edit.apply()
    }
    override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> = if (url.host != "backend.vvvion.space") emptyList() else NAMES.mapNotNull { name -> prefs.getString(name, null)?.let { okhttp3.Cookie.parse(url, it) }?.takeIf { it.expiresAt > System.currentTimeMillis() } }
    private companion object { val NAMES = listOf("__Host-vvvion_mobile_guest", "vvvion_guest") }
}

/** backend.vvvion.space, the address made for the native app. The account is the one of the page inside this app. */
/** Sections that are worth opening without a network. Money, codes and what is asked for again every moment are not among them. */
private val LATER = Regex("^/(?:music(?:\\?what=(?:catalog|charts|library|list|recent|lyrics|artist|songs|tracks)\\b.*)?|leisure\\?what=(?:podcasts|episodes|books|games|screen)\\b.*|article\\?.*|calendar\\?from=.*|circle/wall.*|circle/stickers|account|projects.*|pet|models|voice|ai/settings|storage\\?place=(?!find).*|services(?:\\?(?:news|base)=.*)?|shop)$")
internal fun readsLater(path: String) = LATER.matches(path)

internal class BackendWire(context: Context) : ChatWire {
    private val app = context.applicationContext
    private val json = "application/json; charset=utf-8".toMediaType()

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .cookieJar(GuestJar(app))
        .addInterceptor { chain ->
            val asked = chain.request()
            val bearer = if (asked.url.host == HOST) token() else null
            chain.proceed(if (bearer == null) asked else asked.newBuilder().header("Authorization", "Bearer $bearer").build())
        }.build()
    private val live = http.newBuilder().readTimeout(35, TimeUnit.SECONDS).build()
    private val slow = http.newBuilder().readTimeout(100, TimeUnit.SECONDS).build()
    private val patient = http.newBuilder().readTimeout(150, TimeUnit.SECONDS).build()

    /** Files go by connections of their own: several streams inside one connection share a window that holds back a fast network. */
    private val uploads = http.newBuilder().protocols(listOf(okhttp3.Protocol.HTTP_1_1)).writeTimeout(45, TimeUnit.SECONDS).readTimeout(130, TimeUnit.SECONDS)
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 12 }).connectionPool(okhttp3.ConnectionPool(6, 2, TimeUnit.MINUTES)).build()

    /** Pictures of people live on the site itself and need its cookie. */
    val pictures: OkHttpClient = http.newBuilder().followRedirects(true).addNetworkInterceptor { chain -> // for every hop, so a redirect to another host gets no cookie
        val asked = chain.request()
        val cookie = if (asked.url.host == SITE_HOST) siteCookie() else null
        chain.proceed(if (cookie == null) asked else asked.newBuilder().header("Cookie", cookie).build())
    }.build()

    private fun siteCookie(): String? = try { CookieManager.getInstance().getCookie(DesktopQrProtocol.ORIGIN) } catch (_: RuntimeException) { null }
    private fun token(): String? = DesktopQrProtocol.sessionBearer(siteCookie())
    override fun signedIn() = token() != null
    /** Changes when another account, or none, comes to this phone. */
    fun who(): String = token().orEmpty()

    private fun request(path: String) = Request.Builder().url(BASE + path)
        .header("Accept", "application/json").header("Origin", DesktopQrProtocol.ORIGIN)
        .header("X-VVVion-App", "1").header("X-VVVion-Lang", chatLang())

    /** A socket does not hear that the thread is interrupted: whoever leaves closes the request itself, so nothing is loaded for nobody. */
    private suspend fun <T> heard(client: OkHttpClient, request: Request, read: (Response) -> T): T {
        val call = client.newCall(request)
        val done = java.util.concurrent.atomic.AtomicBoolean()
        try {
            return coroutineScope {
                val leaving = launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { if (!done.get()) call.cancel() } }
                try { runInterruptible(Dispatchers.IO) { call.execute().use(read) } } finally { done.set(true); leaving.cancel() }
            }
        } catch (error: IOException) { currentCoroutineContext().ensureActive(); throw error }
    }

    private suspend fun call(client: OkHttpClient, request: Request): JSONObject = withContext(Dispatchers.IO) {
        try {
            heard(client, request, ::answer)
        } catch (error: WireError) { throw error }
        catch (error: IOException) { throw WireError(0, tr("Нет связи", "No connection", "Байланыс жоқ")) }
    }

    private fun answer(response: Response): JSONObject {
        val text = response.body?.string().orEmpty()
        val body = try { JSONObject(text) } catch (_: org.json.JSONException) { JSONObject() }
        if (response.isSuccessful) return body
        throw WireError(response.code, body.optString("message").ifBlank { httpText(response.code) })
    }

    /** What can be read without a network: the last answer stays on the phone, sealed like the chats, and leaves together with the account. */
    private val shelf = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    override suspend fun get(path: String): JSONObject {
        if (!readsLater(path)) return call(http, request(path).build())
        val key = "get|${chatLang()}|$path"
        return try { call(http, request(path).build()).also { row -> shelf.launch { ChatShelf.keep(app, key, row.toString()) } } }
        catch (error: WireError) { if (!error.offline) throw error; ChatShelf.read(app, key)?.let { try { JSONObject(it) } catch (_: org.json.JSONException) { null } } ?: throw error }
    }

    override suspend fun post(path: String, body: JSONObject, key: String) = call(
        if (path == "/circle/ask" || path == "/studio" || path == "/music" && body.optString("action") in setOf("mix", "meaning")) patient else http,
        request(path).header("Idempotency-Key", key).post(body.toString().toRequestBody(json)).build(),
    )

    override fun events(path: String, body: JSONObject?, key: String, after: String): Flow<ServerEvent> = callbackFlow {
        val builder = request(path).header("Accept", "text/event-stream")
        if (key.isNotEmpty()) builder.header("Idempotency-Key", key)
        if (after.isNotEmpty()) builder.header("Last-Event-ID", after)
        if (body != null) builder.post(body.toString().toRequestBody(json))
        val call = live.newCall(builder.build())
        val reader = Thread({
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) answer(response)
                    val source = response.body?.source() ?: throw IOException("empty")
                    val frames = EventReader()
                    while (true) frames.line(source.readUtf8Line() ?: break)?.let { trySendBlocking(it) }
                }
                close()
            } catch (error: WireError) { close(error) }
            catch (error: IOException) { close(if (call.isCanceled()) null else WireError(0, tr("Нет связи", "No connection", "Байланыс жоқ"))) }
        }, "vv-events")
        reader.start()
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    override suspend fun download(path: String, into: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val part = File(into.path + ".part")
        try {
            heard(http, request(path).build()) { response ->
                    if (!response.isSuccessful) answer(response)
                    val body = response.body ?: throw IOException("empty")
                    val total = body.contentLength()
                    into.parentFile?.mkdirs()
                    part.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        val input = body.byteStream()
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            if (total > 0) onProgress(done.toFloat() / total)
                        }
                    }
            }
            if (!part.renameTo(into)) throw IOException("rename")
        } catch (error: CancellationException) { part.delete(); throw error }
        catch (error: IOException) { part.delete(); throw error as? WireError ?: WireError(0, tr("Файл не загрузился", "The file did not load", "Файл жүктелмеді")) }
    }

    /** A file of the site by its own address, up to 80 MB. */
    override suspend fun fetch(address: String, into: File) = withContext(Dispatchers.IO) {
        try {
            heard(pictures, Request.Builder().url(address).build()) { response ->
                if (!response.isSuccessful) throw WireError(response.code, httpText(response.code))
                into.parentFile?.mkdirs()
                into.outputStream().use { out -> val input = (response.body ?: throw IOException("empty")).byteStream(); val buffer = ByteArray(64 * 1024); var total = 0L
                    while (true) { val n = input.read(buffer); if (n < 0) break; total += n; if (total > DOC_BYTES) throw WireError(413, httpText(413)); out.write(buffer, 0, n) } }
            }
        } catch (error: WireError) { throw error } catch (error: IOException) { throw WireError(0, tr("Файл не загрузился", "The file did not load", "Файл жүктелмеді")) }
    }
    override suspend fun transcribe(file: File, mime: String): String {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType())).build()
        val said = call(slow, Request.Builder().url(DesktopQrProtocol.ORIGIN + "/api/transcribe").header("Origin", DesktopQrProtocol.ORIGIN).post(form).build())
        return said.optString("text").trim()
    }

    override suspend fun speak(text: String, into: File) = sound(Request.Builder().url(DesktopQrProtocol.ORIGIN + "/api/tts").header("Origin", DesktopQrProtocol.ORIGIN).post(JSONObject().put("text", text).toString().toRequestBody(json)).build(), slow, into)
    override suspend fun make(path: String, body: JSONObject, into: File) = sound(request(path).header("Idempotency-Key", UUID.randomUUID().toString()).post(body.toString().toRequestBody(json)).build(), patient, into)
    private suspend fun sound(asked: Request, by: OkHttpClient, into: File) = withContext(Dispatchers.IO) {
        try {
            heard(by, asked) { response ->
                if (!response.isSuccessful) answer(response)
                into.parentFile?.mkdirs()
                into.outputStream().use { out -> (response.body ?: throw IOException("empty")).byteStream().copyTo(out) }
            }
            Unit
        } catch (error: WireError) { throw error } catch (error: IOException) { throw WireError(0, tr("Озвучка не загрузилась", "The speech did not load", "Дыбыс жүктелмеді")) }
    }
    override suspend fun send(path: String, bytes: ByteArray, mime: String) = call(slow, request(path).header("Idempotency-Key", UUID.randomUUID().toString()).post(bytes.toRequestBody(mime.toMediaType())).build())
    override suspend fun sendFile(path: String, file: File, mime: String) = call(slow, request(path).header("Idempotency-Key", UUID.randomUUID().toString()).post(file.asRequestBody(mime.toMediaType())).build())
    override suspend fun piece(path: String, file: File, offset: Long, length: Long, onBytes: (Long) -> Unit, left: () -> Unit): JSONObject {
        val body = object : okhttp3.RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: okio.BufferedSink) = java.io.RandomAccessFile(file, "r").use { source ->
                source.seek(offset)
                val buffer = ByteArray(64 * 1024)
                var gone = 0L
                while (gone < length) { val n = source.read(buffer, 0, minOf(buffer.size.toLong(), length - gone).toInt()); if (n < 0) throw IOException("The file became shorter"); sink.write(buffer, 0, n); gone += n; onBytes(gone) }
                sink.flush()
                left()
            }
        }
        val call = uploads.newCall(request(path).post(body).build())
        return kotlinx.coroutines.suspendCancellableCoroutine { waiter ->
            waiter.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) { waiter.resumeWith(Result.failure(if (file.isFile && file.length() >= offset + length) WireError(0, tr("Нет связи", "No connection", "Байланыс жоқ")) else WireError(400, tr("Файл не читается", "The file cannot be read", "Файл оқылмайды")))) }
                override fun onResponse(call: okhttp3.Call, response: Response) { waiter.resumeWith(runCatching { response.use(::answer) }.recoverCatching { throw it as? WireError ?: WireError(0, tr("Нет связи", "No connection", "Байланыс жоқ")) }) }
            })
        }
    }
    override suspend fun form(path: String, fields: Map<String, String>, files: List<Picked>, onProgress: (Float) -> Unit): JSONObject {
        val total = files.sumOf { it.size }.coerceAtLeast(1)
        var sent = 0L
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            for ((name, value) in fields) addFormDataPart(name, value)
            for (file in files) addFormDataPart("file", file.name, object : okhttp3.RequestBody() {
                override fun contentType() = file.mime.toMediaType()
                override fun contentLength() = file.size
                override fun writeTo(sink: okio.BufferedSink) = file.file.inputStream().use { input ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) { val n = input.read(buffer); if (n < 0) break; sink.write(buffer, 0, n); sent += n; onProgress(minOf(1f, sent.toFloat() / total)) }
                }
            })
        }.build()
        return call(slow, request(path).post(body).build())
    }
    override val siteClient get() = pictures
    override fun headers(): Map<String, String> = token()?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
    override val client get() = http

    override fun picture(address: String): String = when {
        address.startsWith("/api/mobile/v1") -> "https://$HOST$address"
        address.startsWith("/") -> DesktopQrProtocol.ORIGIN + address
        else -> address
    }

    private fun httpText(code: Int) = when (code) {
        401 -> tr("Войдите в аккаунт", "Sign in to your account", "Аккаунтқа кіріңіз")
        404 -> tr("Не найдено", "Not found", "Табылмады")
        413 -> tr("Файл слишком большой", "The file is too large", "Файл тым үлкен")
        429 -> tr("Слишком часто. Подождите немного", "Too many requests. Wait a little", "Тым жиі. Сәл күтіңіз")
        else -> tr("Сервер не ответил. Попробуйте ещё раз", "The server did not answer. Try again", "Сервер жауап бермеді. Қайталап көріңіз")
    }

    companion object {
        const val HOST = "backend.vvvion.space"
        const val SITE_HOST = "vvvion.space"
        const val BASE = "https://$HOST/api/mobile/v1"
    }
}

/** Puts server-sent events together from lines. */
internal class EventReader {
    private var name = ""
    private var id = ""
    private val data = StringBuilder()

    fun line(raw: String): ServerEvent? {
        if (raw.isEmpty()) {
            val ready = if (name.isEmpty() && data.isEmpty()) null else ServerEvent(name, data.toString(), id)
            name = ""
            data.setLength(0)
            return ready
        }
        if (raw.startsWith(":")) return null
        val at = raw.indexOf(':')
        val field = if (at < 0) raw else raw.substring(0, at)
        val value = if (at < 0) "" else raw.substring(at + 1).removePrefix(" ")
        when (field) {
            "event" -> name = value
            "id" -> id = value
            "data" -> { if (data.isNotEmpty()) data.append('\n'); data.append(value) }
        }
        return null
    }
}
