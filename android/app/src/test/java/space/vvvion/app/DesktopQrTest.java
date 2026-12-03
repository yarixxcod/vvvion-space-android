package space.vvvion.app;

import static org.junit.Assert.*;

import okhttp3.Request;
import org.json.JSONObject;
import org.junit.Test;

public class DesktopQrTest {
    private static final String CODE = "A".repeat(40) + "b_-";
    private static final String QR = "vvvion://desktop-login?code=" + CODE;
    private static final String COOKIE = DesktopQrProtocol.SESSION_COOKIE;
    private static final String SIGNED = "validSession123.signed%2Bvalue%3D";

    @Test public void onlyExactDesktopQrUriAccepted() {
        assertEquals(CODE, DesktopQrProtocol.scan(QR));
        for (String raw : new String[] { null, QR + "#", QR + "&code=" + CODE, QR + "&x=1", QR + "&",
                QR.replace("vvvion:", "https:"), QR.replace("desktop-login", "attacker.test"),
                QR.replace("desktop-login", "desktop-login@attacker.test"),
                QR.replace("desktop-login", "user:pass@desktop-login"),
                QR.replace("desktop-login", "desktop-login:443"),
                QR.replace("desktop-login?", "desktop-login/?"),
                QR.replace("desktop-login", "%64esktop-login"),
                QR.replace("?code=", "?%63ode="), QR.replace("A", "%41"),
                QR.replace("b_-", "b_"), QR.replace("b_-", "bb_-"), QR + " ",
                "vvvion://desktop-login", "vvvion:desktop-login?code=" + CODE }) {
            assertNull(raw, DesktopQrProtocol.scan(raw));
        }
    }

    @Test public void cameraDenialNeverPermitsScanningOrApproval() {
        DesktopQrFlow flow = new DesktopQrFlow();
        assertFalse(flow.permissionResult(false));
        assertFalse(flow.permissionResult(true));
        assertFalse(flow.frame(QR));
        assertFalse(flow.approve());
    }

    @Test public void scanningRepeatedFrameAndCancellingNeverApproves() {
        DesktopQrFlow flow = new DesktopQrFlow();
        assertTrue(flow.permissionResult(true));
        assertFalse(flow.frame("https://invalid.example/"));
        assertTrue(flow.frame(QR));
        assertFalse(flow.frame(QR));
        assertFalse(flow.approve());
        assertFalse(flow.inspected("12345"));
        assertTrue(flow.inspected("009876"));
        assertEquals("009876", flow.displayCode());
        flow.cancel();
        assertNull(flow.code());
        assertNull(flow.displayCode());
        assertFalse(flow.approve());
    }

    @Test public void onlyOneConfirmationCanBeInFlight() {
        DesktopQrFlow flow = new DesktopQrFlow();
        assertTrue(flow.permissionResult(true));
        assertTrue(flow.frame(QR));
        assertTrue(flow.inspected("001234"));
        assertTrue(flow.approve());
        assertFalse(flow.approve());
        assertTrue(flow.isApproving());
        assertTrue(flow.retryApprove());
        assertFalse(flow.retryApprove());
        assertTrue(flow.approve());
        flow.resetScanner();
        assertFalse(flow.approve());
        assertTrue(flow.frame(QR));
    }

    @Test public void serverFailuresAreMappedAndRetryDoesNotImplyApproval() {
        assertEquals(DesktopQrProtocol.Error.SIGN_IN, DesktopQrProtocol.Error.forHttp(401));
        assertEquals(DesktopQrProtocol.Error.EXPIRED, DesktopQrProtocol.Error.forHttp(404));
        assertEquals(DesktopQrProtocol.Error.RATE_LIMIT, DesktopQrProtocol.Error.forHttp(429));
        for (int status : new int[] { 0, 302, 500, 503 }) {
            assertEquals(DesktopQrProtocol.Error.RETRY, DesktopQrProtocol.Error.forHttp(status));
        }
    }

    @Test public void pullsOnlySignedSessionCredentialFromProtectedStore() {
        assertEquals(SIGNED, DesktopQrProtocol.sessionBearer("other=123; " + COOKIE + "=" + SIGNED + "; other2=yes"));
        assertNull(DesktopQrProtocol.sessionBearer("other=" + SIGNED));
        assertNull(DesktopQrProtocol.sessionBearer(COOKIE + "=unsigned"));
        assertNull(DesktopQrProtocol.sessionBearer(COOKIE + "=" + SIGNED + "; " + COOKIE + "=" + SIGNED));
        assertNull(DesktopQrProtocol.sessionBearer(COOKIE + "=" + SIGNED + "\r\nOther-header: injected"));
    }

    @Test public void nativeRequestsUseFixedOriginBearerAndMinimalBody() throws Exception {
        for (DesktopQrClient.Step step : DesktopQrClient.Step.values()) {
            boolean inspect = step == DesktopQrClient.Step.INSPECT;
            Request request = DesktopQrClient.request(step, SIGNED, CODE, "001234");
            assertEquals("https://vvvion.space/api/auth/desktop-qr/" + (inspect ? "inspect" : "approve"),
                    request.url().toString());
            assertEquals("POST", request.method());
            assertEquals("Bearer " + SIGNED, request.header("Authorization"));
            assertNull(request.header("Cookie"));
            assertEquals("application/json", request.body().contentType().type() + "/" + request.body().contentType().subtype());
            okio.Buffer buffer = new okio.Buffer();
            request.body().writeTo(buffer);
            JSONObject body = new JSONObject(buffer.readUtf8());
            assertEquals(CODE, body.getString("code"));
            assertEquals(inspect ? 1 : 2, body.length());
            if (!inspect) assertEquals("001234", body.getString("displayCode"));
        }
    }
}
