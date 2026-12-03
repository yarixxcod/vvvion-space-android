package space.vvvion.app;

import java.net.URI;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

final class NativeCalendarContract {
    static final String ORIGIN = "https://vvvion.space";
    static final String ROOT = "/api/calendar";
    static final String EVENTS = ROOT + "/events";
    static final String FREE = ROOT + "/free";
    static final String WEB = "/?place=services&svc=calendar";
    static final int[] REMINDER_MIN = { -1, 0, 5, 10, 15, 30, 60, 120, 1440, 2880, 10080 };
    private NativeCalendarContract() {}

    // Linked event details continue to be handled by the web calendar.
    static boolean handles(String route) {
        if (route == null) return false;
        try {
            URI u = new URI(route);
            if (u.isAbsolute() && !NativeUrlPolicy.isTrusted(route)) return false;
            if ((!u.isAbsolute() && u.getRawAuthority() != null) || !"/".equals(u.getRawPath())
                    || u.getRawFragment() != null || u.getRawQuery() == null) return false;
            int place = 0, service = 0;
            for (String pair : u.getRawQuery().split("&", -1)) {
                if ("place=services".equals(pair)) place++;
                else if ("svc=calendar".equals(pair)) service++;
                else return false;
            }
            return place == 1 && service == 1;
        } catch (Exception invalid) { return false; }
    }

    static boolean eventId(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{1,64}");
    }

    static boolean endpoint(String path) {
        return ROOT.equals(path) || EVENTS.equals(path) || FREE.equals(path)
                || (path != null && path.startsWith(EVENTS + "/") && eventId(path.substring(EVENTS.length() + 1)));
    }

    static SimpleDateFormat format(String pattern) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
        format.setLenient(false);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format;
    }

    static String iso(long millis) { return format("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").format(new Date(millis)); }

    static long parseTime(String value) {
        for (String pattern : new String[]{"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"}) {
            ParsePosition p = new ParsePosition(0);
            Date result = format(pattern).parse(value, p);
            if (result != null && p.getIndex() == value.length()) return result.getTime();
        }
        throw new IllegalArgumentException("Invalid calendar time");
    }

    static String reminderId(String id, long startsAt) {
        if (!eventId(id)) return "";
        String raw = "cal:" + id + ":" + iso(startsAt);
        return raw.substring(0, Math.min(80, raw.length()));
    }
}
