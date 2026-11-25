package space.vvvion.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class LastSectionTest {
    @Test public void restoresOrdinarySections() {
        assertTrue(LastSection.allowed("https://vvvion.space/"));
        assertTrue(LastSection.allowed("https://vvvion.space/c/messages"));
        assertTrue(LastSection.allowed("https://vvvion.space/?place=services&svc=calendar&event=AbCd"));
        assertTrue(LastSection.allowed("https://vvvion.space/?chat=123"));
    }
    @Test public void neverRestoresTokensApiOrSignIn() {
        assertFalse(LastSection.allowed(null));
        assertFalse(LastSection.allowed("https://evil.example/"));
        assertFalse(LastSection.allowed("https://vvvion.space.evil.example/"));
        assertFalse(LastSection.allowed("http://vvvion.space/"));
        assertFalse(LastSection.allowed("https://vvvion.space/api/disk/1"));
        assertFalse(LastSection.allowed("https://vvvion.space/login"));
        assertFalse(LastSection.allowed("https://vvvion.space/auth/callback?code=x&state=y"));
        assertFalse(LastSection.allowed("https://vvvion.space/c/disk?t=abc"));
        assertFalse(LastSection.allowed("https://vvvion.space/?new=1"));
        assertFalse(LastSection.allowed("https://vvvion.space/d/sharetoken"));
    }
    @Test public void ageLimit() {
        long now = 1_800_000_000_000L;
        assertTrue(LastSection.fresh(now - 3600_000L, now));
        assertFalse(LastSection.fresh(now - 13 * 3600_000L, now));
        assertFalse(LastSection.fresh(0, now));
        assertFalse(LastSection.fresh(now + 1000, now));
    }
}
