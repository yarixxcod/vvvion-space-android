package space.vvvion.app;

import java.util.TimeZone;
import org.junit.Test;
import static org.junit.Assert.*;

public class WidgetFormatTest {
    private static final TimeZone TZ = TimeZone.getTimeZone("Asia/Almaty");   // UTC+5, fixed
    private static final long NOON = noon();
    private static long noon() {
        java.util.Calendar c = java.util.Calendar.getInstance(TZ, java.util.Locale.ROOT);
        c.clear(); c.set(2026, java.util.Calendar.NOVEMBER, 16, 12, 0, 0);
        return c.getTimeInMillis();
    }

    @Test public void balanceIsFreshOnlyWhenRecentAndRefreshHealthy() {
        assertEquals(WidgetFormat.Fresh.FRESH, WidgetFormat.freshness(NOON, NOON - 60_000, false, WidgetFormat.BALANCE_FRESH_MS));
        assertEquals(WidgetFormat.Fresh.STALE, WidgetFormat.freshness(NOON, NOON - 2 * 3600_000L, false, WidgetFormat.BALANCE_FRESH_MS));
        assertEquals(WidgetFormat.Fresh.STALE, WidgetFormat.freshness(NOON, 0, false, WidgetFormat.BALANCE_FRESH_MS));
        assertEquals(WidgetFormat.Fresh.STALE, WidgetFormat.freshness(NOON, NOON + 5_000, false, WidgetFormat.BALANCE_FRESH_MS));      // clock moved back
        assertEquals(WidgetFormat.Fresh.FRESH, WidgetFormat.freshness(NOON, NOON - 5 * 60_000, true, WidgetFormat.BALANCE_FRESH_MS));    // one failed retry right after a good value
        assertEquals(WidgetFormat.Fresh.STALE, WidgetFormat.freshness(NOON, NOON - 30 * 60_000, true, WidgetFormat.BALANCE_FRESH_MS));   // failing for a while
    }
    @Test public void ageLabels() {
        assertEquals("только что", WidgetFormat.age(NOON, NOON - 10_000, TZ));
        assertEquals("5 мин назад", WidgetFormat.age(NOON, NOON - 5 * 60_000, TZ));
        assertEquals("сегодня 09:00", WidgetFormat.age(NOON, NOON - 3 * 3600_000L, TZ));
        assertEquals("вчера 12:00", WidgetFormat.age(NOON, NOON - 24 * 3600_000L, TZ));
        assertEquals("13.11 12:00", WidgetFormat.age(NOON, NOON - 3 * 24 * 3600_000L, TZ));
        assertEquals("ещё не обновлялось", WidgetFormat.age(NOON, 0, TZ));
    }
    @Test public void footerNeverCallsOldDataCurrent() {
        String stale = WidgetFormat.footer(NOON, NOON - 5 * 3600_000L, true, WidgetFormat.Fresh.STALE, TZ);
        assertTrue(stale, stale.startsWith("устарело"));
        assertTrue(stale.endsWith("нет сети"));
        assertTrue(WidgetFormat.footer(NOON, NOON - 60_000, false, WidgetFormat.Fresh.FRESH, TZ).startsWith("обновлено"));
        assertEquals("нет сети", WidgetFormat.footer(NOON, 0, true, WidgetFormat.Fresh.STALE, TZ));
    }
}
