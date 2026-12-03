package space.vvvion.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import org.json.JSONObject;

/** Worker-thread only. Web endpoints sending no-store remain completely uncached. */
final class NativeCalendarCache {
    private static final int MAX_ENTRIES = 12, MAX_BYTES = 2 * 1024 * 1024;
    private static final long MIN = 60_000L;
    private final File dir;
    private final LinkedHashMap<String, Entry> memory = new LinkedHashMap<>(16, .75f, true);

    static final class Entry {
        final String json, etag, policy;
        final long expires;
        Entry(String json, String etag, String policy, long expires) {
            this.json = json; this.etag = etag; this.policy = policy; this.expires = expires;
        }
        boolean fresh(long now) { return expires > now; }
    }

    NativeCalendarCache(File dir) { this.dir = dir; }

    static long freshMillis(String policy) {
        if (policy == null) return 0;
        boolean privateResponse = false;
        long maxAge = 0;
        for (String part : policy.toLowerCase(Locale.ROOT).split(",")) {
            String value = part.trim();
            if ("no-store".equals(value) || value.startsWith("no-cache") || "public".equals(value)) return 0;
            if ("private".equals(value)) privateResponse = true;
            if (value.startsWith("max-age=")) {
                try { maxAge = Math.min(60 * MIN, Math.max(0, Integer.parseInt(value.substring(8))) * 1000L); }
                catch (NumberFormatException bad) { return 0; }
            }
        }
        return privateResponse ? maxAge : 0;
    }

    private static String key(String scope, String url) { return scope + "_" + NativeCalendarApi.hash(url); }

    Entry read(String scope, String url) {
        String key = key(scope, url);
        Entry cached = memory.get(key);
        if (cached != null) return cached;
        File file = new File(dir, key);
        if (file.length() <= 0 || file.length() > MAX_BYTES) return null;
        try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            for (int n; (n = in.read(chunk)) != -1;) {
                if (bytes.size() + n > MAX_BYTES) return null;
                bytes.write(chunk, 0, n);
            }
            JSONObject doc = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            long expires = doc.getLong("expires");
            String policy = doc.getString("policy");
            if (freshMillis(policy) <= 0 || expires < System.currentTimeMillis() - 24 * 60 * MIN) return null;
            cached = new Entry(doc.getString("json"), doc.getString("etag"), policy, expires);
            remember(key, cached);
            return cached;
        } catch (Exception malformedOrEvicted) { return null; }
    }

    void write(String scope, String url, Entry old, NativeCalendarApi.Reply reply, long now) {
        String key = key(scope, url);
        String policy = reply.unchanged && reply.policy == null && old != null ? old.policy : reply.policy;
        String etag = reply.unchanged && reply.etag == null && old != null ? old.etag : reply.etag;
        String body = reply.unchanged && old != null ? old.json : reply.json;
        long ttl = freshMillis(policy);
        if (ttl <= 0 || etag == null || etag.length() > 512 || body == null) {
            memory.remove(key);
            // Ineligible metadata must not outlive a no-store response.
            new File(dir, key).delete();
            return;
        }
        Entry entry = new Entry(body, etag, policy, now + ttl);
        remember(key, entry);
        File staged = new File(dir, key + ".new");
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            byte[] data = new JSONObject().put("json", body).put("etag", etag)
                    .put("policy", policy).put("expires", entry.expires).toString().getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_BYTES) return;
            try (FileOutputStream out = new FileOutputStream(staged)) { out.write(data); }
            staged.renameTo(new File(dir, key));
            File[] files = dir.listFiles(File::isFile);
            if (files != null && files.length > MAX_ENTRIES) {
                java.util.Arrays.sort(files, java.util.Comparator.comparingLong(File::lastModified));
                for (int i = 0; i < files.length - MAX_ENTRIES; i++) files[i].delete();
            }
        } catch (Exception cacheUnavailable) {
            // Memory cache survives temporary disk failures.
        } finally { staged.delete(); }
    }

    void keepOnly(String scope) {
        String keep = scope == null ? "" : scope + "_";
        memory.keySet().removeIf(name -> scope == null || !name.startsWith(keep));
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) if (scope == null || !f.getName().startsWith(keep)) f.delete();
    }

    private void remember(String key, Entry item) {
        memory.put(key, item);
        if (memory.size() > MAX_ENTRIES) memory.remove(memory.keySet().iterator().next());
    }
}
