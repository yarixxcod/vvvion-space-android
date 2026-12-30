package space.vvvion.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal data class Fact(val id: String, val text: String, val at: String)
internal data class PlugTool(val name: String, val on: Boolean, val reads: Boolean)
internal data class PlugRow(val id: String, val name: String, val endpoint: String, val about: String, val on: Boolean, val always: Boolean, val ok: Boolean, val secret: Boolean, val revision: Int, val tools: List<PlugTool>, val blocked: Int)
internal data class PlugCard(val name: String, val endpoint: String, val about: String)
/** Everything of the page "Настройки ИИ-чата" that belongs to the account. */
internal data class AiSetup(
    val name: String, val usualName: String, val face: AiFaceKind, val prompt: String, val voice: Boolean, val voiceReady: Boolean,
    val memoryOk: Boolean, val memoryOn: Boolean, val facts: List<Fact>, val plugs: List<PlugRow>, val cards: List<PlugCard>, val plugMax: Int,
    val topics: Set<String>, val tone: String, val allTopics: List<Pair<String, String>>, val allTones: List<Pair<String, String>>,
)
private fun names(all: JSONArray?) = all.each { it.optString("id") to it.optString("label") }
internal fun readSetup(row: JSONObject): AiSetup {
    val memory = row.optJSONObject("memory") ?: JSONObject(); val mcp = row.optJSONObject("mcp") ?: JSONObject(); val likes = row.optJSONObject("interests") ?: JSONObject()
    return AiSetup(row.optString("name"), row.optString("usualName").ifEmpty { "VVVion" }, AiFaceKind.of(row.optString("face")), row.optString("prompt"), row.optBoolean("voice"), row.optBoolean("voiceReady"),
        memory.optBoolean("ok"), memory.optBoolean("on"), memory.optJSONArray("rows").each { Fact(it.optString("id"), it.optString("text"), it.optString("at")) },
        mcp.optJSONArray("rows").each { one -> PlugRow(one.optString("id"), one.optString("name"), one.optString("endpoint"), one.optString("about"), one.optBoolean("on"), one.optBoolean("always"), one.optBoolean("ok"), one.optBoolean("secret"), one.optInt("revision"),
            one.optJSONArray("tools").each { PlugTool(it.optString("name"), it.optBoolean("on"), it.optBoolean("reads")) }, one.optInt("blocked")) },
        mcp.optJSONArray("cards").each { PlugCard(it.optString("name"), it.optString("endpoint"), it.optString("about")) }, mcp.optInt("max", 8),
        likes.optJSONArray("topics").let { list -> (0 until (list?.length() ?: 0)).map { list!!.optString(it) }.toSet() }, likes.optString("tone").ifEmpty { "clear" }, names(likes.optJSONArray("allTopics")), names(likes.optJSONArray("allTones")))
}

/** The settings of the assistant in the account. The face is kept in the phone too: it stands beside every answer from the first moment. */
internal class SetupStore(private val scope: CoroutineScope, private val wire: ChatWire, private val context: Context) {
    private val prefs = context.getSharedPreferences("nativeChats", Context.MODE_PRIVATE)
    var now by mutableStateOf<AiSetup?>(null); private set
    var face by mutableStateOf(AiFaceKind.of(prefs.getString("aiFace", null))); private set
    var problem by mutableStateOf<String?>(null); private set
    /** The server is older than this screen. */
    var missing by mutableStateOf(false); private set
    /** What is being saved: "face", "name", "memory", … */
    var busy by mutableStateOf(""); private set
    private var askedAt = 0L

    /** The look made for the account; while it is worn it stands wherever the face would. */
    var look by mutableStateOf(try { prefs.getString("aiLook", null)?.let { readLookCard(JSONObject(it)) } } catch (_: org.json.JSONException) { null }); private set
    var onLook: (LookCard?) -> Unit = { }
    /** All looks of the account, for the places where a face is chosen. */
    var looks by mutableStateOf<List<LookCard>>(emptyList()); private set
    private var kept: Triple<AiFaceKind, LookCard?, Skin>? = null
    /** Who the assistant is now: the face, or the look over it. */
    val skin: Skin get() { val worn = look.takeIf { wire.signedIn() }; val one = kept; if (one != null && one.first == face && one.second === worn) return one.third; return Skin(face, worn?.code).also { kept = Triple(face, worn, it) } }
    val title: String get() = look.takeIf { wire.signedIn() }?.let { it.title.ifEmpty { tr("Мой облик", "My look", "Менің келбетім") } } ?: face.title
    /** What the server says is worn. */
    fun dressed(row: JSONObject?) {
        val next = readLookCard(row)
        prefs.edit().apply { if (next == null) remove("aiLook") else putString("aiLook", JSONObject().put("id", next.id).put("title", next.title).put("code", row!!.optJSONArray("code")).toString()) }.apply()
        if (next?.id != look?.id) look = next
    }
    suspend fun loadLooks() { if (!wire.signedIn()) return; try { looks = readLookShelf(wire.get("/pet?look=all"))?.looks.orEmpty() } catch (_: WireError) { /* the ready faces are here anyway */ } }
    fun wear(card: LookCard) {
        if (busy.isNotEmpty() || look?.id == card.id) return
        val before = look
        look = card; onLook(card); busy = "face"
        scope.launch { try { dressed(wire.post("/pet", body("action" to "look-wear", "id" to card.id)).optJSONObject("look")) } catch (error: WireError) { look = before; onLook(before); context.toast(error.message.orEmpty()) } finally { busy = "" } }
    }

    private fun lay(row: JSONObject) { val next = readSetup(row); now = next; keep(next.face); if (row.has("look")) { dressed(row.optJSONObject("look")); onLook(look) }; problem = null; missing = false }
    private fun keep(next: AiFaceKind) { face = next; prefs.edit().putString("aiFace", next.id).apply() }
    fun wake(rest: Long = 60_000) { val at = android.os.SystemClock.elapsedRealtime(); if (!wire.signedIn() || askedAt > 0 && at - askedAt < rest) return; askedAt = at; scope.launch { load() } }
    suspend fun load() { try { lay(wire.get("/ai/settings")) } catch (error: WireError) { askedAt = 0; if (error.status == 404) missing = true else problem = error.message } }
    private fun act(what: String, row: JSONObject, undo: () -> Unit = { }, done: () -> Unit = { }) {
        if (busy.isNotEmpty()) return
        busy = what
        scope.launch {
            try { lay(wire.post("/ai/settings", row)); done() } catch (error: WireError) { undo(); context.toast(error.message.orEmpty()) } finally { busy = "" }
        }
    }
    fun wear(next: AiFaceKind) {
        if (busy.isNotEmpty()) return
        val before = face; val worn = look
        keep(next); look = null; onLook(null)
        act("face", body("action" to "save", "face" to next.id), { keep(before); look = worn; onLook(worn) }) { if (look == null) prefs.edit().remove("aiLook").apply() }
    }
    fun speak(on: Boolean) { val before = now ?: return; now = before.copy(voice = on); act("voice", body("action" to "save", "voice" to on), { now = before }) }
    fun rename(name: String, done: () -> Unit) = act("name", body("action" to "name", "name" to name.trim()), done = done)
    fun teach(text: String, done: () -> Unit) = act("prompt", body("action" to "save", "prompt" to text.trim()), done = done)
    fun memory(on: Boolean) = act("memory", body("action" to "memory", "edit" to body("enabledTouched" to true, "enabled" to on)))
    fun recall(fact: Fact?, text: String, done: () -> Unit) = act("fact", body("action" to "memory", "edit" to body("upserts" to JSONArray().put(body("id" to (fact?.id ?: java.util.UUID.randomUUID().toString()), "text" to text.trim(), "updatedAt" to isoNow())))), done = done)
    fun forget(all: List<Fact>) = act("fact", body("action" to "memory", "edit" to body("deletes" to JSONArray().apply { all.forEach { put(body("id" to it.id, "seenUpdatedAt" to it.at)) } })))
    fun likes(topics: Set<String>, tone: String) { val before = now ?: return; now = before.copy(topics = topics, tone = tone); act("likes", body("action" to "interests", "topics" to JSONArray(topics.toList()), "tone" to tone), { now = before }) }
    private fun plug(change: JSONObject, done: () -> Unit = { }) = act("plug", body("action" to "mcp", "change" to change), done = done)
    fun join(name: String, address: String, token: String, done: () -> Unit) = plug(body("action" to "add", "endpoint" to address.trim(), "label" to name.trim().take(40), "token" to token.trim().ifEmpty { null }), done)
    fun set(row: PlugRow, on: Boolean = row.on, always: Boolean = row.always, tools: List<PlugTool> = row.tools) = plug(body("action" to "update", "id" to row.id, "revision" to row.revision, "enabled" to on, "mode" to if (always) "always" else "auto", "enabledTools" to JSONArray(tools.filter { it.on }.map { it.name })))
    fun check(row: PlugRow, token: String = "", drop: Boolean = false, done: () -> Unit = { }) = plug(body("action" to "refresh", "id" to row.id, "revision" to row.revision, "token" to token.trim().ifEmpty { null }, "removeToken" to if (drop) true else null), done)
    fun leave(row: PlugRow, done: () -> Unit) = plug(body("action" to "remove", "id" to row.id, "revision" to row.revision), done)
}
private fun isoNow() = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())

/** A window over everything with a title and a way back. */
@Composable
internal fun WindowPage(title: String, onClose: () -> Unit, deep: Boolean = false, more: @Composable RowScope.() -> Unit = { }, content: @Composable BoxScope.() -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val p = LocalPalette.current
    val window = (androidx.compose.ui.platform.LocalView.current.parent as? DialogWindowProvider)?.window
    LaunchedEffect(window, p.light) { if (window != null) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = p.light; isAppearanceLightNavigationBars = p.light } }
    Box(Modifier.fillMaxSize().background(p.bg).tapBuzz(LocalContext.current).safeDrawingPadding().imePadding(), Alignment.TopCenter) { Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            IsleButton(if (deep) Icons.Back else Icons.Close, if (deep) tr("Назад", "Back", "Артқа") else tr("Закрыть", "Close", "Жабу"), onClose)
            Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            more()
        }
        Box(Modifier.weight(1f).fillMaxWidth(), content = content)
    } }
}
/** A place for several lines of text. */
@Composable
internal fun Lines(value: String, hint: String, most: Int, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    Box(modifier.fillMaxWidth().heightIn(min = 108.dp).clip(RoundedCornerShape(16.dp)).background(p.well).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(14.dp)) { Field(value, { onChange(it.take(most)) }, hint, Modifier.fillMaxWidth(), lines = 14) }
}

@Composable
internal fun AiSettingsScreen(store: AiStore, onPet: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val setup = store.setup
    var stage by remember { mutableStateOf(false) }
    var plug by remember { mutableStateOf<String?>(null) }
    var joining by remember { mutableStateOf(false) }
    var fact by remember { mutableStateOf<Fact?>(null) }
    var facts by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { setup.load() }
    WindowPage(tr("Настройки ИИ-чата", "AI chat settings", "ЖИ чат баптаулары"), onClose) {
        val now = setup.now
        Column(Modifier.fillMaxSize().softTop().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 32.dp), Arrangement.spacedBy(12.dp)) {
            Portrait(setup) { stage = true }
            Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(6.dp)) { ActionRow(Lucide.Heart, tr("Покормить", "Feed it", "Тамақтандыру"), note = tr("Это ваш вион: за заботу он приносит награды", "It is your vion: care for it and it brings rewards", "Бұл сіздің вионыңыз: қамқорлық үшін сыйлық әкеледі"), onClick = onPet) }
            if (now == null) {
                if (setup.missing || setup.problem != null) Hint(tr("Остальное не загрузилось", "The rest did not load", "Қалғаны жүктелмеді"), if (setup.missing) tr("Сервер ещё не обновлён.", "The server is not updated yet.", "Сервер әлі жаңартылмаған.") else setup.problem, action = tr("Повторить", "Try again", "Қайталау")) { scope.launch { setup.load() } }
                else Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { Spinner(34.dp) }
            } else {
                Words(setup, now)
                Card { SwitchRow(Lucide.Waves, tr("Живые голосовые", "Voice replies", "Жанды дауыстық жауаптар"), if (now.voiceReady) tr("Иногда отвечает коротким голосовым. Слова под кнопкой «Аа».", "Sometimes answers with a short voice message. The words are under “Aa”.", "Кейде қысқа дауыспен жауап береді.") else tr("Озвучка на сервере сейчас недоступна, ответы будут текстом.", "Speech is unavailable on the server now, answers stay text.", "Дыбыстау қазір қолжетімсіз."), now.voice) { setup.speak(it) } }
            }
            Skills(store)
            if (now != null) {
                Plugs(now, { plug = it.id }, { joining = true }) { setup.set(it, on = !it.on) }
                PartHead(tr("Память", "Memory", "Жад"))
                Card {
                    SwitchRow(Lucide.Brain, tr("Помнить обо мне", "Remember me", "Мен туралы есте сақтау"), if (now.memoryOk) tr("Факты, которые ИИ учитывает во всех чатах", "Facts the AI uses in every chat", "ЖИ барлық чатта ескеретін деректер") else tr("Память сейчас недоступна", "Memory is unavailable now", "Жад қазір қолжетімсіз"), now.memoryOn) { if (now.memoryOk) setup.memory(it) }
                    for (one in now.facts.take(if (facts) 100 else 4)) Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(one.text, Modifier.weight(1f).padding(vertical = 8.dp), fontSize = 15.sp, lineHeight = 21.sp)
                        RoundButton(Icons.Edit, tr("Изменить", "Edit", "Өзгерту"), { fact = one }); RoundButton(Icons.Trash, tr("Забыть", "Forget", "Ұмыту"), { setup.forget(listOf(one)) }, enabled = setup.busy.isEmpty())
                    }
                    if (now.facts.size > 4) ActionRow(Lucide.Chevron, if (facts) tr("Свернуть", "Show less", "Жию") else tr("Показать все: ", "Show all: ", "Барлығын көрсету: ") + now.facts.size) { facts = !facts }
                    if (now.memoryOk) ActionRow(Icons.Plus, tr("Добавить факт", "Add a fact", "Дерек қосу")) { fact = Fact("", "", "") }
                }
                PartHead(tr("Вопросы на главной", "Questions on the main screen", "Басты беттегі сұрақтар"))
                Column(Modifier.fillMaxWidth().plate(p, round = 24.dp).padding(14.dp), Arrangement.spacedBy(10.dp)) {
                    Text(tr("Темы подсказок, до восьми", "Topics of the hints, up to eight", "Кеңес тақырыптары, сегізге дейін"), color = p.muted, fontSize = 14.sp)
                    Flow { for ((id, name) in now.allTopics) Chip(name, id in now.topics) { val next = if (id in now.topics) now.topics - id else now.topics + id; if (next.size <= 8) setup.likes(next, now.tone) } }
                    Text(tr("Как отвечать на них", "How to answer them", "Оларға қалай жауап беру"), color = p.muted, fontSize = 14.sp)
                    Flow { for ((id, name) in now.allTones) Chip(name, id == now.tone) { setup.likes(now.topics, id) } }
                }
            }
            MainButton(tr("Сбросить поиск и агента", "Reset search and agent", "Іздеу мен агентті қалпына келтіру"), Modifier.fillMaxWidth(), quiet = true) { store.rule(AiRules()) }
        }
    }
    if (stage) FaceStage(setup, true) { stage = false }
    val now = setup.now
    plug?.let { id -> now?.plugs?.firstOrNull { it.id == id }?.let { PlugSheet(setup, it) { plug = null } } }
    if (joining && now != null) JoinSheet(setup, now) { joining = false }
    fact?.let { one -> Sheet(if (one.id.isEmpty()) tr("Новый факт", "A new fact", "Жаңа дерек") else tr("Изменить факт", "Edit the fact", "Деректі өзгерту"), { fact = null }) {
        var text by remember { mutableStateOf(one.text) }
        Lines(text, tr("Например: предпочтение: отвечать коротко", "For example: preference: short answers", "Мысалы: қалау: қысқа жауап"), 500) { text = it }
        MainButton(tr("Сохранить", "Save", "Сақтау"), Modifier.padding(top = 12.dp).fillMaxWidth(), text.trim().length >= 3 && text.trim() != one.text && setup.busy.isEmpty()) { setup.recall(one.takeIf { it.id.isNotEmpty() }, text) { fact = null } }
    } }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Flow(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }

/** The assistant on its own light; a touch opens it on the whole screen. */
@Composable
private fun Portrait(setup: SetupStore, onOpen: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().plate(p, setup.skin.light, 30.dp).padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val clock = rememberClock(true)
        Box(Modifier.fillMaxWidth().height(210.dp).background(Brush.verticalGradient(listOf(setup.skin.middle.copy(alpha = .28f), setup.skin.shade.copy(alpha = .06f)))).clickable(role = Role.Button, onClick = onOpen).semantics { contentDescription = tr("Открыть на весь экран", "Open full screen", "Толық экранда ашу") }, Alignment.TopCenter) {
            FaceFloor(setup.skin, Modifier.padding(top = 108.dp).fillMaxWidth().height(150.dp)) { 0f }
            FaceFigure(setup.skin, FaceMood.CALM, clock, { 9f * kotlin.math.sin(clock.value * .7f) }, { 0f }, Modifier.padding(top = 16.dp).size(150.dp))
            Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(40.dp).clip(CircleShape).background(p.bg.copy(alpha = .5f)), Alignment.Center) { Glyph(Icons.More, 18.dp, p.fg) }
        }
        Text(setup.title, Modifier.padding(top = 10.dp), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        Text(tr("Нажмите, чтобы увидеть эмоции", "Tap to see the emotions", "Эмоцияларды көру үшін басыңыз"), color = p.muted, fontSize = 14.sp)
        LaunchedEffect(setup.look?.id) { setup.loadLooks() }
        if (setup.looks.isNotEmpty()) Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) { for (one in setup.looks) key(one.id) {
            val on = one.id == setup.look?.id
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(18.dp)).background(if (on) p.accent.copy(alpha = .2f) else p.bg.copy(alpha = 0f)).clickable(role = Role.Tab) { setup.wear(one) }.semantics { selected = on; contentDescription = one.title }, Alignment.Center) { AiFace(remember(one) { Skin(setup.face, one.code) }, if (on) FaceMood.JOY else FaceMood.CALM, 46.dp) }
        } }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, start = 10.dp, end = 10.dp), Arrangement.SpaceBetween) { for (one in AiFaceKind.entries) {
            val on = one == setup.face && setup.look == null
            Box(Modifier.weight(1f).height(56.dp).padding(horizontal = 2.dp).clip(RoundedCornerShape(18.dp)).background(if (on) p.accent.copy(alpha = .2f) else p.bg.copy(alpha = 0f)).clickable(role = Role.Tab) { if (!on) setup.wear(one) }.semantics { selected = on; contentDescription = one.title }, Alignment.Center) { AiFace(one, if (on) FaceMood.JOY else FaceMood.CALM, 40.dp) }
        } }
    }
}
@Composable
private fun Words(setup: SetupStore, now: AiSetup) {
    var name by remember(now.name) { mutableStateOf(now.name) }
    var prompt by remember(now.prompt) { mutableStateOf(now.prompt) }
    val context = LocalContext.current
    Card {
        Line(tr("Имя ассистента", "Assistant name", "Көмекшінің аты"), name, now.usualName) { name = it.take(40) }
        if (name.trim() != now.name) MainButton(tr("Сохранить имя", "Save the name", "Атты сақтау"), Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth(), setup.busy.isEmpty()) { setup.rename(name) { Buzz.done(context) } }
        Text(tr("Указания для ИИ", "Instructions for the AI", "ЖИ-ге нұсқаулар"), Modifier.padding(start = 12.dp, top = 8.dp, bottom = 6.dp), color = LocalPalette.current.muted, fontSize = 13.sp)
        Lines(prompt, tr("Как отвечать, что учитывать", "How to answer, what to keep in mind", "Қалай жауап беру керек"), 8_000, Modifier.padding(horizontal = 8.dp)) { prompt = it }
        if (prompt.trim() != now.prompt.trim()) MainButton(tr("Сохранить указания", "Save the instructions", "Нұсқауларды сақтау"), Modifier.padding(horizontal = 8.dp, vertical = 8.dp).fillMaxWidth(), setup.busy.isEmpty()) { setup.teach(prompt) { Buzz.done(context) } }
        Text(tr("Общие для сайта и приложения. Если у модели свой общий текст, работает он.", "The same on the site and in the app. A model with its own shared text uses that.", "Сайт пен қолданбаға ортақ."), Modifier.padding(12.dp, 8.dp), color = LocalPalette.current.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
/** What the assistant may do on its own. This part belongs to the phone: every device has its own. */
@Composable
private fun Skills(store: AiStore) {
    val now = store.rules
    PartHead(tr("Возможности ИИ", "What the AI can do", "ЖИ мүмкіндіктері"))
    Card {
        Row(Modifier.padding(6.dp), Arrangement.spacedBy(6.dp)) { for ((id, name) in ENGINES) Pill(name, now.engine == id, Modifier.weight(1f)) { store.rule(now.copy(engine = id)) } }
        SwitchRow(Lucide.Web, tr("Искать в интернете сам", "Search the web on its own", "Интернеттен өзі іздеу"), tr("Модель решает, нужны ли свежие данные", "The model decides whether it needs fresh facts", "Жаңа дерек керек пе, модель шешеді"), now.web) { store.rule(now.copy(web = it)) }
        if (now.web) SwitchRow(Lucide.Shuffle, tr("Запасные поисковики", "Backup search engines", "Қосалқы іздеуіштер"), tr("Если выбранный не ответил или ничего не нашёл", "If the chosen one fails or finds nothing", "Таңдалғаны жауап бермесе"), now.fallback) { store.rule(now.copy(fallback = it)) }
        SwitchRow(Lucide.Photo, tr("Рисовать картинки", "Draw pictures", "Сурет салу"), tr("По просьбе в обычном чате", "When asked in a usual chat", "Кәдімгі чатта сұрағанда"), now.image) { store.rule(now.copy(image = it)) }
        SwitchRow(Lucide.Drive, tr("Диск и Мегадиск", "Disk and Megadisk", "Диск пен Мегадиск"), tr("Находит, читает и сохраняет ваши файлы. Прочитанное видит выбранная модель", "Finds, reads and saves your files. The chosen model sees what it reads", "Файлдарыңызды табады, оқиды, сақтайды"), now.files) { store.rule(now.copy(files = it)) }
        SwitchRow(Lucide.Shield, tr("Создавать файлы без вопросов", "Create files without asking", "Файлды сұрамай жасау"), tr("Иначе только по явной просьбе", "Otherwise only on an explicit request", "Әйтпесе тек нақты сұраумен"), now.auto) { store.rule(now.copy(auto = it)) }
    }
}

// ---------- connected services ----------

@Composable
private fun Plugs(now: AiSetup, onOpen: (PlugRow) -> Unit, onAdd: () -> Unit, onTurn: (PlugRow) -> Unit) {
    val p = LocalPalette.current
    PartHead(tr("Подключения MCP", "MCP connections", "MCP қосылымдары")) { if (now.plugs.isNotEmpty()) Text("${now.plugs.size} / ${now.plugMax}", color = p.muted, fontSize = 14.sp) }
    Card {
        for (row in now.plugs) Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button) { onOpen(row) }.padding(start = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Mark(Lucide.Plug, if (row.ok) p.accentText else p.danger, 40.dp)
            Column(Modifier.weight(1f)) { Text(row.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (!row.ok) tr("Не отвечает", "Does not answer", "Жауап бермейді") else row.about.ifEmpty { row.endpoint.removePrefix("https://") }, color = if (row.ok) p.muted else p.danger, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Switch) { onTurn(row) }.padding(10.dp)) { Tag(if (row.on) tr("Вкл", "On", "Қос") else tr("Выкл", "Off", "Өш"), if (row.on) p.ok else p.muted) }
        }
        if (now.plugs.isEmpty()) Text(tr("Внешние инструменты для ИИ: поиск, документация, данные. Хранятся в аккаунте.", "External tools for the AI: search, docs, data. Kept in the account.", "ЖИ-ге арналған сыртқы құралдар."), Modifier.padding(12.dp), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
        if (now.plugs.size < now.plugMax) ActionRow(Icons.Plus, tr("Подключить сервис", "Connect a service", "Қызмет қосу"), onClick = onAdd)
    }
}
@Composable
private fun PlugSheet(setup: SetupStore, row: PlugRow, onClose: () -> Unit) = Sheet(row.name, onClose) {
    val p = LocalPalette.current
    var token by remember { mutableStateOf("") }
    val free = setup.busy.isEmpty()
    Text(row.endpoint, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    SwitchRow(Lucide.Plug, tr("Подключение включено", "The connection is on", "Қосылым қосулы"), "", row.on) { setup.set(row, on = it) }
    SwitchRow(Lucide.Robot, tr("Доступно в каждом ответе", "Available in every answer", "Әр жауапта қолжетімді"), tr("Иначе ИИ берёт его, только когда вопрос подходит", "Otherwise the AI takes it only for a fitting question", "Әйтпесе ЖИ сәйкес сұрақта ғана алады"), row.always) { setup.set(row, always = it) }
    Text(tr("Инструменты", "Tools", "Құралдар"), Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold)
    for (tool in row.tools) Tick(tool.name + if (tool.reads) "" else tr(" (не помечен как чтение)", " (not marked as reading)", " (оқу деп белгіленбеген)"), tool.on) { on -> if (free) setup.set(row, tools = row.tools.map { if (it.name == tool.name) it.copy(on = on) else it }) }
    if (row.blocked > 0) Text(tr("Ещё ${row.blocked} умеют изменять данные и закрыты.", "${row.blocked} more can change data and are closed.", "Тағы ${row.blocked} деректі өзгерте алады, жабық."), Modifier.padding(4.dp), color = p.muted, fontSize = 13.sp)
    Line(if (row.secret) tr("Новый токен вместо сохранённого", "A new token in place of the saved one", "Сақталғанның орнына жаңа токен") else tr("Токен, если сервер его просит", "A token, if the server asks for one", "Токен, сервер сұраса"), token, secret = true, kind = KeyboardType.Password) { token = it.take(2_048) }
    IconButton(Icons.Again, tr("Проверить связь", "Check the connection", "Байланысты тексеру"), Modifier.padding(top = 8.dp).fillMaxWidth(), busy = !free) { setup.check(row, token) { token = "" } }
    if (row.secret) MainButton(tr("Удалить токен", "Delete the token", "Токенді жою"), Modifier.padding(top = 8.dp).fillMaxWidth(), free, quiet = true) { setup.check(row, drop = true) }
    ActionRow(Icons.Trash, tr("Удалить подключение", "Delete the connection", "Қосылымды жою"), danger = true) { setup.leave(row, onClose) }
}
@Composable
private fun JoinSheet(setup: SetupStore, now: AiSetup, onClose: () -> Unit) = Sheet(tr("Подключить сервис", "Connect a service", "Қызмет қосу"), onClose) {
    val p = LocalPalette.current
    var own by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }; var address by remember { mutableStateOf("") }; var token by remember { mutableStateOf("") }
    val free = setup.busy.isEmpty()
    if (!own) {
        for (card in now.cards) { val has = now.plugs.any { it.endpoint == card.endpoint }; PlateRow(Lucide.Plug, card.name, card.about, trailing = { if (!free) Spinner(18.dp) else if (has) Glyph(Icons.Check, 18.dp, p.ok) else Glyph(Icons.Plus, 18.dp, p.accentText) }) { if (!has && free) setup.join(card.name, card.endpoint, "", onClose) }; Spacer(Modifier.height(6.dp)) }
        ActionRow(Lucide.Link, tr("Свой адрес MCP", "Your own MCP address", "Өз MCP мекенжайыңыз")) { own = true }
    } else {
        Line(tr("Адрес, только https", "Address, https only", "Мекенжай, тек https"), address, "https://", KeyboardType.Uri) { address = it.take(300) }
        Line(tr("Название", "Name", "Атауы"), name) { name = it.take(40) }
        Line(tr("Токен, если нужен", "A token, if needed", "Токен, керек болса"), token, secret = true, kind = KeyboardType.Password) { token = it.take(2_048) }
        IconButton(Icons.Check, tr("Подключить", "Connect", "Қосу"), Modifier.padding(top = 10.dp).fillMaxWidth(), enabled = address.trim().startsWith("https://"), busy = !free) { setup.join(name, address, token, onClose) }
        Text(tr("Сервер увидит запросы ИИ к нему. Подключайте то, чему доверяете.", "The server sees what the AI asks it. Connect what you trust.", "Сервер ЖИ сұрауларын көреді. Сенетініңізді қосыңыз."), Modifier.padding(8.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
