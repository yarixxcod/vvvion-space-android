package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class StabilityTest {
    @Test public void autoRetryBacksOffAndIsCapped() {
        assertEquals(1500, Stability.autoRetryDelay(0));
        assertEquals(3000, Stability.autoRetryDelay(1));
        assertEquals(24_000, Stability.autoRetryDelay(4));
        assertEquals(30_000, Stability.autoRetryDelay(5));
        assertEquals(30_000, Stability.autoRetryDelay(500));
        assertEquals(1500, Stability.autoRetryDelay(-3));
    }
    @Test public void rendererCrashLoopGuard() {
        assertEquals(1, Stability.recoveryAttempts(1000, 0, 0));          // first crash ever
        assertEquals(2, Stability.recoveryAttempts(30_000, 10_000, 1));   // again within 60 s
        assertEquals(3, Stability.recoveryAttempts(40_000, 30_000, 2));
        assertEquals(1, Stability.recoveryAttempts(200_000, 30_000, 2));  // long ago: counter restarts
        assertEquals(1, Stability.recoveryAttempts(5_000, 900_000, 2));   // clock went backwards (reboot): counter restarts
    }
    @Test public void onlyGatewayErrorsReplaceThePage() {
        assertTrue(Stability.isGatewayFailure(502)); assertTrue(Stability.isGatewayFailure(503)); assertTrue(Stability.isGatewayFailure(504));
        for (int c : new int[]{200, 301, 401, 403, 404, 429, 500}) assertFalse(String.valueOf(c), Stability.isGatewayFailure(c));
    }
    @Test public void fontScaleIsClampedBetweenOneAndOnePointThree() {
        assertEquals(100, Stability.textZoomFor(0.85f));
        assertEquals(100, Stability.textZoomFor(1.0f));
        assertEquals(115, Stability.textZoomFor(1.15f));
        assertEquals(130, Stability.textZoomFor(2.0f));
    }
}
