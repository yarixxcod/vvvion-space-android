package space.vvvion.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/**
 * Cold start: the first page is requested from the site while Android is still building the WebView. The WebView then takes the ready
 * response instead of starting its own request. Only the canonical origin, only a plain 200 HTML answer, once, within a few seconds;
 * everything else is left to the WebView, so a failed or redirected request changes nothing.
 */
final class HtmlPrefetch {
    private static final long MAX_AGE_MS = 8000;
    private static final String PREFS = "html_prefetch";
    private static volatile HtmlPrefetch current;

    private final String url;
    private final long startedAt = SystemClock.elapsedRealtime();
    private final FutureTask<HttpURLConnection> task;

    private HtmlPrefetch(String url, FutureTask<HttpURLConnection> task) { this.url = url; this.task = task; }

    /** The request headers of the previous main document: the site must see the same browser. */
    static void remember(Context c, Map<String, String> headers, String userAgent) {
        try {
            JSONObject o = new JSONObject();
            if (headers != null) for (Map.Entry<String, String> e : headers.entrySet()) if (reusable(e.getKey())) o.put(e.getKey(), e.getValue());
            o.put("User-Agent", userAgent);
            SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String next = o.toString();
            if (!next.equals(sp.getString("headers", ""))) sp.edit().putString("headers", next).apply();
        } catch (Exception ignored) {}
    }

    /** Cookies, conditions and anything about one particular request are never replayed. */
    static boolean reusable(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("accept") || n.equals("upgrade-insecure-requests") || n.startsWith("sec-ch-ua");
    }

    static void start(Context context, String url) {
        if (current != null || !NativeUrlPolicy.isTrusted(url)) return;
        final Context app = context.getApplicationContext();
        FutureTask<HttpURLConnection> task = new FutureTask<>(() -> open(app, url));
        current = new HtmlPrefetch(url, task);
        Thread t = new Thread(task, "vv-first-page");
        t.setDaemon(true);
        t.start();
    }

    private static HttpURLConnection open(Context app, String url) throws Exception {
        String saved = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("headers", null);
        if (saved == null) return null;   // first launch: the WebView has not introduced itself yet
        JSONObject headers = new JSONObject(saved);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setConnectTimeout(5000);
        c.setReadTimeout(12000);
        for (Iterator<String> it = headers.keys(); it.hasNext(); ) { String k = it.next(); c.setRequestProperty(k, headers.getString(k)); }
        c.setRequestProperty("Accept-Language", languages());
        c.setRequestProperty("Sec-Fetch-Site", "none");
        c.setRequestProperty("Sec-Fetch-Mode", "navigate");
        c.setRequestProperty("Sec-Fetch-Dest", "document");
        String cookie = CookieManager.getInstance().getCookie(url);
        if (cookie != null) c.setRequestProperty("Cookie", cookie);
        String type = c.getResponseCode() == 200 ? c.getContentType() : null;
        if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("text/html")) { c.disconnect(); return null; }
        return c;
    }

    private static String languages() {
        Locale l = Locale.getDefault();
        String tag = l.toLanguageTag();
        return l.getLanguage().isEmpty() || tag.equals(l.getLanguage()) ? tag + ",en;q=0.8" : tag + "," + l.getLanguage() + ";q=0.9,en;q=0.8";
    }

    static void drop() {
        HtmlPrefetch p = current;
        current = null;
        if (p == null) return;
        p.task.cancel(false);
        new Thread(() -> { try { HttpURLConnection c = p.task.get(15, TimeUnit.SECONDS); if (c != null) c.disconnect(); } catch (Throwable ignored) {} }, "vv-first-page-drop").start();
    }

    /** Runs on a WebView thread that may wait. @return null when the WebView should do the request itself. */
    static WebResourceResponse take(WebResourceRequest r) {
        HtmlPrefetch p = current;
        if (p == null || !r.isForMainFrame()) return null;
        current = null;   // one use, whatever happens next
        if (!"GET".equals(r.getMethod()) || !p.url.equals(r.getUrl().toString()) || SystemClock.elapsedRealtime() - p.startedAt > MAX_AGE_MS) {
            current = p; drop();
            return null;
        }
        try {
            HttpURLConnection c = p.task.get(MAX_AGE_MS, TimeUnit.MILLISECONDS);
            if (c == null) return null;
            Map<String, String> headers = new HashMap<>();
            for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
                String name = e.getKey();
                if (name == null) continue;
                String n = name.toLowerCase(Locale.ROOT);
                if (n.equals("set-cookie")) { for (String v : e.getValue()) CookieManager.getInstance().setCookie(p.url, v); continue; }
                if (n.equals("content-encoding") || n.equals("content-length") || n.equals("transfer-encoding") || n.equals("connection")
                    || n.startsWith("x-android-")) continue;
                headers.put(name, android.text.TextUtils.join(", ", e.getValue()));
            }
            Diag.count("firstPageReady");
            android.util.Log.i("VVFirstPage", "taken after " + (SystemClock.elapsedRealtime() - p.startedAt) + " ms");
            return new WebResourceResponse("text/html", "utf-8", 200, "OK", headers, new Closing(c.getInputStream(), c));
        } catch (Throwable t) { return null; }
    }

    private static final class Closing extends FilterInputStream {
        private final HttpURLConnection c;
        Closing(InputStream in, HttpURLConnection c) { super(in); this.c = c; }
        @Override public void close() throws IOException { try { super.close(); } finally { c.disconnect(); } }
    }
}
