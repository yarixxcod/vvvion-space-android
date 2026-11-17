package space.vvvion.app;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;

/** 3.0.6: the site's «Продолжить: <трек>» bar. Native restore must be visible to getState() at once; the bridge policy is run with node when present. */
public class ResumeBarTest {
    private static String bridge() throws Exception { return new String(Files.readAllBytes(new File("src/main/assets/app/vv-bridge.js").toPath()), StandardCharsets.UTF_8); }

    @Test public void restoreIsPublishedSynchronously() throws Exception {
        String b = new String(Files.readAllBytes(new File("src/main/java/space/vvvion/app/Bridge.java").toPath()), StandardCharsets.UTF_8);
        int r = b.indexOf("public boolean plRestore"), p = b.indexOf("NativePlayer.provisional(sv)", r), e = b.indexOf("NativePlayer.exec(", r);
        assertTrue("plRestore must publish the provisional state before the async exec", r > 0 && p > r && p < e);
    }
    @Test public void currentEntryOfSavedQueue() {
        PlayerStore.Saved s = new PlayerStore.Saved();
        assertNull(PlayerStore.current(s));
        assertNull(PlayerStore.current(null));
        s.items.add(new PlayerStore.Entry("a", "https://vvvion.space/api/disk/1", "Один", "", "", ""));
        s.items.add(new PlayerStore.Entry("b", "https://vvvion.space/api/disk/2", "Два", "", "", ""));
        s.index = 1;
        assertEquals("Два", PlayerStore.current(s).title);
        s.index = 5;
        assertNull(PlayerStore.current(s));
    }
    @Test public void restoreAutoplaysOnlyAfterATapOnTheBar() throws Exception {
        String js = bridge();
        int a = js.indexOf("App.restoreQueue = function"), z = js.indexOf("};", a);
        String fn = js.substring(a, z);
        assertTrue(fn.contains("rsTapAt && Date.now() - rsTapAt < 2000"));
        assertTrue(fn.contains("App.play()"));
        assertTrue("rsTapAt is set only by the bar's click handler", js.split("rsTapAt = Date.now\\(\\)", -1).length - 1 == 2);
    }
    @Test public void policyWithNode() throws Exception {
        File script = new File("src/test/js/resume-policy.test.js");
        Process p;
        try { p = new ProcessBuilder("node", script.getPath(), "src/main/assets/app/vv-bridge.js").redirectErrorStream(true).start(); }
        catch (java.io.IOException noNode) { Assume.assumeTrue("node is not installed", false); return; }
        assertTrue(p.waitFor(60, TimeUnit.SECONDS));
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(out, 0, p.exitValue());
        assertTrue(out, out.contains("resume-policy: ok"));
    }
}
