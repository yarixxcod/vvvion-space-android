package space.vvvion.app;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

final class NativeCalendarContract {
    static final String WEB = "/?place=services&svc=calendar";
    private NativeCalendarContract() {}

    static boolean eventId(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{1,64}");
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
