package space.vvvion.app;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Debug;
import android.os.Process;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Safe diagnostics (3.0.3): anonymous COUNTERS and timings only, stored in app-private preferences, never sent anywhere by the app.
 * No URLs, no cookies, no tokens, no message text, no account data. The user can see them in the app settings and copy them into a bug report.
 */
final class Diag {
    private Diag() {}
    private static final String PREFS = "diag";
    private static final String[] COUNTERS = {"renderCrash", "renderKilled", "serverError", "loadError", "offlineShown", "dlOk", "dlFail", "dlCancel",
        "audioError", "pushShown", "pushDuplicate", "bundledHit", "bundleMiss", "exoRetry", "exoSkip", "exoGiveUp", "mediaIgnored"};
    private static long startedAt = 0, pageStart = 0;
    private static boolean firstFinish = true;
    private static volatile Context app;   // application context only

    static void onCreate(Context c) {
        init(c);
        if (startedAt == 0) startedAt = SystemClock.elapsedRealtime();
    }

    /** Safe from any process entry point (Activity, FCM service, receiver). */
    static void init(Context c) {
        if (app != null) return;
        app = c.getApplicationContext();
        // The counters speak of the version that runs now: troubles of an older one only confuse the support.
        SharedPreferences p = sp();
        int now;
        try { now = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Exception e) { return; }
        if (p != null && p.getInt("version", 0) != now) p.edit().clear().putInt("version", now).apply();
    }

    private static SharedPreferences sp() { return app == null ? null : app.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static synchronized void count(String key) {
        SharedPreferences p = sp(); if (p == null) return;
        p.edit().putInt(key, Math.min(1_000_000, p.getInt(key, 0) + 1)).apply();
    }

    static void pageStarted() { pageStart = SystemClock.elapsedRealtime(); }

    /** First finished page of a process = cold (or warm, if the process was kept) start; the value is process start -> page finished. */
    static void pageFinished(Context c) {
        if (!firstFinish) return;
        firstFinish = false;
        SharedPreferences p = sp(); if (p == null) return;
        long ms = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime();
        if (ms <= 0 || ms > 10 * 60_000) return;
        JSONArray arr;
        try { arr = new JSONArray(p.getString("startMs", "[]")); } catch (Exception e) { arr = new JSONArray(); }
        arr.put(ms);
        JSONArray cut = new JSONArray();
        for (int i = Math.max(0, arr.length() - 10); i < arr.length(); i++) cut.put(arr.opt(i));
        p.edit().putString("startMs", cut.toString()).apply();
    }

    static long median(long[] v) {
        if (v.length == 0) return 0;
        long[] c = v.clone(); java.util.Arrays.sort(c);
        return c.length % 2 == 1 ? c[c.length / 2] : (c[c.length / 2 - 1] + c[c.length / 2]) / 2;
    }

    static String json(Context c) {
        JSONObject o = new JSONObject();
        try {
            SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONObject cnt = new JSONObject();
            for (String k : COUNTERS) cnt.put(k, p.getInt(k, 0));
            JSONArray st; try { st = new JSONArray(p.getString("startMs", "[]")); } catch (Exception e) { st = new JSONArray(); }
            long[] v = new long[st.length()]; for (int i = 0; i < v.length; i++) v[i] = st.optLong(i);
            o.put("startMsMedian", median(v)).put("startMsLast", v.length == 0 ? 0 : v[v.length - 1]).put("starts", v.length).put("counters", cnt);
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo(); am.getMemoryInfo(mi);
            Runtime r = Runtime.getRuntime();
            o.put("javaHeapMb", (r.totalMemory() - r.freeMemory()) >> 20).put("nativeHeapMb", Debug.getNativeHeapAllocatedSize() >> 20)
                .put("memoryClassMb", am.getMemoryClass()).put("deviceRamMb", mi.totalMem >> 20).put("availRamMb", mi.availMem >> 20)
                .put("lowRam", am.isLowRamDevice()).put("sdk", Build.VERSION.SDK_INT);
        } catch (Exception ignored) {}
        return o.toString();
    }
}
