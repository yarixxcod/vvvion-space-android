package space.vvvion.app;

import android.content.Context;
import android.net.Uri;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import java.io.File;
import java.util.ArrayList;

/** 4.0.6: what was listened to stays on the phone: a repeat costs no traffic and plays without a network. 4.28.0: it takes a part of the free place instead of 512 MB, and Android does not sweep it away. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class PlayerCache {
    private PlayerCache() {}
    static final long MIN_BYTES = 512L * 1024 * 1024, MAX_BYTES = 4L * 1024 * 1024 * 1024;
    /** A quarter of what is free together with what the music has taken already. */
    static long room(long free, long taken) { return Math.max(MIN_BYTES, Math.min(MAX_BYTES, (Math.max(0, free) + Math.max(0, taken)) / 4)); }
    private static SimpleCache cache;

    private static synchronized SimpleCache open(Context c) {
        if (cache == null) {
            File home = new File(c.getNoBackupFilesDir(), "music"), old = new File(c.getCacheDir(), "music");
            //noinspection ResultOfMethodCallIgnored
            if (!home.exists() && old.isDirectory()) old.renameTo(home);
            cache = new SimpleCache(home, new LeastRecentlyUsedCacheEvictor(room(home.getParentFile() == null ? 0 : home.getParentFile().getUsableSpace(), size(home))), new StandaloneDatabaseProvider(c.getApplicationContext()));
        }
        return cache;
    }
    private static long size(File f) { if (f.isFile()) return f.length(); long all = 0; File[] in = f.listFiles(); if (in != null) for (File one : in) all += size(one); return all; }

    private static String keyOf(Uri u) { return key(String.valueOf(u.getPath()), u.getQueryParameter("r")); }
    /** The whole song lies on the phone. Not for the main thread: the first question opens the storage. */
    static boolean whole(Context c, String url) {
        try {
            Uri u = Uri.parse(url);
            if (!stores(u)) return false;
            SimpleCache all = open(c);
            long length = androidx.media3.datasource.cache.ContentMetadata.getContentLength(all.getContentMetadata(keyOf(u)));
            return length > 0 && all.isCached(keyOf(u), 0, length);
        } catch (RuntimeException e) { return false; }
    }
    /** Puts a whole song on the phone beforehand. Not for the main thread. */
    static boolean fetch(Context c, DataSource.Factory network, String url) {
        try {
            Uri u = Uri.parse(url);
            if (!stores(u)) return false;
            CacheDataSource source = new CacheDataSource.Factory().setCache(open(c)).setUpstreamDataSourceFactory(network).setCacheKeyFactory(spec -> keyOf(spec.uri)).createDataSource();
            new androidx.media3.datasource.cache.CacheWriter(source, new androidx.media3.datasource.DataSpec(u), null, null).cache();
            return true;
        } catch (java.io.IOException | RuntimeException e) { return false; }
    }

    /** One file is one record whatever the query says; only the mark of a changed file ("r") makes a new one. Tokens never get into the key. */
    static String key(String path, String stamp) { return path + (stamp == null || stamp.isEmpty() ? "" : "?r=" + stamp); }

    static DataSource.Factory wrap(Context c, DataSource.Factory network) {
        final DataSource.Factory cached;
        try {
            cached = new CacheDataSource.Factory().setCache(open(c)).setUpstreamDataSourceFactory(network)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .setCacheKeyFactory(spec -> keyOf(spec.uri));
        } catch (RuntimeException e) { return network; }   // a full or broken storage must not stop the music
        // A station never ends and has no place to come back to: it goes past the storage. So does anything that is not of the site.
        return () -> new Split(network.createDataSource(), cached.createDataSource());
    }

    /** Songs of a subscription are only played: they belong to another service and never stay on the phone. */
    static boolean passing(String path) { return path != null && path.startsWith("/api/yandex/"); }
    static boolean stores(Uri uri) { return keeps(uri) && !passing(uri.getPath()); }
    static boolean keeps(Uri uri) { return uri != null && NativeUrlPolicy.isTrusted(uri.toString()); }

    private static final class Split implements DataSource {
        private final DataSource network, cached;
        private DataSource now;
        Split(DataSource network, DataSource cached) { this.network = network; this.cached = cached; }
        @Override public void addTransferListener(androidx.media3.datasource.TransferListener listener) { network.addTransferListener(listener); cached.addTransferListener(listener); }
        @Override public long open(androidx.media3.datasource.DataSpec spec) throws java.io.IOException { now = stores(spec.uri) ? cached : network; return now.open(spec); }
        @Override public int read(byte[] buffer, int offset, int length) throws java.io.IOException { return now.read(buffer, offset, length); }
        @Override public Uri getUri() { return now == null ? null : now.getUri(); }
        @Override public java.util.Map<String, java.util.List<String>> getResponseHeaders() { return now == null ? java.util.Collections.emptyMap() : now.getResponseHeaders(); }
        @Override public void close() throws java.io.IOException { DataSource was = now; now = null; if (was != null) was.close(); }
    }

    /** Another person signs in: nothing of the previous one may be left. */
    static void clear(Context c) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try { SimpleCache all = open(app); for (String k : new ArrayList<>(all.getKeys())) all.removeResource(k); } catch (RuntimeException ignored) {}
        }, "music-cache-clear").start();
    }
}
