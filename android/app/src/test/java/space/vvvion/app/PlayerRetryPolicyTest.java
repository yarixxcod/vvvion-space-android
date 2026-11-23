package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlayerRetryPolicyTest {

    @Test public void retriesTimeoutsConnectionResetAnd5xx() {
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_TIMEOUT, 0));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, 0));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, 0));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_UNSPECIFIED, 0));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, 0));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 500));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 502));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 503));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 429));
        assertTrue(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 408));
    }

    @Test public void doesNotRetryAuthMissingOrClientErrors() {
        assertFalse(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 401));
        assertFalse(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 403));
        assertFalse(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 404));
        assertFalse(PlayerRetryPolicy.isRetryable(PlayerRetryPolicy.ERROR_CODE_IO_BAD_HTTP_STATUS, 400));
        assertFalse(PlayerRetryPolicy.isRetryable(2005, 0));   // IO_FILE_NOT_FOUND
        assertFalse(PlayerRetryPolicy.isRetryable(2007, 0));   // IO_CLEARTEXT_NOT_PERMITTED
        assertFalse(PlayerRetryPolicy.isRetryable(3001, 0));   // PARSING_CONTAINER_MALFORMED
        assertFalse(PlayerRetryPolicy.isRetryable(1000, 0));   // UNSPECIFIED (not an IO error)
    }

    @Test public void backoffIsOneTwoFourEightSecondsAndCapped() {
        assertEquals(1000L, PlayerRetryPolicy.delayMs(1));
        assertEquals(2000L, PlayerRetryPolicy.delayMs(2));
        assertEquals(4000L, PlayerRetryPolicy.delayMs(3));
        assertEquals(8000L, PlayerRetryPolicy.delayMs(4));
        assertEquals(8000L, PlayerRetryPolicy.delayMs(99));
        assertEquals(1000L, PlayerRetryPolicy.delayMs(0));
        assertEquals(4, PlayerRetryPolicy.MAX_RETRIES);
        assertEquals(60, PlayerRetryPolicy.READ_TIMEOUT_SEC);
    }

    @Test public void skipToNextWhenQueueHasAnotherItem() {
        // off, last item: nothing to skip to
        assertFalse(PlayerRetryPolicy.shouldSkipToNext(3, 2, PlayerRetryPolicy.REPEAT_OFF, false));
        // off, not last
        assertTrue(PlayerRetryPolicy.shouldSkipToNext(3, 1, PlayerRetryPolicy.REPEAT_OFF, true));
        assertTrue(PlayerRetryPolicy.shouldSkipToNext(3, 0, PlayerRetryPolicy.REPEAT_OFF, false)); // index says there is a next
        // empty
        assertFalse(PlayerRetryPolicy.shouldSkipToNext(0, 0, PlayerRetryPolicy.REPEAT_ALL, false));
        // repeat all: keep going if there is anything to play (but a single item is a loop — still "has next" via repeat)
        assertTrue(PlayerRetryPolicy.shouldSkipToNext(2, 1, PlayerRetryPolicy.REPEAT_ALL, true));
        assertTrue(PlayerRetryPolicy.shouldSkipToNext(1, 0, PlayerRetryPolicy.REPEAT_ALL, true));
        // repeat one must not retry the same failing track forever; skip only if another item exists
        assertFalse(PlayerRetryPolicy.shouldSkipToNext(1, 0, PlayerRetryPolicy.REPEAT_ONE, true));
        assertTrue(PlayerRetryPolicy.shouldSkipToNext(3, 0, PlayerRetryPolicy.REPEAT_ONE, true));
    }

    @Test public void httpRetryableTable() {
        assertTrue(PlayerRetryPolicy.isRetryableHttp(0));
        assertTrue(PlayerRetryPolicy.isRetryableHttp(500));
        assertTrue(PlayerRetryPolicy.isRetryableHttp(599));
        assertFalse(PlayerRetryPolicy.isRetryableHttp(200));
        assertFalse(PlayerRetryPolicy.isRetryableHttp(404));
        assertFalse(PlayerRetryPolicy.isRetryableHttp(301));
    }
}
