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
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
    val day = DayStore(scope, wire, context)
    val news = NewsStore(scope, wire, context)
    val calendar = CalendarStore(scope, wire, context)
    val meter = SpeedStore(scope, context)
    val grab = GrabStore(scope, wire, context)
    val api = ApiStore(scope, wire, context)
    val money = MoneyStore(wire, scope, context)
    val pet = PetStore(scope, wire, context)
    init { pet.onLook = ai.setup::dressed; ai.setup.onLook = pet::dress }
    val leisure = LeisureStore(scope, wire, context).apply { games.paid = { scope.launch { money.loadPurse() } } }
    /** The player of the app, once there is one. */
    var music by mutableStateOf<MusicStore?>(null)
    val studio = StudioStore(scope, wire, context)
    val voices = VoiceStore(scope, wire, context)
    /** The next change of place is not animated: the whole native part comes over a page. */
    var calm by mutableStateOf(false)
    /** The way back between the tabs, the pages of the site included. */
    val order = TabOrder()
    private var spot by mutableStateOf("ai")
    /** "ai", "people", "feed", "services", "profile", or inside the services "disk", "projects" and one of [INNER]. */
    var place: String
        get() = spot
        set(value) { spot = value; order.visit(value) }
    /** What stands ready for the next time, without a step in the way back. */
    fun lay(next: String) { spot = next }
    /** Opens a section as it was left. A section of the site is a page, so whoever has the page sets this. */
    var reach: (String) -> Unit = { place = if (it == "chat") "people" else it }
    val unread get() = people.rooms.orEmpty().sumOf { it.unread } + people.requests.size
    var palette by mutableStateOf(ChatPalette.Dark)
    var keyboard by mutableStateOf(false)
    var visible by mutableStateOf(false)
    /** The native part is on the screen and not the page. */
    var shown by mutableStateOf(false)
    /** The sheet over everything that is open: "me", "edit", "settings", "sounds", "rules", "login" or none. */
    private var cover by mutableStateOf("")
    var sheet: String
        get() = cover
        set(value) { cover = value; under = "" }
    /** Where a sheet was opened from: closing it, also with the back button, leads there and not out of everything. */
    private var under = ""
    fun over(next: String, from: String) { cover = next; under = from }
    fun closeSheet() { sheet = under }
    /** Who gets the gift that is being chosen; empty: the username is typed. */
    var giftTo = ""
    var admin by mutableStateOf(false)
    /** The room the small player takes over the lists. */
    var dock by mutableStateOf(0.dp)
    /** The menu at the bottom is on this screen: on every first screen of a tab and on the sections inside "Сервисы". */
    val menu get() = !rail && when (place) { "people" -> people.open == null && !agent; "feed" -> feed.thread == null; "disk" -> storage.chosen.isEmpty(); else -> true }
    /** The big screen: one menu at the left edge for everything. */
    var rail by mutableStateOf(false)

    /** One step: what is open inside the section closes, then the section, then the previous tab comes as it was left. False: the AI is the last. */
    fun back(): Boolean {
        when {
            place == "ai" -> if (doors.closeList?.invoke() == true) return true
            place == "disk" -> if (storage.back()) return true
            place == "feed" -> if (feed.thread != null) { feed.close(); return true }
            place == "people" && agent -> { if (agentTalk.open != null) agentTalk.close() else agent = false; return true }
            place == "people" && people.open != null -> { voice.stop(); people.close(); return true }
        }
        return leave(place)
    }
    fun leave(section: String): Boolean {
        val next = order.leave(section) ?: return false
        reach(next)
        return true
    }
    /** The app has left the screen. Compose does not run its effects any more, so an open chat would go on reading messages nobody sees, and their notifications would be taken away. */
    fun rest() { people.watch(false); people.open?.watch(false); ai.watch(false) }
    fun close() { voice.stop(); speaker.stop(); people.stop(); scope.cancel() }
}

@Composable
internal fun ChatRoot(desk: ChatDesk, host: ChatHost, menus: Menus) {
    ChatTheme(desk.palette, desk.pictures, desk.wire) {
        CompositionLocalProvider(LocalHost provides host, LocalMusic provides desk.music, LocalVoice provides desk.voice, LocalSpeaker provides desk.speaker, LocalShown provides desk.visible, LocalRail provides desk.rail, LocalDock provides desk.dock) {
            val p = LocalPalette.current
            val now = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(desk.visible, desk.ai.running) { if (desk.visible && !desk.ai.running && !desk.ai.guest) AlarmBook.sync(now.applicationContext, desk.wire) }
            LaunchedEffect(desk.visible) { desk.people.watch(desk.visible && !desk.ai.guest); desk.ai.watch(desk.visible); if (desk.visible) desk.ai.start() else { desk.voice.stop(); desk.speaker.stop() } }
            LaunchedEffect(desk.visible, desk.people.open) { desk.people.open?.watch(desk.visible) }
            BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().tapBuzz(androidx.compose.ui.platform.LocalContext.current).background(p.bg)) {
                val pair = twoPanes(desk.rail, maxWidth.value)
                val listWidth = if (maxWidth >= 900.dp) 380.dp else 300.dp
                val room = desk.people.open
                val thread = desk.feed.thread
                val guest = desk.ai.guest
                val low = if (desk.rail || desk.keyboard) 16.dp else menuRoom() + 11.dp + desk.dock
                val stage = when {
                    desk.place == "ai" -> Stage("ai", 0)
                    desk.place == "projects" -> Stage("projects", 1, 3)
                    desk.place == "disk" -> Stage("disk", 1, 3)
                    desk.place == "feed" -> if (thread != null) Stage("post:$thread", 1, 2) else Stage("feed", 0, 2)
                    desk.place == "services" -> Stage("services", 0, 3)
                    desk.place in INNER -> Stage(desk.place, 1, 3)
                    desk.place == "profile" -> Stage("profile", 0, 4)
                    desk.agent -> Stage("agent", 1, 1)
                    room != null && !pair -> Stage("room:" + room.room.id, 1, 1, room)
                    else -> Stage("chats", 0, 1)
                }
                Column(Modifier.fillMaxSize()) { Offline(); Box(Modifier.weight(1f)) { Stages(stage, desk.calm) { now ->
                    when {
                        now.key == "ai" -> AiScreen(desk.ai, desk.doors, menus) { Spacer(Modifier.height(if (desk.keyboard || desk.rail) 10.dp else menuRoom() + desk.dock)) }
                        guest && now.key in GATED -> Reading {
                            SectionHeader(sectionTitle(if (now.key == "chats") "chat" else now.key), menus, up = upOf(now.key.replace("chats", "chat")) != null, find = false)
                            GuestPlace(now.key) { desk.sheet = "login" }
                        }
                        now.key == "disk" -> Reading(!desk.rail) { StorageScreen(desk.storage, low, menus.back) { menus.page("search:files") } }
                        now.key == "projects" -> ProjectsScreen(desk.works, low, menus.back) { menus.page("search:projects") }
                        now.key == "profile" -> Reading { SectionHeader(sectionTitle("profile"), menus, find = !guest) { if (!guest) IsleButton(Lucide.Scan, tr("Войти на компьютере по QR", "Sign in on a computer by QR", "Компьютерде QR арқылы кіру"), menus.computer) }; ProfileScreen(desk, menus, low) }
                        now.room != null -> RoomScreen(desk.people, now.room) { desk.back() }
                        now.key == "agent" -> Reading { AgentScreen(desk.agentTalk) { desk.back() } }
                        now.key.startsWith("post:") -> Reading { TalkScreen(desk.feed, desk.people, now.key.removePrefix("post:")) { desk.back() } }
                        now.key == "chats" && pair -> Row(Modifier.fillMaxSize()) {
                            Column(Modifier.width(listWidth).fillMaxHeight()) {
                                PeopleScreen(desk.people, menus, desk.money, desk.keyboard, desk.agentTalk, desk.peopleTab, { desk.peopleTab = it }, { desk.agent = true }, { desk.ai.fresh(); desk.place = "ai" }) { desk.place = "ai" }
                            }
                            Box(Modifier.width(1.dp).fillMaxHeight().background(p.hair))
                            // Another talk takes the same place: the list beside it does not move.
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                if (room == null) Hint(tr("Выберите чат", "Choose a chat", "Чатты таңдаңыз"), tr("Переписка откроется здесь, список останется рядом.", "It opens here, the list stays beside it.", "Хат алмасу осында ашылады, тізім қасында қалады."), Modifier.align(Alignment.Center))
                                else CompositionLocalProvider(LocalPanes provides true) { androidx.compose.runtime.key(room.room.id) { RoomScreen(desk.people, room) { desk.back() } } }
                            }
                        }
                        now.key == "services" -> Reading(false) {
                            var arranging by remember { mutableStateOf(false) }
                            SectionHeader(sectionTitle("services"), menus, find = !guest) { IsleButton(Lucide.Sliders, tr("Настроить сервисы", "Arrange the services", "Қызметтерді реттеу"), { arranging = true }) }
                            ServicesScreen(desk, menus, low, arranging) { arranging = it }
                        }
                        now.key in INNER -> Reading(now.key != "studio") {
                            SectionHeader(sectionTitle(now.key), menus, up = true, find = !guest)
                            when (now.key) {
                                "studio" -> StudioScreen(desk.studio, low)
                                "voice" -> VoiceScreen(desk.voices, low)
                                "bank" -> WalletScreen(desk.money, menus, low)
                                "shop" -> ShopScreen(desk.money, desk.pet, desk.ai.roles, menus, low, if (guest) ({ desk.sheet = "login" }) else null, { id -> desk.ai.roles.firstOrNull { it.id == id }?.let(desk.ai::play); menus.go("ai") }) { if (it.persona != null) desk.scope.launch { desk.ai.renew() } }
                                "speed" -> SpeedScreen(desk.meter, low)
                                "grab" -> GrabScreen(desk.grab, low)
                                "api" -> ApiScreen(desk.api, low) { menus.go("shop") }
                                "play" -> LeisureScreen(desk.leisure, low)
                                "news" -> NewsScreen(desk.news, low, guest)
                                "calendar" -> CalendarScreen(desk.calendar, low)
                                "alarm" -> AlarmScreen(low)
                                "weather" -> WeatherScreen(desk.day, desk.account.account?.city.orEmpty(), low, guest)
                                else -> RatesScreen(desk.day, low)
                            }
                        }
                        else -> Reading(now.key == "feed") {
                            val feed = now.key == "feed"
                            if (feed) { SectionHeader(sectionTitle("feed"), menus); FeedScreen(desk.feed, desk.people, desk.keyboard) } else PeopleScreen(desk.people, menus, desk.money, desk.keyboard, desk.agentTalk, desk.peopleTab, { desk.peopleTab = it }, { desk.agent = true }, { desk.ai.fresh(); desk.place = "ai" }) { desk.place = "ai" }
                        }
                    }
                } } }
                val rise = if (desk.calm) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.slideInVertically(Motion.firm()) { it } + androidx.compose.animation.fadeIn()
                val sink = if (desk.calm) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.slideOutVertically(Motion.firm()) { it } + androidx.compose.animation.fadeOut()
                // One menu over every section: it stays in its place while the sections change under it, and steps aside for the list of dialogs.
                androidx.compose.animation.AnimatedVisibility(desk.menu && !desk.keyboard && !desk.doors.listOpen, Modifier.align(Alignment.BottomCenter), enter = rise, exit = sink) {
                    // What scrolls dissolves under the menu and is not cut at the edge of the screen.
                    Box(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, desk.palette.bg.copy(alpha = .94f)))).padding(top = 18.dp, bottom = 12.dp), Alignment.Center) { MainMenu(desk.place, desk.unread, quickDeeds(desk, menus)) { menus.tab(it) } }
                }
            }
            // Not [ChatDesk.visible]: while a photo is being chosen the app is paused, and a sheet that leaves loses everything that was done in it.
            if (desk.shown) MenuSheets(desk, menus)
        }
    }
}

/** What needs an account: a guest sees what it is and the way in. */
private val GATED = setOf("chats", "feed", "disk", "projects", "bank", "studio", "voice", "grab", "api", "play", "calendar", "alarm")
/** The sections inside "Сервисы" that the app draws itself, besides the storage and the projects. */
internal val INNER = setOf("bank", "shop", "weather", "fx", "studio", "voice", "speed", "news", "grab", "api", "play", "calendar", "alarm")
/** One line for the whole screen: there is no network, then the sections are read again, then it says so and leaves. */
@Composable
internal fun Offline(on: Boolean = Net.on, back: String = Net.back) {
    val p = LocalPalette.current
    val now = if (!on) "off" else back
    // What was said stays readable while the line folds.
    var said by remember { mutableStateOf(now) }
    if (now.isNotEmpty()) said = now
    val done = said == "done"
    androidx.compose.animation.AnimatedVisibility(now.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().background(if (done) p.haze(p.ok) else p.tint).padding(horizontal = 16.dp, vertical = 8.dp).semantics(true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            when (said) { "busy" -> Spinner(16.dp, p.accentText); "done" -> Glyph(Icons.Check, 16.dp, p.ok); else -> Glyph(Lucide.Info, 16.dp, p.accentText) }
            Text(when (said) {
                "busy" -> tr("Сеть появилась, обновляем…", "The network is back, updating…", "Желі пайда болды, жаңартудамыз…")
                "done" -> tr("Соединение восстановлено", "Connected again", "Байланыс қалпына келді")
                else -> tr("Нет сети. Часть функций работает офлайн", "No network. Some features work offline", "Желі жоқ. Кейбір функциялар офлайн жұмыс істейді")
            }, color = p.fg, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

private const val KEPT = "vv-native"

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
        .diskCache { DiskCache.Builder().directory(File(activity.cacheDir, "chat-pictures")).maxSizeBytes(700L * 1024 * 1024).build() }.respectCacheHeaders(false).crossfade(true).build()
    /** Another account is another desk: nothing of the previous person stays on it. */
    private var desk by mutableStateOf(ChatDesk(activity, backend, loader))
    private var who = backend.who()
    private var place: FrameLayout? = null
    private var picked: ((List<Uri>) -> Unit)? = null
    private var microphone: ((Boolean) -> Unit)? = null
    private val photos = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        val back = picked
        picked = null
        // The app was started anew while the photo was being chosen: the look of the pet still gets it.
        if (back != null) back(uris) else if (kept?.getBoolean("panel") == true) uris.firstOrNull()?.let(desk.pet::take)
    }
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
    /** What was open when Android took the app out of memory or its page had to be made anew. */
    private var kept: android.os.Bundle? = activity.savedStateRegistry.consumeRestoredStateForKey(KEPT)
    /** Until then the page that loads again does not take the restored screen away. */
    private var heldUntil = 0L
    private fun keep() = android.os.Bundle().apply {
        kept?.let { putAll(it); return@apply }
        if (!active() || !backend.signedIn()) return@apply
        putString("place", desk.place)
        putString("item", when { desk.place == "ai" -> desk.ai.chatId; desk.place != "people" -> null; desk.agent -> AGENT_ROOM; else -> desk.people.open?.room?.id })
        putString("sheet", desk.sheet.takeIf { it in ACCOUNT_SHEETS + "pet" }.orEmpty())
        putBoolean("panel", desk.sheet == "pet" && desk.pet.panel)
        putString("words", desk.pet.words)
    }
    /** Back to the same screen, with the same sheet over it. */
    fun restore() {
        val was = kept ?: return
        kept = null
        val section = was.getString("place") ?: return
        if (!usable() || !backend.signedIn()) return
        heldUntil = System.currentTimeMillis() + 10_000
        when (section) { "ai" -> show(ChatPlace.Ai(was.getString("item"))); "people" -> show(ChatPlace.People(was.getString("item"))); else -> reach(section) }
        val sheet = was.getString("sheet").orEmpty()
        if (sheet == "pet") { desk.pet.panel = was.getBoolean("panel"); if (desk.pet.words.isEmpty()) desk.pet.words = was.getString("words").orEmpty() }
        if (sheet.isNotEmpty()) desk.sheet = sheet
    }

    private val care = AppCare({ activity.updater?.currentLabel().orEmpty() }, { activity.wvVersion.orEmpty() }, { Diag.json(activity) }, { activity.updater?.checkNow() }, { activity.cache?.sizeBytes() ?: 0L }, { activity.cache?.clear() }, { activity.vpnScreen.showLicenses() })
    private val menus = Menus(::go, ::page, { activity.vpnScreen.show() }, { if (desk.ai.guest) desk.sheet = "login" else go("profile") }, ::ask, ::pageLook, ::tab, { activity.handleBack() }, { agent("support") }, { activity.startActivity(android.content.Intent(activity, DesktopQrActivity::class.java)) }, care)

    private val doors = ChatHost(::open, { back -> picked = back; launchPicker { files.launch(arrayOf("*/*")) } }, { back -> picked = back; launchPicker { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } }, ::askMicrophone, ::askCamera, ::look, ::settings, { activity.vpnScreen.show() }, ::edit, ::allowNotices, { room, video -> CallCenter.dial(activity, room.id, room.peerId.orEmpty(), room.title, room.image, video) },
        play = { songs, at -> music.store.play(songs, at.coerceAtLeast(0)) }, download = ::download, askAi = { files -> show(ChatPlace.Ai()); desk.ai.freshIfKept(); desk.ai.picked = emptyList(); desk.ai.add(files) }, talk = { chat, text, files -> show(ChatPlace.Ai(chat.ifEmpty { null })); if (chat.isEmpty()) desk.ai.freshIfKept(); desk.ai.draft = text; desk.ai.picked = emptyList(); desk.ai.add(files) }, gift = { handle -> desk.giftTo = handle; desk.sheet = "gift" })
    /** A file of the site goes to the phone with a notification of its progress; the account goes only to the site itself. */
    private fun download(address: String, name: String, mime: String) { if (!closed) Downloads.current?.onDownloadStart(address, activity.web?.settings?.userAgentString, "attachment; filename*=UTF-8''" + Uri.encode(name), mime, 0) }
    /** The question of Android, or its settings when it does not ask any more. */
    private fun allowNotices() { if (android.os.Build.VERSION.SDK_INT >= 33 && activity.canAskNotifications()) activity.askNotifications(true) else AppSettings.openChannels(activity) }
    /** The news of the service and the support, from any screen. */
    private fun agent(tab: String) { if (!usable()) { act("support"); return }; desk.agentTalk.tab = tab; show(ChatPlace.People(AGENT_ROOM)) }
    /** Something the page does for the app. It may be behind the chats; it still hears. */
    private fun ask(name: String, value: String) {
        if (name == "lang") { ownLang = value; prefs.edit().putString(LANG, value).apply(); if (android.os.Build.VERSION.SDK_INT >= 33) try { activity.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales = android.os.LocaleList.forLanguageTags(value) } catch (_: RuntimeException) { } }
        if (name == "theme") { wear(value.substringBefore(':'), value.substringAfter(':', "plain"), true); return }
        act(name, value)
        if (name == "web-login") { webLogin = true; section("/login") }
        if (name == "signed-in") { syncWho(); activity.navigateTo(Uri.parse(MainActivity.HOME)); activity.web?.reload() }
        if (name == "sign-out" || name == "signed-out") {
            desk.sheet = ""
            // The page ends its session itself; if it could not, the app does.
            for (after in listOf(700L, 1_600L)) activity.ui.postDelayed({ if (!closed) syncWho() }, after)
            activity.ui.postDelayed({ if (!closed && backend.signedIn()) desk.scope.launch { desk.door.leave(); syncWho(); activity.web?.loadUrl(MainActivity.HOME) } }, 2_600)
        }
    }
    /** The look the person chose. The app keeps it itself: the page only repeats it. Null: nothing was chosen here yet. */
    private fun chosenLook(): PageLook? = prefs.getString("lookMode", null)?.let { PageLook(it, prefs.getString("lookPaper", null) ?: "plain") }
    private fun phoneLight() = activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK != android.content.res.Configuration.UI_MODE_NIGHT_YES
    private fun wear(mode: String, paper: String, show: Boolean) {
        prefs.edit().putString("lookMode", mode).putString("lookPaper", paper).apply()
        dressUp(show)
    }
    /** Every part of the app and the page under it take the chosen colours at once. */
    private fun dressUp(show: Boolean) {
        val look = chosenLook() ?: return
        val next = paperPalette(look.paper, lightNow(look.mode, phoneLight()))
        val change = {
            if (!closed) {
                desk.palette = next; keepLook()
                prefs.edit().putString(TOKENS, next.record()).apply()
                activity.dressed(next.bg.toArgb(), next.light)
                dressPage()
            }
        }
        if (show && next != desk.palette) LookChange.play(activity, activity.touchX, activity.touchY, change) else change()
    }
    /** The dialogs that are not drawn here, as the one of an update, wear the same colours. */
    private fun keepLook() = desk.palette.run { VvDialog.keepLook(activity, light, elev.toArgb(), line.toArgb(), fg.toArgb(), muted.toArgb(), faint.toArgb(), accent.toArgb(), accentFg.toArgb()) }
    private fun dressPage() {
        val look = chosenLook() ?: return
        activity.web?.takeIf { NativeUrlPolicy.isTrusted(it.url) }?.evaluateJavascript(pageDress(lightNow(look.mode, phoneLight()), look.paper), null)
    }
    /** The phone went from day to night, or back. */
    fun dayNight() { val look = chosenLook() ?: return; if (lightNow(look.mode, phoneLight()) != desk.palette.light) dressUp(true) }
    /** The page came with another look than the one chosen here. True: the app does not take it over. */
    fun ownLook(): Boolean { if (chosenLook() == null) return false; dressPage(); return true }
    private fun pageLook(back: (PageLook) -> Unit) {
        chosenLook()?.let { back(it); return }
        activity.web?.takeIf { NativeUrlPolicy.isTrusted(it.url) }?.evaluateJavascript("(function(){try{var r=document.documentElement;return (localStorage.getItem('yaronetic.theme.auto')==='1'||!localStorage.getItem('yaronetic.theme')?'system':r.classList.contains('light')?'light':'dark')+':'+(r.dataset.paper||'plain')}catch(e){return ''}})()") { raw ->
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
        // Nothing half-written stays for the next person of this phone.
        if (now.isEmpty()) before.people.outbox.wipe()
        // Before the next desk is made: it reads the kept draft at once.
        before.studio.wipe()
        val next = ChatDesk(activity, backend, loader)
        // Who has just signed in stays in the section they signed in from.
        if (now.isNotEmpty()) next.place = before.place
        next.palette = before.palette; next.keyboard = before.keyboard; next.rail = before.rail; next.shown = before.shown; next.visible = before.visible; next.music = before.music; next.ai.playing = before.ai.playing
        desk = next
        dress()
        before.search.wipe()
        before.day.wipe()
        before.money.wipe()
        before.leisure.forget()
        ChatShelf.wipe(activity)
        if (now.isEmpty()) AlarmBook.wipe(activity)
        before.close()
        place?.let(::attach)
        music.signed()
        Widgets.onSessionMaybeChanged(activity)
        if (Widgets.hasSession()) Widgets.refreshAccountNow(activity)
        CallCenter.listen(activity, activity.resumed && now.isNotEmpty())
        GooglePush.settle(activity, false)
        if (now.isNotEmpty()) activity.ui.postDelayed({ if (!closed) activity.askNotifications(false) }, 1_500)
        if (now.isEmpty() && usable()) show(ChatPlace.Ai()) else free()
    }
    private fun dress() {
        desk.account.tell = { name -> ask(name, ""); if (name == "refresh") desk.scope.launch { desk.people.refresh() } }
        desk.admin = prefs.getBoolean(ADMIN, false)
        desk.reach = ::reach
    }

    private var catching: kotlinx.coroutines.Job? = null
    private val connected: () -> Unit = { if (!closed) { desk.people.connected(); desk.ai.start(); AlarmBook.pull(activity); catchUp() } }
    /** The network is back: what is open or was read before is read again, and only an answer of the server counts as a connection. */
    private fun catchUp() {
        catching?.cancel()
        if (!backend.signedIn()) return
        val now = desk
        catching = now.scope.launch {
            Net.back = "busy"
            if (now.feed.posts != null) now.feed.refresh()
            now.pet.refresh()
            var fresh = false
            // A phone says "there is a network" a little before the first request can pass.
            for (pause in listOf(0L, 1_500L, 4_000L)) {
                delay(pause)
                if (kotlinx.coroutines.withTimeoutOrNull(12_000) { now.people.refresh(); now.people.problem == null } == true) { fresh = true; break }
            }
            if (fresh && now.feed.problem != null) now.feed.refresh()
            if (!Net.on) return@launch
            Net.back = if (fresh) "done" else ""
            if (fresh) { delay(2_200); if (Net.back == "done") Net.back = "" }
        }
    }
    init {
        // The switches of the first versions are gone: nobody stays with an app that is half switched off.
        prefs.edit().remove("nativeChats").remove("nativeInterface").remove("nativeCalendar").apply()
        activity.savedStateRegistry.registerSavedStateProvider(KEPT, ::keep)
        Net.start(activity)
        Net.hear(connected)
        // Signed out while the app was closed: nothing of the person is left here.
        if (!backend.signedIn()) ChatShelf.wipe(activity)
        AlarmBook.arm(activity); AlarmBook.pull(activity)
        Crashes.send(activity, backend)
        ownLang = prefs.getString(LANG, "").orEmpty()
        dress()
        desk.palette = chosenLook()?.let { paperPalette(it.paper, lightNow(it.mode, phoneLight())) } ?: ChatPalette.parse(prefs.getString(TOKENS, null), activity.themeLight)
        keepLook()
        if (chosenLook() != null) activity.dressed(desk.palette.bg.toArgb(), desk.palette.light)
        view.visibility = View.GONE
        view.setContent { androidx.compose.runtime.key(desk) {
            LaunchedEffect(desk.people.missing) { if (desk.people.missing) hide() }
            // A server without the feed for the app: the page of the site has it.
            LaunchedEffect(desk.feed.missing) { if (desk.feed.missing && desk.place == "feed" && active()) { desk.lay("people"); travel("feed") } }
            LaunchedEffect(desk.works.missing) { if (desk.works.missing && desk.place == "projects" && active()) { desk.lay("services"); travel("projects") } }
            for ((section, gone) in listOf("bank" to desk.money.noPurse, "shop" to desk.money.noShop, "studio" to desk.studio.missing, "voice" to desk.voices.missing, "play" to desk.leisure.missing, "calendar" to desk.calendar.missing)) LaunchedEffect(section, gone) { if (gone && desk.place == section && active()) { desk.lay("services"); travel(section) } }
            LaunchedEffect(desk.search.missing) { if (desk.search.missing && finder.opened) { finder.close(); page("search") } }
            LaunchedEffect(desk.menu, desk.keyboard) { free() }
            ChatRoot(desk, doors, menus)
        } }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        rail.visibility = View.GONE
        rail.setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { Box(Modifier.tapBuzz(activity)) {
            Rail(if (desk.shown) desk.place else bars?.section.orEmpty(), desk.unread, desk.ai.guest, { page("search") }, ::tab)
        } } }
        root.addView(rail, FrameLayout.LayoutParams((RAIL_DP * activity.resources.displayMetrics.density).toInt(), -1, android.view.Gravity.START))
        root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ -> if (right - left != oldRight - oldLeft) root.post { if (!closed) fitRail() } }
        Thread({ ChatFiles.tidy(activity.applicationContext) }, "vv-chat-tidy").start()
    }
    /** The player of the app: it plays and shows without the page. */
    val music = MusicLayer(activity, root, { desk }, ::free)
    private val finder = SearchLayer(activity, root, { desk }, doors, { music.store }, ::visit) { free() }
    init { desk.music = music.store; desk.ai.playing = { songs, wave -> music.store.play(songs, 0, 0, wave) }; music.start(); Banners.attach(activity) { desk } }
    private fun settleMusic() {
        val now = bars?.now
        val quiet = closed || desk.keyboard || activity.loaderVisible || activity.offlineVisible || activity.splashHeld || activity.customView != null
        val chats = active()
        val menu = chats && desk.menu
        // The list of dialogs covers the whole screen, the player with it.
        val low = when { quiet || chats && desk.place == "ai" && desk.doors.listOpen && !desk.rail -> null; finder.opened -> 2; chats -> if (menu) 81 else 2; now?.full == true || now?.cover == true || peek > 0 -> null; else -> ((now?.mini ?: now?.low?.takeIf { now.tabs.isNotEmpty() && !desk.rail }?.plus(74) ?: 12) - 6).coerceAtLeast(0) }
        music.settle(low, if (rail.visibility == View.VISIBLE) rail.layoutParams.width else 0)
        desk.dock = if (menu && music.store.songs.isNotEmpty() && (music.shown || desk.doors.listOpen)) MINI_DP.dp else 0.dp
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

    private fun usable() = !closed && !desk.people.missing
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
        // Whatever led to this section of the site, Back knows it. What the page says on its way or under a panel is not a step.
        val here = bars?.section.orEmpty()
        if (!active() && peek == 0 && here.isNotEmpty() && here != "ai" && bars?.covered != true) desk.order.visit(here)
        if (oldServices()) activity.ui.postDelayed({ if (oldServices()) show(ChatPlace.Services) }, 350)
        if (peek > 0) {
            if (now?.cover == true) { peek = 2; peekEnd?.let(activity.ui::removeCallbacks) } else if (peek == 2) endPeek(350)
        }
    }
    /** The page shows its own list of services: the one of the app takes its place. A service on its way passes through it for a moment. */
    private fun oldServices() = usable() && !active() && peek == 0 && bars?.covered != true && bars?.now?.let { it.tabs == "circle" && it.tab == "services" && it.back != "service" } == true && chatPlace(activity.web?.url) == ChatPlace.Services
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
    /** The settings over whatever is open: from the icon of the app, the settings of Android or the page. */
    fun settings() { if (closed) return; music.fold(); finder.close(); over("settings") }
    private fun over(sheet: String) {
        // Nothing of ours is on the screen that could hold the sheet.
        if (!active() && bars?.sheets != true && usable()) { pageWanted = false; endPeekNow(); wake() }
        desk.sheet = sheet
    }
    /** The page is about to show something that must be seen. */
    fun dropSheet() { desk.sheet = "" }
    /** Called when the loader, the offline screen or a full-screen video comes or goes. */
    fun refreshBars() = free()

    /** A tab of the menu. Another one opens on its first screen, with the talk that was open in it; the one that is open goes to its first screen, and from there to the top. */
    private fun tab(id: String) {
        val here = if (active()) desk.place else bars?.section.orEmpty()
        when {
            here.isEmpty() || tabOf(here) != id -> reach(id)
            !active() -> if (bars?.now?.back == "service") go("service") else go(id)
            id == "feed" && desk.feed.thread == null -> desk.feed.toTop++
            id == "feed" -> desk.feed.close()
            id == "chat" -> { desk.people.close(); desk.agent = false }
            here != id -> go(id)
        }
    }
    /** A section as it was left: an open chat or a folder is still open in it. */
    private fun reach(section: String) {
        val native = when (section) { "people", "chat" -> "people"; "feed" -> "feed".takeIf { !desk.feed.missing }; "projects" -> "projects".takeIf { !desk.works.missing }; "disk", "services", "profile" -> section; in INNER -> section.takeIf { inApp(it) }; else -> null }
        if (!usable() || native == null) { go(if (section == "people") "chat" else section); return }
        pageWanted = false; endPeekNow(); finder.close()
        if (!active()) stayCalm()
        desk.place = native
        desk.keyboard = false
        wake()
    }
    private fun stayCalm() { desk.calm = true; activity.ui.postDelayed({ desk.calm = false }, 320) }
    /** The step back of the phone over a page of the site, when the page itself has nothing to close. True: made here. */
    fun pageBack(): Boolean {
        if (!usable() || active()) return false
        // A panel of the page stood over a native screen: back to that screen, not into the chat of the page behind the panel.
        if (peek > 0) return comeBack()
        val now = bars?.now
        val here = bars?.section.orEmpty()
        val all = activity.web?.copyBackForwardList()
        val before = all?.takeIf { it.currentIndex > 0 }?.getItemAtIndex(all.currentIndex - 1)?.url
        // Below this page there is only what the app draws itself: the page would load its own heavy chat for nothing.
        if (now == null || here.isEmpty() || here == "ai") return if (before == null || placeOf(before) != null) comeBack() else false
        // The page was opened from a screen of the app that shows the same: back to that screen.
        val twin = placeOf(activity.web?.url)
        if (twin is ChatPlace.Inner) { if (now.back == "service") act("back"); pageWanted = false; show(twin); return true }
        if (now.back == "service") { go("service"); return true }
        // Steps inside the section (an item of the shop, a book) belong to the page.
        if (before != null && before != all.currentItem?.url && sectionOf(before) == sectionOf(all.currentItem?.url)) return false
        return desk.leave(here)
    }

    private fun comeBack(): Boolean { endPeekNow(); pageWanted = false; webLogin = false; wake(); return true }

    /** A section of the site is on the screen: only its inner steps and dialogs belong to the page, the rest of the way back is known here. */
    fun overSection(): Boolean { val here = bars?.section.orEmpty(); return usable() && !active() && peek == 0 && here.isNotEmpty() && here != "ai" && here !in SiteBars.WORK }
    /** Whether the server has what this section needs. */
    private fun inApp(section: String) = !(section == "bank" && desk.money.noPurse || section == "shop" && desk.money.noShop || section == "studio" && desk.studio.missing || section == "voice" && desk.voices.missing || section == "calendar" && desk.calendar.missing || section == "news" && desk.news.missing || section == "grab" && desk.grab.missing || section == "api" && desk.api.missing || section == "play" && desk.leisure.missing || section in setOf("weather", "fx") && desk.day.missing)

    /** A door to a section. The chats open here, everything else is a section of the page. */
    private fun go(where: String) {
        // These pages belong to an account: the page would only send a guest away.
        if (!backend.signedIn() && where == "admin") { desk.sheet = "login"; return }
        when (where) {
            "ai", "home" -> if (usable()) { pageWanted = false; endPeekNow(); show(ChatPlace.Ai()); followPage("/") } else if (where == "home") act("back") else section("/")
            "pet" -> { desk.pet.panel = false; desk.sheet = "pet" }
            "service" -> { act("back"); if (usable()) { pageWanted = false; endPeekNow(); show(ChatPlace.Services) } }
            "feed" -> if (usable() && !desk.feed.missing) { pageWanted = false; endPeekNow(); show(ChatPlace.Feed()) } else travel("feed")
            "disk" -> if (usable()) { pageWanted = false; endPeekNow(); show(ChatPlace.Storage) } else travel("disk")
            "projects" -> if (usable() && !desk.works.missing) { pageWanted = false; endPeekNow(); show(ChatPlace.Projects()) } else travel("projects")
            "services" -> if (usable()) { pageWanted = false; endPeekNow(); show(ChatPlace.Services) } else desk.sheet = "more"
            in INNER -> if (usable() && inApp(where)) { pageWanted = false; endPeekNow(); show(ChatPlace.Inner(where)) } else if (backend.signedIn()) travel(where) else desk.sheet = "login"
            "profile" -> if (usable()) { pageWanted = false; endPeekNow(); show(ChatPlace.Profile) } else desk.sheet = "account"
            "chat", "people" -> if (usable()) { pageWanted = false; endPeekNow(); desk.people.close(); desk.agent = false; show(ChatPlace.People()) } else act("tab", "chat")
            else -> travel(where)
        }
    }
    /** A section that is a page of the site. The header and the menu change at once and stay in their places; the page is shown when it is there. */
    private fun travel(where: String) {
        val inside = !active() && bars?.now?.tabs == "circle" && where !in SiteBars.WORK
        val same = !active() && bars?.now?.let { it.tab == where && it.back != "service" } == true
        if (same) { if (bars?.covered != true) act("tab", where); return }
        desk.order.visit(where)
        bars?.expect(where, sectionTitle(where))
        bars?.cover(active()) { it.tab == where && it.back != "service" }
        if (inside) act("tab", where) else section(if (where in SiteBars.WORK) "/$where" else if (where in setOf("voice", "speed", "news", "grab", "api", "calendar", "alarm")) "/?place=services&svc=$where" else "/?place=$where")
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
    private fun page(wanted: String) {
        val name = wanted.substringBefore(':')
        // The loupe is the same on every screen; from the files and the projects it begins with them.
        if (name == "search" && usable() && !desk.search.missing) { finder.open(wanted.substringAfter(':', "")); return }
        if (name == "about") { over("about"); return }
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
    fun follow(url: String) { music.fold(); if (url.endsWith("place=shop&s=food") && usable() && !desk.pet.missing) { go("shop"); go("pet"); return }; open(DesktopQrProtocol.ORIGIN + url.ifEmpty { "/" }) }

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
        if (!backend.signedIn() && !webLogin && address?.removePrefix("https://vvvion.space")?.substringBefore('?') == "/login") { show(ChatPlace.Ai()); desk.sheet = "login"; return }
        if (active() && System.currentTimeMillis() < heldUntil) return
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
        if (usable() && address?.host == BackendWire.SITE_HOST && address.path?.trimEnd('/') in ABOUT) { over("about"); return true }
        val place = placeOf(address?.toString()) ?: run { hide(); return false }
        if (!usable()) return false
        pageWanted = false
        show(place)
        return true
    }
    /** From a widget: a place with something in it opened at once. */
    fun door(name: String): Boolean {
        if (!usable()) return false
        when (name) {
            "ask", "talk" -> { receive("", emptyList()); desk.ai.wanted = if (name == "ask") "type" else "call" }
            "topup", "send" -> { show(ChatPlace.Inner("bank")); if (backend.signedIn()) desk.money.sheet = name }
            "pet" -> { show(ChatPlace.Ai()); if (backend.signedIn()) desk.sheet = "pet" }
            "event" -> { show(ChatPlace.Inner("calendar")); if (backend.signedIn()) desk.calendar.wanted = "+" }
            else -> return false
        }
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
        // A guest sees every tab; what needs an account offers the way in there. Nothing particular is asked of the server for them.
        val place = if (backend.signedIn()) wanted else when (wanted) { is ChatPlace.People -> ChatPlace.People(); is ChatPlace.Feed -> ChatPlace.Feed(); is ChatPlace.Projects -> ChatPlace.Projects(); else -> wanted }
        finder.close()
        if (!active()) stayCalm()
        when (place) {
            is ChatPlace.Ai -> { desk.place = "ai"; place.chatId?.let { desk.ai.open(it) } }
            is ChatPlace.Storage -> desk.place = "disk"
            is ChatPlace.Projects -> { desk.place = "projects"; desk.works.wanted = place.item }
            is ChatPlace.Services -> desk.place = "services"
            is ChatPlace.Inner -> { desk.place = place.section; if (place.section == "play") { if (place.part.isNotEmpty()) desk.leisure.room = place.part; place.item?.let { desk.leisure.room = "read"; desk.leisure.wantedBook = it; desk.scope.launch { desk.leisure.loadBooks() } } }; if (place.section == "calendar") place.item?.let { desk.calendar.wanted = it } }
            is ChatPlace.Profile -> desk.place = "profile"
            is ChatPlace.Feed -> { desk.place = "feed"; if (place.postId != null) desk.feed.open(place.postId) else desk.feed.close() }
            is ChatPlace.People -> { desk.place = "people"; desk.agent = place.roomId == AGENT_ROOM; place.roomId?.takeIf { it != AGENT_ROOM }?.let { AppNotifier.cancel(activity, "msg:$it"); desk.people.show(it) } }
        }
        desk.keyboard = false
        wake()
    }
    /** An address the native part shows now. The feed needs a server that has it. */
    private fun placeOf(address: String?) = chatPlace(address)?.takeIf { !(it is ChatPlace.Feed && desk.feed.missing || it is ChatPlace.Projects && desk.works.missing || it is ChatPlace.Inner && !inApp(it.section)) }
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
        // Connect is one place in the app: the button and the subscription are on the same screen.
        if (!page && uri.getQueryParameter("svc") == "vpn") { activity.vpnScreen.show(); return }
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
        val ai = desk.ai
        ai.freshIfKept()
        if (text.isNotEmpty()) ai.draft = text
        desk.scope.launch { ai.attach(activity, uris) }
        return true
    }

    fun back(): Boolean {
        if (music.back() || finder.back()) return true
        if (!active()) return false
        if (!desk.back()) activity.moveTaskToBack(true)
        return true
    }
    fun resumed(on: Boolean) { MusicSync.front(on); if (on) fitRail(); CallCenter.listen(activity, on && backend.signedIn()); if (on) syncWho(); if (on) GooglePush.settle(activity, false); desk.visible = on && active(); if (!on) desk.rest() }
    fun keyboard(on: Boolean) { if (desk.keyboard != on) { desk.keyboard = on; free() } }

    /** Takes the colours of the theme from the open page and remembers them for the next start. */
    fun syncTheme() {
        if (chosenLook() != null) { dressUp(false); return }
        val web = activity.web
        val light = activity.themeLight
        desk.palette = ChatPalette.parse(prefs.getString(TOKENS, null), light); keepLook()
        // From now on the app remembers the look itself; what the page had before is taken over once.
        pageLook { if (!closed && chosenLook() == null && it.mode in setOf("system", "light", "dark")) wear(it.mode, it.paper, false) }
        if (web == null || !NativeUrlPolicy.isTrusted(web.url)) return
        web.evaluateJavascript(ChatPalette.READ) { raw ->
            val text = try { org.json.JSONTokener(raw ?: "null").nextValue() as? String } catch (_: org.json.JSONException) { null } ?: return@evaluateJavascript
            if (closed) return@evaluateJavascript
            prefs.edit().putString(TOKENS, text).apply()
            desk.palette = ChatPalette.parse(text, activity.themeLight); keepLook()
            if (active()) activity.chatsShown(true)
        }
    }
    fun barColor(): Int = android.graphics.Color.rgb((desk.palette.bg.red * 255).toInt(), (desk.palette.bg.green * 255).toInt(), (desk.palette.bg.blue * 255).toInt())

    private fun askMicrophone(answer: (Boolean) -> Unit) {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { answer(true); return }
        microphone = answer
        AppLock.errand()
        permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    private fun askCamera(answer: (Boolean) -> Unit) {
        if (listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) { answer(true); return }
        camera = answer
        AppLock.errand()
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
    fun close() { closed = true; Net.forget(connected); endPeekNow(); bars?.close(); bars = null; Banners.detach(activity); music.close(); desk.close(); finder.dispose(); view.disposeComposition(); root.removeView(view); rail.disposeComposition(); root.removeView(rail) }

    companion object { fun viewable(name: String) = Viewer.can(name); /** What the app tells about the service itself, without the page. */ private val ABOUT = setOf("/about", "/updates", "/legal"); private const val TOKENS = "chatTokens"; private const val ADMIN = "circleAdmin"; private const val LANG = "appLang" }
}
