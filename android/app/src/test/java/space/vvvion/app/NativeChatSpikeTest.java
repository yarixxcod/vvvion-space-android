package space.vvvion.app;

import static org.junit.Assert.*;

import java.io.StringReader;
import java.util.List;
import org.junit.Test;

public final class NativeChatSpikeTest {
    @Test public void rendersHeadingListsAndInlineSpans() {
        var doc = NativeChatMarkdown.parse(
            "## Title\n- **bold** _emphasis_ \u0060code\u0060 [link](https://vvvion.space/)\n2. item", true);
        assertFalse(doc.needsWeb());
        assertEquals(NativeChatMarkdown.Kind.HEADING, doc.blocks().get(0).kind());
        var item = doc.blocks().get(1);
        assertEquals("• bold emphasis code link", item.text());
        assertEquals(NativeChatMarkdown.Kind.LIST, item.kind());
        assertEquals(List.of(NativeChatMarkdown.Format.BOLD, NativeChatMarkdown.Format.EMPHASIS,
            NativeChatMarkdown.Format.MONOSPACE, NativeChatMarkdown.Format.LINK),
            item.spans().stream().map(NativeChatMarkdown.Span::type).toList());
        assertEquals("https://vvvion.space/", item.spans().get(3).target());
        assertEquals("2. item", doc.blocks().get(2).text());
    }

    @Test public void codeRemainsPlainAndOpenFenceIsOnlyAllowedDuringStream() {
        String fence = "\u0060\u0060\u0060";
        String contents = "line | other\n<div>$a$</div>";
        var partial = NativeChatMarkdown.parse(fence + "java\n" + contents, false);
        assertFalse(partial.needsWeb());
        assertEquals(NativeChatMarkdown.Kind.CODE, partial.blocks().get(0).kind());
        assertEquals(contents, partial.blocks().get(0).text());
        assertTrue(NativeChatMarkdown.parse(fence + "java\n" + contents, true).needsWeb());
        assertFalse(NativeChatMarkdown.parse(fence + "java\n" + contents + "\n" + fence, true).needsWeb());
        assertTrue(NativeChatMarkdown.parse(fence + "html\n<div/>\n" + fence, true).needsWeb());
        assertTrue(NativeChatMarkdown.parse(fence + "mermaid\nflowchart LR\n" + fence, true).needsWeb());
    }

    @Test public void unsupportedContentRequestsExistingWebChat() {
        assertTrue(NativeChatMarkdown.parse("| A | B |\n| --- | :---: |\n| 1 | 2 |", true).needsWeb());
        assertTrue(NativeChatMarkdown.parse("$$x^2$$", true).needsWeb());
        assertTrue(NativeChatMarkdown.parse("\\(x+1\\)", true).needsWeb());
        assertTrue(NativeChatMarkdown.parse("Equation: $x^2$", true).needsWeb());
        assertTrue(NativeChatMarkdown.parse("[[artifact:123]]", true).needsWeb());
        assertTrue(NativeChatMarkdown.parse("![Image](https://vvvion.space/)", true).needsWeb());
        assertTrue(NativeChatMarkdown.parse("Z".repeat(NativeChatMarkdown.MAX_TEXT + 1), true).needsWeb());
        assertFalse(NativeChatMarkdown.parse("The totals are $20 and $40.", true).needsWeb());
    }

    @Test public void linksCannotUseDeepLinksInNativeRenderer() {
        var doc = NativeChatMarkdown.parse("[one](intent://g) [two](http://vvvion.space/) " +
            "[three](https://user@vvvion.space/) [four](https://vvvion.space/)", true);
        assertFalse(doc.needsWeb());
        assertEquals("one two three four", doc.blocks().get(0).text());
        assertEquals(1, doc.blocks().get(0).spans().size());
        assertFalse(NativeChatMarkdown.safeHttps("javascript:alert(1)"));
    }

    @Test public void consumesCrLfAndUnicodeInOrderWithTerminalDone() throws Exception {
        String sample = ": hi\r\nevent: reason\r\ndata: {\"text\":\"hidden\"}\r\n\r\n" +
            "event: delta\r\ndata: {\"text\":\"Қалай\"}\r\n\r\n" +
            "event: delta\ndata: {\"text\":\"сың? 😺\"}\n\n" +
            "event: done\ndata: {}";
        StringBuilder seen = new StringBuilder();
        assertEquals(NativeChatSse.Result.DONE, NativeChatSse.consume(new StringReader(sample), seen::append));
        assertEquals("Қалайсың? 😺", seen.toString());
    }

    @Test public void malformedEventsAndIncompleteStreamCannotSucceed() throws Exception {
        assertEquals(NativeChatSse.Result.ERROR,
            NativeChatSse.consume(new StringReader("event: delta\ndata: {bad\n\n"), ignored -> fail()));
        assertEquals(NativeChatSse.Result.ERROR,
            NativeChatSse.consume(new StringReader("event: error\ndata: {\"message\":\"not rendered\"}\n\n" +
                "event: done\ndata: {}\n\n"), ignored -> fail()));
        assertEquals(NativeChatSse.Result.ERROR,
            NativeChatSse.consume(new StringReader("event: delta\ndata: {\"text\":\"partial\"}"), ignored -> {}));
        assertEquals(NativeChatSse.Result.NEEDS_WEB,
            NativeChatSse.consume(new StringReader("event: image\ndata: {\"url\":\"https://vvvion.space/\"}\n\n"), ignored -> fail()));
    }

    @Test public void cancellationStopsTheParser() throws Exception {
        String stream = "event: delta\ndata: {\"text\":\"text\"}\n\n";
        assertThrows(InterruptedException.class, () ->
            NativeChatSse.consume(new StringReader(stream), text -> { throw new InterruptedException(); }));
    }
}
