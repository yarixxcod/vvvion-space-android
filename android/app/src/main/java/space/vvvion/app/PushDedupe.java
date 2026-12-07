package space.vvvion.app;

import java.util.LinkedHashMap;
import java.util.Map;

/** Drops a notification that is identical (id + title + body + target) to one shown in the last minute: FCM may redeliver, and the page may also notify. Pure Java. */
final class PushDedupe {
    static final long WINDOW_MS = 60_000;
    static final int MAX = 64;
    private final Map<String, Long> seen = new LinkedHashMap<String, Long>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) { return size() > MAX; }
    };

    static String key(String id, String title, String body, String url) {
        return (id == null ? "" : id) + '\u0001' + (title == null ? "" : title) + '\u0001' + (body == null ? "" : body) + '\u0001' + (url == null ? "" : url);
    }

    synchronized boolean isDuplicate(String key, long nowMs) {
        Long t = seen.get(key);
        return t != null && nowMs >= t && nowMs - t < WINDOW_MS;
    }

    synchronized void remember(String key, long nowMs) { seen.put(key, nowMs); }

    /** Convenience for paths that have already completed delivery. */
    synchronized boolean shouldShow(String key, long nowMs) {
        if (isDuplicate(key, nowMs)) return false;
        remember(key, nowMs);
        return true;
    }

    static final PushDedupe INSTANCE = new PushDedupe();
}
