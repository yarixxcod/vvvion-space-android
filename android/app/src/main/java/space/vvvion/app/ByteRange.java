package space.vvvion.app;

/** Parses a single HTTP byte range (RFC 9110). Pure Java. */
final class ByteRange {
    private ByteRange() {}
    /** Returned for a syntactically valid range that lies outside the file (answer 416). */
    static final long[] UNSATISFIABLE = new long[0];

    /** @return null = no usable Range (answer 200 with the whole body); {start, end} inclusive; or {@link #UNSATISFIABLE}. Multiple ranges are ignored (whole body). */
    static long[] parse(String header, long len) {
        if (header == null || len < 0) return null;
        String h = header.trim();
        if (!h.regionMatches(true, 0, "bytes=", 0, 6)) return null;
        String spec = h.substring(6).trim();
        if (spec.isEmpty() || spec.indexOf(',') >= 0) return null;
        int dash = spec.indexOf('-');
        if (dash < 0) return null;
        String a = spec.substring(0, dash).trim(), b = spec.substring(dash + 1).trim();
        try {
            if (a.isEmpty()) {                                  // suffix: last N bytes
                if (b.isEmpty()) return null;
                long n = Long.parseLong(b);
                if (n < 0) return null;
                if (n == 0 || len == 0) return UNSATISFIABLE;
                return new long[]{Math.max(0, len - n), len - 1};
            }
            long s = Long.parseLong(a);
            if (s < 0) return null;
            long e = b.isEmpty() ? Long.MAX_VALUE : Long.parseLong(b);
            if (e < s) return null;                             // malformed: ignore the header
            if (s >= len) return UNSATISFIABLE;
            return new long[]{s, Math.min(e, len - 1)};
        } catch (NumberFormatException x) {
            return null;
        }
    }
}
