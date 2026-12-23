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
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import space.vvvion.shell.vpn.NativeConnect
import space.vvvion.shell.vpn.rememberConnectAccount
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
        val retainedChat = ViewModelProvider(this)[NativeChatViewModel::class.java]
        setContent {
            val signal = signals.intValue
            var theme by rememberSaveable { mutableStateOf(preferences.getString("theme", "dark") ?: "dark") }
            var origin by rememberSaveable { mutableStateOf(startOrigin) }
            val changeTheme: (String) -> Unit = {
                if (it in setOf("dark", "light", "amoled", "system", "dynamic", "classic")) {
                    theme = it
                    preferences.edit().putString("theme", it).apply()
                }
            }
            val changeOrigin: (String) -> Unit = {
                if (it == NativeApi.MAIN || it == NativeApi.MIRROR) {
                    if (origin != it) retainedChat.chats.clear()
                    origin = it
                    preferences.edit().putString("origin", it).apply()
                }
            }
            NativeTheme(theme) {
                val background = MaterialTheme.colorScheme.background
                SideEffect {
                    window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(background.toArgb()))
                    val bars = WindowCompat.getInsetsController(window, window.decorView)
                    bars.isAppearanceLightStatusBars = background.luminance() > .5f
                    bars.isAppearanceLightNavigationBars = background.luminance() > .5f
                }
                key(origin) {
                    NativeRoot(origin, theme, signal, changeTheme, changeOrigin,
                        retainedChat, launchConnect.value, consumeConnect = { launchConnect.value = false })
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

internal val midnight = darkColorScheme(
    primary = Color(0xFF9D8CFF), onPrimary = Color(0xFF14101F),
    primaryContainer = Color(0xFF302653), onPrimaryContainer = Color(0xFFE9E0FF),
    secondary = Color(0xFF5ED6C3), onSecondary = Color(0xFF003731),
    tertiary = Color(0xFFFFAB7A), onTertiary = Color(0xFF3B2A00),
    background = Color(0xFF08080D), onBackground = Color(0xFFF3F2F7),
    surface = Color(0xFF12121A), onSurface = Color(0xFFF3F2F7),
    surfaceContainerLow = Color(0xFF1A1A24), surfaceContainer = Color(0xFF22222E),
    surfaceContainerHigh = Color(0xFF2A2A38), surfaceContainerHighest = Color(0xFF333344),
    surfaceVariant = Color(0xFF2A2A38), onSurfaceVariant = Color(0xFFA6A4B4),
    outline = Color(0xFF7B7989), outlineVariant = Color(0xFF4A4859),
    error = Color(0xFFFF8A80)
)
internal val sunrise = lightColorScheme(
    primary = Color(0xFF5B3FD6), onPrimary = Color.White,
    primaryContainer = Color(0xFFEDDDFF), onPrimaryContainer = Color(0xFF2E1259),
    secondary = Color(0xFF006A61), onSecondary = Color.White,
    tertiary = Color(0xFF755300), onTertiary = Color.White,
    background = Color(0xFFF6F4FB), onBackground = Color(0xFF17151F),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF17151F),
    surfaceContainerLow = Color(0xFFF7F5FC), surfaceContainer = Color(0xFFF0EDF8),
    surfaceContainerHigh = Color(0xFFE9E5F4), surfaceContainerHighest = Color(0xFFE1DCF0),
    surfaceVariant = Color(0xFFE9E5F4), onSurfaceVariant = Color(0xFF5E5A6E),
    outline = Color(0xFF686873), outlineVariant = Color(0xFFE4E0ED)
)
private val AppShape = RoundedCornerShape(24.dp)
internal val nativeCircleTabs = listOf(
    "messages" to R.string.next_messages,
    "feed" to R.string.shell_feed,
    "play" to R.string.next_entertainment,
    "services" to R.string.shell_services,
    "more" to R.string.shell_more,
)

internal fun parentDestination(page: String): String = when (page) {
    "books" -> "play"
    "vpn", "weather", "rates", "calendar" -> "services"
    "profile", "settings", "apps", "shop", "bank", "disk", "mega", "player", "widgets", "connection" -> "more"
    else -> "chat"
}
// Keep site fallbacks explicit. The native section buttons use ?place= routes.
private val webFallback = setOf("/", "/login", "/disk", "/c/messages",
    "/c/feed", "/c/services", "/c/apps", "/c/shop", "/c/bank", "/c/play",
    "/?place=feed", "/?place=services", "/?place=services&svc=vpn", "/?place=apps", "/?place=shop",
    "/?place=bank", "/?place=disk", "/?place=play")


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeTheme(theme: String, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark = theme != "light" && (theme !in setOf("system", "dynamic", "classic") || systemDark)
    val colors = when {
        theme == "dynamic" && android.os.Build.VERSION.SDK_INT >= 31 -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        theme == "classic" -> if (dark) midnight.copy(
            primary = Color(0xFFC4B5E8), onPrimary = Color(0xFF1B1526),
            background = Color(0xFF0C0C0E), surface = Color(0xFF141417),
            surfaceContainerLow = Color(0xFF1C1C21), surfaceContainer = Color(0xFF24242B),
        ) else sunrise.copy(
            primary = Color(0xFF534477), onPrimary = Color(0xFFF7F4FF),
            background = Color(0xFFF4F2EE), surface = Color(0xFFFFFCF8),
            surfaceContainerLow = Color(0xFFEBE6DF), surfaceContainer = Color(0xFFE3DDD4),
        )
        !dark -> sunrise
        theme == "amoled" -> midnight.copy(background = Color.Black, surface = Color(0xFF0B0C0F),
            surfaceContainerLow = Color(0xFF101115), surfaceContainer = Color(0xFF15171C),
            surfaceContainerHigh = Color(0xFF1B1D23), surfaceContainerHighest = Color(0xFF22252C),
            surfaceVariant = Color(0xFF1E2027))
        else -> midnight
    }
    MaterialExpressiveTheme(
        motionScheme = MotionScheme.expressive(),
        colorScheme = colors,
        shapes = Shapes(medium = RoundedCornerShape(20.dp), large = AppShape, extraLarge = RoundedCornerShape(32.dp)),
        typography = Typography(
            headlineMedium = Typography().headlineMedium.copy(fontFamily = FontFamily.Serif, fontSize = 30.sp),
            headlineSmall = Typography().headlineSmall.copy(fontFamily = FontFamily.Serif),
            bodyLarge = Typography().bodyLarge.copy(fontFamily = chatInter, fontSize = 17.sp, lineHeight = 25.sp),
            bodyMedium = Typography().bodyMedium.copy(fontFamily = chatInter, fontSize = 15.sp, lineHeight = 22.sp),
            titleMedium = Typography().titleMedium.copy(fontFamily = chatInter),
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NativeRoot(
    origin: String, theme: String, resume: Int, onTheme: (String) -> Unit,
    onOrigin: (String) -> Unit, retainedChat: NativeChatViewModel, launchConnect: Boolean, consumeConnect: () -> Unit,
) {
    val context = LocalContext.current
    val api = remember(origin) { NativeApi(context.applicationContext, origin) }
    val haptic = LocalHapticFeedback.current
    val reduceMotion = remember(resume) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    var screen by rememberSaveable { mutableStateOf("chat") }
    var web by rememberSaveable { mutableStateOf<String?>(null) }
    var webHost by rememberSaveable { mutableStateOf<String?>(null) }
    var authHost by rememberSaveable { mutableStateOf<String?>(null) }
    var composerFocused by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var reachable by remember { mutableStateOf<Boolean?>(null) }
    var ping by remember { mutableLongStateOf(-1L) }
    var cacheSize by remember { mutableLongStateOf(0L) }
    var serverConfig by remember { mutableStateOf<JSONObject?>(null) }
    var bootstrap by remember { mutableStateOf<JSONObject?>(null) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var accountScope by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var chatSession by remember { mutableStateOf<NativeChatSession?>(null) }
    val tabs = nativeCircleTabs.map { (id, label) -> id to stringResource(label) }
    val canonicalApi = remember { NativeApi(context.applicationContext, NativeApi.MAIN) }
    // Compose the account binding outside the tab and auth surfaces; active Connect leases still need checks.
    val connectAccount = rememberConnectAccount(canonicalApi, resume, refresh)
    val onLogin: () -> Unit = {
        composerFocused = false
        authHost = origin
    }
    val onCanonicalLogin: () -> Unit = { authHost = NativeApi.MAIN }
    val refreshIdentity: () -> Unit = {
        // An authenticated hop can change cookies. Do not render account data until /me is verified again.
        chatSession = null
        bootstrap = null
        cursor = null
        accountScope = null
        refresh++
    }
    val onWeb: (String) -> Unit = { path ->
        if (path in webFallback) {
            webHost = origin
            web = path
        }
    }
    val navigate: (String) -> Unit = { next -> composerFocused = false; screen = next }
    val selected = if (tabs.any { it.first == screen }) screen else parentDestination(screen)
    LaunchedEffect(launchConnect) {
        if (launchConnect) {
            web = null; webHost = null; authHost = null; composerFocused = false
            screen = "vpn"; consumeConnect()
        }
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
        catch (e: ApiFailure) {
            if (e.status == 401 || e.status == 403) null else {
                if (chatSession == null) reachable = false
                return@LaunchedEffect
            }
        } catch (_: Exception) {
            if (chatSession == null) reachable = false
            return@LaunchedEffect
        }
        chatSession = retainedChat.chats.verified(origin, owner)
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

    BackHandler(enabled = web == null && authHost == null && screen != "chat") {
        screen = parentDestination(screen)
    }
    if (web != null) {
        WebGate(webHost ?: origin, web ?: "/") {
            web = null
            webHost = null
            refreshIdentity()
        }
        return
    }
    authHost?.let { loginOrigin ->
        BackHandler { authHost = null }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            if (loginOrigin == NativeApi.MAIN) {
                NativeSignIn(canonicalApi,
                    onSignedIn = { authHost = null; refreshIdentity() },
                    onWebLogin = { webHost = NativeApi.MAIN; web = "/login?region=main" },
                    modifier = Modifier.align(Alignment.Center),
                    onSignedOut = {
                        authHost = null
                        connectAccount.invalidateIdentity()
                        if (origin == NativeApi.MAIN) retainedChat.chats.clear()
                        refreshIdentity()
                    })
                TextButton(onClick = { authHost = null }, modifier = Modifier.align(Alignment.TopStart)
                    .heightIn(min = 48.dp)) { Text(stringResource(R.string.shell_back)) }
            } else {
                WebGate(NativeApi.MIRROR, "/login") {
                    authHost = null
                    refreshIdentity()
                }
            }
        }
        return
    }

    val title = stringResource(when (screen) {
        "chat" -> R.string.shell_chat
        "messages" -> R.string.next_messages
        "play" -> R.string.next_entertainment
        "weather" -> R.string.native_section_weather
        "rates" -> R.string.native_section_currency
        "calendar" -> R.string.native_section_calendar
        "settings" -> R.string.next_settings
        "profile" -> R.string.shell_account
        "feed" -> R.string.shell_feed
        "services" -> R.string.shell_services
        "apps" -> R.string.shell_apps
        "shop" -> R.string.shell_shop
        "bank" -> R.string.shell_bank
        "disk" -> R.string.shell_disk
        "mega" -> R.string.shell_mega
        "player" -> R.string.shell_player
        "books" -> R.string.shell_books
        "vpn" -> R.string.shell_connect
        "connection" -> R.string.shell_connection
        else -> R.string.shell_more
    })
    val palette = MaterialTheme.colorScheme
    val chatLabel = stringResource(R.string.shell_chat)
    val pick: (String) -> Unit = { id ->
        if (screen != id) {
            if (!reduceMotion) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            composerFocused = false
            screen = id
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        NativeBackdrop(Modifier.matchParentSize())
        val layout = nativeWindowWidth(maxWidth.value.toInt())
        val wide = layout != NativeWidth.Compact
        val short = maxHeight < 480.dp
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = palette.onBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                // The model picker serves as chat's header; no second title.
                if (screen != "chat" || reachable == false) {
                    Surface(color = palette.surface, contentColor = palette.onSurface) {
                        Row(
                            Modifier.fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                .padding(horizontal = 12.dp, vertical = if (short) 0.dp else 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (screen != selected) {
                                TextButton(onClick = { screen = parentDestination(screen) },
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(stringResource(R.string.shell_back))
                                }
                            } else if (screen != "chat") {
                                IconButton(onClick = { pick("chat") }) {
                                    Box(contentAlignment = Alignment.Center) {
                                        NativeBrandMark(Modifier.size(32.dp))
                                        Spacer(Modifier.matchParentSize().semantics {
                                            contentDescription = chatLabel
                                        })
                                    }
                                }
                            } else NativeBrandMark(Modifier.size(32.dp))
                            Text(title, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (reachable == false && screen != "connection") {
                                TextButton(onClick = { screen = "connection" }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(stringResource(R.string.shell_offline))
                                }
                            } else if (screen != "more" && screen != "chat") {
                                TextButton(onClick = onLogin, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(stringResource(if (accountScope == null) R.string.shell_login else R.string.shell_account))
                                }
                            }
                        }
                    }
                }
            },
            bottomBar = {
                val density = androidx.compose.ui.platform.LocalDensity.current
                val keyboardVisible = WindowInsets.ime.getBottom(density) > WindowInsets.navigationBars.getBottom(density)
                if (!wide && !keyboardVisible && !(screen == "chat" && composerFocused))
                    NativeDock(tabs, selected, pick) { OrbitGlyph(it) }
            }
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (wide) NavigationRail(containerColor = palette.surfaceContainerLow, contentColor = palette.onSurface) {
                    tabs.forEach { (id, label) ->
                        NavigationRailItem(selected = selected == id, onClick = { pick(id) },
                            icon = { OrbitGlyph(id) }, label = { Text(label) })
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = if (screen == "vpn") Alignment.TopCenter else Alignment.TopStart) {
                    Box(Modifier.widthIn(max = if (screen == "chat") 920.dp else 1100.dp).fillMaxSize()) {
                        val content: @Composable (String) -> Unit = { page ->
                            when (page) {
                                "chat" -> {
                                    val verified = chatSession
                                    if (verified != null) NativeChat(api, verified, retainedChat.viewModelScope, onLogin, onWeb,
                                        onCircle = { navigate("messages") }, onComposerFocus = { composerFocused = it })
                                    else Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                        if (reachable == false) TextButton(onClick = { refresh++ }) {
                                            Text(stringResource(R.string.shell_retry))
                                        } else Text(stringResource(R.string.shell_checking))
                                    }
                                }
                                "vpn" -> NativeConnect(onWeb = onWeb, account = connectAccount, onCanonicalLogin = onCanonicalLogin)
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
internal fun OrbitGlyph(id: String) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(20.dp)) {
        val u = size.width / 24f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x: Float, y: Float, x2: Float, y2: Float) = drawLine(color,p(x,y),p(x2,y2),1.75.dp.toPx(),
            cap = androidx.compose.ui.graphics.StrokeCap.Round)
        when (id) {
            "chat", "messages" -> {
                drawRoundRect(color, p(3f,4f), Size(18f*u,13f*u), androidx.compose.ui.geometry.CornerRadius(4f*u),
                    style = Stroke(1.7.dp.toPx()))
                line(7f,17f,5f,21f); line(5f,21f,12f,17f)
            }
            "feed" -> { line(8f,6f,20f,6f); line(8f,12f,20f,12f); line(8f,18f,20f,18f)
                for (y in listOf(6f,12f,18f)) drawCircle(color,1.15f*u,p(4f,y)) }
            "play" -> {
                drawRoundRect(color, p(2f,5f), Size(20f*u,14f*u), androidx.compose.ui.geometry.CornerRadius(4f*u),
                    style = Stroke(1.75.dp.toPx()))
                line(6f,12f,11f,12f); line(8.5f,9.5f,8.5f,14.5f)
                drawCircle(color, 1.1f*u, p(15.5f,11f)); drawCircle(color, 1.1f*u, p(18f,13.5f))
            }
            "services" -> {
                drawRoundRect(color, p(3f,3f), Size(18f*u,18f*u), androidx.compose.ui.geometry.CornerRadius(2.5f*u),
                    style=Stroke(1.75.dp.toPx()))
                line(12f,3f,12f,21f); line(3f,12f,21f,12f)
            }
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
    var attempt by remember(origin, path) { mutableIntStateOf(0) }
    var loading by remember(origin, path) { mutableStateOf(true) }
    var error by remember(origin, path) { mutableStateOf<Int?>(null) }
    val bg = MaterialTheme.colorScheme.surface
    val fail: (Int) -> Unit = { reason -> error = reason; loading = false }
    LaunchedEffect(attempt, loading) {
        if (loading) {
            delay(15_000)
            if (loading) fail(R.string.shell_web_failed)
        }
    }
    Column(Modifier.fillMaxSize().background(bg).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.shell_back))
            }
            Text(Uri.parse(origin).host ?: "VVVion", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.shell_done))
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val reason = error
            if (reason == null) key(origin, path, attempt) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            setBackgroundColor(bg.toArgb())
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.setSupportMultipleWindows(false)
                            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean {
                                    if (!request.isForMainFrame || allowedWebGateDestination(origin, request.url.toString())) return false
                                    fail(R.string.shell_web_blocked)
                                    return true
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    if (url != null && !allowedWebGateDestination(origin, url)) {
                                        view?.stopLoading()
                                        fail(R.string.shell_web_blocked)
                                    } else if (error == null) loading = true
                                }

                                override fun onPageCommitVisible(view: WebView?, url: String?) {
                                    if (url != null && allowedWebGateDestination(origin, url)) loading = false
                                }

                                override fun onReceivedError(view: WebView?, request: WebResourceRequest, problem: WebResourceError) {
                                    if (request.isForMainFrame) fail(R.string.shell_web_failed)
                                }

                                override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest, response: WebResourceResponse) {
                                    if (request.isForMainFrame) fail(R.string.shell_web_failed)
                                }

                                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                    fail(R.string.shell_web_failed)
                                    return true
                                }
                            }
                            loadUrl(origin + path)
                        }
                    },
                    onRelease = { it.stopLoading(); it.destroy() }
                )
            } else Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(reason), style = MaterialTheme.typography.titleMedium)
                Button(onClick = { attempt++; loading = true; error = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.shell_retry))
                }
            }
        }
    }
}
