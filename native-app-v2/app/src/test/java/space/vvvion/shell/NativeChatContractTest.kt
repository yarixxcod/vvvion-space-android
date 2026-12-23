package space.vvvion.shell

import org.junit.Assert.*
import org.junit.Test

class NativeChatContractTest {
    @Test fun preservesCompletePairsAndCurrentPrompt() {
        val payload = chatPayload(listOf(
            NativeTurn("a", "completed question", "completed answer", true),
            NativeTurn("b", "stopped question", "partial"),
        ), "new question", "catalog-model", "thread-01")
        val messages = payload.getJSONArray("messages")
        assertEquals(3, messages.length())
        assertEquals("completed answer", messages.getJSONObject(1).getString("content"))
        assertEquals("new question", messages.getJSONObject(2).getString("content"))
        assertEquals("user", messages.getJSONObject(2).getString("role"))
        assertEquals("builtin", payload.getString("kind"))
        assertEquals("catalog-model", payload.getString("model"))
        assertEquals("thread-01", payload.getString("chatId"))
        assertTrue(payload.getBoolean("stream"))
    }

    @Test fun diskAccessRequiresAnExplicitChatToolChoice() {
        val defaultTools = chatPayload(emptyList(), "hi", "model", "thread").getJSONObject("agent")
        assertFalse(defaultTools.getBoolean("files"))
        val chosenTools = chatPayload(emptyList(), "look up my file", "model", "thread",
            NativeAgentTools(web = false, image = false, files = true)).getJSONObject("agent")
        assertTrue(chosenTools.getBoolean("files"))
        assertFalse(chosenTools.getBoolean("web"))
        assertFalse(chosenTools.getBoolean("image"))
    }

    @Test fun respectsServerMessageAndTotalSizeBounds() {
        val preview = "𐀀".repeat(12_000)
        val turns = (0..60).map { NativeTurn(it.toString(), "question $it", preview, true) }
        val payload = chatPayload(turns, "new question", "catalog-model", "thread-01")
        assertTrue(payload.getJSONArray("messages").length() <= 32)
        assertTrue(payload.toString().toByteArray(Charsets.UTF_8).size < 320_000)
        assertEquals(preview, payload.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals(31, chatPayload(
            turns.map { it.copy(answer = "ok") }, "again", "model", "thread-01"
        ).getJSONArray("messages").length())
    }

    @Test fun oversizedPriorAnswerNeverPoisonsNextRequest() {
        val turns = listOf(NativeTurn("a", "question", "x".repeat(24_001), true))
        assertEquals(1, chatPayload(turns, "again", "model", "thread-01")
            .getJSONArray("messages").length())
    }
}
