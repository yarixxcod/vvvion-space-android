package space.vvvion.app;

import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * App-side disk cache for static vvvion.space files (hashed /assets/*, fonts, images, icons), used from shouldInterceptRequest.
 *  - class 1: hashed build assets (immutable): cache first, never revalidated.
 *  - class 2: other static images/fonts: stale-while-revalidate (served from disk, refreshed in the background after 6 h).
 * Never cached: HTML documents, /api, /_serverFn, auth, non-GET, Range (media streams), anything with Set-Cookie,
 * Cache-Control no-store/private, text/html answers (SPA fallbacks), files above 25 MB. Total size is capped (LRU by last use).
 * Any failure returns null, which makes the WebView do the request itself.
 */
final class AssetCache {
    static final long MAX_BYTES = 100L * 1024 * 1024, MAX_BYTES_LOW = 40L * 1024 * 1024, MAX_FILE = 25L * 1024 * 1024, REVALIDATE_MS = 6L * 3600_000;
    private static final Pattern BUILD_EXT = Pattern.compile("\\.(js|mjs|css|woff2?|ttf|otf|png|jpe?g|gif|webp|avif|svg|ico)$");
    private static final Pattern PLAIN_EXT = Pattern.compile("\\.(woff2?|ttf|otf|png|jpe?g|gif|webp|avif|svg|ico|mp3)$");
    private static final Pattern HASHED = Pattern.compile("-[A-Za-z0-9_-]{8,}\\.[a-z0-9]+$");

    private final File dir;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "vv-cache-io"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY); return t;
    });
    private final AtomicLong approx = new AtomicLong();
    private final Map<String, Long> lastWarm = new java.util.concurrent.ConcurrentHashMap<>();
    private final Set<String> revalidating = Collections.synchronizedSet(new HashSet<>());

    /** 40 MB on low-RAM devices, 100 MB otherwise. */
    private final long maxBytes;
    static long capFor(boolean lowRam) { return lowRam ? MAX_BYTES_LOW : MAX_BYTES; }

    AssetCache(Context c, boolean lowRam) {
        maxBytes = capFor(lowRam);
        dir = new File(c.getCacheDir(), "vvcache");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        io.execute(this::trim);
    }
    AssetCache(Context c) { this(c, false); }

    /** Public static folders of the site (public/ in the web repo). Only these plain files are cached stale-while-revalidate: any other path
     *  (/d/, /s/, /p/, /disk, user files, share links ...) may be personal and is never kept by the app. */
    private static final String[] STATIC_PREFIXES = {"/assets/", "/personas/", "/fonts/", "/images/", "/icons/", "/icon-", "/favicon", "/og.", "/sounds/",
        "/gifts/", "/games/", "/stickers/", "/services/"};
    /** The name changes with the content: /fonts/exo2-latin.36cd6f64d1.woff2, /gifts/cat-v2-384.webp. Never asked again. */
    private static final Pattern VERSIONED = Pattern.compile("^/fonts/[a-z0-9_-]+\\.[0-9a-f]{8,}\\.woff2$|^/(gifts|games|stickers|services|personas)/[a-z0-9_-]+-v[0-9]+(-[0-9]+)?\\.(webp|png|svg)$");

    /** Stops the I/O thread (one per Activity instance, otherwise every recreate() would leak a parked thread). */
    void close() { io.shutdown(); }

    /** Settings: total size of the cache directory in bytes. */
    long sizeBytes() {
        long t = 0; File[] all = dir.listFiles();
        if (all != null) for (File f : all) t += f.length();
        return t;
    }

    /** Settings: remove every cached file. */
    void clear() {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) //noinspection ResultOfMethodCallIgnored
            f.delete();
        approx.set(0);
    }

    /** 0 = not cacheable, 1 = hashed immutable, 2 = static stale-while-revalidate. Only the canonical origin https://vvvion.space (no subdomains). */
    static int classify(Uri u) { return u == null ? 0 : classify(u.toString()); }

    /** Pure-Java variant (unit-tested on the JVM). */
    static int classify(String url) {
        if (!NativeUrlPolicy.isTrusted(url)) return 0;   // same trust boundary as the JS bridge: exactly vvvion.space, https, no user-info, no foreign port
        java.net.URI u;
        try { u = new java.net.URI(url); } catch (Exception e) { return 0; }
        String p = u.getPath();
        if (p == null || p.isEmpty()) return 0;
        String lp = p.toLowerCase(Locale.ROOT);
        if (lp.contains("..") || lp.contains("//")) return 0;
        if (lp.startsWith("/api/") || lp.equals("/api") || lp.startsWith("/_serverfn") || lp.startsWith("/auth") || lp.startsWith("/app/")) return 0;
        if (lp.startsWith("/assets/") && BUILD_EXT.matcher(lp).find() && HASHED.matcher(p).find()) return 1;
        if (u.getRawQuery() == null && VERSIONED.matcher(lp).matches()) return 1;
        if (u.getRawQuery() == null && PLAIN_EXT.matcher(lp).find()) {
            for (String pre : STATIC_PREFIXES) if (lp.startsWith(pre)) return 2;
        }
        return 0;
    }

    /** Never cache anything private or personalised: no-store / private / no-cache(+cookie) / Vary on cookies, Set-Cookie, HTML or JSON bodies, oversized files, off-origin finals. */
    static boolean storable(String cacheControl, String vary, boolean setCookie, String mime, long len, String finalUrl) {
        if (cacheControl != null) {
            String l = cacheControl.toLowerCase(Locale.ROOT);
            if (l.contains("no-store") || l.contains("private")) return false;
        }
        if (vary != null) {
            String v = vary.toLowerCase(Locale.ROOT);
            if (v.contains("cookie") || v.contains("authorization") || v.trim().equals("*")) return false;
        }
        if (setCookie) return false;
        if (mime == null || mime.startsWith("text/html") || mime.startsWith("application/json") || mime.startsWith("application/xhtml")) return false;
        if (len > MAX_FILE) return false;
        return NativeUrlPolicy.isTrusted(finalUrl);
    }

    /** CORS: only the app's own origin is echoed (static files are public, but a foreign page must not get a permissive header from us). */
    static String corsOrigin(String origin) {
        return origin != null && (origin.equals("https://vvvion.space") || origin.equals("https://vvvion.space:443")) ? "https://vvvion.space" : null;
    }

    WebResourceResponse get(WebResourceRequest r) {
        try {
            if (!"GET".equals(r.getMethod())) return null;
            Map<String, String> rh = r.getRequestHeaders();
            if (rh != null && (rh.containsKey("Range") || rh.containsKey("range") || rh.containsKey("Authorization") || rh.containsKey("authorization"))) return null;
            Uri u = r.getUrl();
            int cls = classify(u);
            if (cls == 0) return null;
            String url = u.toString(), key = key(url);
            File bin = new File(dir, key + ".bin"), meta = new File(dir, key + ".meta");
            Properties m = readMeta(meta);
            String origin = rh == null ? null : corsOrigin(rh.get("Origin") != null ? rh.get("Origin") : rh.get("origin"));
            if (m != null && bin.isFile() && bin.length() == parse(m.getProperty("len"), -1)) {
                //noinspection ResultOfMethodCallIgnored
                bin.setLastModified(System.currentTimeMillis());
                if (cls == 2 && System.currentTimeMillis() - parse(m.getProperty("stored"), 0) > REVALIDATE_MS && revalidating.add(key))
                    io.execute(() -> { try { revalidate(url, key, m, rh); } finally { revalidating.remove(key); } });
                return response(m.getProperty("mime", "application/octet-stream"), m.getProperty("charset"), new FileInputStream(bin), cls, origin, true);
            }
            return fetch(url, key, cls, rh, origin);
        } catch (Throwable t) {
            return null;
        }
    }

    /** True when a complete copy of this URL is on disk. */
    boolean has(String url) {
        try {
            String key = key(url);
            File bin = new File(dir, key + ".bin");
            Properties m = readMeta(new File(dir, key + ".meta"));
            return m != null && bin.isFile() && bin.length() == parse(m.getProperty("len"), -1);
        } catch (Throwable t) { return false; }
    }

    /** Downloads (once) a static file into the cache in the background; used to replace the bundled copy of non-hashed files. */
    void warm(String url) {
        try {
            if (classify(url) != 2 || has(url)) return;
            final String key = key(url);
            long now = System.currentTimeMillis(); Long last = lastWarm.get(key);
            if (last != null && now - last < 10 * 60_000L) return;   // offline / failing: do not retry on every request
            lastWarm.put(key, now);
            if (!revalidating.add(key)) return;
            io.execute(() -> { try { revalidate(url, key, new Properties(), null); } finally { revalidating.remove(key); } });
        } catch (Throwable ignored) {}
    }

    /** Synchronous download for the prefetcher (own thread). @return true if a complete copy is now on disk. */
    boolean fetchNow(String url) {
        try {
            int cls = classify(url);
            if (cls == 0) return false;
            if (has(url)) return true;
            revalidate(url, key(url), new Properties(), null);
            return has(url);
        } catch (Throwable t) { return false; }
    }

    // ---------- network ----------
    private HttpURLConnection open(String url, Map<String, String> rh) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000); c.setReadTimeout(20_000);
        c.setInstanceFollowRedirects(false);   // a redirect is never followed in the app: the WebView performs (and policy-checks) it itself
        c.setUseCaches(false);
        if (rh != null) for (String k : new String[]{"User-Agent", "Accept", "Accept-Language"}) {
            String v = rh.get(k); if (v == null) v = rh.get(k.toLowerCase(Locale.ROOT));
            if (v != null) c.setRequestProperty(k, v);
        }
        return c;
    }

    private static boolean storable(HttpURLConnection c, String mime, int cls) {
        return storable(c.getHeaderField("Cache-Control"), c.getHeaderField("Vary"), c.getHeaderField("Set-Cookie") != null, mime,
            c.getContentLengthLong(), c.getURL().toString());
    }

    private WebResourceResponse fetch(String url, String key, int cls, Map<String, String> rh, String origin) throws IOException {
        HttpURLConnection c = open(url, rh);
        int code;
        try { code = c.getResponseCode(); } catch (IOException e) { c.disconnect(); return null; }
        if (code != 200) { c.disconnect(); return null; }   // 3xx / 4xx / 5xx: let the WebView do the request itself
        String ct = c.getContentType();
        String mime = mimeOf(ct), charset = charsetOf(ct);
        InputStream in; OutputStream out;
        File tmp = new File(dir, key + "." + System.nanoTime() + ".tmp");
        try {
            in = c.getInputStream();
            if (!storable(c, mime, cls)) return response(mime == null ? "application/octet-stream" : mime, charset, in, 0, origin, false);
            out = new BufferedOutputStream(new FileOutputStream(tmp));
        } catch (IOException | RuntimeException e) { c.disconnect(); throw e; }   // a full disk: the line is not left open
        Properties m = new Properties();
        m.setProperty("mime", mime); if (charset != null) m.setProperty("charset", charset);
        putIf(m, "etag", c.getHeaderField("ETag")); putIf(m, "lm", c.getHeaderField("Last-Modified"));
        return response(mime, charset, new Tee(in, out, tmp, key, m, c), cls, origin, false);
    }

    private void revalidate(String url, String key, Properties old, Map<String, String> rh) {
        HttpURLConnection c = null;
        try {
            c = open(url, rh);
            String et = old.getProperty("etag"), lm = old.getProperty("lm");
            if (et != null) c.setRequestProperty("If-None-Match", et);
            if (lm != null) c.setRequestProperty("If-Modified-Since", lm);
            int code = c.getResponseCode();
            File meta = new File(dir, key + ".meta");
            if (code == 304) { old.setProperty("stored", String.valueOf(System.currentTimeMillis())); writeMeta(meta, old); return; }
            if (code != 200) return;
            String ct = c.getContentType(), mime = mimeOf(ct);
            if (!storable(c, mime, 2)) { delete(key); return; }
            File tmp = new File(dir, key + "." + System.nanoTime() + ".tmp");
            long n = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))) {
                byte[] b = new byte[16384]; int r;
                while ((r = in.read(b)) > 0) { n += r; if (n > MAX_FILE) throw new IOException("too big"); out.write(b, 0, r); }
            } catch (IOException e) { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); return; }
            Properties m = new Properties();
            m.setProperty("mime", mime); if (charsetOf(ct) != null) m.setProperty("charset", charsetOf(ct));
            putIf(m, "etag", c.getHeaderField("ETag")); putIf(m, "lm", c.getHeaderField("Last-Modified"));
            commit(tmp, key, m, n);
        } catch (Throwable ignored) {
        } finally { if (c != null) c.disconnect(); }
    }

    /** Streams the body to the WebView while writing it to a temp file; commits only if the whole body was read. */
    private final class Tee extends FilterInputStream {
        final OutputStream out; final File tmp; final String key; final Properties meta; final HttpURLConnection conn;
        long n = 0; boolean done = false, bad = false;
        Tee(InputStream in, OutputStream out, File tmp, String key, Properties meta, HttpURLConnection conn) {
            super(in); this.out = out; this.tmp = tmp; this.key = key; this.meta = meta; this.conn = conn;
        }
        @Override public int read() throws IOException {
            int b; try { b = super.read(); } catch (IOException e) { fail(); throw e; }
            if (b < 0) finish(); else write(new byte[]{(byte) b}, 0, 1);
            return b;
        }
        @Override public int read(byte[] buf, int off, int len) throws IOException {
            int r; try { r = super.read(buf, off, len); } catch (IOException e) { fail(); throw e; }
            if (r < 0) finish(); else if (r > 0) write(buf, off, r);
            return r;
        }
        private void write(byte[] b, int off, int len) {
            if (bad || done) return;
            n += len;
            if (n > MAX_FILE) { fail(); return; }
            try { out.write(b, off, len); } catch (IOException e) { fail(); }
        }
        private void finish() {
            if (done || bad) return;
            done = true;
            try { out.close(); } catch (IOException e) { bad = true; }
            if (bad) { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); return; }
            long expected = conn.getContentLengthLong();
            if (expected >= 0 && expected != n) { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); return; }
            try { io.execute(() -> commit(tmp, key, meta, n)); }
            catch (java.util.concurrent.RejectedExecutionException closed) { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); }   // the screen was closed while the page was still reading
        }
        private void fail() {
            if (bad) return;
            bad = true;
            try { out.close(); } catch (IOException ignored) {}
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
        @Override public void close() throws IOException {
            if (!done && !bad) fail();
            try { super.close(); } finally { conn.disconnect(); }
        }
    }

    // ---------- storage ----------
    private void commit(File tmp, String key, Properties m, long len) {
        try {
            File bin = new File(dir, key + ".bin");
            m.setProperty("len", String.valueOf(len));
            m.setProperty("stored", String.valueOf(System.currentTimeMillis()));
            if (bin.exists()) //noinspection ResultOfMethodCallIgnored
                bin.delete();
            if (!tmp.renameTo(bin)) { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); return; }
            writeMeta(new File(dir, key + ".meta"), m);
            if (approx.addAndGet(len) > maxBytes) trim();
        } catch (Throwable ignored) {}
    }

    private void delete(String key) {
        //noinspection ResultOfMethodCallIgnored
        new File(dir, key + ".bin").delete();
        //noinspection ResultOfMethodCallIgnored
        new File(dir, key + ".meta").delete();
    }

    /** LRU: when above the cap, drop least recently used files down to 85 %. Also removes stale temp files. */
    private void trim() {
        try {
            File[] all = dir.listFiles();
            if (all == null) return;
            List<File> bins = new ArrayList<>(); long total = 0, now = System.currentTimeMillis();
            for (File f : all) {
                String n = f.getName();
                if (n.endsWith(".tmp")) { if (now - f.lastModified() > 10 * 60_000) //noinspection ResultOfMethodCallIgnored
                    f.delete(); }
                else if (n.endsWith(".bin")) { bins.add(f); total += f.length(); }
            }
            approx.set(total);
            if (total <= maxBytes) return;
            Collections.sort(bins, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            long target = (long) (maxBytes * 0.85);
            for (File f : bins) {
                if (total <= target) break;
                long l = f.length();
                String n = f.getName();
                delete(n.substring(0, n.length() - 4));
                total -= l;
            }
            approx.set(total);
        } catch (Throwable ignored) {}
    }

    // ---------- helpers ----------
    private static WebResourceResponse response(String mime, String charset, InputStream in, int cls, String origin, boolean hit) {
        Map<String, String> h = new HashMap<>();
        h.put("Cache-Control", cls == 0 ? "no-store" : cls == 1 ? "public, max-age=31536000, immutable" : "public, max-age=3600");
        if (origin != null) { h.put("Access-Control-Allow-Origin", origin); h.put("Vary", "Origin"); }
        h.put("X-VV-Cache", hit ? "hit" : "miss");
        return new WebResourceResponse(mime, charset, 200, "OK", h, in);
    }

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    /** Runs for every static request of a page, so it avoids String.format (names on disk are unchanged). */
    static String key(String url) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-1").digest(url.getBytes("UTF-8"));
        char[] out = new char[d.length * 2];
        for (int i = 0; i < d.length; i++) { out[i * 2] = HEX[(d[i] >> 4) & 15]; out[i * 2 + 1] = HEX[d[i] & 15]; }
        return new String(out);
    }

    private static String mimeOf(String ct) { if (ct == null) return null; int i = ct.indexOf(';'); return (i < 0 ? ct : ct.substring(0, i)).trim().toLowerCase(Locale.ROOT); }
    private static String charsetOf(String ct) {
        if (ct == null) return null;
        int i = ct.toLowerCase(Locale.ROOT).indexOf("charset=");
        if (i < 0) return null;
        String c = ct.substring(i + 8).trim(); int e = c.indexOf(';');
        return (e < 0 ? c : c.substring(0, e)).replace("\"", "").trim();
    }
    private static void putIf(Properties p, String k, String v) { if (v != null) p.setProperty(k, v); }
    private static long parse(String s, long d) { try { return Long.parseLong(s); } catch (Exception e) { return d; } }

    private static Properties readMeta(File f) {
        if (!f.isFile()) return null;
        try (InputStream in = new FileInputStream(f)) { Properties p = new Properties(); p.load(in); return p; } catch (IOException e) { return null; }
    }
    private static void writeMeta(File f, Properties p) throws IOException {
        File t = new File(f.getPath() + "." + System.nanoTime() + ".tmp");   // two threads may write one description
        try (OutputStream o = new FileOutputStream(t)) { p.store(o, null); }
        if (!t.renameTo(f)) { //noinspection ResultOfMethodCallIgnored
            t.delete(); }
    }
}
