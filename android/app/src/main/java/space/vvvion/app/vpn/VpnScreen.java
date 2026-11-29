package space.vvvion.app.vpn;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.VpnService;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import space.vvvion.app.R;

public final class VpnScreen {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final ComponentActivity activity;
    private final ActivityResultLauncher<Intent> permission;
    private final VpnStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog panel;
    private boolean busy;

    public VpnScreen(ComponentActivity activity) {
        this.activity = activity;
        store = new VpnStore(activity);
        permission = activity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == Activity.RESULT_OK) start();
            else message(R.string.vpn_permission_denied);
        });
    }

    public void show() {
        if (!alive() || panel != null && panel.isShowing()) return;
        // A copy older than 60 s is refreshed in the background; the saved copy is shown at once.
        VpnSubscription.refresh(activity, false);
        load(saved -> {
            if (panel == null || !panel.isShowing()) render(saved);
        });
    }

    public void connect() {
        load(saved -> {
            if (!VpnProfile.validUrl(saved.optString("url"))) {
                if (panel != null) panel.dismiss();
                enterLink();
                return;
            }
            Intent intent = VpnService.prepare(activity);
            if (intent == null) start();
            else permission.launch(intent);
        });
    }

    private void start() {
        try { VvVpnService.connect(activity); }
        catch (RuntimeException unavailable) { message(R.string.vpn_error); }
    }

    public void disconnect() {
        VvVpnService.disconnect(activity);
    }

    public void requestImport(String url, java.util.function.BooleanSupplier policyCheck) {
        if (!alive() || busy || !VpnProfile.validUrl(url)) return;
        new AlertDialog.Builder(activity).setTitle(R.string.vpn_import)
                .setMessage(R.string.vpn_import_site)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    if (policyCheck.getAsBoolean()) fetch(url, true);
                }).show();
    }

    private void render(JSONObject saved) {
        VpnProfile profile;
        try { profile = cachedProfile(saved); }
        catch (JSONException malformed) { message(R.string.vpn_error); return; }
        var layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (24 * activity.getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding / 2, padding, 0);
        TextView status = new TextView(activity);
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        layout.addView(status);
        TextView quota = new TextView(activity);
        String quotaLabel = quotaText(profile.quota).toString();
        if (profile.quota.expire() != null && profile.quota.expire() <= Long.MAX_VALUE / 1000) {
            String date = java.text.DateFormat.getDateInstance()
                    .format(new java.util.Date(profile.quota.expire() * 1000));
            quotaLabel += "\n" + activity.getString(R.string.vpn_expires, date);
        }
        quota.setText(quotaLabel);
        layout.addView(quota);
        long now = System.currentTimeMillis();
        var details = new StringBuilder(VpnText.updatedAgo(activity, saved.optLong("updated"), now));
        String problem = VpnText.status(activity, profile, now);
        if (problem != null) details.append('\n').append(problem);
        String refresh = VpnText.refreshError(activity, saved.optString("refreshError"));
        if (refresh != null) details.append('\n').append(refresh);
        if (!profile.skipped.isEmpty()) {
            details.append('\n').append(activity.getString(R.string.vpn_skipped_count, profile.skipped.size()));
        }
        TextView subscription = new TextView(activity);
        subscription.setText(details.toString().trim());
        layout.addView(subscription);

        String[] actions = {
                text(R.string.vpn_import), text(R.string.vpn_refresh), text(R.string.vpn_server),
                text(R.string.vpn_routing), text(R.string.vpn_dns), text(R.string.vpn_split),
                text(R.string.vpn_system), text(R.string.vpn_diagnostics), text(R.string.vpn_licenses)
        };
        panel = new AlertDialog.Builder(activity).setTitle("VVVion Connect")
                .setView(layout).setItems(actions, (dialog, item) -> {
                    switch (item) {
                        case 0: enterLink(); break;
                        case 1: VpnSubscription.refresh(activity, true); message(R.string.vpn_updating); break;
                        case 2: server(saved, profile); break;
                        case 3: routes(saved); break;
                        case 4: dns(saved); break;
                        case 5: split(saved); break;
                        case 6: activity.startActivity(new Intent(Settings.ACTION_VPN_SETTINGS)); break;
                        case 7: diagnostics(saved); break;
                        case 8: showLicenses(); break;
                        default: break;
                    }
                }).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.vpn_connect, null).create();
        AlertDialog current = panel;
        current.show();
        var action = current.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable update = new Runnable() {
            @Override public void run() {
                if (!current.isShowing() || !alive()) return;
                var state = VvVpnService.state();
                status.setText(stateText(state));
                action.setText(isActive(state) ? R.string.vpn_disconnect : R.string.vpn_connect);
                main.postDelayed(this, 500);
            }
        };
        update.run();
        action.setOnClickListener(view -> {
            if (isActive(VvVpnService.state())) disconnect();
            else connect();
        });
        VpnSubscription.Listener refreshed = result -> {
            if (result == null || !alive()) return;
            if (result.change() != null && result.change().selectionReset()) {
                Toast.makeText(activity, activity.getString(R.string.vpn_selection_reset,
                        result.change().lostLabel()), Toast.LENGTH_LONG).show();
            }
            if (current.isShowing() && (result.change() != null && result.change().serversChanged()
                    || result.outcome() == VpnSubscription.Outcome.FAILED)) {
                current.dismiss();
                show();
            }
        };
        VpnSubscription.addListener(refreshed);
        current.setOnDismissListener(dialog -> VpnSubscription.removeListener(refreshed));
    }

    private void diagnostics(JSONObject saved) {
        VpnSession.State state = VvVpnService.state();
        String config = VpnProfile.validUrl(saved.optString("url"))
                ? text(R.string.vpn_profile_present) : text(R.string.vpn_bad_link);
        String message = text(stateText(state)) + "\n" + config;
        if (VvVpnService.alwaysOn()) message += "\nAlways-on VPN";
        if (VvVpnService.lockdown()) message += "\n" + text(R.string.vpn_lockdown);
        new AlertDialog.Builder(activity).setTitle(R.string.vpn_diagnostics).setMessage(message)
                .setPositiveButton(android.R.string.ok, null).show();
    }

    public void showLicenses() {
        CharSequence[] sources = {"VVVion Space Android · GPL-3.0-or-later", "sing-box v1.14.5",
                "Routing rules · russia-v2ray-rules-dat"};
        String[] urls = {"https://github.com/yarixxcod/vvvion-space-android/tree/feat/vpn",
                "https://github.com/SagerNet/sing-box/tree/a6844a780ba173e189a018d0ac62df67cd50b8e9",
                "https://github.com/runetfreedom/russia-v2ray-rules-dat/tree/373e42c9bed681064da09af83977c976f6a85993"};
        new AlertDialog.Builder(activity).setTitle(R.string.vpn_licenses)
                .setItems(sources, (dialog, item) -> {
                    try { activity.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(urls[item]))); }
                    catch (android.content.ActivityNotFoundException ignored) { }
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private CharSequence quotaText(VpnProfile.Quota quota) {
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
        var input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint("https://vvvion.space/api/vpn/…");
        input.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        new AlertDialog.Builder(activity).setTitle(R.string.vpn_import).setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> fetch(input.getText().toString().trim(), true)).show();
    }

    private void fetch(String url, boolean confirm) {
        if (busy) return;
        if (!VpnProfile.validUrl(url)) { message(R.string.vpn_bad_link); return; }
        busy = true;
        message(R.string.vpn_loading);
        IO.execute(() -> {
            try {
                VpnProfile profile = VpnProfile.fetch(url, null);
                main.post(() -> {
                    busy = false;
                    if (!alive()) return;
                    if (!confirm) {
                        saveProfile(url, profile, false);
                        return;
                    }
                    String reason = VpnText.status(activity, profile, System.currentTimeMillis());
                    new AlertDialog.Builder(activity).setTitle(R.string.vpn_import)
                            .setMessage(activity.getString(R.string.vpn_import_confirm, profile.nodes.size())
                                    + (reason == null ? "" : "\n" + reason))
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(android.R.string.ok, (dialog, which) -> saveProfile(url, profile, true))
                            .show();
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

    private void saveProfile(String url, VpnProfile profile, boolean replace) {
        change(saved -> {
            if (replace || url.equals(saved.optString("url"))) cacheProfile(saved, url, profile, replace);
        });
    }

    static void cacheProfile(JSONObject saved, String url, VpnProfile profile, boolean replace) throws JSONException {
        VpnCache.apply(saved, url, profile, replace, System.currentTimeMillis());
    }

    static VpnProfile cachedProfile(JSONObject saved) throws JSONException {
        return VpnCache.profile(VpnCache.migrate(saved));
    }

    private void server(JSONObject saved, VpnProfile profile) {
        var options = new ArrayList<CharSequence>();
        options.add(text(R.string.vpn_auto));
        for (var node : profile.nodes) {
            var tls = node.outbound().optJSONObject("tls");
            options.add(tls != null && tls.optBoolean("insecure")
                    ? node.label() + " · " + text(R.string.vpn_insecure) : node.label());
        }
        choose(R.string.vpn_server, options.toArray(new CharSequence[0]),
                saved.optInt("selected", -1) + 1, value -> change(current -> current.put("selected", value - 1)));
    }

    private void routes(JSONObject saved) {
        VpnConfig.Mode[] modes = VpnConfig.Mode.values();
        CharSequence[] choices = {text(R.string.vpn_all), text(R.string.vpn_regional), text(R.string.vpn_blocked)};
        int selected = VpnConfig.Mode.valueOf(saved.optString("mode", modes[0].name())).ordinal();
        choose(R.string.vpn_routing, choices, selected, value -> change(current -> current.put("mode", modes[value].name())));
    }

    private void dns(JSONObject saved) {
        var input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(saved.optString("doh", VpnConfig.DEFAULT_DOH));
        new AlertDialog.Builder(activity).setTitle(R.string.vpn_dns).setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    try {
                        VpnConfig.dohUri(value);
                        change(current -> current.put("doh", value));
                    } catch (IllegalArgumentException invalid) { message(R.string.vpn_bad_dns); }
                }).show();
    }

    private void split(JSONObject saved) {
        CharSequence[] options = {text(R.string.vpn_all), text(R.string.vpn_split_exclude), text(R.string.vpn_split_include)};
        JSONArray prior = saved.optJSONArray("packages");
        int selected = saved.optBoolean("allowList") ? 2 : prior != null && prior.length() > 0 ? 1 : 0;
        choose(R.string.vpn_split, options, selected, mode -> {
            if (mode == 0) {
                saveSplit(0, new JSONArray());
                return;
            }
            loadApps(saved, mode);
        });
    }

    private void loadApps(JSONObject saved, int mode) {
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
                JSONArray previous = saved.optJSONArray("packages");
                if (previous != null) for (int i = 0; i < previous.length(); i++) {
                    int at = keys.indexOf(previous.optString(i));
                    if (at >= 0) checked[at] = true;
                }
                new AlertDialog.Builder(activity).setTitle(R.string.vpn_split)
                        .setMultiChoiceItems(apps.values().toArray(new CharSequence[0]), checked,
                                (dialog, which, enabled) -> checked[which] = enabled)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                            JSONArray result = new JSONArray();
                            for (int i = 0; i < checked.length; i++) if (checked[i]) result.put(keys.get(i));
                            saveSplit(mode, result);
                        }).show();
            });
        });
    }

    private void saveSplit(int mode, JSONArray packages) {
        change(saved -> saved.put("allowList", mode == 2).put("packages", packages));
    }

    private void choose(int title, CharSequence[] options, int selected, Consumer<Integer> callback) {
        new AlertDialog.Builder(activity).setTitle(title).setSingleChoiceItems(options, selected, (dialog, item) -> {
            dialog.dismiss();
            callback.accept(item);
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void load(Consumer<JSONObject> callback) {
        IO.execute(() -> {
            try {
                JSONObject saved = store.read();
                main.post(() -> { if (alive()) callback.accept(saved); });
            } catch (Exception failure) {
                main.post(() -> message(R.string.vpn_error));
            }
        });
    }

    private void change(VpnStore.Edit edit) {
        IO.execute(() -> {
            try {
                store.edit(edit);
                main.post(() -> {
                    if (!alive()) return;
                    if (isActive(VvVpnService.state())) message(R.string.vpn_applies_next);
                    show();
                });
            } catch (Exception failure) {
                main.post(() -> message(R.string.vpn_error));
            }
        });
    }

    private boolean alive() { return !activity.isFinishing() && !activity.isDestroyed(); }
    private String text(int id) { return activity.getString(id); }
    private void message(int id) {
        if (alive()) Toast.makeText(activity, id, Toast.LENGTH_SHORT).show();
    }

    static boolean isActive(VpnSession.State state) {
        return state == VvVpnService.State.STARTING || state == VvVpnService.State.ON
                || state == VvVpnService.State.RECONNECTING;
    }

    static int stateText(VpnSession.State state) {
        return switch (state) {
            case OFF -> R.string.vpn_off;
            case STARTING -> R.string.vpn_starting;
            case ON -> R.string.vpn_on;
            case RECONNECTING -> R.string.vpn_reconnecting;
            case ERROR -> R.string.vpn_error;
        };
    }
}
