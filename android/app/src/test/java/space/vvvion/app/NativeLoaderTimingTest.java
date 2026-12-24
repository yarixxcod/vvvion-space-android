package space.vvvion.app;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class NativeLoaderTimingTest {
    @Test public void firstRevealKeepsAShortMinimumOnTheMonotonicClock() {
        long min = NativeLoaderTiming.FIRST_MIN_MS;
        assertEquals(min, NativeLoaderTiming.revealDelay(false, 100, 100));
        assertEquals(min - 80, NativeLoaderTiming.revealDelay(false, 100, 180));
        assertEquals(0, NativeLoaderTiming.revealDelay(false, 100, 100 + min + 1));
        org.junit.Assert.assertTrue(min <= 300);
    }

    @Test public void slowHintComesBeforeTheError() {
        org.junit.Assert.assertTrue(NativeLoaderTiming.SLOW_MS > NativeLoaderTiming.FIRST_MIN_MS);
        org.junit.Assert.assertTrue(NativeLoaderTiming.SLOW_MS < NativeLoaderTiming.TIMEOUT_MS);
    }

    @Test public void retryNeverPostsANegativeDelay() {
        long min = NativeLoaderTiming.RETRY_MIN_MS;
        assertEquals(min, NativeLoaderTiming.revealDelay(true, 100, 50));
        assertEquals(0, NativeLoaderTiming.revealDelay(true, 100, 100 + min + 500));
    }
}
