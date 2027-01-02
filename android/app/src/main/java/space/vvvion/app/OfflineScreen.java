package space.vvvion.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** "No connection" in the colours of the chosen theme. Never shows Chrome's error page. */
final class OfflineScreen extends FrameLayout {
    private final Runnable onRetry;
    /** What the bars of the system take while this screen is open. */
    int tone = MainActivity.BG;

    OfflineScreen(Context c, Runnable onRetry) {
        super(c);
        this.onRetry = onRetry;
        setId(R.id.native_offline_screen);
        setBackgroundColor(tone);
        setClickable(true);          // swallow touches meant for the page below
        setVisibility(View.GONE);
    }

    /** The theme may have changed since the last time, so the screen is made anew whenever it opens. */
    void wear(VvDialog look) {
        removeAllViews();
        tone = look.card;
        setBackgroundColor(tone);
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(look.dp(32), look.dp(24), look.dp(32), look.dp(24));

        ImageView icon = new ImageView(getContext());
        icon.setImageResource(R.drawable.ic_offline);
        icon.setColorFilter(look.muted);
        col.addView(icon, new LinearLayout.LayoutParams(look.dp(72), look.dp(72)));

        TextView title = look.text(getContext().getString(R.string.offline_title), 20, look.fg, true);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = look.dp(20);
        col.addView(title, tp);

        TextView sub = look.text(getContext().getString(R.string.offline_sub), 15, look.muted, false);
        sub.setGravity(Gravity.CENTER);
        sub.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.topMargin = look.dp(8);
        col.addView(sub, sp);

        View again = look.button(getContext().getString(R.string.offline_retry), true, 16, look.accFg, onRetry);
        again.setId(R.id.native_offline_retry);
        again.setOnClickListener(v -> onRetry.run());   // not a dialog: nothing to close
        again.setMinimumHeight(look.dp(48));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(look.dp(220), -2);
        bp.topMargin = look.dp(28);
        col.addView(again, bp);

        // Large letters on a small phone are scrolled, not cut.
        ScrollView all = new ScrollView(getContext());
        all.setFillViewport(true);
        all.addView(col, new FrameLayout.LayoutParams(-1, -1));
        addView(all, new FrameLayout.LayoutParams(-1, -1));
    }
}
