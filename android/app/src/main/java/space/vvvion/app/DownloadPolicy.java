package space.vvvion.app;

import java.net.URI;

/** Pure, JVM-testable rules for native downloads: redirects, credentials, resume ranges, progress. */
final class DownloadPolicy {
    private DownloadPolicy() {}
    static final int MAX_REDIRECTS = 5, MAX_ATTEMPTS = 5;

    /** Resolves a Location header against the current URL. Only absolute-or-relative https targets without user-info are accepted; anything else -> null. */
    static String resolveRedirect(String current, String location) {
        if (current == null || location == null || location.length() > 4096 || location.trim().isEmpty()) return null;
        try {
            URI next = new URI(current).resolve(new URI(location.trim()));
            if (!"https".equalsIgnoreCase(next.getScheme()) || next.getHost() == null || next.getRawUserInfo() != null) return null;
            if (next.getPort() != -1 && next.getPort() != 443) return null;
            return next.toString();
        } catch (Exception e) { return null; }
    }

    /** Session cookies are attached only to the canonical origin; a redirect to any other host is followed WITHOUT them. */
    static boolean sendCookies(String url) { return NativeUrlPolicy.mayCarryCredentials(url); }

    /** Content-Range: bytes 100-999/1000  ->  {start, end, total}; total -1 when "*"; null when malformed. */
    static long[] parseContentRange(String h) {
        if (h == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)\\s*$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(h);
        if (!m.matches()) return null;
        try { return new long[]{Long.parseLong(m.group(1)), Long.parseLong(m.group(2)), "*".equals(m.group(3)) ? -1 : Long.parseLong(m.group(3))}; }
        catch (NumberFormatException e) { return null; }
    }

    /** 0..100, or -1 when the total size is unknown. */
    static int percent(long done, long total) {
        if (total <= 0) return -1;
        return (int) Math.max(0, Math.min(100, done * 100 / total));
    }

    /** 1.5 s, 3 s, 6 s, 12 s, capped at 20 s. */
    static long retryDelayMs(int attempt) { return Math.min(20_000L, 1500L << Math.max(0, Math.min(attempt - 1, 4))); }

    /** Transient server/network statuses worth another attempt; 4xx (except 408/429) are final. */
    static boolean retryableStatus(int code) { return code == 408 || code == 429 || (code >= 500 && code <= 599); }

    /** Human message for a final HTTP status. */
    static String statusMessage(int code) {
        if (code == 401 || code == 403) return "Нет доступа к файлу. Войдите в аккаунт и повторите.";
        if (code == 404 || code == 410) return "Файл не найден или удалён.";
        if (code == 413) return "Файл слишком большой.";
        return "Сервер ответил ошибкой " + code + ".";
    }
}
