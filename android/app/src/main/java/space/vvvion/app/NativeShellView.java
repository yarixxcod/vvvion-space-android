package space.vvvion.app;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import java.util.function.Consumer;

/** Presentational native chrome. It never installs a bridge or decides whether the site consents to this mode. */
final class NativeShellView extends LinearLayout {
    private static final String[] PRIMARY_IDS = {"chat", "feed", "play", "services"};
    private static final int[] PRIMARY_LABELS = {
            R.string.ns_nav_chat, R.string.ns_nav_feed, R.string.ns_nav_games, R.string.ns_nav_services
    };
    private static final int[] PRIMARY_ICONS = {
            R.drawable.ns_ic_chat, R.drawable.ns_ic_feed, R.drawable.ns_ic_play, R.drawable.ns_ic_services
    };
    private static final String[] MORE_IDS = {"disk", "bank", "shop"};
    private static final int[] MORE_LABELS = {R.string.ns_nav_disk, R.string.ns_nav_bank, R.string.ns_nav_shop};

    private final android.app.Activity activity;
    private final Consumer<String> navigate;
    private final LinearLayout header;
    private final TextView headerTitle;
    private final ImageView backIcon;
    private final FrameLayout backButton;
    private final FrameLayout body;
    private final LinearLayout bottom;
    private final View headerDivider;
    private final View bottomDivider;
    private final NavButton[] tabs = new NavButton[PRIMARY_IDS.length];
    private final NavButton more;
    private boolean nativeContent;
    private boolean showTabs;
    private boolean keyboardVisible;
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
        backIcon = icon(R.drawable.ns_ic_back);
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
        for (int i = 0; i < PRIMARY_IDS.length; i++) {
            String id = PRIMARY_IDS[i];
            tabs[i] = new NavButton(PRIMARY_ICONS[i], PRIMARY_LABELS[i]);
            tabs[i].setOnClickListener(v -> navigate.accept(id));
            bottom.addView(tabs[i], new LayoutParams(0, -1, 1f));
        }
        more = new NavButton(R.drawable.ns_ic_more, R.string.ns_nav_more);
        more.setOnClickListener(v -> showMore());
        bottom.addView(more, new LayoutParams(0, -1, 1f));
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
        backIcon.setImageTintList(ColorStateList.valueOf(fg));
        backButton.setBackground(shape(fg, Color.TRANSPARENT, 16));
        updateTabs(false);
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
        showTabs = canShowTabs;
        updateVisibility();
        updateTabs(animateSelection);
    }

    void setKeyboardVisible(boolean visible) {
        if (keyboardVisible == visible) return;
        keyboardVisible = visible;
        updateVisibility();
    }

    private void updateVisibility() {
        header.setVisibility((nativeContent || showTabs) ? VISIBLE : GONE);
        headerDivider.setVisibility((nativeContent || showTabs) ? VISIBLE : GONE);
        int tabVisibility = showTabs && !keyboardVisible ? VISIBLE : GONE;
        bottom.setVisibility(tabVisibility);
        bottomDivider.setVisibility(tabVisibility);
    }

    private void updateTabs(boolean animateSelection) {
        for (int i = 0; i < tabs.length; i++) {
            boolean active = PRIMARY_IDS[i].equals(selected);
            boolean changed = tabs[i].isSelected() != active;
            tabs[i].apply(active);
            if (changed && active && animateSelection) tabs[i].enterSelection();
        }
        int secondary = secondaryIndex();
        boolean changed = more.isSelected() != (secondary >= 0);
        more.apply(secondary >= 0);
        more.setContentDescription(secondary < 0 ? getResources().getText(R.string.ns_nav_more)
                : getResources().getString(R.string.ns_nav_more_current, getResources().getText(MORE_LABELS[secondary])));
        if (changed && secondary >= 0 && animateSelection) more.enterSelection();
    }

    private int secondaryIndex() {
        for (int i = 0; i < MORE_IDS.length; i++) if (MORE_IDS[i].equals(selected)) return i;
        return -1;
    }

    private boolean motionEnabled() {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return false;
        return activity instanceof MainActivity
                ? ((MainActivity) activity).animationsOn() : !new VvDialog(activity).animationsOff();
    }

    @Override protected void onConfigurationChanged(android.content.res.Configuration next) {
        super.onConfigurationChanged(next);
        backButton.setContentDescription(getResources().getText(R.string.ns_nav_back));
        for (NavButton tab : tabs) tab.refreshLabel();
        more.refreshLabel();
        updateTabs(false);
        if (titleFallback) headerTitle.setText(R.string.ns_nav_title);
    }

    private void showMore() {
        if (!showTabs || activity.isFinishing() || VvDialog.showing()) return;
        VvDialog list = new VvDialog(activity).title(getResources().getString(R.string.ns_nav_more));
        for (int i = 0; i < MORE_IDS.length; i++) {
            String id = MORE_IDS[i];
            boolean current = id.equals(selected);
            list.row(new VvDialog.Row(getResources().getString(MORE_LABELS[i]),
                    current ? getResources().getString(R.string.ns_nav_current_section) : null, () -> {
                VvDialog.dismissActive();
                if (!current) navigate.accept(id);
            }, current));
        }
        list.row(new VvDialog.Row(getResources().getString(R.string.native_cal_title),
                null, () -> openShortcut("app:calendar")));
        list.row(new VvDialog.Row(getResources().getString(R.string.settings_title),
                null, () -> openShortcut("app:settings")));
        list.primary(getResources().getString(R.string.ns_nav_close), null).show();
    }

    private void openShortcut(String id) {
        VvDialog.dismissActive();
        // Post so the current dialog finishes dismissing before a shortcut opens another.
        post(() -> navigate.accept(id));
    }

    private ImageView icon(int drawable) {
        ImageView view = new ImageView(activity);
        view.setImageResource(drawable);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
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
        private final ImageView glyph;
        private final int labelId;
        private boolean painted;
        private boolean lastLight;

        NavButton(int drawable, int labelId) {
            super(NativeShellView.this.activity);
            this.labelId = labelId;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setMinimumHeight(dp(56));
            setPaddingRelative(dp(4), dp(5), dp(4), dp(5));
            buttonAccessibility(this);
            glyph = icon(drawable);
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
            glyph.setImageTintList(ColorStateList.valueOf(fg));
            label.setTextColor(fg);
            setBackground(shape(fg, active ? accent : Color.TRANSPARENT, 16));
        }

        void enterSelection() {
            glyph.setTranslationY(dp(3));
            glyph.animate().translationY(0f).setDuration(170L)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

}
