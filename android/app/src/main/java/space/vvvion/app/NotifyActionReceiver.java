package space.vvvion.app;

import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** 3.0.5: the «Скопировать» button of a notification puts the answer text on the clipboard. Not exported: only our own PendingIntent reaches it. */
public class NotifyActionReceiver extends BroadcastReceiver {
    static final String ACTION_COPY = "space.vvvion.app.NOTIFY_COPY";

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !ACTION_COPY.equals(i.getAction())) return;
        String t = i.getStringExtra("text");
        if (t == null || t.isEmpty() || t.length() > 20000) return;
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return;
            cm.setPrimaryClip(ClipData.newPlainText("VVVion Space", t));
            Toast.makeText(c, "Скопировано", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }
}
