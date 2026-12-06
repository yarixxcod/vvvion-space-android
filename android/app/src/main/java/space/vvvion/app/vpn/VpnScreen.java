package space.vvvion.app.vpn;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import space.vvvion.app.R;

/**
 * Full-screen native VVVion Connect screen, drawn over the WebView inside MainActivity.
 *
 * Top to bottom: title, connection card with one large Connect/Disconnect button, notices,
 * server list, subscription (quota, expiry, last update, Update), and a collapsed "More"
 * section with routing, DNS, split tunneling, system VPN settings, diagnostics and licenses.
 *
 * Colours are the site tokens already used by VvDialog (--bg, --elev, --subtle, --line, --fg,
 * --muted, --faint, --accent, --accent-fg) plus --danger and --ok from the site stylesheet; the
 * light variant follows the theme the bridge saves ("app"/"themeLight"), like VvDialog.
 * State comes from VpnSession listeners on the main thread; nothing polls.
 */
public final class VpnScreen {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final int MAX_SKIPPED_ROWS = 8;
    /** VVVion Connect in the site's cabinet, the same page VVVion Desktop opens. */
    public static final String CABINET = "?place=services&svc=vpn";

    /** What the screen needs from the WebView around it. */
    public interface Host {
        /** Asks the loaded vvvion.space page for the account's VVVion Connect status; false when no trusted page is loaded. */
        boolean requestAccount(String challenge);
        /** Opens a vvvion.space path in the app's WebView. */
        void openSite(String path);
    }

    private final ComponentActivity activity;
    private final ActivityResultLauncher<Intent> permission;
    private final VpnStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OnBackPressedCallback back;
    private final VpnSession.Listener stateListener = state -> onState();
    private final VpnSubscription.Listener subscriptionListener = this::onSubscription;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (overlay == null) return;
            updateSubscriptionTimes();
            main.postDelayed(this, 30_000);
        }
    };

    private FrameLayout overlay;
    private Palette colors;
    private JSONObject saved = new JSONObject();
    private VpnProfile profile = new VpnProfile(new ArrayList<>(), new VpnProfile.Quota(null, null, null, null));
    private boolean moreOpen;
    private boolean busy;
    private boolean reconnectPending;
    private String notice;
    private Host host;
    private VpnAccount account;
    private String accountChallenge;
    private long accountAskedAt = -60_000;

    // Views refreshed in place.
    private TextView statusText, statusDetail, actionButton, updatedText, refreshButton;
    private View statusDot;
    private ProgressBar statusSpinner;
    private LinearLayout accountBox, noticeBox, subscriptionBox, moreBox;
    private TextView serverValue, serverPickerButton, moreHeader;
    private Dialog serverPicker;
    private ServerAdapter serverAdapter;
    private TextView serverNoMatches;
    private String serverQuery = "";
    private View serverCard;

    public VpnScreen(ComponentActivity activity) {
        this.activity = activity;
        store = new VpnStore(activity);
        permission = activity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == Activity.RESULT_OK) start();
            else {
                notice = text(R.string.vpn_problem_permission);
                render();
            }
        });
        back = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() { hide(); }
        };
        activity.getOnBackPressedDispatcher().addCallback(activity, back);
    }

    // ---------------------------------------------------------------- public entry points

    public boolean isShowing() { return overlay != null; }

    public void setHost(Host host) { this.host = host; }

    public void show() {
        if (!alive()) return;
        if (overlay == null) {
            colors = Palette.of(activity);
            build();
            VvVpnService.addListener(stateListener);
            VpnSubscription.addListener(subscriptionListener);
            // Registered last so Back closes this screen before the WebView's own handler.
            back.remove();
            activity.getOnBackPressedDispatcher().addCallback(activity, back);
            back.setEnabled(true);
            main.postDelayed(tick, 30_000);
        }
        // The saved copy is shown at once; a copy older than 60 s is refreshed in the background.
        VpnSubscription.refresh(activity, false);
        reload();
        askAccount();
    }

    public void hide() {
        if (overlay == null) return;
        closeServerPicker();
        VvVpnService.removeListener(stateListener);
        VpnSubscription.removeListener(subscriptionListener);
        main.removeCallbacks(tick);
        back.setEnabled(false);
        ViewGroup parent = (ViewGroup) overlay.getParent();
        if (parent != null) parent.removeView(overlay);
        overlay = null;
        notice = null;
    }

    /** Rebuilds the screen after a theme, font scale or orientation change (MainActivity handles them itself). */
    public void onConfigurationChanged() {
        if (overlay == null) return;
        boolean reopenPicker = serverPicker != null;
        String query = serverQuery;
        if (reopenPicker) closeServerPicker();
        int scroll = overlay.getChildCount() > 0 ? overlay.getChildAt(0).getScrollY() : 0;
        ViewGroup parent = (ViewGroup) overlay.getParent();
        if (parent != null) parent.removeView(overlay);
        overlay = null;
        colors = Palette.of(activity);
        build();
        render();
        if (reopenPicker) showServerPicker(query);
        overlay.getChildAt(0).post(() -> { if (overlay != null) overlay.getChildAt(0).scrollTo(0, scroll); });
    }

    public void connect() {
        load(current -> {
            if (!VpnProfile.validUrl(current.optString("url"))) {
                show();
                enterLink();
                return;
            }
            // Every connect also refreshes a copy older than 60 s in the background.
            VpnSubscription.refresh(activity, false);
            Intent intent = VpnService.prepare(activity);
            if (intent == null) start();
            else {
                try { permission.launch(intent); }
                catch (android.content.ActivityNotFoundException unavailable) {
                    notice = text(R.string.vpn_permission_denied);
                    render();
                }
            }
        });
    }

    public void disconnect() {
        reconnectPending = false;
        VvVpnService.disconnect(activity);
    }

    /**
     * Import from the site button, a vvvion://vpn/import deep link or a tapped subscription URL.
     * The subscription is fetched first and the user confirms one native preview («Подключить»),
     * which saves it and connects. When the link is the one already saved, the screen opens and,
     * for the site's own button ({@code oneTap}), connects straight away.
     */
    public boolean requestImport(String url, java.util.function.BooleanSupplier policyCheck, boolean oneTap) {
        if (!alive() || busy || !VpnProfile.validUrl(url)) return false;
        show();
        load(current -> {
            if (!alive()) return;
            if (url.equals(current.optString("url"))) {
                if (oneTap && policyCheck.getAsBoolean() && VvVpnService.state() == VpnSession.State.OFF) connect();
                return;
            }
            if (policyCheck.getAsBoolean()) fetch(url, true, true);
        });
        return true;
    }

    /** Account status from the page (see vv-bridge.js __vvVpnAccount); only the latest challenge, for 26 s. */
    public void onAccount(String challenge, JSONObject response) {
        if (accountChallenge == null || !accountChallenge.equals(challenge)
                || SystemClock.elapsedRealtime() - accountAskedAt > 26_000) return;
        accountChallenge = null;
        account = VpnAccount.parse(response, System.currentTimeMillis());
        renderAccount();
    }

    private void askAccount() {
        long now = SystemClock.elapsedRealtime();
        if (host == null || now - accountAskedAt < 5_000) return;
        byte[] random = new byte[16];
        new java.security.SecureRandom().nextBytes(random);
        StringBuilder hex = new StringBuilder();
        for (byte b : random) hex.append(String.format(java.util.Locale.ROOT, "%02x", b));
        accountAskedAt = now;
        accountChallenge = hex.toString();
        if (!host.requestAccount(accountChallenge)) accountChallenge = null;
    }

    private void openSite(String path) {
        if (host == null) return;
        hide();
        host.openSite(path);
    }

    public void showLicenses() {
        CharSequence[] sources = {"VVVion Space Android · GPL-3.0-or-later", "sing-box v1.14.5",
                "sing-box patch: certificate_sha256 (from 1.15)", "Routing rules · russia-v2ray-rules-dat"};
        String[] urls = {"https://github.com/yarixxcod/vvvion-space-android/tree/feat/vpn",
                "https://github.com/SagerNet/sing-box/tree/a6844a780ba173e189a018d0ac62df67cd50b8e9",
                "https://github.com/yarixxcod/vvvion-space-android/blob/fix/vpn-disconnect-ui/scripts/sing-box-certificate-sha256.py",
                "https://github.com/runetfreedom/russia-v2ray-rules-dat/tree/373e42c9bed681064da09af83977c976f6a85993"};
        dialog().setTitle(R.string.vpn_licenses)
                .setItems(sources, (d, item) -> {
                    try { activity.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(urls[item]))); }
                    catch (android.content.ActivityNotFoundException ignored) { }
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    // ---------------------------------------------------------------- state and data

    private void start() {
        notice = null;
        try { VvVpnService.connect(activity); }
        catch (RuntimeException unavailable) {
            notice = text(R.string.vpn_problem_engine);
            render();
        }
    }

    private void onState() {
        if (reconnectPending && VvVpnService.state() == VpnSession.State.OFF) {
            reconnectPending = false;
            connect();
        }
        renderStatus();
    }

    private void onSubscription(VpnSubscription.Result result) {
        if (overlay == null) return;
        if (result != null && result.change() != null && result.change().selectionReset()) {
            notice = activity.getString(R.string.vpn_selection_reset, result.change().lostLabel());
        }
        reload();
    }

    private void reload() {
        load(current -> {
            saved = current;
            try {
                profile = VpnCache.profile(VpnCache.migrate(current));
            } catch (JSONException malformed) {
                profile = new VpnProfile(new ArrayList<>(), new VpnProfile.Quota(null, null, null, null));
            }
            render();
        });
    }

    private boolean hasLink() { return VpnProfile.validUrl(saved.optString("url")); }

    private String selectedName() {
        String label = VpnCache.selectedLabel(saved);
        return label == null ? text(R.string.vpn_auto) : label;
    }

    // ---------------------------------------------------------------- layout

    private void build() {
        overlay = new FrameLayout(activity);
        overlay.setBackgroundColor(colors.bg);
        overlay.setClickable(true);
        overlay.setFocusable(false);
        overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        overlay.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout center = new FrameLayout(activity);
        scroll.addView(center, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout column = new MaxWidthColumn(activity, dp(640));
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(8), dp(16), dp(24));
        FrameLayout.LayoutParams columnParams = new FrameLayout.LayoutParams(-1, -2);
        columnParams.gravity = Gravity.CENTER_HORIZONTAL;
        center.addView(column, columnParams);

        // Edge-to-edge: keep content out of system bars and the display cutout in any orientation.
        overlay.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left; top = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft(); top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight(); bottom = insets.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                    var cut = insets.getDisplayCutout();
                    left = Math.max(left, cut.getSafeInsetLeft()); top = Math.max(top, cut.getSafeInsetTop());
                    right = Math.max(right, cut.getSafeInsetRight()); bottom = Math.max(bottom, cut.getSafeInsetBottom());
                }
            }
            scroll.setPadding(left, top, right, bottom);
            return insets;
        });

        column.addView(topBar());
        column.addView(statusCard(), blockParams(8));
        accountBox = new LinearLayout(activity);
        accountBox.setOrientation(LinearLayout.VERTICAL);
        column.addView(accountBox, blockParams(0));
        noticeBox = new LinearLayout(activity);
        noticeBox.setOrientation(LinearLayout.VERTICAL);
        column.addView(noticeBox, blockParams(0));
        serverCard = serverCard();
        column.addView(serverCard, blockParams(12));
        subscriptionBox = card();
        column.addView(subscriptionBox, blockParams(12));
        column.addView(moreCard(), blockParams(12));

        ViewGroup root = activity.findViewById(android.R.id.content);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.requestApplyInsets();
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(animationsOff() ? 0 : 160).start();
    }

    private View topBar() {
        LinearLayout bar = row();
        bar.setMinimumHeight(dp(56));
        TextView up = label("\u2190", 22, colors.fg, false);
        up.setGravity(Gravity.CENTER);
        up.setContentDescription(text(R.string.vpn_back));
        up.setOnClickListener(v -> hide());
        clickable(up, 24, true);
        buttonRole(up);
        bar.addView(up, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = label("VVVion Connect", 22, colors.fg, true);
        heading(title);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.leftMargin = dp(8);
        bar.addView(title, titleParams);
        return bar;
    }

    private View statusCard() {
        LinearLayout card = card();
        LinearLayout head = row();
        FrameLayout indicator = new FrameLayout(activity);
        statusDot = new View(activity);
        FrameLayout.LayoutParams dotParams = new FrameLayout.LayoutParams(dp(12), dp(12));
        dotParams.gravity = Gravity.CENTER;
        indicator.addView(statusDot, dotParams);
        statusSpinner = new ProgressBar(activity, null, android.R.attr.progressBarStyleSmall);
        statusSpinner.setIndeterminateTintList(ColorStateList.valueOf(colors.acc));
        indicator.addView(statusSpinner, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        head.addView(indicator, new LinearLayout.LayoutParams(dp(24), dp(24)));
        statusText = label("", 22, colors.fg, true);
        statusText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(0, -2, 1);
        statusParams.leftMargin = dp(10);
        head.addView(statusText, statusParams);
        card.addView(head);
        statusDetail = label("", 15, colors.muted, false);
        statusDetail.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.topMargin = dp(6);
        card.addView(statusDetail, detailParams);
        actionButton = label("", 18, colors.accFg, true);
        actionButton.setGravity(Gravity.CENTER);
        actionButton.setMinHeight(dp(56));
        buttonRole(actionButton);
        actionButton.setPadding(dp(16), dp(14), dp(16), dp(14));
        actionButton.setOnClickListener(v -> {
            if (VpnSession.active(VvVpnService.state())) disconnect();
            else if (!hasLink()) enterLink();
            else connect();
        });
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
        actionParams.topMargin = dp(16);
        card.addView(actionButton, actionParams);
        return card;
    }

    private View serverCard() {
        LinearLayout card = card();
        LinearLayout head = row();
        TextView title = label(text(R.string.vpn_server), 17, colors.fg, true);
        heading(title);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(head);
        serverValue = label("", 15, colors.muted, false);
        card.addView(serverValue, blockParams(4));
        serverPickerButton = outlinedButton(text(R.string.vpn_server_picker), () -> showServerPicker(""));
        card.addView(serverPickerButton, blockParams(10));
        return card;
    }

    private View moreCard() {
        LinearLayout card = card();
        card.setPadding(dp(4), dp(4), dp(4), dp(4));
        moreHeader = label("", 17, colors.fg, true);
        moreHeader.setMinHeight(dp(52));
        moreHeader.setGravity(Gravity.CENTER_VERTICAL);
        moreHeader.setPadding(dp(14), dp(8), dp(14), dp(8));
        clickable(moreHeader, 16, false);
        moreHeader.setOnClickListener(v -> {
            moreOpen = !moreOpen;
            renderMore();
        });
        card.addView(moreHeader, new LinearLayout.LayoutParams(-1, -2));
        moreBox = new LinearLayout(activity);
        moreBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(moreBox, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    // ---------------------------------------------------------------- rendering

    private void render() {
        if (overlay == null) return;
        renderStatus();
        renderAccount();
        renderNotices();
        renderServers();
        renderSubscription();
        renderMore();
    }

    private void renderStatus() {
        if (overlay == null) return;
        VpnSession.State state = VvVpnService.state();
        boolean active = VpnSession.active(state);
        boolean waiting = state == VpnSession.State.STARTING || state == VpnSession.State.RECONNECTING;
        statusText.setText(stateText(state));
        int dot = switch (state) {
            case ON -> colors.ok;
            case ERROR -> colors.danger;
            case STARTING, RECONNECTING -> colors.acc;
            default -> colors.faint;
        };
        statusDot.setBackground(circle(dot));
        statusDot.setVisibility(waiting ? View.GONE : View.VISIBLE);
        statusSpinner.setVisibility(waiting ? View.VISIBLE : View.GONE);

        String detail = switch (state) {
            case ON -> activity.getString(R.string.vpn_connected_to, selectedName());
            case STARTING -> activity.getString(R.string.vpn_connecting_to, selectedName());
            case RECONNECTING -> text(R.string.vpn_reconnecting_detail);
            case ERROR -> {
                String problem = VpnText.problem(activity, VvVpnService.problem());
                yield problem == null ? text(R.string.vpn_problem_engine) : problem;
            }
            default -> hasLink() ? text(R.string.vpn_direct) : text(R.string.vpn_empty_title);
        };
        if (VvVpnService.alwaysOn()) detail += "\n" + text(R.string.vpn_always_on);
        if (VvVpnService.lockdown()) detail += "\n" + text(R.string.vpn_lockdown);
        statusDetail.setText(detail);
        statusDetail.setTextColor(state == VpnSession.State.ERROR ? colors.danger : colors.muted);

        // Disconnect stays available while connecting and reconnecting.
        String action = active ? text(R.string.vpn_disconnect)
                : hasLink() ? text(R.string.vpn_connect) : text(R.string.vpn_import);
        actionButton.setText(action);
        actionButton.setContentDescription(action + ". "
                + text(active ? R.string.vpn_disconnect_hint : R.string.vpn_connect_hint));
        if (active) {
            actionButton.setTextColor(colors.fg);
            GradientDrawable outline = round(colors.subtle, 16);
            outline.setStroke(dp(1), colors.lineStrong);
            actionButton.setBackground(ripple(outline, 16, colors.fg));
        } else {
            actionButton.setTextColor(colors.accFg);
            actionButton.setBackground(ripple(round(colors.acc, 16), 16, colors.accFg));
        }
        if (serverValue != null) serverValue.setText(selectedName());
    }

    private void renderNotices() {
        noticeBox.removeAllViews();
        long now = System.currentTimeMillis();
        String reason = hasLink() ? VpnText.status(activity, profile, now) : null;
        String refresh = hasLink() ? VpnText.refreshError(activity, saved.optString("refreshError")) : null;
        if (notice != null) noticeBox.addView(noticeView(notice, false, null, null), blockParams(12));
        if (reason != null) noticeBox.addView(noticeView(reason, true, null, null), blockParams(12));
        if (refresh != null) {
            boolean revoked = VpnSubscription.REVOKED.equals(saved.optString("refreshError"));
            noticeBox.addView(noticeView(refresh, revoked || reason == null && profile.nodes.isEmpty(),
                    text(R.string.vpn_refresh_now), () -> VpnSubscription.refresh(activity, true)), blockParams(12));
        }
    }

    /** The account signed in on the site, like VVVion Desktop's account panel: one tap to use its subscription. */
    private void renderAccount() {
        if (accountBox == null) return;
        accountBox.removeAllViews();
        if (account == null) return;
        String savedUrl = saved.optString("url");
        String message;
        String action = text(R.string.vpn_open_cabinet);
        Runnable run = () -> openSite(CABINET);
        boolean danger = false;
        switch (account.state) {
            case READY -> {
                if (account.url.equals(savedUrl)) return;
                message = text(hasLink() ? R.string.vpn_account_new_link : R.string.vpn_account_ready);
                action = text(hasLink() ? R.string.vpn_account_replace : R.string.vpn_account_use);
                String url = account.url;
                run = () -> fetch(url, true, true);
            }
            case EXPIRED -> { message = text(R.string.vpn_account_expired); danger = true; }
            case BLOCKED -> { message = text(R.string.vpn_account_blocked); danger = true; }
            case EXHAUSTED -> { message = text(R.string.vpn_account_exhausted); danger = true; }
            case NONE -> {
                if (hasLink()) return;
                message = text(R.string.vpn_account_none);
            }
            case GUEST -> {
                if (hasLink()) return;
                message = text(R.string.vpn_account_guest);
                action = text(R.string.vpn_open_site);
                run = () -> openSite("");
            }
            default -> { return; }
        }
        boolean siteAction = account.state != VpnAccount.State.READY;
        if (host == null && siteAction) { action = null; run = null; }
        accountBox.addView(noticeView(message, danger, action, run), blockParams(12));
    }

    private View noticeView(String message, boolean danger, String actionLabel, Runnable action) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = round(colors.subtle, 16);
        bg.setStroke(dp(1), danger ? colors.danger : colors.line);
        box.setBackground(bg);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView body = label(message, 15, danger ? colors.danger : colors.fg, false);
        body.setLineSpacing(0, 1.15f);
        body.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(body);
        if (actionLabel != null) {
            TextView button = textButton(actionLabel, action);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.topMargin = dp(4);
            params.gravity = Gravity.START;
            box.addView(button, params);
        }
        return box;
    }

    private void renderServers() {
        serverValue.setText(selectedName());
        serverCard.setVisibility(hasLink() ? View.VISIBLE : View.GONE);
        if (!hasLink()) {
            closeServerPicker();
            return;
        }
        if (profile.nodes.isEmpty()) {
            String reason = VpnText.status(activity, profile, System.currentTimeMillis());
            serverValue.setText(reason == null ? text(R.string.vpn_status_empty) : reason);
        }
        serverPickerButton.setVisibility(!profile.nodes.isEmpty() || !profile.skipped.isEmpty() ? View.VISIBLE : View.GONE);
        updateServerRows();
    }

    /** Servers scroll inside a bounded sheet, not an unbounded list inside the screen's ScrollView. */
    private void showServerPicker(String query) {
        if (!alive() || !hasLink() || serverPicker != null) return;
        LinearLayout body = sheetContent(R.string.vpn_server_picker);
        int height = overlay.getHeight();
        if (height <= 0) height = activity.getResources().getDisplayMetrics().heightPixels;
        int sheetHeight = Math.min(dp(620), height * 3 / 4);

        EditText search = sheetInput();
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setHint(R.string.vpn_server_search);
        search.setText(query);
        body.addView(search, blockParams(8));
        serverQuery = query;

        serverNoMatches = label(text(R.string.vpn_server_no_matches), 15, colors.muted, false);
        serverNoMatches.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(serverNoMatches, blockParams(8));

        RecyclerView list = new RecyclerView(activity);
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setItemAnimator(null);
        serverAdapter = new ServerAdapter();
        list.setAdapter(serverAdapter);
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView cancel = outlinedButton(text(android.R.string.cancel), this::closeServerPicker);
        body.addView(cancel, blockParams(8));
        Dialog picker = showSheet(body, sheetHeight);
        serverPicker = picker;
        picker.setOnDismissListener(ignored -> {
            if (serverPicker == picker) {
                serverPicker = null;
                serverAdapter = null;
                serverNoMatches = null;
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                if (serverPicker != picker) return;
                serverQuery = value.toString();
                updateServerRows();
                list.scrollToPosition(0);
            }
            @Override public void afterTextChanged(Editable value) { }
        });
        updateServerRows();
    }

    private void closeServerPicker() {
        Dialog picker = serverPicker;
        serverPicker = null;
        serverAdapter = null;
        serverNoMatches = null;
        if (picker != null) picker.dismiss();
    }

    private record ServerItem(String key, String title, String detail, int index, boolean selected,
                              boolean heading, VpnProfile.Node node) {}
    private static final int NO_SERVER_ACTION = -2;

    private boolean serverMatches(String query, String title, String detail) {
        return query.isEmpty() || (title + " " + detail).toLowerCase(Locale.ROOT).contains(query);
    }

    private void updateServerRows() {
        if (serverAdapter == null) return;
        String query = serverQuery.trim().toLowerCase(Locale.ROOT);
        ArrayList<ServerItem> rows = new ArrayList<>();
        int selected = saved.optInt("selected", -1);
        if (selected < -1 || selected >= profile.nodes.size()) selected = -1;
        String auto = text(R.string.vpn_auto);
        String autoDetail = text(R.string.vpn_auto_detail);
        if (!profile.nodes.isEmpty() && serverMatches(query, auto, autoDetail)) {
            rows.add(new ServerItem("auto", auto, autoDetail, -1, selected < 0, false, null));
        }
        if (selected >= 0) {
            VpnProfile.Node node = profile.nodes.get(selected);
            String detail = describe(node.outbound());
            if (serverMatches(query, node.label(), detail)) {
                rows.add(new ServerItem("selected", node.label(), detail, selected, true, false, node));
            }
        }
        ArrayList<ServerItem> remaining = new ArrayList<>();
        for (int i = 0; i < profile.nodes.size(); i++) {
            if (i == selected) continue;
            VpnProfile.Node node = profile.nodes.get(i);
            String detail = describe(node.outbound());
            if (serverMatches(query, node.label(), detail)) {
                remaining.add(new ServerItem("node-" + i, node.label(), detail, i, false, false, node));
            }
        }
        if (!remaining.isEmpty()) {
            rows.add(new ServerItem("nodes", text(R.string.vpn_server_other), "", NO_SERVER_ACTION, false, true, null));
            rows.addAll(remaining);
        }
        int matchedSkipped = 0;
        for (VpnProfile.Skipped item : profile.skipped) {
            String name = item.label().isEmpty() ? item.detail().toUpperCase(Locale.ROOT) : item.label();
            String detail = text(R.string.vpn_unsupported) + " · " + VpnText.reason(activity, item);
            if (!serverMatches(query, name, detail)) continue;
            if (matchedSkipped == 0) {
                rows.add(new ServerItem("unsupported", text(R.string.vpn_unsupported), "", NO_SERVER_ACTION, false, true, null));
            }
            if (matchedSkipped < MAX_SKIPPED_ROWS) {
                rows.add(new ServerItem("skipped-" + matchedSkipped, name, detail, NO_SERVER_ACTION, false, false, null));
            }
            matchedSkipped++;
        }
        if (matchedSkipped > MAX_SKIPPED_ROWS) {
            rows.add(new ServerItem("skipped-more", activity.getString(R.string.vpn_more_skipped,
                    matchedSkipped - MAX_SKIPPED_ROWS), "", NO_SERVER_ACTION, false, true, null));
        }
        serverNoMatches.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        serverAdapter.submitList(rows);
    }

    private final class ServerAdapter extends ListAdapter<ServerItem, ServerHolder> {
        ServerAdapter() {
            super(new DiffUtil.ItemCallback<ServerItem>() {
                @Override public boolean areItemsTheSame(ServerItem a, ServerItem b) { return a.key().equals(b.key()); }
                @Override public boolean areContentsTheSame(ServerItem a, ServerItem b) {
                    return a.title().equals(b.title()) && a.detail().equals(b.detail()) && a.index() == b.index()
                            && a.selected() == b.selected() && a.heading() == b.heading()
                            && (java.util.Objects.equals(a.node(), b.node()) || a.node() != null && b.node() != null && sameNode(a.node(), b.node()));
                }
            });
        }
        @Override public ServerHolder onCreateViewHolder(ViewGroup parent, int viewType) { return new ServerHolder(); }
        @Override public void onBindViewHolder(ServerHolder holder, int position) {
            ServerItem item = getItem(position);
            holder.bind(item.title(), item.detail(), item.selected(), item.heading(), item.index() < -1 ? null : () -> {
                // The selection transaction resolves this exact displayed node against the latest profile.
                closeServerPicker();
                select(item.index(), item.node());
            });
        }
    }

    private final class ServerHolder extends RecyclerView.ViewHolder {
        private final LinearLayout row;
        private final View mark;
        private final TextView name;
        private final TextView sub;
        private boolean chosen;
        private boolean interactive;

        ServerHolder() {
            super(VpnScreen.this.row());
            row = (LinearLayout) itemView;
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            row.setPadding(dp(12), dp(8), dp(12), dp(8));
            mark = new View(activity);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(20), dp(20));
            markParams.setMarginEnd(dp(14));
            row.addView(mark, markParams);
            LinearLayout texts = new LinearLayout(activity);
            texts.setOrientation(LinearLayout.VERTICAL);
            name = label("", 16, colors.fg, false);
            texts.addView(name);
            sub = label("", 13, colors.muted, false);
            LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-2, -2);
            subParams.topMargin = dp(2);
            texts.addView(sub, subParams);
            row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    if (!interactive) return;
                    info.setClassName("android.widget.RadioButton");
                    info.setCheckable(true);
                    info.setChecked(chosen);
                }
            });
        }

        void bind(String title, String detail, boolean selected, boolean section, Runnable action) {
            chosen = selected;
            interactive = action != null;
            row.setMinimumHeight(dp(section ? 40 : 56));
            if (Build.VERSION.SDK_INT >= 28) row.setAccessibilityHeading(section);
            name.setText(title);
            name.setTextColor(section || !interactive ? colors.muted : colors.fg);
            name.setTypeface(selected || section ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.SANS_SERIF);
            sub.setText(detail);
            sub.setTextColor(interactive ? colors.muted : colors.faint);
            sub.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
            mark.setVisibility(section ? View.GONE : View.VISIBLE);
            mark.setAlpha(interactive ? 1f : 0.5f);
            GradientDrawable ring = circle(selected ? colors.accFg : Color.TRANSPARENT);
            ring.setStroke(dp(selected ? 6 : 2), selected ? colors.acc : colors.lineStrong);
            mark.setBackground(ring);
            row.setContentDescription(detail.isEmpty() ? title : title + ", " + detail);
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            sub.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            row.setOnClickListener(interactive ? ignored -> action.run() : null);
            row.setClickable(interactive);
            row.setFocusable(interactive);
            row.setBackground(null);
            if (interactive) {
                clickable(row, 14, false);
                if (selected) {
                    GradientDrawable bg = round(colors.subtle, 14);
                    bg.setStroke(dp(1), colors.acc);
                    row.setBackground(ripple(bg, 14, colors.fg));
                }
            }
        }
    }

    private static String describe(JSONObject outbound) {
        String type = outbound.optString("type");
        if ("hysteria2".equals(type)) return "Hysteria2";
        JSONObject tls = outbound.optJSONObject("tls");
        String security = tls == null ? "" : tls.optJSONObject("reality") != null ? " · Reality" : " · TLS";
        JSONObject transport = outbound.optJSONObject("transport");
        String carrier = transport == null ? "" : " · " + transport.optString("type").toUpperCase(java.util.Locale.ROOT);
        return "VLESS" + security + carrier;
    }

    private void renderSubscription() {
        subscriptionBox.removeAllViews();
        TextView title = label(text(R.string.vpn_subscription), 17, colors.fg, true);
        heading(title);
        subscriptionBox.addView(title);
        if (!hasLink()) {
            TextView empty = label(text(R.string.vpn_empty_body), 15, colors.muted, false);
            empty.setLineSpacing(0, 1.15f);
            subscriptionBox.addView(empty, blockParams(6));
            subscriptionBox.addView(outlinedButton(text(R.string.vpn_paste_link), this::enterLink), blockParams(14));
            if (host != null) subscriptionBox.addView(textButton(text(R.string.vpn_open_cabinet), () -> openSite(CABINET)), blockParams(4));
            return;
        }
        long now = System.currentTimeMillis();
        TextView quota = label(quotaText(profile.quota), 15, colors.fg, false);
        subscriptionBox.addView(quota, blockParams(8));
        Long expire = profile.quota.expire();
        if (expire != null && expire <= Long.MAX_VALUE / 1000) {
            String date = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG)
                    .format(new java.util.Date(expire * 1000));
            boolean over = expire * 1000 <= now;
            subscriptionBox.addView(label(activity.getString(over ? R.string.vpn_expired_on : R.string.vpn_expires, date),
                    15, over ? colors.danger : colors.fg, false), blockParams(4));
        }
        if (!profile.nodes.isEmpty()) {
            subscriptionBox.addView(label(activity.getString(R.string.vpn_server_count, profile.nodes.size())
                    + (profile.skipped.isEmpty() ? "" : " · " + activity.getString(R.string.vpn_skipped_count, profile.skipped.size())),
                    14, colors.muted, false), blockParams(4));
        }
        updatedText = label("", 14, colors.muted, false);
        updatedText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        subscriptionBox.addView(updatedText, blockParams(4));
        LinearLayout actions = row();
        actions.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        refreshButton = outlinedButton(text(R.string.vpn_refresh_now), () -> VpnSubscription.refresh(activity, true));
        actions.addView(refreshButton, new LinearLayout.LayoutParams(-2, -2));
        TextView replace = textButton(text(R.string.vpn_replace_link), this::enterLink);
        LinearLayout.LayoutParams replaceParams = new LinearLayout.LayoutParams(-2, -2);
        replaceParams.leftMargin = dp(8);
        actions.addView(replace, replaceParams);
        subscriptionBox.addView(actions, blockParams(12));
        updateSubscriptionTimes();
    }

    private void updateSubscriptionTimes() {
        if (updatedText == null || refreshButton == null) return;
        boolean running = VpnSubscription.running();
        updatedText.setText(running ? text(R.string.vpn_updating)
                : VpnText.updatedAgo(activity, saved.optLong("updated"), System.currentTimeMillis()));
        refreshButton.setEnabled(!running);
        refreshButton.setAlpha(running ? 0.5f : 1f);
    }

    private void renderMore() {
        boolean open = moreOpen;
        moreHeader.setText(text(R.string.vpn_more) + (open ? "  \u25B4" : "  \u25BE"));
        moreHeader.setContentDescription(text(R.string.vpn_more));
        if (Build.VERSION.SDK_INT >= 30) {
            moreHeader.setStateDescription(text(open ? R.string.vpn_expanded : R.string.vpn_collapsed));
        }
        moreHeader.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
                info.addAction(open ? AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                        : AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
            }
        });
        moreBox.removeAllViews();
        if (!open) return;
        VpnConfig.Mode mode;
        try { mode = VpnConfig.Mode.valueOf(saved.optString("mode", VpnConfig.Mode.ALL.name())); }
        catch (IllegalArgumentException unknown) { mode = VpnConfig.Mode.ALL; }
        CharSequence[] modes = {text(R.string.vpn_all), text(R.string.vpn_regional), text(R.string.vpn_blocked)};
        moreBox.addView(setting(text(R.string.vpn_routing), modes[mode.ordinal()].toString(), () -> routes(saved)));
        moreBox.addView(setting(text(R.string.vpn_dns), saved.optString("doh", VpnConfig.DEFAULT_DOH), () -> dns(saved)));
        JSONArray packages = saved.optJSONArray("packages");
        int count = packages == null ? 0 : packages.length();
        String split = saved.optBoolean("allowList") ? activity.getString(R.string.vpn_split_only, count)
                : count > 0 ? activity.getString(R.string.vpn_split_excluded, count) : text(R.string.vpn_split_off);
        moreBox.addView(setting(text(R.string.vpn_split), split, () -> split(saved)));
        moreBox.addView(setting(text(R.string.vpn_system), text(R.string.vpn_system_detail), () -> {
            try { activity.startActivity(new Intent(Settings.ACTION_VPN_SETTINGS)); }
            catch (android.content.ActivityNotFoundException ignored) { }
        }));
        moreBox.addView(setting(text(R.string.vpn_diagnostics), text(R.string.vpn_diagnostics_detail), this::diagnostics));
        moreBox.addView(setting(text(R.string.vpn_licenses), text(R.string.vpn_licenses_detail), this::showLicenses));
    }

    private View setting(String title, String value, Runnable action) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setMinimumHeight(dp(56));
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(10));
        box.addView(label(title, 16, colors.fg, false));
        TextView sub = label(value, 13, colors.muted, false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = dp(2);
        box.addView(sub, params);
        clickable(box, 14, false);
        box.setContentDescription(title + ", " + value);
        buttonRole(box);
        box.setOnClickListener(v -> action.run());
        return box;
    }

    // ---------------------------------------------------------------- actions

    private void select(int index, VpnProfile.Node target) {
        if (index >= 0 && target == null) return;
        String subscription = saved.optString("url");
        java.util.concurrent.atomic.AtomicBoolean changed = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean stale = new java.util.concurrent.atomic.AtomicBoolean();
        notice = null;
        change(current -> {
            if (!subscription.equals(current.optString("url"))) { stale.set(true); return; }
            int resolved = index;
            if (target != null) {
                VpnProfile latest = VpnCache.profile(VpnCache.migrate(current));
                if (index >= latest.nodes.size() || !sameNode(target, latest.nodes.get(index))) {
                    resolved = -1;
                    for (int i = 0; i < latest.nodes.size(); i++) {
                        if (sameNode(target, latest.nodes.get(i))) { resolved = i; break; }
                    }
                    if (resolved < 0) { stale.set(true); return; }
                }
            }
            if (current.optInt("selected", -1) != resolved) {
                current.put("selected", resolved);
                changed.set(true);
            }
        }, () -> {
            if (stale.get()) {
                message(R.string.vpn_server_changed);
                return;
            }
            if (changed.get() && overlay != null && VpnSession.active(VvVpnService.state())) {
                noticeBox.addView(noticeView(text(R.string.vpn_server_next), false, text(R.string.vpn_reconnect), () -> {
                    reconnectPending = true;
                    VvVpnService.disconnect(activity);
                }), 0, blockParams(12));
            }
        });
    }

    private static boolean sameNode(VpnProfile.Node a, VpnProfile.Node b) {
        return a.label().equals(b.label()) && a.outbound().toString().equals(b.outbound().toString());
    }

    private String quotaText(VpnProfile.Quota quota) {
        if (quota.total() == null || quota.total() <= 0) return text(R.string.vpn_no_quota);
        String total = android.text.format.Formatter.formatFileSize(activity, quota.total());
        if (quota.upload() == null || quota.download() == null) {
            return activity.getString(R.string.vpn_quota_unknown_usage, total);
        }
        long left = Math.max(0, quota.total() - Math.min(quota.total(), quota.upload()) - quota.download());
        return activity.getString(R.string.vpn_quota_left,
                android.text.format.Formatter.formatFileSize(activity, left), total);
    }

    private void enterLink() {
        EditText input = sheetInput();
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint("https://vvvion.space/api/vpn/…");
        input.setContentDescription(text(R.string.vpn_paste_link));
        input.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) {
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        askInSheet(R.string.vpn_import, input, android.R.string.ok,
                () -> fetch(input.getText().toString().trim(), true, false));
    }

    private void fetch(String url, boolean confirm, boolean connectAfter) {
        if (busy) return;
        if (!VpnProfile.validUrl(url)) { message(R.string.vpn_bad_link); return; }
        busy = true;
        message(R.string.vpn_loading);
        IO.execute(() -> {
            try {
                VpnProfile fetched = VpnProfile.fetch(url, null);
                main.post(() -> {
                    busy = false;
                    if (!alive()) return;
                    if (!confirm) {
                        saveProfile(url, fetched, false, null);
                        return;
                    }
                    String reason = VpnText.status(activity, fetched, System.currentTimeMillis());
                    String skipped = fetched.skipped.isEmpty() ? ""
                            : "\n" + activity.getString(R.string.vpn_skipped_count, fetched.skipped.size());
                    // Connect right away only when the subscription has servers this app can use.
                    boolean andConnect = connectAfter && reason == null && !fetched.nodes.isEmpty();
                    TextView preview = label(activity.getString(
                            andConnect ? R.string.vpn_import_preview : R.string.vpn_import_confirm,
                            fetched.nodes.size()) + skipped + (reason == null ? "" : "\n" + reason), 16, colors.fg, false);
                    askInSheet(R.string.vpn_import, preview, andConnect ? R.string.vpn_connect : android.R.string.ok,
                            () -> saveProfile(url, fetched, true, andConnect ? this::connect : null));
                });
            } catch (Exception failure) {
                String code = VpnSubscription.classify(failure);
                main.post(() -> {
                    busy = false;
                    if (!alive()) return;
                    if (VpnSubscription.REVOKED.equals(code)) message(R.string.vpn_refresh_revoked);
                    else if (VpnSubscription.LIMIT.equals(code)) message(R.string.vpn_refresh_limit);
                    else message(R.string.vpn_bad_subscription);
                });
            }
        });
    }

    private void saveProfile(String url, VpnProfile fetched, boolean replace, Runnable after) {
        change(current -> {
            if (replace || url.equals(current.optString("url"))) {
                VpnCache.apply(current, url, fetched, replace, System.currentTimeMillis());
            }
        }, after);
    }

    static void cacheProfile(JSONObject saved, String url, VpnProfile profile, boolean replace) throws JSONException {
        VpnCache.apply(saved, url, profile, replace, System.currentTimeMillis());
    }

    static VpnProfile cachedProfile(JSONObject saved) throws JSONException {
        return VpnCache.profile(VpnCache.migrate(saved));
    }

    private void routes(JSONObject current) {
        VpnConfig.Mode[] modes = VpnConfig.Mode.values();
        CharSequence[] choices = {text(R.string.vpn_all), text(R.string.vpn_regional), text(R.string.vpn_blocked)};
        int selected;
        try { selected = VpnConfig.Mode.valueOf(current.optString("mode", modes[0].name())).ordinal(); }
        catch (IllegalArgumentException unknown) { selected = 0; }
        choose(R.string.vpn_routing, choices, selected, value -> change(edit -> edit.put("mode", modes[value].name()), this::appliesNext));
    }

    private void dns(JSONObject current) {
        EditText input = sheetInput();
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(current.optString("doh", VpnConfig.DEFAULT_DOH));
        input.setContentDescription(text(R.string.vpn_dns));
        askInSheet(R.string.vpn_dns, input, android.R.string.ok, () -> {
            String value = input.getText().toString().trim();
            try {
                VpnConfig.dohUri(value);
                change(edit -> edit.put("doh", value), this::appliesNext);
            } catch (IllegalArgumentException invalid) { message(R.string.vpn_bad_dns); }
        });
    }

    private void split(JSONObject current) {
        CharSequence[] options = {text(R.string.vpn_all), text(R.string.vpn_split_exclude), text(R.string.vpn_split_include)};
        JSONArray prior = current.optJSONArray("packages");
        int selected = current.optBoolean("allowList") ? 2 : prior != null && prior.length() > 0 ? 1 : 0;
        choose(R.string.vpn_split, options, selected, mode -> {
            if (mode == 0) {
                saveSplit(0, new JSONArray());
                return;
            }
            loadApps(current, mode);
        });
    }

    private void loadApps(JSONObject current, int mode) {
        IO.execute(() -> {
            var manager = activity.getPackageManager();
            var launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            var activities = new ArrayList<>(manager.queryIntentActivities(launcher, 0));
            activities.sort(Comparator.comparing((ResolveInfo info) -> info.loadLabel(manager).toString(),
                    java.text.Collator.getInstance()));
            var apps = new LinkedHashMap<String, CharSequence>();
            for (ResolveInfo info : activities) {
                String name = info.activityInfo.packageName;
                if (!name.equals(activity.getPackageName())) apps.putIfAbsent(name, info.loadLabel(manager));
            }
            main.post(() -> {
                if (!alive()) return;
                var keys = new ArrayList<>(apps.keySet());
                boolean[] checked = new boolean[keys.size()];
                JSONArray previous = current.optJSONArray("packages");
                if (previous != null) for (int i = 0; i < previous.length(); i++) {
                    int at = keys.indexOf(previous.optString(i));
                    if (at >= 0) checked[at] = true;
                }
                dialog().setTitle(R.string.vpn_split)
                        .setMultiChoiceItems(apps.values().toArray(new CharSequence[0]), checked,
                                (d, which, enabled) -> checked[which] = enabled)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok, (d, which) -> {
                            JSONArray result = new JSONArray();
                            for (int i = 0; i < checked.length; i++) if (checked[i]) result.put(keys.get(i));
                            saveSplit(mode, result);
                        }).show();
            });
        });
    }

    private void saveSplit(int mode, JSONArray packages) {
        change(edit -> edit.put("allowList", mode == 2).put("packages", packages), this::appliesNext);
    }

    private void diagnostics() {
        VpnSession.State state = VvVpnService.state();
        StringBuilder message = new StringBuilder(text(stateText(state)));
        String problem = VpnText.problem(activity, VvVpnService.problem());
        if (state == VpnSession.State.ERROR && problem != null) message.append('\n').append(problem);
        message.append('\n').append(hasLink() ? text(R.string.vpn_profile_present) : text(R.string.vpn_bad_link));
        if (hasLink()) {
            message.append('\n').append(activity.getString(R.string.vpn_server_count, profile.nodes.size()));
            if (!profile.skipped.isEmpty()) {
                message.append('\n').append(activity.getString(R.string.vpn_skipped_count, profile.skipped.size()));
            }
            message.append('\n').append(VpnText.updatedAgo(activity, saved.optLong("updated"), System.currentTimeMillis()));
            String refresh = VpnText.refreshError(activity, saved.optString("refreshError"));
            if (refresh != null) message.append('\n').append(refresh);
        }
        if (VvVpnService.alwaysOn()) message.append('\n').append(text(R.string.vpn_always_on));
        if (VvVpnService.lockdown()) message.append('\n').append(text(R.string.vpn_lockdown));
        dialog().setTitle(R.string.vpn_diagnostics).setMessage(message.toString())
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void appliesNext() {
        if (VpnSession.active(VvVpnService.state())) message(R.string.vpn_applies_next);
    }

    private void choose(int title, CharSequence[] options, int selected, Consumer<Integer> callback) {
        LinearLayout body = sheetContent(title);
        Dialog[] sheet = new Dialog[1];
        for (int i = 0; i < options.length; i++) {
            int index = i;
            boolean checked = selected == index;
            TextView choice = outlinedButton(options[i].toString(), () -> {
                sheet[0].dismiss();
                callback.accept(index);
            });
            if (checked && Build.VERSION.SDK_INT >= 30) choice.setStateDescription(text(R.string.vpn_selected));
            choice.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.RadioButton");
                    info.setCheckable(true);
                    info.setChecked(checked);
                }
            });
            if (checked) {
                GradientDrawable selectedBg = round(colors.subtle, 14);
                selectedBg.setStroke(dp(1), colors.acc);
                choice.setBackground(ripple(selectedBg, 14, colors.fg));
            }
            body.addView(choice, blockParams(8));
        }
        body.addView(textButton(text(android.R.string.cancel), () -> sheet[0].dismiss()), blockParams(4));
        sheet[0] = showSheet(body, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void load(Consumer<JSONObject> callback) {
        IO.execute(() -> {
            try {
                JSONObject current = store.read();
                main.post(() -> { if (alive()) callback.accept(current); });
            } catch (Exception failure) {
                main.post(() -> message(R.string.vpn_error));
            }
        });
    }

    private void change(VpnStore.Edit edit, Runnable after) {
        IO.execute(() -> {
            try {
                store.edit(edit);
                main.post(() -> {
                    if (!alive()) return;
                    if (overlay != null) {
                        load(current -> {
                            saved = current;
                            try { profile = VpnCache.profile(VpnCache.migrate(current)); }
                            catch (JSONException ignored) { }
                            render();
                            if (after != null) after.run();
                        });
                    } else if (after != null) after.run();
                });
            } catch (Exception failure) {
                main.post(() -> message(R.string.vpn_error));
            }
        });
    }

    // ---------------------------------------------------------------- view helpers

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(activity, colors != null && colors.light
                ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = round(colors.card, 20);
        bg.setStroke(Math.max(1, dp(1)), colors.line);
        card.setBackground(bg);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        return card;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout.LayoutParams blockParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private TextView label(String value, float sp, int color, boolean medium) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTypeface(medium ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.SANS_SERIF);
        view.setIncludeFontPadding(true);
        return view;
    }

    private TextView filledButton(String value, Runnable action) {
        TextView button = label(value, 16, colors.accFg, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(16), dp(12), dp(16), dp(12));
        button.setBackground(ripple(round(colors.acc, 14), 14, colors.accFg));
        button.setOnClickListener(v -> action.run());
        buttonRole(button);
        return button;
    }

    private TextView outlinedButton(String value, Runnable action) {
        TextView button = label(value, 15, colors.fg, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setMinWidth(dp(96));
        button.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable bg = round(Color.TRANSPARENT, 14);
        bg.setStroke(dp(1), colors.lineStrong);
        button.setBackground(ripple(bg, 14, colors.fg));
        button.setOnClickListener(v -> action.run());
        buttonRole(button);
        return button;
    }

    private TextView textButton(String value, Runnable action) {
        TextView button = label(value, 15, colors.acc, true);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setMinHeight(dp(48));
        button.setPadding(dp(12), dp(10), dp(12), dp(10));
        clickable(button, 14, false);
        button.setOnClickListener(v -> action.run());
        buttonRole(button);
        return button;
    }

    private static void buttonRole(View view) {
        view.setFocusable(true);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
    }

    private LinearLayout sheetContent(int titleId) {
        LinearLayout body = card();
        body.setFocusableInTouchMode(true);
        TextView title = label(text(titleId), 22, colors.fg, true);
        heading(title);
        body.addView(title, blockParams(0));
        return body;
    }

    private EditText sheetInput() {
        EditText input = new EditText(activity);
        input.setTextColor(colors.fg);
        input.setHintTextColor(colors.muted);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setMinHeight(dp(48));
        input.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable border = round(colors.subtle, 12);
        border.setStroke(dp(1), colors.lineStrong);
        input.setBackground(border);
        return input;
    }

    private Dialog showSheet(LinearLayout body, int height) {
        Dialog sheet = new Dialog(activity);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        sheet.setContentView(body);
        sheet.setCanceledOnTouchOutside(true);
        body.requestFocus();
        Window window = sheet.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        sheet.show();
        if (window != null) {
            window.setLayout(Math.min(dp(640), activity.getResources().getDisplayMetrics().widthPixels), height);
        }
        return sheet;
    }

    private void askInSheet(int titleId, View content, int acceptId, Runnable accept) {
        LinearLayout body = sheetContent(titleId);
        body.addView(content, blockParams(8));
        Dialog[] sheet = new Dialog[1];
        body.addView(filledButton(text(acceptId), () -> {
            sheet[0].dismiss();
            accept.run();
        }), blockParams(10));
        body.addView(textButton(text(android.R.string.cancel), () -> sheet[0].dismiss()), blockParams(4));
        sheet[0] = showSheet(body, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void clickable(View view, float radius, boolean circle) {
        view.setClickable(true);
        view.setFocusable(true);
        int tint = colors.light ? 0x1A1C1B19 : 0x1FF4F2EE;
        GradientDrawable mask = circle ? circle(Color.WHITE) : round(Color.WHITE, radius);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(tint), null, mask));
    }

    private RippleDrawable ripple(GradientDrawable content, float radius, int on) {
        int tint = (on & 0x00FFFFFF) | 0x2A000000;
        return new RippleDrawable(ColorStateList.valueOf(tint), content, round(Color.WHITE, radius));
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius * activity.getResources().getDisplayMetrics().density);
        return drawable;
    }

    private static GradientDrawable circle(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        return drawable;
    }

    private int dp(float value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }

    private boolean animationsOff() {
        try {
            return Settings.Global.getFloat(activity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean alive() { return !activity.isFinishing() && !activity.isDestroyed(); }
    private String text(int id) { return activity.getString(id); }
    /** TalkBack heading; the attribute exists from Android 9, older versions read it as plain text. */
    private static void heading(View view) {
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    private void message(int id) {
        if (alive()) Toast.makeText(activity, id, Toast.LENGTH_SHORT).show();
    }

    static boolean isActive(VpnSession.State state) { return VpnSession.active(state); }

    public static int stateText(VpnSession.State state) {
        return switch (state) {
            case OFF -> R.string.vpn_off;
            case STARTING -> R.string.vpn_starting;
            case ON -> R.string.vpn_on;
            case RECONNECTING -> R.string.vpn_reconnecting;
            case ERROR -> R.string.vpn_error;
        };
    }

    /** Site colour tokens (src/styles.css :root and html.light), same values VvDialog uses. */
    static final class Palette {
        final boolean light;
        final int bg, card, subtle, line, lineStrong, fg, muted, faint, acc, accFg, danger, ok;

        private Palette(boolean light) {
            this.light = light;
            bg = light ? 0xFFF4F2EE : 0xFF0C0C0E;
            card = light ? 0xFFFFFCF8 : 0xFF141417;
            subtle = light ? 0xFFEBE6DF : 0xFF1C1C21;
            line = light ? 0xFFDDD6CC : 0xFF2E2E34;
            lineStrong = light ? 0xFF8F887D : 0xFF63636C;
            fg = light ? 0xFF1C1B19 : 0xFFF4F2EE;
            muted = light ? 0xFF5C5852 : 0xFFB0ADA6;
            faint = light ? 0xFF69645D : 0xFF9A958C;
            acc = light ? 0xFF534477 : 0xFFC4B5E8;
            accFg = light ? 0xFFF7F4FF : 0xFF1B1526;
            danger = light ? 0xFF9D3330 : 0xFFE7A19C;
            ok = light ? 0xFF1D6A46 : 0xFF9DCCB6;
        }

        static Palette of(Activity activity) {
            var prefs = activity.getSharedPreferences("app", android.content.Context.MODE_PRIVATE);
            boolean light;
            if (prefs.contains("themeLight")) light = prefs.getBoolean("themeLight", false);
            else light = (activity.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_NO;
            return new Palette(light);
        }
    }

    /** Column that stays readable on tablets and in landscape. */
    private static final class MaxWidthColumn extends LinearLayout {
        private final int max;
        MaxWidthColumn(android.content.Context context, int max) {
            super(context);
            this.max = max;
        }
        @Override protected void onMeasure(int width, int height) {
            int size = MeasureSpec.getSize(width);
            if (size > max) width = MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY);
            super.onMeasure(width, height);
        }
    }
}
