package space.vvvion.app;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import java.util.function.Consumer;

/** Presentational native chrome. It never installs a bridge or decides whether the site consents to this mode. */
final class NativeShellView extends LinearLayout {
    private static final String[] IDS = {"chat", "feed", "play", "services", "disk", "bank", "shop"};
    private static final int[] LABELS = {
            R.string.ns_nav_chat, R.string.ns_nav_feed, R.string.ns_nav_games, R.string.ns_nav_services,
            R.string.ns_nav_disk, R.string.ns_nav_bank, R.string.ns_nav_shop
    };

    private final android.app.Activity activity;
    private final Consumer<String> navigate;
    private final LinearLayout header;
    private final TextView headerTitle;
    private final Glyph backIcon;
    private final FrameLayout backButton;
    private final FrameLayout body;
    private final LinearLayout bottom;
    private final View headerDivider;
    private final View bottomDivider;
    private final NavButton[] tabs = new NavButton[IDS.length];
    private final NavButton more;
    private final HorizontalScrollView scroll;
    private boolean nativeContent;
    private boolean showTabs;
    private boolean titleFallback;
    private boolean light;
    private String selected = "";

    NativeShellView(MainActivity activity, Consumer<String> navigate, Runnable back) {
        this(activity, navigate, back, activity.themeLight);
    }

    NativeShellView(android.app.Activity activity, Consumer<String> navigate, Runnable back, boolean initialLight) {
        super(activity);
        this.activity = activity;
        this.navigate = navigate;
        setOrientation(VERTICAL);

        header = new LinearLayout(activity);
        header.setOrientation(HORIZONTAL);
        header.setBaselineAligned(false);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(56));
        header.setPaddingRelative(dp(4), dp(4), dp(12), dp(4));
        backButton = new FrameLayout(activity);
        backButton.setContentDescription(getResources().getText(R.string.ns_nav_back));
        backIcon = new Glyph("back");
        backButton.addView(backIcon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        buttonAccessibility(backButton);
        backButton.setOnClickListener(view -> back.run());
        header.addView(backButton, new LayoutParams(dp(48), dp(48)));
        headerTitle = new TextView(activity);
        headerTitle.setTypeface(VvDialog.medium());
        headerTitle.setTextSize(19);
        headerTitle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        headerTitle.setMaxLines(2);
        headerTitle.setEllipsize(TextUtils.TruncateAt.END);
        ViewCompat.setAccessibilityHeading(headerTitle, true);
        LayoutParams titleParams = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMarginStart(dp(6));
        header.addView(headerTitle, titleParams);
        addView(header, new LayoutParams(-1, -2));
        headerDivider = new View(activity);
        headerDivider.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(headerDivider, new LayoutParams(-1, 1));

        body = new FrameLayout(activity);
        addView(body, new LayoutParams(-1, 0, 1f));

        bottomDivider = new View(activity);
        bottomDivider.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(bottomDivider, new LayoutParams(-1, 1));
        bottom = new LinearLayout(activity);
        bottom.setOrientation(HORIZONTAL);
        bottom.setBaselineAligned(false);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPaddingRelative(dp(4), dp(4), dp(4), dp(4));
        scroll = new HorizontalScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);
        row.setBaselineAligned(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < IDS.length; i++) {
            String id = IDS[i];
            tabs[i] = new NavButton(id, LABELS[i]);
            tabs[i].setOnClickListener(v -> navigate.accept(id));
            row.addView(tabs[i], new LayoutParams(-2, -1, 1f));
        }
        scroll.addView(row, new FrameLayout.LayoutParams(-2, -2));
        bottom.addView(scroll, new LayoutParams(0, -2, 1f));
        more = new NavButton("more", R.string.ns_nav_more);
        more.setOnClickListener(v -> showMore());
        bottom.addView(more, new LayoutParams(-2, -2));
        addView(bottom, new LayoutParams(-1, -2));

        setTheme(initialLight);
        bind(null, null, false);
    }

    /** Outer Activity already owns system-bar and IME insets; this view does not apply them again. */
    FrameLayout contentHost() { return body; }

    void setTheme(boolean light) {
        this.light = light;
        int surface = light ? VvDialog.L_CARD : VvDialog.D_CARD;
        int line = light ? VvDialog.L_LINE : VvDialog.D_LINE;
        int fg = light ? VvDialog.L_FG : VvDialog.D_FG;
        header.setBackgroundColor(surface);
        bottom.setBackgroundColor(surface);
        headerDivider.setBackgroundColor(line);
        bottomDivider.setBackgroundColor(line);
        headerTitle.setTextColor(fg);
        backIcon.color(fg);
        backButton.setBackground(shape(fg, Color.TRANSPARENT, 16));
        updateTabs(false, false);
    }

    /** An explicit native overlay gets a back/title header even if the web page has not negotiated tabs. */
    void setNativeContent(boolean visible) {
        nativeContent = visible;
        updateVisibility();
    }

    void bind(String routeId, CharSequence title, boolean canShowTabs) {
        String nextId = routeId == null ? "" : routeId;
        boolean animateSelection = showTabs && canShowTabs && !selected.equals(nextId) && motionEnabled();
        selected = nextId;
        titleFallback = title == null || title.length() == 0;
        CharSequence next = titleFallback ? getResources().getText(R.string.ns_nav_title) : title;
        if (!TextUtils.equals(headerTitle.getText(), next)) headerTitle.setText(next);
        boolean revealTabs = !showTabs && canShowTabs;
        showTabs = canShowTabs;
        updateVisibility();
        updateTabs(revealTabs, animateSelection);
    }

    private void updateVisibility() {
        header.setVisibility((nativeContent || showTabs) ? VISIBLE : GONE);
        headerDivider.setVisibility((nativeContent || showTabs) ? VISIBLE : GONE);
        bottom.setVisibility(showTabs ? VISIBLE : GONE);
        bottomDivider.setVisibility(showTabs ? VISIBLE : GONE);
    }

    private void updateTabs(boolean revealTabs, boolean animateSelection) {
        for (int i = 0; i < tabs.length; i++) {
            boolean active = IDS[i].equals(selected);
            boolean changed = tabs[i].isSelected() != active;
            tabs[i].apply(active);
            if (changed && active && animateSelection) tabs[i].enterSelection();
            if ((changed || revealTabs) && active && showTabs) {
                // Initial reveal/rotation/reduced motion is immediate; ordinary tab changes may scroll smoothly.
                final NavButton tab = tabs[i];
                tab.post(() -> {
                    if (tab.isSelected() && scroll.isShown()) {
                        android.graphics.Rect bounds = new android.graphics.Rect();
                        tab.getDrawingRect(bounds);
                        tab.requestRectangleOnScreen(bounds, !animateSelection || !motionEnabled());
                    }
                });
            }
        }
        more.apply(false);
    }

    private boolean motionEnabled() {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return false;
        return activity instanceof MainActivity
                ? ((MainActivity) activity).animationsOn() : !new VvDialog(activity).animationsOff();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw && showTabs) updateTabs(true, false);
    }

    @Override protected void onConfigurationChanged(android.content.res.Configuration next) {
        super.onConfigurationChanged(next);
        backButton.setContentDescription(getResources().getText(R.string.ns_nav_back));
        for (NavButton tab : tabs) tab.refreshLabel();
        more.refreshLabel();
        if (titleFallback) headerTitle.setText(R.string.ns_nav_title);
    }

    private void showMore() {
        if (!showTabs || activity.isFinishing() || VvDialog.showing()) return;
        VvDialog list = new VvDialog(activity).title(getResources().getString(R.string.ns_nav_more));
        for (int i = 0; i < IDS.length; i++) {
            String id = IDS[i];
            list.row(new VvDialog.Row(getResources().getString(LABELS[i]), null, () -> {
                VvDialog.dismissActive();
                navigate.accept(id);
            }));
        }
        list.primary(getResources().getString(R.string.ns_nav_close), null).show();
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private Drawable shape(int foreground, int fill, int radius) {
        int focusColor = fill == Color.TRANSPARENT ? (light ? VvDialog.L_ACC : VvDialog.D_ACC) : foreground;
        GradientDrawable focused = rounded(fill, radius);
        focused.setStroke(dp(2), focusColor);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[0], rounded(fill, radius));
        return new RippleDrawable(ColorStateList.valueOf(0x24000000 | (foreground & 0x00FFFFFF)),
                states, rounded(Color.WHITE, radius));
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private static void buttonAccessibility(View view) {
        view.setFocusable(true);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        view.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
                info.setSelected(host.isSelected());
            }
        });
    }

    private final class NavButton extends LinearLayout {
        private final TextView label;
        private final Glyph glyph;
        private final int labelId;
        private boolean painted;
        private boolean lastLight;

        NavButton(String id, int labelId) {
            super(NativeShellView.this.activity);
            this.labelId = labelId;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setMinimumWidth(dp("more".equals(id) ? 56 : 64));
            setMinimumHeight(dp(56));
            setPaddingRelative(dp(8), dp(5), dp(8), dp(5));
            buttonAccessibility(this);
            glyph = new Glyph(id);
            addView(glyph, new LayoutParams(dp(22), dp(22)));
            label = new TextView(activity);
            label.setTextSize(12);
            label.setGravity(Gravity.CENTER);
            // One weight in all states keeps the strip from jumping as the selection moves.
            label.setTypeface(VvDialog.medium());
            label.setMaxLines(2);
            label.setMaxWidth(dp(128));
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(label, new LayoutParams(-2, -2));
            refreshLabel();
        }

        void refreshLabel() {
            label.setText(labelId);
            setContentDescription(getResources().getText(labelId));
        }

        void apply(boolean active) {
            if (painted && lastLight == light && isSelected() == active) return;
            painted = true;
            lastLight = light;
            setSelected(active);
            glyph.animate().cancel();
            glyph.setTranslationY(0f);
            int normal = light ? VvDialog.L_MUTED : VvDialog.D_MUTED;
            int activeFg = light ? VvDialog.L_ACCFG : VvDialog.D_ACCFG;
            int accent = light ? VvDialog.L_ACC : VvDialog.D_ACC;
            int fg = active ? activeFg : normal;
            glyph.color(fg);
            label.setTextColor(fg);
            setBackground(shape(fg, active ? accent : Color.TRANSPARENT, 16));
        }

        void enterSelection() {
            glyph.setTranslationY(dp(3));
            glyph.animate().translationY(0f).setDuration(170L)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private final class Glyph extends View {
        private final String id;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Glyph(String id) {
            super(NativeShellView.this.activity);
            this.id = id;
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(1.8f);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void color(int color) { paint.setColor(color); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            c.save();
            c.scale(getWidth() / 24f, getHeight() / 24f);
            paint.setStyle(Paint.Style.STROKE);
            switch (id) {
                case "back":
                    if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) { c.translate(24, 0); c.scale(-1, 1); }
                    poly(c, 14, 5, 7, 12, 14, 19);
                    c.drawLine(7, 12, 20, 12, paint);
                    break;
                case "chat":
                    poly(c, 4, 4, 20, 4, 20, 16, 10, 16, 4, 20, 4, 4);
                    c.drawLine(8, 8, 16, 8, paint);
                    c.drawLine(8, 12, 13, 12, paint);
                    break;
                case "feed":
                    c.drawRoundRect(4, 4, 20, 20, 3, 3, paint);
                    c.drawLine(8, 8, 16, 8, paint);
                    c.drawLine(8, 12, 16, 12, paint);
                    c.drawLine(8, 16, 13, 16, paint);
                    break;
                case "play":
                    c.drawRoundRect(3, 7, 21, 17, 4, 4, paint);
                    c.drawLine(7, 12, 11, 12, paint);
                    c.drawLine(9, 10, 9, 14, paint);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(16, 11, 1, paint);
                    c.drawCircle(18, 13, 1, paint);
                    break;
                case "services":
                    c.drawRoundRect(4, 4, 10, 10, 1, 1, paint);
                    c.drawRoundRect(14, 4, 20, 10, 1, 1, paint);
                    c.drawRoundRect(4, 14, 10, 20, 1, 1, paint);
                    c.drawRoundRect(14, 14, 20, 20, 1, 1, paint);
                    break;
                case "disk":
                    poly(c, 4, 19, 4, 5, 10, 5, 12, 8, 20, 8, 20, 19, 4, 19);
                    break;
                case "bank":
                    poly(c, 3, 9, 12, 4, 21, 9, 3, 9);
                    c.drawLine(7, 12, 7, 17, paint);
                    c.drawLine(12, 12, 12, 17, paint);
                    c.drawLine(17, 12, 17, 17, paint);
                    c.drawLine(4, 20, 20, 20, paint);
                    break;
                case "shop":
                    c.drawRoundRect(5, 8, 19, 20, 2, 2, paint);
                    c.drawArc(9, 4, 15, 12, 180, 180, false, paint);
                    break;
                default:
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(5, 12, 1.5f, paint);
                    c.drawCircle(12, 12, 1.5f, paint);
                    c.drawCircle(19, 12, 1.5f, paint);
            }
            c.restore();
        }

        private void poly(Canvas c, float... points) {
            path.reset();
            path.moveTo(points[0], points[1]);
            for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
            c.drawPath(path, paint);
        }
    }
}
