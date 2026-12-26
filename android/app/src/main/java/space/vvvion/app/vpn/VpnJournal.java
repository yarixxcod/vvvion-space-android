package space.vvvion.app.vpn;

import android.content.Context;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * When the connection began, broke and came back, and why. Kept only on this phone: times, the name of the server from the
 * subscription and the kind of network. No addresses and no visited sites.
 */
final class VpnJournal {
    enum Kind { ON, LOST, BACK, OFF, FAIL }
    enum Cause { NONE, USER, NETWORK_GONE, NETWORK_CHANGED, NO_INTERNET, SERVER, OTHER_VPN, SYSTEM, PERMISSION, ENGINE }
    /** {@code ms}: how long it was broken (BACK) or how long the session lasted (OFF, FAIL). */
    record Event(long at, Kind kind, Cause cause, String server, String net, long ms) { }
    record Summary(int drops, long upMs, long longestMs, long downMs, Cause mainCause, Map<Cause, Integer> causes) { }

    private static final int MAX = 400;
    private static final Object LOCK = new Object();
    private VpnJournal() { }

    private static AtomicFile file(Context context) { return new AtomicFile(new File(context.getNoBackupFilesDir(), "connect-journal")); }

    static List<Event> read(Context context) {
        synchronized (LOCK) {
            AtomicFile file = file(context);
            if (!file.getBaseFile().exists()) return new ArrayList<>();
            try { return parse(new String(file.readFully(), StandardCharsets.UTF_8)); }
            catch (IOException unreadable) { return new ArrayList<>(); }
        }
    }

    static void add(Context context, Event event) {
        synchronized (LOCK) {
            List<Event> events = read(context);
            events.add(event);
            if (events.size() > MAX) events = events.subList(events.size() - MAX, events.size());
            write(context, events);
        }
    }

    static void clear(Context context) { synchronized (LOCK) { file(context).delete(); } }

    private static void write(Context context, List<Event> events) {
        AtomicFile file = file(context);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(format(events).getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException full) {
            if (output != null) file.failWrite(output);
        }
    }

    static String format(List<Event> events) {
        JSONArray rows = new JSONArray();
        try {
            for (Event event : events) rows.put(new JSONObject().put("t", event.at()).put("k", event.kind().name()).put("c", event.cause().name())
                    .put("s", event.server()).put("n", event.net()).put("d", event.ms()));
        } catch (JSONException impossible) { throw new AssertionError(impossible); }
        return rows.toString();
    }

    static List<Event> parse(String text) {
        List<Event> events = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(text);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                try {
                    events.add(new Event(row.getLong("t"), Kind.valueOf(row.getString("k")), Cause.valueOf(row.getString("c")),
                            row.optString("s"), row.optString("n"), row.optLong("d")));
                } catch (IllegalArgumentException fromAnotherVersion) { /* one row is not worth the whole journal */ }
            }
        } catch (JSONException damaged) { /* what was read stays */ }
        return events;
    }

    /** What happened since {@code from}. A session that still goes on counts up to {@code now}. */
    static Summary summary(List<Event> events, long from, long now, boolean live) {
        long up = 0, down = 0, longest = 0, began = -1, stretch = -1;
        int drops = 0;
        Map<Cause, Integer> causes = new EnumMap<>(Cause.class);
        for (Event event : events) {
            switch (event.kind()) {
                case ON -> { began = event.at(); stretch = event.at(); }
                case LOST -> {
                    if (stretch >= 0) { up += span(stretch, event.at(), from); longest = Math.max(longest, span(stretch, event.at(), from)); }
                    stretch = -1;
                    if (event.at() >= from) { drops++; causes.merge(event.cause(), 1, Integer::sum); }
                }
                case BACK -> { stretch = event.at(); if (event.at() >= from) down += event.ms(); }
                case OFF, FAIL -> {
                    if (stretch >= 0) { up += span(stretch, event.at(), from); longest = Math.max(longest, span(stretch, event.at(), from)); }
                    stretch = began = -1;
                }
            }
        }
        if (live && stretch >= 0) { up += span(stretch, now, from); longest = Math.max(longest, span(stretch, now, from)); }
        Cause main = causes.isEmpty() ? Cause.NONE : Collections.max(causes.entrySet(), Map.Entry.comparingByValue()).getKey();
        return new Summary(drops, up, longest, down, main, causes);
    }
    private static long span(long start, long end, long from) { return Math.max(0, end - Math.max(start, from)); }
}
