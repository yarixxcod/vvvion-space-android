package space.vvvion.app;

import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PersistableBundle;
import android.widget.Toast;

/** 3.0.5: the «Скопировать» button of a notification puts the answer text on the clipboard. Not exported: only our own PendingIntent reaches it. */
public class NotifyActionReceiver extends BroadcastReceiver {
    static final String ACTION_COPY = "space.vvvion.app.NOTIFY_COPY", ACTION_READ = "space.vvvion.app.NOTIFY_READ";

    @Override public void onReceive(Context c, Intent i) {
        if (i != null && ACTION_READ.equals(i.getAction())) { read(c.getApplicationContext(), i.getStringExtra("id"), i.getStringExtra("room")); return; }
        if (i == null || !ACTION_COPY.equals(i.getAction())) return;
        String t = i.getStringExtra("text");
        if (t == null || t.isEmpty() || t.length() > 20000) return;
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return;
            ClipData clip = ClipData.newPlainText(c.getString(R.string.app_name), t);
            if (Build.VERSION.SDK_INT >= 33) {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            cm.setPrimaryClip(clip);
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(c, R.string.notify_copied, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }

    private void read(Context app, String id, String room) {
        if (id == null || room == null) return;
        AppNotifier.cancel(app, id);
        PendingResult wait = goAsync();
        new Thread(() -> { try { GooglePush.read(app, room); Deck.touch(app, Deck.TALKS); } catch (Throwable ignored) {} finally { wait.finish(); } }, "vv-read").start();
    }
}
