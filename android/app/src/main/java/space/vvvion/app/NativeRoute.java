package space.vvvion.app;

import java.net.URI;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class NativeRoute {
    private NativeRoute() {}

    static String tabDestination(String id) {
        if (id == null) return null;
        switch (id) {
            case "chat": case "feed": case "play": case "services":
            case "disk": case "bank": case "shop": return "/?place=" + id;
            case "assistant": return "/";
            default: return null;
        }
    }

    static String selectedTab(String route) {
        try {
            URI u = parse(route);
            if (u == null || !"/".equals(path(u))) return "";
            List<String> values = query(u).get("place");
            if (values == null || values.size() != 1) return values == null ? "chat" : "";
            String id = values.get(0);
            return tabDestination(id) == null ? "" : id;
        } catch (IllegalArgumentException e) { return ""; }
    }

    static boolean calendar(String route) {
        try {
            URI u = parse(route);
            if (u == null || !"/".equals(path(u)) || u.getRawFragment() != null) return false;
            Map<String,List<String>> q = query(u);
            return java.util.Collections.singletonList("services").equals(q.remove("place")) && java.util.Collections.singletonList("calendar").equals(q.remove("svc"))
                    && (q.isEmpty() || q.size() == 1 && q.containsKey("lang") && q.get("lang").size() == 1);
        } catch (IllegalArgumentException e) { return false; }
    }

    /** Compare the requested destination without treating an implicit site language as a failed navigation. */
    static boolean sameDestination(String expected, String observed) {
        try {
            URI a = parse(expected), b = parse(observed);
            if (a == null || b == null || !path(a).equals(path(b))
                    || !java.util.Objects.equals(a.getRawFragment(), b.getRawFragment())) return false;
            Map<String,List<String>> want = query(a), have = query(b);
            if (!want.containsKey("lang")) have.remove("lang");
            return want.equals(have);
        } catch (IllegalArgumentException e) { return false; }
    }

    static String shellUserAgent(String current, boolean enabled) {
        String base = current.replaceAll("(?<!\\S)VVVionShell/[12](?!\\S)", "").trim();
        return enabled ? base + " VVVionShell/2" : base;
    }

    static String shellReportedRoute(String value) {
        try {
            URI path = parse(value);
            return path != null && !path.isAbsolute() ? value : null;
        } catch (IllegalArgumentException invalid) { return null; }
    }

    static boolean negotiated(boolean localFlag, boolean trusted, int version, boolean ack, boolean siteNavVisible) {
        return localFlag && trusted && version == 1 && ack && !siteNavVisible;
    }

    private static URI parse(String value) {
        if (value == null || value.length() > 4096 || value.indexOf('\\') >= 0) return null;
        URI u = URI.create(value);
        if (u.isAbsolute()) return NativeUrlPolicy.isTrusted(value) ? u : null;
        return value.startsWith("/") && !value.startsWith("//") && u.getRawAuthority() == null ? u : null;
    }

    private static String path(URI u) {
        String path = u.getRawPath();
        return path == null || path.isEmpty() ? "/" : path;
    }

    private static Map<String,List<String>> query(URI u) {
        Map<String,List<String>> q = new TreeMap<>();
        if (u.getRawQuery() == null) return q;
        for (String pair : u.getRawQuery().split("&", -1)) {
            int eq = pair.indexOf('=');
            String key = decode(eq < 0 ? pair : pair.substring(0, eq));
            String val = decode(eq < 0 ? "" : pair.substring(eq + 1));
            if (key.isEmpty()) throw new IllegalArgumentException("Empty name");
            q.computeIfAbsent(key, ignored -> new ArrayList<>()).add(val);
        }
        return q;
    }

    private static String decode(String input) {
        try { return URLDecoder.decode(input, "UTF-8"); }
        catch (java.io.UnsupportedEncodingException e) { throw new AssertionError(e); }
    }
}
