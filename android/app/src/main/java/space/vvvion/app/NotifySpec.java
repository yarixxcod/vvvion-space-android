package space.vvvion.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 3.0.5: everything the app knows about one notification, parsed from the JS bridge call or from an FCM data message.
 * Pure Java (no Android classes) so that it is unit-tested on the JVM. Old payloads {id, channel, title, body, url, onlyWhenBackground}
 * keep working; every other field is optional:
 *   preview  - the text of the answer / message (expandable BigText, also copied by the "Скопировать" button)
 *   chat     - chat / dialog name (shown as the notification's sub text)
 *   model    - model name of an AI answer ("Ernie-5.5-flash"); title becomes «Ответ готов · model»
 *   ts       - event time in ms since the epoch (shown as the notification time)
 *   icon     - https image on vvvion.space (avatar / model art), shown as the sender avatar; the app logo remains a fallback for non-message alerts
 *   group    - key of the dialog; notifications of one channel are bundled, the key is only used to name the group
 *   actions  - up to 2 extra buttons [{title, url}] that open a page of the site inside the app
 *   kind     - "ai_ready" | "ai_fail" | "message" | "info" (guessed from channel/body when missing)
 */
final class NotifySpec {
    static final String GENERIC_READY = "ответ готов";
    static final int MAX_ID = 120, MAX_TITLE = 120, MAX_BODY = 600, MAX_PREVIEW = 1500, MAX_SUB = 80;

    String id = "", channel = "messages", title = "", body = "", url = "", preview = "", chat = "", model = "", icon = "", group = "", kind = "info";
    long whenMs = 0;
    boolean onlyWhenBackground = true;
    /** Quiet hours of the person: no sound, no pop-up. */
    boolean hush = false;
    /** The server gave it a mark of its own, so a repeat has been left out before. */
    boolean marked = false;
    /** 4.0.5: the server accepts an answer to this notification. */
    boolean reply = false;
    final List<String[]> actions = new ArrayList<>();   // {title, url}

    static NotifySpec fromJson(JSONObject o) {
        NotifySpec s = new NotifySpec();
        s.id = o.optString("id", ""); s.channel = o.optString("channel", "messages");
        s.title = o.optString("title", ""); s.body = o.optString("body", ""); s.url = o.optString("url", "");
        s.preview = o.optString("preview", ""); s.chat = o.optString("chat", ""); s.model = o.optString("model", "");
        s.icon = o.optString("icon", ""); s.group = o.optString("group", ""); s.kind = o.optString("kind", "");
        s.whenMs = o.optLong("ts", 0);
        s.reply = "1".equals(o.optString("reply")) || o.optBoolean("reply", false);
        s.onlyWhenBackground = o.optBoolean("onlyWhenBackground", true);
        JSONArray a = o.optJSONArray("actions");
        if (a != null) for (int i = 0; i < a.length() && s.actions.size() < 2; i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null) s.addAction(x.optString("title", ""), x.optString("url", ""));
        }
        return s.normalize();
    }

    /** Kept inside the app's own reply intent, to redraw the notification after sending. */
    String toJson() {
        try {
            JSONArray links = new JSONArray();
            for (String[] a : actions) links.put(new JSONObject().put("title", a[0]).put("url", a[1]));
            return new JSONObject().put("id", id).put("channel", channel).put("title", title).put("body", body).put("url", url)
                .put("preview", preview).put("chat", chat).put("model", model).put("icon", icon).put("group", group).put("kind", kind)
                .put("ts", whenMs).put("reply", reply).put("actions", links).toString();
        } catch (org.json.JSONException e) { return "{}"; }
    }

    /** FCM data messages are flat string maps; "actions" is a JSON array string. */
    static NotifySpec fromMap(Map<String, String> d, String title, String body) {
        JSONObject o = new JSONObject();
        try {
            for (Map.Entry<String, String> e : d.entrySet()) if (e.getValue() != null) o.put(e.getKey(), e.getValue());
            if (title != null) o.put("title", title);
            if (body != null) o.put("body", body);
            // Security alerts intentionally bypass web presence suppression. Older servers
            // lack the fg flag, so the native receiver must allow that channel in foreground.
            o.put("onlyWhenBackground", !"1".equals(d.get("fg")) && !AppNotifier.CH_SECURITY.equals(d.get("channel")));
            String ts = d.get("ts"); if (ts != null) { try { o.put("ts", Long.parseLong(ts.trim())); } catch (NumberFormatException ignored) { o.remove("ts"); } }
            String act = d.get("actions"); if (act != null) { try { o.put("actions", new JSONArray(act)); } catch (Exception ignored) { o.remove("actions"); } }
        } catch (Exception ignored) {}
        return fromJson(o);
    }

    private void addAction(String t, String u) {
        t = clean(t, 24); u = u == null ? "" : u.trim();
        if (t.isEmpty() || u.isEmpty() || u.length() > 2048) return;
        actions.add(new String[] { t, u });
    }

    NotifySpec normalize() {
        id = id == null ? "" : id.trim(); if (id.length() > MAX_ID) id = id.substring(0, MAX_ID);
        channel = normalizeChannel(channel);
        title = clean(title, MAX_TITLE); body = clean(body, MAX_BODY); chat = clean(chat, MAX_SUB); model = clean(model, 60);
        preview = cleanKeepLines(preview, MAX_PREVIEW);
        url = url == null ? "" : url.trim(); icon = icon == null ? "" : icon.trim(); group = clean(group, 80);
        if (whenMs < 0 || whenMs > 4_102_444_800_000L) whenMs = 0;
        String k = kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT);
        if (!(k.equals("ai_ready") || k.equals("ai_fail") || k.equals("message") || k.equals("info"))) k = guessKind();
        kind = k;
        return this;
    }

    private String guessKind() {
        if (AppNotifier.CH_AI.equals(channel)) {
            String b = body.toLowerCase(Locale.ROOT);
            if (b.startsWith(GENERIC_READY) || (!b.isEmpty() && genericBody()) || (b.isEmpty() && !preview.isEmpty())) return "ai_ready";
            if (title.toLowerCase(Locale.ROOT).startsWith("не удалось")) return "ai_fail";
            return "info";
        }
        return AppNotifier.CH_MESSAGES.equals(channel) ? "message" : "info";
    }

    /** What the site sent as "body" is the generic «Ответ готов» marker rather than an answer. */
    boolean genericBody() { String b = body.toLowerCase(Locale.ROOT).replaceAll("[.!\\s]+$", ""); return b.isEmpty() || b.equals(GENERIC_READY) || b.equals("reply ready") || b.equals("answer ready") || b.equals("жауап дайын"); }

    /** Title shown in the shade. AI answer: «Ответ готов · model|chat». Everything else keeps the site's title. */
    String displayTitle() {
        if (!"ai_ready".equals(kind)) return title;
        String who = !model.isEmpty() ? model : title;
        if (who.toLowerCase(Locale.ROOT).startsWith(GENERIC_READY)) return clip(who, MAX_TITLE);
        return who.isEmpty() ? "Ответ готов" : clip("Ответ готов · " + who, MAX_TITLE);
    }

    /** Collapsed text: a one-paragraph preview of the answer / message. */
    String displayText() {
        if ("ai_ready".equals(kind)) {
            String p = !preview.isEmpty() ? preview : (!genericBody() ? body : "");
            return p.isEmpty() ? "Нажмите, чтобы прочитать ответ" : oneLine(p);
        }
        if ("ai_fail".equals(kind) && body.isEmpty()) return "Попробуйте ещё раз или выберите другую модель";
        return !body.isEmpty() ? body : oneLine(preview);
    }

    /** Expanded text (BigTextStyle). */
    String displayBig() {
        if ("ai_ready".equals(kind)) {
            String p = !preview.isEmpty() ? preview : (!genericBody() ? body : "");
            return p.isEmpty() ? displayText() : p;
        }
        if (!preview.isEmpty()) return preview;
        return displayText();
    }

    /** Text that "Скопировать" puts on the clipboard: only a real answer / message text, never the placeholder. */
    String copyText() {
        if (!preview.isEmpty()) return preview;
        if ("ai_ready".equals(kind)) return genericBody() ? "" : body;
        return "";
    }

    /** Sub text under the app name: dialog name; for an AI answer with a model, the title already carries the model. */
    String subText() { return chat; }

    /** Notifications of the same channel are bundled into one expandable group. */
    String groupKey() { return "vv.group." + channel; }

    static String oneLine(String s) { return clip(s.replaceAll("\\s+", " ").trim(), 220); }
    static String clip(String s, int n) {
        if (s == null || n <= 0) return "";
        if (s.length() <= n) return s;
        int end = n - 1;
        if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--;
        return s.substring(0, end).trim() + "…";
    }
    static String clean(String s, int n) { return s == null ? "" : clip(s.replaceAll("[\\u0000-\\u001f]+", " ").trim(), n); }
    static String cleanKeepLines(String s, int n) {
        if (s == null) return "";
        s = s.replace("\r", "").replaceAll("[\\u0000-\\u0008\\u000b\\u000c\\u000e-\\u001f]", "").replaceAll("\\n{3,}", "\n\n").trim();
        return clip(s, n);
    }

    /**
     * 4.0.6: messages and AI answers have the sounds of VVVion. Android never changes the sound of an existing channel, so these two got new
     * names in the system; the rest of the app and the server go on saying "messages" and "ai".
     */
    static String wire(String channel) { return AppNotifier.CH_MESSAGES.equals(channel) ? "messages_2" : AppNotifier.CH_AI.equals(channel) ? "ai_2" : channel; }

    static String normalizeChannel(String ch) {
        if (AppNotifier.CH_AI.equals(ch) || AppNotifier.CH_SUBS.equals(ch) || AppNotifier.CH_PLAYER.equals(ch) || AppNotifier.CH_MONEY.equals(ch)
            || AppNotifier.CH_CALENDAR.equals(ch) || AppNotifier.CH_SECURITY.equals(ch) || AppNotifier.CH_SYSTEM.equals(ch)
            || AppNotifier.CH_DOWNLOADS.equals(ch)) return ch;
        return AppNotifier.CH_MESSAGES;
    }

    static String plural(int n) { int m = n % 100, d = n % 10; return (m >= 11 && m <= 14) ? "уведомлений" : d == 1 ? "уведомление" : (d >= 2 && d <= 4) ? "уведомления" : "уведомлений"; }

    /** Host check for the large icon: https on vvvion.space (or a subdomain) only. */
    static boolean iconAllowed(String url) {
        if (url == null || url.length() > 2048) return false;
        try {
            java.net.URI u = java.net.URI.create(url);
            String h = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            return "https".equalsIgnoreCase(u.getScheme()) && u.getUserInfo() == null && (h.equals("vvvion.space") || h.endsWith(".vvvion.space"));
        } catch (Exception e) { return false; }
    }
}

