package space.vvvion.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

/** A finished thing: a page, a drawing, a document, code or a file. [forge]: the project it was built in. */
internal data class Work(
    val key: String, val title: String, val kind: String, val lang: String, val chatId: String, val chat: String, val at: Long, val versions: Int,
    val saved: Boolean, val auto: Boolean, val link: String?, val forge: String?, val fileName: String, val url: String?, val size: Long, /** The first words of a document or of code. */ val text: String,
)
/** A project of Forge. While the server builds it, [step] of [steps] is known. */
internal data class Build(val id: String, val name: String, val at: Long, val live: Boolean, val failed: Boolean, val step: Int, val steps: Int, val face: Work?)
internal class WorkBody(val work: Work, val version: Int, val history: List<Long>, val code: String)

internal fun readWork(row: JSONObject) = Work(row.optString("key"), row.optString("title"), row.optString("kind"), row.optString("lang"), row.optString("chatId"), row.optString("chat"), row.optLong("at"), row.optInt("versions", 1),
    row.optBoolean("saved"), row.optBoolean("auto"), row.text("link"), row.text("forge"), row.optString("fileName").ifEmpty { "file" }, row.text("url"), row.optLong("size"), row.optString("text"))
internal fun readBuild(row: JSONObject) = Build(row.optString("id"), row.optString("name"), row.optLong("at"), row.optBoolean("live"), row.optBoolean("failed"), row.optInt("step"), row.optInt("steps"), row.optJSONObject("item")?.let(::readWork))

/** What is shown of the things: a kind, the words of the search, only the saved ones. */
internal fun chosenWorks(all: List<Work>, kind: String, words: String, saved: Boolean): List<Work> {
    val parts = words.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return all.filter { (kind == "all" || it.kind == kind) && (!saved || it.saved) && (it.title + " " + it.chat + " " + it.fileName).lowercase().let { text -> parts.all { part -> part in text } } }
}
/** Only the kinds this person has, in the order of the site. */
internal fun kindsOf(all: List<Work>): List<String> = listOf("html", "file", "document", "svg", "code").filter { kind -> all.any { it.kind == kind } }
/** Progress replaces what is known of the projects; their faces stay. */
internal fun withProgress(now: List<Build>, fresh: List<Build>): List<Build> { val known = now.associateBy { it.id }; return fresh.map { it.copy(face = known[it.id]?.face) } + now.drop(30).filter { old -> fresh.none { it.id == old.id } } }

/** Projects of Forge and everything the models have finished in the chats: the same page as on the site. */
internal class ProjectsStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    var builds by mutableStateOf<List<Build>?>(null); private set
    var works by mutableStateOf<List<Work>?>(null); private set
    var more by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    /** The server is older than this app: the page of the site shows the projects. */
    var missing by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var query by mutableStateOf("")
    var kind by mutableStateOf("all")
    var saved by mutableStateOf(false)
    val shots = PageShots(context)
    /** The key of one thing the search has led to; it opens as soon as the list is here. */
    var wanted by mutableStateOf<String?>(null)

    suspend fun load() {
        try {
            val answer = wire.get("/projects")
            builds = answer.optJSONArray("projects").each(::readBuild)
            works = answer.optJSONArray("items").each(::readWork)
            more = answer.optBoolean("more")
            problem = null; missing = false
        } catch (error: WireError) { if (error.status == 404) missing = true else problem = error.message }
    }
    fun next() { val have = builds ?: return; if (busy || !more) return; busy = true; scope.launch {
        try { val answer = wire.get("/projects?part=forge&offset=${have.size}"); builds = (have + answer.optJSONArray("projects").each(::readBuild)).distinctBy { it.id }; more = answer.optBoolean("more") }
        catch (error: WireError) { context.toast(error.message.orEmpty()) } finally { busy = false }
    } }
    /** Runs while the screen is seen: what the server builds tells how far it has gone, and what is ready appears by itself. */
    suspend fun watch() {
        load()
        while (true) {
            delay(3_000)
            val now = builds ?: continue
            if (now.none { it.live }) { delay(5_000); if (builds?.none { it.live } != false) continue }
            try {
                val fresh = wire.get("/projects?part=forge").optJSONArray("projects").each(::readBuild)
                val ended = now.any { old -> old.live && fresh.none { it.id == old.id && it.live } }
                builds = withProgress(now, fresh)
                if (ended) { Buzz.done(context); load() }
            } catch (_: WireError) { delay(5_000) }
        }
    }
    suspend fun read(work: Work, version: Int? = null): WorkBody {
        val row = wire.get("/projects?item=${escape(work.key)}" + if (version == null) "" else "&version=$version")
        return WorkBody(readWork(row), row.optInt("version"), row.optJSONArray("history").let { all -> (0 until (all?.length() ?: 0)).map { all!!.optLong(it) } }, row.optString("code"))
    }
    /** One change at a time; the list is read again after it. */
    fun act(action: String, vararg more: Pair<String, Any?>, done: (JSONObject) -> Unit = {}) { if (busy) return; busy = true; scope.launch {
        try { val row = wire.post("/projects", body("action" to action, *more)); Buzz.tap(context); done(row) }
        catch (error: WireError) { Buzz.fail(context); context.toast(error.message.orEmpty()) } finally { busy = false }
        load()
    } }
}

/**
 * Small pictures of pages. One hidden page draws them one after another, without scripts and without the network; a picture is kept on the
 * phone until the page changes. The list never holds live pages: that is what makes such lists slow.
 */
internal class PageShots(private val context: Context) {
    private val turn = Mutex()
    private var web: WebView? = null
    private val folder get() = File(context.cacheDir, "page-shots").apply { mkdirs() }
    private fun fileOf(work: Work) = File(folder, "${work.key.hashCode().toUInt()}-${work.at}-${work.versions}.webp")
    fun ready(work: Work): File? = fileOf(work).takeIf { it.length() > 0 }
    suspend fun make(work: Work, code: suspend () -> String): File? = turn.withLock {
        ready(work)?.let { return@withLock it }
        val none = File(folder, fileOf(work).name + ".none")
        if (none.exists()) return@withLock null
        val html = code()
        if (html.isBlank() || html.length > 600_000) return@withLock null
        val picture = withTimeoutOrNull(6_000) { draw(page(work.kind, html)) }
        withContext(Dispatchers.IO) {
            try {
                if (picture == null || plain(picture)) { none.createNewFile(); null }
                else { val file = fileOf(work); val part = File(folder, file.name + ".part"); part.outputStream().use { @Suppress("DEPRECATION") picture.compress(Bitmap.CompressFormat.WEBP, 82, it) }; part.renameTo(file); tidy(); file }
            } catch (_: IOException) { null }
        }
    }
    private fun tidy() { val all = folder.listFiles().orEmpty(); if (all.size > 240) all.sortedBy { it.lastModified() }.take(all.size - 200).forEach { it.delete() } }
    /** A page of one colour says nothing: the card shows its kind instead. */
    private fun plain(picture: Bitmap): Boolean { val first = picture.getPixel(3, 3); for (x in 0 until picture.width step 7) for (y in 0 until picture.height step 7) if (picture.getPixel(x, y) != first) return false; return true }
    private fun page(kind: String, code: String) = if (kind == "svg") "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><style>html,body{margin:0;height:100%;background:#fff}body{display:grid;place-items:center;padding:16px;box-sizing:border-box}svg{max-width:100%;max-height:100%}</style>$code"
        else if (Regex("<html[\\s>]|<!doctype", RegexOption.IGNORE_CASE).containsMatchIn(code)) code else "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width, initial-scale=1'>$code"

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun draw(html: String): Bitmap? = withContext(Dispatchers.Main) {
        val density = context.resources.displayMetrics.density
        val wide = (400 * density).toInt(); val tall = (300 * density).toInt()
        val view = try { web ?: WebView(context).also { web = it } } catch (_: RuntimeException) { return@withContext null }
        view.settings.run { javaScriptEnabled = false; allowFileAccess = false; allowContentAccess = false; blockNetworkLoads = true; useWideViewPort = true; loadWithOverviewMode = true }
        view.isVerticalScrollBarEnabled = false; view.isHorizontalScrollBarEnabled = false
        view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        view.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(tall, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, wide, tall)
        suspendCancellableCoroutine { done ->
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = if (request.url.scheme == "data") null else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String?) { if (done.isActive) done.resume(Unit) }
            }
            view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }
        delay(180)
        val small = Bitmap.createBitmap(480, 360, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.scale(480f / wide, 360f / tall)
        try { view.draw(canvas) } catch (_: RuntimeException) { return@withContext null }
        view.webViewClient = WebViewClient()
        small
    }
    fun rest() { web?.destroy(); web = null }
}
