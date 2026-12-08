package space.vvvion.shell

import org.junit.Assert.*
import org.junit.Test

class NativeMarkdownTest {
    @Test fun headingsListsQuotesTablesAndCode() {
        val raw = listOf("# Title", "", "1. First", "- Next", "> Note", "", "A | B", "--- | :---:", "x | y", "",
            "~~~kotlin", "val x = 1", "~~~", "---").joinToString("\n")
        val parsed = parseChatMarkdown(raw)
        assertEquals(ChatBlock.Heading(1, "Title"), parsed[0])
        assertEquals(ChatBlock.Item("1.", "First"), parsed[1])
        assertEquals(ChatBlock.Item("•", "Next"), parsed[2])
        assertEquals(ChatBlock.Quote("Note"), parsed[3])
        assertEquals(ChatBlock.Table(listOf("A", "B"), listOf(listOf("x", "y"))), parsed[4])
        assertEquals(ChatBlock.Code("kotlin", "val x = 1"), parsed[5])
        assertEquals(ChatBlock.Rule, parsed[6])
    }

    @Test fun mathCardsHtmlImagesAreInert() {
        val raw = listOf("\\[", "\\sum x", "\\]", "~~~vvvion-card", "<table>test</table>", "~~~",
            "<script>test()</script>", "![photo](https://example.org/a.png)").joinToString("\n")
        assertTrue(parseChatMarkdown(raw).all { it is ChatBlock.Unformatted })
    }

    @Test fun linksAreExplicitHttpsAndCredentialsAreNotAccepted() {
        assertEquals("https://example.org/a", safeChatUrl("https://example.org/a"))
        listOf("javascript:alert(1)", "file:///etc/passwd", "https://user@example.com", "//example.com",
            "http://example.org", "https://example.org\\foo", "https://example.org/\na").forEach {
            assertNull(it, safeChatUrl(it))
        }
    }

    @Test fun hugeLineCountFallsBackWithoutLosingText() {
        val raw = "x\n".repeat(1501)
        assertEquals(listOf(ChatBlock.Unformatted(raw)), parseChatMarkdown(raw))
    }
}
