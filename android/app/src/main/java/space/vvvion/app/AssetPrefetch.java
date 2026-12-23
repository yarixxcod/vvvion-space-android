package space.vvvion.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.PowerManager;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Keeps the app ready for a site redeploy: when the site publishes https://vvvion.space/app/assets.json (a list of its current content-hashed
 * files) the files the APK does not contain are downloaded into the disk cache in the background (unmetered network, no battery saver, at most
 * every 4 h). A 404 is silent: an older site simply does not publish the list. Nothing is invented: the app only reads a static public list.
 */
final class AssetPrefetch {
    private AssetPrefetch() {}
    static final String URL = "https://vvvion.space/app/assets.json";
    static final int MAX_FILES = 400, MAX_JSON = 256 * 1024;
    static final long INTERVAL_MS = 4L * 3600_000, NOT_FOUND_MS = 24L * 3600_000;
    private static volatile boolean running;

    /** Pure: the valid, de-duplicated hashed asset paths of a manifest. Accepts {"version":1,"assets":["/assets/x-HASH.js", {"path":"/assets/y-HASH.css"}]}. */
    static List<String> parse(String json) {
        Set<String> out = new LinkedHashSet<>();
        try {
            JSONObject o = new JSONObject(json);
            if (o.optInt("version") != 1) return new ArrayList<>();
            JSONArray a = o.optJSONArray("assets");
            for (int i = 0; a != null && i < a.length() && out.size() < MAX_FILES; i++) {
                Object v = a.get(i);
                String p = v instanceof JSONObject ? ((JSONObject) v).optString("path") : (v instanceof String ? (String) v : null);
                if (BundleIndex.isHashedPath(p)) out.add(p);
            }
        } catch (Exception ignored) { /* garbage in, nothing out */ }
        return new ArrayList<>(out);
    }

    static void maybeRun(Context c, AssetCache cache) {
        final Context app = c.getApplicationContext();
        if (cache == null || running) return;
        final SharedPreferences sp = app.getSharedPreferences("prefetch", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis(), next = sp.getLong("next", 0);
        if (now < next && now >= sp.getLong("last", 0)) return;
        if (!unmeteredAndIdle(app)) return;
        running = true;
        Thread t = new Thread(() -> {
            try { run(app, cache, sp); } catch (Throwable ignored) { } finally { running = false; }
        }, "vv-prefetch");
        t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY); t.start();
    }

    private static boolean unmeteredAndIdle(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return false;
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm == null || !pm.isPowerSaveMode();
        } catch (Throwable t) { return false; }
    }

    private static void run(Context app, AssetCache cache, SharedPreferences sp) throws Exception {
        long now = System.currentTimeMillis();
        HttpURLConnection c = (HttpURLConnection) new URL(URL).openConnection();
        c.setInstanceFollowRedirects(false); c.setUseCaches(false); c.setConnectTimeout(8000); c.setReadTimeout(8000);
        String body;
        try {
            int code = c.getResponseCode();
            if (code != 200) { sp.edit().putLong("last", now).putLong("next", now + (code == 404 ? NOT_FOUND_MS : INTERVAL_MS / 2)).apply(); return; }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[8192]; int r;
                while ((r = in.read(b)) > 0) { bo.write(b, 0, r); if (bo.size() > MAX_JSON) return; }
            }
            body = bo.toString("UTF-8");
        } finally { c.disconnect(); }
        BundleIndex ix = BundledAssets.index(app);
        int got = 0;
        for (String p : parse(body)) {
            if (ix.isBundledPath(p)) continue;
            if (!unmeteredAndIdle(app)) break;                 // the user left Wi-Fi / switched on battery saver mid-way
            if (cache.fetchNow("https://vvvion.space" + p)) got++;
        }
        sp.edit().putLong("last", now).putLong("next", now + INTERVAL_MS).putInt("lastCount", got).apply();
    }
}
