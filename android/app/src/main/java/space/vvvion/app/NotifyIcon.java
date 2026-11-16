package space.vvvion.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 3.0.5: the large notification icon: the app logo (round) or an avatar from vvvion.space. */
final class NotifyIcon {
    private NotifyIcon() {}
    interface Done { void done(Bitmap b); }

    private static Bitmap logo;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "vv-notify-icon"); t.setDaemon(true); return t; });

    static synchronized Bitmap logo(Context c) {
        if (logo == null) {
            try {
                Bitmap src = BitmapFactory.decodeResource(c.getResources(), R.drawable.notif_logo);
                logo = src == null ? null : round(src, 192);
            } catch (Throwable ignored) {}
        }
        return logo;
    }

    /** Background download (https on vvvion.space only, no redirects, 4 s, 600 KB). The callback gets a round bitmap or null. */
    static void loadAsync(String url, Done cb) {
        try { IO.execute(() -> { Bitmap b = null; try { b = fetch(url); } catch (Throwable ignored) {} cb.done(b); }); }
        catch (Throwable t) { cb.done(null); }
    }

    private static Bitmap fetch(String url) throws Exception {
        if (!NotifySpec.iconAllowed(url)) return null;
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setInstanceFollowRedirects(false); h.setConnectTimeout(4000); h.setReadTimeout(4000); h.setRequestProperty("Accept", "image/*");
            if (h.getResponseCode() != 200) return null;
            String ct = h.getContentType();
            if (ct == null || !ct.toLowerCase(java.util.Locale.ROOT).startsWith("image/") || ct.toLowerCase(java.util.Locale.ROOT).contains("svg")) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try (InputStream in = h.getInputStream()) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); if (bo.size() > 600_000) return null; }
            }
            byte[] d = bo.toByteArray();
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            int side = Math.max(o.outWidth, o.outHeight);
            if (side <= 0 || side > 8192) return null;
            o.inJustDecodeBounds = false; o.inSampleSize = Math.max(1, Integer.highestOneBit(side / 192));
            Bitmap src = BitmapFactory.decodeByteArray(d, 0, d.length, o);
            return src == null ? null : round(src, 192);
        } finally { h.disconnect(); }
    }

    /** Centre square of src scaled to size x size, with a circular mask. */
    static Bitmap round(Bitmap src, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        cv.drawCircle(size / 2f, size / 2f, size / 2f, p);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        int side = Math.min(src.getWidth(), src.getHeight());
        Rect from = new Rect((src.getWidth() - side) / 2, (src.getHeight() - side) / 2, (src.getWidth() + side) / 2, (src.getHeight() + side) / 2);
        cv.drawBitmap(src, from, new RectF(0, 0, size, size), p);
        return out;
    }
}
