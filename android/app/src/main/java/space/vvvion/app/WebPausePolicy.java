package space.vvvion.app;

/** Shared lifecycle rule: the web page stays awake while either music player requires it. */
final class WebPausePolicy {
    private WebPausePolicy() {}
    static boolean shouldPause(boolean resumed, boolean usesNativeSurface, boolean musicNeedsWeb) {
        return (!resumed || usesNativeSurface) && !musicNeedsWeb;
    }
}
