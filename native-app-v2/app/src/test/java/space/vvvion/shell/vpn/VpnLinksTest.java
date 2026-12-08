package space.vvvion.shell.vpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class VpnLinksTest {
    private static final String URL = "https://vvvion.space/api/vpn/test-only-token-012345";

    private static String deep(String url) {
        return "vvvion://vpn/import?url=" + URLEncoder.encode(url, StandardCharsets.UTF_8) + "&name=VVVION";
    }

    @Test public void desktopDeepLinkIsAccepted() {
        assertEquals(URL, VpnLinks.subscription(deep(URL)));
    }

    @Test public void subscriptionUrlItselfIsAccepted() {
        assertEquals(URL, VpnLinks.subscription(URL));
    }

    @Test public void foreignOrAmbiguousLinksAreRefused() {
        assertNull(VpnLinks.subscription(deep("https://example.org/api/vpn/test-only-token-012345")));
        assertNull(VpnLinks.subscription(deep(URL) + "&url=" + URLEncoder.encode(URL, StandardCharsets.UTF_8)));
        assertNull(VpnLinks.subscription("vvvion://vpn/open?url=" + URLEncoder.encode(URL, StandardCharsets.UTF_8)));
        assertNull(VpnLinks.subscription("vvvion://evil/import?url=" + URLEncoder.encode(URL, StandardCharsets.UTF_8)));
        assertNull(VpnLinks.subscription("https://vvvion.space/api/vpn/short"));
        assertNull(VpnLinks.subscription("https://vvvion.space/api/vpn/test-only-token-012345?x=1"));
        assertNull(VpnLinks.subscription("vvvion://vpn/import"));
        assertNull(VpnLinks.subscription(null));
    }

    @Test public void bareSchemeOpensTheScreen() {
        assertTrue(VpnLinks.opensScreen("vvvion://vpn"));
        assertTrue(VpnLinks.opensScreen("vvvion://vpn/"));
        assertFalse(VpnLinks.opensScreen("vvvion://vpn/import?url=x"));
        assertFalse(VpnLinks.opensScreen("https://vvvion.space/"));
    }
}
