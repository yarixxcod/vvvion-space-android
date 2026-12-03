package space.vvvion.app;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/** Debug visual fixture: no WebView, no account/session, and no API access. */
public final class NativeShellPreviewActivity extends Activity {
    private NativeShellView shell;
    private boolean light;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        light = getIntent().getBooleanExtra("light", false);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        var controller = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(light);
        controller.setAppearanceLightNavigationBars(light);

        FrameLayout safe = new FrameLayout(this);
        safe.setBackgroundColor(light ? 0xFFF4F2EE : 0xFF0C0C0E);
        ViewCompat.setOnApplyWindowInsetsListener(safe, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        shell = new NativeShellView(this, this::navigateFixture, this::finish, light);
        safe.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        setContentView(safe);
        ViewCompat.requestApplyInsets(safe);
        showFixture();
        navigateFixture("services");
    }

    private void showFixture() {
        int fg = light ? VvDialog.L_FG : VvDialog.D_FG;
        int muted = light ? VvDialog.L_MUTED : VvDialog.D_MUTED;
        int line = light ? VvDialog.L_LINE : VvDialog.D_LINE;
        int card = light ? VvDialog.L_CARD : VvDialog.D_CARD;
        int accent = light ? VvDialog.L_ACC : VvDialog.D_ACC;
        int onAccent = light ? VvDialog.L_ACCFG : VvDialog.D_ACCFG;
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPaddingRelative(dp(20), dp(28), dp(20), dp(20));
        TextView preview = text(R.string.ns_preview_badge, 12, onAccent, true);
        preview.setId(R.id.ns_preview_badge);
        preview.setPaddingRelative(dp(12), dp(8), dp(12), dp(8));
        preview.setBackground(surface(accent, 0, 99));
        column.addView(preview, new LinearLayout.LayoutParams(-2, -2));

        TextView title = text(R.string.ns_preview_title, 30, fg, true);
        title.setId(R.id.ns_preview_title);
        ViewCompat.setAccessibilityHeading(title, true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(16);
        column.addView(title, titleParams);

        LinearLayout sample = new LinearLayout(this);
        sample.setOrientation(LinearLayout.VERTICAL);
        sample.setPaddingRelative(dp(16), dp(16), dp(16), dp(16));
        sample.setBackground(surface(card, line, 20));
        sample.addView(text(R.string.ns_preview_event, 18, fg, true));
        TextView detail = text(R.string.ns_preview_detail, 15, muted, false);
        detail.setPadding(0, dp(7), 0, 0);
        sample.addView(detail);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.topMargin = dp(20);
        column.addView(sample, cardParams);
        shell.contentHost().addView(column, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
    }

    private void navigateFixture(String id) {
        int title;
        switch (id) {
            case "chat": title = R.string.ns_nav_chat; break;
            case "feed": title = R.string.ns_nav_feed; break;
            case "play": title = R.string.ns_nav_games; break;
            case "disk": title = R.string.ns_nav_disk; break;
            case "bank": title = R.string.ns_nav_bank; break;
            case "shop": title = R.string.ns_nav_shop; break;
            default: title = R.string.ns_nav_services; break;
        }
        shell.bind(id, getText(title), true);
    }

    private TextView text(int id, int size, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(id);
        t.setTextSize(size);
        t.setTextColor(color);
        if (medium) t.setTypeface(VvDialog.medium());
        return t;
    }

    private GradientDrawable surface(int color, int stroke, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
