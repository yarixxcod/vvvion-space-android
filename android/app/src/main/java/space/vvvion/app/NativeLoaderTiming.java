package space.vvvion.app;

/** Uses one monotonic clock, shared with the UI handler, across first load and retries. */
final class NativeLoaderTiming {
    static final long FIRST_MIN_MS = 500;
    static final long RETRY_MIN_MS = 400;
    /** The loader admits that the connection is slow before it gives up. */
    static final long SLOW_MS = 8000;
    static final long TIMEOUT_MS = 15000;

    static long revealDelay(boolean afterFirstReveal, long shownAt, long now) {
        long min = afterFirstReveal ? RETRY_MIN_MS : FIRST_MIN_MS;
        return Math.max(0, min - Math.max(0, now - shownAt));
    }

    private NativeLoaderTiming() {}
}
