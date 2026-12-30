package space.vvvion.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/** Documents, pages and whole sites inside the app. Everything is copied into a private folder first and nothing is loaded from the network. */
internal object Viewer {
    private const val ROOT = "viewer"
    fun can(name: String) = docKind(name).let { it != null && it != DocKind.TEXT && it != DocKind.IMAGE }

    private fun room(context: Context): File {
        val all = File(context.cacheDir, ROOT)
        // One thing is looked at a time; what was opened earlier is of no use.
        all.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 10 * 60_000 }?.forEach { it.deleteRecursively() }
        return File(all, System.nanoTime().toString()).apply { mkdirs() }
    }
    private fun start(context: Context, folder: File, title: String, entry: String?, net: Boolean = false) = context.startActivity(Intent(context, ViewerActivity::class.java).putExtra("folder", folder.name).putExtra("title", title).putExtra("entry", entry).putExtra("net", net),
        android.app.ActivityOptions.makeCustomAnimation(context, R.anim.vv_rise, R.anim.vv_stay).toBundle())

    /** One file, with its neighbours when it is a page: styles, scripts and pictures sent together with it. */
    suspend fun open(context: Context, name: String, files: List<Pair<String, File>>, entry: String? = name, net: Boolean = false, share: ToShare? = null) {
        val folder = withContext(Dispatchers.IO) { room(context).also { folder -> for ((path, file) in files) file.copyTo(File(folder, innerPath(path) ?: file.name).apply { parentFile?.mkdirs() }, true) } }
        given = folder.name to share
        start(context, folder, name, entry?.let(::innerPath), net)
    }
    /** Text a model has just written, as if it were files. [net]: a page may take pictures, fonts and well-known libraries from the internet. */
    suspend fun openText(context: Context, title: String, files: List<Pair<String, String>>, entry: String, /** Gives the page out by a link. */ share: ToShare? = null) {
        val folder = withContext(Dispatchers.IO) { room(context).also { folder -> for ((path, text) in files) File(folder, innerPath(path) ?: continue).apply { parentFile?.mkdirs() }.writeText(text) } }
        given = folder.name to share
        start(context, folder, title.ifEmpty { entry }, entry, true)
    }
    /** What was opened last and how it is given out. It lives in memory only: after a restart the file itself is shared. */
    var given: Pair<String, ToShare?>? = null; private set
    fun folder(context: Context, name: String) = File(File(context.cacheDir, ROOT), name.filter(Char::isDigit))
}

class ViewerActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun finish() { super.finish(); overridePendingTransition(R.anim.vv_stay, R.anim.vv_sink) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val folder = Viewer.folder(this, intent.getStringExtra("folder").orEmpty())
        if (!folder.isDirectory) { finish(); return }
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        val palette = ChatPalette.parse(prefs.getString("chatTokens", null), MainActivity.inst?.themeLight ?: false)
        val light = palette.bg.red + palette.bg.green + palette.bg.blue > 1.5f
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
        val back = BackStack()
        onBackPressedDispatcher.addCallback(this) { if (back.pop?.invoke() != true) finish() }
        setContentView(ComposeView(this).apply { setContent {
            ChatTheme(palette, remember { coil.ImageLoader.Builder(this@ViewerActivity).components { add(coil.decode.SvgDecoder.Factory()) }.build() }, OfflineWire) {
                // Links of a document lead out of the app; nothing else is asked of the app from here.
                val host = remember { ChatHost({ openAddress(this@ViewerActivity, it) }, { }, { }, { it(false) }, { it(false) }, { _, _ -> }, { }, { }) }
                val voice = remember { VoicePlayback(lifecycleScope) }
                CompositionLocalProvider(LocalHost provides host, LocalVoice provides voice) { Box(Modifier.fillMaxSize().background(LocalPalette.current.bg).safeDrawingPadding()) { Look(folder, intent.getStringExtra("title").orEmpty(), intent.getStringExtra("entry"), light, back, intent.getBooleanExtra("net", false), ::finish) } }
            }
        } })
    }
}
internal class BackStack { var pop: (() -> Boolean)? = null }
internal object OfflineWire : ChatWire {
    override fun signedIn() = false
    override suspend fun get(path: String) = throw WireError(0, "")
    override suspend fun post(path: String, body: org.json.JSONObject, key: String) = throw WireError(0, "")
    override fun events(path: String, body: org.json.JSONObject?, key: String, after: String) = kotlinx.coroutines.flow.emptyFlow<ServerEvent>()
    override suspend fun download(path: String, into: File, onProgress: (Float) -> Unit) = throw WireError(0, "")
    override suspend fun transcribe(file: File, mime: String) = ""
    override fun picture(address: String) = address
}

/** What is open now: one file of the folder, or the list of its files. */
@Composable
private fun Look(top: File, title: String, entry: String?, light: Boolean, back: BackStack, net: Boolean, onClose: () -> Unit) {
    val p = LocalPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var folder by remember { mutableStateOf(top) }
    var paths by remember { mutableStateOf<List<String>?>(null) }
    var open by remember { mutableStateOf(entry) }
    var problem by remember { mutableStateOf<String?>(null) }
    var code by remember(open) { mutableStateOf(false) }
    var list by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var giving by remember { mutableStateOf<ToShare?>(null) }
    giving?.let { ShareSheet(it) { giving = null } }
    LaunchedEffect(folder) {
        val here = folder
        val found = withContext(Dispatchers.IO) { here.walkTopDown().filter { it.isFile }.map { it.relativeTo(here).path }.sorted().toList() }
        // An archive could have been unpacked meanwhile: its own list is on the way.
        if (here != folder) return@LaunchedEffect
        paths = found
        if (open == null) { open = firstPage(found) ?: found.singleOrNull(); if (open == null) list = true }
    }
    val kind = open?.let(::docKind)
    // An archive becomes a folder of its own: a site inside opens at once.
    LaunchedEffect(open, kind) {
        val name = open
        if (kind != DocKind.ARCHIVE || name == null) return@LaunchedEffect
        try {
            val inner = withContext(Dispatchers.IO) { File(top.parentFile, System.nanoTime().toString()).apply { mkdirs() }.also { unpack(File(folder, name).inputStream(), it) } }
            paths = null; open = null; folder = inner
        } catch (_: DocLimit) { problem = tr("Архив больше 80 МБ или в нём больше 400 файлов", "The archive exceeds 80 MB or 400 files", "Архив 80 МБ-тан үлкен не 400-ден көп файл бар") }
        catch (_: IOException) { problem = tr("Архив повреждён или закрыт паролем", "The archive is damaged or has a password", "Архив бүлінген не құпиясөзі бар") }
        catch (_: IllegalArgumentException) { problem = tr("Архив не читается", "The archive cannot be read", "Архив оқылмайды") }
    }
    val many = (paths?.size ?: 0) > 1
    back.pop = { when { list && open != null -> { list = false; true }; kind == DocKind.SITE && !code && web?.canGoBack() == true -> { web?.goBack(); true }; !list && many && (entry == null || docKind(entry) == DocKind.ARCHIVE) && firstPage(paths.orEmpty()) != open -> { list = true; true }; else -> false } }
    val shown = open?.let { File(folder, it) }?.takeIf { it.isFile }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            IsleButton(Icons.Close, tr("Закрыть", "Close", "Жабу"), onClose)
            Column(Modifier.weight(1f).height(48.dp).isle(p, RoundedCornerShape(24.dp)).padding(horizontal = 16.dp), Arrangement.Center) {
                Text(if (list || shown == null) title else keptName(title, shown.name), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if (!list && shown != null && shown.name != title && keptName(title, shown.name) == shown.name) Text(title, color = p.muted, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!list && kind == DocKind.SITE) IsleButton(Icons.Code, if (code) tr("Показать страницу", "Show the page", "Бетті көрсету") else tr("Показать код", "Show the code", "Кодты көрсету"), { code = !code }, on = code)
            if (many) IsleButton(Icons.Menu, tr("Файлы", "Files", "Файлдар"), { list = !list }, on = list)
            if (!list && shown != null) IsleButton(Icons.Save, tr("Сохранить в «Загрузки»", "Save to Downloads", "«Жүктеулерге» сақтау"), { scope.launch { ChatFiles.keepFile(context, shown, keptName(title, shown.name)) } })
            if (!list && shown != null) IsleButton(Icons.Share, tr("Поделиться или открыть в другом приложении", "Share or open in another app", "Бөлісу не басқа қолданбада ашу"), {
                val link = Viewer.given?.takeIf { it.first == top.name && shown.name == entry }?.second
                if (link != null) giving = link else scope.launch { ChatFiles.hand(context, shown, ChatFile("", shown.name, webMime(shown.name), shown.length()), true) }
            })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                problem != null -> Hint(tr("Не открылось", "It did not open", "Ашылмады"), problem, Modifier.align(Alignment.Center))
                list -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp)) { items(paths.orEmpty()) { path ->
                    val can = docKind(path) != null
                    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(16.dp)).background(if (path == open) p.tint else Color.Transparent).clickable(role = Role.Button) { if (can) { open = path; list = false } else scope.launch { ChatFiles.hand(context, File(folder, path), ChatFile("", path.substringAfterLast('/'), webMime(path), 0), false) } }.padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Glyph(if (docKind(path) == DocKind.SITE) Icons.Globe else if (docKind(path) == DocKind.IMAGE) Icons.Image else if (docKind(path) == DocKind.TEXT) Icons.Code else Icons.File, 20.dp, p.accentText)
                        Column(Modifier.weight(1f)) { Text(path.substringAfterLast('/'), fontSize = 15.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis); if ('/' in path) Text(path.substringBeforeLast('/'), color = p.muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis) }
                    }
                } }
                shown == null || kind == DocKind.ARCHIVE -> Box(Modifier.align(Alignment.Center)) { Spinner(40.dp) }
                kind == DocKind.PDF -> key(shown) { PdfPages(shown) { problem = tr("PDF повреждён или закрыт паролем", "The PDF is damaged or has a password", "PDF бүлінген не құпиясөзі бар") } }
                kind == DocKind.SITE && !code -> key(folder) { SiteView(folder, open.orEmpty(), true, net, { web = it }) { open = it } }
                kind == DocKind.OFFICE || kind == DocKind.TABLE -> {
                    val page by produceState<Pair<File, Boolean>?>(null, shown) { value = withContext(Dispatchers.IO) { paper(top, shown, kind, p) } }
                    val ready = page
                    if (ready == null) Box(Modifier.align(Alignment.Center)) { Spinner(40.dp) }
                    else if (!ready.second) Hint(tr("Не открылось", "It did not open", "Ашылмады"), tr("Файл повреждён или закрыт паролем. Его можно открыть в другом приложении.", "The file is damaged or has a password. You can open it in another app.", "Файл бүлінген не құпиясөзі бар. Оны басқа қолданбада ашуға болады."), Modifier.align(Alignment.Center))
                    else key(ready.first) { SiteView(ready.first, "vv-page.html", false, false, { }) { } }
                }
                kind == DocKind.IMAGE -> LocalPictures.current?.let { AsyncImage(shown, shown.name, it, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit) }
                else -> {
                    // Of a very long file only what is on the screen is laid out.
                    val text by produceState<String?>(null, shown) { value = withContext(Dispatchers.IO) { try { readWords(shown) } catch (_: IOException) { null } ?: "" } }
                    val words = text
                    if (words == null) Box(Modifier.align(Alignment.Center)) { Spinner(40.dp) }
                    else if (words.isBlank()) Hint(tr("Файл пуст", "The file is empty", "Файл бос"), null, Modifier.align(Alignment.Center))
                    else if (kind == DocKind.MARKDOWN) LongMarkdown(words, PaddingValues(18.dp, 14.dp, 18.dp, 40.dp))
                    else LongText(words, shown.extension.lowercase() !in setOf("txt", "log", "srt", "vtt", ""), PaddingValues(16.dp, 12.dp, 16.dp, 40.dp))
                }
            }
        }
    }
}

/** "document.md" of an answer is saved under the name of the document itself. */
internal fun keptName(title: String, name: String): String {
    val ext = name.substringAfterLast('.', "")
    val own = title.trim().removeSuffix(".$ext").ifEmpty { name.substringBeforeLast('.') }
    return if (name in setOf("document.md", "index.html", "image.svg", "table.csv", "table.tsv") && ext.isNotEmpty()) "${own.take(70)}.$ext" else name
}

/** An office file or a table as a page of its own. False: nothing could be read. */
private fun paper(top: File, source: File, kind: DocKind, p: ChatPalette): Pair<File, Boolean> {
    val folder = File(top.parentFile, System.nanoTime().toString()).apply { mkdirs() }
    val body = try {
        if (kind == DocKind.TABLE) tableHtml(tableRows(source.inputStream().use { String(it.readBytes().let { all -> if (all.size > 4_000_000) all.copyOf(4_000_000) else all }, Charsets.UTF_8) }.removePrefix("\uFEFF"), source.extension.lowercase() == "tsv"))
        else { unpack(source.inputStream(), folder, 4000); officeHtml(folder) }
    } catch (_: IOException) { null } catch (_: org.xml.sax.SAXException) { null } catch (_: RuntimeException) { null }
    fun css(color: Color) = "rgb(${(color.red * 255).toInt()} ${(color.green * 255).toInt()} ${(color.blue * 255).toInt()})"
    File(folder, "vv-page.html").writeText("""<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><style>
body{margin:0;padding:18px 18px 60px;background:${css(p.bg)};color:${css(p.fg)};font:16px/1.6 system-ui,sans-serif;overflow-wrap:anywhere}body>:first-child{margin-top:0!important}h1,h2,h3,h4{line-height:1.25;margin:1.2em 0 .5em}h1{font-size:1.6em}h2{font-size:1.3em}h3,h4{font-size:1.1em}p{margin:.5em 0}li{margin:.25em 0 .25em 1.2em}img{max-width:100%;height:auto;border-radius:10px}
.wide{overflow-x:auto;margin:1em 0}table{border-collapse:collapse;font-size:14px}td,th{border:1px solid ${css(p.line)};padding:6px 10px;vertical-align:top;text-align:left}th{background:${css(p.elev)}}td p,td li{margin:0}hr{border:0;border-top:1px dashed ${css(p.line)};margin:2em 0}section{padding:16px;margin:0 0 14px;border:1px solid ${css(p.line)};border-radius:18px;background:${css(p.elev)}}section small{opacity:.55}</style>${body.orEmpty()}""")
    return folder to !body.isNullOrBlank()
}

private const val ORIGIN = "https://vvvion-preview.invalid"
/** The page may use only the files beside it. Whatever it asks of the network, it gets nothing. */
private const val POLICY = "default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:; connect-src 'self' data: blob:; worker-src blob:; frame-src 'self'; object-src 'none'; form-action 'none'; base-uri 'self'; webrtc 'block'"

/** A page of a model may show pictures from anywhere and use the usual public libraries. It cannot send anything out or touch the site of the app. */
private const val LIBRARIES = "https://cdn.tailwindcss.com https://cdn.jsdelivr.net https://cdnjs.cloudflare.com https://unpkg.com https://esm.sh https://code.jquery.com"
private const val OPEN_POLICY = "default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob: $LIBRARIES; style-src 'self' 'unsafe-inline' https:; font-src 'self' data: https:; img-src 'self' data: blob: https:; media-src 'self' data: blob: https:; connect-src 'self' data: blob: https://esm.sh; worker-src blob:; frame-src 'self'; object-src 'none'; form-action 'none'; base-uri 'self'; webrtc 'block'"
private fun outside(url: Uri, request: WebResourceRequest) = request.method == "GET" && !request.isForMainFrame && url.scheme == "https" && url.host.orEmpty().let { it.isNotEmpty() && it != "vvvion-preview.invalid" && it != "vvvion.space" && !it.endsWith(".vvvion.space") }

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SiteView(root: File, entry: String, scripts: Boolean, net: Boolean, onWeb: (WebView?) -> Unit, onPage: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val web = remember { WebView(context).apply {
        // Without a size of its own the page believes that its window is of zero height, and everything of "100vh" is invisible: slides, first screens, whole decks.
        layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        settings.run {
            javaScriptEnabled = scripts
            allowFileAccess = false
            allowContentAccess = false
            // A page that remembers the slide stops with an error where there is no storage.
            domStorageEnabled = scripts
            @Suppress("DEPRECATION") run { databaseEnabled = false; saveFormData = false }
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = true
        }
        webViewClient = object : WebViewClient() {
            private fun none(status: Int, reason: String) = WebResourceResponse("text/plain", "utf-8", status, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)))
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (net && outside(url, request)) return null
                if (url.scheme != "https" || url.host != "vvvion-preview.invalid" || request.method != "GET") return none(403, "Blocked")
                val path = innerPath(url.path.orEmpty().removePrefix("/")).orEmpty()
                val home = root.canonicalPath + File.separator
                val file = listOf(path, if (path.isEmpty()) "index.html" else "$path/index.html", "$path.html").map { File(root, it) }.firstOrNull { it.isFile && it.canonicalPath.startsWith(home) } ?: return none(404, "Not Found")
                val mime = webMime(file.name)
                return try { WebResourceResponse(mime, if (mime.startsWith("text/") || mime == "application/json") "utf-8" else null, 200, "OK", mapOf("Content-Security-Policy" to if (net) OPEN_POLICY else POLICY, "X-Content-Type-Options" to "nosniff", "Cache-Control" to "no-store"), file.inputStream()) } catch (_: IOException) { none(404, "Not Found") }
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.host == "vvvion-preview.invalid") return false
                // A link of the page leads out of the app only after a real tap.
                if (request.isForMainFrame && request.hasGesture() && (url.scheme == "https" || url.scheme == "http" || url.scheme == "mailto" || url.scheme == "tel")) openAddress(context, url.toString())
                return true
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { if (url.startsWith("$ORIGIN/")) innerPath(Uri.parse(url).path.orEmpty().removePrefix("/"))?.let(onPage) }
        }
        loadUrl("$ORIGIN/" + entry.split('/').joinToString("/") { Uri.encode(it) })
    } }
    DisposableEffect(web) { onWeb(web); onDispose { onWeb(null); web.destroy() } }
    // Another page chosen from the list of files.
    LaunchedEffect(entry) { val now = innerPath(Uri.parse(web.url.orEmpty()).path.orEmpty().removePrefix("/")); if (web.url != null && now != null && now != entry && File(root, entry).isFile && docKind(entry) == DocKind.SITE) web.loadUrl("$ORIGIN/" + entry.split('/').joinToString("/") { Uri.encode(it) }) }
    AndroidView({ web }, Modifier.fillMaxSize())
}

private class Pdf(file: File) : AutoCloseable {
    private val source = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val book = try { PdfRenderer(source) } catch (error: Throwable) { source.close(); throw error }
    private val turn = Mutex()
    private var closed = false
    val count = book.pageCount
    /** Pages are drawn one at a time: the system allows no more. */
    suspend fun page(index: Int, width: Int): Bitmap? = turn.withLock { withContext(Dispatchers.IO) {
        if (closed) null else book.openPage(index).use { page ->
            val height = (width.toLong() * page.height / maxOf(1, page.width)).toInt().coerceIn(1, 6000)
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        }
    } }
    override fun close() { closed = true; kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { turn.withLock { try { book.close() } catch (_: Exception) { }; try { source.close() } catch (_: IOException) { } } } }
}

@Composable
private fun PdfPages(file: File, onFail: () -> Unit) {
    val p = LocalPalette.current
    val book = remember { try { Pdf(file) } catch (_: IOException) { null } catch (_: SecurityException) { null } }
    DisposableEffect(book) { if (book == null) onFail(); onDispose { book?.close() } }
    if (book == null) return
    var scale by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableFloatStateOf(0f) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = constraints.maxWidth
        val zoom = rememberTransformableState { by, pan, _ -> scale = (scale * by).coerceIn(1f, 4f); val limit = width * (scale - 1) / 2; shift = (shift + pan.x).coerceIn(-limit, limit); list.dispatchRawDelta(-pan.y / scale) }
        LazyColumn(Modifier.fillMaxSize().transformable(zoom, canPan = { scale > 1f }).graphicsLayer { scaleX = scale; scaleY = scale; translationX = shift }, list, contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(book.count) { index ->
                val picture by produceState<Bitmap?>(null, index) { value = try { book.page(index, (width * 2).coerceIn(600, 2000)) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } }
                val ready = picture
                if (ready != null) Image(remember(ready) { ready.asImageBitmap() }, tr("Страница", "Page", "Бет") + " ${index + 1}", Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, p.hair, RoundedCornerShape(10.dp)), contentScale = ContentScale.FillWidth)
                else Box(Modifier.fillMaxWidth().aspectRatio(.707f).clip(RoundedCornerShape(10.dp)).background(p.elev), Alignment.Center) { Spinner(28.dp) }
            }
        }
        val now by remember { derivedStateOf { list.firstVisibleItemIndex + 1 } }
        if (book.count > 1) Text("$now / ${book.count}", Modifier.align(Alignment.BottomCenter).padding(14.dp).isle(p, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 6.dp), fontSize = 13.sp, lineHeight = 17.sp)
    }
}
