package space.vvvion.app;

/**
 * 3.0.7: decides whether a NativePlayer failure should be retried inside the service
 * (timeouts, HTTP 5xx, connection reset) instead of being reported to the page at once —
 * while the WebView is paused that report would start the page's own player, which cannot play there.
 * Pure Java (no Media3 / Android types) so unit tests run on the JVM.
 *
 * {@code errorCode} values are the Media3 1.8 {@code PlaybackException} constants, copied
 * here so the tests do not need the library on the classpath.
 */
final class PlayerRetryPolicy {
    private PlayerRetryPolicy() {}

    /** Extra attempts after the first failure (five tries in total). */
    static final int MAX_RETRIES = 4;
    static final int READ_TIMEOUT_SEC = 60;
    static final int CONNECT_TIMEOUT_SEC = 15;

    // Media3 PlaybackException (1.8.0)
    static final int ERROR_CODE_TIMEOUT = 1003;
    static final int ERROR_CODE_IO_UNSPECIFIED = 2000;
    static final int ERROR_CODE_IO_NETWORK_CONNECTION_FAILED = 2001;
    static final int ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT = 2002;
    static final int ERROR_CODE_IO_BAD_HTTP_STATUS = 2004;
    static final int ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE = 2008;

    /** Media3 Player.REPEAT_MODE_* */
    static final int REPEAT_OFF = 0, REPEAT_ONE = 1, REPEAT_ALL = 2;

    static boolean isRetryableHttp(int status) {
        if (status <= 0) return true;          // unknown: treat as a transient network failure
        if (status == 408 || status == 425 || status == 429) return true;
        return status >= 500 && status <= 599;
    }

    /**
     * @param errorCode  Media3 {@code PlaybackException.errorCode}
     * @param httpStatus HTTP status when known (0 if not an HTTP response)
     */
    static boolean isRetryable(int errorCode, int httpStatus) {
        switch (errorCode) {
            case ERROR_CODE_TIMEOUT:
            case ERROR_CODE_IO_UNSPECIFIED:
            case ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
            case ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT:
            case ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE:
                return httpStatus <= 0 || isRetryableHttp(httpStatus);
            case ERROR_CODE_IO_BAD_HTTP_STATUS:
                return isRetryableHttp(httpStatus);
            default:
                // 4xx (401/403/404), cleartext, missing file, parser/decoder errors: do not hammer the same URL
                return false;
        }
    }

    /** The network itself is gone, and the song is not to blame: the service waits for it to come back instead of giving the music up. */
    static final int PATIENT_RETRIES = 60;
    static boolean networkGone(int errorCode, int httpStatus) {
        return httpStatus <= 0 && (errorCode == ERROR_CODE_IO_UNSPECIFIED || errorCode == ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || errorCode == ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT);
    }
    static int retries(boolean gone) { return gone ? PATIENT_RETRIES : MAX_RETRIES; }
    /** 1, 2, 4, 8, 16 seconds, and then every half a minute. */
    static long waitMs(int attempt, boolean gone) { return !gone || attempt <= MAX_RETRIES ? delayMs(attempt) : attempt == MAX_RETRIES + 1 ? 16_000L : 30_000L; }

    /** Delay before retry attempt {@code attempt} (1-based): 1 s, 2 s, 4 s, 8 s. */
    static long delayMs(int attempt) {
        int n = Math.max(1, Math.min(attempt, MAX_RETRIES));
        return (1L << (n - 1)) * 1000L;
    }

    /**
     * After retries on the current item are exhausted (or the error is not retryable),
     * skip to another queue item when there is one. {@code REPEAT_ONE} is not allowed to
     * loop the same failing track forever.
     */
    static boolean shouldSkipToNext(int mediaItemCount, int index, int repeatMode, boolean hasNextMediaItem) {
        if (mediaItemCount <= 0) return false;
        if (repeatMode == REPEAT_ALL) return mediaItemCount > 1 || hasNextMediaItem;
        if (repeatMode == REPEAT_ONE) return mediaItemCount > 1;
        return hasNextMediaItem || (index >= 0 && index < mediaItemCount - 1);
    }
}
