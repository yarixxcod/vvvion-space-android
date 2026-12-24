package space.vvvion.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.StringRes;
import java.util.function.BooleanSupplier;

/** Lightweight replacement for the launch WebView. Uses the same palette as VvDialog. */
final class NativeLoader extends FrameLayout {
    private final float density;
    private final BooleanSupplier motion;
    private final LinearLayout loading;
    private final LinearLayout error;
    private final OrbitMark mark;
    private final TextView logo;
    private final TextView status;
    private final TextView heading;
    private final TextView message;
    private final Button retry;
    private boolean errored;
    private int transition;
    private final Runnable slowHint;

    NativeLoader(Context context, boolean light, BooleanSupplier motion, Runnable onRetry) {
        super(context);
        this.density = getResources().getDisplayMetrics().density;
        this.motion = motion;
        slowHint = this::showSlow;
        setClickable(true); // Don't pass touches through the startup overlay.

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        addView(scroll, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout center = column(context);
        center.setGravity(Gravity.CENTER);
        center.setPaddingRelative(dp(24), dp(24), dp(24), dp(24));
        scroll.addView(center, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        loading = column(context);
        loading.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        loading.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        loading.setContentDescription(context.getString(R.string.native_loader_loading));
        center.addView(loading, row());

        mark = new OrbitMark(context);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        loading.addView(mark, new LinearLayout.LayoutParams(dp(72), dp(72)));
        logo = label(context, 18);
        logo.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        logo.setLetterSpacing(.115f);
        logo.setIncludeFontPadding(false);
        logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        loading.addView(logo, gap(12));
        status = label(context, 13);
        status.setText(R.string.native_loader_progress);
        status.setIncludeFontPadding(false);
        status.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        loading.addView(status, gap(8));

        error = column(context);
        center.addView(error, row());
        heading = label(context, 29);
        heading.setTypeface(VvDialog.medium());
        heading.setText(R.string.native_loader_offline);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        error.addView(heading, gap(0));
        message = label(context, 16);
        message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        error.addView(message, gap(8));
        retry = new Button(context);
        retry.setText(R.string.native_loader_retry);
        retry.setAllCaps(false);
        retry.setMinHeight(dp(48));
        retry.setMinimumHeight(dp(48));
        retry.setMinWidth(dp(96));
        retry.setPaddingRelative(dp(22), dp(8), dp(22), dp(8));
        retry.setTextSize(16);
        retry.setTypeface(VvDialog.medium());
        retry.setOnClickListener(v -> onRetry.run());
        error.addView(retry, gap(18));
        setLight(light);
        showLoading();
    }

    void setLight(boolean light) {
        int fg = light ? VvDialog.L_FG : VvDialog.D_FG;
        int accent = light ? VvDialog.L_ACC : VvDialog.D_ACC;
        setBackgroundColor(light ? VvDialog.L_CARD : MainActivity.BG);
        mark.setAccent(accent);
        logo.setTextColor(fg);
        logo.setText("VVVion");   // the same wordmark as the site's own page loader
        status.setTextColor(light ? VvDialog.L_MUTED : VvDialog.D_MUTED);
        heading.setTextColor(fg);
        message.setTextColor(light ? VvDialog.L_MUTED : VvDialog.D_MUTED);
        retry.setTextColor(light ? VvDialog.L_ACCFG : VvDialog.D_ACCFG);
        retry.setBackground(new RippleDrawable(
                ColorStateList.valueOf(light ? 0x33FFFFFF : 0x2A1B1526),
                rounded(accent), rounded(Color.WHITE)));
    }

    void showLoading() {
        show(false);
    }

    void showError(@StringRes int text) {
        message.setText(text == 0 ? R.string.native_loader_network : text);
        show(true);
    }

    private void show(boolean isError) {
        transition++;
        animate().cancel();
        errored = isError;
        setAlpha(1f);
        setVisibility(VISIBLE);
        error.setVisibility(isError ? VISIBLE : GONE);
        loading.setVisibility(isError ? GONE : VISIBLE);
        removeCallbacks(slowHint);
        if (!isError) {
            status.setText(R.string.native_loader_progress);
            loading.setContentDescription(getContext().getString(R.string.native_loader_loading));
            postDelayed(slowHint, NativeLoaderTiming.SLOW_MS);
        }
        updateMotion();
    }

    private void showSlow() {
        if (errored || getVisibility() != VISIBLE) return;
        status.setText(R.string.native_loader_slow);
        loading.setContentDescription(getContext().getString(R.string.native_loader_slow));
    }

    void hideImmediately() {
        transition++;
        removeCallbacks(slowHint);
        animate().cancel();
        mark.stop();
        setVisibility(GONE);
        setAlpha(1f);
    }

    void fadeOut() {
        if (!motion.getAsBoolean()) {
            hideImmediately();
            return;
        }
        final int expected = ++transition;
        animate().cancel();
        mark.stop();
        animate().alpha(0f).setDuration(180).withEndAction(() -> {
            if (expected == transition) hideImmediately();
        }).start();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateMotion();
    }

    @Override protected void onDetachedFromWindow() {
        transition++;
        removeCallbacks(slowHint);
        animate().cancel();
        mark.stop();
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateMotion();
    }

    private void updateMotion() {
        if (mark == null) return;
        if (!errored && isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE && motion.getAsBoolean()) mark.start();
        else mark.stop();
    }

    private int dp(float value) { return Math.round(value * density); }

    private LinearLayout column(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        return v;
    }

    private TextView label(Context c, float sp) {
        TextView v = new TextView(c);
        v.setGravity(Gravity.CENTER);
        v.setMaxWidth(dp(340));
        v.setTextSize(sp);
        return v;
    }

    private static LinearLayout.LayoutParams row() {
        return new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams gap(int top) {
        LinearLayout.LayoutParams p = row();
        p.topMargin = dp(top);
        return p;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(16));
        return drawable;
    }

    /** Fixed optical bounds in all frames. Only the highlight travels, never the wordmark. */
    private final class OrbitMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF orbit = new RectF();
        private final ValueAnimator phase = ValueAnimator.ofFloat(0f, 1f);
        private Shader halo;
        private float turn;
        private int accent;

        OrbitMark(Context c) {
            super(c);
            phase.setDuration(2350);
            phase.setRepeatCount(ValueAnimator.INFINITE);
            phase.setInterpolator(new LinearInterpolator());
            phase.addUpdateListener(a -> {
                turn = a.getAnimatedFraction();
                invalidate();
            });
        }

        void setAccent(int color) {
            if (accent == color) return;
            accent = color;
            refreshHalo();
            invalidate();
        }

        void start() { if (!phase.isStarted()) phase.start(); }

        void stop() {
            if (phase.isStarted()) phase.cancel();
            if (turn != 0f) {
                turn = 0f;
                invalidate();
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            refreshHalo();
        }

        private void refreshHalo() {
            float x = getWidth() * .5f, y = getHeight() * .5f;
            float radius = Math.min(x, y);
            if (radius <= 0f) return;
            halo = new RadialGradient(x, y, radius, tint(52), tint(0), Shader.TileMode.CLAMP);
            float ring = radius * .72f;
            orbit.set(x - ring, y - ring, x + ring, y + ring);
        }

        private int tint(int alpha) { return (accent & 0x00FFFFFF) | (alpha << 24); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (halo == null) return;
            float x = getWidth() * .5f, y = getHeight() * .5f;
            float half = Math.min(x, y);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(accent);
            paint.setShader(halo);
            canvas.drawCircle(x, y, half, paint);
            paint.setShader(null);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(half * .036f);
            paint.setColor(tint(85));
            canvas.drawOval(orbit, paint);
            paint.setStrokeWidth(half * .032f);
            paint.setColor(tint(100));
            canvas.drawCircle(x, y, half * .46f, paint);

            // Tail follows the tip continuously, including when the cycle wraps at 360°.
            float tip = turn * 360f - 48f;
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(half * .049f);
            paint.setColor(tint(120));
            canvas.drawArc(orbit, tip - 78f, 28f, false, paint);
            paint.setColor(tint(225));
            canvas.drawArc(orbit, tip - 50f, 50f, false, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(accent);
            canvas.drawCircle(x, y, half * .145f, paint);
            double angle = Math.toRadians(tip);
            canvas.drawCircle(x + orbit.width() * .5f * (float) Math.cos(angle),
                    y + orbit.height() * .5f * (float) Math.sin(angle), half * .065f, paint);
        }
    }
}
