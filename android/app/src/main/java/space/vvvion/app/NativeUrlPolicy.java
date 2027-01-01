package space.vvvion.app;

import java.net.URI;
import java.util.Locale;

/**
 * The authenticated native surface (JS bridge, cookies for native requests, native player cookies) belongs exclusively to the canonical
 * HTTPS origin https://vvvion.space. Pure Java (java.net.URI only) so it can be unit-tested on the JVM.
 */
final class NativeUrlPolicy {
    static final String HOST = "vvvion.space";
    private NativeUrlPolicy() {}

    static boolean isTrusted(String value) {
        if (value == null) return false;
        try {
            URI uri = new URI(value);
            return "https".equals(uri.getScheme()) && HOST.equals(uri.getHost())
                && uri.getRawUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443);
        } catch (Exception ignored) { return false; }
    }

    /** A plain-http link to the canonical host is the site itself: it is upgraded to https and opened inside the app (never sent in the clear). */
    static String upgradeHttp(String value) {
        if (value == null) return null;
        try {
            URI uri = new URI(value);
            if ("http".equalsIgnoreCase(uri.getScheme()) && HOST.equalsIgnoreCase(uri.getHost()) && uri.getRawUserInfo() == null
                    && (uri.getPort() == -1 || uri.getPort() == 80)) {
                String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
                return "https://" + HOST + path + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery())
                    + (uri.getRawFragment() == null ? "" : "#" + uri.getRawFragment());
            }
        } catch (Exception ignored) {}
        return value;
    }

    /** Cookies / Authorization may be attached to a native request only for the canonical origin; every redirect hop is re-checked. */
    static boolean mayCarryCredentials(String url) { return isTrusted(url); }

    /** Update / download pages: https, canonical host, no credentials. */
    /** A certificate error matters for the whole screen only when it is the page itself. One of a picture or a frame from elsewhere is just refused. */
    static boolean certificateBreaksPage(String failed, String page) {
        if (failed == null) return true;
        try {
            String host = new URI(failed).getHost();
            if (host == null || HOST.equals(host)) return true;
            return page == null || host.equalsIgnoreCase(new URI(page).getHost());
        } catch (Exception ignored) { return true; }
    }

    static boolean isTrustedDownloadUrl(String value) { return isTrusted(value); }

    /** Browser-style external schemes the app may hand to another app. */
    static boolean isExternalSchemeAllowed(String scheme) {
        if (scheme == null) return false;
        switch (scheme.toLowerCase(Locale.ROOT)) {
            case "https": case "http": case "mailto": case "tel": case "tg": case "intent": return true;
            default: return false;
        }
    }
}
