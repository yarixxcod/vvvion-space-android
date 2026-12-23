package space.vvvion.shell.vpn

import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Test
import space.vvvion.shell.ApiFailure

class ConnectFailureTest {
    private fun http(status: Int, code: String) = ApiFailure(status, code, "ignored")

    @Test fun canonicalAndHttpFailuresDoNotBecomeOffline() {
        assertEquals(ConnectFault.CANONICAL, connectFault(http(403,"canonical_required")))
        assertEquals(ConnectFault.CANONICAL, connectFault(http(307,"unexpected_redirect")))
        assertEquals(ConnectFault.LOGIN, connectFault(http(401,"unauthorized")))
        assertEquals(ConnectFault.DENIED, connectFault(http(403,"account_restricted")))
        assertEquals(ConnectFault.SERVER, connectFault(http(503,"unavailable")))
        assertEquals(ConnectFault.RATE_LIMITED, connectFault(http(429,"rate_limited")))
        assertEquals(ConnectFault.UNSUPPORTED, connectFault(http(404,"http_404")))
        assertEquals(ConnectFault.STALE, connectFault(http(409,"session_changed")))
        assertEquals(ConnectFault.INVALID, connectFault(http(200,"bad_content_type")))
    }

    @Test fun networkProblemsStayDistinct() {
        assertEquals(ConnectFault.NETWORK, connectFault(IOException()))
        assertEquals(ConnectFault.TIMEOUT, connectFault(SocketTimeoutException()))
        assertEquals(ConnectFault.SECURE, connectFault(SSLHandshakeException("certificate")))
    }
}
