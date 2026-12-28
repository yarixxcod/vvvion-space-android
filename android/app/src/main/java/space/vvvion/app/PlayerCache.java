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

/** 4.0.6: what was listened to stays on the phone (up to 512 MB, the oldest goes first): a repeat costs no traffic and plays without a network. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class PlayerCache {
    private PlayerCache() {}
    static final long MAX_BYTES = 512L * 1024 * 1024;
    private static SimpleCache cache;

    private static synchronized SimpleCache open(Context c) {
        if (cache == null) cache = new SimpleCache(new File(c.getCacheDir(), "music"), new LeastRecentlyUsedCacheEvictor(MAX_BYTES), new StandaloneDatabaseProvider(c.getApplicationContext()));
        return cache;
    }

    /** One file is one record whatever the query says; only the mark of a changed file ("r") makes a new one. Tokens never get into the key. */
    static String key(String path, String stamp) { return path + (stamp == null || stamp.isEmpty() ? "" : "?r=" + stamp); }

    static DataSource.Factory wrap(Context c, DataSource.Factory network) {
        final DataSource.Factory cached;
        try {
            cached = new CacheDataSource.Factory().setCache(open(c)).setUpstreamDataSourceFactory(network)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .setCacheKeyFactory(spec -> { Uri u = spec.uri; return key(String.valueOf(u.getPath()), u.getQueryParameter("r")); });
        } catch (RuntimeException e) { return network; }   // a full or broken storage must not stop the music
        // A station never ends and has no place to come back to: it goes past the storage. So does anything that is not of the site.
        return () -> new Split(network.createDataSource(), cached.createDataSource());
    }

    static boolean keeps(Uri uri) { return uri != null && NativeUrlPolicy.isTrusted(uri.toString()); }

    private static final class Split implements DataSource {
        private final DataSource network, cached;
        private DataSource now;
        Split(DataSource network, DataSource cached) { this.network = network; this.cached = cached; }
        @Override public void addTransferListener(androidx.media3.datasource.TransferListener listener) { network.addTransferListener(listener); cached.addTransferListener(listener); }
        @Override public long open(androidx.media3.datasource.DataSpec spec) throws java.io.IOException { now = keeps(spec.uri) ? cached : network; return now.open(spec); }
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
