package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class PushDedupeTest {
    @Test public void redeliveredNotificationIsDroppedWithinTheWindow() {
        PushDedupe d = new PushDedupe();
        String k = PushDedupe.key("m1", "Анна", "Привет", "https://vvvion.space/messages/1");
        assertTrue(d.shouldShow(k, 1_000));
        assertFalse(d.shouldShow(k, 2_000));
        assertFalse(d.shouldShow(k, 1_000 + PushDedupe.WINDOW_MS - 1));
        assertTrue("after the window it is shown again", d.shouldShow(k, 1_000 + PushDedupe.WINDOW_MS + 5));
    }
    @Test public void differentContentOrIdIsNeverDropped() {
        PushDedupe d = new PushDedupe();
        assertTrue(d.shouldShow(PushDedupe.key("m1", "Анна", "Привет", "u"), 0));
        assertTrue(d.shouldShow(PushDedupe.key("m2", "Анна", "Привет", "u"), 1));
        assertTrue(d.shouldShow(PushDedupe.key("m1", "Анна", "Пока", "u"), 2));
        assertTrue(d.shouldShow(PushDedupe.key(null, "Анна", "Привет", null), 3));
    }
    @Test public void memoryIsBounded() {
        PushDedupe d = new PushDedupe();
        for (int i = 0; i < PushDedupe.MAX * 3; i++) assertTrue(d.shouldShow("k" + i, i));
        assertTrue("oldest entry was evicted", d.shouldShow("k0", PushDedupe.MAX * 3));
    }
    @Test public void clockGoingBackwardsDoesNotSuppressForever() {
        PushDedupe d = new PushDedupe();
        assertTrue(d.shouldShow("a", 100_000));
        assertTrue(d.shouldShow("a", 10));
    }
    @Test public void blockedOrFailedDeliveryDoesNotPoisonRetry() {
        PushDedupe d = new PushDedupe();
        assertFalse(d.isDuplicate("needs-permission", 1));
        assertFalse(d.isDuplicate("needs-permission", 2));
        d.remember("needs-permission", 3);
        assertTrue(d.isDuplicate("needs-permission", 4));
    }
}
