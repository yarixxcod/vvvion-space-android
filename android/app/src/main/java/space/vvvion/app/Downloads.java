package space.vvvion.app;

import android.Manifest;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.widget.Toast;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * File downloads (3.0.3).
 *  - https://vvvion.space/... (Disk, MegaDisk, any site file) -> {@link HttpDownload}: streamed natively to Downloads with a progress notification,
 *    cancel, automatic resume and cleanup of partial files; cookies only for the canonical host.
 *  - other https links -> system DownloadManager (no cookies of ours are attached).
 *  - blob:/data:   -> the injected script reads the blob and streams it to us in chunks ({@link FileSink}, MediaStore on Android 10+, plain file on 7-9). Max 200 MB.
 */
final class Downloads {
    static final long MAX_BLOB = 200L * 1024 * 1024;
    static final int REQ_STORAGE = 4;
    private final MainActivity a;
    private Runnable afterPermission;
    private final Map<String, Sink> sinks = new HashMap<>();
    static volatile Downloads current;

    Downloads(MainActivity a) {
        this.a = a; current = this;
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> { try { FileSink.Pending.sweep(app); } catch (Throwable ignored) {} }, "vv-dl-sweep").start();   // leftovers of a process that died mid-download
    }

    // ---------- WebView DownloadListener ----------
    void onDownloadStart(String url, String ua, String cd, String mime, long len) {
        if (url == null) return;
        String low = url.toLowerCase(Locale.ROOT);
        if (low.startsWith("blob:")) { a.runBlobSave(url, fileName(url, cd, mime), mime); return; }
        if (low.startsWith("data:")) { saveDataUrl(url, cd, mime); return; }
        if (!low.startsWith("https://")) { toast(a.getString(R.string.dl_failed)); return; }
        if (MainActivity.isTrusted(url)) {
            final String name = fileName(url, cd, mime);
            ensureStorage(() -> {
                if (!HttpDownload.start(a, url, ua, name, mime, this::toast)) toast(a.getString(R.string.dl_busy));
            });
        } else ensureStorage(() -> enqueue(url, ua, cd, mime));
    }

    private void enqueue(String url, String ua, String cd, String mime) {
        try {
            String name = fileName(url, cd, mime);
            String mt = mime;
            if (mt == null || mt.isEmpty() || "application/octet-stream".equals(mt)) {
                String g = mimeByName(name); if (g != null) mt = g;
            }
            DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(url));   // third-party host: never any cookie of ours
            if (mt != null && !mt.isEmpty()) rq.setMimeType(mt);
            if (ua != null && !ua.isEmpty()) rq.addRequestHeader("User-Agent", ua);
            rq.setTitle(name).setDescription("VVVion Space");
            rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            rq.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            DownloadManager dm = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
            dm.enqueue(rq);
            toast(a.getString(R.string.dl_started));
        } catch (Exception e) {
            toast(a.getString(R.string.dl_failed));
        }
    }

    // ---------- storage permission (Android 9 and older only) ----------
    private void ensureStorage(Runnable go) {
        if (Build.VERSION.SDK_INT >= 29 || a.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) { go.run(); return; }
        afterPermission = go;
        a.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
    }

    void onPermissionResult(boolean granted) {
        Runnable r = afterPermission; afterPermission = null;
        if (granted && r != null) r.run(); else if (!granted) toast(a.getString(R.string.dl_need_storage));
    }

    // ---------- blob / data via chunks from the page ----------
    private static final class Sink {
        FileSink fs; int nid; long expected; volatile boolean cancelled; long lastNote; boolean share;
    }

    /** Cancel in the notification of a blob save. */
    static void cancelBlob(int nid) {
        Downloads d = current;
        if (d == null) return;
        synchronized (d) { for (Sink s : d.sinks.values()) if (s.nid == nid) s.cancelled = true; }
    }

    /** @return an id for dlChunk/dlEnd, or "" if refused. */
    synchronized String begin(String name, String mime, long size) { return begin(name, mime, size, false); }

    static final long MAX_SHARE = 50L * 1024 * 1024;

    /** @param share true: write a temporary copy and open the system share sheet instead of saving (3.0.8). */
    synchronized String begin(String name, String mime, long size, boolean share) {
        if (sinks.size() >= 4) { toast(a.getString(R.string.dl_busy)); return ""; }
        if (size < 0 || size > (share ? MAX_SHARE : MAX_BLOB)) { toast(a.getString(share ? R.string.dl_share_too_big : R.string.dl_too_big)); return ""; }
        if (!share && Build.VERSION.SDK_INT < 29 && a.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            a.ui.post(() -> a.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE));
            toast(a.getString(R.string.dl_need_storage)); return "";
        }
        String mt = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
        String nm = sanitize(name == null || name.isEmpty() ? "download" : name);
        if (nm.indexOf('.') < 0) { String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mt); if (ext != null) nm = nm + "." + ext; }
        Sink s = new Sink(); s.expected = size; s.nid = DownloadIds.next(); s.share = share;
        try { s.fs = share ? FileSink.openShare(a, nm, mt) : FileSink.open(a, nm, mt); } catch (Exception e) { toast(a.getString(R.string.dl_failed)); return ""; }
        String id = java.util.UUID.randomUUID().toString();
        sinks.put(id, s);
        return id;
    }

    synchronized boolean chunk(String id, String b64) {
        Sink s = sinks.get(id);
        if (s == null) return false;
        try {
            if (s.cancelled) throw new CancellationException();
            if (b64 == null || b64.length() > 512 * 1024) throw new IOException("chunk too big");
            byte[] b = Base64.decode(b64, Base64.DEFAULT);
            if (s.fs.written + b.length > s.expected) throw new IOException("more than was said");   // the size was checked at the beginning
            s.fs.write(b, 0, b.length);
            long now = android.os.SystemClock.uptimeMillis();
            if (!s.share && now - s.lastNote > 500) { s.lastNote = now; DownloadNotes.progress(a, s.nid, s.fs.name, s.fs.written, s.expected); }
            return true;
        } catch (CancellationException e) {
            sinks.remove(id); s.fs.abort(); DownloadNotes.clear(a, s.nid); Diag.count("dlCancel");
            toast(a.getString(R.string.dl_cancelled));
            return false;
        } catch (Exception e) {
            sinks.remove(id); s.fs.abort(); DownloadNotes.clear(a, s.nid); Diag.count("dlFail");
            toast(a.getString(R.string.dl_failed));
            return false;
        }
    }

    private static final class CancellationException extends Exception {}

    synchronized void end(String id) {
        Sink s = sinks.remove(id);
        if (s == null) return;
        if (s.cancelled) {
            s.fs.abort(); DownloadNotes.clear(a, s.nid); Diag.count("dlCancel");
            toast(a.getString(R.string.dl_cancelled));
            return;
        }
        try {
            if (s.fs.written != s.expected) throw new IOException("incomplete download");
            Uri open = s.fs.finish();
            String name = s.fs.name, mime = s.fs.mime;
            if (s.share) { DownloadNotes.clear(a, s.nid); final Uri u = open; a.ui.post(() -> a.shareFile(u, mime)); return; }
            DownloadNotes.done(a, s.nid, name, mime, open); Diag.count("dlOk");
            toast(savedText(a, s.fs));
        } catch (Exception e) {
            s.fs.abort(); DownloadNotes.clear(a, s.nid); Diag.count("dlFail"); toast(a.getString(R.string.dl_failed));
        }
    }

    synchronized void fail(String id) {
        Sink s = sinks.remove(id);
        if (s != null) { s.fs.abort(); DownloadNotes.clear(a, s.nid); }
        Diag.count("dlFail");
        toast(a.getString(R.string.dl_failed));
    }

    /** Activity gone: unfinished blob saves can no longer be completed (their data comes from the page) -> remove the partial files. Native HTTP downloads keep running. */
    synchronized void close() {
        for (Sink sink : sinks.values()) { sink.fs.abort(); DownloadNotes.clear(a, sink.nid); }
        sinks.clear();
        if (current == this) current = null;
    }

    private void saveDataUrl(String url, String cd, String mime) {
        try {
            int comma = url.indexOf(',');
            if (comma < 0) throw new IOException();
            String head = url.substring(5, comma), body = url.substring(comma + 1);
            boolean b64 = head.toLowerCase(Locale.ROOT).contains(";base64");
            String mt = head.split(";")[0];
            if (mt.isEmpty()) mt = mime != null && !mime.isEmpty() ? mime : "text/plain";
            if (b64 ? body.length() / 4L * 3 > MAX_BLOB : body.length() / 3L > MAX_BLOB) { toast(a.getString(R.string.dl_too_big)); return; }   // before it takes the memory once more
            byte[] data = b64 ? Base64.decode(body, Base64.DEFAULT) : pctBytes(body);
            if (data.length > MAX_BLOB) { toast(a.getString(R.string.dl_too_big)); return; }
            String id = begin(fileName(null, cd, mt), mt, data.length);
            if (id.isEmpty()) return;
            synchronized (this) {   // feed through the same sink path
                Sink s = sinks.get(id);
                if (s == null) return;
                try { s.fs.write(data, 0, data.length); } catch (IOException e) { fail(id); return; }
            }
            end(id);
        } catch (OutOfMemoryError e) { toast(a.getString(R.string.dl_too_big)); }
        catch (Exception e) { toast(a.getString(R.string.dl_failed)); }
    }

    /** Gallery success text for photos and videos, Downloads success text otherwise. */
    static String savedText(Context c, FileSink fs) {
        return c.getString(fs.gallery ? R.string.dl_saved_gallery : R.string.dl_saved, fs.name);
    }

    // ---------- file names ----------
    static String fileName(String url, String cd, String mime) {
        String n = cdName(cd);
        if (n == null || n.trim().isEmpty()) {
            String g = null;
            try { g = URLUtil.guessFileName(url == null ? "" : url, null, mime); } catch (Exception ignored) {}
            if (url != null && url.startsWith("blob:")) g = null;
            n = g;
            if (n == null || n.isEmpty()) n = "download";
        }
        n = sanitize(n);
        if (n.indexOf('.') < 0 || n.endsWith(".bin") && mime != null && !"application/octet-stream".equals(mime)) {
            String ext = mime == null ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            if (ext != null && !n.toLowerCase(Locale.ROOT).endsWith("." + ext)) n = (n.endsWith(".bin") ? n.substring(0, n.length() - 4) : n) + "." + ext;
        }
        return n;
    }

    private static final Pattern STAR = Pattern.compile("filename\\*\\s*=\\s*([^;]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAIN = Pattern.compile("filename\\s*=\\s*(\"((?:\\\\.|[^\"\\\\])*)\"|[^;]+)", Pattern.CASE_INSENSITIVE);

    /** Content-Disposition filename: RFC 5987 filename*=UTF-8''%D0%.. first, then filename="..." (fixing UTF-8 read as Latin-1). */
    static String cdName(String cd) {
        if (cd == null) return null;
        Matcher m = STAR.matcher(cd);
        if (m.find()) {
            String v = m.group(1).trim();
            int i = v.indexOf('\''), j = i < 0 ? -1 : v.indexOf('\'', i + 1);
            if (i >= 0 && j > i) {
                try {
                    Charset cs = Charset.forName(i == 0 ? "UTF-8" : v.substring(0, i).trim());
                    String r = new String(pctBytes(v.substring(j + 1)), cs);
                    if (!r.trim().isEmpty()) return r;
                } catch (Exception ignored) {}
            }
        }
        m = PLAIN.matcher(cd);
        if (m.find()) {
            String v = m.group(2) != null ? m.group(2).replaceAll("\\\\(.)", "$1") : m.group(1).trim();
            if (v.contains("%") && v.matches(".*%[0-9A-Fa-f]{2}.*")) {
                try { String d = new String(pctBytes(v), StandardCharsets.UTF_8); if (!d.contains("\uFFFD")) v = d; } catch (Exception ignored) {}
            }
            boolean latin = false, wide = false;
            for (char c : v.toCharArray()) { if (c >= 0x80 && c <= 0xFF) latin = true; else if (c > 0xFF) wide = true; }
            if (latin && !wide) {
                try {
                    CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
                    v = dec.decode(ByteBuffer.wrap(v.getBytes(StandardCharsets.ISO_8859_1))).toString();
                } catch (Exception ignored) {}
            }
            return v;
        }
        return null;
    }

    static byte[] pctBytes(String s) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                try { o.write(Integer.parseInt(s.substring(i + 1, i + 3), 16)); i += 2; continue; } catch (NumberFormatException ignored) {}
            }
            byte[] b = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
            if (Character.isHighSurrogate(c) && i + 1 < s.length()) { b = s.substring(i, i + 2).getBytes(StandardCharsets.UTF_8); i++; }
            o.write(b, 0, b.length);
        }
        return o.toByteArray();
    }

    static String sanitize(String n) {
        n = n.replace('\\', '/');
        int sl = n.lastIndexOf('/'); if (sl >= 0) n = n.substring(sl + 1);
        n = n.replaceAll("[\\p{Cntrl}:*?\"<>|]", "_").trim();
        while (n.startsWith(".")) n = n.substring(1);
        if (n.length() > 150) {
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 && n.length() - dot <= 12 ? n.substring(dot) : "";
            n = n.substring(0, 150 - ext.length()) + ext;
        }
        return n.isEmpty() ? "download" : n;
    }

    private static String mimeByName(String name) {
        int d = name.lastIndexOf('.');
        return d < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(d + 1).toLowerCase(Locale.ROOT));
    }

    private void toast(String msg) { a.ui.post(() -> Toast.makeText(a.getApplicationContext(), msg, Toast.LENGTH_SHORT).show()); }
}
