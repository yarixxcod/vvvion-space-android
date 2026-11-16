package space.vvvion.app;

import java.io.ByteArrayInputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public class ByteRangeTest {
    @Test public void validRanges() {
        assertArrayEquals(new long[]{0, 99}, ByteRange.parse("bytes=0-99", 1000));
        assertArrayEquals(new long[]{100, 999}, ByteRange.parse("bytes=100-", 1000));
        assertArrayEquals(new long[]{950, 999}, ByteRange.parse("bytes=-50", 1000));
        assertArrayEquals("end is clamped to the file", new long[]{990, 999}, ByteRange.parse("bytes=990-5000", 1000));
        assertArrayEquals("suffix longer than the file is the whole file", new long[]{0, 999}, ByteRange.parse("bytes=-5000", 1000));
        assertArrayEquals(new long[]{0, 1}, ByteRange.parse(" Bytes=0-1 ", 10));
    }
    @Test public void unsatisfiable() {
        assertSame(ByteRange.UNSATISFIABLE, ByteRange.parse("bytes=1000-", 1000));
        assertSame(ByteRange.UNSATISFIABLE, ByteRange.parse("bytes=999999999-", 1000));
        assertSame(ByteRange.UNSATISFIABLE, ByteRange.parse("bytes=-0", 1000));
        assertSame(ByteRange.UNSATISFIABLE, ByteRange.parse("bytes=-5", 0));
    }
    @Test public void garbageOrMultipleRangesMeanWholeFile() {
        assertNull(ByteRange.parse(null, 10));
        assertNull(ByteRange.parse("", 10));
        assertNull(ByteRange.parse("items=0-1", 10));
        assertNull(ByteRange.parse("bytes=", 10));
        assertNull(ByteRange.parse("bytes=abc-def", 10));
        assertNull(ByteRange.parse("bytes=5-2", 10));
        assertNull(ByteRange.parse("bytes=0-1,4-5", 10));
        assertNull(ByteRange.parse("bytes=-", 10));
        assertNull(ByteRange.parse("bytes=--5", 10));
    }
    @Test public void boundedStreamStopsAtTheRange() throws Exception {
        byte[] src = new byte[100]; for (int i = 0; i < 100; i++) src[i] = (byte) i;
        ByteArrayInputStream in = new ByteArrayInputStream(src);
        assertEquals(10, in.skip(10));
        BundledAssets.Bounded b = new BundledAssets.Bounded(in, 5);
        byte[] out = new byte[50]; int n = 0, r;
        while ((r = b.read(out, n, out.length - n)) > 0) n += r;
        assertEquals(5, n);
        assertEquals(10, out[0]); assertEquals(14, out[4]);
        assertEquals(-1, b.read());
    }
}
