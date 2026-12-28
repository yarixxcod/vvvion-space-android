package space.vvvion.app.vpn;

import java.net.IDN;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import org.json.JSONArray;

/** Sites the person sends past the VPN, or always through it. A site covers its subdomains. */
final class VpnSites {
    static final int MAX = 200;
    static final String DIRECT = "directSites", PROXIED = "proxySites";
    private VpnSites() { }

    /** "https://www.Example.com/a?b" becomes "example.com"; null when this is not a site. */
    static String clean(String input) { return clean(input, false); }
    /** A word without a dot is a whole zone only when it is written so (".com") or is one people here know. */
    private static final java.util.Set<String> ZONES = java.util.Set.of("ru", "su", "kz", "by", "uz", "kg", "xn--p1ai", "xn--80ao21a");
    private static String clean(String input, boolean saved) {
        if (input == null) return null;
        String value = input.trim().toLowerCase(Locale.ROOT);
        int scheme = value.indexOf("://");
        if (scheme >= 0) value = value.substring(scheme + 3);
        value = value.split("[/?#\\s]", 2)[0];
        int at = value.lastIndexOf('@');
        if (at >= 0) value = value.substring(at + 1);
        int port = value.indexOf(':');
        if (port >= 0) value = value.substring(0, port);
        boolean zone = saved || value.startsWith(".") || value.startsWith("*.");
        while (value.startsWith("*.") || value.startsWith(".")) value = value.substring(value.startsWith("*") ? 2 : 1);
        if (value.startsWith("www.") && value.indexOf('.', 4) > 0) value = value.substring(4);
        try { value = IDN.toASCII(value); } catch (IllegalArgumentException notADomain) { return null; }
        if (value.length() > 253 || value.matches("[0-9.]+")) return null;
        if (value.indexOf('.') < 0 && !zone && !ZONES.contains(value)) return null;
        return value.matches("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)*[a-z](?:[a-z0-9-]{0,61}[a-z0-9])") ? value : null;
    }

    static String shown(String site) {
        try { return IDN.toUnicode(site); } catch (IllegalArgumentException odd) { return site; }
    }

    /** Several sites at once: from a list, a sentence or a column. */
    static List<String> read(String text) {
        LinkedHashSet<String> found = new LinkedHashSet<>();
        for (String part : text.split("[\\s,;]+")) {
            String site = clean(part);
            if (site != null && found.size() < MAX) found.add(site);
        }
        return new ArrayList<>(found);
    }

    static List<String> list(JSONArray saved) {
        LinkedHashSet<String> found = new LinkedHashSet<>();
        for (int i = 0; saved != null && i < saved.length() && found.size() < MAX; i++) {
            String site = clean(saved.optString(i), true);
            if (site != null) found.add(site);
        }
        return new ArrayList<>(found);
    }
}
