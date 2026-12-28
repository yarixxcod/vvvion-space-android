package space.vvvion.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Release490Test {
    @Test fun projectsOpenNatively() {
        assertEquals(ChatPlace.Projects(), chatPlace("https://vvvion.space/projects"))
        assertEquals(ChatPlace.Projects(), chatPlace("https://vvvion.space/artifacts?lang=en"))
        assertNull(chatPlace("https://vvvion.space/projects?web=1"))
        assertNull(chatPlace("https://vvvion.space/forge?project=abcdefgh1"))
    }

    /** Pieces of forty signs every 400 ms: the pace must not repeat their rhythm. */
    @Test fun unevenPiecesAreWrittenEvenly() {
        val pace = Pace()
        var total = 0
        val steps = ArrayList<Int>()
        var before = 0
        for (frame in 0 until 240) {
            if (frame % 24 == 0) total += 40
            val now = pace.step(total, 1 / 60f, false)
            if (frame > 90) steps += now - before
            before = now
        }
        assertTrue("it never stands still: $steps", steps.windowed(6).all { it.sum() > 0 })
        assertTrue("it never jumps: $steps", steps.max() <= 5)
        assertTrue("it is not far behind", total - before < 95)
        var frames = 0
        while (pace.step(total + 3_000, 1 / 60f, true) < total + 3_000) frames++
        assertTrue("the rest does not take long: $frames", frames < 180)
    }

    @Test fun halfWrittenSignsAreNotSeen() {
        assertEquals("Это **важно**", soften("Это **важно"))
        assertEquals("Это важно", soften("Это важно **").trimEnd())
        assertEquals("Это **важно**", soften("Это **важно*"))
        assertEquals("смотри сайт", soften("смотри [сайт](https://vvv"))
        assertEquals("смотри сайт", soften("смотри [сайт"))
        assertEquals("код `x`", soften("код `x"))
        assertEquals("Абзац\n", soften("Абзац\n\n##"))
        assertEquals("Абзац\n", soften("Абзац\n\n```ht"))
        assertEquals("```js\nlet a = '**'", soften("```js\nlet a = '**'"))
        assertEquals("Таблица:\n", soften("Таблица:\n\n| А | Б |\n|---"))
        assertEquals("| А | Б |\n|---|---|\n| 1 | |", soften("| А | Б |\n|---|---|\n| 1 |").replace("  ", " "))
        assertEquals("Корень", soften("Корень \\(x^2"))
        assertEquals("цена 5$ и 6", soften("цена 5$ и 6"))
    }

    /** Written sign by sign, an answer ends as the same blocks as when it is read whole, and what is finished is never read again. */
    @Test fun aGrowingAnswerIsTheSameAnswer() {
        val text = "# План\n\nПервый **абзац**.\n\n- раз\n- два\n\n```js\nconst a = 1\n\nconst b = 2\n```\n\n| А | Б |\n|---|---|\n| 1 | 2 |\n\n$$\nx^2\n\n+1\n$$\n\nКонец."
        val book = GrowingMarkdown()
        for (end in 1..text.length) book.read(text.substring(0, end), true)
        val whole = book.read(text, false)
        assertEquals(parseChatMarkdown(text), whole)
        assertSame(whole[0], book.read("$text Ещё", true)[0])
    }

    @Test fun aHiddenCardIsJumpedOver() {
        val text = "Да\n```vvvion-question\n{}\n```\nещё"
        assertEquals(1, leap(text, 1))
        assertEquals(text.indexOf("\nещё"), leap(text, 8))
        assertEquals(12, leap("```vvvion-ca", 5))
    }

    @Test fun textsOfAnySizeAreCutIntoParts() {
        val text = (1..5_000).joinToString("\n") { "строка $it" } + "\n" + "x".repeat(50_000)
        val parts = textParts(text)
        assertTrue(parts.all { it.length <= 2_500 && it.count { sign -> sign == '\n' } < 24 })
        assertEquals(text.count { it != '\n' }, parts.sumOf { part -> part.count { it != '\n' } })
        assertEquals(listOf(""), textParts(""))
        assertTrue(tame("y".repeat(5_000)).lineSequence().all { it.length <= 600 })
        assertTrue(tame("a\n".repeat(200_000)).length < 61_000)
    }

    @Test fun oldRussianFilesAreRead() {
        val file = File.createTempFile("vvvion", ".txt")
        file.writeBytes("Привет, мир".toByteArray(java.nio.charset.Charset.forName("windows-1251")))
        assertEquals("Привет, мир", readWords(file))
        file.writeText("\uFEFFПривет\r\nмир")
        assertEquals("Привет\nмир", readWords(file))
        file.delete()
        assertEquals("Бетон.md", keptName("Бетон", "document.md"))
        assertEquals("план.docx", keptName("план.docx", "план.docx"))
    }

    @Test fun projectsAreFoundAndKeepTheirFaces() {
        fun work(title: String, kind: String, saved: Boolean = false) = Work(title, title, kind, "", "", "Разговор", 1, 1, saved, false, null, null, "$title.html", null, 1, "")
        val all = listOf(work("Кофейня", "html", true), work("Письмо", "document"))
        assertEquals(listOf("html", "document"), kindsOf(all))
        assertEquals(listOf("Кофейня"), chosenWorks(all, "all", "коф разг", false).map { it.title })
        assertEquals(listOf("Кофейня"), chosenWorks(all, "all", "", true).map { it.title })
        val old = Build("a", "Сайт", 1, true, false, 1, 3, all[0])
        assertSame(all[0], withProgress(listOf(old), listOf(old.copy(step = 2, face = null)))[0].face)
    }
}
