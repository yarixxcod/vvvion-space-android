package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class NativeSecurityTest {
    @Test public void trustsOnlyCanonicalHttpsOrigin() {
        assertTrue(NativeUrlPolicy.isTrusted("https://vvvion.space/c/shop?tab=gifts"));
        assertTrue(NativeUrlPolicy.isTrusted("https://vvvion.space:443/"));
        for (String url : new String[]{null, "http://vvvion.space", "https://evil.vvvion.space", "https://vvvion.space.evil.test", "https://vvvion.space@evil.test", "https://user@vvvion.space/", "https://vvvion.space:8443/", "javascript:alert(1)", "//evil.test/", "https://vvvion.space\\@evil.test/", "https://VVVION.SPACE.evil.test/", "file:///android_asset/x", "intent://vvvion.space#Intent;end", ""}) {
            assertFalse(String.valueOf(url), NativeUrlPolicy.isTrusted(url));
        }
    }
    @Test public void refusesMissingForgedAndPreviousDocumentCapabilities() {
        BridgeCapability gate = new BridgeCapability();
        String original = gate.value();
        assertEquals(64, original.length());
        assertTrue(gate.accepts(original));
        assertFalse(gate.accepts(null));
        assertFalse(gate.accepts(""));
        assertFalse(gate.accepts("0".repeat(64)));
        gate.rotate();
        assertFalse(gate.accepts(original));
        assertTrue(gate.accepts(gate.value()));
    }
    @Test public void capabilitiesAreUniquePerRotation() {
        BridgeCapability gate = new BridgeCapability();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < 200; i++) { assertTrue(seen.add(gate.value())); gate.rotate(); }
    }
    @Test public void httpToCanonicalHostIsUpgradedNeverTrustedAsIs() {
        assertEquals("https://vvvion.space/c/shop?x=1#top", NativeUrlPolicy.upgradeHttp("http://vvvion.space/c/shop?x=1#top"));
        assertEquals("https://vvvion.space/", NativeUrlPolicy.upgradeHttp("http://vvvion.space"));
        assertEquals("https://vvvion.space/", NativeUrlPolicy.upgradeHttp("http://VVVION.space:80/"));
        // anything else is returned unchanged (and stays untrusted)
        for (String u : new String[]{"http://evil.vvvion.space/", "http://vvvion.space.evil.test/", "http://user@vvvion.space/", "http://vvvion.space:8080/", "https://vvvion.space/", "ftp://vvvion.space/"}) {
            assertEquals(u, NativeUrlPolicy.upgradeHttp(u));
        }
        assertNull(NativeUrlPolicy.upgradeHttp(null));
    }
    @Test public void credentialsOnlyForCanonicalOrigin() {
        assertTrue(NativeUrlPolicy.mayCarryCredentials("https://vvvion.space/api/disk/1"));
        assertFalse(NativeUrlPolicy.mayCarryCredentials("https://cdn.vvvion.space/x"));
        assertFalse(NativeUrlPolicy.mayCarryCredentials("https://evil.test/https://vvvion.space/"));
        assertFalse(NativeUrlPolicy.mayCarryCredentials("http://vvvion.space/x"));
    }
    @Test public void externalSchemesAreAllowListed() {
        for (String s : new String[]{"https", "HTTP", "mailto", "tel", "tg", "intent"}) assertTrue(s, NativeUrlPolicy.isExternalSchemeAllowed(s));
        for (String s : new String[]{null, "file", "content", "javascript", "data", "blob", "market", "sms", "ws", "vbscript", "filesystem", "about"}) assertFalse(String.valueOf(s), NativeUrlPolicy.isExternalSchemeAllowed(s));
    }
}
