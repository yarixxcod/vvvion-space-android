package space.vvvion.shell.vpn;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * Links that open VVVion Connect, the same set VVVion Desktop accepts:
 * {@code vvvion://vpn/import?url=<encoded subscription>&name=VVVION}, {@code vvvion://vpn}, and the
 * subscription URL itself ({@code https://vvvion.space/api/vpn/<token>}) opened from another app
 * or tapped on the site. Only the exact VVVion subscription form is accepted.
 */
public final class VpnLinks {
    private VpnLinks() { }

    /** Returns the subscription URL carried by the link, or null. */
    public static String subscription(String link) {
        if (link == null || link.length() > 1024) return null;
        if (VpnProfile.validUrl(link)) return link;
        URI uri;
        try { uri = new URI(link); }
        catch (Exception malformed) { return null; }
        if (!"vvvion".equalsIgnoreCase(uri.getScheme()) || !"vpn".equalsIgnoreCase(uri.getHost())
                || !"/import".equals(uri.getPath()) || uri.getRawQuery() == null) return null;
        String url = null;
        for (String pair : uri.getRawQuery().split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length != 2) continue;
            String key = decode(parts[0]);
            if (!"url".equals(key)) continue;
            if (url != null) return null;   // two url parameters: ambiguous, refuse
            url = decode(parts[1]);
        }
        return VpnProfile.validUrl(url) ? url : null;
    }

    /** vvvion://vpn opens the screen without importing anything. */
    public static boolean opensScreen(String link) {
        if (link == null) return false;
        try {
            URI uri = new URI(link);
            String path = uri.getPath();
            return "vvvion".equalsIgnoreCase(uri.getScheme()) && "vpn".equalsIgnoreCase(uri.getHost())
                    && (path == null || path.isEmpty() || "/".equals(path));
        } catch (Exception malformed) {
            return false;
        }
    }

    private static String decode(String value) {
        try { return URLDecoder.decode(value, StandardCharsets.UTF_8.name()); }
        catch (Exception invalid) { return ""; }
    }
}
