package space.vvvion.shell

import org.junit.Assert.*
import org.junit.Test

class CanonicalAuthTest {
    private val name = "__Host-grok-auth.session_token"

    @Test fun onlyExactHostCookieNameAndOneValueIsAccepted() {
        assertEquals("$name=A.b%2B09", canonicalSessionFromHeader("vvvion_guest=abc; $name=A.b%2B09; unrelated=z"))
        assertNull(canonicalSessionFromHeader("grok-auth.session_token=legacy"))
        assertNull(canonicalSessionFromHeader("$name=abc; $name=new"))
        assertNull(canonicalSessionFromHeader("$name=abc,malformed"))
        assertNull(canonicalSessionFromHeader("$name="))
    }

    @Test fun stampIsStableAndDoesNotExposeTheCookie() {
        val raw = "$name=account1"
        val stamp = canonicalSessionDigest(raw)
        assertEquals(64, stamp.length)
        assertEquals(stamp, canonicalSessionDigest(raw))
        assertNotEquals(stamp, canonicalSessionDigest("$name=account2"))
        assertFalse(stamp.contains("account1"))
    }
}
