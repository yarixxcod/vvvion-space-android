package space.vvvion.shell

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.os.StrictMode
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private val signals = mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectNetwork().penaltyLog().build())
        enableEdgeToEdge()
        val preferences = getSharedPreferences("native_appearance", MODE_PRIVATE)
        val startOrigin = preferences.getString("origin", NativeApi.MAIN).let { if (it == NativeApi.MIRROR) it else NativeApi.MAIN }
        setContent {
            val signal = signals.intValue
            var theme by rememberSaveable { mutableStateOf(preferences.getString("theme", "dark") ?: "dark") }
            var origin by rememberSaveable { mutableStateOf(startOrigin) }
            val changeTheme: (String) -> Unit = {
                if (it in setOf("dark","light","amoled","system")) {
                    theme = it
                    preferences.edit().putString("theme", it).apply()
                }
            }
            val changeOrigin: (String) -> Unit = {
                if (it == NativeApi.MAIN || it == NativeApi.MIRROR) {
                    origin = it
                    preferences.edit().putString("origin", it).apply()
                }
            }
            NativeTheme(theme) {
                key(origin) { NativeRoot(origin, theme, signal, changeTheme, changeOrigin) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        signals.intValue++
    }
}

private val midnight = darkColorScheme(
    primary = Color(0xFFA5F3E2), onPrimary = Color(0xFF11392F),
    primaryContainer = Color(0xFF185B51), onPrimaryContainer = Color(0xFFBAFFF0),
    secondary = Color(0xFFD4C8FA), onSecondary = Color(0xFF28204E),
    tertiary = Color(0xFFF4CE86), onTertiary = Color(0xFF3B2A00),
    background = Color(0xFF0B1020), onBackground = Color(0xFFE9EDFD),
    surface = Color(0xFF121B33), onSurface = Color(0xFFE9EDFD),
    surfaceVariant = Color(0xFF212E49), onSurfaceVariant = Color(0xFFB8C6E2),
    outline = Color(0xFF8493B3), outlineVariant = Color(0xFF344362),
    error = Color(0xFFFFB4AB)
)
private val sunrise = lightColorScheme(
    primary = Color(0xFF006B5C), onPrimary = Color.White,
    primaryContainer = Color(0xFFB8F4E9), onPrimaryContainer = Color(0xFF073F35),
    secondary = Color(0xFF58437D), onSecondary = Color.White,
    tertiary = Color(0xFF755300), onTertiary = Color.White,
    background = Color(0xFFF2F6FC), onBackground = Color(0xFF151D30),
    surface = Color(0xFFF8FBFF), onSurface = Color(0xFF151D30),
    surfaceVariant = Color(0xFFDFE8F7), onSurfaceVariant = Color(0xFF36455D),
    outline = Color(0xFF566987), outlineVariant = Color(0xFFB7C7E0)
)
private val AppShape = RoundedCornerShape(24.dp)
private val tabs = listOf("chat" to "Чат", "feed" to "Лента", "services" to "Сервисы",
    "apps" to "Приложения", "more" to "Ещё")
private val webFallback = mapOf("chat" to "/", "feed" to "/c/feed", "services" to "/c/services",
    "apps" to "/c/apps", "shop" to "/c/shop", "bank" to "/c/bank", "disk" to "/disk",
    "books" to "/c/play", "play" to "/c/play")

@Composable
private fun NativeTheme(theme: String, content: @Composable () -> Unit) {
    val dark = theme != "light" && (theme != "system" || isSystemInDarkTheme())
    MaterialTheme(
        colorScheme = if (!dark) sunrise else if (theme == "amoled")
            midnight.copy(background = Color.Black, surface = Color(0xFF101218),
                surfaceVariant = Color(0xFF1A202A)) else midnight,
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = AppShape, extraLarge = RoundedCornerShape(28.dp)),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NativeRoot(origin: String, theme: String, resume: Int, onTheme: (String) -> Unit, onOrigin: (String) -> Unit) {
    val context = LocalContext.current
    val api = remember(origin) { NativeApi(context.applicationContext, origin) }
    val haptic = LocalHapticFeedback.current
    val reduceMotion = remember(resume) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    var screen by rememberSaveable { mutableStateOf("chat") }
    var web by rememberSaveable { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var reachable by remember { mutableStateOf<Boolean?>(null) }
    var ping by remember { mutableLongStateOf(-1L) }
    var cacheSize by remember { mutableLongStateOf(0L) }
    var serverConfig by remember { mutableStateOf<JSONObject?>(null) }
    var bootstrap by remember { mutableStateOf<JSONObject?>(null) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var accountScope by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val onLogin = { web = "/login" }
    val onWeb: (String) -> Unit = { path ->
        if (path == "/login" || path in webFallback.values) web = path
    }
    val navigate: (String) -> Unit = { next -> screen = if (next == "play") "books" else next }
    val selected = if (tabs.any { it.first == screen }) screen else "more"

    LaunchedEffect(resume, refresh, origin) {
        if (serverConfig == null) serverConfig = api.cached("/config")
        val start = android.os.SystemClock.elapsedRealtime()
        try {
            val settings = api.get("/config", publicCache = true)
            ping = android.os.SystemClock.elapsedRealtime() - start
            reachable = settings.optString("api") == "mobile/1" &&
                settings.optJSONObject("shell")?.optString("handshake") == "mobile/1"
            if (reachable == true) serverConfig = settings
        } catch (e: CancellationException) { throw e }
        catch (e: ApiFailure) {
            reachable = false
            if (e.redirectOrigin == NativeApi.MIRROR) { onOrigin(NativeApi.MIRROR); return@LaunchedEffect }
        } catch (_: Exception) { reachable = false }
        cacheSize = api.cacheBytes()
        if (reachable != true) return@LaunchedEffect
        val owner = try { api.get("/me").optJSONObject("user")?.optString("id")?.takeIf { it.isNotBlank() } }
        catch (e: CancellationException) { throw e }
        catch (e: ApiFailure) { if (e.status == 401 || e.status == 403) null else return@LaunchedEffect }
        catch (_: Exception) { return@LaunchedEffect }
        if (accountScope != owner) {
            bootstrap = null
            cursor = null
            accountScope = owner
        }
        if (owner == null || serverConfig?.optJSONObject("features")?.optBoolean("sync") != true) return@LaunchedEffect
        try {
            val suffix = cursor?.let { "?since=" + Uri.encode(it) } ?: ""
            val update = api.get("/sync$suffix")
            val merged = if (update.optBoolean("reset")) JSONObject() else JSONObject(bootstrap?.toString() ?: "{}")
            for (field in listOf("services", "bank", "disk", "widgets")) {
                if (update.has(field)) merged.put(field, update.get(field))
            }
            // Feed delta is not a full page; don't replace a complete feed with only changed rows.
            if (update.optBoolean("reset") && update.has("feed")) merged.put("feed", update.get("feed"))
            for (i in 0 until (update.optJSONArray("needsFetch")?.length() ?: 0))
                update.optJSONArray("needsFetch")?.optString(i)?.let { merged.remove(it) }
            bootstrap = merged
            cursor = update.optString("now").takeIf { it.isNotBlank() }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { /* leave current tab data in place */ }
    }

    BackHandler(enabled = web == null && screen != "chat") { screen = if (selected == "more" && screen != "more") "more" else "chat" }
    if (web != null) {
        WebGate(origin, web ?: "/login") { web = null; refresh++ }
        return
    }

    val title = when (screen) {
        "chat" -> "Чат"; "feed" -> "Лента"; "services" -> "Сервисы"; "apps" -> "Приложения"
        "shop" -> "Магазин"; "bank" -> "Банк"; "disk" -> "Диск"; "play", "books" -> "Читальня"
        "connection" -> "Связь и API"; else -> "Ещё"
    }
    val palette = MaterialTheme.colorScheme
    val pick: (String) -> Unit = { id ->
        if (screen != id) {
            if (!reduceMotion) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            screen = id
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(palette.background, palette.surface, palette.background)))) {
        val wide = maxWidth >= 720.dp
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Surface(color = palette.surface.copy(alpha = .93f), tonalElevation = 2.dp) {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selected == "more" && screen != "more")
                            TextButton(onClick = { screen = "more" }, modifier = Modifier.heightIn(min = 48.dp)) { Text("‹  Ещё") }
                        else OrbitLogo()
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text("VVVION  /  NATIVE", style = MaterialTheme.typography.labelSmall,
                                color = palette.primary, fontWeight = FontWeight.Bold)
                            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        }
                        if (reachable == false) TextButton(onClick = { screen = "connection" }) { Text("Офлайн") }
                        else if (screen != "more") TextButton(onClick = onLogin, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (accountScope == null) "Войти" else "Аккаунт")
                        }
                    }
                }
            },
            bottomBar = {
                if (!wide) NavigationBar(containerColor = palette.surface.copy(alpha = .95f)) {
                    tabs.forEach { (id, label) ->
                        NavigationBarItem(selected = selected == id, onClick = { pick(id) },
                            icon = { OrbitGlyph(id) }, label = { Text(label, maxLines = 1) })
                    }
                }
            }
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (wide) NavigationRail(containerColor = palette.surface.copy(alpha = .88f)) {
                    tabs.forEach { (id, label) ->
                        NavigationRailItem(selected = selected == id, onClick = { pick(id) },
                            icon = { OrbitGlyph(id) }, label = { Text(label) })
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = if (screen == "chat") 920.dp else 1100.dp).fillMaxSize()) {
                        val content: @Composable (String) -> Unit = { page ->
                            when (page) {
                                "chat" -> key(accountScope) { NativeChat(api, 0, onLogin, onWeb) }
                                "connection" -> ConnectionCard(origin, reachable, ping, cacheSize,
                                    retry = { refresh++ }, clear = { scope.launch { api.clearCache(); cacheSize = api.cacheBytes() } },
                                    onOrigin = onOrigin)
                                else -> key(accountScope) { NativeSections(page, api, refresh, navigate, onLogin, onWeb, onTheme, theme, bootstrap) }
                            }
                        }
                        Crossfade(targetState = screen, animationSpec = if (reduceMotion) snap() else spring(stiffness = 460f),
                            label = "native destinations", content = content)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrbitLogo() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(44.dp).background(Brush.linearGradient(listOf(colors.surfaceVariant, colors.primaryContainer)), CircleShape)
        .border(1.dp, colors.primary.copy(alpha = .38f), CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(28.dp)) {
            drawCircle(colors.primary.copy(alpha = .75f), size.minDimension * .37f, style = Stroke(width = 1.5.dp.toPx()))
            drawCircle(colors.secondary, size.minDimension * .125f)
            drawCircle(colors.tertiary, size.minDimension * .085f, Offset(size.width * .76f, size.height * .24f))
        }
    }
}

@Composable
private fun OrbitGlyph(id: String) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(23.dp)) {
        val u = size.width / 24f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x: Float, y: Float, x2: Float, y2: Float) = drawLine(color,p(x,y),p(x2,y2),1.85.dp.toPx(),
            cap = androidx.compose.ui.graphics.StrokeCap.Round)
        when (id) {
            "chat" -> {
                drawRoundRect(color, p(3f,4f), Size(18f*u,13f*u), androidx.compose.ui.geometry.CornerRadius(4f*u),
                    style = Stroke(1.7.dp.toPx()))
                line(7f,17f,5f,21f); line(5f,21f,12f,17f)
            }
            "feed" -> { line(8f,6f,20f,6f); line(8f,12f,20f,12f); line(8f,18f,20f,18f)
                for (y in listOf(6f,12f,18f)) drawCircle(color,1.15f*u,p(4f,y)) }
            "services" -> { drawCircle(color,7.8f*u,style=Stroke(1.7.dp.toPx()))
                line(12f,6f,12f,18f); line(6f,12f,18f,12f) }
            "apps" -> for (x in listOf(4f,13f)) for (y in listOf(4f,13f))
                drawRoundRect(color,p(x,y),Size(7f*u,7f*u),androidx.compose.ui.geometry.CornerRadius(1.5f*u),
                    style=Stroke(1.5.dp.toPx()))
            else -> for (x in listOf(5f,12f,19f)) drawCircle(color,1.55f*u,p(x,12f))
        }
    }
}

@Composable
private fun ConnectionCard(origin: String, ok: Boolean?, ms: Long, bytes: Long, retry: () -> Unit,
                           clear: () -> Unit, onOrigin: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ElevatedCard(shape = AppShape) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("MOBILE / 1", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(origin, style = MaterialTheme.typography.titleLarge)
                Text(when(ok) { true -> "Mobile API: OK · ${ms} мс"; false -> "Сервер не ответил"; null -> "Проверяю соединение…" })
                Text("Публичный кэш: ${bytes / 1024} КБ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = retry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Проверить") }
                    OutlinedButton(onClick = clear, modifier = Modifier.heightIn(min = 48.dp)) { Text("Очистить кэш") }
                }
            }
        }
        Text("Сервер", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = origin == NativeApi.MAIN, onClick = { onOrigin(NativeApi.MAIN) }, label = { Text("Основной") })
            FilterChip(selected = origin == NativeApi.MIRROR, onClick = { onOrigin(NativeApi.MIRROR) }, label = { Text("Зеркало") })
        }
        Text("Сессии основного сайта и зеркала не объединяются.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebGate(origin: String, path: String, close: () -> Unit) {
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) { Text("‹  Назад") }
            Text(Uri.parse(origin).host ?: "VVVion", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) { Text("Готово") }
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    val host = Uri.parse(origin).host
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.setSupportMultipleWindows(false)
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    webViewClient = object: WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                            val target = request.url
                            return request.isForMainFrame && (target.scheme != "https" || target.host != host ||
                                target.userInfo != null || (target.port != -1 && target.port != 443))
                        }
                    }
                    loadUrl(origin + path)
                }
            },
            onRelease = { it.stopLoading(); it.destroy() }
        )
    }
}
