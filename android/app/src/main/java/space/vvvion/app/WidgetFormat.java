package space.vvvion.app;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/** Freshness rules and age labels for the home-screen widgets. Pure Java. The balance is NEVER presented as current when it is old or the last refresh failed. */
final class WidgetFormat {
    private WidgetFormat() {}
    /** A balance older than this is shown as "last known" in a muted colour. */
    static final long BALANCE_FRESH_MS = 90 * 60_000L;
    /** Weather and rates change slowly: older than this they are labelled as outdated. */
    static final long SLOW_FRESH_MS = 4 * 3600_000L;

    enum Fresh { FRESH, STALE }

    static Fresh freshness(long now, long at, boolean refreshFailed, long maxAgeMs) {
        if (at <= 0) return Fresh.STALE;
        long age = now - at;
        if (age < 0) return Fresh.STALE;                // clock changed: do not trust it
        if (age > maxAgeMs) return Fresh.STALE;
        return refreshFailed && age > 15 * 60_000L ? Fresh.STALE : Fresh.FRESH;
    }

    /** "только что", "5 мин назад", "сегодня 14:05", "вчера 14:05", "12.11 14:05". */
    static String age(long now, long at, TimeZone tz) {
        if (at <= 0) return "ещё не обновлялось";
        long d = now - at;
        if (d < 0) return "время устройства изменилось";
        if (d < 60_000) return "только что";
        if (d < 3600_000) return (d / 60_000) + " мин назад";
        Calendar a = Calendar.getInstance(tz, Locale.ROOT), n = Calendar.getInstance(tz, Locale.ROOT);
        a.setTimeInMillis(at); n.setTimeInMillis(now);
        String hm = String.format(Locale.ROOT, "%02d:%02d", a.get(Calendar.HOUR_OF_DAY), a.get(Calendar.MINUTE));
        int dayDiff = (n.get(Calendar.YEAR) * 366 + n.get(Calendar.DAY_OF_YEAR)) - (a.get(Calendar.YEAR) * 366 + a.get(Calendar.DAY_OF_YEAR));
        if (dayDiff == 0) return "сегодня " + hm;
        if (dayDiff == 1) return "вчера " + hm;
        return String.format(Locale.ROOT, "%02d.%02d %s", a.get(Calendar.DAY_OF_MONTH), a.get(Calendar.MONTH) + 1, hm);
    }

    /** Footer line of a widget. */
    static String footer(long now, long at, boolean failed, Fresh fresh, TimeZone tz) {
        if (at <= 0) return failed ? "нет сети" : "загружаем…";
        String s = (fresh == Fresh.STALE ? "устарело · " : "обновлено ") + age(now, at, tz);
        return failed ? s + " · нет сети" : s;
    }
}
