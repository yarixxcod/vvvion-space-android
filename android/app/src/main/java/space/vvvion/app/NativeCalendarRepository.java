package space.vvvion.app;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import okhttp3.HttpUrl;
import org.json.JSONObject;

final class NativeCalendarRepository {
    private final NativeCalendarApi api = new NativeCalendarApi();
    private final NativeCalendarCache cache;
    private final Supplier<String> cookies;

    NativeCalendarRepository(File privateCache, Supplier<String> cookies) {
        this.cache = new NativeCalendarCache(new File(privateCache, "vv_calendar_v1"));
        this.cookies = cookies;
    }

    JSONObject request(String method, String path, Map<String, String> query, JSONObject body,
                       String userAgent, Consumer<JSONObject> freshCache) throws Exception {
        HttpUrl url = NativeCalendarApi.url(path, query);
        boolean read = "GET".equals(method);
        String cookie = cookies.get();
        String scope = NativeCalendarApi.accountScope(cookie);
        cache.keepOnly(scope);
        if (scope == null) throw new NativeCalendarApi.HttpError(401);
        String key = url.toString();
        NativeCalendarCache.Entry current = read ? cache.read(scope, key) : null;
        if (read && current != null && current.fresh(System.currentTimeMillis()) && freshCache != null) {
            verifyAccount(scope);
            freshCache.accept(new JSONObject(current.json));
        }
        try {
            NativeCalendarApi.Reply reply = api.execute(NativeCalendarApi.request(url, method,
                    body == null ? null : body.toString(), cookie, userAgent, current == null ? null : current.etag));
            verifyAccount(scope);
            if (reply.unchanged && current == null) throw new IOException("Calendar revalidation without cache");
            JSONObject parsed = new JSONObject(reply.unchanged ? current.json : reply.json);
            if (read) cache.write(scope, key, current, reply, System.currentTimeMillis());
            else cache.keepOnly(null);
            return parsed;
        } catch (NativeCalendarApi.HttpError failed) {
            if (failed.status == 401 || failed.status == 403) cache.keepOnly(null);
            throw failed;
        }
    }

    private void verifyAccount(String previous) throws NativeCalendarApi.HttpError {
        if (!previous.equals(NativeCalendarApi.accountScope(cookies.get()))) {
            cache.keepOnly(null);
            throw new NativeCalendarApi.HttpError(401);
        }
    }
}
