package space.vvvion.app;

import android.app.Activity;
import android.app.Dialog;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.FrameLayout;

/** Debug builds only: shows the 4.0.5 screens on the CI device without an account. */
public final class UiTestHook extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String op = String.valueOf(getIntent().getStringExtra("op"));
        MainActivity a = MainActivity.inst;
        finish();
        if (a == null) return;
        a.ui.postDelayed(() -> {
            if ("sheet".equals(op)) {
                new AttachSheet(a, true, true, true, new AttachSheet.Host() {
                    @Override public void picked(Uri[] uris) { Log.i("VVAttach", "picked " + uris.length); }
                    @Override public void cancelled() { Log.i("VVAttach", "cancelled"); }
                    @Override public void camera() { Log.i("VVAttach", "camera"); }
                    @Override public void gallery() { Log.i("VVAttach", "gallery"); }
                    @Override public void files() { Log.i("VVAttach", "files"); }
                    @Override public void allowMedia() { Log.i("VVAttach", "allow"); }
                }).show();
            } else if ("frame".equals(op)) {
                Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                FrameLayout f = new FrameLayout(a);
                f.setBackgroundColor(0xFF6A7480);
                f.addView(new QrFrameView(a, true));
                d.setContentView(f);
                d.show();
            } else if ("notice".equals(op)) {
                NotifySpec s = new NotifySpec();
                s.id = "msg:test"; s.channel = "messages"; s.kind = "message"; s.title = "Аня"; s.body = "Привет! Во сколько встречаемся?";
                s.url = "/messages/0f8fad5b-d9cb"; s.reply = true; s.onlyWhenBackground = false;
                Log.i("VVAttach", "notice " + AppNotifier.show(a, s.normalize()));
            }
        }, 300);
    }
}
