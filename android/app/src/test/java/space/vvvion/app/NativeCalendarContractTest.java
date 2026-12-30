package space.vvvion.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class NativeCalendarContractTest {
    @Test public void roundTripsDatesAndRejectsInvalidDays() {
        String timestamp = "2026-12-04T05:07:10.098Z";
        assertEquals(timestamp, NativeCalendarContract.iso(NativeCalendarContract.parseTime(timestamp)));
        assertThrows(IllegalArgumentException.class, () -> NativeCalendarContract.parseTime("2026-02-30T15:00:00.000Z"));
        assertEquals("cal:event-2:" + timestamp, NativeCalendarContract.reminderId("event-2", NativeCalendarContract.parseTime(timestamp)));
    }
}
