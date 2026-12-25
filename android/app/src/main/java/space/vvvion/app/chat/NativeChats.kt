package space.vvvion.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/** The state of both chats and what is on the screen. Knows nothing of the activity, so the device preview can use it too. */
internal class ChatDesk(context: Context, val wire: ChatWire, val pictures: ImageLoader?) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val people = PeopleStore(scope, wire, context)
    val ai = AiStore(scope, wire, context)
    val voice = VoicePlayback(scope)
    val doors = AiDoors()
    /** "ai" or "people". */
    var place by mutableStateOf("ai")
    var palette by mutableStateOf(ChatPalette.Dark)
    var keyboard by mutableStateOf(false)
    var visible by mutableStateOf(false)

    fun back(): Boolean = when {
        place == "ai" -> doors.closeList?.invoke() == true
        people.open != null -> { voice.stop(); people.close(); true }
        else -> { place = "ai"; true }
    }
    fun close() { voice.stop(); people.stop(); scope.cancel() }
}

@Composable
internal fun ChatRoot(desk: ChatDesk, host: ChatHost, onSection: (String) -> Unit) {
    ChatTheme(desk.palette, desk.pictures, desk.wire) {
        CompositionLocalProvider(LocalHost provides host, LocalVoice provides desk.voice) {
            val p = LocalPalette.current
            LaunchedEffect(desk.visible) { desk.people.watch(desk.visible); if (desk.visible) desk.ai.start() else desk.voice.stop() }
            LaunchedEffect(desk.visible, desk.people.open) { desk.people.open?.watch(desk.visible) }
            Column(Modifier.fillMaxSize().background(p.bg)) {
                Box(Modifier.weight(1f)) {
                    val room = desk.people.open
                    when {
                        desk.place == "ai" -> AiScreen(desk.ai, desk.doors)
                        room != null -> key(room.room.id) { RoomScreen(desk.people, room) { desk.back() } }
                        else -> PeopleScreen(desk.people) { desk.place = "ai" }
                    }
                }
                if (!desk.keyboard && !(desk.place == "people" && desk.people.open != null)) Bar(desk, host, onSection)
            }
        }
    }
}

@Composable
private fun Bar(desk: ChatDesk, host: ChatHost, onSection: (String) -> Unit) {
    val p = LocalPalette.current
    var more by remember { mutableStateOf(false) }
    val unread = desk.people.rooms.orEmpty().sumOf { it.unread } + desk.people.requests.size
    Line()
    Row(Modifier.fillMaxWidth().background(p.elev).padding(horizontal = 4.dp, vertical = 4.dp)) {
        Tab(Icons.Spark, tr("ИИ", "AI", "ЖИ"), desk.place == "ai") { desk.place = "ai" }
        Tab(Icons.Chat, tr("Чаты", "Chats", "Чаттар"), desk.place == "people", unread) { desk.place = "people" }
        Tab(Icons.News, tr("Лента", "Feed", "Таспа"), false) { onSection("/?place=feed") }
        Tab(Icons.Grid, tr("Сервисы", "Services", "Сервис"), false) { onSection("/?place=services") }
        Tab(Icons.More, tr("Ещё", "More", "Тағы"), false) { more = true }
    }
    if (more) Sheet(null, { more = false }) {
        fun go(path: String): () -> Unit = { more = false; onSection(path) }
        ActionRow(Icons.Play, tr("Музыка, книги и видео", "Music, books and video", "Музыка, кітап және видео"), onClick = go("/?place=play"))
        ActionRow(Icons.File, tr("Диск", "Disk", "Диск"), onClick = go("/?place=disk"))
        ActionRow(Icons.Bookmark, tr("Артефакты", "Artifacts", "Артефактілер"), onClick = go("/artifacts"))
        ActionRow(Icons.Code, "Forge", onClick = go("/forge"))
        ActionRow(Icons.Image, "Studio", onClick = go("/studio"))
        ActionRow(Icons.Copy, tr("Банк", "Bank", "Банк"), onClick = go("/?place=bank"))
        ActionRow(Icons.Grid, tr("Магазин", "Shop", "Дүкен"), onClick = go("/?place=shop"))
        ActionRow(Icons.Lock, "Connect", note = "VPN") { more = false; host.account() }
        ActionRow(Icons.Gear, tr("Настройки приложения", "App settings", "Қолданба баптаулары")) { more = false; host.settings() }
    }
}
@Composable
private fun RowScope.Tab(icon: ImageVector, text: String, on: Boolean, count: Int = 0, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.weight(1f).heightIn(min = 54.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Tab, onClick = onClick).semantics { selected = on }.padding(vertical = 6.dp), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Box { Glyph(icon, 23.dp, if (on) p.accentText else p.muted); if (count > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 11.dp, y = (-4).dp).heightIn(min = 17.dp).widthIn(min = 17.dp).clip(CircleShape).background(p.accent).padding(horizontal = 4.dp), Alignment.Center) { Text(if (count > 99) "99+" else "$count", color = p.accentFg, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold) } }
        Text(text, color = if (on) p.accentText else p.muted, fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

/**
 * The native chats over the site part of the app. The page keeps the account and the other sections; the chats of people and of the
 * models are drawn here and talk to backend.vvvion.space. Without an account, or with a server that has no such chats yet, the page shows.
 */
internal class NativeChats(private val activity: MainActivity, private val root: FrameLayout) {
    private val prefs = activity.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val backend = BackendWire(activity)
    private val desk = ChatDesk(activity, backend, ImageLoader.Builder(activity).okHttpClient(backend.pictures).components { add(SvgDecoder.Factory()) }
        .diskCache { DiskCache.Builder().directory(File(activity.cacheDir, "chat-pictures")).maxSizeBytes(80L * 1024 * 1024).build() }.respectCacheHeaders(false).crossfade(true).build())
    private var picked: ((List<Uri>) -> Unit)? = null
    private var microphone: ((Boolean) -> Unit)? = null
    private val photos = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { picked?.invoke(it); picked = null }
    private val files = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked?.invoke(it); picked = null }
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> if (!allowed) activity.toast(tr("Без микрофона голос не записать", "Recording needs the microphone", "Микрофонсыз дауыс жазылмайды")); microphone = null }
    private val view = ComposeView(activity)
    /** The person asked for the page itself; it stays until they leave this address. */
    private var pageWanted = false
    private var passing = false
    private var leftAt = 0L
    private var closed = false

    init {
        desk.palette = ChatPalette.parse(prefs.getString(TOKENS, null), activity.themeLight)
        view.visibility = View.GONE
        view.setContent {
            LaunchedEffect(desk.people.missing) { if (desk.people.missing) hide() }
            ChatRoot(desk, ChatHost(::open, { back -> picked = back; launchPicker { files.launch(arrayOf("*/*")) } }, { back -> picked = back; launchPicker { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } }, ::askMicrophone, { AppSettings.show(activity) }, { activity.vpnScreen.show() })) { section(it) }
        }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        Thread({ ChatFiles.tidy(activity.applicationContext) }, "vv-chat-tidy").start()
    }
    private inline fun launchPicker(start: () -> Unit) = try { start() } catch (_: android.content.ActivityNotFoundException) { picked = null; activity.toast(tr("Выбор файлов недоступен", "The file picker is unavailable", "Файл таңдау қолжетімсіз")) }

    fun enabled() = prefs.getBoolean(PREF, true)
    fun setEnabled(on: Boolean) { prefs.edit().putBoolean(PREF, on).apply(); if (!on) hide() else { pageWanted = false; route(activity.web?.url) } }
    private fun usable() = !closed && enabled() && !desk.people.missing && backend.signedIn()
    fun active() = view.visibility == View.VISIBLE

    /** The page moved to an address. The chats take the ones they can show. */
    fun route(address: String?) {
        val place = chatPlace(address)
        if (place == null) { pageWanted = false; if (active() && address != null && address != "about:blank") hide(); return }
        if (pageWanted || !usable() || System.currentTimeMillis() - leftAt < 1_500) return
        // While the chats are open they decide themselves what to show; the page below only follows.
        if (!active()) show(place)
    }
    /** A notification, a widget or a link. True: shown here, the page is left alone. */
    fun open(address: Uri?): Boolean {
        if (passing) return false
        val place = chatPlace(address?.toString()) ?: run { hide(); return false }
        if (!usable()) return false
        pageWanted = false
        show(place)
        return true
    }
    /** At the start: the chats do not wait for the page to load. */
    fun atStart(address: String?): Boolean {
        val place = chatPlace(address) ?: return false
        if (!usable()) return false
        show(place)
        return true
    }
    private fun show(place: ChatPlace) {
        when (place) {
            is ChatPlace.Ai -> { desk.place = "ai"; place.chatId?.let { desk.ai.open(it) } }
            is ChatPlace.People -> { desk.place = "people"; place.roomId?.let { AppNotifier.cancel(activity, "msg:$it"); desk.people.show(it) } }
        }
        desk.keyboard = false
        view.visibility = View.VISIBLE
        view.bringToFront()
        desk.visible = activity.resumed
        activity.chatsShown(true)
        syncTheme()
    }
    fun hide() {
        if (!active()) return
        leftAt = System.currentTimeMillis()
        view.visibility = View.GONE
        desk.visible = false
        activity.chatsShown(false)
    }
    private fun section(path: String) {
        hide()
        passing = true
        try { activity.navigateTo(Uri.parse(MainActivity.HOME + path.removePrefix("/"))) } finally { passing = false }
    }
    private fun open(address: String) {
        val uri = Uri.parse(address)
        if (uri.host != BackendWire.SITE_HOST) { openAddress(activity, address); return }
        val page = uri.getQueryParameter("web") == "1"
        if (!page && open(uri)) return
        // "web=1" is a note for this app only.
        section(address.removePrefix("https://vvvion.space").replace(Regex("[?&]web=1"), "").ifEmpty { "/" })
        pageWanted = page
    }

    /** Text or files from another app go into the question to a model. */
    fun receive(text: String, uris: List<Uri>): Boolean {
        if (!usable()) return false
        show(ChatPlace.Ai())
        desk.ai.fresh()
        desk.ai.draft = text
        desk.scope.launch { desk.ai.picked = uris.take(10).mapNotNull { ChatFiles.take(activity, it) } }
        return true
    }

    fun back(): Boolean {
        if (!active()) return false
        if (!desk.back()) activity.moveTaskToBack(true)
        return true
    }
    fun resumed(on: Boolean) { desk.visible = on && active(); if (on && active() && !backend.signedIn()) hide() }
    fun keyboard(on: Boolean) { desk.keyboard = on }

    /** Takes the colours of the theme from the open page and remembers them for the next start. */
    fun syncTheme() {
        val web = activity.web
        val light = activity.themeLight
        desk.palette = ChatPalette.parse(prefs.getString(TOKENS, null), light)
        if (web == null || !NativeUrlPolicy.isTrusted(web.url)) return
        web.evaluateJavascript(ChatPalette.READ) { raw ->
            val text = try { org.json.JSONTokener(raw ?: "null").nextValue() as? String } catch (_: org.json.JSONException) { null } ?: return@evaluateJavascript
            if (closed) return@evaluateJavascript
            prefs.edit().putString(TOKENS, text).apply()
            desk.palette = ChatPalette.parse(text, activity.themeLight)
            if (active()) activity.chatsShown(true)
        }
    }
    fun barColor(): Int = android.graphics.Color.rgb((desk.palette.elev.red * 255).toInt(), (desk.palette.elev.green * 255).toInt(), (desk.palette.elev.blue * 255).toInt())

    private fun askMicrophone(answer: (Boolean) -> Unit) {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { answer(true); return }
        microphone = answer
        permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun close() { closed = true; desk.close(); view.disposeComposition(); root.removeView(view) }

    companion object { private const val PREF = "nativeChats"; private const val TOKENS = "chatTokens" }
}
