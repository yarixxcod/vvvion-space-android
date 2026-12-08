package space.vvvion.shell

import org.junit.Assert.*
import org.junit.Test

class NativeChatSessionTest {
    @Test fun sessionRemainsIsolatedAndCloseDropsOwnerData() {
        val first = NativeChatSession()
        val second = NativeChatSession()
        first.draft.value = "private draft"
        first.turns.add(NativeTurn("turn", "private question"))
        assertTrue(second.draft.value.isEmpty())
        assertTrue(second.turns.isEmpty())
        assertNotEquals(first.chatId.value, second.chatId.value)
        first.close()
        assertTrue(first.draft.value.isEmpty())
        assertTrue(first.turns.isEmpty())
    }
}
