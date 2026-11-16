package space.vvvion.app;

/** Pure decision rules of the WebView shell (retry backoff, renderer-crash loop guard, gateway errors, font scale). JVM-testable. */
final class Stability {
    private Stability() {}

    /** 1.5 s, 3 s, 6 s ... capped at 30 s. */
    static long autoRetryDelay(int attempt) { return Math.min(30_000L, 1500L << Math.max(0, Math.min(attempt, 5))); }

    /** Counts renderer deaths inside a 60 s window; a reboot (clock restarts) or time going backwards resets the series. */
    static int recoveryAttempts(long now, long previous, int count) { return (previous > 0 && now >= previous && now - previous < 60_000L) ? count + 1 : 1; }

    /** Only gateway failures of the top-level document get the native «server unavailable» screen. */
    static boolean isGatewayFailure(int status) { return status == 502 || status == 503 || status == 504; }

    /** System font size 1.0 .. 1.3 is applied to the page; smaller values keep the designed size. */
    static int textZoomFor(float fontScale) { return Math.round(Math.max(1.0f, Math.min(1.3f, fontScale)) * 100); }
}
