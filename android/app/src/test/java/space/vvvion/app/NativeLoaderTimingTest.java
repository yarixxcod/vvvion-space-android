package space.vvvion.app;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class NativeLoaderTimingTest {
    @Test public void firstRevealRetainsMinimumUntilNativeCoverIsShown() {
        assertEquals(500, NativeLoaderTiming.revealDelay(false, 100, 100));
        assertEquals(100, NativeLoaderTiming.revealDelay(false, 100, 500));
        assertEquals(0, NativeLoaderTiming.revealDelay(false, 100, 1200));
    }

    @Test public void slowHintComesBeforeTheError() {
        org.junit.Assert.assertTrue(NativeLoaderTiming.SLOW_MS > NativeLoaderTiming.FIRST_MIN_MS);
        org.junit.Assert.assertTrue(NativeLoaderTiming.SLOW_MS < NativeLoaderTiming.TIMEOUT_MS);
    }

    @Test public void retryUsesShorterMinimumAndNeverPostsANegativeDelay() {
        assertEquals(400, NativeLoaderTiming.revealDelay(true, 100, 100));
        assertEquals(100, NativeLoaderTiming.revealDelay(true, 100, 400));
        assertEquals(0, NativeLoaderTiming.revealDelay(true, 100, 600));
        assertEquals(400, NativeLoaderTiming.revealDelay(true, 100, 50));
    }
}
