package space.vvvion.shell

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class ChatPrototypeContractTest {
    @Test fun graphiteMatchesPrototypeAndTextRemainsLegible() {
        val p = prototypeGraphite
        assertEquals(Color(0xFF0B0B0E), p.canvas)
        assertEquals(Color(0xFF141418), p.panel)
        assertEquals(Color(0xFF1E1E26), p.bubble)
        assertEquals(Color(0xFF8B7CF6), p.accent)
        assertTrue((p.muted.luminance() + .05f) / (p.panel.luminance() + .05f) >= 4.5f)
        assertTrue((p.accent.luminance() + .05f) / (p.accentInk.luminance() + .05f) >= 4.5f)
    }

    @Test fun unsupportedProvidersAreNotGivenAnotherProvidersBrand() {
        assertEquals(R.drawable.chat_provider_deepseek, chatProvider("DeepSeek-4.1 Flash"))
        assertEquals(R.drawable.chat_provider_openai, chatProvider("GPT-5"))
        assertEquals(R.drawable.chat_provider_anthropic, chatProvider("Claude"))
        assertNull(chatProvider("ERNIE"))
    }

    @Test fun progressUsesRealElapsedTimeAndStopsWhenFinished() {
        val started = ChatTurnDisplay("test", 1500)
        assertEquals(2L, started.elapsed(3500))
        assertEquals(0L, started.elapsed(500))
        assertEquals(2L, started.copy(finished = 3500).elapsed(20_000))
    }
}
