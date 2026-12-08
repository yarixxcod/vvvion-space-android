package space.vvvion.shell.media

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class NativeMediaContractTest {
    private val site = "https://vvvion.space"
    private val mirror = "https://rus.vvvion.space"
    private val id = "e1994c6a-69a6-42ff-8059-63ab126f8976"
    private val mega = "/api/mega/$id"
    private val disk = "/api/disk/pFK4druTE6THsr4M3tNIJg"

    @Test fun megaUsesOnlyOwnedProxyPath() {
        assertEquals("$mega?proxy=1", nativeMediaPath(mega, site, mega = true))
        assertEquals("$mega?proxy=1", nativeMediaPath("$site$mega?dl=1", site, mega = true))
        assertEquals("$mega?proxy=1", nativeMediaPath("$mirror$mega", mirror, mega = true))
        listOf(
            "$mirror$mega", "https://foreign.example$mega", "//vvvion.space$mega",
            "https://evil@vvvion.space$mega", "https://vvvion.space:443$mega", "http://vvvion.space$mega",
            "$mega?room=1", "$mega?proxy=1&room=1", "$mega#fragment", "/api/mega/%2e%2e/$id",
            "/api/post-file/$id", "/api/mega/$id/metadata",
        ).forEach { assertNull(it, nativeMediaPath(it, site, mega = true)) }
    }

    @Test fun diskDoesNotForwardShareTokens() {
        assertEquals(disk, nativeMediaPath("$site$disk", site, mega = false))
        assertNull(nativeMediaPath("$disk?c=otherUserShareKey", site, mega = false))
        assertNull(nativeMediaPath("$mirror$disk", site, mega = false))
        assertNull(nativeMediaPath(mega, site, mega = false))
    }

    @Test fun filenamesCannotChoosePathOrControlDisplay() {
        assertEquals("notes+1.txt", mediaDispositionName("attachment; filename*=UTF-8''%2Fnotes+1.txt", "fallback"))
        assertEquals("round.pdf", mediaDispositionName("attachment; filename=\"round.pdf\"", "fallback"))
        assertEquals("fallback", safeMediaName("../\\..", "fallback"))
        assertEquals("abc.txt", safeMediaName("ab\u202Ec.txt", "fallback"))
        assertEquals("fallback", mediaDispositionName("attachment; filename*=UTF-8''%Z", "fallback"))
    }

    @Test fun classifiesSafeRasterAndAudioSeparatelyFromTextAndSvg() {
        assertEquals(MediaKind.Image, NativeMediaFile(disk, "hello.png", "image/png").kind)
        assertEquals(MediaKind.Audio, NativeMediaFile(disk, "track.FLAC", "application/octet-stream").kind)
        assertEquals(MediaKind.Text, NativeMediaFile(disk, "page.html", "text/html").kind)
        assertEquals(MediaKind.Other, NativeMediaFile(disk, "drawing.svg", "image/svg+xml").kind)
        assertEquals(MediaKind.Other, NativeMediaFile(disk, "report.docx", "application/octet-stream").kind)
        assertEquals(MediaKind.Pdf, NativeMediaFile(disk, "report.pdf", "application/octet-stream").kind)
    }

    @Test fun streamStopsBeforeWritingExcess() {
        val bytes = ByteArrayOutputStream()
        val out = MediaBoundedOutput(bytes, 4)
        out.write(byteArrayOf(1, 2, 3))
        assertThrows(MediaLimitExceeded::class.java) { out.write(byteArrayOf(4, 5)) }
        out.write(4)
        assertThrows(MediaLimitExceeded::class.java) { out.write(5) }
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), bytes.toByteArray())
    }
}
