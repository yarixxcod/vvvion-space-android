package space.vvvion.app;

import android.content.Context;
import android.net.Uri;
import android.os.StatFs;
import android.os.SystemClock;
import android.webkit.CookieManager;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Streaming download of a vvvion.space file (Диск, Мегадиск, any https://vvvion.space/... link): bytes go straight from the socket to the Downloads
 * folder, never through JavaScript, so size is limited only by free space. Progress notification with «Отмена», automatic resume (HTTP Range) after a
 * network drop, partial file removed on cancel / failure. Session cookies are attached only while the URL host is exactly vvvion.space; redirects are
 * followed by hand and re-checked at every hop (a redirect to another host continues WITHOUT cookies and only over https).
 * Without a foreground service the app process may be killed in the background: then the unfinished file is deleted on the next start (FileSink.Pending).
 */
final class HttpDownload implements Runnable {
    static final Map<Integer, HttpDownload> ACTIVE = new ConcurrentHashMap<>();
    private static final AtomicInteger SEQ = new AtomicInteger(1);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> { Thread t = new Thread(r, "vv-download"); t.setDaemon(true); return t; });
    static final int MAX_PARALLEL = 3;

    interface Ui { void toast(String msg); }

    final Context app; final String url, ua, mimeHint; final String nameHint; final int id; final Ui ui;
    volatile boolean cancelled;
    private long lastNote = 0;

    private HttpDownload(Context app, String url, String ua, String name, String mime, Ui ui) {
        this.app = app.getApplicationContext(); this.url = url; this.ua = ua; this.nameHint = name; this.mimeHint = mime; this.ui = ui; this.id = SEQ.getAndIncrement() % 700;
    }

    /** @return false when too many downloads are already running. */
    static boolean start(Context app, String url, String ua, String name, String mime, Ui ui) {
        if (ACTIVE.size() >= MAX_PARALLEL) return false;
        HttpDownload d = new HttpDownload(app, url, ua, name, mime, ui);
        ACTIVE.put(d.id, d);
        POOL.execute(d);
        return true;
    }

    static void cancel(int id) { HttpDownload d = ACTIVE.get(id); if (d != null) d.cancelled = true; }
    static void cancelAll() { for (HttpDownload d : ACTIVE.values()) d.cancelled = true; }

    private static final class Resp { HttpURLConnection c; int code; String url; }

    private Resp connect(long offset) throws IOException {
        String cur = url;
        for (int hop = 0; hop <= DownloadPolicy.MAX_REDIRECTS; hop++) {
            if (!cur.startsWith("https://")) throw new IOException("https only");
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(15_000); c.setReadTimeout(25_000);
            if (ua != null && !ua.isEmpty()) c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept-Encoding", "identity");   // the byte counter and Range offsets must match the stored bytes
            if (DownloadPolicy.sendCookies(cur)) {
                String ck = null; try { ck = CookieManager.getInstance().getCookie(MainActivity.HOME); } catch (Throwable ignored) {}
                if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
                c.setRequestProperty("Referer", MainActivity.HOME);
            }
            if (offset > 0) c.setRequestProperty("Range", "bytes=" + offset + "-");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && code != 304) {
                String loc = c.getHeaderField("Location"); c.disconnect();
                String next = DownloadPolicy.resolveRedirect(cur, loc);
                if (next == null) throw new IOException("bad redirect");
                cur = next; continue;
            }
            Resp r = new Resp(); r.c = c; r.code = code; r.url = cur; return r;
        }
        throw new IOException("too many redirects");
    }

    @Override public void run() {
        FileSink sink = null; String name = nameHint, mime = mimeHint == null || mimeHint.isEmpty() ? "application/octet-stream" : mimeHint;
        long total = -1; String failure = null; boolean ok = false;
        try {
            ui.toast(app.getString(R.string.dl_started));
            for (int attempt = 1; attempt <= DownloadPolicy.MAX_ATTEMPTS && !cancelled; attempt++) {
                HttpURLConnection c = null;
                try {
                    long offset = sink == null ? 0 : sink.written;
                    Resp r = connect(offset); c = r.c;
                    if (r.code == 416 && offset > 0 && total > 0 && offset >= total) { ok = true; break; }   // everything was already written
                    if (r.code == 200) {
                        if (offset > 0 && sink != null) sink.restart();        // server ignored Range: start over
                        total = c.getContentLengthLong();
                    } else if (r.code == 206) {
                        long[] cr = DownloadPolicy.parseContentRange(c.getHeaderField("Content-Range"));
                        if (cr == null || cr[0] != offset) throw new IOException("range mismatch");
                        total = cr[2];
                    } else if (DownloadPolicy.retryableStatus(r.code)) {
                        throw new IOException("http " + r.code);
                    } else { failure = DownloadPolicy.statusMessage(r.code); break; }
                    if (sink == null) {
                        String cd = c.getHeaderField("Content-Disposition");
                        String ct = c.getContentType(); if (ct != null) { int i = ct.indexOf(';'); ct = (i < 0 ? ct : ct.substring(0, i)).trim().toLowerCase(java.util.Locale.ROOT); }
                        if (cd != null && Downloads.cdName(cd) != null) name = Downloads.fileName(r.url, cd, ct != null ? ct : mime);
                        if ((mime.equals("application/octet-stream")) && ct != null && !ct.isEmpty()) mime = ct;
                        if (total > 0 && freeBytes() < total + 8L * 1024 * 1024) { failure = "Недостаточно свободного места на устройстве."; break; }
                        sink = FileSink.open(app, name, mime); name = sink.name;
                    }
                    try (InputStream in = c.getInputStream()) {
                        byte[] buf = new byte[64 * 1024]; int n;
                        while (!cancelled && (n = in.read(buf)) > 0) {
                            sink.write(buf, 0, n);
                            long now = SystemClock.uptimeMillis();
                            if (now - lastNote > 500) { lastNote = now; DownloadNotes.progress(app, id, name, sink.written, total); }
                        }
                    }
                    if (cancelled) break;
                    if (total > 0 && sink.written < total) throw new IOException("short body " + sink.written + "/" + total);
                    ok = true; break;
                } catch (IOException e) {
                    if (attempt >= DownloadPolicy.MAX_ATTEMPTS) { failure = "Загрузка прервана: нет связи с сервером."; break; }
                    DownloadNotes.progress(app, id, name == null ? "Файл" : name, sink == null ? 0 : sink.written, total);
                    try { Thread.sleep(DownloadPolicy.retryDelayMs(attempt)); } catch (InterruptedException ie) { cancelled = true; }
                } finally { if (c != null) c.disconnect(); }
            }
            if (cancelled) {
                if (sink != null) sink.abort();
                DownloadNotes.clear(app, id); Diag.count("dlCancel"); ui.toast("Загрузка отменена");
            } else if (ok && sink != null) {
                Uri u = sink.finish();
                DownloadNotes.done(app, id, sink.name, sink.mime, u); Diag.count("dlOk");
                ui.toast(app.getString(R.string.dl_saved, sink.name));
            } else {
                if (sink != null) sink.abort();
                if (failure == null) failure = app.getString(R.string.dl_failed);
                DownloadNotes.failed(app, id, name == null ? "Файл" : name, failure); Diag.count("dlFail"); ui.toast(failure);
            }
        } catch (Throwable t) {
            if (sink != null) sink.abort();
            DownloadNotes.failed(app, id, name == null ? "Файл" : name, app.getString(R.string.dl_failed)); Diag.count("dlFail"); ui.toast(app.getString(R.string.dl_failed));
        } finally { ACTIVE.remove(id); }
    }

    private static long freeBytes() {
        try {
            java.io.File d = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
            return new StatFs(d.getAbsolutePath()).getAvailableBytes();
        } catch (Throwable t) { return Long.MAX_VALUE; }
    }
}
