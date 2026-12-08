package space.vvvion.shell

import android.annotation.SuppressLint
import android.content.Intent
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import space.vvvion.shell.vpn.NativeConnect
import space.vvvion.shell.vpn.VvVpnService

class MainActivity : ComponentActivity() {
    private val signals = mutableIntStateOf(0)
    private val launchConnect = mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectNetwork().penaltyLog().build())
        enableEdgeToEdge()
        launchConnect.value = intent?.action == VvVpnService.OPEN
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
                key(origin) {
                    NativeRoot(origin, theme, signal, changeTheme, changeOrigin,
                        launchConnect.value, consumeConnect = { launchConnect.value = false })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == VvVpnService.OPEN) launchConnect.value = true
    }

    override fun onResume() {
        super.onResume()
        signals.intValue++
    }
}

private val midnight = darkColorScheme(
    primary = Color(0xFFD7C5FF), onPrimary = Color(0xFF35205F),
    primaryContainer = Color(0xFF50377D), onPrimaryContainer = Color(0xFFF2E8FF),
    secondary = Color(0xFF98DCD5), onSecondary = Color(0xFF003731),
    tertiary = Color(0xFFF4CE86), onTertiary = Color(0xFF3B2A00),
    background = Color(0xFF100D1C), onBackground = Color(0xFFF3EDF9),
    surface = Color(0xFF151121), onSurface = Color(0xFFF3EDF9),
    surfaceContainerLow = Color(0xFF1D172B), surfaceContainer = Color(0xFF221A33),
    surfaceContainerHigh = Color(0xFF2C2241), surfaceContainerHighest = Color(0xFF352A4C),
    surfaceVariant = Color(0xFF332944), onSurfaceVariant = Color(0xFFD3C5E4),
    outline = Color(0xFFA597B6), outlineVariant = Color(0xFF4A3F5A),
    error = Color(0xFFFFB4AB)
)
private val sunrise = lightColorScheme(
    primary = Color(0xFF6741A3), onPrimary = Color.White,
    primaryContainer = Color(0xFFEDDDFF), onPrimaryContainer = Color(0xFF2E1259),
    secondary = Color(0xFF006A61), onSecondary = Color.White,
    tertiary = Color(0xFF755300), onTertiary = Color.White,
    background = Color(0xFFF9F5FF), onBackground = Color(0xFF211730),
    surface = Color(0xFFFFFBFF), onSurface = Color(0xFF211730),
    surfaceContainerLow = Color(0xFFF7F0FE), surfaceContainer = Color(0xFFF1E8FA),
    surfaceContainerHigh = Color(0xFFEDE3F7), surfaceContainerHighest = Color(0xFFE5D9F0),
    surfaceVariant = Color(0xFFE9DEF3), onSurfaceVariant = Color(0xFF4B3D59),
    outline = Color(0xFF726180), outlineVariant = Color(0xFFCFC1DF)
)
private val AppShape = RoundedCornerShape(24.dp)
private val tabs = listOf("chat" to "Чат", "feed" to "Лента", "services" to "Сервисы",
    "vpn" to "Connect", "more" to "Ещё")
// Keep site fallbacks explicit. The native section buttons use ?place= routes.
private val webFallback = setOf("/", "/login", "/disk", "/c/messages",
    "/c/feed", "/c/services", "/c/apps", "/c/shop", "/c/bank", "/c/play",
    "/?place=feed", "/?place=services", "/?place=services&svc=vpn", "/?place=apps", "/?place=shop",
    "/?place=bank", "/?place=disk", "/?place=play")


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NativeTheme(theme: String, content: @Composable () -> Unit) {
    val dark = theme != "light" && (theme != "system" || isSystemInDarkTheme())
    MaterialExpressiveTheme(
        motionScheme = MotionScheme.expressive(),
        colorScheme = if (!dark) sunrise else if (theme == "amoled")
            midnight.copy(background = Color.Black, surface = Color(0xFF0E0A14),
                surfaceContainerLow = Color(0xFF120B19), surfaceContainerHigh = Color(0xFF21172D),
                surfaceVariant = Color(0xFF24192F)) else midnight,
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = AppShape, extraLarge = RoundedCornerShape(28.dp)),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NativeRoot(
    origin: String, theme: String, resume: Int, onTheme: (String) -> Unit,
    onOrigin: (String) -> Unit, launchConnect: Boolean, consumeConnect: () -> Unit,
) {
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
    val chatSession = remember(api, accountScope) { NativeChatSession() }
    DisposableEffect(chatSession) { onDispose { chatSession.close() } }
    val onLogin = { web = "/login" }
    val onWeb: (String) -> Unit = { path ->
        if (path in webFallback) web = path
    }
    val navigate: (String) -> Unit = { next -> screen = if (next == "play") "books" else next }
    val selected = if (tabs.any { it.first == screen }) screen else "more"
    LaunchedEffect(launchConnect) {
        if (launchConnect) { web = null; screen = "vpn"; consumeConnect() }
    }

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
        "vpn" -> "Connect"; "connection" -> "Связь и API"; else -> "Ещё"
    }
    val palette = MaterialTheme.colorScheme
    val pick: (String) -> Unit = { id ->
        if (screen != id) {
            if (!reduceMotion) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            screen = id
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        NativeBackdrop(Modifier.matchParentSize())
        val wide = maxWidth >= 720.dp
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Surface(color = palette.surface.copy(alpha = .92f)) {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selected == "more" && screen != "more")
                            TextButton(onClick = { screen = "more" }, modifier = Modifier.heightIn(min = 48.dp)) { Text("‹  Ещё") }
                        else NativeBrandMark()
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text("VVVION SPACE", style = MaterialTheme.typography.labelSmall,
                                color = palette.primary, fontWeight = FontWeight.Bold)
                            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (reachable == false) TextButton(onClick = { screen = "connection" }) { Text("Офлайн") }
                        else if (screen != "more") TextButton(onClick = onLogin, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (accountScope == null) "Войти" else "Аккаунт")
                        }
                    }
                }
            },
            bottomBar = {
                if (!wide) NativeDock(tabs, selected, reduceMotion, pick) { OrbitGlyph(it) }
            }
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (wide) NavigationRail(containerColor = palette.surfaceContainerLow.copy(alpha = .93f)) {
                    tabs.forEach { (id, label) ->
                        NavigationRailItem(selected = selected == id, onClick = { pick(id) },
                            icon = { OrbitGlyph(id) }, label = { Text(label) })
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = if (screen == "chat") 920.dp else 1100.dp).fillMaxSize()) {
                        val content: @Composable (String) -> Unit = { page ->
                            when (page) {
                                "chat" -> NativeChat(api, chatSession, scope, onLogin, onWeb)
                                "vpn" -> NativeConnect(onWeb = onWeb)
                                "connection" -> ConnectionCard(origin, reachable, ping, cacheSize,
                                    retry = { refresh++ }, clear = { scope.launch { api.clearCache(); cacheSize = api.cacheBytes() } },
                                    onOrigin = onOrigin)
                                else -> key(accountScope) { NativeSections(page, api, refresh, navigate, onLogin, onWeb, onTheme, theme, bootstrap) }
                            }
                        }
                        Crossfade(targetState = screen, animationSpec = if (reduceMotion) snap() else MaterialTheme.motionScheme.fastEffectsSpec(),
                            label = "native destinations", content = content)
                    }
                }
            }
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
            "vpn" -> {
                line(12f,3f,20f,6f); line(20f,6f,19f,14f); line(19f,14f,12f,21f)
                line(12f,21f,5f,14f); line(5f,14f,4f,6f); line(4f,6f,12f,3f)
                line(9f,12f,11f,14f); line(11f,14f,15f,10f)
            }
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
