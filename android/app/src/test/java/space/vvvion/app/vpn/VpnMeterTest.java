package space.vvvion.app.vpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class VpnMeterTest {
    private static final String TOKEN = "abcdefghijklmnopqrstuvwxyz012345";

    @Test public void onlyTheOwnSubscriptionIsCounted() {
        assertEquals(TOKEN, VpnMeter.tokenOf("https://vvvion.space/api/vpn/" + TOKEN));
        assertEquals(TOKEN, VpnMeter.tokenOf("https://vvvion.space/api/vpn/" + TOKEN + "?format=clash"));
        assertNull(VpnMeter.tokenOf("https://other.example/api/vpn/" + TOKEN));
        assertNull(VpnMeter.tokenOf("https://vvvion.space.evil.example/api/vpn/" + TOKEN));
        assertNull(VpnMeter.tokenOf("https://vvvion.space/api/vpn/../../x"));
        assertNull(VpnMeter.tokenOf(null));
    }
    @Test public void directSitesAreLeftOut() {
        VpnMeter.Sums sums = new VpnMeter.Sums();
        sums.opened("a", false, 10, 100);
        sums.opened("b", true, 10, 100);
        sums.moved("a", 5, 50);
        sums.moved("b", 5, 50);
        sums.moved("unknown", 5, 50);
        assertEquals(15, sums.up);
        assertEquals(150, sums.down);
    }
    @Test public void theSameConnectionToldTwiceIsNotAddedTwice() {
        VpnMeter.Sums sums = new VpnMeter.Sums();
        sums.opened("a", false, 10, 100);
        // The engine tells everything from the beginning after the stream was broken, and once more when a connection ends.
        sums.opened("a", false, 12, 130);
        sums.closed("a");
        assertEquals(12, sums.up);
        assertEquals(130, sums.down);
    }
    @Test public void hoursAreAddedAndOldOnesGo() {
        String text = VpnMeter.withHour(VpnMeter.withHour(VpnMeter.withHour("", 100, 5), 100, 7), 101, 3);
        assertEquals("100:12 101:3", text);
        assertEquals("101:3 126:1", VpnMeter.withHour(text, 126, 1));
        assertTrue(VpnMeter.readHours("x 1:y :3 ").isEmpty());
    }
}
