package space.vvvion.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import org.json.JSONObject

/** One piece of a story: a paragraph "p", a heading "h", a quote "q", a point "li" or a picture "img" with its words. */
internal data class StoryPart(val kind: String, val text: String, val src: String = "")
internal data class FullStory(val title: String, val author: String, val image: String, val site: String, val url: String, val parts: List<StoryPart>) {
    /** At a calm pace a person reads about 1100 signs a minute. */
    val minutes get() = maxOf(1, Math.round(parts.sumOf { if (it.kind == "img") 0 else it.text.length } / 1_100f))
}
internal fun readStory(row: JSONObject?): FullStory? = row?.let {
    val parts = it.optJSONArray("blocks").each { one -> val kind = one.optString("kind"); val src = one.optString("src"); if (kind !in setOf("p", "h", "q", "li", "img") || kind == "img" && !src.startsWith("https://") || kind != "img" && one.optString("text").isBlank()) null else StoryPart(kind, one.optString("text"), src) }
    if (parts.isEmpty()) null else FullStory(it.optString("title"), it.optString("author"), it.optString("image").takeIf { url -> url.startsWith("https://") }.orEmpty(), it.optString("site"), it.optString("url"), parts)
}

/** A story of a paper from the first word to the last, inside the app. When the paper gives no text, its own page opens here too. */
@Composable
internal fun ArticleScreen(store: NewsStore, row: NewsRow, onClose: () -> Unit) {
    val p = LocalPalette.current
    val wire = LocalWire.current
    val host = LocalHost.current
    val context = LocalContext.current
    val pictures = LocalPictures.current
    val prefs = remember { context.getSharedPreferences("news", Context.MODE_PRIVATE) }
    var size by remember { mutableFloatStateOf(prefs.getFloat("size", 18f)) }
    var story by remember { mutableStateOf<FullStory?>(null) }
    var address by remember { mutableStateOf(row.url) }
    var ready by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(false) }
    var shot by remember { mutableStateOf<String?>(null) }
    val paper = remember { arrayOfNulls<WebView>(1) }
    LaunchedEffect(row.url) {
        try { val answer = wire.get("/article?url=" + escape(row.url)); story = readStory(answer.optJSONObject("article")); answer.text("url")?.takeIf { it.startsWith("https://") }?.let { address = it } } catch (_: WireError) { }
        ready = true
        // No text to read here: the page of the paper opens in the same window.
        if (story == null) page = true
    }
    fun grow(step: Float) { size = (size + step).coerceIn(15f, 27f); prefs.edit().putFloat("size", size).apply() }
    val on = store.kept.any { it.id == row.id }
    WindowPage(row.source.ifEmpty { tr("Новость", "Story", "Жаңалық") }, { if (page && paper[0]?.canGoBack() == true) paper[0]?.goBack() else if (page && story != null) page = false else onClose() }, true, {
        RoundButton(Icons.Share, tr("Поделиться", "Share", "Бөлісу"), { ChatFiles.shareText(context, row.title + "\n" + address) })
        RoundButton(Icons.Bookmark, if (on) tr("Убрать из сохранённого", "Remove from saved", "Сақталғаннан алып тастау") else tr("Сохранить", "Save", "Сақтау"), { store.save(row); Buzz.done(context) }, on = on)
    }) {
        val now = story
        if (page) PaperPage(address, paper)
        else if (!ready) Column(Modifier.padding(20.dp), Arrangement.spacedBy(14.dp)) { Text(row.title, fontSize = 27.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold); for (part in listOf(1f, .94f, .98f, .7f, .96f, .85f, .55f)) Box(Modifier.fillMaxWidth(part).height(16.dp).clip(CircleShape).background(p.soft).shimmer()) }
        else if (now != null) SelectionContainer { LazyColumn(Modifier.fillMaxSize().softTop(), contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 36.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            item(key = "title") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(now.title.ifEmpty { row.title }, Modifier.semantics { heading() }, fontSize = (size + 10).sp, lineHeight = (size * 1.28f + 13).sp, fontWeight = FontWeight.Bold)
                Text(listOf(now.author, if (row.at > 0) listTime(row.at) else "", tr("${now.minutes} мин чтения", "${now.minutes} min read", "${now.minutes} мин оқу")).filter { it.isNotEmpty() }.joinToString(", "), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
            } }
            val top = now.image.ifEmpty { row.image }
            if (top.isNotEmpty() && pictures != null) item(key = "image") { AsyncImage(top, null, pictures, Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.soft).clickable(role = Role.Image) { shot = top }, contentScale = ContentScale.FillWidth) }
            itemsIndexed(now.parts, key = { at, _ -> at }) { _, one -> when (one.kind) {
                "h" -> Text(one.text, Modifier.padding(top = 8.dp).semantics { heading() }, fontSize = (size + 4).sp, lineHeight = (size * 1.3f + 6).sp, fontWeight = FontWeight.SemiBold)
                "q" -> Text(one.text, Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.soft).padding(16.dp), fontSize = size.sp, lineHeight = (size * 1.55f).sp)
                "li" -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Box(Modifier.padding(top = (size * .62f).dp).size(6.dp).clip(CircleShape).background(p.accent)); Text(one.text, fontSize = size.sp, lineHeight = (size * 1.55f).sp) }
                "img" -> if (pictures != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AsyncImage(one.src, one.text.ifEmpty { null }, pictures, Modifier.fillMaxWidth().heightIn(max = 520.dp).clip(RoundedCornerShape(20.dp)).background(p.soft).clickable(role = Role.Image) { shot = one.src }, contentScale = ContentScale.FillWidth)
                    if (one.text.isNotEmpty()) Text(one.text, color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
                }
                else -> Text(one.text, fontSize = size.sp, lineHeight = (size * 1.58f).sp)
            } }
            item(key = "foot") { Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MainButton("А−", Modifier.weight(1f), quiet = true) { grow(-1.5f) }; MainButton("А+", Modifier.weight(1f), quiet = true) { grow(1.5f) } }
                IconButton(Lucide.Robot, tr("Обсудить с ИИ", "Discuss with the AI", "ЖИ-мен талқылау"), Modifier.fillMaxWidth()) { onClose(); host.talk("", tr("Коротко перескажи и объясни, почему это важно: ", "Sum it up and say why it matters: ", "Қысқаша айтып, неге маңызды екенін түсіндір: ") + now.title + "\n" + address, emptyList()) }
                IconButton(Icons.Globe, tr("Источник: ", "Source: ", "Дереккөз: ") + now.site, Modifier.fillMaxWidth(), quiet = true) { page = true }
            } }
        } }
    }
    shot?.let { FullPicture(listOf(it), 0, null) { shot = null } }
}

/** The page of the paper itself, in a plain window without anything of this app: no account, no bridge, no files. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PaperPage(address: String, /** The page itself, for the way back through its own steps. */ hold: Array<WebView?>) {
    var part by remember { mutableIntStateOf(0) }
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        if (part in 0..99) Bar(part / 100f, p.accent)
        AndroidView({ context -> WebView(context).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            settings.run { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false; setGeolocationEnabled(false); setSupportMultipleWindows(false); useWideViewPort = true; loadWithOverviewMode = true; builtInZoomControls = true; displayZoomControls = false; mediaPlaybackRequiresUserGesture = true }
            webViewClient = object : WebViewClient() {
                // Only pages: a link to an app or to a call does nothing here.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https" && request.url.scheme != "http"
            }
            webChromeClient = object : android.webkit.WebChromeClient() { override fun onProgressChanged(view: WebView, newProgress: Int) { part = newProgress } }
            // Other windows of the browser are not opened from here: a file goes to the browser of the phone.
            setDownloadListener { url, _, _, _, _ -> try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: android.content.ActivityNotFoundException) { } }
            loadUrl(address); hold[0] = this
        } }, Modifier.weight(1f).fillMaxWidth(), onRelease = { it.stopLoading(); it.destroy(); hold[0] = null })
    }
}
