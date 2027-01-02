package space.vvvion.widgethost;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Binds every widget of the app, draws it and says in the log what went wrong: "WHOST ok|bad name what". */
public class Host extends Activity {
    private static final String TAG = "WHOST";
    private AppWidgetHost host;
    private static void say(boolean ok, String name, String what) { Log.i(TAG, (ok ? "ok " : "bad ") + name + " " + what); }

    @Override public void onCreate(Bundle state) { super.onCreate(state); show(); }
    /** The same running launcher after the app under it has been updated: nothing is started anew. */
    @Override protected void onNewIntent(android.content.Intent next) { super.onNewIntent(next); setIntent(next); say(true, "----", "again in the same process"); show(); }

    private void show() {
        boolean previews = getIntent().getBooleanExtra("previews", false);
        int from = getIntent().getIntExtra("from", 0), to = getIntent().getIntExtra("to", 99), grow = getIntent().getIntExtra("grow", 0);
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout wall = new LinearLayout(this); wall.setOrientation(LinearLayout.VERTICAL); wall.setPadding(0, (int) (48 * dp), 0, 0); wall.setBackgroundColor(0xFF4C6B4F);
        ScrollView all = new ScrollView(this); all.addView(wall); setContentView(all);
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        host = new AppWidgetHost(this, 7) {
            @Override protected AppWidgetHostView onCreateView(Context c, int id, AppWidgetProviderInfo info) {
                final String name = info.provider.getShortClassName();
                return new AppWidgetHostView(c) {
                    @Override protected View getErrorView() { say(false, name, "error view"); return super.getErrorView(); }
                };
            }
        };
        if (getIntent().getBooleanExtra("again", false)) host.startListening(); else { host.deleteHost(); host.startListening(); }
        int at = -1;
        for (AppWidgetProviderInfo info : manager.getInstalledProviders()) {
            if (!"space.vvvion.app".equals(info.provider.getPackageName())) continue;
            at++; if (at < from || at >= to) continue;
            String name = info.provider.getShortClassName();
            int wide = (int) (Math.max(info.minWidth / dp, 110) + 90), tall = (int) (info.minHeight / dp + 24 + grow);
            LinearLayout.LayoutParams box = new LinearLayout.LayoutParams((int) (Math.min(wide, 380) * dp), (int) (tall * dp)); box.setMargins((int) (12 * dp), (int) (8 * dp), 0, 0);
            try {
                say(new java.io.File(info.getActivityInfo().applicationInfo.sourceDir).exists(), name, "apk " + info.getActivityInfo().applicationInfo.sourceDir);
                Context there = createPackageContext(info.provider.getPackageName(), Context.CONTEXT_RESTRICTED);
                Drawable image = info.loadPreviewImage(this, 0);
                say(image != null, name, "preview image " + (image == null ? "none id=" + Integer.toHexString(info.previewImage) : image.getIntrinsicWidth() + "x" + image.getIntrinsicHeight()));
                int layout = android.os.Build.VERSION.SDK_INT >= 31 ? info.previewLayout : 0;
                View shown = null;
                try { new FrameLayout(there).addView(LayoutInflater.from(there).inflate(info.initialLayout, null)); say(true, name, "first layout"); } catch (RuntimeException e) { say(false, name, "first layout " + Log.getStackTraceString(e)); }
                if (layout != 0) try { shown = new android.widget.RemoteViews(there.getPackageName(), layout).apply(this, wall); say(true, name, "preview layout"); } catch (RuntimeException e) { say(false, name, "preview layout " + Log.getStackTraceString(e)); }
                if (previews) {
                    if (shown == null) { ImageView picture = new ImageView(this); picture.setImageDrawable(image); shown = picture; }
                    FrameLayout frame = new FrameLayout(this); frame.addView(shown, new FrameLayout.LayoutParams(-1, -1)); wall.addView(frame, box); continue;
                }
                int have = 0;
                if (getIntent().getBooleanExtra("again", false)) for (int old : host.getAppWidgetIds()) { AppWidgetProviderInfo known = manager.getAppWidgetInfo(old); if (known != null && known.provider.equals(info.provider)) have = old; }
                if (have != 0) { wall.addView(host.createView(getApplicationContext(), have, manager.getAppWidgetInfo(have)), box); say(true, name, "the one placed before"); continue; }
                int id = host.allocateAppWidgetId();
                Bundle size = new Bundle();
                size.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wide); size.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wide); size.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, tall); size.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, tall);
                if (!manager.bindAppWidgetIdIfAllowed(id, info.provider, size)) { say(false, name, "not bound"); continue; }
                AppWidgetHostView view = host.createView(getApplicationContext(), id, info);
                wall.addView(view, box);
                say(true, name, "bound");
            } catch (Exception e) { say(false, name, Log.getStackTraceString(e)); }
        }
        say(at >= 0, "all", "providers " + (at + 1));
    }
    @Override protected void onDestroy() { super.onDestroy(); host.stopListening(); }
}
