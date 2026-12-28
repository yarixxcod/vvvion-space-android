package space.vvvion.app;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;

/**
 * Compiled only when app/google-services.json exists.
 * Server sends DATA-ONLY high-priority messages: {title, body, url, channel, id, fg} and, since 3.0.5, the optional preview, chat, model, ts, icon, group, actions (JSON array), kind. While the app is open they appear on top of it.
 */
public class PushService extends FirebaseMessagingService {
    @Override public void onNewToken(String token) { PushStore.setToken(this, token); }

    @Override public void onMessageReceived(RemoteMessage m) {
        Diag.init(this);
        Map<String, String> d = m.getData();
        String title = d.get("title"), body = d.get("body");
        if (title == null && m.getNotification() != null) { title = m.getNotification().getTitle(); body = m.getNotification().getBody(); }
        Notices.receive(this, d, title, body);
    }
}
