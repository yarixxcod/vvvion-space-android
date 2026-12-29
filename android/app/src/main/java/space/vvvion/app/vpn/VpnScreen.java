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
import android.text.InputType;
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
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.compose.ui.platform.ComposeView;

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
 * ConnectPanel draws it with the same parts as the native chats; here are the subscription, the settings and the dialogs.
 *
 * State comes from VpnSession listeners on the main thread; nothing polls.
 */
public final class VpnScreen {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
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
            render();
            main.postDelayed(this, 30_000);
        }
    };

    private FrameLayout overlay;
    private Palette colors;
    private JSONObject saved = new JSONObject();
    private VpnProfile profile = new VpnProfile(new ArrayList<>(), new VpnProfile.Quota(null, null, null, null));
    private boolean busy;
    private boolean reconnectPending;
    private String notice;
    private Host host;
    private VpnAccount account;
    private String accountChallenge;
    private long accountAskedAt = -60_000;

    private ConnectPanel panel;
    private VpnWatch watch;
    private final Runnable restart = this::restartNow;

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
        unwatch();
        VvVpnService.removeListener(stateListener);
        VpnSubscription.removeListener(subscriptionListener);
        main.removeCallbacks(tick);
        back.setEnabled(false);
        ViewGroup parent = (ViewGroup) overlay.getParent();
        if (parent != null) parent.removeView(overlay);
        overlay = null;
        notice = null;
        bars();
    }
    /** How the clock and the buttons of Android must look over this screen; null while it is closed. */
    public Boolean light() { return overlay == null ? null : colors.light; }
    private void bars() { if (activity instanceof space.vvvion.app.MainActivity home) home.barsChanged(); }

    /** Rebuilds the screen after a theme change (MainActivity handles it itself); Compose follows size and font by itself. */
    public void onConfigurationChanged() {
        if (overlay == null || Palette.of(activity).light == colors.light) return;
        ViewGroup parent = (ViewGroup) overlay.getParent();
        if (parent != null) parent.removeView(overlay);
        overlay = null;
        colors = Palette.of(activity);
        build();
        render();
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
        render();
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
        main.removeCallbacks(restart);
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
        // The next server may have been asked for by the button of the notification.
        if (overlay != null && VvVpnService.state() == VpnSession.State.STARTING) reload(); else render();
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

    // ---------------------------------------------------------------- the screen (ConnectPanel draws it)

    private void build() {
        overlay = new FrameLayout(activity);
        overlay.setBackgroundColor(colors.bg);
        main.post(this::bars);
        overlay.setClickable(true);
        overlay.setFocusable(false);
        overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ComposeView content = new ComposeView(activity);
        overlay.addView(content, new FrameLayout.LayoutParams(-1, -1));
        String tokens = activity.getSharedPreferences("app", android.content.Context.MODE_PRIVATE).getString("chatTokens", null);
        panel = new ConnectPanel(content, tokens, colors.light, new ConnectPanel.Actions() {
            @Override public void close() { hide(); }
            @Override public void power() {
                if (VpnSession.active(VvVpnService.state())) disconnect();
                else if (!hasLink()) enterLink();
                else VpnScreen.this.connect();
            }
            @Override public void refresh() { VpnSubscription.refresh(activity, true); render(); }
            @Override public void enterLink() { VpnScreen.this.enterLink(); }
            @Override public void pick(int index) { select(index, index < 0 || index >= profile.nodes.size() ? null : profile.nodes.get(index)); }
            @Override public void mode(int value) { change(edit -> edit.put("mode", VpnConfig.Mode.values()[value].name()), VpnScreen.this::offerReconnect); }
            @Override public void dns() { VpnScreen.this.dns(saved); }
            @Override public void apps() { split(saved); }
            @Override public void system() {
                try { activity.startActivity(new Intent(Settings.ACTION_VPN_SETTINGS)); }
                catch (android.content.ActivityNotFoundException ignored) { }
            }
            @Override public void licenses() { showLicenses(); }
            @Override public void cabinet() { openSite(CABINET); }
            @Override public void use(String link) { fetch(link, true, true); }
            @Override public void wallet() { openSite("?place=bank"); }
            @Override public void sites(boolean direct, java.util.List<String> list) {
                change(edit -> edit.put(direct ? VpnSites.DIRECT : VpnSites.PROXIED, new JSONArray(list)), VpnScreen.this::offerReconnect);
            }
            @Override public int ping(int index) {
                java.util.List<VpnProfile.Node> nodes = profile.nodes;
                return index < 0 || index >= nodes.size() ? VpnPing.NONE : VpnPing.measure(nodes.get(index).outbound(), VpnPing.path(activity.getSystemService(android.net.ConnectivityManager.class)));
            }
            @Override public void clearJournal() { IO.execute(() -> { VpnJournal.clear(activity.getApplicationContext()); readJournal(); }); }
        });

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
            overlay.setPadding(left, top, right, bottom);
            return insets;
        });
        ViewGroup root = activity.findViewById(android.R.id.content);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.requestApplyInsets();
        overlay.setAlpha(0f);
        overlay.setTranslationY(animationsOff() ? 0 : dp(22));
        overlay.animate().alpha(1f).translationY(0).setDuration(animationsOff() ? 0 : 240)
                .setInterpolator(new android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f)).start();
    }

    // ---------------------------------------------------------------- rendering

    private void render() {
        if (overlay == null) return;
        ConnectView view = new ConnectView();
        view.linked = hasLink();
        view.link = saved.optString("url");
        view.serverName = selectedName();
        int selected = saved.optInt("selected", -1);
        view.selected = selected < -1 || selected >= profile.nodes.size() ? -1 : selected;
        ArrayList<ConnectServer> servers = new ArrayList<>(), skipped = new ArrayList<>();
        for (int i = 0; i < profile.nodes.size(); i++) servers.add(new ConnectServer(i, profile.nodes.get(i).label(), describe(profile.nodes.get(i).outbound())));
        for (VpnProfile.Skipped item : profile.skipped) skipped.add(new ConnectServer(-2, item.label().isEmpty() ? item.detail().toUpperCase(Locale.ROOT) : item.label(), VpnText.reason(activity, item)));
        view.servers = servers;
        view.skipped = skipped;
        view.notices = notices();
        String problem = VpnText.problem(activity, VvVpnService.problem());
        view.problem = problem == null ? text(R.string.vpn_problem_engine) : problem;
        try { view.mode = VpnConfig.Mode.valueOf(saved.optString("mode", VpnConfig.Mode.ALL.name())).ordinal(); }
        catch (IllegalArgumentException unknown) { view.mode = 0; }
        view.direct = VpnSites.list(saved.optJSONArray(VpnSites.DIRECT));
        view.proxied = VpnSites.list(saved.optJSONArray(VpnSites.PROXIED));
        JSONArray packages = saved.optJSONArray("packages");
        int count = packages == null ? 0 : packages.length();
        view.apps = saved.optBoolean("allowList") ? activity.getString(R.string.vpn_split_only, count)
                : count > 0 ? activity.getString(R.string.vpn_split_excluded, count) : text(R.string.vpn_split_off);
        view.dns = saved.optString("doh", VpnConfig.DEFAULT_DOH);
        view.quota = quotaText(profile.quota);
        VpnProfile.Quota quota = profile.quota;
        if (quota.total() != null && quota.total() > 0 && quota.upload() != null && quota.download() != null) {
            view.spent = (float) Math.min(1d, ((double) quota.upload() + quota.download()) / quota.total());
        }
        Long expire = quota.expire();
        if (expire != null && expire <= Long.MAX_VALUE / 1000) {
            view.expired = expire * 1000 <= System.currentTimeMillis();
            view.expires = activity.getString(view.expired ? R.string.vpn_expired_on : R.string.vpn_expires,
                    java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(new java.util.Date(expire * 1000)));
        }
        view.updating = VpnSubscription.running();
        view.updated = view.updating ? text(R.string.vpn_updating) : VpnText.updatedAgo(activity, saved.optLong("updated"), System.currentTimeMillis());
        view.system = VvVpnService.lockdown() ? text(R.string.vpn_lockdown) : VvVpnService.alwaysOn() ? text(R.string.vpn_always_on) : text(R.string.vpn_system_detail);
        panel.show(view);
        renderStatus();
    }

    private void renderStatus() {
        if (overlay == null) return;
        VpnSession.State state = VvVpnService.state();
        panel.state(state);
        boolean active = VpnSession.active(state);
        // Only a running engine has something to tell.
        if ((state == VpnSession.State.ON || state == VpnSession.State.RECONNECTING) && watch == null) watch = VpnWatch.start(view -> main.post(() -> { if (panel != null && overlay != null) panel.feed(view); }));
        // A new start is a new engine: the old one has nothing more to say.
        if (!active || state == VpnSession.State.STARTING) unwatch();
        IO.execute(this::readJournal);
    }

    private void unwatch() {
        if (watch != null) watch.stop();
        watch = null;
        if (panel != null) panel.feed(VpnWatch.EMPTY);
    }

    private void readJournal() {
        var events = VpnJournal.read(activity.getApplicationContext());
        main.post(() -> { if (panel != null && overlay != null) panel.feed(events); });
    }

    private java.util.List<ConnectNotice> notices() {
        ArrayList<ConnectNotice> list = new ArrayList<>();
        if (panel == null || !panel.knowsAccount()) accountNotice(list);
        long now = System.currentTimeMillis();
        String reason = hasLink() ? VpnText.status(activity, profile, now) : null;
        String refresh = hasLink() ? VpnText.refreshError(activity, saved.optString("refreshError")) : null;
        if (notice != null) list.add(new ConnectNotice(notice, false, null, null));
        if (reason != null) list.add(new ConnectNotice(reason, true, null, null));
        if (refresh != null) {
            boolean revoked = VpnSubscription.REVOKED.equals(saved.optString("refreshError"));
            list.add(new ConnectNotice(refresh, revoked || reason == null && profile.nodes.isEmpty(),
                    text(R.string.vpn_refresh_now), () -> VpnSubscription.refresh(activity, true)));
        }
        return list;
    }

    /** The account signed in on the site, like VVVion Desktop's account panel: one tap to use its subscription. */
    private void accountNotice(ArrayList<ConnectNotice> list) {
        if (account == null) return;
        String message;
        String action = text(R.string.vpn_open_cabinet);
        Runnable run = () -> openSite(CABINET);
        boolean danger = false;
        switch (account.state) {
            case READY -> {
                if (account.url.equals(saved.optString("url"))) return;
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
        if (host == null && account.state != VpnAccount.State.READY) { action = null; run = null; }
        list.add(new ConnectNotice(message, danger, action, run));
    }

    private static String describe(JSONObject outbound) {
        String type = outbound.optString("type");
        JSONObject obfs = outbound.optJSONObject("obfs");
        switch (type) {
            case "hysteria2": return "Hysteria2" + (obfs == null ? "" : " · " + ("gecko".equals(obfs.optString("type")) ? "Gecko" : "Salamander"));
            case "wireguard": return outbound.has("jc") || outbound.has("s1") || outbound.has("h1") || outbound.has("i1") ? "AmneziaWG" : "WireGuard";
            case "tuic": return "TUIC";
            case "anytls": return "AnyTLS";
            case "trusttunnel": return "TrustTunnel";
            case "naive": return "NaiveProxy";
            case "shadowsocks": return "Shadowsocks";
            default: break;
        }
        JSONObject tls = outbound.optJSONObject("tls");
        String security = tls == null ? "" : tls.optJSONObject("reality") != null ? " · Reality" : " · TLS";
        JSONObject transport = outbound.optJSONObject("transport");
        String carrier = transport == null ? "" : " · " + switch (transport.optString("type")) { case "ws" -> "WebSocket"; case "grpc" -> "gRPC"; case "httpupgrade" -> "HTTPUpgrade"; default -> transport.optString("type").toUpperCase(java.util.Locale.ROOT); };
        String name = switch (type) { case "vmess" -> "VMess"; case "trojan" -> "Trojan"; default -> "VLESS"; };
        if (!outbound.optString("encryption").isEmpty()) security += " · ML-KEM";
        return name + security + carrier;
    }

    private void restartNow() {
        if (!VpnSession.active(VvVpnService.state())) return;
        try { VvVpnService.restart(activity); } catch (RuntimeException gone) { connect(); }
    }

    /** The change works at once: the connection starts again by itself. A few changes in a row make one start. */
    private void offerReconnect() {
        main.removeCallbacks(restart);
        if (VpnSession.active(VvVpnService.state())) main.postDelayed(restart, 900);
        render();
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
            if (!changed.get()) return;
            main.removeCallbacks(restart);
            if (VpnSession.active(VvVpnService.state())) restart.run();
            // The last server did not work out: the new choice is an attempt to connect.
            else if (VvVpnService.state() == VpnSession.State.ERROR) VpnScreen.this.connect();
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
                change(edit -> edit.put("doh", value), this::offerReconnect);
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
        change(edit -> edit.put("allowList", mode == 2).put("packages", packages), this::offerReconnect);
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
}
