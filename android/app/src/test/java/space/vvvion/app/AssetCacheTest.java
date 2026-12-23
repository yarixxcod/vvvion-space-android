package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class AssetCacheTest {
    private static final String H = "https://vvvion.space";
    @Test public void subdomainsAndForeignHostsAreNeverCached() {
        for (String u : new String[]{"https://cdn.vvvion.space/assets/app-AbCdEfGh12.js", "https://evil.vvvion.space/favicon.ico", "https://vvvion.space.evil.test/assets/a-12345678.js",
                "http://vvvion.space/assets/app-AbCdEfGh12.js", "https://vvvion.space:8443/assets/app-AbCdEfGh12.js", "https://user@vvvion.space/assets/app-AbCdEfGh12.js", "https://example.com/assets/app-AbCdEfGh12.js"})
            assertEquals(u, 0, AssetCache.classify(u));
    }
    @Test public void hashedBuildAssetsAreImmutable() {
        assertEquals(1, AssetCache.classify(H + "/assets/index-AbCdEfGh12.js"));
        assertEquals(1, AssetCache.classify(H + "/assets/font-12345678.woff2"));
        assertEquals(1, AssetCache.classify(H + "/assets/index-AbCdEfGh12.css?v=1"));   // hashed name wins; query does not make an immutable file personal
    }
    @Test public void onlyPublicStaticFoldersAreStaleWhileRevalidate() {
        assertEquals(2, AssetCache.classify(H + "/personas/anna.webp"));
        assertEquals(2, AssetCache.classify(H + "/icon-192.png"));
        assertEquals(2, AssetCache.classify(H + "/favicon.svg"));
        assertEquals(2, AssetCache.classify(H + "/og.jpg"));
        for (String p : new String[]{"/d/abc123.png", "/s/xyz.jpg", "/p/me.webp", "/u/avatar.png", "/disk/photo.jpg", "/personas/anna.webp?v=2", "/random.png"})
            assertEquals(p, 0, AssetCache.classify(H + p));
    }
    @Test public void apiAuthAndAppPathsAreNeverCached() {
        for (String p : new String[]{"/api/avatar/1.png", "/api/disk/1", "/API/avatar/1.png", "/_serverFn/abc", "/auth/session", "/app/vvvion.apk", "/api", "/assets/../api/me/x-12345678.js", "/assets//api/x-12345678.js"})
            assertEquals(p, 0, AssetCache.classify(H + p));
        assertEquals(0, AssetCache.classify((String) null));
        assertEquals(0, AssetCache.classify("not a url"));
    }
    @Test public void privateAndPersonalisedResponsesAreNotStorable() {
        String u = H + "/assets/a-12345678.js";
        assertTrue(AssetCache.storable("public, max-age=31536000, immutable", null, false, "application/javascript", 1000, u));
        assertTrue(AssetCache.storable(null, "Accept-Encoding", false, "image/png", 10, u));
        assertFalse(AssetCache.storable("no-store", null, false, "image/png", 10, u));
        assertFalse(AssetCache.storable("private, max-age=60", null, false, "image/png", 10, u));
        assertFalse(AssetCache.storable("PUBLIC, No-Store", null, false, "image/png", 10, u));
        assertFalse(AssetCache.storable(null, "Cookie", false, "image/png", 10, u));
        assertFalse(AssetCache.storable(null, "Accept-Encoding, Authorization", false, "image/png", 10, u));
        assertFalse(AssetCache.storable(null, "*", false, "image/png", 10, u));
        assertFalse(AssetCache.storable(null, null, true, "image/png", 10, u));                       // Set-Cookie
        assertFalse(AssetCache.storable(null, null, false, "text/html", 10, u));                      // SPA fallback / login page
        assertFalse(AssetCache.storable(null, null, false, "application/json", 10, u));
        assertFalse(AssetCache.storable(null, null, false, null, 10, u));
        assertFalse(AssetCache.storable(null, null, false, "image/png", AssetCache.MAX_FILE + 1, u));
        assertFalse(AssetCache.storable(null, null, false, "image/png", 10, "https://cdn.vvvion.space/x.png"));   // redirected off the canonical origin
    }
    @Test public void corsHeaderIsEchoedOnlyForOwnOrigin() {
        assertEquals("https://vvvion.space", AssetCache.corsOrigin("https://vvvion.space"));
        assertNull(AssetCache.corsOrigin("https://evil.test"));
        assertNull(AssetCache.corsOrigin("https://evil.vvvion.space"));
        assertNull(AssetCache.corsOrigin("null"));
        assertNull(AssetCache.corsOrigin(null));
    }

    @Test public void lowRamDevicesGetASmallerCache() {
        assertTrue(AssetCache.capFor(true) < AssetCache.capFor(false));
        assertEquals(40L * 1024 * 1024, AssetCache.capFor(true));
    }
    @Test public void cacheNamesStayTheSameAfterAnUpdate() throws Exception {
        org.junit.Assert.assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", AssetCache.key("abc"));
    }
}
