package space.vvvion.app;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fixed desktop QR contract. No navigation or credential storage. */
final class DesktopQrProtocol {
    static final String ORIGIN = "https://vvvion.space";
    static final String SESSION_COOKIE = "__Host-grok-auth.session_token";
    private static final Pattern QUERY = Pattern.compile("code=([A-Za-z0-9_-]{43})");
    private static final Pattern DISPLAY_CODE = Pattern.compile("[0-9]{6}");
    private static final Pattern SIGNED_TOKEN = Pattern.compile("[A-Za-z0-9_~-]+\\.(?:[A-Za-z0-9_+=/-]|%[0-9A-Fa-f]{2})+");

    private DesktopQrProtocol() {}

    static String scan(String raw) {
        if (raw == null || raw.length() > 128) return null;
        try {
            URI uri = new URI(raw);
            if (!"vvvion".equals(uri.getScheme()) || !"desktop-login".equals(uri.getRawAuthority())
                    || !"".equals(uri.getRawPath()) || uri.getRawFragment() != null) return null;
            String query = uri.getRawQuery();
            if (query == null) return null;
            Matcher matcher = QUERY.matcher(query);
            return matcher.matches() ? matcher.group(1) : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static boolean validDisplayCode(String value) {
        return value != null && DISPLAY_CODE.matcher(value).matches();
    }

    /** Use the current signed first-party session credential as the bearer, not a Cookie header. */
    static String sessionBearer(String cookieHeader) {
        if (cookieHeader == null) return null;
        String result = null;
        for (String entry : cookieHeader.split(";")) {
            int equals = entry.indexOf('=');
            if (equals < 0 || !SESSION_COOKIE.equals(entry.substring(0, equals).trim())) continue;
            String token = entry.substring(equals + 1).trim();
            if (result != null || token.length() > 1024 || !SIGNED_TOKEN.matcher(token).matches()) return null;
            result = token;
        }
        return result;
    }

    enum Error {
        SIGN_IN, EXPIRED, RATE_LIMIT, RETRY;

        static Error forHttp(int code) {
            switch (code) {
                case 401: return SIGN_IN;
                case 404: return EXPIRED;
                case 429: return RATE_LIMIT;
                default: return RETRY;
            }
        }
    }
}
