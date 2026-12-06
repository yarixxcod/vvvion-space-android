package space.vvvion.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.webkit.CookieManager;
import android.widget.RemoteViews;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import org.json.JSONObject;

/**
 * 3.0.0-beta3: home-screen widgets (weather, KZT rates, wuble balance, now playing). No new permissions, no new libraries.
 * Network widgets are refreshed by the system (updatePeriodMillis = 30 min, the platform minimum), when the app comes to the front (throttled)
 * and when the user adds the widget. Time-limited network requests run on worker threads. Weather and rates can keep their last result
 * on failure; private wallet data is only shown for its own verified session. Cookies are read from CookieManager, sent only to
 * the canonical site, and never logged or stored.
 */
final class Widgets {
    private Widgets() {}

    static final String PREFS = "widgets";
    static final String ACT_PLAY = "space.vvvion.app.W_PLAY", ACT_PREV = "space.vvvion.app.W_PREV", ACT_NEXT = "space.vvvion.app.W_NEXT";
    static final String SITE = "https://vvvion.space";
    /** Canonical private JSON API: the balance field is available only with a verified session. */
    static final String WIDGETS_URL = SITE + "/api/app/widgets";
    static final String DEFAULT_CITY = "Алматы";
    static final long RESUME_THROTTLE_MS = 15 * 60_000;
    private static long lastResume = 0;

    private static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static int[] ids(Context c, Class<?> provider) {
        try { return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, provider)); } catch (Throwable t) { return new int[0]; }
    }
    private static boolean any(Context c, Class<?> p) { return ids(c, p).length > 0; }

    private static PendingIntent openApp(Context c, int code, String route) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (route != null) i.setData(Uri.parse(SITE + route));
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private static PendingIntent action(Context c, String act, int code) {
        Intent i = new Intent(c, WidgetActions.class).setAction(act);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private static void push(Context c, Class<?> provider, RemoteViews rv) {
        try { AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c, provider), rv); } catch (Throwable ignored) {}
    }
    private static boolean stale(SharedPreferences p, String k, long maxAge) {
        return WidgetFormat.freshness(System.currentTimeMillis(), p.getLong(k + "_at", 0), p.getBoolean(k + "_err", false), maxAge) == WidgetFormat.Fresh.STALE;
    }
    private static String upd(Context c, SharedPreferences p, String k, long maxAge) {
        long now = System.currentTimeMillis(), at = p.getLong(k + "_at", 0);
        boolean err = p.getBoolean(k + "_err", false);
        if (at <= 0) return c.getString(err ? R.string.widget_offline : R.string.widget_loading);
        long age = now - at;
        String time = age >= 0 && age < 60_000 ? c.getString(R.string.widget_now)
            : age >= 0 && age < 3_600_000 ? c.getString(R.string.widget_minutes, age / 60_000)
            : java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, locale(c)).format(new java.util.Date(at));
        String value = c.getString(stale(p, k, maxAge) ? R.string.widget_stale : R.string.widget_updated, time);
        return err ? c.getString(R.string.widget_footer_offline, value) : value;
    }

    private static Locale locale(Context c) {
        return c.getResources().getConfiguration().getLocales().get(0);
    }

    private static int valueColor(Context c, boolean stale) {
        return c.getColor(stale ? R.color.widget_muted : R.color.widget_text);
    }

    // ---------------------------------------------------------------- refresh entry points
    /** Fetches and renders the three network widgets that are on a home screen. Blocking: call from a worker thread. */
    static void refreshNetwork(Context c) {
        c = c.getApplicationContext();
        onSessionMaybeChanged(c);
        if (any(c, BalanceWidget.class)) { fetchBalance(c); renderBalance(c); }
        if (any(c, WeatherWidget.class)) { fetchWeather(c); renderWeather(c); }
        if (any(c, RatesWidget.class)) { fetchRates(c); renderRates(c); }
    }

    /** The network came back: refresh only the widgets whose last refresh failed (throttled, worker thread). */
    private static long lastNet = 0;
    static void refreshOnNetwork(Context c) {
        final Context a = c.getApplicationContext();
        long now = System.currentTimeMillis();
        if (now - lastNet < 60_000) return;
        SharedPreferences p = sp(a);
        boolean need = (p.getBoolean("weather_err", false) && any(a, WeatherWidget.class)) || (p.getBoolean("rates_err", false) && any(a, RatesWidget.class))
            || (p.getBoolean("balance_err", false) && any(a, BalanceWidget.class));
        if (!need) return;
        lastNet = now;
        Thread t = new Thread(() -> { try { refreshNetwork(a); } catch (Throwable ignored) {} }, "vv-widgets-net");
        t.setDaemon(true); t.start();
    }

    static void refreshOnResume(Context c) {
        final Context a = c.getApplicationContext();
        long now = System.currentTimeMillis();
        if (now - lastResume < RESUME_THROTTLE_MS) return;
        if (!any(a, WeatherWidget.class) && !any(a, RatesWidget.class) && !any(a, BalanceWidget.class)) return;
        lastResume = now;
        Thread t = new Thread(() -> { try { refreshNetwork(a); } catch (Throwable ignored) {} }, "vv-widgets");
        t.setDaemon(true); t.start();
    }

    private static String cookieHeader() {
        try { return CookieManager.getInstance().getCookie(SITE); }
        catch (RuntimeException unavailable) { return null; }
    }

    static boolean hasSession() { return WidgetSession.fingerprint(cookieHeader()) != null; }

    private static final Object BALANCE_LOCK = new Object();

    /** Logout or an account change invalidates both the visible balance and any in-flight result. */
    static void onSessionMaybeChanged(Context c) {
        synchronized (BALANCE_LOCK) {
            SharedPreferences p = sp(c);
            String session = WidgetSession.fingerprint(cookieHeader());
            String previous = p.getString("b_session", null);
            if (WidgetSession.matches(previous, session)) return;
            if (session == null && previous == null && "login".equals(p.getString("b_state", "")) && !p.contains("b_val")) return;
            ++sessionGeneration;
            lastAccount = 0;
            attemptedSession = null;
            wipeBalance(p, session == null ? "login" : "");
            if (any(c, BalanceWidget.class)) renderBalance(c);
        }
    }

    private static void wipeBalance(SharedPreferences p, String state) {
        p.edit().putString("b_state", state).remove("b_session").remove("b_val")
            .remove("balance_at").remove("balance_err").apply();
    }

    /** After a login: fetch the balance right away (worker thread). */
    static void refreshAccountNow(Context c) {
        final Context a = c.getApplicationContext();
        if (!any(a, BalanceWidget.class)) return;
        Thread t = new Thread(() -> { try { syncAccount(a, true); renderBalance(a); } catch (Throwable ignored) {} }, "vv-widget-login");
        t.setDaemon(true); t.start();
    }

    // ---------------------------------------------------------------- HTTP
    private static String get(String url, String cookie, int[] status) throws Exception { return get(url, cookie, status, "VVVionSpace-Widget/3.0 (Android)", 256 * 1024); }

    private static String get(String url, String cookie, int[] status, String ua, int cap) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(7000); c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(cookie == null);   // a request that carries the session cookie never follows a redirect elsewhere
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "application/json");
            if (cookie != null) c.setRequestProperty("Cookie", cookie);
            int code = c.getResponseCode();
            if (status != null) status[0] = code;
            if (code != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[4096]; int n, total = 0;
                while ((n = in.read(b)) > 0) { total += n; if (total > cap) return null; out.write(b, 0, n); }
                return out.toString("UTF-8");
            }
        } finally { c.disconnect(); }
    }

    // ---------------------------------------------------------------- weather: same service and wording as the site (wttr.in, src/lib/weather/*)
    private static final java.util.regex.Pattern CITY_RE = java.util.regex.Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{N} .,'-]{1,59}$");

    /** Same rules as the site's cleanCity(). Returns null when the name would not be accepted. */
    static String cleanCity(String v) {
        if (v == null) return null;
        String c = v.replaceAll("[\\u0000-\\u001f]", " ").replaceAll("\\s+", " ").trim();
        if (c.length() > 60) c = c.substring(0, 60);
        return CITY_RE.matcher(c).matches() ? c : null;
    }

    static String city(Context c) {
        String v = sp(c).getString("w_city", null);
        return v == null || v.isEmpty() ? DEFAULT_CITY : v;
    }

    /** VvvionApp.setWidgetCity(): the page tells which city the user follows (first saved city). Cached; weather is re-fetched in the background. */
    static void setCity(Context c, String raw) {
        final Context a = c.getApplicationContext();
        final String city = cleanCity(raw);
        if (city == null) return;
        SharedPreferences p = sp(a);
        if (city.equals(p.getString("w_city", ""))) return;
        p.edit().putString("w_city", city).apply();
        if (!any(a, WeatherWidget.class)) return;
        renderWeather(a);
        Thread t = new Thread(() -> { try { fetchWeather(a); renderWeather(a); } catch (Throwable ignored) {} }, "vv-widget-city");
        t.setDaemon(true); t.start();
    }

    static void fetchWeather(Context c) {
        SharedPreferences p = sp(c);
        String city = city(c);
        try {
            String body = get("https://wttr.in/" + Uri.encode(city) + "?format=j1", null, null, "curl/8.7.1", 1_500_000);
            if (body == null || body.trim().startsWith("<")) throw new Exception("http");
            JSONObject root = new JSONObject(body);
            JSONObject now = root.getJSONArray("current_condition").getJSONObject(0);
            int code = codeOf(now.opt("weatherCode"));
            int temp = wnum(now.opt("temp_C"), 0);
            int feels = wnum(now.opt("FeelsLikeC"), temp);
            org.json.JSONArray w = root.optJSONArray("weather");
            JSONObject day = w != null && w.length() > 0 ? w.optJSONObject(0) : null;
            SharedPreferences.Editor e = p.edit().putString("w_for", city).putInt("x_t", temp).putInt("x_feel", feels).putInt("x_code", code)
                .putLong("weather_at", System.currentTimeMillis()).putBoolean("weather_err", false);
            if (day != null) e.putInt("x_hi", wnum(day.opt("maxtempC"), temp)).putInt("x_lo", wnum(day.opt("mintempC"), temp)).putBoolean("x_hasday", true);
            else e.putBoolean("x_hasday", false);
            e.apply();
        } catch (Throwable t) { p.edit().putBoolean("weather_err", true).apply(); }
    }

    /** parse.ts num(): Number(value), rounded, clamped to -80..60, fallback when not numeric. */
    private static int wnum(Object v, int fallback) {
        try {
            double d = v instanceof Number ? ((Number) v).doubleValue() : Double.parseDouble(String.valueOf(v).trim());
            if (Double.isNaN(d) || Double.isInfinite(d)) return fallback;
            return (int) Math.max(-80, Math.min(60, Math.round(d)));
        } catch (Throwable t) { return fallback; }
    }
    /** Match the site weather parser; 122 denotes overcast. */
    private static int codeOf(Object v) {
        try { double d = v instanceof Number ? ((Number) v).doubleValue() : Double.parseDouble(String.valueOf(v).trim()); return Double.isNaN(d) ? 122 : (int) Math.round(d); } catch (Throwable t) { return 122; }
    }

    private static String deg(int v) { return (v < 0 ? "−" : "") + Math.abs(v) + "°"; }

    private static boolean in(int c, int... l) { for (int x : l) if (x == c) return true; return false; }

    /** parse.ts weatherKind() -> emoji for the same kinds the site draws (sun/partly/cloud/rain/snow/storm/fog). */
    private static String kindIcon(int c) {
        if (in(c, 200, 386, 389, 392, 395)) return "⛈";
        if (in(c, 179, 182, 185, 227, 230, 281, 284, 311, 314, 317, 320, 323, 326, 329, 332, 335, 338, 350, 362, 365, 368, 371, 374, 377)) return "❄️";
        if (in(c, 176, 263, 266, 293, 296, 299, 302, 305, 308, 353, 356, 359)) return "🌧";
        if (in(c, 143, 149, 248, 260)) return "🌫";
        if (c == 113) return "☀️";
        if (c == 116) return "⛅";
        return "☁️";
    }
    private static int describe(int code) {
        return switch (kindIcon(code)) {
            case "⛈" -> R.string.widget_storm;
            case "❄️" -> R.string.widget_snow;
            case "🌧" -> R.string.widget_rain;
            case "🌫" -> R.string.widget_fog;
            case "☀️" -> R.string.widget_sun;
            case "⛅" -> R.string.widget_partly;
            default -> R.string.widget_cloud;
        };
    }

    static void renderWeather(Context c) {
        SharedPreferences p = sp(c);
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget_weather);
        boolean have = p.getLong("weather_at", 0) != 0;
        String shown = have ? p.getString("w_for", city(c)) : city(c);
        rv.setTextViewText(R.id.w_label, c.getString(R.string.widget_weather_city, shown));
        if (!have) {
            boolean failed = p.getBoolean("weather_err", false);
            rv.setTextViewText(R.id.w_temp, "—"); rv.setTextViewText(R.id.w_cond, c.getString(failed ? R.string.widget_offline : R.string.widget_weather_loading)); rv.setTextViewText(R.id.w_hilo, "");
        } else {
            int code = p.getInt("x_code", 122);
            rv.setTextViewText(R.id.w_temp, deg(p.getInt("x_t", 0)));
            rv.setTextViewText(R.id.w_cond, kindIcon(code) + " " + c.getString(describe(code)));
            String hl = p.getBoolean("x_hasday", false) ? "↑ " + deg(p.getInt("x_hi", 0)) + "  ↓ " + deg(p.getInt("x_lo", 0)) + "  ·  " : "";
            rv.setTextViewText(R.id.w_hilo, hl + c.getString(R.string.widget_feels, deg(p.getInt("x_feel", 0))));
        }
        rv.setTextViewText(R.id.w_upd, upd(c, p, "weather", WidgetFormat.SLOW_FRESH_MS));
        rv.setTextColor(R.id.w_temp, valueColor(c, have && stale(p, "weather", WidgetFormat.SLOW_FRESH_MS)));
        rv.setOnClickPendingIntent(R.id.w_root, openApp(c, 11, "/?place=services&svc=weather"));
        push(c, WeatherWidget.class, rv);
    }

    // ---------------------------------------------------------------- KZT rates (open.er-api.com, no key; one request, USD base)
    static void fetchRates(Context c) {
        SharedPreferences p = sp(c);
        try {
            String body = get("https://open.er-api.com/v6/latest/USD", null, null);
            if (body == null) throw new Exception("http");
            JSONObject r = new JSONObject(body).getJSONObject("rates");
            double kzt = r.getDouble("KZT"), rub = r.getDouble("RUB"), eur = r.getDouble("EUR");
            if (!(kzt > 0 && rub > 0 && eur > 0)) throw new Exception("bad");
            p.edit().putFloat("r_usd", (float) kzt).putFloat("r_eur", (float) (kzt / eur)).putFloat("r_rub", (float) (kzt / rub))
                .putLong("rates_at", System.currentTimeMillis()).putBoolean("rates_err", false).apply();
        } catch (Throwable t) { p.edit().putBoolean("rates_err", true).apply(); }
    }

    private static String num(Context c, double v, int dec) { return String.format(locale(c), "%,." + dec + "f", v).replace('\u00a0', ' '); }

    static void renderRates(Context c) {
        SharedPreferences p = sp(c);
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget_rates);
        boolean have = p.getLong("rates_at", 0) != 0;
        rv.setTextViewText(R.id.w_usd, have ? num(c, p.getFloat("r_usd", 0), 1) : "—");
        rv.setTextViewText(R.id.w_eur, have ? num(c, p.getFloat("r_eur", 0), 1) : "—");
        rv.setTextViewText(R.id.w_rub, have ? num(c, p.getFloat("r_rub", 0), 2) : "—");
        rv.setTextViewText(R.id.w_upd, upd(c, p, "rates", WidgetFormat.SLOW_FRESH_MS));
        int rc = valueColor(c, have && stale(p, "rates", WidgetFormat.SLOW_FRESH_MS));
        rv.setTextColor(R.id.w_usd, rc); rv.setTextColor(R.id.w_eur, rc); rv.setTextColor(R.id.w_rub, rc);
        rv.setOnClickPendingIntent(R.id.w_root, openApp(c, 12, "/?place=services&svc=fx"));
        push(c, RatesWidget.class, rv);
    }

    // ---------------------------------------------------------------- balance (canonical site session only)
    private static long lastAccount = 0;
    private static long sessionGeneration = 0;
    private static String attemptedSession;

    private static void syncAccount(Context c, boolean force) {
        String cookie;
        String session;
        SharedPreferences p = sp(c);
        long generation;
        synchronized (BALANCE_LOCK) {
            cookie = cookieHeader();
            session = WidgetSession.fingerprint(cookie);
            if (session == null) { ++sessionGeneration; attemptedSession = null; wipeBalance(p, "login"); return; }
            long now = android.os.SystemClock.elapsedRealtime();
            if (!force && WidgetSession.matches(attemptedSession, session) && now - lastAccount < 20_000) return;
            lastAccount = now;
            attemptedSession = session;
            generation = ++sessionGeneration;
        }
        int[] st = {0};
        Double balance = null;
        try {
            String body = get(WIDGETS_URL, cookie, st);
            if (body != null) {
                double value = new JSONObject(body).getDouble("balance");
                if (Double.isFinite(value)) balance = value;
            }
        } catch (Exception ignored) {}
        synchronized (BALANCE_LOCK) {
            if (generation != sessionGeneration || !WidgetSession.matches(session, WidgetSession.fingerprint(cookieHeader()))) return;
            if (balance != null) {
                p.edit().putString("b_state", "ok").putString("b_session", session).putString("b_val", balance.toString())
                    .putLong("balance_at", System.currentTimeMillis()).remove("balance_err").apply();
            } else if (st[0] == 401 || st[0] == 403 || st[0] == 404) {
                wipeBalance(p, st[0] == 404 ? "noapi" : "login");
            } else {
                // A failed or malformed response must not republish an old balance.
                wipeBalance(p, "");
                p.edit().putBoolean("balance_err", true).apply();
            }
        }
    }

    static void fetchBalance(Context c) { syncAccount(c, false); }

    static void renderBalance(Context c) {
        synchronized (BALANCE_LOCK) { renderBalanceLocked(c); }
    }

    private static void renderBalanceLocked(Context c) {
        SharedPreferences p = sp(c);
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget_balance);
        String s = p.getString("b_state", "");
        String session = WidgetSession.fingerprint(cookieHeader());
        if (session == null || ("ok".equals(s) && !WidgetSession.matches(p.getString("b_session", null), session))) {
            wipeBalance(p, session == null ? "login" : "");
            s = session == null ? "login" : "";
        }
        if ("login".equals(s)) {
            rv.setTextViewText(R.id.w_value, c.getString(R.string.widget_sign_in)); rv.setTextViewText(R.id.w_sub, c.getString(R.string.widget_balance_sign_in)); rv.setTextViewText(R.id.w_upd, "");
        } else if ("noapi".equals(s)) {
            rv.setTextViewText(R.id.w_value, "—"); rv.setTextViewText(R.id.w_sub, c.getString(R.string.widget_balance_failed)); rv.setTextViewText(R.id.w_upd, "");
        } else if ("ok".equals(s) && !stale(p, "balance", WidgetFormat.BALANCE_FRESH_MS) && p.getString("b_val", null) != null) {
            String value = p.getString("b_val", "");
            try { double balance = Double.parseDouble(value); value = num(c, balance, balance == Math.rint(balance) ? 0 : 2); }
            catch (NumberFormatException malformed) { value = "—"; }
            rv.setTextViewText(R.id.w_value, value);
            rv.setTextViewText(R.id.w_sub, c.getString(R.string.widget_balance_wubles));
            rv.setTextViewText(R.id.w_upd, upd(c, p, "balance", WidgetFormat.BALANCE_FRESH_MS));
        } else {
            boolean failed = p.getBoolean("balance_err", false);
            rv.setTextViewText(R.id.w_value, "—"); rv.setTextViewText(R.id.w_sub, c.getString(failed || "ok".equals(s) ? R.string.widget_balance_failed : R.string.widget_balance_loading)); rv.setTextViewText(R.id.w_upd, failed ? c.getString(R.string.widget_offline) : "");
        }
        rv.setTextColor(R.id.w_value, valueColor(c, false));
        rv.setOnClickPendingIntent(R.id.w_root, openApp(c, 13, "/?place=bank"));
        push(c, BalanceWidget.class, rv);
    }

    // ---------------------------------------------------------------- now playing
    /** Called by NativePlayer / Bridge on every player change. Cheap: re-renders only when title/artist/playing changed and a widget exists. */
    static void player(Context c, boolean active, boolean playing, String title, String artist, String src) {
        if (c == null) return;
        c = c.getApplicationContext();
        if (!active) { title = ""; artist = ""; playing = false; src = ""; }
        SharedPreferences p = sp(c);
        title = title == null ? "" : title; artist = artist == null ? "" : artist;
        if (title.equals(p.getString("p_title", "")) && artist.equals(p.getString("p_artist", "")) && playing == p.getBoolean("p_playing", false) && src.equals(p.getString("p_src", ""))) return;
        p.edit().putString("p_title", title).putString("p_artist", artist).putBoolean("p_playing", playing).putString("p_src", src).apply();
        if (any(c, PlayerWidget.class)) renderPlayer(c);
    }

    static boolean playerPlaying(Context c) { return sp(c).getBoolean("p_playing", false); }

    static void renderPlayer(Context c) {
        SharedPreferences p = sp(c);
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget_player);
        String title = p.getString("p_title", ""), artist = p.getString("p_artist", "");
        boolean has = !title.isEmpty() || !artist.isEmpty() || !p.getString("p_src", "").isEmpty();
        boolean playing = has && p.getBoolean("p_playing", false);
        rv.setTextViewText(R.id.w_title, has ? (title.isEmpty() ? c.getString(R.string.widget_music) : title) : c.getString(R.string.widget_nothing));
        rv.setTextViewText(R.id.w_artist, has ? artist : c.getString(R.string.widget_play_hint));
        rv.setImageViewResource(R.id.w_play, playing ? R.drawable.ic_w_pause : R.drawable.ic_w_play);
        rv.setContentDescription(R.id.w_play, c.getString(playing ? R.string.widget_pause : R.string.widget_play));
        rv.setContentDescription(R.id.w_prev, c.getString(R.string.widget_prev));
        rv.setContentDescription(R.id.w_next, c.getString(R.string.widget_next));
        rv.setOnClickPendingIntent(R.id.w_prev, action(c, ACT_PREV, 21));
        rv.setOnClickPendingIntent(R.id.w_play, action(c, ACT_PLAY, 22));
        rv.setOnClickPendingIntent(R.id.w_next, action(c, ACT_NEXT, 23));
        PendingIntent open = openApp(c, 24, null);
        rv.setOnClickPendingIntent(R.id.w_root, open);
        rv.setOnClickPendingIntent(R.id.w_title, open);
        rv.setOnClickPendingIntent(R.id.w_artist, open);
        rv.setOnClickPendingIntent(R.id.w_label, open);
        push(c, PlayerWidget.class, rv);
    }

    /** Buttons. Native player when it owns playback, else the WebView player (only reachable while the media service keeps the page alive). */
    static void handleAction(Context c, String act) {
        c = c.getApplicationContext();
        final boolean playing = playerPlaying(c);
        if (NativePlayer.active()) {
            NativePlayer.exec(c, ctl -> {
                if (ACT_PREV.equals(act)) ctl.seekToPrevious();
                else if (ACT_NEXT.equals(act)) ctl.seekToNextMediaItem();
                else if (ctl.isPlaying() || ctl.getPlayWhenReady()) ctl.pause();
                else { if (ctl.getPlaybackState() == androidx.media3.common.Player.STATE_ENDED) ctl.seekToDefaultPosition(0); ctl.play(); }
            });
        } else if (ACT_PLAY.equals(act) && PlayerStore.load(c).usable() && !MediaPlaybackService.active()) {
            // The widget button is an explicit user action: bring the saved queue back and play it.
            final PlayerStore.Saved sv = PlayerStore.load(c);
            final java.util.List<androidx.media3.common.MediaItem> items = NativePlayerService.items(sv);
            NativePlayer.exec(c, ctl -> NativePlayer.playQueue(ctl, items, sv.index, sv.positionMs, true, sv.repeat, sv.shuffle));
        } else if (MainActivity.hasWeb() && MediaPlaybackService.active()) {
            MainActivity.mediaCmd(ACT_PREV.equals(act) ? "prev" : ACT_NEXT.equals(act) ? "next" : playing ? "pause" : "play", 0);
        } else {
            player(c, false, false, "", "", "");   // nothing alive to control: heal a stale widget; the title area opens the app
            renderPlayer(c);
        }
    }
}
