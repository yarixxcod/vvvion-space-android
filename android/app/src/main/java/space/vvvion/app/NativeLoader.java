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
    private final Line line;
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
        loading.addView(mark, new LinearLayout.LayoutParams(dp(104), dp(104)));
        logo = label(context, 22);
        logo.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        logo.setLetterSpacing(.04f);
        logo.setIncludeFontPadding(false);
        logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        loading.addView(logo, gap(12));
        status = label(context, 13);
        status.setText(R.string.native_loader_progress);
        status.setIncludeFontPadding(false);
        status.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        loading.addView(status, gap(8));
        line = new Line(context);
        line.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(dp(144), dp(3));
        wide.topMargin = dp(16);
        loading.addView(line, wide);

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
        mark.setColors(accent, light ? 0xFF1D6A46 : 0xFF9DCCB6);
        line.setColors(accent, light ? 0xFF1D6A46 : 0xFF9DCCB6, fg);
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

    /** The mark of the site (page-loader.tsx): two orbits around a glowing core. Without motion it stands still. */
    private final class OrbitMark extends View {
        private static final float ROUND = 14_400f; // both orbits come back to the start: 3 turns of 4.8 s and 2 of 7.2 s
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final ValueAnimator phase = ValueAnimator.ofFloat(0f, 1f);
        private Shader halo, core, tail;
        private float turn;
        private int accent, second;

        OrbitMark(Context c) {
            super(c);
            phase.setDuration((long) ROUND);
            phase.setRepeatCount(ValueAnimator.INFINITE);
            phase.setInterpolator(new LinearInterpolator());
            phase.addUpdateListener(a -> { turn = a.getAnimatedFraction(); line.move(turn * ROUND); invalidate(); });
        }

        void setColors(int first, int other) {
            if (accent == first && second == other) return;
            accent = first; second = other;
            prepare();
            invalidate();
        }

        void start() { if (!phase.isStarted()) phase.start(); }

        void stop() {
            if (phase.isStarted()) phase.cancel();
            if (turn != 0f) { turn = 0f; invalidate(); }
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { super.onSizeChanged(w, h, oldW, oldH); prepare(); }

        private void prepare() {
            float x = getWidth() * .5f, y = getHeight() * .5f, half = Math.min(x, y);
            if (half <= 0f) return;
            halo = new RadialGradient(x, y, half, tint(accent, 86), tint(accent, 0), Shader.TileMode.CLAMP);
            float small = half * .22f;
            core = new RadialGradient(x - small * .3f, y - small * .3f, small * 1.5f,
                    new int[] {mix(accent, Color.WHITE, .7f), accent, mix(accent, 0xFF37217A, .38f)}, new float[] {0f, .55f, 1f}, Shader.TileMode.CLAMP);
            tail = new android.graphics.SweepGradient(x, y, new int[] {tint(accent, 0), tint(accent, 255), tint(accent, 0)}, new float[] {0f, .19f, .2f});
        }

        private int tint(int color, int alpha) { return (color & 0x00FFFFFF) | (alpha << 24); }

        private int mix(int a, int b, float part) {
            return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * part), Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * part),
                    Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * part));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (halo == null) return;
            float x = getWidth() * .5f, y = getHeight() * .5f, half = Math.min(x, y), at = turn * ROUND;
            float breath = .5f - .5f * (float) Math.cos(at / 2_880f * 2 * Math.PI);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(accent);
            paint.setShader(halo);
            paint.setAlpha(Math.round(255 * (.5f + .45f * breath)));
            canvas.drawCircle(x, y, half * (.92f + .08f * breath), paint);
            paint.setShader(null);

            float orbit = half * .84f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(half * .022f);
            paint.setColor(tint(accent, 51));
            canvas.drawCircle(x, y, orbit, paint);
            canvas.save();
            canvas.rotate(at / 4_800f * 360f - 90f, x, y);
            box.set(x - orbit, y - orbit, x + orbit, y + orbit);
            paint.setColor(accent);
            paint.setShader(tail);
            paint.setStrokeWidth(half * .042f);
            canvas.drawArc(box, 2f, 66f, false, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            canvas.rotate(68f, x, y);
            canvas.drawCircle(x + orbit, y, half * .06f, paint);
            canvas.restore();

            canvas.save();
            canvas.rotate(-at / 7_200f * 360f - 32f, x, y);
            box.set(x - half * .625f, y - half * .28f, x + half * .625f, y + half * .28f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(half * .024f);
            paint.setColor(tint(second, 107));
            canvas.drawOval(box, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(second);
            canvas.drawCircle(x + half * .625f, y, half * .047f, paint);
            canvas.restore();

            float beat = 1f + .14f * (.5f - .5f * (float) Math.cos(at / 2_057f * 2 * Math.PI));
            paint.setColor(accent);
            paint.setShader(core);
            canvas.drawCircle(x, y, half * .22f * beat, paint);
            paint.setShader(null);
        }
    }

    /** How long the start takes is not known, so the line shows movement and no invented percentage. */
    private final class Line extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int accent, second, base;
        private float at;

        Line(Context c) { super(c); }

        void setColors(int first, int other, int fg) { accent = first; second = other; base = (fg & 0x00FFFFFF) | (23 << 24); invalidate(); }

        void move(float ms) {
            float part = ms % 1_440f / 1_440f;
            at = part < .5f ? 2 * part * part : 1 - 2 * (1 - part) * (1 - part);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight(), long45 = w * .45f, from = -long45 * 1.1f + at * (w + long45 * 1.2f);
            paint.setShader(null);
            paint.setColor(base);
            canvas.drawRoundRect(0, 0, w, h, h / 2, h / 2, paint);
            paint.setShader(new android.graphics.LinearGradient(from, 0, from + long45, 0, new int[] {accent & 0x00FFFFFF, accent, second}, null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(Math.max(0, from), 0, Math.min(w, from + long45), h, h / 2, h / 2, paint);
        }
    }
}
