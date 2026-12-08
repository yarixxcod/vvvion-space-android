package space.vvvion.shell

import kotlinx.coroutines.Job
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class NativeChatRetainerTest {
    @Test fun recreationReusesVerifiedChatAndItsRunningJob() {
        val retained = NativeChatRetainer()
        val initial = retained.verified(NativeApi.MAIN, "user-a")
        val sending = Job()
        initial.job.value = sending
        initial.draft.value = "draft"
        initial.turns.add(NativeTurn("turn-a", "question"))
        val recreated = retained.verified(NativeApi.MAIN, "user-a")
        assertSame(initial, recreated)
        assertEquals("draft", recreated.draft.value)
        assertEquals(1, recreated.turns.size)
        assertTrue(sending.isActive)
        retained.clear()
        assertTrue(sending.isCancelled)
    }

    @Test fun accountSwitchLogoutAndMirrorCancelAndDropPrivateData() {
        val retained = NativeChatRetainer()
        val original = retained.verified(NativeApi.MAIN, "user-a")
        val request = Job()
        original.job.value = request
        original.draft.value = "private"
        val other = retained.verified(NativeApi.MAIN, "user-b")
        assertNotSame(original, other)
        assertTrue(request.isCancelled)
        assertEquals("", original.draft.value)
        val guest = retained.verified(NativeApi.MAIN, null)
        assertNotSame(other, guest)
        assertNotSame(guest, retained.verified(NativeApi.MIRROR, null))
    }

    @Test fun windowThresholdsUseCurrentWidth() {
        assertEquals(NativeWidth.Compact, nativeWindowWidth(599))
        assertEquals(NativeWidth.Medium, nativeWindowWidth(600))
        assertEquals(NativeWidth.Medium, nativeWindowWidth(839))
        assertEquals(NativeWidth.Expanded, nativeWindowWidth(840))
    }

    @Test fun brandedPalettesMeetMinimumTextContrast() {
        fun contrast(fg: Color, bg: Color): Float {
            val a = fg.luminance()
            val b = bg.luminance()
            return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        }
        for (scheme in listOf(midnight, sunrise)) {
            assertTrue(contrast(scheme.onBackground, scheme.background) >= 4.5f)
            for (surface in listOf(scheme.surface, scheme.surfaceContainerLow, scheme.surfaceContainer,
                scheme.surfaceContainerHigh, scheme.surfaceContainerHighest)) {
                assertTrue(contrast(scheme.onSurface, surface) >= 4.5f)
                assertTrue(contrast(scheme.onSurfaceVariant, surface) >= 4.5f)
            }
            assertTrue(contrast(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f)
        }
        assertTrue(contrast(midnight.onBackground, Color.Black) >= 4.5f)
    }
}
