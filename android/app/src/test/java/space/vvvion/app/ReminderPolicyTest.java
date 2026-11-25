package space.vvvion.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class ReminderPolicyTest {
    @Test public void ids() {
        assertTrue(ReminderPolicy.validId("cal:AbCd1234:1795600000000"));
        assertTrue(ReminderPolicy.validId("ev_1-2.3"));
        assertFalse(ReminderPolicy.validId(""));
        assertFalse(ReminderPolicy.validId(null));
        assertFalse(ReminderPolicy.validId("a b"));
        assertFalse(ReminderPolicy.validId("../x"));
        assertFalse(ReminderPolicy.validId(new String(new char[121]).replace('\0', 'a')));
    }
    @Test public void times() {
        long now = 1_800_000_000_000L, day = 86_400_000L;
        assertTrue(ReminderPolicy.validTime(now + 60_000, now, 400 * day));
        assertTrue(ReminderPolicy.validTime(now - 3600_000, now, 400 * day));
        assertFalse(ReminderPolicy.validTime(now - 7 * 3600_000L, now, 400 * day));
        assertFalse(ReminderPolicy.validTime(now + 401 * day, now, 400 * day));
        assertFalse(ReminderPolicy.validTime(0, now, 400 * day));
    }
}
