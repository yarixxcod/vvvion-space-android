package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class DownloadPolicyTest {
    @Test public void redirectsMustStayOnHttps() {
        assertEquals("https://vvvion.space/api/disk/9?x=1", DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", "/api/disk/9?x=1"));
        assertEquals("https://cdn.example.com/f.bin", DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", "https://cdn.example.com/f.bin"));
        assertNull(DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", "http://vvvion.space/x"));            // downgrade
        assertNull(DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", "file:///sdcard/x"));
        assertNull(DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", "content://x/y"));
        assertNull(DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", "https://user:pw@evil.test/"));
        assertNull(DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", "https://evil.test:8443/"));
        assertNull(DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", ""));
        assertNull(DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", null));
        assertNull(DownloadPolicy.resolveRedirect("https://vvvion.space/d/abc", "https://" + "a".repeat(5000)));
    }
    @Test public void cookiesNeverLeaveTheCanonicalHost() {
        assertTrue(DownloadPolicy.sendCookies("https://vvvion.space/api/mega/3"));
        assertFalse(DownloadPolicy.sendCookies("https://files.example.com/x"));
        assertFalse(DownloadPolicy.sendCookies("https://vvvion.space.evil.test/x"));
        assertFalse(DownloadPolicy.sendCookies("https://static.vvvion.space/x"));
    }
    @Test public void contentRangeParsing() {
        assertArrayEquals(new long[]{100, 999, 1000}, DownloadPolicy.parseContentRange("bytes 100-999/1000"));
        assertArrayEquals(new long[]{0, 9, -1}, DownloadPolicy.parseContentRange("Bytes 0-9/*"));
        assertNull(DownloadPolicy.parseContentRange("bytes */1000"));
        assertNull(DownloadPolicy.parseContentRange("garbage"));
        assertNull(DownloadPolicy.parseContentRange(null));
        assertNull(DownloadPolicy.parseContentRange("bytes 1-99999999999999999999/5"));
    }
    @Test public void progressAndRetries() {
        assertEquals(-1, DownloadPolicy.percent(10, -1));
        assertEquals(-1, DownloadPolicy.percent(10, 0));
        assertEquals(0, DownloadPolicy.percent(0, 1000));
        assertEquals(50, DownloadPolicy.percent(500, 1000));
        assertEquals(100, DownloadPolicy.percent(5000, 1000));
        assertEquals(37, DownloadPolicy.percent(3_700_000_000L, 10_000_000_000L));   // > 2 GB does not overflow
        assertEquals(1500, DownloadPolicy.retryDelayMs(1));
        assertEquals(3000, DownloadPolicy.retryDelayMs(2));
        assertEquals(20_000, DownloadPolicy.retryDelayMs(9));
        assertTrue(DownloadPolicy.retryableStatus(503)); assertTrue(DownloadPolicy.retryableStatus(429));
        assertFalse(DownloadPolicy.retryableStatus(404)); assertFalse(DownloadPolicy.retryableStatus(403));
        assertEquals("access", DownloadPolicy.statusKind(403)); assertEquals("gone", DownloadPolicy.statusKind(404)); assertEquals("error", DownloadPolicy.statusKind(416));
        assertEquals(1000, DownloadPolicy.sizeOf416("bytes */1000")); assertEquals(-1, DownloadPolicy.sizeOf416("bytes 0-9/1000")); assertEquals(-1, DownloadPolicy.sizeOf416(null));
    }
}
