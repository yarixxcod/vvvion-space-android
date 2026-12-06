package space.vvvion.app;

import org.junit.Test;

import static org.junit.Assert.*;

public class WidgetSessionTest {
    private static final String NAME = "__Host-grok-auth.session_token=";
    @Test public void loggedOutAndAmbiguousHeadersHaveNoFingerprint() {
        assertNull(WidgetSession.fingerprint(null));
        assertNull(WidgetSession.fingerprint("lang=ru; theme=dark; __Host-grok-auth.session_data=cache"));
        assertNull(WidgetSession.fingerprint(NAME + "; theme=dark"));
        assertNull(WidgetSession.fingerprint(NAME + "\"\""));
        assertNull(WidgetSession.fingerprint(NAME + "a; " + NAME + "b"));
        assertNull(WidgetSession.fingerprint("not" + NAME + "a"));
    }

    @Test public void cachedBalanceMatchesOnlyTheOriginalSession() {
        String first = WidgetSession.fingerprint(NAME + "synthetic-session-a; lang=ru");
        String same = WidgetSession.fingerprint("lang=kk; " + NAME + "synthetic-session-a");
        String second = WidgetSession.fingerprint(NAME + "synthetic-session-b");
        assertNotNull(first);
        assertEquals(64, first.length());
        assertFalse(first.contains("synthetic"));
        assertTrue(WidgetSession.matches(first, same));
        assertFalse(WidgetSession.matches(first, second));
        assertFalse(WidgetSession.matches(first, null));
        assertFalse(WidgetSession.matches(null, null));
    }
}
