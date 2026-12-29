package space.vvvion.app.vpn;

import java.util.Locale;

/** Why the server did not let the traffic through, read from what the engine says about its own errors. */
enum VpnReason {
    NONE, NAME, SILENT, REFUSED, RESET, PASSWORD, CERTIFICATE, REALITY, VERSION;

    static VpnReason of(String line) {
        if (line == null) return NONE;
        String text = line.toLowerCase(Locale.ROOT);
        if (text.contains("reality verification failed")) return REALITY;
        if (text.contains("unrecognized remote") || text.contains("x509:") || text.contains("certificate")) return CERTIFICATE;
        if (text.contains("authentication failed") || text.contains("status code: 40") || text.contains("invalid user") || text.contains("bad request")) return PASSWORD;
        if (text.contains("no such host") || text.contains("lookup ") || text.contains("nxdomain") || text.contains("servfail") || text.contains("empty result")) return NAME;
        if (text.contains("connection refused")) return REFUSED;
        if (text.contains("connection reset") || text.contains("broken pipe")) return RESET;
        if (text.contains("unexpected status") || text.contains("handshake failure") || text.contains("protocol version")) return VERSION;
        if (text.contains("timeout") || text.contains("deadline exceeded") || text.contains("no recent network activity") || text.contains("did not complete")) return SILENT;
        return NONE;
    }

    /** The line itself for a screenshot: no colours, addresses or names of sites. */
    static String shown(String line) {
        if (line == null) return "";
        String clean = line.replaceAll("\u001B\\[[0-9;]*m", "").replaceAll("\\[[0-9]+ [0-9.a-zµ]+\\] ?", "")
                .replaceAll("\\[[0-9A-Fa-f:]{4,}\\]", "[…]")
                .replaceAll("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b", "•.•.•.•")
                .replaceAll("(?i)\\b(?:[a-z0-9_-]+\\.)+[a-z][a-z0-9-]{1,}\\b", "•••").trim();
        return clean.length() > 220 ? clean.substring(0, 220) + "…" : clean;
    }
}
