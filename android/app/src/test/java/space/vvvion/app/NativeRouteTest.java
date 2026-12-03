package space.vvvion.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class NativeRouteTest {
    @Test public void routeIdentityNeverGrantsMirrorNativeAccess() {
        assertEquals("feed", NativeRoute.selectedTab("https://vvvion.space/?place=feed"));
        assertEquals("", NativeRoute.selectedTab("https://rus.vvvion.space/?place=feed"));
        assertEquals("", NativeRoute.selectedTab("//vvvion.space/?place=feed"));
        assertEquals("", NativeRoute.selectedTab("/?place=feed&place=play"));
        assertNull(NativeRoute.tabDestination("admin"));
        assertNull(NativeRoute.tabDestination("apps"));
    }
    @Test public void calendarKeepsDirectEventLinksInWeb() {
        assertTrue(NativeRoute.calendar("/?place=services&svc=calendar&lang=kk"));
        assertFalse(NativeRoute.calendar("/?place=services&svc=calendar&event=web-route"));
        assertFalse(NativeRoute.calendar("https://rus.vvvion.space/?place=services&svc=calendar"));
    }
    @Test public void routerMayAddLanguageButCannotLoseRequestedDestination() {
        assertTrue(NativeRoute.sameDestination("/?place=services&svc=calendar",
                "/?lang=en&svc=calendar&place=services"));
        assertFalse(NativeRoute.sameDestination("/?place=services&svc=calendar&event=a",
                "/?lang=en&svc=calendar&place=services"));
        assertFalse(NativeRoute.sameDestination("/", "/?place=chat"));
        assertFalse(NativeRoute.sameDestination("/?place=play#games", "/?place=play"));
    }
    @Test public void siteV1MarkerIsIdempotentAndOptIn() {
        assertEquals("Android VVVionAndroid/3.0.8 VVVionShell/1", NativeRoute.shellUserAgent("Android VVVionAndroid/3.0.8", true));
        assertEquals("Android VVVionShell/1", NativeRoute.shellUserAgent("Android VVVionShell/1", true));
        assertEquals("Android", NativeRoute.shellUserAgent("Android VVVionShell/1", false));
        assertEquals("/?place=feed#today", NativeRoute.shellReportedRoute("/?place=feed#today"));
        assertNull(NativeRoute.shellReportedRoute("https://rus.vvvion.space/?place=feed"));
        assertNull(NativeRoute.shellReportedRoute("//vvvion.space/?place=feed"));
        assertNull(NativeRoute.shellReportedRoute("/bad path"));
    }
    @Test public void defaultWebChromeRequiresExplicitHandshakeAndNoDuplicateNav() {
        assertTrue(NativeRoute.negotiated(true, true, 1, true, false));
        assertFalse(NativeRoute.negotiated(true, true, 1, true, true));
        assertFalse(NativeRoute.negotiated(true, true, 0, true, false));
        assertFalse(NativeRoute.negotiated(true, false, 1, true, false));
        assertFalse(NativeRoute.negotiated(false, true, 1, true, false));
    }
}
