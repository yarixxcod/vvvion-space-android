package space.vvvion.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import space.vvvion.app.vpn.VpnSession
import space.vvvion.app.vpn.VpnTile
import space.vvvion.app.vpn.VvVpnService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The widgets that work with the account and with the phone: a question to the assistant, chats, the day, Connect and the vion. */
internal object Deck {
    const val TALKS = 1
    const val MONEY = 2
    const val DAY = 4
    const val PET = 8
    const val VPN = 16
    const val ASK = 32
    const val ALL = 63
    const val DOOR = "space.vvvion.app.action.DOOR"
    const val ACT_VPN = "space.vvvion.app.W_VPN"
    const val ACT_PET = "space.vvvion.app.W_PET"
    const val ACT_FRESH = "space.vvvion.app.W_FRESH"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var asked = 0
    private var resumed = 0L
    private fun prefs(context: Context) = context.getSharedPreferences("deck", Context.MODE_PRIVATE)
    private fun kind(what: Int): Class<out AppWidgetProvider> = when (what) { TALKS -> TalksWidget::class.java; DAY -> DayWidget::class.java; PET -> VionWidget::class.java; VPN -> ConnectWidget::class.java; MONEY -> BalanceWidget::class.java; else -> AskWidget::class.java }
    /** Whose phone it is now; empty for a guest. */
    private fun who(): String = Widgets.sample ?: try { DesktopQrProtocol.sessionBearer(android.webkit.CookieManager.getInstance().getCookie(DesktopQrProtocol.ORIGIN)).orEmpty() } catch (_: RuntimeException) { "" }
    private fun has(context: Context, what: Int) = Widgets.ids(context, kind(what)).isNotEmpty()
    private fun tongue(context: Context) { if (ownLang.isEmpty()) context.getSharedPreferences("app", Context.MODE_PRIVATE).getString("appLang", "").orEmpty().let { if (it.isNotEmpty()) ownLang = it } }

    // ---------- when ----------

    /** Something of this changed. Several words in a row are one refresh. */
    @JvmStatic @Synchronized fun touch(context: Context, what: Int) {
        val app = context.applicationContext
        asked = asked or what
        if (job?.isActive == true) return
        job = scope.launch {
            while (true) { delay(900); val now = synchronized(this@Deck) { asked.also { asked = 0 } }; if (now == 0) return@launch; try { fresh(app, now) } catch (_: RuntimeException) { } }
        }
    }
    @JvmStatic fun resumed(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (resumed != 0L && now - resumed < 5 * 60_000) return
        resumed = now
        touch(context, ALL)
    }
    /** Another account or none: nothing of the last one stays on the screen of the phone. */
    @JvmStatic fun session(context: Context) {
        val app = context.applicationContext
        val who = who().hashCode()
        if (prefs(app).getInt("who", 0) == who) return
        prefs(app).edit().clear().putInt("who", who).putLong("vpnSince", prefs(app).getLong("vpnSince", 0)).apply()
        draw(app, ALL)
        touch(app, ALL)
    }
    suspend fun fresh(app: Context, what: Int) = coroutineScope {
        tongue(app)
        if (what and MONEY != 0) Widgets.refreshAccountNow(app)
        val wire = BackendWire(app)
        if (wire.signedIn()) listOfNotNull(
            if (what and TALKS != 0 && has(app, TALKS)) async { load(app, "talks") { val home = wire.get("/circle/rooms"); faces(app, wire, home.optJSONArray("rooms")); JSONObject().put("rooms", firstOf(home.optJSONArray("rooms"), 8)).put("unread", unread(home.optJSONArray("rooms"))) } } else null,
            if (what and DAY != 0 && has(app, DAY)) async { load(app, "day") { val from = dayStart(System.currentTimeMillis()); JSONObject().put("events", firstOf(wire.get("/calendar?from=${escape(NativeCalendarContract.iso(from))}&to=${escape(NativeCalendarContract.iso(dayPlus(from, 8)))}").optJSONArray("events"), 40)) } } else null,
            if (what and PET != 0 && has(app, PET)) async { load(app, "pet") { petRow(wire.get("/pet")) } } else null,
        ).awaitAll()
        draw(app, what)
    }
    private suspend fun load(app: Context, name: String, work: suspend () -> JSONObject) {
        val who = who().hashCode()
        val row = try { withTimeoutOrNull(9_000) { work() } } catch (_: WireError) { null }
        // An answer for the last account must not come to the next one.
        if (who().hashCode() != who) return
        if (row == null) prefs(app).edit().putBoolean("$name.late", true).apply()
        else prefs(app).edit().putInt("who", who).putString(name, row.toString()).putLong("$name.at", System.currentTimeMillis()).remove("$name.late").apply()
    }
    private fun kept(context: Context, name: String): JSONObject? = try { prefs(context).getString(name, null)?.let(::JSONObject) } catch (_: org.json.JSONException) { null }
    private fun firstOf(rows: JSONArray?, count: Int) = JSONArray().also { out -> for (i in 0 until minOf(rows?.length() ?: 0, count)) out.put(rows!!.opt(i)) }
    private fun unread(rows: JSONArray?) = (0 until (rows?.length() ?: 0)).sumOf { rows!!.optJSONObject(it)?.takeIf { row -> !row.optBoolean("muted") }?.optInt("unread") ?: 0 }
    internal fun petRow(row: JSONObject) = JSONObject().put("name", row.optString("name")).put("face", row.optString("face")).put("joy", row.optDouble("joy", 0.0)).put("mood", row.optString("mood"))
        .put("strokes", row.optInt("strokes")).put("full", row.optBoolean("full")).put("treat", row.text("treat")).put("cared", row.optBoolean("caredToday")).put("streak", row.optJSONObject("path")?.optInt("streak") ?: 0).put("look", row.optJSONObject("look"))
    /** The network is back: only what could not be refreshed is asked for. */
    @JvmStatic fun online(context: Context) { val kept = prefs(context); val late = (if (kept.contains("talks.late")) TALKS else 0) or (if (kept.contains("day.late")) DAY else 0) or (if (kept.contains("pet.late")) PET else 0); if (late != 0) touch(context, late) }

    // ---------- the actions ----------

    @JvmStatic fun act(context: Context, action: String): Boolean {
        val app = context.applicationContext
        when (action) {
            ACT_FRESH -> touch(app, ALL)
            ACT_VPN -> { try { if (VpnSession.active(VvVpnService.state())) VvVpnService.disconnect(app) else VvVpnService.connect(app) } catch (_: RuntimeException) { }; draw(app, VPN) }
            ACT_PET -> scope.launch { load(app, "pet") { petRow(BackendWire(app).post("/pet", body("action" to "stroke"))).put("glad", System.currentTimeMillis()) }; draw(app, PET); delay(4_000); draw(app, PET) }
            else -> return false
        }
        return true
    }
    /** Every change of the connection comes here, also when the app is closed. */
    @JvmStatic fun vpn(context: Context, state: VpnSession.State) {
        val kept = prefs(context)
        if (state == VpnSession.State.ON) { if (kept.getLong("vpnSince", 0) == 0L) kept.edit().putLong("vpnSince", System.currentTimeMillis()).apply() }
        else if (!VpnSession.active(state)) kept.edit().remove("vpnSince").apply()
        draw(context.applicationContext, VPN)
    }

    // ---------- drawing ----------

    /** What the launcher gives to one widget now, in dp. */
    internal data class Room(val wide: Int, val tall: Int)
    private fun room(context: Context, id: Int): Room {
        val told = try { AppWidgetManager.getInstance(context).getAppWidgetOptions(id) } catch (_: RuntimeException) { Bundle() }
        val upright = context.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val wide = told.getInt(if (upright) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val tall = told.getInt(if (upright) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        return Room(if (wide > 0) wide else 250, if (tall > 0) tall else 110)
    }
    @JvmStatic fun draw(context: Context, what: Int) {
        val app = context.applicationContext
        tongue(app)
        for (one in listOf(ASK, TALKS, DAY, PET, VPN)) if (what and one != 0) for (id in Widgets.ids(app, kind(one)))
            try { AppWidgetManager.getInstance(app).updateAppWidget(id, view(app, one, room(app, id))) } catch (_: RuntimeException) { }
    }
    internal fun view(app: Context, what: Int, room: Room): RemoteViews = when (what) { TALKS -> talks(app, room); DAY -> day(app, room); PET -> pet(app, room); VPN -> connect(app, room); else -> ask(app, room) }

    @JvmStatic fun door(app: Context, code: Int, name: String): PendingIntent = PendingIntent.getActivity(app, 700 + code, Intent(app, MainActivity::class.java).setAction(DOOR).putExtra("door", name)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun camera(app: Context): PendingIntent = PendingIntent.getActivity(app, 760, Intent(app, MainActivity::class.java).setAction(MainActivity.ACTION_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun tap(app: Context, action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(app, code, Intent(app, WidgetActions::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun vpnDoor(app: Context): PendingIntent = PendingIntent.getActivity(app, 761, Intent(VvVpnService.OPEN).setClass(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun RemoteViews.show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)

    // ---------- a question ----------

    private fun ask(app: Context, room: Room) = RemoteViews(app.packageName, R.layout.widget_ask).apply {
        setTextViewText(R.id.w_ask, tr("Спросите VVVion", "Ask VVVion", "VVVion-нан сұраңыз"))
        val face = kept(app, "pet")
        setImageViewBitmap(R.id.w_face, face(face, FaceMood.CALM, 96))
        setOnClickPendingIntent(R.id.w_pill, door(app, 1, "ask"))
        setOnClickPendingIntent(R.id.w_mic, door(app, 2, "talk")); setContentDescription(R.id.w_mic, tr("Поговорить голосом", "Talk by voice", "Дауыспен сөйлесу"))
        setOnClickPendingIntent(R.id.w_photo, camera(app)); setContentDescription(R.id.w_photo, tr("Снять и спросить", "Take a photo and ask", "Түсіріп сұрау"))
        show(R.id.w_photo, room.wide >= 210)
        show(R.id.w_more, room.tall >= 118)
        for ((at, one) in listOf(
            Triple(R.id.w_a, R.id.w_at, tr("Чаты", "Chats", "Чаттар")) to Widgets.openApp(app, 71, "/c/messages"),
            Triple(R.id.w_b, R.id.w_bt, tr("Музыка", "Music", "Музыка")) to Widgets.openApp(app, 72, "/?place=play&view=listen"),
            Triple(R.id.w_c, R.id.w_ct, tr("Календарь", "Calendar", "Күнтізбе")) to Widgets.openApp(app, 73, "/?place=services&svc=calendar"),
            Triple(R.id.w_d, R.id.w_dt, tr("Диск", "Disk", "Диск")) to Widgets.openApp(app, 74, "/c/disk"),
        )) { setTextViewText(at.second, at.third); setOnClickPendingIntent(at.first, one) }
    }

    // ---------- chats ----------

    private fun talks(app: Context, room: Room) = RemoteViews(app.packageName, R.layout.widget_list).apply {
        val signed = who().isNotEmpty()
        val home = if (signed) kept(app, "talks") else null
        val rows = home?.optJSONArray("rooms").each(::readRoom)
        val unread = home?.optInt("unread") ?: 0
        val hidden = AppLock.hidesNotices(app)
        head(app, this, tr("Сообщения", "Messages", "Хабарламалар"), if (unread > 0) unread.toString() else "", R.drawable.ic_d_chat, Widgets.openApp(app, 75, "/c/messages"))
        setImageViewResource(R.id.w_do, R.drawable.ic_d_fresh); setContentDescription(R.id.w_do, tr("Обновить", "Refresh", "Жаңарту")); setOnClickPendingIntent(R.id.w_do, tap(app, ACT_FRESH, 762))
        val count = ((room.tall - 62) / 52).coerceIn(1, 8)
        removeAllViews(R.id.w_rows)
        val empty = when {
            !signed -> tr("Войдите, чтобы видеть чаты", "Sign in to see your chats", "Чаттарды көру үшін кіріңіз")
            home == null -> waiting(app, "talks")
            hidden -> if (unread > 0) tr("Новых сообщений: ", "New messages: ", "Жаңа хабарламалар: ") + unread else tr("Новых сообщений нет", "No new messages", "Жаңа хабарлама жоқ")
            rows.isEmpty() -> tr("Чатов пока нет", "No chats yet", "Әзірге чат жоқ")
            else -> ""
        }
        note(this, empty)
        if (empty.isEmpty()) for (one in rows.take(count)) addView(R.id.w_rows, RemoteViews(app.packageName, R.layout.widget_talk).apply {
            setImageViewBitmap(R.id.w_face, portrait(app, one.id, one.title, one.peerId ?: one.id))
            setTextViewText(R.id.w_name, one.title)
            setTextViewText(R.id.w_text, (if (one.mine && one.preview.isNotEmpty()) tr("Вы: ", "You: ", "Сіз: ") else "") + one.preview.ifEmpty { tr("Чат создан", "The chat is ready", "Чат құрылды") })
            setTextViewText(R.id.w_time, moment(app, one.at))
            show(R.id.w_new, one.unread > 0); setTextViewText(R.id.w_new, if (one.unread > 99) "99+" else one.unread.toString())
            setOnClickPendingIntent(R.id.w_row, Widgets.openApp(app, 76, "/messages/${one.id}"))
        })
    }
    private fun head(app: Context, view: RemoteViews, title: String, badge: String, icon: Int, open: PendingIntent) = view.run {
        setTextViewText(R.id.w_title, title); setTextViewText(R.id.w_badge, badge); show(R.id.w_badge, badge.isNotEmpty())
        setImageViewResource(R.id.w_icon, icon)
        setOnClickPendingIntent(R.id.w_head, open); setOnClickPendingIntent(R.id.w_note, open)
    }
    private fun note(view: RemoteViews, text: String) = view.run { show(R.id.w_note, text.isNotEmpty()); show(R.id.w_rows, text.isEmpty()); setTextViewText(R.id.w_note, text) }
    private fun waiting(app: Context, name: String) = if (prefs(app).getBoolean("$name.late", false)) tr("Нет связи. Обновится само", "No connection. It will refresh itself", "Байланыс жоқ. Өзі жаңарады") else tr("Загружаю…", "Loading…", "Жүктелуде…")
    private fun moment(app: Context, at: Long): String {
        if (at <= 0) return ""
        val today = dayStart(System.currentTimeMillis())
        return if (at >= today) DateFormat.getTimeFormat(app).format(Date(at)) else SimpleDateFormat(if (at > dayPlus(today, -6)) "EE" else "d MMM", Locale.forLanguageTag(chatLang())).format(Date(at))
    }
    /** Small pictures of people wait in the cache of the app: a widget must be drawn at once and without the network. */
    private fun faceFile(app: Context, id: String) = java.io.File(java.io.File(app.cacheDir, "deck").apply { mkdirs() }, Integer.toHexString(id.hashCode()) + ".png")
    private fun faces(app: Context, wire: BackendWire, rows: JSONArray?) {
        for (i in 0 until minOf(rows?.length() ?: 0, 8)) {
            val row = rows!!.optJSONObject(i) ?: continue
            val file = faceFile(app, row.optString("id"))
            val address = row.text("image")
            val full = when { address == null -> null; address.startsWith("https://") -> address; address.startsWith("/") && !address.startsWith("//") -> DesktopQrProtocol.ORIGIN + address; else -> null }
            if (full == null) { file.delete(); continue }
            if (file.isFile && System.currentTimeMillis() - file.lastModified() < 12 * 60 * 60_000L) continue
            try {
                wire.pictures.newCall(Request.Builder().url(full).build()).execute().use { answer ->
                    val bytes = if (answer.isSuccessful && (answer.body?.contentLength() ?: 0) < 3_000_000) answer.body?.bytes() else null
                    val whole = bytes?.let { small(it, 104) }
                    if (whole != null) file.outputStream().use { round(whole, 104).compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            } catch (_: java.io.IOException) { } catch (_: IllegalArgumentException) { }
        }
    }
    private fun small(bytes: ByteArray, side: Int): Bitmap? {
        val look = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, look)
        look.inSampleSize = 1; while (minOf(look.outWidth, look.outHeight) / (look.inSampleSize * 2) >= side) look.inSampleSize *= 2
        look.inJustDecodeBounds = false
        return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, look)
    }
    private fun round(whole: Bitmap, side: Int, corner: Float = side / 2f): Bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { out ->
        val canvas = android.graphics.Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), corner, corner, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val k = minOf(whole.width, whole.height)
        canvas.drawBitmap(whole, android.graphics.Rect((whole.width - k) / 2, (whole.height - k) / 2, (whole.width + k) / 2, (whole.height + k) / 2), android.graphics.Rect(0, 0, side, side), paint)
    }
    private val INKS = intArrayOf(0xFF8778AD.toInt(), 0xFF567291.toInt(), 0xFF6C946E.toInt(), 0xFF8F543B.toInt(), 0xFF7C5D73.toInt(), 0xFFB07A2A.toInt())
    private fun portrait(app: Context, id: String, name: String, seed: String): Bitmap {
        faceFile(app, id).takeIf { it.isFile }?.let { file -> android.graphics.BitmapFactory.decodeFile(file.path)?.let { return it } }
        return Bitmap.createBitmap(104, 104, Bitmap.Config.ARGB_8888).also { out ->
            val canvas = android.graphics.Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INKS[Math.floorMod(seed.hashCode(), INKS.size)] }
            canvas.drawCircle(52f, 52f, 52f, paint)
            paint.color = android.graphics.Color.WHITE; paint.textSize = 46f; paint.textAlign = Paint.Align.CENTER; paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            val letter = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "V"
            canvas.drawText(letter, 52f, 52f - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    // ---------- the day ----------

    private fun day(app: Context, room: Room) = RemoteViews(app.packageName, R.layout.widget_day).apply {
        val now = System.currentTimeMillis()
        val today = dayStart(now)
        val words = Locale.forLanguageTag(chatLang())
        val signed = who().isNotEmpty()
        val home = if (signed) kept(app, "day") else null
        val events = readEvents(home?.optJSONArray("events")).filter { it.end > now }
        setTextViewText(R.id.w_date, SimpleDateFormat("d", words).format(Date(now)))
        setTextViewText(R.id.w_week, SimpleDateFormat("EEEE", words).format(Date(now)).replaceFirstChar { it.uppercase(words) })
        val nowOnes = onDay(events, today)
        setTextViewText(R.id.w_sum, when { home == null -> SimpleDateFormat("LLLL", words).format(Date(now)); nowOnes.isEmpty() -> tr("Сегодня свободно", "Nothing today", "Бүгін бос"); else -> tr("Сегодня дел: ", "Today: ", "Бүгін: ") + nowOnes.size })
        val open = Widgets.openApp(app, 73, "/?place=services&svc=calendar")
        setOnClickPendingIntent(R.id.w_head, open); setOnClickPendingIntent(R.id.w_note, open)
        setOnClickPendingIntent(R.id.w_do, door(app, 3, "event")); setContentDescription(R.id.w_do, tr("Новое событие", "New event", "Жаңа оқиға"))
        removeAllViews(R.id.w_rows)
        val hidden = AppLock.hidesNotices(app)
        val empty = when {
            !signed -> tr("Войдите, чтобы видеть события", "Sign in to see your events", "Оқиғаларды көру үшін кіріңіз")
            home == null -> waiting(app, "day")
            hidden -> tr("Подробности скрыты кодом", "The details are behind the code", "Мәліметтер кодпен жасырылған")
            events.isEmpty() -> tr("На неделе событий нет. Нажмите +, чтобы добавить", "Nothing this week. Tap + to add", "Аптада оқиға жоқ. Қосу үшін + басыңыз")
            else -> ""
        }
        note(this, empty)
        if (empty.isNotEmpty()) return@apply
        // Rows of the days ahead stand under the name of their day; the place on the screen is counted in dp.
        var left = room.tall - 80
        for (step in 0..7) {
            val at = dayPlus(today, step)
            // An event over several days is told once, on the first day it is still ahead.
            val ones = onDay(events, at).filter { step == 0 || dayStart(it.start) == at }.sortedBy { if (it.whole) 0 else it.start }
            if (ones.isEmpty() || left < 40) continue
            if (step > 0) {
                if (left < 62) break
                addView(R.id.w_rows, RemoteViews(app.packageName, R.layout.widget_cap).apply { setTextViewText(R.id.w_cap, if (step == 1) tr("Завтра", "Tomorrow", "Ертең") else SimpleDateFormat("EEEE, d MMMM", words).format(Date(at)).replaceFirstChar { it.uppercase(words) }) })
                left -= 24
            }
            for (one in ones) {
                if (left < 38) break
                left -= 42
                addView(R.id.w_rows, RemoteViews(app.packageName, R.layout.widget_event).apply {
                    setInt(R.id.w_bar, "setColorFilter", ink(one.color))
                    setTextViewText(R.id.w_name, one.title.ifEmpty { tr("Без названия", "Untitled", "Атаусыз") })
                    val clock = DateFormat.getTimeFormat(app)
                    setTextViewText(R.id.w_text, listOf(if (one.whole) tr("Весь день", "All day", "Күні бойы") else (if (one.start <= now) tr("Идёт до ", "Until ", "Аяқталуы: ") + clock.format(Date(one.end)) else clock.format(Date(one.start)) + " – " + clock.format(Date(one.end))), one.place).filter { it.isNotEmpty() }.joinToString(" · "))
                    setOnClickPendingIntent(R.id.w_row, Widgets.openApp(app, 77, "/?place=services&svc=calendar&event=" + escape(one.id)))
                })
            }
        }
    }
    private fun ink(color: String) = try { android.graphics.Color.parseColor(color) } catch (_: IllegalArgumentException) { AppNotifier.ACCENT } catch (_: StringIndexOutOfBoundsException) { AppNotifier.ACCENT }

    // ---------- Connect ----------

    private fun connect(app: Context, room: Room) = RemoteViews(app.packageName, R.layout.widget_connect).apply {
        val state = VvVpnService.state()
        val on = state == VpnSession.State.ON
        val busy = VpnSession.active(state) && !on
        val ready = VpnTile.ready(app)
        setInt(R.id.w_power, "setBackgroundResource", if (on) R.drawable.widget_power_on else if (busy) R.drawable.widget_power_busy else R.drawable.widget_power)
        Widgets.paint(this, app, R.id.w_power, "setColorFilter", if (on) R.color.widget_on_accent else R.color.widget_text)
        setTextViewText(R.id.w_state, when { on -> tr("Подключено", "Connected", "Қосылды"); state == VpnSession.State.RECONNECTING -> tr("Возвращаю связь", "Reconnecting", "Байланысты қайтарудамын"); busy -> tr("Подключаюсь…", "Connecting…", "Қосылудамын…"); state == VpnSession.State.ERROR -> tr("Не вышло подключиться", "Could not connect", "Қосылу шықпады"); else -> tr("Выключено", "Off", "Өшірулі") })
        val since = prefs(app).getLong("vpnSince", 0)
        val clock = on && since > 0
        show(R.id.w_clock, clock); show(R.id.w_hint, (!clock || room.tall >= 100) && room.tall >= 58)
        if (clock) setChronometer(R.id.w_clock, SystemClock.elapsedRealtime() - (System.currentTimeMillis() - since), null, true) else setChronometer(R.id.w_clock, 0, null, false)
        setTextViewText(R.id.w_hint, if (VpnSession.active(state) && VvVpnService.where().isNotEmpty()) VvVpnService.where() else if (ready) "VVVion Connect" else tr("Нажмите, чтобы настроить", "Tap to set up", "Баптау үшін басыңыз"))
        setOnClickPendingIntent(R.id.w_root, vpnDoor(app))
        setContentDescription(R.id.w_power, if (VpnSession.active(state)) tr("Отключить", "Disconnect", "Ажырату") else tr("Подключить", "Connect", "Қосу"))
        setOnClickPendingIntent(R.id.w_power, if (ready || VpnSession.active(state)) tap(app, ACT_VPN, 763) else vpnDoor(app))
    }

    // ---------- the vion ----------

    private fun pet(app: Context, room: Room) = RemoteViews(app.packageName, R.layout.widget_vion).apply {
        val signed = who().isNotEmpty()
        val row = if (signed) kept(app, "pet") else null
        val joy = row?.optDouble("joy", 0.0)?.toInt() ?: 0
        val glad = row != null && System.currentTimeMillis() - row.optLong("glad") < 3_500
        val mood = when { row == null -> FaceMood.CALM; glad || joy >= 80 -> FaceMood.JOY; joy < 30 -> FaceMood.OOPS; else -> FaceMood.CALM }
        setImageViewBitmap(R.id.w_face, face(row, mood, 280))
        setTextViewText(R.id.w_name, row?.optString("name").orEmpty().ifEmpty { tr("Вион", "Vion", "Вион") })
        val streak = row?.optInt("streak") ?: 0
        setTextViewText(R.id.w_text, when {
            !signed -> tr("Войдите, чтобы заботиться", "Sign in to take care", "Қамқорлық үшін кіріңіз")
            row == null -> waiting(app, "pet")
            glad -> tr("Ему приятно!", "It feels nice!", "Оған ұнады!")
            streak > 0 && row.optBoolean("cared") -> tr("Дней заботы подряд: ", "Days of care in a row: ", "Қатарынан қамқорлық күні: ") + streak
            streak > 0 -> tr("Серия $streak, сегодня ещё не кормили", "Streak $streak, not fed today yet", "Серия $streak, бүгін әлі тамақтанбады")
            else -> tr("Радость ", "Joy ", "Қуаныш ") + "$joy%"
        })
        setProgressBar(R.id.w_joy, 100, joy, false); show(R.id.w_joy, row != null)
        val open = door(app, 4, "pet")
        setOnClickPendingIntent(R.id.w_root, open)
        val strokes = row != null && row.optInt("strokes") > 0 && !row.optBoolean("full")
        setTextViewText(R.id.w_do, if (strokes) tr("Погладить", "Stroke", "Сипау") else tr("Покормить", "Feed", "Тамақтандыру"))
        show(R.id.w_do, row != null && room.tall >= 150)
        setOnClickPendingIntent(R.id.w_do, if (strokes) tap(app, ACT_PET, 764) else open)
    }
    private fun face(row: JSONObject?, mood: FaceMood, side: Int): Bitmap {
        val kind = AiFaceKind.entries.firstOrNull { it.id == row?.optString("face") } ?: AiFaceKind.Pebble
        val skin = Skin(kind, readLook(row?.optJSONObject("look")?.optJSONArray("code")))
        val image = ImageBitmap(side, side)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(side.toFloat(), side.toFloat())) {
            field { val look = skin.look; if (look != null) lookFigure(skin, look, mood, 1f, deep = false) else { shell(kind); translate { looks(kind, mood, 1f) } } }
        }
        return image.asAndroidBitmap()
    }

    /** The cover of what is playing now, with soft corners. */
    @JvmStatic fun cover(bytes: ByteArray?): Bitmap? = try { bytes?.let { small(it, 160) }?.let { round(it, 160, 28f) } } catch (_: RuntimeException) { null }
}

/** One kind of widget: drawn at once from what is known, then asked for again. */
abstract class DeckWidget(private val what: Int) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Deck.draw(context, what)
        val wait = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { try { withTimeoutOrNull(9_500) { Deck.fresh(context.applicationContext, what) } } catch (_: RuntimeException) { } finally { wait.finish() } }
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = Deck.draw(context, what)
}
class AskWidget : DeckWidget(Deck.ASK)
class TalksWidget : DeckWidget(Deck.TALKS)
class DayWidget : DeckWidget(Deck.DAY)
class ConnectWidget : DeckWidget(Deck.VPN)
class VionWidget : DeckWidget(Deck.PET)
