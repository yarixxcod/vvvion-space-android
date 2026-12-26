package space.vvvion.app;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;

/**
 * Compiled only when app/google-services.json exists.
 * Server sends DATA-ONLY high-priority messages: {title, body, url, channel, id, fg} and, since 3.0.5, the optional preview, chat, model, ts, icon, group, actions (JSON array), kind. Without "fg=1", normal alerts are deferred to web UI while the app is open; security alerts are always eligible.
 */
public class PushService extends FirebaseMessagingService {
    @Override public void onNewToken(String token) { PushStore.setToken(this, token); }

    @Override public void onMessageReceived(RemoteMessage m) {
        Diag.init(this);
        Map<String, String> d = m.getData();
        // 4.5.0: a call rings by itself, it is not a message.
        if ("call".equals(d.get("kind")) && d.get("call") != null) {
            String url = d.get("url");
            CallCenter.INSTANCE.pushed(this, d.get("call"), url == null ? "" : url.replace("/messages/", ""), d.get("title") == null ? "" : d.get("title"), d.get("icon"), "1".equals(d.get("video")));
            return;
        }
        if ("call_over".equals(d.get("kind"))) { if (d.get("call") != null) CallCenter.INSTANCE.silence(this, d.get("call")); return; }
        String title = d.get("title"), body = d.get("body");
        if (title == null && m.getNotification() != null) { title = m.getNotification().getTitle(); body = m.getNotification().getBody(); }
        AppNotifier.show(this, NotifySpec.fromMap(d, title, body));
    }
}
