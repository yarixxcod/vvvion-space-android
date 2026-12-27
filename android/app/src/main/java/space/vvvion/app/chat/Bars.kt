package space.vvvion.app

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONException
import org.json.JSONObject

/** What the page says about its own header and menu. The app draws both, in the same place and of the same shape. */
internal data class PageBars(
    val tabs: String, val tab: String, val title: String, val head: Boolean, val back: String, val unread: Int, val admin: Boolean, val cover: Boolean,
    /** The gap under the menu in dp. Null: the page shows no menu now. */
    val low: Int?,
    /** The player, a film or a book has the whole window. */
    val full: Boolean = false,
    /** Where the page left a place for the small player, in dp from the bottom. */
    val mini: Int? = null,
) {
    companion object {
        fun parse(text: String?): PageBars? {
            val row = try { JSONObject(text?.takeIf { it.length in 2..4000 } ?: return null) } catch (_: JSONException) { return null }
            if (row.optInt("v") != 1) return null
            return PageBars(row.optString("tabs"), row.optString("tab"), row.optString("title").take(80), row.optBoolean("head"), row.optString("back"),
                row.optInt("unread").coerceIn(0, 999), row.optBoolean("admin"), row.optBoolean("cover"), if (row.isNull("low")) null else row.optInt("low").coerceIn(0, 400), row.optBoolean("full"), if (row.has("mini") && !row.isNull("mini")) row.optInt("mini").coerceIn(0, 500) else null)
        }
    }
}

/** Where the buttons of the header and the menus lead. */
internal class Menus(
    /** A section of Circle ("feed"), a workspace ("forge") or a step back ("home", "service"). */ val go: (String) -> Unit,
    /** A panel or an action of the page: search, account, settings, call… */ val page: (String) -> Unit,
    val app: () -> Unit, val connect: () -> Unit,
    val account: () -> Unit,
    /** Something the page itself has to do: the theme, the language, signing out. */ val act: (String, String) -> Unit = { _, _ -> },
    /** Reads the theme of the page. */ val look: ((PageLook) -> Unit) -> Unit = { },
    val support: () -> Unit = { }, /** The camera reads the code of a sign-in page on a computer. */ val computer: () -> Unit = { },
)

// ---------- islands ----------

internal val ChatPalette.isle get() = if (light) elev else lerp(elev, fg, .08f)
internal val ChatPalette.isleLine get() = lerp(line, fg, .06f)

/** One island over the page: its own surface, a hairline and a soft shadow, as on the site (bars.css). */
internal fun Modifier.isle(p: ChatPalette, shape: Shape = CircleShape): Modifier =
    shadow(if (p.light) 5.dp else 7.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = if (p.light) .28f else .7f), spotColor = Color.Black.copy(alpha = if (p.light) .28f else .7f))
        .background(p.isle, shape).border(1.dp, p.isleLine, shape).clip(shape)

/** What scrolls leaves softly under the islands and is not cut by a line, whatever is behind it. */
internal fun Modifier.softTop(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, 14.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 14.dp.toPx()), blendMode = BlendMode.DstIn)
}

@Composable
internal fun IsleButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, on: Boolean = false, content: @Composable BoxScope.() -> Unit = {}) {
    val p = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    Box(modifier.size(44.dp).springy(touch).isle(p).background(if (on) p.accent.copy(alpha = .18f) else Color.Transparent).clickable(touch, ripple(), role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, Alignment.Center) {
        Glyph(icon, 19.dp, if (on) p.accentText else p.fg)
        content()
    }
}
@Composable
internal fun BoxScope.Dot() { val p = LocalPalette.current; Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(9.dp).clip(CircleShape).background(p.accent)) }

/** The header of a section: a step back, the name, the search and the account. */
@Composable
internal fun SectionHeader(title: String, back: String, me: Person?, menus: Menus, onFace: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val rail = LocalRail.current
        if (back.isNotEmpty() && !(rail && back == "home")) IsleButton(Lucide.Left, if (back == "service") tr("Сервисы", "Services", "Қызметтер") else tr("К чату", "To chat", "Чатқа"), { menus.go(back) })
        Box(Modifier.weight(1f)) {
            Box(Modifier.height(44.dp).isle(p, RoundedCornerShape(22.dp)).padding(horizontal = 17.dp), Alignment.CenterStart) {
                Text(title, Modifier.semantics { heading() }, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!rail) IsleButton(Lucide.Find, tr("Поиск", "Search", "Іздеу"), { menus.page("search") })
        if (!rail) Box(Modifier.size(44.dp).isle(p).clickable(role = Role.Button, onClick = onFace).semantics { contentDescription = tr("Профиль и настройки", "Profile and settings", "Профиль және баптаулар") }, Alignment.Center) { Face(me?.name.orEmpty().ifEmpty { "V" }, me?.image, 36.dp) }
    }
}

// ---------- the menu at the bottom ----------

private class MenuItem(val id: String, val icon: ImageVector, val name: String, val count: Int = 0, /** What a hold on it offers. */ val quick: List<Deed> = emptyList())
private val MORE = setOf("bank", "shop", "apps")

@Composable
private fun IsleMenu(items: List<MenuItem>, current: String, widest: Int, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(32.dp)
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center) {
        // The mark slides to the chosen place on a spring; nothing is marked while another section is open.
        val chosen = items.indexOfFirst { it.id == current }
        val at = remember { androidx.compose.animation.core.Animatable(chosen.coerceAtLeast(0).toFloat()) }
        LaunchedEffect(chosen) { if (chosen >= 0) at.animateTo(chosen.toFloat(), Motion.firm()) }
        val pill = lerp(p.isle, p.accent, .24f)
        Row(Modifier.widthIn(max = widest.dp).fillMaxWidth().isle(p, shape).padding(5.dp).drawBehind {
            if (chosen < 0) return@drawBehind
            val step = (size.width + 1.dp.toPx()) / items.size
            drawRoundRect(pill, androidx.compose.ui.geometry.Offset(step * at.value, 0f), androidx.compose.ui.geometry.Size(step - 1.dp.toPx(), size.height), androidx.compose.ui.geometry.CornerRadius(27.dp.toPx()))
        }, Arrangement.spacedBy(1.dp)) {
            for (item in items) {
                val on = item.id == current
                val touch = remember { MutableInteractionSource() }
                val context = androidx.compose.ui.platform.LocalContext.current
                Column(Modifier.weight(1f).height(55.dp).clip(RoundedCornerShape(27.dp)).springy(touch)
                    .then(if (item.quick.isEmpty()) Modifier.clickable(touch, ripple(), role = Role.Tab) { Buzz.tap(context); onPick(item.id) } else Modifier.holds({ HoldMenu(item.name, face = { Badge(item.icon, 44.dp, listOf(p.subtle, p.line), p.accentText) }, deeds = item.quick) }, role = Role.Tab, sink = false) { Buzz.tap(context); onPick(item.id) }).semantics { selected = on }.padding(horizontal = 2.dp),
                    Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Box {
                        Glyph(item.icon, 22.dp, if (on) p.fg else p.muted)
                        if (item.count > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-5).dp).heightIn(min = 16.dp).widthIn(min = 16.dp).clip(CircleShape).background(p.accent).padding(horizontal = 4.dp), Alignment.Center) {
                            Text(if (item.count > 99) "99+" else "${item.count}", color = p.accentFg, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(item.name, color = if (on) p.fg else p.muted, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun CircleMenu(tab: String, unread: Int, onMore: () -> Unit, quick: Map<String, List<Deed>> = emptyMap(), onPick: (String) -> Unit) = IsleMenu(listOf(
    MenuItem("chat", Lucide.Bubble, tr("Чаты", "Chats", "Чаттар"), unread, quick["chat"].orEmpty()), MenuItem("feed", Lucide.Paper, tr("Лента", "Feed", "Таспа"), quick = quick["feed"].orEmpty()), MenuItem("play", Lucide.Book, tr("Досуг", "Leisure", "Демалыс")),
    MenuItem("services", Lucide.Compass, tr("Сервисы", "Services", "Қызметтер"), quick = quick["services"].orEmpty()), MenuItem("more", Lucide.Dots, tr("Ещё", "More", "Тағы")),
), if (tab in MORE) "more" else tab, 464) { if (it == "more") onMore() else onPick(it) }

@Composable
internal fun WorkMenu(tab: String, quick: Map<String, List<Deed>> = emptyMap(), onPick: (String) -> Unit) = IsleMenu(listOf(
    MenuItem("chat", Lucide.Bubbles, tr("Чат", "Chat", "Чат"), quick = quick["ai"].orEmpty()), MenuItem("projects", Lucide.Projects, tr("Проекты", "Projects", "Жобалар"), quick = quick["projects"].orEmpty()), MenuItem("studio", Lucide.Clapper, "Studio"), MenuItem("disk", Lucide.Drive, tr("Хранилище", "Storage", "Қойма")),
), if (tab == "forge" || tab == "artifacts") "projects" else tab, 440, onPick)

/** A hold on a section of the menu: the frequent things of it at once, from any other section. */
internal fun quickDeeds(desk: ChatDesk, menus: Menus): Map<String, List<Deed>> {
    if (desk.ai.guest) return emptyMap()
    val waiting = desk.people.rooms.orEmpty().any { it.unread > 0 }
    return mapOf(
        "chat" to listOfNotNull(
            if (waiting) Deed(Icons.Check, tr("Отметить всё прочитанным", "Mark all as read", "Бәрін оқылды деп белгілеу")) { desk.people.readAll() } else null,
            Deed(Icons.Bookmark, tr("Избранное", "Saved", "Таңдаулы")) { menus.go("chat"); desk.people.openWith(null) },
            Deed(Icons.File, tr("Файлы из чатов", "Files of the chats", "Чаттардағы файлдар")) { desk.peopleTab = "files"; menus.go("chat") },
        ),
        "feed" to listOf(Deed(Icons.Edit, tr("Новая запись", "New post", "Жаңа жазба")) { menus.go("feed"); desk.feed.writing = true }),
        "services" to listOf(Deed(Lucide.Find, tr("Найти сервис", "Find a service", "Қызмет іздеу")) { menus.page("search") }, Deed(Lucide.Bank, tr("Кошелёк", "Wallet", "Әмиян")) { menus.go("bank") }, Deed(Lucide.Bag, tr("Магазин", "Shop", "Дүкен")) { menus.go("shop") }),
        "ai" to listOf(Deed(Icons.Plus, tr("Новый диалог", "New chat", "Жаңа чат")) { desk.ai.fresh(); menus.go("ai") }, Deed(Lucide.Waves, tr("Поговорить голосом", "Talk by voice", "Дауыспен сөйлесу")) { menus.page("call") }, Deed(Lucide.Find, tr("Найти в диалогах", "Search the chats", "Чаттардан іздеу")) { menus.page("search") }),
        "projects" to listOf(Deed(Icons.Plus, tr("Новый проект в Forge", "New project in Forge", "Forge жаңа жобасы")) { menus.go("forge") }),
    )
}

// ---------- sheets of the menus ----------

/** "Ещё" and the account: the same in every section, over the native chats and over the page. */
@Composable
internal fun MenuSheets(desk: ChatDesk, menus: Menus) {
    val p = LocalPalette.current
    fun close() { desk.sheet = "" }
    fun then(run: () -> Unit): () -> Unit = { close(); run() }
    // Without an account there is nothing to set up yet: the way in opens.
    if (desk.sheet in setOf("login", "me", "edit", "settings", "account") && desk.ai.guest) { LoginScreen(desk, menus, ::close); return }
    if (desk.sheet == "more") Sheet(tr("Ещё", "More", "Тағы"), ::close) {
        // The same groups as in the menu of the site.
        @Composable fun group(name: String) = Text(name, Modifier.padding(start = 12.dp, top = 6.dp, bottom = 4.dp).semantics { heading() }, color = p.muted, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
        group(tr("Досуг и инструменты", "Leisure and tools", "Демалыс пен құралдар"))
        ActionRow(Lucide.Bank, tr("Кошелёк", "Wallet", "Әмиян"), onClick = then { menus.go("bank") })
        ActionRow(Lucide.Bag, tr("Магазин", "Shop", "Дүкен"), onClick = then { menus.go("shop") })
        ActionRow(Lucide.Screens, tr("Приложения", "Apps", "Қолданбалар"), onClick = then { menus.go("apps") })
        group(tr("ИИ", "AI", "ЖИ"))
        ActionRow(Lucide.Projects, tr("Проекты", "Projects", "Жобалар"), note = tr("Сайты и приложения из Forge", "Sites and apps from Forge", "Forge сайттары мен қолданбалары"), onClick = then { menus.go("projects") })
        ActionRow(Lucide.Clapper, "Studio", onClick = then { menus.go("studio") })
        ActionRow(Lucide.Drive, tr("Хранилище", "Storage", "Қойма"), note = tr("Диск и Мегадиск", "Disk and Megadisk", "Диск және Мегадиск"), onClick = then { menus.go("disk") })
    }
    if (desk.sheet == "sounds") SoundSheet(::close)
    if (desk.sheet in setOf("me", "edit", "settings")) androidx.compose.runtime.key(desk.sheet) { AccountScreens(desk, menus, desk.sheet, ::close) }
    if (desk.sheet == "account") Sheet(null, ::close) {
        val me = desk.people.me
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.soft).border(1.dp, p.hair, RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = { desk.sheet = "me" }).padding(14.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            Face(me?.name.orEmpty().ifEmpty { "V" }, me?.image, 52.dp)
            Column(Modifier.weight(1f)) {
                Text(me?.name.orEmpty().ifEmpty { tr("Аккаунт VVVion", "VVVion account", "VVVion аккаунты") }, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("Открыть мой профиль", "Open my profile", "Профилімді ашу"), color = p.muted, fontSize = 13.sp, lineHeight = 17.sp)
            }
            Glyph(Lucide.Next, 18.dp, p.muted)
        }
        Spacer(Modifier.height(8.dp))
        ActionRow(Lucide.Sliders, tr("Настройки", "Settings", "Баптаулар"), note = tr("Тема, язык, звуки, уведомления, выход", "Theme, language, sounds, notifications, sign out", "Тақырып, тіл, дыбыс, хабарландыру, шығу"), onClick = { desk.sheet = "settings" })
        ActionRow(Lucide.Person, tr("Редактировать профиль и аккаунт", "Edit profile and account", "Профиль мен аккаунтты өңдеу"), onClick = { desk.sheet = "edit" })
        ActionRow(Lucide.Scan, tr("Войти на компьютере", "Sign in on a computer", "Компьютерде кіру"), note = tr("Наведите камеру на код со страницы входа", "Point the camera at the code of the sign-in page", "Камераны кіру бетіндегі кодқа бағыттаңыз"), onClick = then(menus.computer))
        if (desk.admin) ActionRow(Lucide.Shield, tr("Админ-панель", "Admin panel", "Әкімші панелі"), onClick = then { menus.go("admin") })
        ActionRow(Lucide.Headset, tr("Поддержка", "Support", "Қолдау"), onClick = then(menus.support))
        ActionRow(Lucide.Web, "Connect", note = "VPN", onClick = then(menus.connect))
        ActionRow(Lucide.Cog, tr("Настройки приложения", "App settings", "Қолданба баптаулары"), onClick = then(menus.app))
    }
}

// ---------- over the page ----------

/**
 * The header and the menu over the page of the site. Two small views and not one over everything: the page keeps every touch between them.
 */
internal class SiteBars(private val activity: MainActivity, private val host: FrameLayout, private val desk: ChatDesk, private val menus: Menus, private val doors: ChatHost) {
    private var bars by mutableStateOf<PageBars?>(null)
    private var shown by mutableStateOf(false)
    private val density = activity.resources.displayMetrics.density
    private val top = ComposeView(activity)
    private val bottom = ComposeView(activity)
    /** What the page looks like while it goes to another section: its ground in the colours of the theme, under the header and the menu. */
    private val veil = ComposeView(activity)
    private var late by mutableStateOf(false)
    private var ready: ((PageBars) -> Boolean)? = null
    private var turn = 0
    /** The last words of the page itself, not what is expected of it. */
    private var said: PageBars? = null
    /** The page has the screen: no loader or keyboard over it. While a native screen comes over it, the bars wait under that screen. */
    var free = false; set(value) { val same = field == value; field = value; place(!same) }
    /** The sheets of the menus belong to the page only while no native screen shows them itself. */
    var sheets = false; set(value) { field = value; shown = value }
    val now get() = bars

    init {
        top.visibility = View.GONE
        bottom.visibility = View.GONE
        top.setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) {
            val now = bars
            if (now != null) CompositionLocalProvider(LocalRail provides desk.rail) { Box(Modifier.tapBuzz(activity)) { SectionHeader(now.title, now.back, desk.people.me, menus) { desk.sheet = "account" } } }
            if (shown) CompositionLocalProvider(LocalHost provides doors) { MenuSheets(desk, menus) }
        } }
        bottom.setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) {
            val now = bars
            Box(Modifier.tapBuzz(activity).padding(top = 14.dp, bottom = minOf(12, now?.low ?: 12).dp)) {
                if (now?.tabs == "circle") CircleMenu(now.tab, now.unread, { desk.sheet = "more" }) { pick(it) } else if (now != null) WorkMenu(now.tab) { pick(it) }
            }
        } }
        veil.visibility = View.GONE
        veil.setOnTouchListener { _, _ -> true }
        veil.setContent { ChatTheme(desk.palette, desk.pictures, desk.wire) { val p = LocalPalette.current; Box(Modifier.fillMaxSize().background(p.bg), Alignment.Center) { if (late) Spinner(32.dp) } } }
        host.addView(veil, FrameLayout.LayoutParams(-1, -1))
        host.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        host.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    /** The section of the page, by the names the rail uses. */
    val section get() = bars?.let { if (it.tabs == "work" && it.tab == "chat") "ai" else it.tab }.orEmpty()
    private fun pick(id: String) {
        menus.go(if (bars?.tabs == "work" && id == "chat") "ai" else id)
    }
    /** Before the page has opened a section, its bars are already here. */
    fun expect(tab: String, title: String, back: String = "home") {
        val last = bars
        bars = if (tab in WORK) PageBars("work", tab, title, false, "", 0, last?.admin == true, false, last?.takeIf { it.tabs == "work" }?.low ?: 12)
            else PageBars("circle", tab, title, true, back, last?.unread ?: 0, last?.admin == true, false, last?.takeIf { it.tabs == "circle" }?.low ?: 12)
        place()
    }
    /** Null: a new document has begun and has not said anything yet. */
    fun update(next: PageBars?) {
        said = next
        val test = ready
        if (test != null) {
            // The old section still talks while the new one is opening: the header already shows the new one.
            if (next == null || !test(next)) return
            ready = null
            val mine = turn
            activity.ui.postDelayed({ if (mine == turn) uncover() }, 60)
        }
        bars = next
        place()
    }

    /**
     * The page goes to another section. What it draws on the way (the old section, an empty place, the new one without its content) is not seen:
     * the ground of the theme covers it until the page says that the section is here. [at]: at once, because a native screen is still over it.
     */
    fun cover(at: Boolean, limit: Long = 2_500, test: (PageBars) -> Boolean) {
        val mine = ++turn
        late = false
        veil.animate().cancel()
        if (veil.visibility != View.VISIBLE) { veil.alpha = 0f; veil.visibility = View.VISIBLE }
        if (at || !activity.animationsOn()) veil.alpha = 1f else veil.animate().alpha(1f).setDuration(80).start()
        // The page stands there already: only its first frame is waited for.
        val here = said?.let(test) == true
        ready = if (here) null else test
        activity.ui.postDelayed({ if (mine == turn && ready != null) late = true }, 500)
        activity.ui.postDelayed({ if (mine == turn && veil.visibility == View.VISIBLE) { if (ready != null) { ready = null; said?.let { bars = it; place() } }; uncover() } }, if (here) 170L else limit)
    }
    private fun uncover() {
        late = false
        if (!activity.animationsOn()) { veil.visibility = View.GONE; return }
        veil.animate().cancel()
        veil.animate().alpha(0f).setDuration(180).setInterpolator(android.view.animation.DecelerateInterpolator()).withEndAction { veil.visibility = View.GONE }.start()
    }
    /** An address without a known header: it appears together with the page. */
    fun blank() { bars = null; place(true) }
    /** A native screen covers the page now; nothing has to be hidden any more. */
    fun drop() { turn++; if (ready != null) { ready = null; said?.let { bars = it } }; late = false; veil.animate().cancel(); veil.visibility = View.GONE }
    val covered get() = ready != null

    private fun show(part: View, on: Boolean, at: Boolean) {
        if (on == (part.tag == true)) return
        part.tag = on
        part.animate().cancel()
        if (at || !activity.animationsOn()) { part.alpha = 1f; part.visibility = if (on) View.VISIBLE else View.GONE; return }
        if (on) { if (part.visibility != View.VISIBLE) part.alpha = 0f; part.visibility = View.VISIBLE; part.animate().alpha(1f).setDuration(130).start() }
        else part.animate().alpha(0f).setDuration(110).withEndAction { part.visibility = View.GONE; part.alpha = 1f }.start()
    }
    /** [at]: without a fade, because the whole page comes or goes. */
    fun place(at: Boolean = false) {
        val now = bars
        val open = free && now != null && !now.cover
        show(top, open && now?.head == true, at)
        val low = now?.low
        show(bottom, open && !desk.rail && low != null && !now?.tabs.isNullOrEmpty(), at)
        if (low != null) {
            val margin = (maxOf(0, low - 12) * density).toInt()
            val box = bottom.layoutParams as FrameLayout.LayoutParams
            if (box.bottomMargin != margin) { box.bottomMargin = margin; bottom.layoutParams = box }
        }
    }
    fun close() { turn++; top.disposeComposition(); bottom.disposeComposition(); veil.disposeComposition(); host.removeView(veil); host.removeView(top); host.removeView(bottom) }

    companion object { val WORK = setOf("projects", "forge", "studio", "artifacts", "disk") }
}

internal fun sectionTitle(id: String) = when (id) {
    "feed" -> tr("Лента", "Feed", "Таспа"); "play" -> tr("Досуг", "Leisure", "Демалыс"); "services" -> tr("Сервисы", "Services", "Қызметтер"); "disk" -> tr("Хранилище", "Storage", "Қойма")
    "bank" -> tr("Кошелёк", "Wallet", "Әмиян"); "shop" -> tr("Магазин", "Shop", "Дүкен"); "apps" -> tr("Приложения", "Apps", "Қолданбалар"); "admin" -> tr("Админ", "Admin", "Әкімші")
    "forge" -> "Forge"; "studio" -> "Studio"; "projects", "artifacts" -> tr("Проекты", "Projects", "Жобалар"); else -> tr("Сообщения", "Messages", "Хабарламалар")
}
