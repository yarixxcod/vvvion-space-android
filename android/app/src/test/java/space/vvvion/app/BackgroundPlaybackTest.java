package space.vvvion.app;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;
import static org.junit.Assert.*;

/** 3.0.7: background playback must retry in the service and must not be torn down by other <audio> or a recents swipe. */
public class BackgroundPlaybackTest {

    @Test public void mediaStateDoesNotStopNativePlayer() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get("src/main/java/space/vvvion/app/Bridge.java")), StandardCharsets.UTF_8);
        int i = src.indexOf("public void mediaState");
        int j = src.indexOf("public void haptic", i);
        assertTrue(i > 0 && j > i);
        String fn = src.substring(i, j);
        assertTrue(fn.contains("NativePlayer.active()"));
        assertTrue(fn.contains("mediaIgnored") || fn.contains("return;"));
        assertFalse("mediaState must not call stopAll while the native player is active", fn.contains("stopAll"));
    }

    @Test public void webViewPauseConsidersNativePlayer() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get("src/main/java/space/vvvion/app/MainActivity.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("keepWebViewAlive()"));
        assertTrue(src.contains("NativePlayer.holdsWebView()"));
        // the old condition looked only at MediaPlaybackService
        int pause = src.indexOf("void onPause()");
        int end = src.indexOf("void onResume()", pause);
        String fn = src.substring(pause, end);
        assertTrue("Activity pause must apply the shared policy", fn.contains("updateWebPause()"));
        int policy = src.indexOf("void updateWebPause()");
        assertTrue(policy > 0);
        String delegate = src.substring(policy, src.indexOf("int imeBottom", policy));
        assertTrue(delegate.contains("WebPausePolicy.shouldPause"));
        assertTrue(delegate.contains("keepWebViewAlive()"));
        assertFalse(delegate.contains("!MediaPlaybackService.active()"));
    }

    @Test public void sharedPausePolicyKeepsEitherPlayerAlive() {
        assertFalse(WebPausePolicy.shouldPause(false, false, true));
        assertFalse(WebPausePolicy.shouldPause(true, true, true));
        assertFalse(WebPausePolicy.shouldPause(true, false, false));
        assertTrue(WebPausePolicy.shouldPause(false, false, false));
        assertTrue(WebPausePolicy.shouldPause(true, true, false));
    }

    @Test public void howlerServiceSurvivesTaskRemovedWhilePlaying() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get("src/main/java/space/vvvion/app/MediaPlaybackService.java")), StandardCharsets.UTF_8);
        int i = src.indexOf("void onTaskRemoved");
        int j = src.indexOf("{", i);
        int k = src.indexOf("\n    @Override", j);
        if (k < 0) k = src.indexOf("\n    @Override public void onDestroy", i);
        String fn = src.substring(i, k > i ? k : i + 400);
        assertTrue(fn.contains("state.playing"));
        assertTrue("onTaskRemoved must not always shutdown", fn.contains("return"));
    }

    @Test public void nativeServiceKeepsAliveWhileRetrying() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get("src/main/java/space/vvvion/app/NativePlayerService.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("boolean shouldKeepAlive()"));
        assertTrue(src.contains("if (retrying) return true"));
        assertTrue(src.contains("PlayerRetryPolicy.READ_TIMEOUT_SEC"));
        assertTrue(src.contains("followSslRedirects(true)"));
        assertTrue(src.contains("consumeError"));
        assertTrue("cookies must still be stripped on every hop", src.contains("removeHeader(\"Cookie\")"));
        assertFalse("must not request a battery exemption", src.contains("REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"));
        assertTrue(src.contains("WAKE_LOCK") || src.contains("PARTIAL_WAKE_LOCK"));
    }

    @Test public void bridgeIgnoresMarkedServiceAudio() throws Exception {
        String js = new String(Files.readAllBytes(Paths.get("src/main/assets/app/vv-bridge.js")), StandardCharsets.UTF_8);
        int i = js.indexOf("function isMusic");
        int j = js.indexOf("function diag", i);
        String fn = js.substring(i, j);
        assertTrue(fn.contains("data-vv-not-music"));
        assertTrue(fn.contains("vvNotMusic"));
        String gradle = new String(Files.readAllBytes(Paths.get("build.gradle")), StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("versionName '([^']+)'").matcher(gradle);
        assertTrue(m.find());
        assertTrue("vv-bridge.js VERSION must equal versionName", js.contains("var VERSION = '" + m.group(1) + "'"));
    }

    @Test public void settingsOpenBatteryListWithoutExemptionPermission() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get("src/main/java/space/vvvion/app/AppSettings.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS"));
        assertFalse(src.contains("ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"));
        String manifest = new String(Files.readAllBytes(Paths.get("src/main/AndroidManifest.xml")), StandardCharsets.UTF_8);
        assertFalse(manifest.contains("REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"));
    }
}
