package space.vvvion.shell.vpn;

import java.util.ArrayList;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The saved subscription copy inside the encrypted {@link VpnStore} profile. Pure JSON logic so
 * that freshness, selection and migration are covered by JVM tests.
 *
 * Schema v1 (feat/vpn): url, cache[{label, outbound}], selected, updated, quota, mode, doh,
 * packages, allowList. v2 adds: v, skipped[{label, reason, detail}], checked, refreshError.
 * Every v1 key keeps its meaning, so a v1 profile reads unchanged and the link is never dropped.
 */
final class VpnCache {
    static final int SCHEMA = 2;
    /** A copy older than this is refreshed in the background on screen open and on connect. */
    static final long FRESH_MS = 60_000;

    private VpnCache() { }

    /** Result of applying a fresh subscription to the saved copy. */
    record Change(boolean serversChanged, boolean selectionReset, String lostLabel) {}

    /** Upgrades a saved profile in place. Never removes the subscription link or user settings. */
    static JSONObject migrate(JSONObject saved) throws JSONException {
        if (saved.optInt("v", 1) >= SCHEMA) return saved;
        if (!saved.has("skipped")) saved.put("skipped", new JSONArray());
        JSONArray cache = saved.optJSONArray("cache");
        int size = cache == null ? 0 : cache.length();
        int selected = saved.optInt("selected", -1);
        if (selected < -1 || selected >= size) saved.put("selected", -1);
        if (!saved.has("checked") && saved.has("updated")) saved.put("checked", saved.optLong("updated"));
        saved.put("v", SCHEMA);
        return saved;
    }

    static boolean stale(JSONObject saved, long now) {
        long checked = saved.optLong("checked", saved.optLong("updated", 0));
        return checked <= 0 || now - checked > FRESH_MS || checked > now + FRESH_MS;
    }

    /**
     * Stores a successful (HTTP 200) answer. The answer is authoritative even when it has no
     * usable servers, so an expired plan is shown as expired instead of with stale servers.
     * The selected server is kept by its exact outbound, then by its label; otherwise Auto.
     */
    static Change apply(JSONObject saved, String url, VpnProfile profile, boolean replace, long now)
            throws JSONException {
        migrate(saved);
        boolean sameLink = url.equals(saved.optString("url"));
        VpnProfile previous = profile(saved);
        int selection = saved.optInt("selected", -1);
        VpnProfile.Node chosen = !replace && sameLink && selection >= 0 && selection < previous.nodes.size()
                ? previous.nodes.get(selection) : null;
        JSONArray nodes = new JSONArray();
        int next = -1;
        for (var node : profile.nodes) {
            if (chosen != null && next < 0 && chosen.outbound().toString().equals(node.outbound().toString())) {
                next = nodes.length();
            }
            nodes.put(VpnProfile.json("label", node.label(), "outbound", node.outbound()));
        }
        if (chosen != null && next < 0) {
            for (int i = 0; i < profile.nodes.size(); i++) {
                if (profile.nodes.get(i).label().equals(chosen.label())) { next = i; break; }
            }
        }
        boolean changed = !sameLink || !servers(previous).equals(servers(profile));
        JSONArray skipped = new JSONArray();
        for (var item : profile.skipped) {
            skipped.put(VpnProfile.json("label", item.label(), "reason", item.reason().name(), "detail", item.detail()));
        }
        saved.put("url", url).put("cache", nodes).put("selected", next).put("skipped", skipped)
                .put("updated", now).put("checked", now);
        saved.remove("refreshError");
        var quota = profile.quota;
        saved.put("quota", VpnProfile.json("upload", quota.upload(), "download", quota.download(),
                "total", quota.total(), "expire", quota.expire()));
        return new Change(changed, chosen != null && next < 0, chosen != null && next < 0 ? chosen.label() : null);
    }

    /** Records a failed refresh: the saved servers stay, only the error and check time change. */
    static void failed(JSONObject saved, String error, long now) throws JSONException {
        migrate(saved);
        saved.put("refreshError", error).put("checked", now);
    }

    static VpnProfile profile(JSONObject saved) throws JSONException {
        var nodes = new ArrayList<VpnProfile.Node>();
        JSONArray cache = saved.optJSONArray("cache");
        for (int i = 0; cache != null && i < cache.length(); i++) {
            JSONObject node = cache.getJSONObject(i);
            nodes.add(new VpnProfile.Node(node.getString("label"), node.getJSONObject("outbound")));
        }
        var skipped = new ArrayList<VpnProfile.Skipped>();
        JSONArray dropped = saved.optJSONArray("skipped");
        for (int i = 0; dropped != null && i < dropped.length(); i++) {
            JSONObject item = dropped.optJSONObject(i);
            if (item == null) continue;
            VpnProfile.Reason reason;
            try { reason = VpnProfile.Reason.valueOf(item.optString("reason")); }
            catch (IllegalArgumentException unknown) { reason = VpnProfile.Reason.INVALID; }
            skipped.add(new VpnProfile.Skipped(item.optString("label"), reason, item.optString("detail")));
        }
        JSONObject quota = saved.optJSONObject("quota");
        return new VpnProfile(nodes, skipped, new VpnProfile.Quota(number(quota, "upload"),
                number(quota, "download"), number(quota, "total"), number(quota, "expire")));
    }

    /** Label of the selected server, or null for Auto. */
    static String selectedLabel(JSONObject saved) {
        JSONArray cache = saved.optJSONArray("cache");
        int selected = saved.optInt("selected", -1);
        if (cache == null || selected < 0 || selected >= cache.length()) return null;
        JSONObject node = cache.optJSONObject(selected);
        return node == null ? null : node.optString("label");
    }

    private static String servers(VpnProfile profile) {
        StringBuilder all = new StringBuilder();
        for (var node : profile.nodes) all.append(node.outbound()).append('\n');
        return all.toString();
    }

    private static Long number(JSONObject object, String key) {
        return object != null && object.has(key) && !object.isNull(key) ? object.optLong(key) : null;
    }
}
