package space.vvvion.app;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

public class DrawerFixTest {
    @Test public void bridgeScriptHidesSwipeButtonsOnlyWhileIdleAndNarrowly() throws Exception {
        String js = new String(Files.readAllBytes(new File("src/main/assets/app/vv-bridge.js").toPath()), StandardCharsets.UTF_8);
        assertTrue(js.contains("html.vv-app aside li.group>div.absolute.inset-y-0.right-0{visibility:hidden}"));
        assertTrue("buttons come back while the row is being dragged", js.contains("li.group:has(>div[style*=\"transform\"])>div.absolute.inset-y-0.right-0{visibility:visible}"));
        assertTrue("guarded for WebViews without :has", js.contains("@supports selector(:has(a))"));
    }
}
