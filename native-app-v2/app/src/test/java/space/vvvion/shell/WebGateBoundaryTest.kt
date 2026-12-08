package space.vvvion.shell

import org.junit.Assert.*
import org.junit.Test

class WebGateBoundaryTest {
    @Test fun sameCanonicalAndMirrorOriginsAreIsolated() {
        assertTrue(allowedWebGateDestination(NativeApi.MAIN, "https://vvvion.space:443/login"))
        assertTrue(allowedWebGateDestination(NativeApi.MIRROR, "https://rus.vvvion.space/login"))
        assertFalse(allowedWebGateDestination(NativeApi.MAIN, "https://rus.vvvion.space/login"))
        assertFalse(allowedWebGateDestination(NativeApi.MIRROR, "https://vvvion.space/login"))
        assertFalse(allowedWebGateDestination("https://other.example", "https://other.example/login"))
    }

    @Test fun unsupportedDestinationsAreRejected() {
        for (bad in listOf("http://vvvion.space", "https://vvvion.space:8080", "https://vvvion.space.example",
            "https://user@vvvion.space", "file:///tmp/demo", "javascript:alert(1)", "/login", "https://["))
            assertFalse(bad, allowedWebGateDestination(NativeApi.MAIN, bad))
    }
}
