package space.vvvion.app;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONException;
import org.json.JSONObject;

/** Native requests send only the first-party bearer header. No cookies, redirects, retries or logging. */
final class DesktopQrClient {
    private static final String ROOT = DesktopQrProtocol.ORIGIN + "/api/auth/desktop-qr/";
    private static final MediaType JSON = MediaType.get("application/json");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(15, TimeUnit.SECONDS).build();
    private static final int MAX_BODY_BYTES = 16 * 1024;

    enum Step { INSPECT, APPROVE }

    static Request request(Step step, String bearer, String code, String displayCode) throws JSONException {
        JSONObject data = new JSONObject().put("code", code);
        if (step == Step.APPROVE) data.put("displayCode", displayCode);
        return new Request.Builder().url(ROOT + (step == Step.INSPECT ? "inspect" : "approve"))
                .header("Authorization", "Bearer " + bearer)
                .header("Accept", "application/json")
                .post(RequestBody.create(data.toString(), JSON))
                .build();
    }

    static Call call(Step step, String bearer, String code, String displayCode) throws JSONException {
        return HTTP.newCall(request(step, bearer, code, displayCode));
    }

    /** Opens the connection while the camera starts, so the first answer comes without a handshake. No account data. */
    static void warm() {
        HTTP.newCall(new Request.Builder().url(DesktopQrProtocol.ORIGIN + "/favicon.ico").head().build()).enqueue(new okhttp3.Callback() {
            @Override public void onFailure(Call call, IOException e) {}
            @Override public void onResponse(Call call, Response response) { response.close(); }
        });
    }

    static JSONObject read(Response response) throws IOException, JSONException {
        ResponseBody max = response.peekBody(MAX_BODY_BYTES + 1L);
        if (max.contentLength() > MAX_BODY_BYTES) throw new IOException("Invalid response length");
        return new JSONObject(max.string());
    }

    private DesktopQrClient() {}
}
