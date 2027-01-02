package space.vvvion.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * One file being written to the public Downloads folder: a MediaStore entry with IS_PENDING=1 on Android 10+ (invisible to other apps until finished),
 * a ".part" file renamed on completion on Android 7-9. {@link #abort()} removes everything that was written. Shared by the blob and the HTTP paths.
 */
final class FileSink {
    final Context app;
    String name; final String mime;
    Uri uri; File file; File finalFile;
    OutputStream out;
    long written;

    private FileSink(Context app, String name, String mime) { this.app = app; this.name = name; this.mime = mime; }

    /** 3.0.8: photos (image/*) go to the gallery (Pictures/VVVion), videos to Movies/VVVion, everything else to Downloads. */
    static String galleryDir(String mime) {
        if (mime == null) return null;
        String m = mime.toLowerCase(java.util.Locale.ROOT);
        if (m.startsWith("image/")) return Environment.DIRECTORY_PICTURES;
        if (m.startsWith("video/")) return Environment.DIRECTORY_MOVIES;
        return null;
    }

    /** true when the file went to the gallery (Pictures/Movies) instead of Downloads. */
    boolean gallery;

    static FileSink open(Context app, String name, String mime) throws IOException {
        FileSink s = new FileSink(app.getApplicationContext(), name, mime);
        String gdir = galleryDir(mime);
        if (Build.VERSION.SDK_INT >= 29) {
            if (gdir != null) {
                try { openMedia(s, gdir); s.gallery = true; return s; } catch (Exception e) { s.abort(); s.uri = null; }   // fall back to Downloads
            }
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, name); v.put(MediaStore.Downloads.MIME_TYPE, mime);
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS); v.put(MediaStore.Downloads.IS_PENDING, 1);
            s.uri = s.app.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (s.uri == null) throw new IOException("insert failed");
            OutputStream o = s.app.getContentResolver().openOutputStream(s.uri, "wt");
            if (o == null) { s.abort(); throw new IOException("no stream"); }
            s.out = new BufferedOutputStream(o, 64 * 1024);
            Pending.add(s.app, "u:" + s.uri);
        } else {
            File d = gdir != null ? new File(Environment.getExternalStoragePublicDirectory(gdir), ALBUM) : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
            if (gdir != null && !d.isDirectory()) { d = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS); //noinspection ResultOfMethodCallIgnored
                d.mkdirs(); gdir = null; }
            s.gallery = gdir != null;
            synchronized (NAMES) {   // two files of one name at the same time must not write into one ".part"
                s.finalFile = unique(d, name);
                s.name = s.finalFile.getName();
                s.file = new File(d, s.name + ".part");
                s.out = new BufferedOutputStream(new FileOutputStream(s.file), 64 * 1024);
            }
            Pending.add(s.app, "f:" + s.file.getAbsolutePath());
        }
        return s;
    }

    static final String ALBUM = "VVVion";
    private static final Object NAMES = new Object();

    /** 3.0.8: a temporary copy in cacheDir/captures for the share sheet (served by {@link CaptureProvider}, removed after a day). */
    boolean share;
    static FileSink openShare(Context app, String name, String mime) throws IOException {
        FileSink s = new FileSink(app.getApplicationContext(), name, mime);
        s.share = true;
        synchronized (NAMES) {
            s.file = unique(CaptureProvider.dir(s.app), name);
            s.name = s.file.getName();
            s.out = new BufferedOutputStream(new FileOutputStream(s.file), 64 * 1024);
        }
        return s;
    }

    @androidx.annotation.RequiresApi(29)
    private static void openMedia(FileSink s, String dir) throws IOException {
        boolean video = Environment.DIRECTORY_MOVIES.equals(dir);
        Uri coll = video ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, s.name); v.put(MediaStore.MediaColumns.MIME_TYPE, s.mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, dir + "/" + ALBUM); v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        s.uri = s.app.getContentResolver().insert(coll, v);
        if (s.uri == null) throw new IOException("insert failed");
        Pending.add(s.app, "u:" + s.uri);
        OutputStream o = s.app.getContentResolver().openOutputStream(s.uri, "wt");
        if (o == null) throw new IOException("no stream");
        s.out = new BufferedOutputStream(o, 64 * 1024);
    }

    /** The name MediaStore really gave the file (it appends " (1)" when the name is taken). */
    private void refreshName() {
        if (uri == null) return;
        try (android.database.Cursor c = app.getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) { String n = c.getString(0); if (n != null && !n.isEmpty()) name = n; }
        } catch (Exception ignored) {}
    }

    /** Start over (the server ignored a Range request). */
    void restart() throws IOException {
        try { if (out != null) out.close(); } catch (IOException ignored) {}
        written = 0;
        if (uri != null) {
            OutputStream o = app.getContentResolver().openOutputStream(uri, "wt");
            if (o == null) throw new IOException("no stream");
            out = new BufferedOutputStream(o, 64 * 1024);
        } else out = new BufferedOutputStream(new FileOutputStream(file, false), 64 * 1024);
    }

    void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); written += len; }

    /** Makes the file visible. @return its content:// URI (Android 10+) or null. */
    Uri finish() throws IOException {
        out.flush(); out.close(); out = null;
        if (share) return CaptureProvider.uriFor(app, file);
        try {
            if (uri != null) {
                ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                app.getContentResolver().update(uri, v, null, null);
                refreshName();
                Pending.remove(app, "u:" + uri);
                return uri;
            }
            if (!file.renameTo(finalFile)) throw new IOException("rename failed");
            Pending.remove(app, "f:" + file.getAbsolutePath());
            try {
                android.media.MediaScannerConnection.scanFile(app, new String[]{finalFile.getAbsolutePath()}, new String[]{mime}, null);
                //noinspection deprecation
                if (!gallery) ((android.app.DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE)).addCompletedDownload(finalFile.getName(), "VVVion Space", true, mime, finalFile.getAbsolutePath(), written, true);
            } catch (Exception ignored) {}
            return null;
        } catch (IOException e) { abort(); throw e; }
    }

    /** Removes the unfinished file (cancel, error, network loss, Activity gone). Safe to call twice. */
    void abort() {
        try { if (out != null) out.close(); } catch (IOException ignored) {}
        out = null;
        try {
            if (uri != null) { app.getContentResolver().delete(uri, null, null); Pending.remove(app, "u:" + uri); uri = null; }
            if (file != null) { //noinspection ResultOfMethodCallIgnored
                file.delete(); Pending.remove(app, "f:" + file.getAbsolutePath()); file = null; }
        } catch (Exception ignored) {}
    }

    private static boolean free(File f) { return !f.exists() && !new File(f.getPath() + ".part").exists(); }
    static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (free(f)) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) { f = new File(dir, base + " (" + i + ")" + ext); if (free(f)) return f; }
        return new File(dir, base + "-" + System.currentTimeMillis() + ext);
    }

    /**
     * Registry of files that are being written. If the process is killed mid-download, the next launch removes the leftovers
     * (entries of an older process id); entries of the CURRENT process are live downloads and are left alone.
     */
    static final class Pending {
        private static final String PREFS = "downloads", KEY = "pending";
        private static final long PROC = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime();   // ~ boot time: stable within the process
        private static long proc() { return android.os.Process.myPid() * 1_000_003L + PROC / 1000; }
        static synchronized void add(Context c, String ref) {
            android.content.SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            java.util.Set<String> s = new java.util.HashSet<>(p.getStringSet(KEY, new java.util.HashSet<>()));
            s.add(proc() + "|" + ref); p.edit().putStringSet(KEY, s).apply();
        }
        static synchronized void remove(Context c, String ref) {
            android.content.SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            java.util.Set<String> s = new java.util.HashSet<>(p.getStringSet(KEY, new java.util.HashSet<>()));
            if (s.remove(proc() + "|" + ref)) p.edit().putStringSet(KEY, s).apply();
        }
        /** Called on app start (worker thread). */
        static synchronized int sweep(Context c) {
            android.content.SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            java.util.Set<String> s = new java.util.HashSet<>(p.getStringSet(KEY, new java.util.HashSet<>()));
            int n = 0; String me = String.valueOf(proc());
            for (java.util.Iterator<String> it = s.iterator(); it.hasNext(); ) {
                String e = it.next(); int bar = e.indexOf('|');
                if (bar < 0) { it.remove(); continue; }
                if (e.substring(0, bar).equals(me)) continue;
                String ref = e.substring(bar + 1);
                try {
                    if (ref.startsWith("u:")) c.getContentResolver().delete(Uri.parse(ref.substring(2)), null, null);
                    else if (ref.startsWith("f:")) //noinspection ResultOfMethodCallIgnored
                        new File(ref.substring(2)).delete();
                    n++;
                } catch (Exception ignored) {}
                it.remove();
            }
            p.edit().putStringSet(KEY, s).apply();
            return n;
        }
    }
}
