package space.vvvion.app

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject

/** The widgets of the home screen as the launcher draws them, with sample data. */
/** What the list of widgets of the launcher shows: the layouts of the previews. */
internal fun widgetLooks(activity: Activity, light: Boolean): View {
    val dp = activity.resources.displayMetrics.density
    val dressed = activity.createConfigurationContext(Configuration(activity.resources.configuration).apply { uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or if (light) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES; setLocale(java.util.Locale.forLanguageTag("ru")) })
    val wall = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding((14 * dp).toInt(), (48 * dp).toInt(), (14 * dp).toInt(), (14 * dp).toInt()) }
    fun row(vararg all: Triple<Int, Int, Int>) = wall.addView(LinearLayout(activity).apply { for ((wide, tall, layout) in all) { val box = FrameLayout(dressed); box.addView(RemoteViews(dressed.packageName, layout).apply(dressed, box)); addView(box, LinearLayout.LayoutParams((wide * dp).toInt(), (tall * dp).toInt()).apply { setMargins(0, 0, (8 * dp).toInt(), (8 * dp).toInt()) }) } })
    row(Triple(372, 150, R.layout.widget_look_weather)); row(Triple(372, 120, R.layout.widget_look_player)); row(Triple(372, 70, R.layout.widget_look_ask)); row(Triple(181, 140, R.layout.widget_look_rates), Triple(181, 140, R.layout.widget_look_balance))
    row(Triple(272, 80, R.layout.widget_look_connect)); row(Triple(372, 222, R.layout.widget_look_talks)); row(Triple(222, 160, R.layout.widget_look_day), Triple(140, 180, R.layout.widget_look_vion))
    return ScrollView(activity).apply { setBackgroundColor(0xFF4C6B4F.toInt()); addView(wall) }
}
internal fun widgetWall(activity: Activity, light: Boolean, more: Boolean): View {
    val app = activity.applicationContext
    ownLang = "ru"
    Widgets.sample = "__Host-grok-auth.session_token=sample"
    val now = System.currentTimeMillis()
    val rooms = JSONArray()
    fun room(id: String, name: String, text: String, ago: Int, unread: Int, mine: Boolean = false) { rooms.put(JSONObject().put("id", id).put("kind", "dm").put("title", name).put("preview", text).put("at", NativeCalendarContract.iso(now - ago * 60_000L)).put("unread", unread).put("mine", mine)) }
    room("room-felmochka", "Felmochka", "Наброски нового экрана", 3, 2); room("room-core-00", "Разработка Core", "Сборка готова, посмотрите", 95, 14); room("room-aigerim", "Айгерим", "Утвердили лавандовый акцент", 1500, 0, true); room("room-dina-00", "Дина", "Видеосообщение", 4000, 0)
    app.getSharedPreferences("deck", Context.MODE_PRIVATE).edit().putString("talks", JSONObject().put("rooms", rooms).put("unread", 16).toString()).putString("day", JSONObject().put("events", sampleEvents()).toString())
        .putString("pet", JSONObject("""{"face":"spark","name":"Искорка","joy":72,"mood":"ok","strokes":3,"full":false,"cared":true,"streak":5}""").toString()).commit()
    val hours = JSONArray(); for ((h, t, c) in listOf(Triple(9, -7, 116), Triple(12, -3, 113), Triple(15, -2, 113), Triple(18, -5, 119), Triple(21, -8, 326), Triple(0, -9, 326))) hours.put(JSONObject().put("h", h).put("t", t).put("c", c))
    val days = JSONArray(); for ((d, hi, c) in listOf(Triple("2026-12-31", -2, 113), Triple("2027-01-01", -4, 326), Triple("2027-01-02", 1, 296))) days.put(JSONObject().put("d", d).put("hi", hi).put("lo", hi - 7).put("c", c))
    app.getSharedPreferences(Widgets.PREFS, Context.MODE_PRIVATE).edit().putString("w_for", "Алматы").putInt("x_t", -4).putInt("x_feel", -8).putInt("x_code", 116).putInt("x_hi", -2).putInt("x_lo", -9).putBoolean("x_hasday", true).putString("x_more", JSONObject().put("hours", hours).put("days", days).toString())
        .putLong("weather_at", now).putBoolean("weather_err", false).putFloat("r_usd", 512.4f).putFloat("r_eur", 561.8f).putFloat("r_rub", 5.61f).putFloat("q_usd", 511.1f).putFloat("q_eur", 563.0f).putFloat("q_rub", 5.58f).putLong("rates_at", now).putBoolean("rates_err", false)
        .putString("b_state", "ok").putString("b_session", WidgetSession.fingerprint(Widgets.sample)).putString("b_val", "12480").putLong("balance_at", now).putBoolean("balance_err", false).putString("p_title", "Северный ветер").putString("p_artist", "Группа Прибой").putBoolean("p_playing", true).putString("p_src", "native").commit()
    val dressed = activity.createConfigurationContext(Configuration(activity.resources.configuration).apply { uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or if (light) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES; setLocale(java.util.Locale("ru")) })
    val dp = activity.resources.displayMetrics.density
    val wall = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding((14 * dp).toInt(), (52 * dp).toInt(), (14 * dp).toInt(), (40 * dp).toInt()) }
    fun row(vararg all: Triple<Int, Int, (Int, Int) -> RemoteViews>) = wall.addView(LinearLayout(activity).apply { gravity = Gravity.START
        for ((wide, tall, make) in all) { val box = FrameLayout(dressed); box.addView(make(wide, tall).apply(dressed, box)); addView(box, LinearLayout.LayoutParams((wide * dp).toInt(), (tall * dp).toInt()).apply { rightMargin = (10 * dp).toInt(); bottomMargin = (12 * dp).toInt() }) } })
    fun deck(what: Int) = { wide: Int, tall: Int -> Deck.view(dressed, what, Deck.Room(wide, tall)) }
    fun old(layout: Int, put: (RemoteViews, Int, Int) -> Unit) = { wide: Int, tall: Int -> RemoteViews(dressed.packageName, layout).also { put(it, wide, tall) } }
    val weather = old(R.layout.widget_weather) { view, wide, tall -> Widgets.weather(dressed, view, wide, tall) }
    val balance = old(R.layout.widget_balance) { view, wide, tall -> Widgets.balance(dressed, view, wide, tall) }
    val rates = old(R.layout.widget_rates) { view, wide, _ -> Widgets.rates(dressed, view, wide) }
    val player = old(R.layout.widget_player) { view, wide, _ -> Widgets.player(dressed, view, wide) }
    if (!more) {
        row(Triple(372, 70, deck(Deck.ASK)))
        row(Triple(372, 150, deck(Deck.ASK)))
        row(Triple(372, 230, deck(Deck.TALKS)))
        row(Triple(372, 262, deck(Deck.DAY)))
    } else {
        row(Triple(181, 200, deck(Deck.PET)), Triple(181, 200, balance))
        row(Triple(372, 78, deck(Deck.VPN)))
        row(Triple(372, 116, player))
        row(Triple(181, 130, rates), Triple(181, 130, weather))
        row(Triple(372, 262, weather))
    }
    return ScrollView(activity).apply { background = GradientDrawable(GradientDrawable.Orientation.TL_BR, if (light) intArrayOf(0xFFB9C7DD.toInt(), 0xFFE6D3DF.toInt()) else intArrayOf(0xFF26304A.toInt(), 0xFF4B3557.toInt())); addView(wall) }
}
