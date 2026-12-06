package space.vvvion.app;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

final class WidgetSession {
    private WidgetSession() {}
    private static final String COOKIE_NAME = "__Host-grok-auth.session_token";

    /** A host-session fingerprint, never the cookie value. Other site cookies cannot make a session. */
    static String fingerprint(String header) {
        if (header == null) return null;
        String token = null;
        for (String part : header.split(";")) {
            String item = part.trim();
            int eq = item.indexOf('=');
            if (eq < 0 || !COOKIE_NAME.equals(item.substring(0, eq))) continue;
            String value = item.substring(eq + 1).trim();
            // Ambiguous duplicate cookies are not a usable session signal.
            if (token != null || value.isEmpty() || "\"\"".equals(value)) return null;
            token = value;
        }
        if (token == null) return null;
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : bytes) hex.append(Character.forDigit((b >>> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) { return null; }
    }

    static boolean matches(String expected, String actual) {
        return expected != null && expected.equals(actual);
    }
}
