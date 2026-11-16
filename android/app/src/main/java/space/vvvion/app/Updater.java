package space.vvvion.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Checks https://vvvion.space/app/version.json and, when a newer version exists, offers to open the download page in the app.
 * The app does NOT download or install APKs itself (that trips Google Play Protect / Device & Network Abuse): the user installs manually.
 *  - automatic check on resume at most every 6 h (silent on any error);
 *  - manual check ({@link #checkNow}) from the app settings: ignores the interval and «не напоминать», and always answers (new version / up to date / no network);
 *  - one dialog at a time; the version file and the download URL are validated (UpdateInfo): https + vvvion.space only.
 */
class Updater {
    static final String VERSION_URL = "https://vvvion.space/app/version.json";
    static final long INTERVAL = 6L * 60 * 60 * 1000;
    static final int MAX_BYTES = 256 * 1024;
    final Activity a;
    final Handler ui = new Handler(Looper.getMainLooper());
    volatile boolean busy = false;
    private boolean dialogOpen = false;

    Updater(Activity a) { this.a = a; }

    long currentCode() {
        try {
            PackageInfo p = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    String currentName() {
        try { String n = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; return n == null ? "" : n; } catch (Exception e) { return ""; }
    }

    /** "3.0.3 (19)" */
    String currentLabel() { long c = currentCode(); return currentName() + (c == Long.MAX_VALUE ? "" : " (" + c + ")"); }

    /** Called from onResume. */
    void onResume() { maybeCheck(); }

    void maybeCheck() {
        SharedPreferences sp = a.getSharedPreferences("upd", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (busy || dialogOpen || now - sp.getLong("last", 0) < INTERVAL) return;
        run(false);
    }

    /** Manual check from the settings: always shows a result. */
    void checkNow() {
        if (busy) return;
        run(true);
    }

    private void run(boolean manual) {
        busy = true;
        final long now = System.currentTimeMillis();
        new Thread(() -> {
            String body = null; boolean netFail = false;
            try { body = fetch(VERSION_URL + "?t=" + now); }
            catch (HttpStatus e) { netFail = false; }
            catch (IOException e) { netFail = true; }
            catch (Exception e) { netFail = false; }
            final String fb = body; final boolean nf = netFail;
            ui.post(() -> {
                busy = false;
                if (a.isFinishing() || a.isDestroyed()) return;
                SharedPreferences sp = a.getSharedPreferences("upd", Context.MODE_PRIVATE);
                if (fb == null) { if (manual) showResult(nf ? "Нет соединения" : "Не удалось проверить", nf ? "Проверьте интернет и повторите проверку обновлений." : "Сервер не ответил. Попробуйте позже.", true); return; }
                sp.edit().putLong("last", now).apply();
                UpdateInfo u = UpdateInfo.parse(fb, currentCode());
                if (u.status == UpdateInfo.Status.INVALID) { if (manual) showResult("Не удалось проверить", "Файл версии на сервере повреждён. Попробуйте позже.", true); return; }
                sp.edit().putLong("seen", u.code).putString("seenName", u.name).apply();
                if (u.status == UpdateInfo.Status.CURRENT) { if (manual) showResult("Обновлений нет", "Установлена последняя версия " + currentLabel() + ".", false); return; }
                if (!manual && !u.mandatory && sp.getLong("skip", 0) == u.code) return;   // «Не напоминать об этой версии»
                showDialog(u, manual);
            });
        }, "vv-updater").start();
    }

    /** A well-formed answer with an error status (the server is reachable, unlike a network failure). */
    static final class HttpStatus extends IOException { HttpStatus(int code) { super("http " + code); } }

    /** GET with a size cap; follows redirects by hand and only to https://vvvion.space. */
    static String fetch(String url) throws IOException {
        String cur = url;
        for (int hop = 0; hop < 3; hop++) {
            if (!NativeUrlPolicy.isTrusted(cur)) throw new IOException("untrusted url");
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            try {
                c.setConnectTimeout(8000); c.setReadTimeout(8000); c.setUseCaches(false); c.setInstanceFollowRedirects(false);
                c.setRequestProperty("Cache-Control", "no-cache");
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) { String next = DownloadPolicy.resolveRedirect(cur, c.getHeaderField("Location")); if (next == null) throw new IOException("bad redirect"); cur = next; continue; }
                if (code != 200) throw new HttpStatus(code);
                try (InputStream in = c.getInputStream()) { return read(in, MAX_BYTES); }
            } finally { c.disconnect(); }
        }
        throw new IOException("too many redirects");
    }

    void showDialog(UpdateInfo u, boolean manual) {
        if (a.isFinishing() || a.isDestroyed()) return;
        if (VvDialog.showing() || dialogOpen) {
            if (!manual) a.getSharedPreferences("upd", Context.MODE_PRIVATE).edit().putLong("last", 0).apply();   // another dialog is up: ask again on the next resume
            return;
        }
        dialogOpen = true;
        final String page = u.page; final long code = u.code;
        VvDialog d = new VvDialog(a)
                .title("Доступно обновление")
                .chip(u.name)
                .sub("Сейчас установлена " + currentLabel())
                .lines(u.changes)
                .cancelable(!u.mandatory)
                .primary("Обновить", () -> open(page))
                .onDismiss(() -> dialogOpen = false);
        if (u.changes.isEmpty()) d.message(u.mandatory
                ? "Эта версия обязательна. Откройте страницу загрузки, чтобы обновить VVVion Space."
                : "Откройте страницу загрузки, чтобы обновить VVVion Space.");
        if (!u.mandatory) {
            d.secondary("Позже", null);
            d.tertiary("Не напоминать об этой версии", () -> a.getSharedPreferences("upd", Context.MODE_PRIVATE).edit().putLong("skip", code).apply());
        }
        d.show();
    }

    void showResult(String title, String msg, boolean retry) {
        if (VvDialog.showing() || dialogOpen) return;
        dialogOpen = true;
        VvDialog d = new VvDialog(a).title(title).chip(currentName()).message(msg).onDismiss(() -> dialogOpen = false);
        if (retry) { d.primary("Повторить", this::checkNow); d.secondary("Закрыть", null); } else d.primary("Хорошо", null);
        d.show();
    }

    void open(String page) {
        // Show the download page in the app's own WebView; its download link hands the APK to the downloader, so the user installs it manually.
        if (!NativeUrlPolicy.isTrustedDownloadUrl(page)) page = UpdateInfo.DEFAULT_PAGE;
        try { MainActivity m = (MainActivity) a; if (m.web != null) { m.web.loadUrl(page); return; } } catch (Exception ignored) {}
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(page));
            i.addCategory(Intent.CATEGORY_BROWSABLE);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception ignored) {}
    }

    static String read(InputStream in) throws IOException { return read(in, Integer.MAX_VALUE); }

    static String read(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > max) throw new IOException("too large"); }
        return b.toString("UTF-8");
    }
}
