package space.vvvion.app

import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class Release4240Test {
    @Test fun comingBackFromAnErrandNeedsNoCode() {
        assertTrue("left on their own", lockBack(1_000, 0, 3_000, 0))
        assertFalse("sent to a page by the app", lockBack(1_000, 1_000, 60_000, 0))
        assertTrue("too long for an errand", lockBack(1_000, 1_000, 1_000 + ERRAND_MS, 0))
        assertFalse(lockBack(1_000, 0, 50_000, 1)); assertTrue(lockBack(1_000, 0, 62_000, 1))
    }
    private fun rich(raw: String) = buildAnnotatedString { inline(raw, false, ChatPalette.Dark, { }, 0, IntArray(1)) }
    @Test fun oneMarkInsideAnother() {
        val text = rich("**Важно: `код` и *курсив*** и ***оба***, 2 * 3 * 4, snake_case_name, \\*звезда\\*")
        assertEquals("Важно: код и курсив и оба, 2 * 3 * 4, snake_case_name, *звезда*", text.text)
        val bold = text.spanStyles.first { it.item.fontWeight == FontWeight.SemiBold }
        assertEquals("Важно: код и курсив", text.text.substring(bold.start, bold.end))
        assertTrue(text.spanStyles.any { it.item.fontStyle == FontStyle.Italic && text.text.substring(it.start, it.end) == "курсив" })
        assertEquals("a\nb", rich("a<br>b").text)
    }
    @Test fun aFormulaLivesInsideBold() {
        val hidden = prepareMath("**Ответ: ${'$'}x^2${'$'}**")
        assertFalse(rich(hidden).text.contains(MATH_IN))
    }
    @Test fun tablesListsAndQuotes() {
        val table = parseChatMarkdown("| a | b |\n|:-:|--:|\n| 1 |\n| 1 | 2 | 3 |").single() as ChatBlock.Table
        assertEquals("cr", table.align); assertEquals(listOf(listOf("1", ""), listOf("1", "2")), table.rows)
        val code = parseChatMarkdown("1. Шаг\n   ```bash\n   ls\n     -la\n   ```\n2. Два\n   и ещё")
        assertEquals("ls\n  -la", (code[1] as ChatBlock.Code).text); assertEquals("Два\nи ещё", (code[2] as ChatBlock.Item).text)
        assertEquals(listOf<ChatBlock>(ChatBlock.Quote("раз\nдва")), parseChatMarkdown("> раз\n> два"))
        assertEquals("Тема", (parseChatMarkdown("## Тема ##").single() as ChatBlock.Heading).text)
    }
    @Test fun columnsFitTheirWords() {
        val small = columnWidths(listOf(listOf("a", "b"), listOf("1", "2")), 300f)
        assertEquals(300f, small.sum(), .5f)
        val wide = columnWidths(listOf(List(8) { "Название столбца" }), 300f)
        assertTrue(wide.sum() > 300f && wide.all { it <= 240f })
    }
    @Test fun momentsAreAhead() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 31, 15, 10, 30) }.timeInMillis
        val moments = laterMoments(now)
        assertEquals(listOf("hour", "evening", "tomorrow", "monday"), moments.map { it.first })
        assertTrue(moments.all { it.second > now })
        assertEquals(Calendar.MONDAY, Calendar.getInstance().apply { timeInMillis = moments.last().second }.get(Calendar.DAY_OF_WEEK))
        assertEquals("1970-01-01T00:00:00Z", laterStamp(0))
    }
    @Test fun theMapKnowsItsPlaces() {
        for ((lat, lon) in listOf(43.238 to 76.945, -33.86 to 151.2, 0.0 to 0.0, 59.93 to -30.3)) { assertEquals(lat, mapLat(mapY(lat)), 1e-6); assertEquals(lon, mapLon(mapX(lon)), 1e-9) }
    }
}
