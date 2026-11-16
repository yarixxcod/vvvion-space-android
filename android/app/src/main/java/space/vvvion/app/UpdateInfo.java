package space.vvvion.app;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Parsed and validated https://vvvion.space/app/version.json. Pure Java (JVM-testable). */
final class UpdateInfo {
    static final String DEFAULT_PAGE = "https://vvvion.space/app/";
    static final int MAX_ITEMS = 30, MAX_ITEM_LEN = 300;

    enum Status { INVALID, CURRENT, AVAILABLE }

    Status status = Status.INVALID;
    long code; String name = ""; String page = DEFAULT_PAGE; boolean mandatory; boolean pageFallback;
    final List<String> changes = new ArrayList<>();

    /** @param currentCode installed versionCode. A version that is not newer is CURRENT; malformed / non-positive codes are INVALID. */
    static UpdateInfo parse(String body, long currentCode) {
        UpdateInfo u = new UpdateInfo();
        try {
            if (body == null || body.length() > 256 * 1024) return u;
            JSONObject j = new JSONObject(body.trim());
            long code = j.getLong("versionCode");
            if (code <= 0 || code > 100_000_000L) return u;
            u.code = code;
            u.name = clean(j.optString("versionName", String.valueOf(code)), 40);
            if (u.name.isEmpty()) u.name = String.valueOf(code);
            JSONArray arr = j.optJSONArray("changes");
            if (arr != null) for (int i = 0; i < arr.length() && u.changes.size() < MAX_ITEMS; i++) { String t = clean(arr.optString(i, ""), MAX_ITEM_LEN); if (!t.isEmpty()) u.changes.add(t); }
            if (u.changes.isEmpty()) for (String ln : j.optString("changelog", "").split("\\r?\\n")) {
                String t = clean(ln.replaceFirst("^\\s*[-•*·]+\\s*", ""), MAX_ITEM_LEN);
                if (!t.isEmpty() && u.changes.size() < MAX_ITEMS) u.changes.add(t);
            }
            long minCode = j.optLong("minVersionCode", 0);
            u.mandatory = j.optBoolean("force", false) || minCode > currentCode;
            // Where to send the user: an explicit page, else apkUrl, else the app page. Only https://vvvion.space is accepted; anything else falls back to the app page.
            String page = j.optString("pageUrl", ""), apk = j.optString("apkUrl", "");
            String pick = NativeUrlPolicy.isTrustedDownloadUrl(page) ? page : NativeUrlPolicy.isTrustedDownloadUrl(apk) ? apk : null;
            u.pageFallback = pick == null && (!page.isEmpty() || !apk.isEmpty());
            u.page = pick == null ? DEFAULT_PAGE : pick;
            u.status = code > currentCode ? Status.AVAILABLE : Status.CURRENT;
            return u;
        } catch (Exception e) { return new UpdateInfo(); }
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        s = s.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
