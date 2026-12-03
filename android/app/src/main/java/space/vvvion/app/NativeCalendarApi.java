package space.vvvion.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class NativeCalendarApi {
    private static final long MAX_JSON = 2 * 1024 * 1024;
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final Pattern SESSION = Pattern.compile("(?:^|;\\s*)__Host-grok-auth\\.session_token=([^;\\s]+)");
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final OkHttpClient HTTP = new OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(15, TimeUnit.SECONDS).build();

    static final class HttpError extends IOException {
        final int status;
        HttpError(int status) { super("Calendar HTTP " + status); this.status = status; }
    }
    static final class Reply {
        final String json, etag, policy;
        final boolean unchanged;
        Reply(String json, String etag, String policy, boolean unchanged) {
            this.json = json; this.etag = etag; this.policy = policy; this.unchanged = unchanged;
        }
    }

    static String accountScope(String cookie) {
        if (cookie == null || cookie.length() > 16_384) return null;
        java.util.regex.Matcher m = SESSION.matcher(cookie);
        if (!m.find()) return null;
        String signed = m.group(1);
        if (signed.length() > 2048 || m.find()) return null;
        return hash("calendar-v1:" + signed);
    }

    static String hash(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            char[] digits = new char[bytes.length * 2];
            for (int i = 0; i < bytes.length; i++) {
                digits[2 * i] = HEX[(bytes[i] & 255) >>> 4];
                digits[2 * i + 1] = HEX[bytes[i] & 15];
            }
            return new String(digits);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    static HttpUrl url(String path, Map<String, String> query) {
        if (!NativeCalendarContract.endpoint(path)) throw new IllegalArgumentException("Unsupported API path");
        HttpUrl.Builder b = HttpUrl.get(NativeCalendarContract.ORIGIN + path).newBuilder();
        for (Map.Entry<String, String> e : query.entrySet()) b.addQueryParameter(e.getKey(), e.getValue());
        HttpUrl url = b.build();
        if (!NativeUrlPolicy.mayCarryCredentials(url.toString())) throw new IllegalArgumentException("Untrusted API host");
        return url;
    }

    static Request request(HttpUrl url, String method, String json, String cookie, String ua, String etag) throws HttpError {
        if (!NativeUrlPolicy.mayCarryCredentials(url.toString()) || !NativeCalendarContract.endpoint(url.encodedPath())
                || url.fragment() != null) throw new IllegalArgumentException("Untrusted API target");
        if (accountScope(cookie) == null) throw new HttpError(401);
        Request.Builder b = new Request.Builder().url(url).header("Cookie", cookie)
                .header("User-Agent", ua).header("Accept", "application/json")
                .header("Origin", NativeCalendarContract.ORIGIN)
                .header("Referer", NativeCalendarContract.ORIGIN + NativeCalendarContract.WEB);
        switch (method) {
            case "GET":
                if (etag != null) b.header("If-None-Match", etag);
                return b.get().build();
            case "POST": case "PATCH":
                return b.method(method, RequestBody.create(json, JSON)).build();
            case "DELETE": return b.delete().build();
            default: throw new IllegalArgumentException("Unsupported method");
        }
    }

    Reply execute(Request request) throws IOException {
        try (Response response = HTTP.newCall(request).execute()) {
            if (response.code() == 304 && "GET".equals(request.method()) && request.header("If-None-Match") != null) {
                return new Reply(null, response.header("ETag"), response.header("Cache-Control"), true);
            }
            if (!response.isSuccessful()) throw new HttpError(response.code());
            ResponseBody body = response.body();
            if (body == null || body.contentType() == null || !"json".equalsIgnoreCase(body.contentType().subtype())) {
                throw new IOException("Not a calendar JSON response");
            }
            ResponseBody bounded = response.peekBody(MAX_JSON + 1);
            if (bounded.contentLength() > MAX_JSON) throw new IOException("Calendar JSON too large");
            return new Reply(bounded.string(), response.header("ETag"), response.header("Cache-Control"), false);
        }
    }
}
