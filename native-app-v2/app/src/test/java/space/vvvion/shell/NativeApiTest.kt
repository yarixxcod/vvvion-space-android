package space.vvvion.shell

import org.junit.Assert.*
import org.junit.Test
import java.io.StringReader

class NativeApiTest {
    @Test fun streamEventsIgnoreHeartbeatAndIncompleteReplay() {
        val wire = "\uFEFFretry: 3000\r\n: hello\r\n\r\nid: run.17\r\ndata: {\r\ndata:   \"delta\":\"привет\"\r\ndata: }\r\n\r\n: ping\n\nid: run.18\ndata: {\"done\":true}\n"
        val decoder = SseDecoder(StringReader(wire))
        val frame = decoder.next()!!
        assertEquals("run.17", frame.id)
        assertEquals("привет", frame.chatEvent().delta)
        assertNull(decoder.next())
    }

    @Test fun errorAndFinalFramesKeepSeparateEventState() {
        val decoder = SseDecoder(StringReader("id: r.3\nevent: error\ndata: {\"code\":\"no_model\"}\n\nid: r.4\ndata: {\"done\":true}\n\n"))
        val error = decoder.next()!!
        val done = decoder.next()!!
        assertEquals("no_model", error.chatEvent().code)
        assertEquals("r.3", error.id)
        assertTrue(done.chatEvent().done)
        assertEquals("r.4", done.id)
        assertNull(decoder.next())
    }

    @Test fun mobileAgentEventsPreserveStepsSourcesAndImages() {
        val step = SseFrame("run.4", "step", """{"id":"search","label":"Web search","status":"done"}""").chatEvent()
        assertEquals(ChatToolStep("search", "Web search", "done", null), step.toolStep)
        val sources = SseFrame("run.5", "sources", """{"sources":[
          {"title":"Source","url":"https://example.com/result"},
          {"title":"Invalid","url":"javascript:alert(1)"}
        ]}""").chatEvent()
        assertEquals(listOf(ChatSource("Source", "https://example.com/result")), sources.sources)
        val image = SseFrame("run.6", "image", """{"url":"/api/disk/secureImageId"}""").chatEvent()
        val origin = NativeApi.MAIN
        val result = ChatActivity().update(step, origin).update(sources, origin).update(image, origin)
        assertEquals(origin + "/api/disk/secureImageId", result.image)
        assertEquals(step.toolStep, result.steps["search"])
        assertEquals(sources.sources.single(), result.sources.values.single())
    }

    @Test fun rejectsOversizedStreamEvent() {
        val decoder = SseDecoder(StringReader("data: " + "a".repeat(270_000) + "\n\n"))
        try { decoder.next(); fail("oversized event accepted") }
        catch (e: ApiFailure) { assertEquals("stream_line_too_large", e.code) }
    }

    @Test fun downloadTrustsOnlyExactOriginAndApiPath() {
        assertEquals(NativeApi.MAIN + "/api/files/abc?download=1",
            safeDownloadUrl(NativeApi.MAIN, "/api/files/abc?download=1").toString())
        assertEquals(NativeApi.MIRROR + "/api/disk/files/abc",
            safeDownloadUrl(NativeApi.MIRROR, NativeApi.MIRROR + "/api/disk/files/abc").toString())
        for (bad in listOf("//vvvion.space/api/files", "https://vvvion.space.evil/api/files",
            NativeApi.MIRROR + "/api/files", "/api/../../login", "/api/%2e%2e/login",
            "/api/%252e/login", "/api/files#redirect", "/login", "/api\\files", "/api/a//b")) {
            try { safeDownloadUrl(NativeApi.MAIN, bad); fail("accepted $bad") }
            catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun doesNotAcceptCookiesScopedAcrossDomains() {
        assertTrue(isHostOnlyCookie("guest=abc; HttpOnly; Secure; Path=/"))
        assertFalse(isHostOnlyCookie("guest=abc; DoMaIn=.vvvion.space; Path=/"))
    }
}
