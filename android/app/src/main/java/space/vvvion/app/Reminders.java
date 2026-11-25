package space.vvvion.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import java.util.Map;
import org.json.JSONObject;

/**
 * 3.0.8: local reminders scheduled by the site (calendar events) that fire even when the app is closed and FCM is not configured.
 * No new permission: inexact alarms only (no SCHEDULE_EXACT_ALARM / USE_EXACT_ALARM). A reminder is delivered from about 2 minutes before to
 * about 8 minutes after its time while the phone is awake, and through a backup alarm that also runs in Doze (may be later there).
 * The reminders live in private SharedPreferences; they are re-armed on every app start. After a reboot they come back on the next app start
 * (no RECEIVE_BOOT_COMPLETED); a reminder missed by less than 6 hours is then shown at once, older ones are dropped.
 * FCM (when configured) stays the precise path; the same id replaces the notification instead of duplicating it.
 */
final class Reminders {
    private Reminders() {}
    static final String PREFS = "reminders", ACTION = "space.vvvion.app.REMIND";
    static final int MAX = 300;
    static final long EARLY_MS = 2 * 60_000L, WINDOW_MS = 10 * 60_000L, BACKUP_DELAY_MS = 60_000L, MISSED_MAX_MS = 6 * 3600_000L, MAX_AHEAD_MS = 400L * 86400_000L;

    /** JSON = the {@link NotifySpec} fields + at (ms since the epoch). @return false on bad input / too many. */
    static boolean schedule(Context c, String json) {
        try {
            JSONObject o = new JSONObject(json);
            String id = o.optString("id", "").trim();
            long at = o.optLong("at", 0), now = System.currentTimeMillis();
            if (!ReminderPolicy.validId(id) || !ReminderPolicy.validTime(at, now, MAX_AHEAD_MS)) return false;
            if (!o.has("channel")) o.put("channel", AppNotifier.CH_CALENDAR);
            if (!o.has("onlyWhenBackground")) o.put("onlyWhenBackground", false);
            if (!o.has("ts")) o.put("ts", at);
            if (NotifySpec.fromJson(o).displayTitle().isEmpty()) return false;
            SharedPreferences p = prefs(c);
            if (!p.contains(id) && p.getAll().size() >= MAX) return false;
            p.edit().putString(id, o.toString()).apply();
            arm(c, id, at);
            Diag.count("remindSet");
            return true;
        } catch (Exception e) { return false; }
    }

    static void cancel(Context c, String id) {
        if (id == null) return;
        prefs(c).edit().remove(id).apply();
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am != null) { am.cancel(pi(c, id, false)); am.cancel(pi(c, id, true)); }
    }

    /** Ids of the reminders still waiting, as a JSON array (for the site to reconcile). */
    static String list(Context c) {
        org.json.JSONArray a = new org.json.JSONArray();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            try { JSONObject o = new JSONObject(String.valueOf(e.getValue())); a.put(new JSONObject().put("id", e.getKey()).put("at", o.optLong("at"))); } catch (Exception ignored) {}
        }
        return a.toString();
    }

    /** App start (worker thread): re-arm the future ones, show the recently missed ones. */
    static void rearm(Context c) {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            try {
                long at = new JSONObject(String.valueOf(e.getValue())).optLong("at");
                if (at > now) arm(c, e.getKey(), at);
                else if (now - at <= MISSED_MAX_MS + WINDOW_MS) fire(c, e.getKey());
                else prefs(c).edit().remove(e.getKey()).apply();
            } catch (Exception ex) { prefs(c).edit().remove(e.getKey()).apply(); }
        }
    }

    static void fire(Context c, String id) {
        SharedPreferences p = prefs(c);
        String json = p.getString(id, null);
        if (json == null) return;   // already shown by the other alarm, or cancelled
        p.edit().remove(id).apply();
        try { if (AppNotifier.show(c, NotifySpec.fromJson(new JSONObject(json)))) Diag.count("remindShown"); } catch (Exception ignored) {}
    }

    private static void arm(Context c, String id, long at) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        long now = System.currentTimeMillis();
        long start = at - now > WINDOW_MS ? at - EARLY_MS : Math.max(now + 5_000L, at);   // never early for a reminder that is only minutes away
        am.setWindow(AlarmManager.RTC_WAKEUP, start, WINDOW_MS, pi(c, id, false));
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Math.max(start, at + BACKUP_DELAY_MS), pi(c, id, true));
    }

    private static PendingIntent pi(Context c, String id, boolean backup) {
        Intent i = new Intent(c, Receiver.class).setAction(ACTION).setData(Uri.parse("vvremind://" + (backup ? "b/" : "a/") + Uri.encode(id))).putExtra("id", id);
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** Not exported: only our own PendingIntents reach it. */
    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (i == null || !ACTION.equals(i.getAction())) return;
            String id = i.getStringExtra("id");
            if (id != null) fire(c.getApplicationContext(), id);
        }
    }
}
