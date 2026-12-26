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
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** The state of both chats and what is on the screen. Knows nothing of the activity, so the device preview can use it too. */
internal class ChatDesk(context: Context, val wire: ChatWire, val pictures: ImageLoader?) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val people = PeopleStore(scope, wire, context)
    val ai = AiStore(scope, wire, context)
    val voice = VoicePlayback(scope)
    val speaker = Speaker(scope, wire, context)
    val doors = AiDoors()
    /** "ai" or "people". */
    var place by mutableStateOf("ai")
    var palette by mutableStateOf(ChatPalette.Dark)
    var keyboard by mutableStateOf(false)
    var visible by mutableStateOf(false)
    /** The sheet of the menus that is open: "more", "account" or none. */
    var sheet by mutableStateOf("")
    var admin by mutableStateOf(false)

    fun back(): Boolean = when {
        place == "ai" -> doors.closeList?.invoke() == true
        people.open != null -> { voice.stop(); people.close(); true }
        else -> { place = "ai"; true }
    }
    fun close() { voice.stop(); speaker.stop(); people.stop(); scope.cancel() }
}

@Composable
internal fun ChatRoot(desk: ChatDesk, host: ChatHost, menus: Menus) {
    ChatTheme(desk.palette, desk.pictures, desk.wire) {
        CompositionLocalProvider(LocalHost provides host, LocalVoice provides desk.voice, LocalSpeaker provides desk.speaker, LocalShown provides desk.visible) {
            val p = LocalPalette.current
            LaunchedEffect(desk.visible) { desk.people.watch(desk.visible); if (desk.visible) desk.ai.start() else { desk.voice.stop(); desk.speaker.stop() } }
            LaunchedEffect(desk.visible, desk.people.open) { desk.people.open?.watch(desk.visible) }
            Box(Modifier.fillMaxSize().background(p.bg)) {
                val room = desk.people.open
                val unread = desk.people.rooms.orEmpty().sumOf { it.unread } + desk.people.requests.size
                when {
                    desk.place == "ai" -> AiScreen(desk.ai, desk.doors, menus, unread) {
                        if (desk.keyboard) Spacer(Modifier.height(10.dp)) else Box(Modifier.padding(top = 8.dp, bottom = 12.dp)) { WorkMenu("chat") { if (it != "chat") menus.go(it) } }
                    }
                    room != null -> key(room.room.id) { RoomScreen(desk.people, room) { desk.back() } }
                    else -> Column(Modifier.fillMaxSize()) {
                        SectionHeader(sectionTitle("chat"), "home", desk.people.me, menus) { desk.sheet = "account" }
                        PeopleScreen(desk.people, desk.keyboard) { desk.place = "ai" }
                    }
                }
                if (desk.place == "people" && room == null && !desk.keyboard) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) { CircleMenu("chat", unread, { desk.sheet = "more" }) { if (it != "chat") menus.go(it) } }
            }
            if (desk.visible) MenuSheets(desk, menus)
        }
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
    private var camera: ((Boolean) -> Unit)? = null
    private val cameraPermission = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val all = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!all) activity.toast(tr("Для видеосообщения нужны камера и микрофон", "A video message needs the camera and the microphone", "Бейнехабарға камера мен микрофон керек"))
        camera?.invoke(all); camera = null
    }
    private val lookFile = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) desk.scope.launch { Viewer.openUri(activity, uri) } }
    private val lookFolder = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) { activity.toast(tr("Открываю папку…", "Opening the folder…", "Қалта ашылуда…")); desk.scope.launch { Viewer.openTree(activity, uri) } } }
    private val view = ComposeView(activity)
    /** The person asked for the page itself; it stays until they leave this address. */
    private var pageWanted = false
    private var passing = false
    private var bars: SiteBars? = null
    /** 0: nothing. 1: the page was asked to open a panel over the chat. 2: the panel is open. */
    private var peek = 0
    private var peekFrom = ""
    private var peekEnd: Runnable? = null
    private var leftAt = 0L
    private var closed = false

    private val menus = Menus(::go, ::page, { AppSettings.show(activity) }, { activity.vpnScreen.show() }, { desk.sheet = "account" }, { folder -> launchPicker { if (folder) lookFolder.launch(null) else lookFile.launch(arrayOf("*/*")) } })

    init {
        desk.admin = prefs.getBoolean(ADMIN, false)
        desk.palette = ChatPalette.parse(prefs.getString(TOKENS, null), activity.themeLight)
        view.visibility = View.GONE
        view.setContent {
            LaunchedEffect(desk.people.missing) { if (desk.people.missing) hide() }
            ChatRoot(desk, ChatHost(::open, { back -> picked = back; launchPicker { files.launch(arrayOf("*/*")) } }, { back -> picked = back; launchPicker { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } }, ::askMicrophone, ::askCamera, { AppSettings.show(activity) }, { activity.vpnScreen.show() }), menus)
        }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        Thread({ ChatFiles.tidy(activity.applicationContext) }, "vv-chat-tidy").start()
    }
    private inline fun launchPicker(start: () -> Unit) = try { start() } catch (_: android.content.ActivityNotFoundException) { picked = null; activity.toast(tr("Выбор файлов недоступен", "The file picker is unavailable", "Файл таңдау қолжетімсіз")) }

    fun enabled() = prefs.getBoolean(PREF, true)
    fun setEnabled(on: Boolean) { prefs.edit().putBoolean(PREF, on).apply(); if (!on) hide() else { pageWanted = false; route(activity.web?.url) } }
    private fun usable() = !closed && enabled() && !desk.people.missing && backend.signedIn()
    fun active() = view.visibility == View.VISIBLE

    /** The page exists: its own header and menu are drawn by the app from now on. */
    fun attach(host: FrameLayout) { bars?.close(); bars = SiteBars(activity, host, desk, menus); free() }
    fun pageStarted() { bars?.update(null) }
    /** The page told what its header and menu show. */
    fun pageBars(text: String?) {
        val now = PageBars.parse(text)
        if (now != null && now.tabs == "circle" && now.admin != desk.admin) { desk.admin = now.admin; prefs.edit().putBoolean(ADMIN, now.admin).apply() }
        bars?.update(now)
        if (peek > 0) {
            if (now?.cover == true) { peek = 2; peekEnd?.let(activity.ui::removeCallbacks) } else if (peek == 2) endPeek(350)
        }
    }
    private fun free() {
        val on = !closed && !active() && peek != 1 && !desk.keyboard && !activity.loaderVisible && !activity.offlineVisible
        bars?.free = on
        if (on && desk.people.me == null && backend.signedIn()) desk.scope.launch { desk.people.refresh() }
    }
    fun sounds() { desk.sheet = "sounds" }
    /** Called when the loader, the offline screen or a full-screen video comes or goes. */
    fun refreshBars() = free()

    /** A button of a menu. The chats open here, everything else is a section of the page. */
    private fun go(where: String) {
        when (where) {
            "ai", "home" -> if (usable()) { pageWanted = false; endPeekNow(); show(ChatPlace.Ai()); follow("/") } else if (where == "home") act("back") else section("/")
            "service" -> act("back")
            "chat" -> if (usable()) { pageWanted = false; endPeekNow(); desk.people.close(); show(ChatPlace.People()) } else act("tab", "chat")
            in SiteBars.WORK -> { bars?.expect(where, sectionTitle(where)); section("/$where") }
            else -> if (active() || bars?.now?.tabs != "circle") { bars?.expect(where, sectionTitle(where)); section("/?place=$where") } else act("tab", where)
        }
    }
    /** The page under the chats goes back to its own chat, so that its panels can open there. */
    private fun follow(path: String) {
        val url = Uri.parse(activity.web?.url ?: return)
        if (url.path == "/" && url.getQueryParameter("place") == null && path == "/") return
        passing = true
        try { activity.navigateTo(Uri.parse(MainActivity.HOME + path.removePrefix("/"))) } finally { passing = false }
    }
    private fun act(name: String, value: String = "") {
        val detail = JSONObject().put("name", name).put("value", value)
        activity.web?.takeIf { NativeUrlPolicy.isTrusted(it.url) }?.evaluateJavascript("window.dispatchEvent(new CustomEvent('vv-native-act',{detail:$detail}))", null)
    }
    /** A panel of the page: settings, the profile, the search, a call. Over the chats it opens for a while, then the chat comes back. */
    private fun page(name: String) {
        if (!active()) { act(name); return }
        val url = Uri.parse(activity.web?.url ?: "")
        // The search, a call and the jobs belong to the page with the models; the account panels are everywhere.
        val chat = desk.ai.chatId
        val home = name == "call" || name == "jobs" || name == "chat-settings" || name == "search" && url.path != "/"
        val ready = !home || url.path == "/" && url.getQueryParameter("place") == null && (name != "call" || chat == null || url.getQueryParameter("chat") == chat)
        if (!ready) follow(if (chat != null) "/?chat=$chat" else "/")
        activity.ui.postDelayed({
            if (closed) return@postDelayed
            peek = 1
            peekFrom = activity.web?.url.orEmpty()
            hide()
            leftAt = 0
            free()
            act(name)
            endPeek(6_000)
        }, if (ready) 0L else 700L)
    }
    private fun endPeek(after: Long) {
        peekEnd?.let(activity.ui::removeCallbacks)
        peekEnd = Runnable {
            if (peek == 0 || bars?.now?.cover == true && peek == 2) return@Runnable
            val here = activity.web?.url.orEmpty()
            peek = 0
            // The search may have led to another section: then the page stays.
            if (usable() && (here == peekFrom || chatPlace(here) != null)) wake() else free()
        }.also { activity.ui.postDelayed(it, after) }
    }
    private fun endPeekNow() { peekEnd?.let(activity.ui::removeCallbacks); peek = 0 }

    /** The page moved to an address. The chats take the ones they can show. */
    fun route(address: String?) {
        val place = chatPlace(address)
        if (peek > 0) { if (address == peekFrom || place == null || !usable()) return; endPeekNow(); show(place); return }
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
        wake()
    }
    private fun wake() {
        view.visibility = View.VISIBLE
        view.bringToFront()
        desk.visible = activity.resumed
        desk.sheet = ""
        free()
        activity.chatsShown(true)
        syncTheme()
    }
    fun hide() {
        if (!active()) return
        leftAt = System.currentTimeMillis()
        view.visibility = View.GONE
        desk.visible = false
        desk.sheet = ""
        free()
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
    fun keyboard(on: Boolean) { if (desk.keyboard != on) { desk.keyboard = on; free() } }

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
    fun barColor(): Int = android.graphics.Color.rgb((desk.palette.bg.red * 255).toInt(), (desk.palette.bg.green * 255).toInt(), (desk.palette.bg.blue * 255).toInt())

    private fun askMicrophone(answer: (Boolean) -> Unit) {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { answer(true); return }
        microphone = answer
        permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    private fun askCamera(answer: (Boolean) -> Unit) {
        if (listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) { answer(true); return }
        camera = answer
        cameraPermission.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }
    /** A file of the site, opened over it. The account goes only to the site itself. */
    fun look(address: String, name: String) {
        if (closed || !NativeUrlPolicy.isTrusted(address) || docKind(name) == null) return
        desk.scope.launch {
            val file = File(ChatFiles.folder(activity, "in"), "site-" + System.nanoTime())
            try { backend.fetch(address, file); Viewer.open(activity, name, listOf(name to file)) } catch (error: WireError) { activity.toast(error.message.orEmpty()) } finally { file.delete() }
        }
    }
    fun close() { closed = true; endPeekNow(); bars?.close(); bars = null; desk.close(); view.disposeComposition(); root.removeView(view) }

    companion object { fun viewable(name: String) = Viewer.can(name); private const val PREF = "nativeChats"; private const val TOKENS = "chatTokens"; private const val ADMIN = "circleAdmin" }
}
