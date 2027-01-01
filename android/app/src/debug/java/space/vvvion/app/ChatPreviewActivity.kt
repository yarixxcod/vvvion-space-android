package space.vvvion.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** An administrator looks at the term of the account. */
private var SAMPLE_KEPT = false
/** Debug visual fixture of the native chats: sample answers, no account and no network. */
class ChatPreviewActivity : OwnScreen() {
    private lateinit var desk: ChatDesk
    private val picker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val light = intent.getBooleanExtra("light", false)
        ChatShelf.off = true
        // A timer that Android itself has to wake the app for. Nothing else is drawn: the sample list would take its place.
        if (intent.getStringExtra("screen") == "alarm-real") { AlarmBook.save(this, Alarm("11111111-1111-4111-8111-111111111111", timer = true, seconds = 14, label = "Паста", rising = false)); finish(); return }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
        window.decorView.setBackgroundColor(if (light) 0xFFFFFCF8.toInt() else 0xFF141417.toInt())
        desk = ChatDesk(this, SampleWire(this, intent.getStringExtra("screen") !in setOf("guest", "guest-chats", "login"), intent.getStringExtra("screen").orEmpty()), coil.ImageLoader.Builder(this).build())
        desk.palette = if (light) ChatPalette.Light else ChatPalette.Dark
        desk.shown = true; desk.visible = true
        val host = ChatHost({ }, { }, { }, { it(granted(android.Manifest.permission.RECORD_AUDIO)) }, { it(granted(android.Manifest.permission.CAMERA)) }, { _, _ -> }, { }, { })
        fun open(section: String) { if (section in setOf("ai", "chat", "people", "feed", "services", "profile", "disk", "projects") + INNER) desk.place = if (section == "chat") "people" else section else if (section == "pet") desk.sheet = "pet" }
        val care = AppCare({ "4.24.0 (58)" }, { "138.0" }, { """{"counters":{"loadError":2,"dlOk":5},"startMsMedian":820,"deviceRamMb":7600,"availRamMb":3100}""" }, { }, { 48_000_000L }, { }, { })
        val menus = Menus(::open, { }, { }, { if (desk.ai.guest) desk.sheet = "login" else open("profile") }, tab = { open(it) }, back = { desk.back() }, care = care)
        desk.rail = railFits(resources.configuration.smallestScreenWidthDp >= 600, resources.configuration.screenWidthDp)
        setContentView(ComposeView(this).apply { setContent { androidx.compose.foundation.layout.Row(Modifier.safeDrawingPadding()) {
            if (desk.rail) Box(Modifier.width(RAIL_DP.dp)) { ChatTheme(desk.palette, null, desk.wire) { Rail(desk.place, 3, desk.ai.guest, { }) { open(it) } } }
            Box(Modifier.weight(1f)) { ChatRoot(desk, host, menus) }
        } } })
        val screen = intent.getStringExtra("screen")
        val start = { chat: String -> desk.ai.open(chat) }
        when (screen) {
            "account" -> { desk.admin = true; desk.place = "profile" }
            "more" -> desk.place = "services"
            "guest-chats" -> desk.place = "people"
            "sounds" -> { desk.place = "people"; desk.scope.launch { delay(1_500); desk.sheet = screen } }
            "media" -> { desk.place = "people"; desk.people.show("room-media") }
            "stories" -> desk.place = "people"
            "room-cards" -> { desk.place = "people"; desk.people.show("room-cards") }
            "rich" -> start("chat-rich")
            "attach", "attach-file", "attach-money", "attach-place", "attach-post", "attach-contact" -> desk.scope.launch { desk.people.refresh(); desk.people.show("room-felmochka").join(); delay(400); val room = desk.people.open ?: return@launch
                setContentView(ComposeView(this@ChatPreviewActivity).apply { setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { androidx.compose.runtime.CompositionLocalProvider(LocalHost provides host) { Box(Modifier.fillMaxSize().background(LocalPalette.current.bg)) { AttachPanel(desk.people, room, when (screen) { "attach" -> "photo"; else -> screen.removePrefix("attach-") }, { }, { }) { } } } } } }) }
            "send" -> { val file = File(cacheDir, "send.jpg"); file.outputStream().use { out -> scene().compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out) }
                setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { androidx.compose.runtime.CompositionLocalProvider(LocalHost provides host) { SendStage(listOf(Picked(file, "горы.jpg", "image/jpeg"), Picked(file, "смета.pdf", "application/pdf")), "Смотри, что снял", { }, { }, { _, _, _ -> true }) { } } } } }) }
            "circle" -> { desk.place = "people"; desk.people.show("room-circle") }
            "feed" -> desk.place = "feed"
            "post" -> { desk.place = "feed"; desk.feed.open("post-1") }
            "editor" -> { desk.place = "feed"; desk.feed.draft = PostDraft(androidx.compose.ui.text.input.TextFieldValue("## План\n\n**Пятница**: переезд")) }
            "plan.docx", "budget.xlsx", "deck.pptx", "site.zip" -> desk.scope.launch { val file = sample(this@ChatPreviewActivity, screen); Viewer.open(this@ChatPreviewActivity, screen, listOf(screen to file)); finish() }
            "projects" -> desk.place = "projects"
            "services" -> desk.place = "services"
            "welcome" -> desk.place = "ai"
            "bank", "shop", "weather", "fx", "studio", "news", "speed", "grab", "api", "calendar", "alarm" -> desk.place = screen
            "alarm-ring", "alarm-timer" -> { AlarmService.pretend(Alarm("a", screen == "alarm-timer", 7, 30, 31, seconds = 600, label = if (screen == "alarm-ring") "На работу" else "Паста")); startActivity(android.content.Intent(this, AlarmActivity::class.java)) }
            "drawer" -> { desk.ai.open("chat-sample-1"); desk.scope.launch { delay(1_500); desk.doors.openList?.invoke() } }
            "shop-food" -> { desk.place = "shop"; desk.money.shelf = "food" }
            "calendar-event" -> { desk.place = "calendar"; desk.calendar.wanted = "e2" }
            "lock" -> { desk.place = "people"; desk.scope.launch { delay(1_200); desk.sheet = "lock" } }
            "lock-on" -> { AppLock.show(true); desk.place = "people"; desk.scope.launch { delay(1_200); desk.sheet = "lock" } }
            "lock-set" -> desk.scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { AppLock.put("2580") }; AppLock.said(); AppLock.quiet = true; finish() }
            // Goes to the files of the phone by itself, as the button of a chat does. Brought back by Android, it does not go again.
            "lock-errand" -> { desk.place = "people"; if (savedInstanceState == null) desk.scope.launch { while (AppLock.locked) delay(300); delay(2_000); picker.launch(arrayOf("*/*")) } }
            "lock-clear" -> { AppLock.off(); finish() }
            "lock-screen" -> setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, null, desk.wire) { LockScreen(true, { }) { } } } })
            "deck" -> desk.scope.launch { Viewer.openText(this@ChatPreviewActivity, "Презентация", listOf("index.html" to DECK), "index.html"); finish() }
            "leisure-read", "leisure-watch", "leisure-listen", "leisure-play" -> { desk.leisure.room = screen.removePrefix("leisure-"); desk.leisure.games.part = "mini"; desk.place = "play" }
            "leisure-big" -> { desk.leisure.room = "play"; desk.leisure.games.part = "big"; desk.place = "play" }
            "reader" -> { desk.leisure.room = "read"; desk.leisure.wantedBook = "book-1"; desk.place = "play" }
            "game-career", "game-career-up", "game-career-meet" -> { desk.leisure.room = "play"; desk.leisure.games.open = "career"; desk.place = "play" }
            "novella", "novella-duo", "novella-kirill", "novella-say", "novella-ask", "novella-wear", "novella-finish", "novella-walk" -> { desk.leisure.room = "play"; desk.leisure.games.open = "novella"; desk.place = "play" }
            "game-daily", "game-snake", "game-tiles", "game-garden", "game-blocks", "game-mine", "game-slide", "game-stall", "game-memory", "game-lights", "game-quiz" -> { desk.leisure.room = "play"; desk.leisure.games.open = screen.removePrefix("game-"); desk.place = "play" }
            "grab-found", "grab-done" -> { desk.place = "grab"; desk.grab.lay(readFound(org.json.JSONObject(FOUND)), if (screen == "grab-found") GrabTask("t", "load", 42, 22_400_000, 53_000_000, 3_100_000, "", "", emptyList()) else GrabTask("t", "done", 100, 0, 0, 0, "", "", listOf(GrabFile("Как устроен маяк.mp4", 53_000_000, "video/mp4", "video", "/api/grab?file=t&n=0")))) }
            "article" -> { desk.place = "news"; desk.news.reading = NewsRow("n1", "В Алматы открыли новую линию метро до аэропорта", "https://news.example/1", "Tengrinews", "KZ", System.currentTimeMillis() - 3_600_000, "", "") }
            "pet", "pet-gift", "pet-look" -> { desk.place = "profile"; desk.sheet = "pet" }
            "ai-settings", "ai-settings-look" -> { desk.place = "ai"; desk.sheet = "rules" }
            "face-stage", "face-look" -> setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, null, desk.wire) { androidx.compose.runtime.LaunchedEffect(Unit) { desk.ai.setup.load() }; if (desk.ai.setup.now != null) FaceStage(desk.ai.setup, true) { } } } })
            "speed-done" -> { desk.place = "speed"; desk.meter.lay(Speed(184.3, 47.9, 23.0, 3.4, 61.0, 41_000_000, "Almaty, ALA"), List(26) { "down" to 120 + 70 * kotlin.math.sin(it / 4.0) } + List(22) { "up" to 40 + 9 * kotlin.math.cos(it / 3.0) }) }
            "voice-clone", "voice-talk", "voice-sound" -> { desk.place = "voice"; desk.voices.deed = screen.removePrefix("voice-") }
            "login-second" -> setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, null, desk.wire) { LoginScreen(desk, menus, Held("t", listOf("app", "mail", "spare"))) { } } } })
            "roles" -> { desk.place = "profile"; desk.ai.start(); setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { Box(Modifier.background(LocalPalette.current.bg).fillMaxSize()) { MyRoles(desk.ai, { }, { }) { } } } } }) }
            "second" -> setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, null, desk.wire) { androidx.compose.foundation.layout.Column(Modifier.background(LocalPalette.current.bg).fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(14.dp)) { SecondStepScreen(desk.account, Second(true, true, false, 9, true, "yaro@vvvion.space", 1)) } } } })
            "voice-studio" -> desk.place = "voice"
            "widgets", "widgets-more" -> setContentView(widgetWall(this, light, screen == "widgets-more"))
            "topup" -> { desk.place = "bank"; desk.scope.launch { delay(1_500); desk.money.sheet = "topup" } }
            "clip" -> { desk.place = "studio"; desk.scope.launch { delay(1_500); desk.studio.clips.firstOrNull { it.done }?.let(desk.studio::goOn) } }
            "link" -> { desk.place = "people"; desk.scope.launch { delay(1_200); startActivity(android.content.Intent(this@ChatPreviewActivity, LinkActivity::class.java).putExtra("address", "http://sber-bank.login-pay.com/a").putExtra("light", light)) } }
            "search", "search-found" -> { if (screen == "search-found") desk.search.type("север"); setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { androidx.compose.runtime.CompositionLocalProvider(LocalHost provides host, LocalVoice provides desk.voice) { Box(Modifier.safeDrawingPadding()) { SearchScreen(desk.search, desk.people, null, { }, { }, { }) { } } } } } }) }
            "notes.md" -> desk.scope.launch { Viewer.openText(this@ChatPreviewActivity, "Бетон из мочи", listOf("document.md" to "# Бетон из мочи\n\nВыросшие **кирпичи** и [источник](https://vvvion.space/legal).\n\n" + (1..300).joinToString("\n\n") { "## Слайд $it\n\n- пункт раз\n- пункт два с `кодом`\n\n| Год | Итог |\n|---|---|\n| 201$it | да |" }), "document.md"); finish() }
            "long.txt" -> desk.scope.launch { Viewer.openText(this@ChatPreviewActivity, "Журнал", listOf("journal.log" to (1..40_000).joinToString("\n") { "строка $it: всё идёт по плану" } + "z".repeat(300_000)), "journal.log"); finish() }
            "stream" -> { desk.ai.draft = "Расскажи про поток"; desk.ai.submit() }
            "artist" -> setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, coil.ImageLoader.Builder(this@ChatPreviewActivity).build(), desk.wire) { androidx.compose.runtime.CompositionLocalProvider(LocalHost provides host) { Sheet(null, { }, edge = true) {
                ArtistFace(ArtistCard("Группа Прибой", "Прибой играет мелодичный рок у моря с 2009 года. ".repeat(9), "https://ru.wikipedia.org/wiki/X", "/x?id=pic-tall", listOf("рок", "инди", "постпанк"), (1..9).map { Song("s$it", "", "Северный ветер $it", "Прибой", "Тихие берега", year = 2016 + it, seconds = 181 + it * 7) }, 1_300_000, 55, true, agent = light), null, "Прибой", { _, _ -> }, { })
            } } } } })
            "report.pdf" -> desk.scope.launch { val file = File(cacheDir, screen); file.outputStream().use { out -> android.graphics.pdf.PdfDocument().run { for (n in 1..3) startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, n).create()).let { page -> page.canvas.drawText("Page $n", 60f, 90f, android.graphics.Paint().apply { textSize = 36f }); finishPage(page) }; writeTo(out); close() } }; Viewer.open(this@ChatPreviewActivity, screen, listOf(screen to file)); finish() }
            "me", "edit", "away", "away-kept", "settings", "app", "about", "gift" -> { desk.place = "people"; if (screen == "away-kept") SAMPLE_KEPT = true; desk.scope.launch { delay(1_200); desk.sheet = screen.removeSuffix("-kept") } }
            "theme" -> { desk.place = "people"; desk.scope.launch { delay(2_500); LookChange.play(this@ChatPreviewActivity, 300f, 500f) { desk.palette = paperPalette("cosmos", true) } } }
            "guest" -> desk.place = "ai"
            "login" -> desk.scope.launch { delay(1_200); desk.sheet = "login" }
            "code" -> start("chat-code")
            "photo", "face" -> { val file = File(cacheDir, "edit.jpg"); file.outputStream().use { out -> scene().compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out) }; startActivity(PhotoContract().createIntent(this, PhotoTask(file, screen == "face"))) }
            "call-in", "call-talk" -> {
                CallCenter.pretend(SampleWire(this), CallLook(CallInfo("c", "room-felmochka", false, "active", null, screen == "call-talk", CallPeer("u", "Felmochka", null)), if (screen == "call-in") CallPhase.INCOMING else CallPhase.TALKING, signs = if (screen == "call-in") null else signsOf("sha-256 aa01", "sha-256 bb02", "1".repeat(64), "2".repeat(64)), since = android.os.SystemClock.elapsedRealtime() - 83_000))
                startActivity(android.content.Intent(this, CallActivity::class.java))
            }
            "ai-call" -> setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, null, SampleWire(this@ChatPreviewActivity)) { AiCallScreen(desk.ai) { } } } })
            "question" -> start("chat-question")
            "task" -> start("chat-task")
            "cards" -> start("chat-cards")
            "card" -> start("chat-card-one")
            "storage", "storage-tiles", "storage-mega" -> { desk.place = "disk"; if (screen == "storage-mega") desk.storage.turn("mega") else desk.storage.turn("disk"); desk.storage.lay(screen == "storage-tiles") }
            "sync", "gone" -> { desk.scope.launch { desk.ai.refreshChats(); desk.ai.open("chat-shared") } }
            "files" -> { desk.place = "people"; desk.peopleTab = "files" }
            "voice" -> start("chat-voice")
            "agent" -> { desk.place = "people"; desk.agent = true }
            "connect", "connect-on" -> { space.vvvion.app.vpn.ConnectPreview.show(this, light, screen == "connect-on"); return }
            "music", "music-queue", "music-sound", "music-far", "mini" -> music(screen)
            "notice" -> { desk.place = "people"; desk.scope.launch { delay(900); addContentView(ComposeView(this@ChatPreviewActivity).apply { setContent { ChatTheme(desk.palette, null, desk.wire) { Banners.Sample(Banner("n", "Айгерим", "Макеты готовы, посмотри новую главную. Лавандовый акцент оставила, кнопки стали крупнее.", Lucide.Bubble, null, "Айгерим", "notice", ms = 60_000)) } } }, android.view.ViewGroup.LayoutParams(-1, -2)) } }
            "drawing" -> { desk.ai.format = "image"; desk.ai.web = true }
        }
        when (screen) {
            "list" -> desk.place = "people"
            "room" -> { desk.place = "people"; desk.people.show("room-felmochka") }
            "digest" -> { desk.place = "people"; desk.scope.launch { desk.people.show("room-felmochka").join(); delay(400); desk.people.open?.ask("") } }
            "ai", "ai-look" -> desk.ai.open("chat-sample-1")
            "ask" -> { desk.ai.draft = "Что решили?"; desk.ai.submit() }
        }
    }
    /** The player over a saved queue: the names are here, the sound is not. */
    private fun music(screen: String) {
        PlayerStore.save(this, PlayerStore.Saved().apply { for ((title, artist) in listOf("Полночный эфир" to "Айгерим Сейтова, Дос", "Северный ветер" to "Группа Прибой", "Lavender" to "Felmochka", "Дорога домой" to "Прибой")) items.add(PlayerStore.Entry(title, "https://vvvion.space/api/disk/sample-" + title.hashCode(), title, artist, "Тихие берега", "")); index = 1; positionMs = 83_000; savedAt = System.currentTimeMillis() })
        val store = MusicStore(this, desk.scope, desk.wire)
        store.attach { }
        if (screen == "music-far") MusicSync.pretend(Far(listOf(Song("/api/music/abcdefgh", "https://vvvion.space/api/music/abcdefgh", "End of You", "Poppy", "")), 0, 61_000, android.os.SystemClock.elapsedRealtime(), 192_000, true, "Chrome, Windows", "m", "w", false))
        val stage = MusicStage(androidx.compose.animation.core.Animatable(if (screen == "mini") 0f else 1f), { }, { }, { }, { }, { }, { })
        stage.pads = androidx.compose.foundation.layout.PaddingValues(top = 30.dp, bottom = 16.dp)
        stage.panel = when (screen) { "music-queue" -> "queue"; "music-sound" -> "sound"; else -> "cover" }
        setContentView(ComposeView(this).apply { setContent { ChatTheme(desk.palette, null, desk.wire) { if (screen == "mini") Box(Modifier.safeDrawingPadding()) { MiniPlayer(store, stage) } else FullPlayer(store, stage) } } })
    }
    private fun granted(what: String) = checkSelfPermission(what) == android.content.pm.PackageManager.PERMISSION_GRANTED
    override fun onDestroy() { if (::desk.isInitialized) desk.close(); super.onDestroy() }
}

/** Everything an answer may hold, one inside another. */
private val RICH = """**Закон сохранения: ${'$'}E = mc^2${'$'}** и *ещё **жирное** внутри*, а также **ссылка [источник](https://hh.kz)** и **`код`** [1](https://hh.kz).

\\[ x_{1,2} = \\frac{-b \\pm \\sqrt{b^2-4ac}}{2a} \\]

| Тариф | Цена | Когда |
|:--|--:|:-:|
| **Старт** | 0 | всегда |
| Премиум<br>на год | ${'$'}x^2${'$'} | сейчас |

> Цитата в две строки,
> где **важное** выделено.

1. Первый шаг
   ```bash
   sudo reboot
   ```
2. Второй шаг
   с продолжением

- [x] Готово
- [ ] Осталось

```calc
15% от 2400
5 миль в км
```""".replace("\\\\", "\\")
/** Slides of the height of the window: the ones that used to be black. */
private const val DECK = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>*{margin:0;box-sizing:border-box}body{background:#0b0b0d;color:#fff;font-family:sans-serif;overflow:hidden}.deck{position:relative;width:100vw;height:100vh;overflow:hidden}.slide{position:absolute;inset:0;display:none;flex-direction:column;justify-content:center;padding:8vw}.slide.on{display:flex}h1{font-size:9vw}nav{position:fixed;bottom:24px;left:0;right:0;text-align:center}</style></head><body><div class="deck"><section class="slide on"><h1>Слайд первый</h1><p>Он виден целиком</p></section><section class="slide"><h1>Второй</h1></section></div><nav id="n">1 / 2</nav><script>localStorage.setItem('slide','1');document.getElementById('n').textContent='слайд '+localStorage.getItem('slide')+' / 2'</script></body></html>"""
private val SAMPLE_BOOK = """<?xml version="1.0" encoding="utf-8"?><FictionBook xmlns:l="http://www.w3.org/1999/xlink"><description><title-info><author><first-name>Анна</first-name><last-name>Северная</last-name></author><book-title>Маяк на краю карты</book-title><lang>ru</lang></title-info></description><body>""" +
    (1..3).joinToString("") { n -> "<section><title><p>Глава $n. ${listOf("Берег", "Лестница", "Огонь")[n - 1]}</p></title>" + (1..14).joinToString("") { "<p>Смотритель поднялся по лестнице и <emphasis>в который раз</emphasis> посчитал ступени. Их было <strong>двести семь</strong>, и каждая помнила его шаги лучше, чем он сам.</p><cite><p>Море не торопит того, кто умеет ждать.</p></cite>" } + "</section>" } + "</body></FictionBook>"
/** Events around today, so that the picture is never empty. */
internal fun sampleEvents(): JSONArray = JSONArray().apply {
    val zone = java.util.TimeZone.getDefault().id; val today = dayStart(System.currentTimeMillis())
    fun one(id: String, title: String, day: Int, hour: Double, long: Double, color: String, rule: String? = null, place: String = "", whole: Boolean = false) { val start = dayPlus(today, day) + (hour * 3_600_000).toLong(); put(JSONObject().put("id", id).put("title", title).put("startsAt", NativeCalendarContract.iso(start)).put("endsAt", NativeCalendarContract.iso(if (whole) dayPlus(start, 1) else start + (long * 3_600_000).toLong())).put("tz", zone).put("allDay", whole).put("location", place).put("notes", if (id == "e2") "Взять с собой прошлые снимки" else "").put("rrule", rule ?: JSONObject.NULL).put("color", color)) }
    one("e1", "Созвон с командой", 0, 10.0, .5, "sky", "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"); one("e2", "Стоматолог", 0, 15.0, 1.0, "rose", place = "Абая 52, кабинет 7"); one("e3", "День рождения мамы", 2, .0, 24.0, "sand", "FREQ=YEARLY", whole = true); one("e4", "Йога", 3, 19.0, 1.0, "sage", "FREQ=WEEKLY"); one("e5", "Сдать отчёт", -3, 12.0, 1.0, "lilac")
}
private const val FOUND = """{"look":"l","siteName":"Rutube","title":"Как устроен маяк: подъём на самую высокую башню побережья","author":"Морской архив","seconds":754,"cover":"","count":1,"options":[{"id":"1080","kind":"video","label":"1080p","hint":"Full HD","bytes":184000000},{"id":"720","kind":"video","label":"720p","hint":"HD","bytes":96000000},{"id":"360","kind":"video","label":"360p","hint":"","bytes":31000000},{"id":"mp3","kind":"audio","label":"MP3","hint":"играет везде","bytes":18000000},{"id":"m4a","kind":"audio","label":"M4A","hint":"без пережатия","bytes":12000000}]}"""

/** A picture with sky, sun and hills: colours and light are visible in every filter. */
private fun scene(): android.graphics.Bitmap = android.graphics.Bitmap.createBitmap(1200, 1500, android.graphics.Bitmap.Config.ARGB_8888).also { picture ->
    val canvas = android.graphics.Canvas(picture); val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, 1000f, 0xFF3A6EA5.toInt(), 0xFFFFC27A.toInt(), android.graphics.Shader.TileMode.CLAMP); canvas.drawRect(0f, 0f, 1200f, 1500f, paint); paint.shader = null
    paint.color = 0xFFFFF0C8.toInt(); canvas.drawCircle(820f, 640f, 110f, paint)
    paint.color = 0xFF5B7F95.toInt(); canvas.drawOval(-300f, 800f, 900f, 1900f, paint); paint.color = 0xFF2F5D46.toInt(); canvas.drawOval(350f, 950f, 1700f, 2100f, paint)
}

private fun sample(context: android.content.Context, name: String) = File(context.cacheDir, "sample-$name").apply { context.assets.open("samples/$name").use { input -> outputStream().use { input.copyTo(it) } } }

internal class SampleWire(private val context: android.content.Context, private val member: Boolean = true, private val screen: String = "") : ChatWire {
    private val began = System.currentTimeMillis()
    /** On "sync" and "gone" another device changes the open talk, or deletes it, eight seconds after the start. */
    private val later get() = System.currentTimeMillis() - began > 8_000
    private fun shot(name: String, width: Int, height: Int): String {
        val file = File(context.cacheDir, "$name.png")
        if (!file.exists()) { val picture = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(picture).run { drawColor(0xFF243B53.toInt()); val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); paint.color = 0xFFC4B5E8.toInt(); drawCircle(width / 2f, height * .3f, width * .3f, paint); paint.color = 0xFF9DCCB6.toInt(); drawRect(0f, height * .8f, width.toFloat(), height.toFloat(), paint) }; file.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } }
        return "file://" + file.path
    }
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS'+00'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun ago(minutes: Int) = stamp.format(Date(System.currentTimeMillis() - minutes * 60_000L))
    private fun room(id: String, title: String, preview: String, minutes: Int, extra: JSONObject.() -> Unit = {}) = JSONObject().put("id", id).put("kind", "dm").put("title", title).put("preview", preview).put("at", ago(minutes)).put("unread", 0).put("peerId", "u-$id").apply(extra)
    private fun message(id: String, mine: Boolean, text: String, minutes: Int, extra: JSONObject.() -> Unit = {}) = JSONObject().put("id", id).put("userId", if (mine) "me" else "u").put("name", if (mine) "Ярослав" else "Felmochka").put("body", text).put("mine", mine).put("createdAt", ago(minutes)).put("read", minutes > 10).apply(extra)
    private fun file(id: String, name: String, mime: String, size: Int) = JSONArray().put(JSONObject().put("id", id).put("name", name).put("mime", mime).put("size", size))
    override fun signedIn() = member
    override suspend fun get(path: String): JSONObject = when {
        path.startsWith("/leisure?what=books") -> JSONObject("""{"admin":true,"books":[{"id":"book-1","title":"Маяк на краю карты","author":"Анна Северная","format":"fb2","file":"mayak.fb2","words":84200,"chapters":3,"chapter":1,"ratio":0.3,"owner":"Ярослав","mine":true,"own":true,"cover":null},{"id":"book-2","title":"Записки о дальних дорогах","author":"Илья Полевой","format":"epub","file":"a.epub","words":51000,"chapters":20,"chapter":0,"ratio":0,"owner":"Айгерим","mine":false,"own":false,"cover":"/x?id=pic-tall"},{"id":"book-3","title":"Устройство простых вещей","author":"","format":"pdf","file":"c.pdf","words":0,"chapters":0,"chapter":0,"ratio":0,"owner":"","mine":false,"own":false,"cover":null},{"id":"book-4","title":"Сказки степи","author":"Народные","format":"txt","file":"d.txt","words":12000,"chapters":8,"chapter":4,"ratio":0.5,"owner":"Борис","mine":false,"own":false,"cover":null}]}""")
        path.startsWith("/leisure?what=screen") -> JSONObject("""{"admin":true,"more":true,"videos":[{"id":"v1","provider":"YouTube","title":"Как устроен маяк изнутри","thumb":"/x?id=pic-sea","embedUrl":"https://www.youtube-nocookie.com/embed/x","createdAt":"2026-12-28T06:20:00Z"},{"id":"v2","provider":"Rutube","title":"Ночной поезд через всю страну","thumb":"/x?id=pic-rail","embedUrl":"https://rutube.ru/play/embed/x","createdAt":"2026-12-27T06:20:00Z"}]}""")
        path.startsWith("/leisure?what=podcasts") -> JSONObject("""{"podcasts":[{"id":"p1","title":"Истории побережья","author":"Морской архив","image":"","episodes":48}],"episodes":[{"id":"e1","podcastId":"p1","podcast":"Истории побережья","image":"","title":"Смотритель, который не спал","seconds":2715,"at":"2026-12-28T06:20:00Z","notes":"О людях маяков.","chapters":[{"at":0,"title":"Начало"},{"at":620,"title":"Шторм"}],"digest":""}]}""")
        path.startsWith("/leisure?what=novella") -> JSONObject(context.assets.open("novella/root.json").use { String(it.readBytes()) })
        path.startsWith("/leisure?what=games") -> JSONObject("""{"admin":true,"hidden":["snake","novella"],"day":"2026-12-30","game":"garden","endsAt":${System.currentTimeMillis() + 40_000_000},"triesLeft":2,"best":118,"points":64,"streak":{"days":4,"best":9,"freezes":1,"next":8,"doneToday":false},"quests":[{"id":"daily","now":1,"goal":1,"pay":5,"done":true},{"id":"variety","now":1,"goal":2,"pay":5,"done":false},{"id":"points","now":40,"goal":60,"pay":5,"done":false}],"today":[{"place":1,"id":"a","name":"Felmochka","image":null,"score":164,"me":false},{"place":2,"id":"me","name":"Ярослав","image":null,"score":118,"me":true}],"week":[],"weekEndsAt":${System.currentTimeMillis() + 300_000_000},"players":2,"prize":{"place":2,"amount":200},"earned":{},"stall":{"today":14,"cap":60,"balance":1250}}""")
        path == "/music?what=catalog" -> JSONObject("""{"total":42,"left":0,"artists":[{"key":"a","name":"Группа Прибой","count":9,"image":"/x?id=pic-square","about":"Мелодичный рок у моря","genres":["рок"]}],"albums":[],"mixes":[{"id":"day","name":"Микс дня","count":30},{"id":"rock","name":"Рок","count":12}],"lists":[{"id":"l1","name":"Для дороги","about":"","cover":"/x?id=pic-road","count":14}],"fresh":[{"src":"/api/music/s1","file":"a.mp3","title":"Северный ветер","artist":"Группа Прибой"},{"src":"/api/music/s2","file":"b.mp3","title":"Полночный эфир","artist":"Айгерим Сейтова, Дос"}]}""")
        path == "/music?what=charts" -> JSONObject("""{"week":[${listOf("Северный ветер|Прибой|1240|1", "Полночный эфир|Айгерим Сейтова|982|-1", "Lavender|Felmochka|640|", "Дорога домой|Прибой|120|0", "Маяк|Дина|44|3", "Берег|Дина|12|0").mapIndexed { at, one -> one.split("|").let { """{"src":"/api/music/charts0$at","file":"a.mp3","title":"${it[0]}","artist":"${it[1]}","plays":${it[2]},"move":${it[3].ifEmpty { "null" }}}""" } }.joinToString(",")}],"all":[{"src":"/api/music/charts00","file":"a.mp3","title":"Северный ветер","artist":"Прибой","plays":12400,"move":0}]}""")
        path == "/calendar?what=alarms" -> JSONObject("""{"phone":true,"alarms":[{"id":"a1","kind":"alarm","hour":7,"minute":30,"days":31,"day":null,"seconds":0,"endsAt":null,"label":"На работу","sound":"dawn","buzz":true,"rising":true,"snooze":10,"on":true},{"id":"a2","kind":"alarm","hour":10,"minute":0,"days":96,"day":null,"seconds":0,"endsAt":null,"label":"","sound":"birds","buzz":true,"rising":true,"snooze":10,"on":false},{"id":"t1","kind":"timer","hour":0,"minute":0,"days":0,"day":null,"seconds":600,"endsAt":"${NativeCalendarContract.iso(System.currentTimeMillis() + 420_000)}","label":"Паста","sound":"bell","buzz":true,"rising":false,"snooze":10,"on":true}]}""")
        path == "/music?what=library" -> JSONObject("""{"total":0,"left":0,"artists":[],"albums":[],"mixes":[]}""")
        path == "/circle/rooms" -> JSONObject().put("me", JSONObject().put("id", "me").put("name", "Ярослав")).put("marks", JSONObject("""{"admins":["me"],"premiums":["me"]}"""))
            .put("rooms", JSONArray().put(room("room-felmochka", "Felmochka", "Наброски нового экрана", 3) { put("online", true); put("pinned", true) }).put(room("room-core", "Разработка Core", "ssh-fix-commands.txt", 95) { put("kind", "group"); put("unread", 3); put("files", true) }).put(room("room-cards", "Мира", "Геопозиция", 500)).put(room("room-media", "Айша", "Альбом", 400)).put(room("room-circle", "Дина", "Видеосообщение", 500))
                .put(room("room-aigerim", "Айгерим", "Утвердили лавандовый акцент, завтра отдаю макеты", 1500) { put("mine", true) }).put(room("room-saved", "Избранное", "Чек-лист релиза", 3000) { put("saved", true); put("peerId", JSONObject.NULL) }))
            .put("friends", JSONArray().put(JSONObject().put("id", "u-room-felmochka").put("name", "Felmochka"))).put("requests", JSONArray().put(JSONObject().put("id", "u9").put("name", "Борис")))
        path.startsWith("/circle/room?id=room-media") -> JSONObject().put("hasMore", false).put("rows", JSONArray()
            .put(message("p1", false, "", 30) { put("files", file("pic-tall", "Screenshot.png", "image/png", 800_000)) })
            .put(message("p2", true, "Так теперь выглядит альбом", 20) { put("files", JSONArray().apply { for (name in listOf("tall", "wide", "square", "wide2", "tall2")) put(JSONObject().put("id", "pic-$name").put("name", "$name.png").put("mime", "image/png").put("size", 90_000)) }) })
            .put(message("p3", false, "", 15) { put("files", file("song", "Полночный эфир.mp3", "audio/mpeg", 7_400_000)) })
            .put(message("p4", true, "", 10) { put("files", file("film", "отпуск.mp4", "video/mp4", 38_000_000)) }))
        path == "/circle/wall?sources=mine" -> JSONObject("""{"items":[{"id":"p1","title":"Как мы перенесли сайт на новый сервер за одну ночь и ничего не потеряли","note":"2026-12-30 18:20:00+00"},{"id":"p2","title":"Вышла версия 4.24","note":"2026-12-28 09:05:00+00"}]}""")
        path.startsWith("/circle/wall?sources") -> JSONObject("""{"items":[{"id":"d1","title":"Договор аренды.docx","note":"Диск","mime":"","bytes":48200},{"id":"d2","title":"Смета 2027.xlsx","note":"Диск","mime":"","bytes":18400},{"id":"d3","title":"Обложка.png","note":"Диск","mime":"image/png","bytes":910000}]}""")
        path == "/circle/wall?later=1" -> JSONObject().put("posts", JSONArray().put(JSONObject().put("id", "w1").put("plain", "С Новым годом, друзья!").put("dueAt", stamp.format(Date(System.currentTimeMillis() + 7_200_000)))))
        path.startsWith("/circle/room?id=room-cards") -> JSONObject().put("hasMore", false).put("rows", JSONArray()
            .put(message("c1", true, "", 30) { put("cards", JSONArray("""[{"kind":"pay","id":"x","title":"1500","note":"за билеты","path":"/c/bank","from":"me"}]""")) })
            .put(message("c2", false, "", 20) { put("cards", JSONArray("""[{"kind":"person","id":"u7","title":"Айгерим","note":"@aigerim","path":"/c/messages"}]""")) })
            .put(message("c3", false, "", 10) { put("cards", JSONArray("""[{"kind":"geo","id":"43.23812,76.94523","title":"Геопозиция","note":"","path":"/c/messages","lat":43.23812,"lon":76.94523}]""")) })
            .put(message("c5", true, "Итоги\n\n| Кто | Что |\n|---|---|\n| Мира | билеты |\n| Ярослав | отель |\n\n```vvvion-card\n<div class=\"grid\"><div class=\"metric\"><span class=\"label\">Дней</span><strong class=\"value\">5</strong></div><div class=\"metric\"><span class=\"label\">Человек</span><strong class=\"value\">3</strong></div></div>\n```", 7) { put("ai", true) })
            .put(message("c4", true, "", 5) { put("cards", JSONArray("""[{"kind":"post","id":"p","title":"Как мы перенесли сайт на новый сервер за одну ночь","note":"Ярослав","path":"/c/feed?post=p"}]""")) }))
        path.startsWith("/ai/chat?id=chat-rich") -> JSONObject().put("title", "Физика").put("messages", JSONArray().put(JSONObject().put("id", "w").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("text", RICH)))
        path.startsWith("/circle/wall") -> JSONObject("""{"hasMore":false,"nextOffset":3,"posts":[
            {"id":"post-1","parentId":null,"createdAt":"2026-12-26T06:00:00Z","mine":true,"author":{"id":"agent","name":"VVVion Agent","image":null,"admin":true},"likes":12,"liked":true,"replies":2,"files":[],"cards":[],"nodes":[
              {"t":"div","s":{"bg":{"angle":135,"stops":[["#ff2a0845",0],["#ff1b1464",0.5],["#ff0b4f6c",1]]},"r":24,"p":22,"c":"#ffffffff"},"k":[{"t":"p","s":{"ls":0.22,"o":0.7},"k":["VVVION AGENT · ГИД"]},{"t":"h2","k":["Как пользоваться VVVion",{"t":"br"},"с умом и без рисков 🛡"]},{"t":"p","k":["Собрал короткую ",{"t":"b","k":["шпаргалку"]},": что умеет VVVion."]}]},
              {"t":"ul","k":[{"t":"li","k":["Спрашивайте коротко"]},{"t":"li","k":["Проверяйте ",{"t":"a","href":"https://vvvion.space/legal","k":["источники"]}]}]}]},
            {"id":"post-2","parentId":null,"createdAt":"2026-12-25T15:00:00Z","mine":false,"author":{"id":"u1","name":"Айгерим","image":null,"premium":true},"likes":4,"liked":false,"replies":0,"text":"Новые обложки готовы. Какая лучше?","cards":[],"files":[{"id":"pic-wide","name":"a.png","mime":"image/png","size":90000,"url":"/x?id=pic-wide"},{"id":"pic-square","name":"b.png","mime":"image/png","size":90000,"url":"/x?id=pic-square"},{"id":"d","name":"brief.pdf","mime":"application/pdf","size":420000,"url":"/x"}]},
            {"id":"reply-1","parentId":"post-1","createdAt":"2026-12-26T06:10:00Z","mine":false,"author":{"id":"u2","name":"Борис","image":null},"likes":1,"liked":false,"replies":0,"text":"Спасибо, сохранил!","files":[],"cards":[]}]}""").also { all -> if ("id=" !in path) all.getJSONArray("posts").remove(2) else { all.getJSONArray("posts").remove(1) } }
        path == "/circle/stories" -> JSONObject().put("viewerId", "me").put("stories", JSONArray().apply { for ((id, who, seen) in listOf(Triple("pic-tall", "Felmochka", false), Triple("pic-square", "Felmochka", false), Triple("pic-wide", "Айгерим", true), Triple("pic-tall2", "me", true)))
            put(JSONObject().put("id", id).put("author", JSONObject().put("id", who).put("name", if (who == "me") "Ярослав" else who)).put("kind", "photo").put("createdAt", ago(90)).put("seen", seen)) })
        path.startsWith("/circle/room?id=room-circle") -> JSONObject().put("hasMore", false).put("rows", JSONArray()
            .put(message("c1", false, "", 9) { put("files", file("circle1", "circle-4.mp4", "video/mp4", 300_000)) })
            .put(message("c2", true, "", 5) { put("files", file("circle2", "circle-4.mp4", "video/mp4", 300_000)) }))
        path == "/ai/options?only=usage" -> JSONObject("""{"usage":{"premium":true,"requests":{"used":92,"limit":250},"tokens":{"used":1240000,"limit":1800000},"freesAt":1798720000000,"boostUntil":0}}""")
        path == "/ai/options" -> JSONObject("""{"models":[{"id":"m","name":"GPT-5","premium":false,"icon":"","reasoning":["auto","low","medium","high"]}],"images":[{"id":"i","name":"Flux","icon":""}],"personas":[{"id":"calm","name":"Спокойный","role":"Отвечает коротко и по делу","face":"","open":true,"price":0},{"id":"captain","name":"Капитан","role":"Шутит и держит курс","face":"","open":false,"price":120}],"persona":"calm","usage":{"premium":true,"requests":{"used":92,"limit":250},"tokens":{"used":1240000,"limit":1800000},"freesAt":1798720000000,"boostUntil":0}}""")
        path.startsWith("/config") -> JSONObject("""{"about":{"lead":"VVVion собирает в одном месте нейросети, общение и полезные сервисы.","blocks":[{"title":"Чат с ИИ","paragraphs":["Ищет в интернете, читает файлы и рисует."]},{"title":"Проекты","paragraphs":["Сайты и приложения по описанию."]}],"faq":[{"q":"Сколько стоит?","a":"Начать можно бесплатно."}],"legal":[{"title":"Какие данные хранятся","paragraphs":["Только то, что нужно для работы."]}]}}""")
        path == "/account" -> JSONObject("""{"person":{"id":"me","name":"Ярослав","image":"/api/avatar/me?v=17987616000001","handle":"yaroslav","country":"Казахстан","city":"Алматы","birthDate":"2003-07-25","joinedAt":"2026-09-02T10:00:00Z","admin":true,"premium":true,"gifts":[{"sku":"gift:cat","title":"Космокот","count":2},{"sku":"gift:rose","title":"Роза","count":1}]},
            "facts":{"country":"Казахстан","city":"Алматы","birthDate":"2003-07-25"},"mail":{"email":"me@example.com","verified":true},"achievements":{"items":[{"code":"a","title":"Первый чат","text":"Напишите ИИ","reward":50,"done":true},{"code":"b","title":"Щедрость","text":"Подарите подарок","reward":100,"done":false}]},
            "gifts":[{"id":"g1","sku":"gift:cat","title":"Космокот","fromName":"Айгерим","note":"С праздником","resaleValue":120}],"telegram":{"configured":true,"linked":true,"handle":"yaroslav","username":"vvvion_bot"},"push":{"messages":true,"ai":true,"subs":true,"money":true,"system":false,"calendar":true,"preview":true,"quietFrom":23,"quietTo":8},
            "away":${if (SAMPLE_KEPT) """{"months":0,"due":null,"kept":true}""" else """{"months":6,"due":"2027-07-01T09:00:00Z"}"""},"premium":{"until":"2027-01-26T10:00:00Z"},"counts":{"posts":12,"friends":24,"roles":4},"sessions":[{"id":"s1","label":"Android","at":"2026-12-26T10:00:00Z","current":true},{"id":"s2","label":"Windows, Chrome","at":"2026-12-24T10:00:00Z","current":false}]}""")
        path.startsWith("/ai/chat?id=chat-code") -> JSONObject().put("title", "Страница").put("messages", JSONArray().put(JSONObject().put("id", "q").put("role", "user").put("text", "Сделай страницу кафе").put("at", 1))
            .put(JSONObject().put("id", "w").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("text", "Готово, страница работает сразу.\n\n```html\n<!doctype html>\n<html><head><title>Кафе Прибой</title><style>body{font-family:sans-serif;background:#123;color:#fff}</style></head>\n<body><h1>Кафе Прибой</h1><p>Открыто до 22:00</p><button onclick=\"this.textContent='Стол ваш'\">Забронировать</button></body></html>\n```\n\nЦвета меняются в стилях.")))
        path.startsWith("/projects?item=") -> JSONObject().put("key", "k").put("title", "Кафе").put("fileName", "cafe.html").put("version", 1).put("history", JSONArray().put(1798300000000L).put(1798310000000L)).put("code", "<!doctype html><title>Кафе</title><body style='margin:0;font:22px sans-serif;background:linear-gradient(135deg,#1b1464,#0b4f6c);color:#fff'><div style='padding:36px'><h1>Кафе Прибой</h1><p>Открыто до 22:00</p><b style='background:#ffc27a;color:#222;padding:12px 20px;border-radius:14px'>Меню</b></div>")
        path.startsWith("/projects") -> JSONObject("""{"more":false,"projects":[{"id":"forge001","name":"Магазин пластинок","at":1798310000000,"live":true,"failed":false,"step":2,"steps":3},{"id":"forge002","name":"Кафе Прибой","at":1798300000000,"live":false,"failed":false,"step":0,"steps":0,"item":{"key":"forge:forge002","title":"Кафе Прибой","kind":"html","at":1798300000000,"versions":4,"saved":true,"auto":true,"link":"https://vvvion.space/w/x","forge":"forge002","fileName":"cafe.html","size":900,"text":""}}],
            "items":[{"key":"c1:html:a","title":"Игра с птицей","kind":"html","chatId":"chat-1","chat":"Игра на вечер","at":1798310000000,"versions":2,"saved":false,"auto":false,"fileName":"game.html","size":9000,"text":""},{"key":"c1:document:b","title":"Бетон из мочи","kind":"document","chatId":"chat-1","chat":"Презентация","at":1798300000000,"versions":1,"saved":true,"auto":false,"fileName":"beton.md","size":4200,"text":"Бетон из мочи\n\nКак бактерии выращивают кирпичи при комнатной температуре.\n\n• Меньше выбросов\n• Дешёвое сырьё\n• Кирпич за двое суток"},
            {"key":"c2:code:c","title":"backup.py","kind":"code","chatId":"chat-2","chat":"Скрипты","at":1798200000000,"versions":1,"saved":false,"auto":false,"fileName":"backup.py","size":2100,"text":"import os\nimport tarfile\n\ndef pack(path):\n    with tarfile.open('b.tar') as t:\n        t.add(path)\n    return True"},{"key":"file:1","title":"Отчёт за декабрь.docx","kind":"file","chatId":"","chat":"","at":1798100000000,"versions":1,"saved":true,"auto":true,"fileName":"Отчёт за декабрь.docx","url":"/api/disk/abcdefgh1","size":184000,"text":""}]}""")
        path == "/support" -> JSONObject("""{"agent":{"name":"VVVion Agent","image":null},"news":[{"id":"n1","title":"Приложение 4.7.0","text":"Плеер и уведомления теперь работают без сайта.","at":1798300000000},{"id":"n2","title":"Обращение принято","text":"Ответим в этом диалоге.","at":1798310000000}],"tickets":[{"id":"t1","subject":"Не приходит код","status":"open","category":"Проблема с аккаунтом","at":1798310000000}],"categories":[{"id":"tech","name":"Техническая проблема"},{"id":"idea","name":"Предложение"}]}""")
        path.startsWith("/storage?place=disk") -> JSONObject("""{"place":"disk","used":41800000,"quota":209715200,"price":300,"step":104857600,"active":true,"uploadMax":3145728,"crumbs":[],"share":null,"items":[
            {"id":"d1","folder":true,"name":"Документы","count":7},{"id":"d2","folder":true,"name":"Сайт кафе","count":4},{"id":"pic-tall","folder":false,"name":"Скриншот главной.png","size":812000,"mime":"image/png","at":"2026-12-27T09:00:00Z"},{"id":"pic-wide","folder":false,"name":"Обложка.jpg","size":420000,"mime":"image/jpeg","at":"2026-12-26T09:00:00Z"},
            {"id":"f3","folder":false,"name":"Договор аренды.docx","size":184000,"mime":"","at":"2026-12-25T09:00:00Z"},{"id":"f4","folder":false,"name":"budget-2026.xlsx","size":92000,"mime":"","at":"2026-12-24T09:00:00Z"},{"id":"f5","folder":false,"name":"Полночный эфир.mp3","size":2900000,"mime":"audio/mpeg","at":"2026-12-22T09:00:00Z"},{"id":"f6","folder":false,"name":"index.html","size":7000,"mime":"text/plain","at":"2026-12-21T09:00:00Z"}]}""")
        path.startsWith("/storage?place=mega") -> JSONObject("""{"place":"mega","used":0,"quota":2147483648,"price":900,"days":30,"until":null,"active":false,"verified":true,"ready":true,"chunk":1572864,"uploadMax":2147483648,"crumbs":[],"share":null,"items":[]}""")
        path.startsWith("/circle/shelf?tab=") -> JSONObject().put("items", JSONArray().apply { for ((id, name) in if ("tab=media" in path) listOf("pic-tall" to "a.png", "pic-wide" to "b.png", "pic-square" to "c.png", "film" to "отпуск.mp4", "pic-round" to "circle-12.mp4", "pic-tallround" to "circle-7.mp4") else listOf("f1" to "ssh-fix-commands.txt", "f2" to "budget-2026.pdf"))
            put(JSONObject().put("id", id).put("messageId", "m3").put("name", name).put("mime", if (name.endsWith("mp4")) "video/mp4" else if (name.endsWith("png")) "image/png" else "").put("size", 90_000).put("at", ago(80)).put("from", "Felmochka").put("roomId", "room-felmochka").put("room", "Felmochka")) }).put("next", JSONObject.NULL)
        path.startsWith("/ai/chat?id=chat-voice") -> JSONObject().put("title", "Голос").put("messages", JSONArray().put(JSONObject().put("id", "q").put("role", "user").put("text", "Ответь голосом, что посмотреть вечером").put("at", 1))
            .put(JSONObject().put("id", "w").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("text", "Вечером хорошо зайдёт что-то спокойное, например «Прибытие».").put("files", JSONArray("""[{"id":"v","name":"voice.ogg","mime":"audio/ogg","size":48000,"url":"/api/disk/sample-voice"}]"""))))
        path.startsWith("/search?") && "&q=" in path -> JSONObject("""{"query":"север","turned":"","services":[],"places":[{"id":"svc-weather","title":"Погода на севере","text":"Прогноз и советы","icon":"service","path":"/?place=services&svc=weather","cover":"/x/pic-square"}],"groups":[
            {"kind":"people","items":[{"id":"u1","title":"Северина Ли","note":"@severina","path":"","person":{"id":"u1","name":"Северина Ли","image":null}}]},
            {"kind":"ai","items":[{"id":"chat-1","title":"План поездки","note":"…сколько ехать до Северодвинска на поезде…","path":"/?chat=chat-1"}]},
            {"kind":"files","items":[{"id":"f1","title":"Северный проект.pdf","note":"Документы","path":"/api/disk/f1","file":{"place":"disk","id":"f1","mime":"application/pdf","size":90000,"folder":false}}]},
            {"kind":"music","items":[{"id":"artist:x","title":"Север","note":"рок, инди","path":"","image":"/x/pic-square","artist":"Север"},{"id":"s1","title":"Северный ветер","note":"Прибой","path":"","song":{"src":"/api/music/abcdefgh","file":"a.mp3","title":"Северный ветер","artist":"Прибой"}}]}]}""")
        path.startsWith("/search") -> JSONObject("""{"places":[{"id":"chat","title":"Сообщения","icon":"chat","path":"/?place=chat"},{"id":"feed","title":"Лента","icon":"feed","path":"/?place=feed"},{"id":"projects","title":"Проекты","icon":"projects","path":"/projects"},{"id":"disk","title":"Хранилище","icon":"disk","path":"/disk"},{"id":"listen","title":"Слушальня","icon":"music","path":"/?place=play&view=listen"},{"id":"bank","title":"Кошелёк","icon":"bank","path":"/?place=bank"},{"id":"settings","title":"Настройки","icon":"settings","path":"act:settings"}],
            "services":[{"id":"voice","title":"Voice Studio","text":"Синтез голоса бесплатно","cover":"/x/pic-square","fresh":false,"path":"/?place=services&svc=voice"},{"id":"alarm","title":"Будильник","text":"Таймер и секундомер","cover":"/x/pic-square","fresh":true,"path":"/?place=services&svc=alarm"},{"id":"calendar","title":"Календарь","text":"Встречи и напоминания","cover":"/x/pic-wide","fresh":true,"path":"/?place=services&svc=calendar"},{"id":"weather","title":"Погода","text":"Прогноз и советы","cover":"/x/pic-tall","fresh":false,"path":"/?place=services&svc=weather"},{"id":"new","title":"Новый сервис","text":"Появился сам, без обновления","cover":"/x/missing.webp","fresh":true,"path":"/?place=services&svc=new"},{"id":"fx","title":"Курсы валют","text":"Курсы и конвертер","cover":"/x/pic-square","fresh":false,"path":"/?place=services&svc=fx"}]}""")
        path == "/bank" -> JSONObject("""{"balance":12480,"free":12480,"number":"48201177","rate":{"baseVubPerRub":10},"loan":null,"promo":null,"invite":{"code":"YARO26","earned":600,"reward":300,"people":[{"id":"u1","name":"Айгерим","image":null},{"id":"u2","name":"Борис","image":null}]},"topup":{"ready":true,"presets":[{"rub":100,"vubli":1000,"bonusPct":0},{"rub":300,"vubli":3000,"bonusPct":0},{"rub":500,"vubli":5000,"bonusPct":0},{"rub":1000,"vubli":10000,"bonusPct":0},{"rub":2500,"vubli":25500,"bonusPct":2},{"rub":5000,"vubli":52000,"bonusPct":4,"popular":true}],"minRub":50,"maxRub":50000,"tiers":[{"fromRub":0,"vubPerRub":10},{"fromRub":2000,"vubPerRub":10.2},{"fromRub":5000,"vubPerRub":10.4},{"fromRub":10000,"vubPerRub":10.6}],"rateVersion":"f2-1"},"history":[{"id":"1","kind":"in","amount":5000,"at":"2026-12-28T06:20:00Z","title":"Пополнение"},{"id":"2","kind":"out","amount":900,"at":"2026-12-28T05:00:00Z","title":"Мегадиск"},{"id":"3","kind":"in","amount":300,"at":"2026-12-26T11:00:00Z","title":"Айгерим"}]}""")
        path.startsWith("/calendar?event=") -> JSONObject().put("event", sampleEvents().getJSONObject(1).put("reminders", JSONArray().put(JSONObject().put("minutesBefore", 30))))
        path.startsWith("/calendar?free=") -> JSONObject().put("windows", JSONArray().put(JSONObject().put("startsAt", NativeCalendarContract.iso(dayStart(System.currentTimeMillis()))).put("endsAt", NativeCalendarContract.iso(dayPlus(System.currentTimeMillis(), 1)))))
        path.startsWith("/calendar?") -> JSONObject().put("prefs", JSONObject().put("reminder", 15).put("week", 1)).put("events", sampleEvents())
        path == "/shop" -> JSONObject("""{"gifts":[{"sku":"gift:cat","title":"Космокот","price":150,"note":""},{"sku":"gift:rose","title":"Роза","price":25,"note":""},{"sku":"gift:cake","title":"Торт","price":60,"note":""},{"sku":"gift:rocket","title":"Ракета","price":300,"note":""}],"wallet":{"balance":12480},"verified":true,"mine":{"premium":"2027-01-26T10:00:00Z","vpn":"2027-01-15T10:00:00Z","mega":null},"items":[{"sku":"premium","title":"Premium","price":2500,"section":"subs","note":"30 дней"},{"sku":"vpn","title":"Connect","price":2000,"section":"subs","note":"30 дней"},{"sku":"mega","title":"Мегадиск","price":1500,"section":"storage","note":"2 ГБ, 30 дней"},{"sku":"disk","title":"Место на диске","price":1000,"section":"storage","note":"+100 МБ"},{"sku":"food:apple","title":"Яблоко","price":5,"section":"food","note":"Радость +8"},{"sku":"food:strawberry","title":"Клубника","price":6,"section":"food","note":"Радость +8"},{"sku":"food:banana","title":"Банан","price":7,"section":"food","note":"Радость +8"},{"sku":"food:milk","title":"Молоко","price":8,"section":"food","note":"Радость +8"},{"sku":"food:fish","title":"Рыбка","price":12,"section":"food","note":"Радость +8"},{"sku":"food:donut","title":"Пончик","price":14,"section":"food","note":"Радость +8"},{"sku":"food:icecream","title":"Мороженое","price":15,"section":"food","note":"Радость +8"},{"sku":"food:tea","title":"Чай с лимоном","price":10,"section":"food","note":"Радость +8"},{"sku":"food:cake","title":"Торт","price":24,"section":"food","note":"Радость +8"},{"sku":"food:pizza","title":"Пицца","price":26,"section":"food","note":"Радость +8"},{"sku":"food:sushi","title":"Суши с лососем","price":28,"section":"food","note":"Радость +8"},{"sku":"food:steak","title":"Стейк","price":34,"section":"food","note":"Радость +8"},{"sku":"food:berries","title":"Лесные ягоды","price":18,"section":"food","note":"Радость +8"},{"sku":"boost","title":"Дополнительный лимит ИИ","price":1000,"section":"ai","note":"+200 запросов и +1000 тыс. токенов на 24 часа"},{"sku":"persona:calm","title":"Спокойный","price":0,"section":"look","note":"Отвечает коротко"},{"sku":"persona:captain","title":"Капитан","price":120,"section":"look","note":"Шутит и держит курс"},{"sku":"persona:sage","title":"Мудрец","price":200,"section":"look","note":"Рассуждает неспешно"},{"sku":"persona:coach","title":"Тренер","price":150,"section":"look","note":"Подбадривает и требует"}]}""")
        path.startsWith("/services?map=") -> JSONObject().put("map", JSONObject().put("roads", (0..9).joinToString("") { "M0 ${it * 70}L1000 ${40 + it * 62}M${it * 110} 0L${60 + it * 100} 620" }).put("streets", (0..40).joinToString("") { "M0 ${it * 16}L1000 ${10 + it * 15}M${it * 26} 0L${20 + it * 25} 620" }).put("water", "M-20 420L200 380L460 460L700 400L1020 470"))
        path.startsWith("/services?news=") -> JSONObject("""{"news":[{"id":"n1","title":"В Алматы открыли новую линию метро до аэропорта","url":"https://news.example/1","source":"Tengrinews","country":"KZ","publishedAt":"2026-12-29T07:40:00Z","image":null,"description":"Дорога из центра займёт 24 минуты."},{"id":"n2","title":"Учёные показали аккумулятор, который заряжается за три минуты","url":"https://news.example/2","source":"РБК","country":"RU","publishedAt":"2026-12-29T06:10:00Z","image":null,"description":""},{"id":"n3","title":"Сборная вышла в финал зимнего турнира","url":"https://news.example/3","source":"Zakon.kz","country":"KZ","publishedAt":"2026-12-28T19:00:00Z","image":null,"description":""}]}""")
        path.startsWith("/services?") -> JSONObject("""{"ratesBase":"RUB","cities":["Алматы","Прокопьевск"],"weather":{"city":"Алматы","place":"Казахстан","temp":-4,"feels":-8,"wind":11,"humidity":71,"code":326,"advice":"Холодно: тёплая куртка и слой под ней. Шапка пригодится, если долго на улице.","more":{"pressure":1023,"visibility":6,"uv":1,"cloud":75,"windFrom":225,"gust":19},"days":[{"date":"2026-12-29","min":-9,"max":-2,"code":326,"sunrise":"08:21","sunset":"17:24","uv":1,"hours":[{"label":"00:00","temp":-8,"code":326,"rain":60,"wind":9},{"label":"03:00","temp":-9,"code":326,"rain":70,"wind":9},{"label":"06:00","temp":-8,"code":116,"rain":20,"wind":9},{"label":"09:00","temp":-5,"code":116,"rain":10,"wind":9},{"label":"12:00","temp":-2,"code":113,"rain":0,"wind":9},{"label":"15:00","temp":-2,"code":113,"rain":0,"wind":9},{"label":"18:00","temp":-4,"code":116,"rain":10,"wind":9},{"label":"21:00","temp":-6,"code":326,"rain":45,"wind":9}]},{"date":"2026-12-30","min":-11,"max":-3,"code":116,"sunrise":"08:21","sunset":"17:25","uv":1,"hours":[{"label":"00:00","temp":-10,"code":326,"rain":60,"wind":9},{"label":"03:00","temp":-11,"code":326,"rain":70,"wind":9},{"label":"06:00","temp":-10,"code":116,"rain":20,"wind":9},{"label":"09:00","temp":-7,"code":116,"rain":10,"wind":9},{"label":"12:00","temp":-4,"code":113,"rain":0,"wind":9},{"label":"15:00","temp":-4,"code":113,"rain":0,"wind":9},{"label":"18:00","temp":-6,"code":116,"rain":10,"wind":9},{"label":"21:00","temp":-8,"code":326,"rain":45,"wind":9}]},{"date":"2026-12-31","min":-6,"max":1,"code":113,"sunrise":"08:21","sunset":"17:26","uv":1,"hours":[{"label":"00:00","temp":-6,"code":326,"rain":60,"wind":9},{"label":"03:00","temp":-7,"code":326,"rain":70,"wind":9},{"label":"06:00","temp":-6,"code":116,"rain":20,"wind":9},{"label":"09:00","temp":-3,"code":116,"rain":10,"wind":9},{"label":"12:00","temp":0,"code":113,"rain":0,"wind":9},{"label":"15:00","temp":0,"code":113,"rain":0,"wind":9},{"label":"18:00","temp":-2,"code":116,"rain":10,"wind":9},{"label":"21:00","temp":-4,"code":326,"rain":45,"wind":9}]}]},"rates":[{"code":"USD","value":0.01279},{"code":"EUR","value":0.01087},{"code":"KZT","value":6.61},{"code":"CNY","value":0.0899}],"calendar":[{"id":"e1","title":"Созвон с командой","at":"2027-01-04T06:00:00Z","durationMin":30}]}""")
        path.startsWith("/studio") -> JSONObject("""{"models":[{"name":"grok","displayName":"Grok Imagine 1.5","protocol":"xai","premiumOnly":false,"dailyLimit":10,"caps":{"seconds":[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15],"aspects":["16:9","9:16","1:1","4:3"],"resolutions":["480p","720p","1080p"],"first":true,"last":true,"refs":3,"edit":true,"extend":true,"audio":true,"negative":true,"seed":true,"needsImage":false}}],"jobs":[{"id":"00000001-0000-4000-8000-000000000001","model":"grok","prompt":"Лис бежит по снежному лесу","seconds":8,"aspect":"9:16","resolution":"720p","status":"running","error":"","createdAt":"2026-12-28T06:20:00Z","mode":"create","presets":["push-in"],"negative":"","seed":null,"audio":true,"starred":false,"sourceId":null,"board":"","waits":false,"origin":"app"},{"id":"00000002-0000-4000-8000-000000000001","model":"grok","prompt":"Маяк на закате, волны","seconds":8,"aspect":"9:16","resolution":"720p","status":"done","error":"","createdAt":"2026-12-28T06:20:00Z","mode":"create","presets":["push-in"],"negative":"","seed":null,"audio":true,"starred":true,"sourceId":null,"board":"","waits":false,"origin":"app"},{"id":"00000003-0000-4000-8000-000000000001","model":"grok","prompt":"Город ночью после дождя","seconds":8,"aspect":"9:16","resolution":"720p","status":"done","error":"","createdAt":"2026-12-28T06:20:00Z","mode":"create","presets":["push-in"],"negative":"","seed":null,"audio":true,"starred":false,"sourceId":null,"board":"","waits":false,"origin":"app"},{"id":"00000004-0000-4000-8000-000000000001","model":"grok","prompt":"Танец","seconds":8,"aspect":"9:16","resolution":"720p","status":"failed","error":"Модель отклонила описание","createdAt":"2026-12-28T06:20:00Z","mode":"create","presets":["push-in"],"negative":"","seed":null,"audio":true,"starred":false,"sourceId":null,"board":"","waits":false,"origin":"app"}],"premium":true,"admin":false,"groups":[{"id":"camera","name":{"ru":"Движение камеры","en":"Camera move","kk":"Камера қозғалысы"},"single":false},{"id":"light","name":{"ru":"Свет","en":"Light","kk":"Жарық"},"single":true},{"id":"look","name":{"ru":"Стиль","en":"Look","kk":"Стиль"},"single":true}],"presets":[{"id":"push-in","group":"camera","name":{"ru":"Медленный наезд","en":"Push in","kk":"Баяу жақындау"}},{"id":"orbit","group":"camera","name":{"ru":"Облёт вокруг","en":"360 orbit","kk":"Айнала ұшу"}},{"id":"neon","group":"light","name":{"ru":"Неон","en":"Neon","kk":"Неон"}},{"id":"cinema","group":"look","name":{"ru":"Кино","en":"Cinematic","kk":"Кино"}}],"templates":[{"id":"product","name":{"ru":"Ролик товара","en":"Product clip","kk":"Тауар ролигі"},"prompt":{"ru":"Флакон духов","en":"A perfume bottle","kk":"Әтір құтысы"},"presets":["push-in"],"aspect":"1:1","seconds":6},{"id":"story","name":{"ru":"История на телефон","en":"Phone story","kk":"Телефонға тарих"},"prompt":{"ru":"Бариста","en":"A barista","kk":"Бариста"},"presets":[],"aspect":"9:16","seconds":6}]}""")
        path == "/voice" -> JSONObject("""{"providers":{"elevenlabs":true,"fish":true},"cloners":["elevenlabs","fish","siliconflow"],"tools":["change","sound","clean","design"],"samples":[{"id":"0f0e0d0c-1111-4222-8333-444455556666","name":"Ярослав","seconds":21.4,"words":"Привет"}],"voices":[{"id":"site:default","engine":"site","name":"VVVion","note":"","preview":""},{"id":"elevenlabs:abcdefgh1","engine":"elevenlabs","name":"Мария","note":"female, young","preview":"https://x.example/a.mp3"}]}""")
        path == "/connect/desk" -> JSONObject("""{"active":true,"blocked":false,"verified":true,"until":"2027-01-26T10:00:00Z","daysLeft":28,"plan":"base","autoRenew":true,"balance":12480,"link":"https://vvvion.space/api/vpn/sample-sample-sample","usedBytes":41000000000,"trafficBytes":107374182400,"usageDays":[{"day":"2026-12-29","upload":9000000,"download":41000000}],"deviceCap":3,"trial":null,"plans":[{"id":"base","title":"Базовый","price":2000,"days":30,"trafficBytes":107374182400,"deviceCap":3,"current":true,"canSwitch":true,"reason":""},{"id":"family","title":"Семейный","price":4500,"days":30,"trafficBytes":322122547200,"deviceCap":8,"current":false,"canSwitch":false,"reason":"Сменить можно в последние 3 дня"}],"devices":[{"id":"d1aaaaaaa","name":"Ноутбук","link":"https://vvvion.space/api/vpn/sample-laptop-sample","lastPull":null}]}""")
        path == "/music" -> JSONObject("""{"lists":[{"id":"l1","kind":"liked","name":"Любимое","count":12}],"liked":[]}""")
        path.startsWith("/ai/chat?id=chat-card-one") -> JSONObject().put("title", "Сводка").put("messages", JSONArray().put(JSONObject().put("id", "w").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("text", "```vvvion-card\n<section><header><h3>Итоги недели</h3><p class=\"muted\">Обновлено сегодня</p></header><div class=\"grid\"><div class=\"metric\"><span class=\"label\">Откликов</span><strong class=\"value\">128</strong><span class=\"positive\">+12%</span></div><div class=\"metric\"><span class=\"label\">Ответов</span><strong class=\"value\">31</strong><span class=\"warning\">−4%</span></div></div><div class=\"summary\"><p>Лучше всего идут отклики <strong>до 11:00</strong>. <span class=\"badge\">совет</span></p></div><table><thead><tr><th>Площадка</th><th>Ответов</th></tr></thead><tbody><tr><td>hh.kz</td><td>24</td></tr><tr><td>LinkedIn</td><td>7</td></tr></tbody></table></section>\n```")))
        path.startsWith("/ai/chat?id=chat-cards") -> JSONObject().put("title", "Сводка").put("messages", JSONArray().put(JSONObject().put("id", "q").put("role", "user").put("text", "Собери сводку по откликам").put("at", 1))
            .put(JSONObject().put("id", "w").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("text", "Вот сводка.\n\n```vvvion-card\n<section><header><h3>Итоги недели</h3><p class=\"muted\">Обновлено сегодня</p></header><div class=\"grid\"><div class=\"metric\"><span class=\"label\">Откликов</span><strong class=\"value\">128</strong><span class=\"positive\">+12%</span></div><div class=\"metric\"><span class=\"label\">Ответов</span><strong class=\"value\">31</strong><span class=\"warning\">−4%</span></div></div><div class=\"summary\"><p>Лучше всего идут отклики <strong>до 11:00</strong>. <span class=\"badge\">совет</span></p></div><table><thead><tr><th>Площадка</th><th>Ответов</th></tr></thead><tbody><tr><td>hh.kz</td><td>24</td></tr><tr><td>LinkedIn</td><td>7</td></tr></tbody></table></section>\n```\n\nДоля ответов ${"$"}p = \\frac{31}{128} \\approx 24\\%${"$"}, а формула роста:\n\n${"$$"}r = \\sqrt[n]{\\frac{x_n}{x_0}} - 1${"$$"}\n\n- [x] Собрать отклики\n- [ ] Написать пятерым\n\n```calc\n31/128*100\n```\n\nФайлы готовы.")
                .put("steps", JSONArray("""[{"id":"1","tool":"web_search","detail":"отклики на вакансии","status":"done","ms":2300,"note":"5","links":[{"title":"hh.kz","url":"https://hh.kz"}]},{"id":"2","tool":"calculate","detail":"31/128","status":"done"},{"id":"3","tool":"make_documents","detail":"Сводка.xlsx","status":"done","ms":4100}]"""))
                .put("files", JSONArray("""[{"id":"f1","name":"Сводка откликов.xlsx","mime":"","size":18400,"url":"/api/disk/sample-file-1"},{"id":"f2","name":"Разбор голосом.mp3","mime":"audio/mpeg","size":2400000,"url":"/api/disk/sample-file-2"}]"""))
                .put("usage", JSONObject("""{"in":1200,"out":640,"think":90}"""))))
        path.startsWith("/ai/task") -> JSONObject().put("task", JSONObject("""{"id":"t","title":"Собрать отчёт о рынке подкастов","status":"running","plan":[{"title":"Найти источники","status":"done"},{"title":"Сравнить цифры","status":"doing"},{"title":"Собрать файл Word","status":"todo"}],"steps":[{"id":"1","tool":"web_search","detail":"podcast market 2026","status":"done"},{"id":"2","tool":"fetch_url","detail":"edisonresearch.com","status":"running"}],"question":null,"result":"","images":[],"files":[],"next":[],"canResume":false,"rev":3}"""))
        path.startsWith("/ai/chat?id=chat-task") -> JSONObject().put("title", "Отчёт").put("messages", JSONArray().put(JSONObject().put("id", "q").put("role", "user").put("text", "Собери отчёт о рынке подкастов").put("at", 1).put("modelReaction", "thumbs"))
            .put(JSONObject().put("id", "w").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("text", "Взялся за задание. Результат появится здесь.").put("taskId", "t")))
        path.startsWith("/ai/chat?id=chat-question") -> JSONObject().put("title", "Логотип").put("messages", JSONArray().put(JSONObject().put("id", "q").put("role", "user").put("text", "Придумай логотип").put("at", 1))
            .put(JSONObject().put("id", "w").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("reasoning", "Нужно узнать стиль.").put("reactions", JSONArray().put("heart")).put("text", "Уточню одну вещь.\n\n```vvvion-question\n{\"v\":1,\"steps\":[{\"id\":\"a\",\"title\":\"Какой стиль ближе?\",\"type\":\"single\",\"allowCustom\":true,\"options\":[{\"id\":\"1\",\"label\":\"Строгий\",\"hint\":\"Линии и воздух\"},{\"id\":\"2\",\"label\":\"Игривый\"}]}]}\n```")))
        path.startsWith("/circle/room?") -> JSONObject().put("hasMore", false).put("rows", JSONArray()
            .put(message("m1", true, "Посмотри вакансию https://hh.kz/vacancy/140210611 и приложение https://hh.kz/mobile", 1500))
            .put(message("m2", false, "Круто, сейчас гляну! Скинь ещё команды для SSH и голосовое с пояснением", 1490) { put("likes", 1); put("liked", true) })
            .put(message("m3", true, "", 60) { put("files", file("f1", "ssh-fix-commands.txt", "text/plain", 7100)) })
            .put(message("m4", true, "", 55) { put("files", file("v1", "voice.ogg", "audio/ogg", 99_000)) })
            .put(message("m5", false, "", 50) { put("files", file("f2", "budget-2026.pdf", "application/pdf", 1_468_006)) })
            .put(message("m6", true, "- Обсудили вакансию на **hh.kz**\n- Команды SSH лежат в `ssh-fix-commands.txt`", 20) { put("ai", true) })
            .put(message("m7", false, "Супер, спасибо", 6) { put("replyTo", JSONObject().put("id", "m3").put("name", "Ярослав").put("body", "")); put("editedAt", ago(5)) })
            .put(message("m8", true, "Завтра созвон в 11:00, ок?", 2)))
        path.startsWith("/circle/peek") -> JSONObject().put("text", "# Перезапуск и проверка SSH\nsudo systemctl restart sshd\nsudo ufw allow 22/tcp && ufw status")
        path.startsWith("/circle/link") -> JSONObject().put("title", "Мобильные приложения, HeadHunter").put("description", "Откликайтесь на вакансии и общайтесь с работодателями.")
        path == "/circle/stickers" -> JSONObject().put("packs", JSONArray().put(JSONObject().put("id", "cats").put("title", "Коты").put("items", JSONArray().put(JSONObject().put("code", "cat").put("url", "").put("label", "Кот")))))
        path == "/models" -> JSONObject("""{"default":"m","models":[{"id":"m","displayName":"GPT-5","type":"chat","contextKb":400,"premium":false}]}""")
        path.startsWith("/ai/chats") -> {
            val mark = if (later && screen in setOf("sync", "gone")) "two" else "one"
            if (path.endsWith("stamp=$mark")) JSONObject().put("same", true).put("stamp", mark)
            else JSONObject().put("stamp", mark).put("chats", JSONArray().apply {
                put(JSONObject().put("id", "chat-sample-1").put("title", "План релиза").put("preview", "Готово").put("at", began).put("pinned", true))
                if (screen in setOf("sync", "gone") && !(screen == "gone" && mark == "two")) put(JSONObject().put("id", "chat-shared").put("title", "Поездка").put("preview", "Билеты").put("at", if (mark == "two") began + 1 else began - 1))
                put(JSONObject().put("id", "chat-sample-2").put("title", "Рецепт на вечер").put("preview", "Паста с томатами").put("at", began - 90_000_000).put("unread", true))
            })
        }
        path.startsWith("/ai/chat?id=chat-shared") -> if (screen == "gone" && later) throw WireError(404, "gone") else JSONObject().put("title", "Поездка").put("messages", JSONArray().apply {
            put(JSONObject().put("id", "s1").put("role", "user").put("text", "Сколько ехать до Боровое?").put("at", 1))
            put(JSONObject().put("id", "s2").put("role", "assistant").put("text", if (later) "Около трёх часов." else "Этот ответ удалят в браузере.").put("at", 2))
            if (later) { put(JSONObject().put("id", "s3").put("role", "user").put("text", "Вопрос из браузера").put("at", 3)); put(JSONObject().put("id", "s4").put("role", "assistant").put("text", "Ответ, который пришёл сам.").put("at", 4)) }
        })
        path.startsWith("/ai/chat?") -> JSONObject().put("title", "План релиза").put("messages", JSONArray()
            .put(JSONObject().put("id", "a1").put("role", "user").put("text", "Сравни два способа выкатки и дай команду").put("at", 1))
            .put(JSONObject().put("id", "a2").put("role", "assistant").put("modelLabel", "GPT-5").put("at", 2).put("text", "## Коротко\nБерите **синий и зелёный** вариант: откат занимает секунды.\n\n| Способ | Откат | Память |\n|---|---|---|\n| Замена | минуты | меньше |\n| Два сервера | секунды | больше |\n\n```bash\n# проверка\nsystemctl status caddy\n```\n\n1. Проверьте место на диске\n2. Запустите новую версию")
                .put("steps", JSONArray().put(JSONObject().put("id", "s").put("label", "Ищу в интернете").put("detail", "blue green deploy").put("status", "done"))).put("sources", JSONArray().put(JSONObject().put("title", "Blue-green deployment").put("url", "https://martinfowler.com/bliki/BlueGreenDeployment.html")))))
        path == "/apikeys" -> JSONObject("""{"enabled":true,"premium":true,"maxKeys":5,"usage":{"requests":412,"tokens":186400,"images":3},"limits":{"requests":2000,"tokens":1000000,"images":0,"perMinute":60},"openaiBase":"https://api.vvvion.space/v1","anthropicBase":"https://api.vvvion.space",
            "keys":[{"id":"k1","name":"Cursor","mask":"vvvion-sk-a7Qz…9fKd","at":1798000000000,"usedAt":1798540000000,"requests":388},{"id":"k2","name":"Сервер отчётов","mask":"vvvion-sk-Zt31…x0Pw","at":1797000000000,"usedAt":0,"requests":0}],
            "models":[{"id":"gpt-5","name":"GPT-5","type":"chat"},{"id":"claude-opus","name":"Claude Opus","type":"chat"},{"id":"flux","name":"Flux","type":"image"}]}""")
        path == "/pet" -> pet()
        path == "/pet?look=all" -> JSONObject().put("limit", 5).put("left", 3).put("looks", JSONArray().apply { for (at in 0 until looks.length()) put(sampleLook(at)) })
        // A drawing that grows by two parts at every question and is ready in the end.
        path.startsWith("/pet?look=") -> { drawn += 2; val whole = looks.getJSONArray(2); val some = JSONArray().apply { for (at in 0 until minOf(drawn, whole.length())) put(whole.get(at)) }; val ready = drawn >= whole.length() + 2
            if (ready) worn = 2; JSONObject().put("id", "l2").put("state", if (ready) "ready" else "drawing").put("code", some) }
        path == "/ai/settings" -> JSONObject("""{"name":"Искорка","usualName":"VVVion","face":"spark","prompt":"Отвечай коротко и с примером.","voice":true,"voiceReady":true,"memory":{"ok":true,"on":true,"rows":[{"id":"f1","text":"город: Алматы","at":"2026-12-20T10:00:00Z"},{"id":"f2","text":"проект: VVVion Space","at":"2026-12-19T10:00:00Z"}]},
            "mcp":{"max":8,"rows":[{"id":"m1","name":"DeepWiki","endpoint":"https://mcp.deepwiki.com/mcp","about":"Вопросы по любому открытому репозиторию GitHub","on":true,"always":false,"ok":true,"secret":false,"revision":1,"tools":[{"name":"ask_question","on":true,"reads":true}],"blocked":0}],"cards":[{"id":"exa","name":"Exa","endpoint":"https://mcp.exa.ai/mcp","about":"Поиск в интернете"}]},
            "interests":{"topics":["code","music"],"tone":"short","allTopics":[{"id":"code","label":"Код"},{"id":"science","label":"Наука"},{"id":"music","label":"Музыка"},{"id":"cinema","label":"Кино"}],"allTones":[{"id":"short","label":"Коротко"},{"id":"clear","label":"По делу"}]}}""").put("look", if (worn >= 0) sampleLook(worn) else JSONObject.NULL)
        path.startsWith("/article?") -> JSONObject("""{"url":"https://news.example/1","article":{"title":"В Алматы открыли новую линию метро до аэропорта","author":"Айжан Серикова","image":"","site":"news.example","url":"https://news.example/1","blocks":[{"kind":"p","text":"Первый поезд отправился со станции «Жибек Жолы» в шесть утра. Дорога до терминала занимает двадцать семь минут, поезда идут каждые восемь минут."},{"kind":"h","text":"Сколько стоит проезд"},{"kind":"p","text":"Билет стоит столько же, сколько в городе. Пересадка на автобус в течение часа бесплатная."},{"kind":"q","text":"«Мы ждали этого дня одиннадцать лет», сказал главный инженер проекта."},{"kind":"li","text":"Пять новых станций"},{"kind":"li","text":"Лифты на каждой платформе"}]}}""")
        else -> JSONObject()
    }
    /** A career in the middle of the road; "game-career-up" stands before a promotion, "game-career-meet" has only begun. */
    private fun career(): JSONObject { val now = System.currentTimeMillis(); return JSONObject("""{"now":$now,"vub":0,"away":0,"awayFor":0,"state":${if (screen == "game-career-meet") """{"stage":1,"xp":0,"cash":0,"total":0,"taps":0,"up":{},"gear":[],"heart":0,"drive":0,"branches":0,"room":60,"orders":0,"day":"","did":[0,0,0],"paid":false,"at":$now,"orderAt":${now + 20_000}}""" else """{"stage":6,"xp":${if (screen == "game-career-up") "9e12" else "27200000"},"cash":113400,"total":60000000,"taps":3140,"up":{"smile":12,"helper":7},"gear":["cup","gloves"],"heart":3,"drive":2,"branches":0,"room":900,"orders":6,"day":"","did":[0,0,0],"paid":false,"at":$now,"orderAt":0}"""}}""") }
    private var joy = if (screen == "pet-gift") 74 else 41
    private var apples = 12
    private val looks by lazy { JSONArray(context.assets.open("looks.json").use { String(it.readBytes()) }) }
    private var worn = if (screen.endsWith("-look")) 1 else -1
    private var drawn = 0
    private fun sampleLook(at: Int) = JSONObject().put("id", "l$at").put("title", listOf("Лис в шарфе", "Кот учёный", "Дракончик", "Сова-пилот")[at]).put("code", looks.getJSONArray(at))
    /** A pet that really eats, so that the whole meal can be looked at. */
    private fun pet(gained: Int = 0) = JSONObject("""{"face":"spark","name":"${if (screen == "pet-gift") "Рыжик" else ""}","joy":$joy,"mood":"${if (joy >= 80) "glad" else "calm"}","good":80,"full":false,"favorite":"sushi","strokes":3,"treat":"banana","caredToday":${joy >= 80},
        "path":{"day":${if (joy >= 80) 7 else 6},"days":30,"streak":6,"best":9,"rests":1,"marks":[{"day":3,"vubli":20,"premiumDays":0,"badge":null,"done":true},{"day":7,"vubli":50,"premiumDays":0,"badge":"pet-week","done":${joy >= 80}},{"day":14,"vubli":100,"premiumDays":0,"badge":null,"done":false},{"day":21,"vubli":150,"premiumDays":0,"badge":null,"done":false},{"day":30,"vubli":0,"premiumDays":14,"badge":"pet-month","done":false}]},
        "foods":[{"id":"apple","price":5,"joy":8,"count":$apples},{"id":"banana","price":7,"joy":10,"count":0},{"id":"sushi","price":28,"joy":51,"count":2},{"id":"donut","price":12,"joy":16,"count":40},{"id":"pizza","price":20,"joy":25,"count":0},{"id":"ice-cream","price":15,"joy":19,"count":100}],
        "remind":true,"verified":true,"balance":12480,"gained":$gained${if (gained > 0 && joy >= 80) ""","gifts":[{"day":7,"vubli":50,"premiumDays":0,"badge":"pet-week"}]""" else ""}}""").apply { put("look", if (worn >= 0) sampleLook(worn) else JSONObject.NULL) }
    private val bought = mutableListOf("balcony", "klove", "kiss", "night")
    /** The shelf of the novel: each screen opens the book on its own page. */
    private fun novella(body: JSONObject): JSONObject { if (body.optString("action") == "novella-buy") bought += body.optString("id")
        val page = JSONObject(context.assets.open("novella/saves.json").use { String(it.readBytes()) }).optJSONObject(screen.removePrefix("novella-"))
        if (screen == "novella-ask") bought -= "night"
        if (page != null && body.optString("action") == "novella-open") bought += listOf("wear-velvet", "wear-lace", "wear-emerald").filter { it != "wear-emerald" || screen != "novella-wear" }
        return JSONObject().put("save", if (body.optJSONArray("picks") != null) JSONObject().put("picks", body.getJSONArray("picks")).put("at", body.optInt("at")) else page ?: JSONObject.NULL).put("look", body.optJSONObject("look") ?: JSONObject()).put("adult", page != null || body.optBoolean("adult"))
            .put("owned", JSONArray(bought.distinct())).put("wins", JSONArray(listOf("boat"))).put("endings", JSONArray(listOf("two"))).put("chapters", JSONArray()).put("balance", 12480).put("vub", if (screen == "novella-finish" && body.optString("action") == "novella-keep") 20 else 0) }
    override suspend fun post(path: String, body: JSONObject, key: String): JSONObject { delay(150); return if (body.optString("action").startsWith("novella")) novella(body) else if (body.optString("action") == "later-list") JSONObject().put("rows", JSONArray().put(JSONObject().put("id", "l1").put("text", "С Новым годом!").put("dueAt", stamp.format(Date(System.currentTimeMillis() + 7_200_000))))) else if (path == "/leisure") (if (body.optString("action") == "run-open") JSONObject().put("id", "r1").put("game", body.optString("game").ifEmpty { "garden" }).put("seed", 77) else if (body.optString("action").startsWith("career")) career() else JSONObject().put("ok", true)) else if (path == "/pet" && body.optString("action") == "look-draw") { drawn = 0; JSONObject().put("id", "l2") } else if (path == "/pet") { if (body.optString("action") == "look-wear") worn = body.optString("id").removePrefix("l").toIntOrNull() ?: -1;  val eats = body.optString("action") == "feed"; if (eats) { joy += 8; apples-- }; pet(if (eats) 8 else 0) } else if (path == "/circle/ask") JSONObject().put("model", "GPT-5").put("text", "- Обсудили вакансию на **hh.kz**.\n- Передан файл **ssh-fix-commands.txt**.\n- Созвон **завтра в 11:00**, ответа ещё нет.") else JSONObject().put("id", "x-${System.nanoTime()}") }
    override fun events(path: String, body: JSONObject?, key: String, after: String): Flow<ServerEvent> = flow {
        if (path != "/chat") { delay(60_000); return@flow }
        // Uneven pieces, as the network brings them.
        if (body?.toString().orEmpty().contains("поток")) {
            val words = "## Как растёт ответ\n\nТекст приходит **рваными** кусками, а на экране пишется ровно. ".plus("Каждая новая строка поднимает беседу плавно, без скачка, и вибрация идёт за словами. ".repeat(5)) + "\n\n" + (1..6).joinToString("\n") { "$it. Пункт списка с **важным** словом и `кодом`" } + "\n\n| Год | Итог |\n|---|---|\n| 2025 | начали |\n| 2026 | закончили |\n\nКонец потока."
            var at = 0
            while (at < words.length) { val piece = minOf(words.length, at + 18 + (at * 7) % 70); emit(ServerEvent("", JSONObject().put("delta", words.substring(at, piece)).toString(), "$piece")); at = piece; delay(150L + (at * 13) % 420) }
            emit(ServerEvent("", """{"done":true}""", "end")); return@flow
        }
        for (part in listOf("Решили ", "созвониться ", "**завтра в 11:00**.")) { delay(120); emit(ServerEvent("", JSONObject().put("delta", part).toString(), "1")) }
        emit(ServerEvent("", """{"done":true}""", "2"))
    }
    override suspend fun download(path: String, into: File, onProgress: (Float) -> Unit) { if ("id=circle" !in path) throw WireError(0, "sample"); into.parentFile?.mkdirs(); sample(context, "circle.mp4").copyTo(into, true) }
    override suspend fun fetch(address: String, into: File) { if ("/api/books/" in address) { into.writeText(SAMPLE_BOOK); return }; if ("sample-voice" !in address && "play=1" !in address) throw WireError(0, "sample"); into.parentFile?.mkdirs(); sample(context, "circle.mp4").copyTo(into, true) }
    override suspend fun transcribe(file: File, mime: String) = ""
    override fun picture(address: String) = Regex("(?:id=|/)pic-([a-z0-9]+)").find(address)?.groupValues?.get(1)?.let { when (it) { "tall", "tall2" -> shot(it, 540, 1170); "square" -> shot(it, 600, 600); else -> shot(it, 960, 540) } } ?: address
}
