package space.vvvion.app;

import static org.junit.Assert.*;
import java.io.File;
import java.util.Collections;
import okhttp3.HttpUrl;
import okhttp3.Request;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class NativeCalendarContractTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void handlesOnlyCanonicalCalendarHome() {
        assertTrue(NativeCalendarContract.handles("/?place=services&svc=calendar"));
        assertTrue(NativeCalendarContract.handles("https://vvvion.space/?svc=calendar&place=services"));
        assertFalse(NativeCalendarContract.handles("https://rus.vvvion.space/?place=services&svc=calendar"));
        assertFalse(NativeCalendarContract.handles("https://vvvion.space.evil.test/?place=services&svc=calendar"));
        assertFalse(NativeCalendarContract.handles("https://user@vvvion.space/?place=services&svc=calendar"));
        assertFalse(NativeCalendarContract.handles("//vvvion.space/?place=services&svc=calendar"));
        assertFalse(NativeCalendarContract.handles("/?place=services&svc=calendar&event=one"));
        assertFalse(NativeCalendarContract.handles("/?place=services&svc=calendar&svc=calendar"));
    }

    @Test public void APIRequestKeepsCanonicalOriginAndDoesNotCarrySessionToMirror() throws Exception {
        String cookies = "other=x; __Host-grok-auth.session_token=abc.def";
        HttpUrl url = NativeCalendarApi.url(NativeCalendarContract.EVENTS, Collections.emptyMap());
        Request get = NativeCalendarApi.request(url, "GET", null, cookies, "Test-WebView", "\"v1\"");
        assertEquals("https://vvvion.space/api/calendar/events", get.url().toString());
        assertEquals(cookies, get.header("Cookie"));
        assertEquals("https://vvvion.space", get.header("Origin"));
        assertEquals("https://vvvion.space/?place=services&svc=calendar", get.header("Referer"));
        assertEquals("Test-WebView", get.header("User-Agent"));
        assertEquals("\"v1\"", get.header("If-None-Match"));
        Request patch = NativeCalendarApi.request(NativeCalendarApi.url("/api/calendar/events/evt_9", Collections.emptyMap()),
                "PATCH", "{}", cookies, "Test-WebView", "\"v1\"");
        assertEquals("PATCH", patch.method());
        assertNotNull(patch.body());
        assertNull(patch.header("If-None-Match"));
        assertThrows(IllegalArgumentException.class, () -> NativeCalendarApi.request(
                HttpUrl.get("https://rus.vvvion.space/api/calendar/events"), "GET", null, cookies, "Test-WebView", null));
        assertThrows(IllegalArgumentException.class, () -> NativeCalendarApi.url("/api/calendar/events/%2e%2e", Collections.emptyMap()));
        NativeCalendarApi.HttpError error = assertThrows(NativeCalendarApi.HttpError.class,
                () -> NativeCalendarApi.request(url, "GET", null, "other=only", "Test-WebView", null));
        assertEquals(401, error.status);
    }

    @Test public void roundTripsDatesAndRejectsInvalidDays() {
        String timestamp = "2026-12-04T05:07:10.098Z";
        assertEquals(timestamp, NativeCalendarContract.iso(NativeCalendarContract.parseTime(timestamp)));
        assertThrows(IllegalArgumentException.class, () -> NativeCalendarContract.parseTime("2026-02-30T15:00:00.000Z"));
        assertEquals("cal:event-2:" + timestamp, NativeCalendarContract.reminderId("event-2", NativeCalendarContract.parseTime(timestamp)));
    }

    @Test public void privateEtagRevalidatesAndDoesNotCrossAccounts() throws Exception {
        File folder = temp.newFolder("calendar");
        NativeCalendarCache cache = new NativeCalendarCache(folder);
        String a = NativeCalendarApi.accountScope("__Host-grok-auth.session_token=account-a.signed;");
        String b = NativeCalendarApi.accountScope("__Host-grok-auth.session_token=account-b.signed;");
        assertNotNull(a);
        assertNotEquals(a, b);
        assertNull(NativeCalendarApi.accountScope("__Host-grok-auth.session_token=a; __Host-grok-auth.session_token=b"));
        long now = System.currentTimeMillis();
        String url = "https://vvvion.space/api/calendar/events";
        NativeCalendarApi.Reply cacheable = new NativeCalendarApi.Reply("{\"events\":[]}", "\"v1\"", "private, max-age=60", false);
        cache.write(a, url, null, cacheable, now);
        NativeCalendarCache.Entry saved = new NativeCalendarCache(folder).read(a, url);
        assertNotNull(saved);
        assertTrue(saved.fresh(now));
        assertFalse(saved.fresh(now + 60_000L));
        assertNull(cache.read(b, url));
        cache.write(a, url, saved, new NativeCalendarApi.Reply(null, null, null, true), now + 30_000L);
        assertEquals("\"v1\"", cache.read(a, url).etag);
        assertEquals(saved.json, cache.read(a, url).json);
        assertTrue(cache.read(a, url).fresh(now + 89_000L));
        cache.write(a, url, saved, new NativeCalendarApi.Reply("{}", "new", "no-store", false), now);
        assertNull(cache.read(a, url));
        assertNull(new NativeCalendarCache(folder).read(a, url));
        cache.write(a, url, null, cacheable, now);
        cache.keepOnly(b);
        assertNull(new NativeCalendarCache(folder).read(a, url));
    }
}
