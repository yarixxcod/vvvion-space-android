package space.vvvion.app

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4290Test {
    private val papers = listOf("plain", "warm", "edge", "mesh", "cosmos", "aurora", "ocean", "dusk", "graphite")
    private val night = listOf(Color(0xFF2A1463), Color(0xFF1B2464), Color(0xFF0B4F6C))

    @Test fun wordsOfAThemeCanBeReadOnACardOfTheOtherOne() {
        for (paper in papers) {
            val day = paperPalette(paper, true)
            val inner = day.over(night)
            assertFalse(paper, inner.light)
            for (token in listOf(null, "@fg", "@muted", "@accent")) assertTrue("$paper $token", worst(inkOn(token, day.fg, day, inner, night), night) >= 3.6f)
            val dark = paperPalette(paper, false)
            val paperCard = listOf(Color(0xFFFFF4D6))
            assertTrue(paper, dark.over(paperCard).light)
            assertTrue(paper, worst(inkOn(null, dark.fg, dark, dark.over(paperCard), paperCard), paperCard) >= 3.6f)
        }
    }
    @Test fun aReadableColourOfTheAuthorIsNotTouched() {
        val p = paperPalette("plain", true)
        val red = Color(0xFFB3261E)
        assertEquals(red, readable(red, listOf(p.bg)))
        assertEquals(Color.White, inkOn("#ffffffff", p.fg, p, p.over(night), night))
        assertTrue(worst(readable(Color.White, listOf(p.bg)), listOf(p.bg)) >= 3.6f)
        assertEquals(p, p.over(listOf(p.bg)))
    }
    @Test fun everyPaperHasItsOtherSide() {
        for (paper in papers) for (light in listOf(true, false)) assertEquals(paperPalette(paper, !light), paperPalette(paper, light).other())
    }
    @Test fun theLightOfADayThemeIsNotGrey() {
        for (paper in papers - setOf("graphite")) {
            val wash = paperPalette(paper, true).wash
            assertTrue(paper, maxOf(wash.red, wash.green, wash.blue) > .85f)
        }
        assertEquals(paperPalette("plain", false).accent, paperPalette("plain", false).wash)
    }
    @Test fun onlyTheCertificateOfThePageClosesTheScreen() {
        assertTrue(NativeUrlPolicy.certificateBreaksPage("https://vvvion.space/c/feed", "https://vvvion.space/"))
        assertTrue(NativeUrlPolicy.certificateBreaksPage(null, "https://vvvion.space/"))
        assertTrue(NativeUrlPolicy.certificateBreaksPage("https://pay.example/x", null))
        assertFalse(NativeUrlPolicy.certificateBreaksPage("https://pictures.example/a.png", "https://vvvion.space/"))
    }
    @Test fun aClockMovedBackDoesNotStopTheCheckOfUpdates() {
        val now = 1_800_000_000_000L
        assertTrue(Updater.due(now, 0)); assertFalse(Updater.due(now, now - 1_000)); assertTrue(Updater.due(now, now + 86_400_000)); assertTrue(Updater.due(now, now - Updater.INTERVAL))
    }
}
