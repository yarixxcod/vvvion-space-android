package space.vvvion.app;

/**
 * 3.0.8 (from the desktop app): a cold start from the launcher reopens the section the user was in, if that was less than 12 hours ago.
 * Pure Java, unit-tested. Never restores tokens, API URLs, sign-in pages or one-shot actions (?new=1).
 */
final class LastSection {
    private LastSection() {}
    static final long MAX_AGE_MS = 12L * 3600_000L;
    static final String ORIGIN = "https://vvvion.space/";

    static boolean allowed(String url) {
        if (url == null || url.length() > 400 || !url.startsWith(ORIGIN)) return false;
        String rest = url.substring(ORIGIN.length());
        int h = rest.indexOf('#'); if (h >= 0) rest = rest.substring(0, h);
        String path = rest, query = "";
        int q = rest.indexOf('?'); if (q >= 0) { path = rest.substring(0, q); query = rest.substring(q + 1); }
        String p = "/" + path.toLowerCase(java.util.Locale.ROOT);
        if (p.startsWith("/api/") || p.startsWith("/login") || p.startsWith("/auth") || p.startsWith("/sign") || p.startsWith("/logout")
            || p.startsWith("/reset") || p.startsWith("/verify") || p.startsWith("/oauth") || p.startsWith("/d/") || p.startsWith("/pay")) return false;
        for (String kv : query.split("&")) {
            String k = kv.contains("=") ? kv.substring(0, kv.indexOf('=')) : kv;
            k = k.toLowerCase(java.util.Locale.ROOT);
            if (k.equals("t") || k.equals("token") || k.equals("code") || k.equals("state") || k.equals("new") || k.equals("key") || k.contains("secret") || k.contains("session")) return false;
        }
        return true;
    }

    static boolean fresh(long savedAt, long now) { return savedAt > 0 && now >= savedAt && now - savedAt <= MAX_AGE_MS; }
}
