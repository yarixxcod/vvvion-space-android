package space.vvvion.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.webkit.WebResourceResponse;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Serves the site files that ship inside the APK (see {@link BundleIndex}). Used by both the page (WebViewClient) and the site's service worker (ServiceWorkerClient). */
final class BundledAssets {
    private static volatile BundleIndex index;
    private static final Object LOCK = new Object();

    private BundledAssets() {}

    static BundleIndex index(Context c) {
        BundleIndex ix = index;
        if (ix != null) return ix;
        synchronized (LOCK) {
            if (index == null) index = load(c.getApplicationContext().getAssets());
            return index;
        }
    }

    private static BundleIndex load(AssetManager am) {
        try (InputStream in = am.open("www/manifest.json")) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[16384]; int r;
            while ((r = in.read(b)) > 0) bo.write(b, 0, r);
            return BundleIndex.parse(bo.toString("UTF-8"));
        } catch (Exception e) {
            return new BundleIndex();
        }
    }

    /** @param rangeHeader the request's Range header or null. @return null when the file cannot be served from the APK (the caller falls back to the network). */
    static WebResourceResponse serve(Context c, BundleIndex.Entry e, String rangeHeader) {
        try {
            AssetManager am = c.getApplicationContext().getAssets();
            long[] rg = ByteRange.parse(rangeHeader, e.size);
            Map<String, String> h = new HashMap<>();
            h.put("Cache-Control", BundleIndex.cacheControl(e));
            h.put("Accept-Ranges", "bytes");
            String cors = BundleIndex.corsFor(e);
            if (cors != null) { h.put("Access-Control-Allow-Origin", cors); h.put("Vary", "Origin"); }
            String enc = e.isText() ? "utf-8" : null;
            if (rg == ByteRange.UNSATISFIABLE) {
                h.put("Content-Range", "bytes */" + e.size);
                return new WebResourceResponse(e.mime, enc, 416, "Range Not Satisfiable", h, new java.io.ByteArrayInputStream(new byte[0]));
            }
            InputStream in = am.open(e.file, AssetManager.ACCESS_STREAMING);
            if (rg == null) {
                h.put("Content-Length", String.valueOf(e.size));
                return new WebResourceResponse(e.mime, enc, 200, "OK", h, in);
            }
            skipFully(in, rg[0]);
            long n = rg[1] - rg[0] + 1;
            h.put("Content-Range", "bytes " + rg[0] + "-" + rg[1] + "/" + e.size);
            h.put("Content-Length", String.valueOf(n));
            return new WebResourceResponse(e.mime, enc, 206, "Partial Content", h, new Bounded(in, n));
        } catch (Throwable t) {
            return null;
        }
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        while (n > 0) {
            long s = in.skip(n);
            if (s <= 0) { if (in.read() < 0) throw new IOException("eof"); s = 1; }
            n -= s;
        }
    }

    /** Hands out at most {@code left} bytes. */
    static final class Bounded extends FilterInputStream {
        private long left;
        Bounded(InputStream in, long left) { super(in); this.left = left; }
        @Override public int read() throws IOException {
            if (left <= 0) return -1;
            int b = super.read(); if (b >= 0) left--; return b;
        }
        @Override public int read(byte[] buf, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int r = super.read(buf, off, (int) Math.min(len, left)); if (r > 0) left -= r; return r;
        }
        @Override public long skip(long n) throws IOException { long s = super.skip(Math.min(n, left)); left -= s; return s; }
        @Override public int available() throws IOException { return (int) Math.min(super.available(), left); }
    }
}
