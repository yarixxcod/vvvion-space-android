package space.vvvion.app;

import android.content.Context;
import com.google.firebase.messaging.FirebaseMessaging;

/** Compiled only when app/google-services.json exists. Fetches the FCM token and hands it to the app. */
public final class FcmInit {
    private FcmInit() {}
    public static void init(Context c) {
        try {
            FirebaseMessaging.getInstance().getToken().addOnSuccessListener(t -> PushStore.setToken(c, t));
        } catch (Throwable ignored) {}
    }
    /** After signing out this address must reach nobody. */
    public static void forget(Context c) {
        try { FirebaseMessaging.getInstance().deleteToken(); } catch (Throwable ignored) {}
    }
}
