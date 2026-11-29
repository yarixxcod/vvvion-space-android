package space.vvvion.app;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

/** The site detects support with VvvionApp.has('x'): every 3.0.3/3.0.4 method must be advertised, and defined. */
public class BridgeFeaturesTest {
    @Test public void newMethodsAreAdvertisedAndDefined() throws Exception {
        String js = new String(Files.readAllBytes(new File("src/main/assets/app/vv-bridge.js").toPath()), StandardCharsets.UTF_8);
        String[][] pairs = {{"openAppSettings", "appSettings"}, {"checkForUpdates", "checkUpdates"}, {"diagnostics", "diagnostics"},
            {"widgetSessionChanged", "widgetSession"}, {"savedQueue", "playerRestore"}, {"restoreQueue", "playerRestore"}};
        for (String[] p : pairs) {
            assertTrue("App." + p[0] + " is not defined", js.contains("App." + p[0] + " = "));
            assertTrue("feature '" + p[1] + "' is not advertised", js.contains("'" + p[1] + "'"));
        }
    }
    @Test public void vpnUsesTheOriginScopedMessageChannel() throws Exception {
        String js = new String(Files.readAllBytes(new File("src/main/assets/app/vv-bridge.js").toPath()), StandardCharsets.UTF_8);
        for (String method : new String[]{"vpnAvailable", "vpnState", "vpnImport", "vpnConnect", "vpnDisconnect"}) {
            assertTrue(js.contains("App." + method + " = "));
        }
        assertTrue(js.contains("App.features.push('vpn')"));
        assertTrue(js.contains("window.VvvionVpnNative"));
        assertFalse(js.contains("N.vpnImport("));
    }
    @Test public void appCssNeverPadsTheLayoutOrHidesContent() throws Exception {
        String js = new String(Files.readAllBytes(new File("src/main/assets/app/vv-bridge.js").toPath()), StandardCharsets.UTF_8);
        int a = js.indexOf("var APP_CSS"), b = js.indexOf("function css()");
        String css = js.substring(a, b);
        assertTrue(css.contains("--vv-safe-top"));
        assertFalse("safe-area must not be applied as padding", css.matches("(?s).*padding[^;']*env\\(safe-area.*"));
        assertFalse("nothing may be hidden for everybody", css.matches("(?s).*\\*\\{[^}]*display:none.*"));
    }
}
