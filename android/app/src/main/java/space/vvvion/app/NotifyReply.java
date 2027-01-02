package space.vvvion.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.CookieManager;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import okhttp3.CookieJar;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONException;
import org.json.JSONObject;

/** An answer typed in the notification. It goes only to https://vvvion.space, with the account of this app, and only where the server allows it. */
public final class NotifyReply extends BroadcastReceiver {
    private static final String KEY = "vv_reply", SPEC = "spec", PATH = "/api/mobile/v1/reply";
    static final int MAX_TEXT = 4000;
    private static final Pattern TARGET = Pattern.compile("/messages/[A-Za-z0-9_-]{8,80}|/\\?chat=[A-Za-z0-9-]{8,80}");
    // The system gives a receiver about ten seconds.
    private static final OkHttpClient HTTP = new OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).callTimeout(8, TimeUnit.SECONDS).build();

    static boolean allowed(String url) { return url != null && TARGET.matcher(url).matches(); }

    static Notification.Action action(Context c, NotifySpec s) {
        boolean model = !AppNotifier.CH_MESSAGES.equals(s.channel);
        Intent i = new Intent(c, NotifyReply.class).setData(Uri.fromParts("vv-notify-reply", s.id, null)).putExtra(SPEC, s.toJson());
        // Android writes the typed text into this intent, so it cannot be immutable; it is explicit and stays inside the app.
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        RemoteInput input = new RemoteInput.Builder(KEY).setLabel(c.getString(model ? R.string.notify_ask_hint : R.string.notify_reply_hint)).build();
        Notification.Action.Builder b = new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_at_reply),
            c.getString(R.string.notify_reply), PendingIntent.getBroadcast(c, 0, i, flags)).addRemoteInput(input);
        if (Build.VERSION.SDK_INT >= 24) b.setAllowGeneratedReplies(true);
        if (Build.VERSION.SDK_INT >= 28) b.setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY);
        if (Build.VERSION.SDK_INT >= 31) b.setAuthenticationRequired(true);
        return b.build();
    }

    @Override public void onReceive(Context context, Intent intent) {
        Bundle typed = RemoteInput.getResultsFromIntent(intent);
        CharSequence value = typed == null ? null : typed.getCharSequence(KEY);
        String text = value == null ? "" : value.toString().trim();
        NotifySpec spec;
        try { spec = NotifySpec.fromJson(new JSONObject(String.valueOf(intent.getStringExtra(SPEC)))); } catch (JSONException e) { return; }
        if (!allowed(spec.url)) return;
        Context app = context.getApplicationContext();
        if (text.isEmpty()) { AppNotifier.replied(app, spec, "", null); return; }
        String message = text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                String error = send(app, spec.url, message);
                boolean model = !AppNotifier.CH_MESSAGES.equals(spec.channel);
                AppNotifier.replied(app, spec, message, error != null ? app.getString(R.string.notify_not_sent, error)
                    : app.getString(model ? R.string.notify_thinking : R.string.notify_sent));
                Diag.count(error == null ? "replySent" : "replyFailed");
            } catch (Throwable broken) {   // the notification must not say "sending" for ever
                AppNotifier.replied(app, spec, message, app.getString(R.string.notify_not_sent, app.getString(R.string.notify_no_network)));
            } finally { pending.finish(); }
        }, "vv-reply").start();
    }

    static Request request(String bearer, String url, String text, String lang, String key) throws JSONException {
        return new Request.Builder().url(DesktopQrProtocol.ORIGIN + PATH)
            .header("Authorization", "Bearer " + bearer)
            .header("Accept", "application/json")
            .header("Origin", DesktopQrProtocol.ORIGIN)
            .header("X-VVVion-App", "1")
            .header("X-VVVion-Lang", lang)
            .header("Idempotency-Key", key)
            .post(RequestBody.create(new JSONObject().put("url", url).put("text", text).toString(), MediaType.get("application/json")))
            .build();
    }

    /** @return null when the message is accepted, otherwise the reason for the person. */
    private static String send(Context c, String url, String text) {
        String bearer;
        try { bearer = DesktopQrProtocol.sessionBearer(CookieManager.getInstance().getCookie(DesktopQrProtocol.ORIGIN)); }
        catch (RuntimeException e) { bearer = null; }
        if (bearer == null) return c.getString(R.string.notify_sign_in);
        String lang = c.getSharedPreferences("app", Context.MODE_PRIVATE).getString("appLang", "");   // chosen in the app, otherwise the one of the phone
        if (lang.isEmpty()) lang = ChatKitKt.chatLang();
        try (Response r = HTTP.newCall(request(bearer, url, text, lang, UUID.randomUUID().toString())).execute()) {
            if (r.isSuccessful()) return null;
            if (r.code() == 401) return c.getString(R.string.notify_sign_in);
            try { String said = DesktopQrClient.read(r).optString("message"); if (!said.isEmpty()) return NotifySpec.clip(said, 160); } catch (JSONException ignored) {}
            return "HTTP " + r.code();
        } catch (IOException | JSONException e) { return c.getString(R.string.notify_no_network); }
    }
}
