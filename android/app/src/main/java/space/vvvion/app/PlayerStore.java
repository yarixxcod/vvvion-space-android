package space.vvvion.app;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Last native-player queue + position (app-private SharedPreferences). Only https URLs and tags are stored: never cookies, tokens or data: artwork.
 * Used to restore the queue PAUSED after the process/service was killed; it is played only by an explicit user action (media button, widget, in-app button).
 */
final class PlayerStore {
    private PlayerStore() {}
    static final String PREFS = "player_store";
    static final int MAX_ITEMS = 300;

    /** One queued track (all fields plain strings, https URLs only). */
    static final class Entry {
        final String id, url, title, artist, album, art;
        Entry(String id, String url, String title, String artist, String album, String art) {
            this.id = id == null ? "" : id; this.url = url == null ? "" : url; this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist; this.album = album == null ? "" : album; this.art = art == null ? "" : art;
        }
    }

    static final class Saved {
        final List<Entry> items = new ArrayList<>();
        int index; long positionMs; /** Of the song that stands there, so that its line is drawn before it is opened. */ long lengthMs; String repeat = "off"; boolean shuffle; long savedAt;
        boolean usable() { return !items.isEmpty() && index >= 0 && index < items.size(); }
    }

    /** 3.0.6: the track the saved queue would resume, or null when nothing usable is stored. */
    static Entry current(Saved s) { return s != null && s.usable() ? s.items.get(s.index) : null; }

    static boolean httpsUrl(String u) {
        if (u == null || u.length() > 4096 || !u.startsWith("https://")) return false;
        try { java.net.URI x = new java.net.URI(u); return x.getHost() != null && x.getRawUserInfo() == null; } catch (Exception e) { return false; }
    }

    static String toJson(Saved s) {
        try {
            JSONArray arr = new JSONArray();
            for (int i = 0; i < s.items.size() && i < MAX_ITEMS; i++) {
                Entry e = s.items.get(i);
                if (!httpsUrl(e.url)) continue;   // never persist anything we could not replay
                arr.put(new JSONObject().put("id", clip(e.id, 300)).put("url", e.url).put("title", clip(e.title, 200)).put("artist", clip(e.artist, 200))
                    .put("album", clip(e.album, 200)).put("art", httpsUrl(e.art) ? e.art : ""));
            }
            return new JSONObject().put("items", arr).put("index", s.index).put("pos", Math.max(0, s.positionMs)).put("length", Math.max(0, s.lengthMs)).put("repeat", s.repeat)
                .put("shuffle", s.shuffle).put("at", s.savedAt).toString();
        } catch (Exception e) { return ""; }
    }

    static Saved parse(String json) {
        Saved s = new Saved();
        try {
            if (json == null || json.isEmpty() || json.length() > 2_000_000) return s;
            JSONObject o = new JSONObject(json);
            JSONArray arr = o.optJSONArray("items");
            if (arr == null) return s;
            for (int i = 0; i < arr.length() && s.items.size() < MAX_ITEMS; i++) {
                JSONObject j = arr.optJSONObject(i);
                if (j == null || !httpsUrl(j.optString("url"))) continue;
                String art = j.optString("art", "");
                s.items.add(new Entry(j.optString("id"), j.optString("url"), j.optString("title"), j.optString("artist"), j.optString("album"), httpsUrl(art) ? art : ""));
            }
            s.index = Math.max(0, Math.min(o.optInt("index", 0), Math.max(0, s.items.size() - 1)));
            s.positionMs = Math.max(0, o.optLong("pos", 0));
            s.lengthMs = Math.max(0, o.optLong("length", 0));
            String r = o.optString("repeat", "off"); s.repeat = "one".equals(r) || "all".equals(r) ? r : "off";
            s.shuffle = o.optBoolean("shuffle");
            s.savedAt = o.optLong("at", 0);
        } catch (Exception e) { return new Saved(); }
        return s;
    }

    static void save(Context c, Saved s) {
        if (s == null || s.items.isEmpty()) { clear(c); return; }
        String j = toJson(s);
        if (!j.isEmpty()) c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("q", j).apply();
    }
    static Saved load(Context c) { return parse(c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("q", "")); }
    static void clear(Context c) { c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("q").apply(); }
    private static String clip(String s, int n) { return s == null ? "" : (s.length() > n ? s.substring(0, n) : s); }

    /** JSON for the page: {has, count, index, title, artist, positionMs, savedAt}. */
    static String summary(Saved s) {
        try {
            JSONObject o = new JSONObject().put("has", s.usable());
            if (s.usable()) { Entry e = s.items.get(s.index); o.put("count", s.items.size()).put("index", s.index).put("id", e.id).put("title", e.title).put("artist", e.artist).put("positionMs", s.positionMs).put("savedAt", s.savedAt); }
            return o.toString();
        } catch (Exception e) { return "{\"has\":false}"; }
    }
}
