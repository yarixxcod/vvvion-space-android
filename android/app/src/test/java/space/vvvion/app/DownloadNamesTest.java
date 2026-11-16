package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class DownloadNamesTest {
    @Test public void sanitizeRemovesPathsAndControlCharacters() {
        assertEquals("passwd", Downloads.sanitize("../../etc/passwd"));
        assertEquals("evil.txt", Downloads.sanitize("C:\\Users\\me\\evil.txt"));
        assertEquals("a_b_c.txt", Downloads.sanitize("a:b*c.txt"));
        assertEquals("hidden", Downloads.sanitize(".hidden"));
        assertEquals("download", Downloads.sanitize("   "));
        assertEquals("download", Downloads.sanitize("////"));
        assertTrue(Downloads.sanitize("x".repeat(400) + ".mp4").length() <= 150);
        assertTrue(Downloads.sanitize("x".repeat(400) + ".mp4").endsWith(".mp4"));
        assertEquals("file_name.txt", Downloads.sanitize("file\u0000name.txt".replace("\u0000", "_")));
    }
    @Test public void contentDispositionNames() {
        assertEquals("отчёт 2026.pdf", Downloads.cdName("attachment; filename*=UTF-8''%D0%BE%D1%82%D1%87%D1%91%D1%82%202026.pdf"));
        assertEquals("a b.zip", Downloads.cdName("attachment; filename=\"a b.zip\""));
        assertEquals("plain.txt", Downloads.cdName("attachment; filename=plain.txt"));
        assertEquals("привет.txt", Downloads.cdName("attachment; filename=\"" + new String("привет.txt".getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.charset.StandardCharsets.ISO_8859_1) + "\""));
        assertEquals("x.bin", Downloads.cdName("attachment; filename*=UTF-8''x.bin; filename=\"ignored.txt\""));
        assertNull(Downloads.cdName("inline"));
        assertNull(Downloads.cdName(null));
    }
    @Test public void percentDecodingKeepsMultibyteCharacters() {
        assertEquals("é€😀", new String(Downloads.pctBytes("%C3%A9%E2%82%AC\uD83D\uDE00"), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("100%", new String(Downloads.pctBytes("100%"), java.nio.charset.StandardCharsets.UTF_8));   // lone % stays
    }
}
