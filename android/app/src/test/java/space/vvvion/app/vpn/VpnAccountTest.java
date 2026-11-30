package space.vvvion.app.vpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.json.JSONObject;
import org.junit.Test;

public class VpnAccountTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final String TOKEN = "test-only-token-012345";

    private static VpnAccount parse(String json) throws Exception {
        return VpnAccount.parse(new JSONObject(json), NOW);
    }

    @Test public void activePlanGivesTheSubscriptionLink() throws Exception {
        VpnAccount account = parse("{\"state\":\"plan\",\"token\":\"" + TOKEN + "\",\"active\":true,\"blocked\":false,"
                + "\"quota\":{\"upload\":1,\"download\":2,\"total\":100,\"expire\":" + (NOW / 1000 + 3600) + "}}");
        assertEquals(VpnAccount.State.READY, account.state);
        assertEquals("https://vvvion.space/api/vpn/" + TOKEN, account.url);
    }

    @Test public void statesMatchDesktop() throws Exception {
        assertEquals(VpnAccount.State.GUEST, parse("{\"state\":\"guest\"}").state);
        assertEquals(VpnAccount.State.NONE, parse("{\"state\":\"none\"}").state);
        assertEquals(VpnAccount.State.UNAVAILABLE, parse("{\"state\":\"unavailable\"}").state);
        assertEquals(VpnAccount.State.UNAVAILABLE, parse("{}").state);
        assertEquals(VpnAccount.State.EXPIRED, parse("{\"state\":\"plan\",\"token\":null,\"active\":false,\"blocked\":false,\"quota\":{}}").state);
        assertEquals(VpnAccount.State.EXPIRED, parse("{\"state\":\"plan\",\"token\":\"" + TOKEN + "\",\"active\":true,\"blocked\":false,"
                + "\"quota\":{\"expire\":" + (NOW / 1000 - 1) + "}}").state);
        assertEquals(VpnAccount.State.BLOCKED, parse("{\"state\":\"plan\",\"token\":\"" + TOKEN + "\",\"active\":true,\"blocked\":true,\"quota\":{}}").state);
        assertEquals(VpnAccount.State.EXHAUSTED, parse("{\"state\":\"plan\",\"token\":\"" + TOKEN + "\",\"active\":true,\"blocked\":false,"
                + "\"quota\":{\"upload\":60,\"download\":40,\"total\":100}}").state);
    }

    @Test public void malformedTokenIsRejected() throws Exception {
        VpnAccount account = parse("{\"state\":\"plan\",\"token\":\"../../x\",\"active\":true,\"blocked\":false,\"quota\":{}}");
        assertEquals(VpnAccount.State.UNAVAILABLE, account.state);
        assertNull(account.url);
    }
}
