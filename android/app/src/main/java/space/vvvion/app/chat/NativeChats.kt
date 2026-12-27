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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** The state of both chats and what is on the screen. Knows nothing of the activity, so the device preview can use it too. */
internal class ChatDesk(context: Context, val wire: ChatWire, val pictures: ImageLoader?) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val people = PeopleStore(scope, wire, context)
    val ai = AiStore(scope, wire, context)
    val feed = FeedStore(scope, wire, context)
    val account = AccountStore(scope, wire, context)
    val voice = VoicePlayback(scope)
    val speaker = Speaker(scope, wire, context)
    val doors = AiDoors()
    val door = Door(wire)
    val agentTalk = AgentStore(scope, wire, context)
    /** The tab of the list of chats. */
    var peopleTab by mutableStateOf("all")
    val storage = StorageStore(scope, wire, context)
    /** VVVion Agent is open: the news of the service and the support. */
    var agent by mutableStateOf(false)
    val works = ProjectsStore(scope, wire, context)
    val search = SearchStore(scope, wire, context)
    /** The next change of place is not animated: the whole native part comes over a page. */
    var calm by mutableStateOf(false)
    /** "ai", "people", "feed", "services", "disk" or "projects". */
    var place by mutableStateOf("ai")
    var palette by mutableStateOf(ChatPalette.Dark)
    var keyboard by mutableStateOf(false)
    var visible by mutableStateOf(false)
    /** The native part is on the screen and not the page. */
    var shown by mutableStateOf(false)
    /** The sheet of the menus that is open: "more", "account" or none. */
    var sheet by mutableStateOf("")
    var admin by mutableStateOf(false)
    /** The room the small player takes over the lists. */
    var dock by mutableStateOf(0.dp)
    /** The menu at the bottom is on this screen. */
    val menu get() = !rail && (place == "ai" || place == "people" && people.open == null && !agent || place == "feed" && feed.thread == null || place == "services" || place == "projects" || place == "disk" && storage.chosen.isEmpty())
    /** The big screen: one menu at the left edge for everything. */
    var rail by mutableStateOf(false)

    fun back(): Boolean = when {
        place == "ai" -> doors.closeList?.invoke() == true
        place == "disk" -> { if (!storage.back()) place = "ai"; true }
        place == "feed" -> { if (feed.thread != null) feed.close() else place = "ai"; true }
        agent -> { if (agentTalk.open != null) agentTalk.close() else agent = false; true }
        people.open != null -> { voice.stop(); people.close(); true }
        else -> { place = "ai"; true }
    }
    fun close() { voice.stop(); speaker.stop(); people.stop(); scope.cancel() }
}

@Composable
internal fun ChatRoot(desk: ChatDesk, host: ChatHost, menus: Menus) {
    ChatTheme(desk.palette, desk.pictures, desk.wire) {
        CompositionLocalProvider(LocalHost provides host, LocalVoice provides desk.voice, LocalSpeaker provides desk.speaker, LocalShown provides desk.visible, LocalRail provides desk.rail, LocalDock provides desk.dock) {
            val p = LocalPalette.current
            LaunchedEffect(desk.visible) { desk.people.watch(desk.visible && !desk.ai.guest); desk.ai.watch(desk.visible); if (desk.visible) desk.ai.start() else { desk.voice.stop(); desk.speaker.stop() } }
            LaunchedEffect(desk.visible, desk.people.open) { desk.people.open?.watch(desk.visible) }
            BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().tapBuzz(androidx.compose.ui.platform.LocalContext.current).background(p.bg)) {
                val pair = twoPanes(desk.rail, maxWidth.value)
                val listWidth = if (maxWidth >= 900.dp) 380.dp else 300.dp
                val room = desk.people.open
                val thread = desk.feed.thread
                val unread = desk.people.rooms.orEmpty().sumOf { it.unread } + desk.people.requests.size
                val stage = when {
                    desk.place == "ai" -> Stage("ai", 0)
                    desk.place == "projects" -> Stage("projects", 0, 1)
                    desk.place == "disk" -> Stage("disk", 0, 2)
                    desk.place == "feed" -> if (thread != null) Stage("post:$thread", 2, 2) else Stage("feed", 1, 2)
                    desk.place == "services" -> Stage("services", 1, 3)
                    desk.agent -> Stage("agent", 2, 1)
                    room != null && !pair -> Stage("room:" + room.room.id, 2, 1, room)
                    else -> Stage("chats", 1, 1)
                }
                Stages(stage, desk.calm) { now ->
                    when {
                        now.key == "ai" -> AiScreen(desk.ai, desk.doors, menus, unread) {
                            if (desk.keyboard || desk.rail) Spacer(Modifier.height(10.dp)) else Column(Modifier.padding(top = 8.dp, bottom = 12.dp)) { Spacer(Modifier.height(desk.dock)); WorkMenu("chat", quickDeeds(desk, menus)) { if (it != "chat") menus.go(it) } }
                        }
                        now.key == "disk" -> Reading(!desk.rail) { StorageScreen(desk.storage, if (desk.rail || desk.keyboard) 16.dp else 96.dp + desk.dock) }
                        now.key == "projects" -> ProjectsScreen(desk.works, if (desk.rail || desk.keyboard) 16.dp else 96.dp + desk.dock)
                        now.room != null -> RoomScreen(desk.people, now.room) { desk.back() }
                        now.key == "agent" -> Reading { AgentScreen(desk.agentTalk) { desk.back() } }
                        now.key.startsWith("post:") -> Reading { TalkScreen(desk.feed, desk.people, now.key.removePrefix("post:")) { desk.back() } }
                        now.key == "chats" && pair -> Row(Modifier.fillMaxSize()) {
                            Column(Modifier.width(listWidth).fillMaxHeight()) {
                                SectionHeader(sectionTitle("chat"), "home", desk.people.me, menus) { desk.sheet = "account" }
                                PeopleScreen(desk.people, desk.keyboard, desk.agentTalk, desk.peopleTab, { desk.peopleTab = it }, { desk.agent = true }, { desk.ai.fresh(); desk.place = "ai" }) { desk.place = "ai" }
                            }
                            Box(Modifier.width(1.dp).fillMaxHeight().background(p.hair))
                            // Another talk takes the same place: the list beside it does not move.
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                if (room == null) Hint(tr("Выберите чат", "Choose a chat", "Чатты таңдаңыз"), tr("Переписка откроется здесь, список останется рядом.", "It opens here, the list stays beside it.", "Хат алмасу осында ашылады, тізім қасында қалады."), Modifier.align(Alignment.Center))
                                else CompositionLocalProvider(LocalPanes provides true) { androidx.compose.runtime.key(room.room.id) { RoomScreen(desk.people, room) { desk.back() } } }
                            }
                        }
                        now.key == "services" -> Reading(false) {
                            SectionHeader(sectionTitle("services"), "home", desk.people.me, menus) { desk.sheet = "account" }
                            ServicesScreen(desk.search, if (desk.rail) 16.dp else 82.dp + desk.dock) { host.open(DesktopQrProtocol.ORIGIN + it.path) }
                        }
                        else -> Reading(now.key == "feed") {
                            val feed = now.key == "feed"
                            SectionHeader(sectionTitle(if (feed) "feed" else "chat"), "home", desk.people.me, menus) { desk.sheet = "account" }
                            if (feed) FeedScreen(desk.feed, desk.people, desk.keyboard) else PeopleScreen(desk.people, desk.keyboard, desk.agentTalk, desk.peopleTab, { desk.peopleTab = it }, { desk.agent = true }, { desk.ai.fresh(); desk.place = "ai" }) { desk.place = "ai" }
                        }
                    }
                }
                val rise = if (desk.calm) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.slideInVertically(Motion.firm()) { it } + androidx.compose.animation.fadeIn()
                val sink = if (desk.calm) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.slideOutVertically(Motion.firm()) { it } + androidx.compose.animation.fadeOut()
                androidx.compose.animation.AnimatedVisibility((desk.place == "disk" || desk.place == "projects") && desk.menu && !desk.keyboard, Modifier.align(Alignment.BottomCenter), enter = rise, exit = sink) {
                    Box(Modifier.padding(bottom = 12.dp)) { WorkMenu(desk.place, quickDeeds(desk, menus)) { if (it != desk.place) menus.go(if (it == "chat") "ai" else it) } }
                }
                val tab = when (desk.place) { "feed", "services" -> desk.place; else -> "chat" }
                androidx.compose.animation.AnimatedVisibility(stage.depth == 1 && !desk.keyboard && !desk.rail, Modifier.align(Alignment.BottomCenter), enter = rise, exit = sink) {
                    Box(Modifier.padding(bottom = 12.dp)) { CircleMenu(tab, unread, { desk.sheet = "more" }, quickDeeds(desk, menus)) { if (it == tab && it != "services") desk.feed.toTop++ else if (it != tab) menus.go(it) } }
                }
            }
            if (desk.visible) MenuSheets(desk, menus)
        }
    }
}

/** Text of a feed is not stretched over a wide screen: it stands in the middle in a readable measure. */
@Composable
private fun Reading(narrow: Boolean = true, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().background(LocalPalette.current.bg), Alignment.TopCenter) { Column((if (narrow) Modifier.widthIn(max = 760.dp) else Modifier).fillMaxSize(), content = content) }

/**
 * The native chats over the site part of the app. The page keeps the account and the other sections; the chats of people and of the
 * models are drawn here and talk to backend.vvvion.space. Without an account, or with a server that has no such chats yet, the page shows.
 */
internal class NativeChats(private val activity: MainActivity, private val root: FrameLayout) {
    private val prefs = activity.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val backend = BackendWire(activity)
    private val loader = ImageLoader.Builder(activity).okHttpClient(backend.pictures).components { add(SvgDecoder.Factory()) }
        .diskCache { DiskCache.Builder().directory(File(activity.cacheDir, "chat-pictures")).maxSizeBytes(80L * 1024 * 1024).build() }.respectCacheHeaders(false).crossfade(true).build()
    /** Another account is another desk: nothing of the previous person stays on it. */
    private var desk by mutableStateOf(ChatDesk(activity, backend, loader))
    private var who = backend.who()
    private var place: FrameLayout? = null
    private var picked: ((List<Uri>) -> Unit)? = null
    private var microphone: ((Boolean) -> Unit)? = null
    private val photos = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { picked?.invoke(it); picked = null }
    private val files = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked?.invoke(it); picked = null }
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> if (!allowed) activity.toast(tr("Без микрофона голос не записать", "Recording needs the microphone", "Микрофонсыз дауыс жазылмайды")); microphone = null }
    private var camera: ((Boolean) -> Unit)? = null
    private var photo: ((File?) -> Unit)? = null
    private val photoEditor = activity.registerForActivityResult(PhotoContract()) { photo?.invoke(it); photo = null }
    private fun edit(file: File, face: Boolean, back: (File?) -> Unit) { photo = back; photoEditor.launch(PhotoTask(file, face)) }
    private val cameraPermission = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val all = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!all) activity.toast(tr("Для видеосообщения нужны камера и микрофон", "A video message needs the camera and the microphone", "Бейнехабарға камера мен микрофон керек"))
        camera?.invoke(all); camera = null
    }
    private val view = ComposeView(activity)
    private val rail = ComposeView(activity)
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

    private val menus = Menus(::go, ::page, { AppSettings.show(activity) }, { activity.vpnScreen.show() }, { desk.sheet = "account" }, ::ask, ::pageLook, { agent("support") }, { activity.startActivity(android.content.Intent(activity, DesktopQrActivity::class.java)) })

    private val doors = ChatHost(::open, { back -> picked = back; launchPicker { files.launch(arrayOf("*/*")) } }, { back -> picked = back; launchPicker { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } }, ::askMicrophone, ::askCamera, ::look, { AppSettings.show(activity) }, { activity.vpnScreen.show() }, ::edit, ::allowNotices, { room, video -> CallCenter.dial(activity, room.id, room.peerId.orEmpty(), room.title, room.image, video) },
        play = { songs, at -> music.store.play(songs, at.coerceAtLeast(0)) }, download = ::download, askAi = { files -> show(ChatPlace.Ai()); desk.ai.fresh(); desk.ai.picked = files }, talk = { chat, text, files -> show(ChatPlace.Ai(chat.ifEmpty { null })); if (chat.isEmpty()) desk.ai.fresh(); desk.ai.draft = text; desk.ai.picked = files })
    /** A file of the site goes to the phone with a notification of its progress; the account goes only to the site itself. */
    private fun download(address: String, name: String, mime: String) { if (!closed) Downloads.current?.onDownloadStart(address, activity.web?.settings?.userAgentString, "attachment; filename*=UTF-8''" + Uri.encode(name), mime, 0) }
    /** The question of Android, or its settings when it does not ask any more. */
    private fun allowNotices() { if (android.os.Build.VERSION.SDK_INT >= 33 && activity.canAskNotifications()) activity.askNotifications(true) else AppSettings.openChannels(activity) }
    /** The news of the service and the support, from any screen. */
    private fun agent(tab: String) { if (!usable()) { act("support"); return }; desk.agentTalk.tab = tab; show(ChatPlace.People(AGENT_ROOM)) }
    /** Something the page does for the app. It may be behind the chats; it still hears. */
    private fun ask(name: String, value: String) {
        if (name == "lang") { ownLang = value; prefs.edit().putString(LANG, value).apply(); if (android.os.Build.VERSION.SDK_INT >= 33) try { activity.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales = android.os.LocaleList.forLanguageTags(value) } catch (_: RuntimeException) { } }
        act(name, value)
        if (name == "theme") for (after in listOf(250L, 900L)) activity.ui.postDelayed({ if (!closed) syncTheme() }, after)
        if (name == "web-login") { webLogin = true; section("/login") }
        if (name == "signed-in") { syncWho(); activity.navigateTo(Uri.parse(MainActivity.HOME)); activity.web?.reload() }
        if (name == "sign-out" || name == "signed-out") {
            desk.sheet = ""
            // The page ends its session itself; if it could not, the app does.
            for (after in listOf(700L, 1_600L)) activity.ui.postDelayed({ if (!closed) syncWho() }, after)
            activity.ui.postDelayed({ if (!closed && backend.signedIn()) desk.scope.launch { desk.door.leave(); syncWho(); activity.web?.loadUrl(MainActivity.HOME) } }, 2_600)
        }
    }
    private fun pageLook(back: (PageLook) -> Unit) {
        activity.web?.takeIf { NativeUrlPolicy.isTrusted(it.url) }?.evaluateJavascript("(function(){try{var r=document.documentElement;return (localStorage.getItem('yaronetic.theme.auto')==='1'?'system':r.classList.contains('light')?'light':'dark')+':'+(r.dataset.paper||'plain')}catch(e){return ''}})()") { raw ->
            val parts = raw.orEmpty().trim('"').split(':')
            if (parts.size == 2 && parts[1].isNotEmpty()) back(PageLook(parts[0], parts[1]))
        }
    }

    private var webLogin = false
    /** Someone signed in or out, here or on the page. */
    private fun syncWho() {
        val now = backend.who()
        // The mail code of a new account is still being typed: the screen stays until it is done.
        if (closed || now == who || now.isNotEmpty() && desk.sheet == "login") return
        val before = desk
        val changed = who.isEmpty() || now.isEmpty() || before.people.me != null
        who = now
        if (!changed) return
        webLogin = false
        prefs.edit().putBoolean(ADMIN, false).apply()
        val next = ChatDesk(activity, backend, loader)
        next.palette = before.palette; next.keyboard = before.keyboard; next.rail = before.rail; next.shown = before.shown; next.visible = before.visible
        desk = next
        dress()
        before.search.wipe()
        before.close()
        place?.let(::attach)
        music.signed()
        Widgets.onSessionMaybeChanged(activity)
        if (Widgets.hasSession()) Widgets.refreshAccountNow(activity)
        CallCenter.listen(activity, activity.resumed && now.isNotEmpty())
        NoticeLine.settle(activity)
        if (now.isNotEmpty()) activity.ui.postDelayed({ if (!closed) activity.askNotifications(false) }, 1_500)
        if (now.isEmpty() && usable()) show(ChatPlace.Ai()) else free()
    }
    private fun dress() {
        desk.account.tell = { name -> ask(name, ""); if (name == "refresh") desk.scope.launch { desk.people.refresh() } }
        desk.admin = prefs.getBoolean(ADMIN, false)
    }

    init {
        ownLang = prefs.getString(LANG, "").orEmpty()
        dress()
        desk.palette = ChatPalette.parse(prefs.getString(TOKENS, null), activity.themeLight)
        view.visibility = View.GONE
        view.setContent { androidx.compose.runtime.key(desk) {
            LaunchedEffect(desk.people.missing) { if (desk.people.missing) hide() }
            // A server without the feed for the app: the page of the site has it.
            LaunchedEffect(desk.feed.missing) { if (desk.feed.missing && desk.place == "feed" && active()) { desk.place = "people"; travel("feed") } }
            LaunchedEffect(desk.works.missing) { if (desk.works.missing && desk.place == "projects" && active()) { desk.place = "ai"; travel("projects") } }
            LaunchedEffect(desk.search.missing) { if (desk.search.missing) {
                if (finder.opened) { finder.close(); page("search") }
                if (desk.place == "services" && active()) { desk.place = "people"; travel("services") }
            } }
            LaunchedEffect(desk.menu, desk.keyboard) { free() }
            ChatRoot(desk, doors, menus)
        } }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        rail.visibility = View.GONE
        rail.setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { Box(Modifier.tapBuzz(activity)) {
            val here = if (desk.shown) when (desk.place) { "people" -> "chat"; else -> desk.place } else bars?.section.orEmpty()
            Rail(here, desk.people.rooms.orEmpty().sumOf { it.unread } + desk.people.requests.size, desk.people.me, desk.admin, { page("search") }, { desk.sheet = "more" }, { desk.sheet = "account" }) { id ->
                if (id != here) { go(id) } else if (id == "feed") desk.feed.toTop++ else if (id == "chat") desk.people.close()
            }
        } } }
        root.addView(rail, FrameLayout.LayoutParams((RAIL_DP * activity.resources.displayMetrics.density).toInt(), -1, android.view.Gravity.START))
        root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ -> if (right - left != oldRight - oldLeft) root.post { if (!closed) fitRail() } }
        Thread({ ChatFiles.tidy(activity.applicationContext) }, "vv-chat-tidy").start()
    }
    /** The player of the app: it plays and shows without the page. */
    val music = MusicLayer(activity, root, { desk }, ::free)
    private val finder = SearchLayer(activity, root, { desk }, doors, { music.store }, ::visit) { free() }
    init { music.start(); Banners.attach(activity) { desk } }
    private fun settleMusic() {
        val now = bars?.now
        val quiet = closed || desk.keyboard || activity.loaderVisible || activity.offlineVisible || activity.splashHeld || activity.customView != null
        val chats = active()
        val menu = chats && desk.menu
        val low = when { quiet -> null; finder.opened -> 2; chats -> if (menu) 81 else 2; now?.full == true || now?.cover == true || peek > 0 -> null; else -> ((now?.mini ?: now?.low?.takeIf { now.tabs.isNotEmpty() && !desk.rail }?.plus(74) ?: 12) - 6).coerceAtLeast(0) }
        music.settle(low, if (rail.visibility == View.VISIBLE) rail.layoutParams.width else 0)
        desk.dock = if (music.shown && menu) MINI_DP.dp else 0.dp
        val margin = if (music.shown && chats && !menu && !finder.opened) (MINI_DP * activity.resources.displayMetrics.density).toInt() else 0
        (view.layoutParams as FrameLayout.LayoutParams).let { if (it.bottomMargin != margin) { it.bottomMargin = margin; view.layoutParams = it } }
    }
    fun playerOpen() = music.opened
    fun showPlayer(whole: Boolean) = if (whole) music.open() else music.fold()
    fun insets(left: Int, top: Int, right: Int, bottom: Int) = music.insets(left, top, right, bottom)

    private inline fun launchPicker(start: () -> Unit) = try { start() } catch (_: android.content.ActivityNotFoundException) { picked = null; activity.toast(tr("Выбор файлов недоступен", "The file picker is unavailable", "Файл таңдау қолжетімсіз")) }

    /** Read by the page from another thread. */
    @Volatile var railOn = false; private set
    /** The menu of a big screen comes, goes and moves everything else aside. */
    private fun fitRail() {
        val metrics = activity.resources.displayMetrics
        val width = (root.width - root.paddingLeft - root.paddingRight).takeIf { it > 0 } ?: metrics.widthPixels
        val on = railFits(activity.isTablet, (width / metrics.density).toInt()) && usable()
        val wide = (RAIL_DP * metrics.density).toInt()
        if (on != railOn) {
            railOn = on
            desk.rail = on
            activity.web?.takeIf { NativeUrlPolicy.isTrusted(it.url) }?.evaluateJavascript("document.documentElement.classList.toggle('vv-native-rail',$on)", null)
            bars?.place()
        }
        // The player, a film or a book has the whole screen, the menu too steps aside.
        val beside = on && !(!active() && bars?.now?.full == true)
        rail.visibility = if (beside && !activity.loaderVisible && !activity.offlineVisible) View.VISIBLE else View.GONE
        rail.layoutParams.takeIf { it.width != wide }?.let { it.width = wide; rail.layoutParams = it }
        for (part in listOfNotNull(view, finder.view, activity.nativeShell?.view)) {
            val box = part.layoutParams as? FrameLayout.LayoutParams ?: continue
            val margin = if (beside) wide else 0
            if (box.leftMargin != margin) { box.leftMargin = margin; part.layoutParams = box }
        }
    }

    fun enabled() = prefs.getBoolean(PREF, true)
    fun setEnabled(on: Boolean) { prefs.edit().putBoolean(PREF, on).apply(); if (!on) hide() else { pageWanted = false; route(activity.web?.url) } }
    private fun usable() = !closed && enabled() && !desk.people.missing
    fun active() = view.visibility == View.VISIBLE && !leaving
    /** The native part fades away over the page. */
    private var leaving = false
    /** It comes over the page and does not cover it whole yet: the page is still seen under it. */
    private var coming = false
    fun covers() = active() && !coming

    /** The page exists: its own header and menu are drawn by the app from now on. */
    fun attach(host: FrameLayout) { place = host; bars?.close(); bars = SiteBars(activity, host, desk, menus, doors); free() }
    fun pageStarted() { bars?.update(null) }
    /** The page told what its header and menu show. */
    fun pageBars(text: String?) {
        val now = PageBars.parse(text)
        if (now != null && now.tabs == "circle" && now.admin != desk.admin) { desk.admin = now.admin; prefs.edit().putBoolean(ADMIN, now.admin).apply() }
        bars?.update(now)
        syncWho()
        fitRail()
        if (peek > 0) {
            if (now?.cover == true) { peek = 2; peekEnd?.let(activity.ui::removeCallbacks) } else if (peek == 2) endPeek(350)
        }
    }
    private fun free() {
        desk.shown = active()
        fitRail()
        val clear = !closed && peek != 1 && !desk.keyboard && !activity.loaderVisible && !activity.offlineVisible
        val on = clear && !active()
        bars?.free = clear && !covers()
        bars?.sheets = on
        settleMusic()
        if (on && desk.people.me == null && backend.signedIn()) desk.scope.launch { desk.people.refresh() }
    }
    fun sounds() { desk.sheet = "sounds" }
    /** Called when the loader, the offline screen or a full-screen video comes or goes. */
    fun refreshBars() = free()

    /** A button of a menu. The chats open here, everything else is a section of the page. */
    private fun go(where: String) {
        when (where) {
            "ai", "home" -> if (usable()) { pageWanted = false; endPeekNow(); show(ChatPlace.Ai()); followPage("/") } else if (where == "home") act("back") else section("/")
            "service" -> { act("back"); if (usable() && !desk.search.missing && bars?.now?.tab == "services") show(ChatPlace.Services) }
            "feed" -> if (usable() && !desk.feed.missing) { pageWanted = false; endPeekNow(); show(ChatPlace.Feed()) } else travel("feed")
            "disk" -> if (usable()) { pageWanted = false; endPeekNow(); show(ChatPlace.Storage) } else travel("disk")
            "projects" -> if (usable() && !desk.works.missing) { pageWanted = false; endPeekNow(); show(ChatPlace.Projects()) } else travel("projects")
            "services" -> if (usable() && !desk.search.missing) { pageWanted = false; endPeekNow(); show(ChatPlace.Services) } else travel("services")
            "chat" -> if (usable()) { pageWanted = false; endPeekNow(); desk.people.close(); desk.agent = false; show(ChatPlace.People()) } else act("tab", "chat")
            else -> travel(where)
        }
    }
    /** A section that is a page of the site. The header and the menu change at once and stay in their places; the page is shown when it is there. */
    private fun travel(where: String) {
        val inside = !active() && bars?.now?.tabs == "circle" && where !in SiteBars.WORK
        val same = !active() && bars?.now?.let { it.tab == where && it.back != "service" } == true
        if (same) { if (bars?.covered != true) act("tab", where); return }
        bars?.expect(where, sectionTitle(where))
        bars?.cover(active()) { it.tab == where && it.back != "service" }
        if (inside) act("tab", where) else section(if (where in SiteBars.WORK) "/$where" else "/?place=$where")
    }
    /** The page under the chats goes back to its own chat, so that its panels can open there. */
    private fun followPage(path: String) {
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
        if (name == "search" && usable() && !desk.search.missing) { finder.open(); return }
        if (!active()) { act(name); return }
        val url = Uri.parse(activity.web?.url ?: "")
        // The search, a call and the jobs belong to the page with the models; the account panels are everywhere.
        val chat = desk.ai.chatId
        val home = name == "call" || name == "jobs" || name == "chat-settings" || name == "search" && url.path != "/"
        val ready = !home || url.path == "/" && url.getQueryParameter("place") == null && (name != "call" || chat == null || url.getQueryParameter("chat") == chat)
        if (!ready) followPage(if (chat != null) "/?chat=$chat" else "/")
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
            if (usable() && (here == peekFrom || placeOf(here) != null)) wake() else free()
        }.also { activity.ui.postDelayed(it, after) }
    }
    private fun endPeekNow() { peekEnd?.let(activity.ui::removeCallbacks); peek = 0 }

    /** The person looks at this very chat now. */
    fun sees(url: String): Boolean {
        if (!active()) return false
        return when (val at = chatPlace(DesktopQrProtocol.ORIGIN + url)) { is ChatPlace.People -> if (at.roomId == AGENT_ROOM) desk.agent && desk.place == "people" else desk.place == "people" && !desk.agent && at.roomId != null && desk.people.open?.room?.id == at.roomId; is ChatPlace.Ai -> desk.place == "ai" && at.chatId != null && desk.ai.chatId == at.chatId; else -> false }
    }
    /** A notice was tapped. */
    fun follow(url: String) { music.fold(); open(DesktopQrProtocol.ORIGIN + url.ifEmpty { "/" }) }

    /** From the loupe: a section, a panel or any other address. */
    private fun visit(path: String) {
        val uri = Uri.parse(path)
        when {
            path == "act:settings" -> desk.sheet = "settings"
            path == "act:support" -> agent("support")
            path == "/" -> go("ai")
            uri.path == "/" && uri.queryParameterNames == setOf("place") -> go(uri.getQueryParameter("place").orEmpty())
            uri.query == null && path.removePrefix("/") in SiteBars.WORK -> go(path.removePrefix("/"))
            path.startsWith("/") -> open(DesktopQrProtocol.ORIGIN + path)
        }
    }

    /** The page moved to an address. The chats take the ones they can show. */
    fun route(address: String?) {
        syncWho()
        if (!backend.signedIn() && !webLogin && enabled() && address?.removePrefix("https://vvvion.space")?.substringBefore('?') == "/login") { show(ChatPlace.Ai()); desk.sheet = "login"; return }
        val place = placeOf(address)
        if (peek > 0) { if (address == peekFrom || place == null || !usable()) return; endPeekNow(); show(place); return }
        if (place == null) { pageWanted = false; if (active() && address != null && address != "about:blank") hide(); return }
        if (pageWanted || !usable() || System.currentTimeMillis() - leftAt < 1_500) return
        // While the chats are open they decide themselves what to show; the page below only follows.
        if (!active()) show(place)
    }
    /** A notification, a widget or a link. True: shown here, the page is left alone. */
    fun open(address: Uri?): Boolean {
        if (passing) return false
        val place = placeOf(address?.toString()) ?: run { hide(); return false }
        if (!usable()) return false
        pageWanted = false
        show(place)
        return true
    }
    /** At the start: the chats do not wait for the page to load. */
    fun atStart(address: String?): Boolean {
        val place = placeOf(address) ?: return false
        if (!usable()) return false
        show(place)
        return true
    }
    private fun show(wanted: ChatPlace) {
        // People and their feed need an account: the chat opens and offers the way in.
        val stranger = wanted !is ChatPlace.Ai && !backend.signedIn()
        val place = if (stranger) ChatPlace.Ai() else wanted
        finder.close()
        if (!active()) { desk.calm = true; activity.ui.postDelayed({ desk.calm = false }, 320) }
        when (place) {
            is ChatPlace.Ai -> { desk.place = "ai"; place.chatId?.let { desk.ai.open(it) } }
            is ChatPlace.Storage -> desk.place = "disk"
            is ChatPlace.Projects -> { desk.place = "projects"; desk.works.wanted = place.item }
            is ChatPlace.Services -> desk.place = "services"
            is ChatPlace.Feed -> { desk.place = "feed"; if (place.postId != null) desk.feed.open(place.postId) else desk.feed.close() }
            is ChatPlace.People -> { desk.place = "people"; desk.agent = place.roomId == AGENT_ROOM; place.roomId?.takeIf { it != AGENT_ROOM }?.let { AppNotifier.cancel(activity, "msg:$it"); desk.people.show(it) } }
        }
        desk.keyboard = false
        wake()
        if (stranger) desk.sheet = "login"
    }
    /** An address the native part shows now. The feed needs a server that has it. */
    private fun placeOf(address: String?) = chatPlace(address)?.takeIf { !(it is ChatPlace.Feed && desk.feed.missing || it is ChatPlace.Projects && desk.works.missing || it is ChatPlace.Services && desk.search.missing) }
    private fun wake() {
        // Over a page of the site the native part does not jump in: it fades over it. The header and the menu of both stand in the same places,
        // so nothing slides, and the page stays under it until it is covered whole.
        val soft = !active() && activity.resumed && activity.animationsOn()
        view.animate().cancel()
        if (soft) {
            if (!leaving) view.alpha = 0f
            coming = true
            view.animate().alpha(1f).setStartDelay(0).setDuration(180).setInterpolator(android.view.animation.DecelerateInterpolator(1.3f)).withEndAction { settle() }.start()
        } else view.alpha = 1f
        leaving = false
        view.visibility = View.VISIBLE
        view.bringToFront()
        music.raise()
        desk.visible = activity.resumed
        desk.sheet = ""
        free()
        activity.chatsShown(true)
        if (!soft) settle()
        syncTheme()
    }
    private fun settle() {
        coming = false
        if (!active()) return
        bars?.drop()
        free()
        activity.chatsShown(true)
    }
    /** The page is shown under the native part first, then the native part fades away: there is no empty frame between them. */
    fun hide() {
        if (!active()) return
        leftAt = System.currentTimeMillis()
        view.animate().cancel()
        coming = false
        if (activity.resumed && activity.animationsOn()) {
            leaving = true
            view.animate().alpha(0f).setDuration(170).setStartDelay(30).setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).withEndAction { leaving = false; view.visibility = View.GONE; view.alpha = 1f; view.animate().setStartDelay(0) }.start()
        } else { view.alpha = 1f; view.visibility = View.GONE }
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
        val service = uri.getQueryParameter("svc")?.takeIf { uri.path == "/" && uri.getQueryParameter("place") == "services" }
        if (service != null) {
            bars?.expect("services", desk.search.services?.firstOrNull { it.id == service }?.title ?: sectionTitle("services"), "service")
            bars?.cover(active()) { it.tab == "services" && it.back == "service" }
        } else if (active()) { bars?.blank(); bars?.cover(true, 600) { false } }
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
        if (music.back() || finder.back()) return true
        if (!active()) return false
        if (!desk.back()) activity.moveTaskToBack(true)
        return true
    }
    fun resumed(on: Boolean) { if (on) fitRail(); CallCenter.listen(activity, on && backend.signedIn()); if (on) syncWho(); NoticeLine.front(activity, on); desk.visible = on && active() }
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
    /** A site of the disk: every file of it goes to one folder, then its first page opens. */
    fun lookSite(name: String, entry: String, files: List<Pair<String, String>>) {
        if (closed || files.isEmpty() || files.size > DOC_FILES || files.any { !NativeUrlPolicy.isTrusted(it.second) }) return
        activity.toast(tr("Открываю сайт…", "Opening the site…", "Сайт ашылуда…"))
        desk.scope.launch {
            val room = File(ChatFiles.folder(activity, "in"), "site-" + System.nanoTime())
            try {
                val ready = files.mapNotNull { (path, address) -> innerPath(path)?.let { it to address } }
                val here = ready.chunked(4).flatMapIndexed { part, some -> some.mapIndexed { at, (path, address) -> async { File(room, "$part-$at").let { backend.fetch(address, it); path to it } } }.awaitAll() }
                if (here.sumOf { it.second.length() } > DOC_BYTES) throw WireError(413, tr("Сайт больше 80 МБ", "The site exceeds 80 MB", "Сайт 80 МБ-тан үлкен"))
                Viewer.open(activity, name, here, entry.ifEmpty { null })
            } catch (error: WireError) { activity.toast(error.message.orEmpty()) } finally { room.deleteRecursively() }
        }
    }
    /** From the page: the chat is known by its address only. */
    fun call(roomId: String, video: Boolean) { desk.scope.launch {
        if (desk.people.rooms?.any { it.id == roomId } != true) desk.people.refresh()
        desk.people.rooms?.firstOrNull { it.id == roomId && !it.group && !it.saved }?.let { CallCenter.dial(activity, it.id, it.peerId.orEmpty(), it.title, it.image, video) } ?: activity.toast(tr("Чат не найден", "Chat not found", "Чат табылмады"))
    } }
    fun look(address: String, name: String) {
        if (closed || !NativeUrlPolicy.isTrusted(address) || docKind(name) == null) return
        desk.scope.launch {
            val file = File(ChatFiles.folder(activity, "in"), "site-" + System.nanoTime())
            try { backend.fetch(address, file); Viewer.open(activity, name, listOf(name to file)) } catch (error: WireError) { activity.toast(error.message.orEmpty()) } finally { file.delete() }
        }
    }
    fun close() { closed = true; endPeekNow(); bars?.close(); bars = null; Banners.detach(activity); music.close(); desk.close(); finder.dispose(); view.disposeComposition(); root.removeView(view); rail.disposeComposition(); root.removeView(rail) }

    companion object { fun viewable(name: String) = Viewer.can(name); private const val PREF = "nativeChats"; private const val TOKENS = "chatTokens"; private const val ADMIN = "circleAdmin"; private const val LANG = "appLang" }
}
