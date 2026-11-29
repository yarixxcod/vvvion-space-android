package space.vvvion.app.vpn;

import org.json.JSONObject;

/**
 * VVVion Connect status of the account signed in on the site, read through the page's own
 * read-only server function (the same one VVVion Desktop uses, see vv-bridge.js
 * __vvVpnAccount). Only a token of the exact subscription form is turned into a link.
 */
final class VpnAccount {
    enum State { GUEST, NONE, UNAVAILABLE, READY, EXPIRED, BLOCKED, EXHAUSTED }

    final State state;
    /** Subscription link of the account, or null. */
    final String url;

    private VpnAccount(State state, String url) {
        this.state = state;
        this.url = url;
    }

    static VpnAccount parse(JSONObject response, long nowMillis) {
        if (response == null) return new VpnAccount(State.UNAVAILABLE, null);
        switch (response.optString("state")) {
            case "guest": return new VpnAccount(State.GUEST, null);
            case "none": return new VpnAccount(State.NONE, null);
            case "plan": break;
            default: return new VpnAccount(State.UNAVAILABLE, null);
        }
        String token = response.isNull("token") ? null : response.optString("token", null);
        String url = token == null ? null : "https://vvvion.space/api/vpn/" + token;
        if (url != null && !VpnProfile.validUrl(url)) return new VpnAccount(State.UNAVAILABLE, null);
        if (response.optBoolean("blocked")) return new VpnAccount(State.BLOCKED, url);
        JSONObject quota = response.optJSONObject("quota");
        long expire = quota == null || quota.isNull("expire") ? 0 : quota.optLong("expire");
        if (!response.optBoolean("active") || expire > 0 && expire * 1000 <= nowMillis) {
            return new VpnAccount(State.EXPIRED, url);
        }
        if (quota != null && !quota.isNull("total") && quota.optLong("total") > 0) {
            long used = (quota.isNull("upload") ? 0 : quota.optLong("upload"))
                    + (quota.isNull("download") ? 0 : quota.optLong("download"));
            if (used >= quota.optLong("total")) return new VpnAccount(State.EXHAUSTED, url);
        }
        return url == null ? new VpnAccount(State.NONE, null) : new VpnAccount(State.READY, url);
    }
}
