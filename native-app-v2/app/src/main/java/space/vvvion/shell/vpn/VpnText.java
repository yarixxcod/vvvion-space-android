package space.vvvion.shell.vpn;

import android.content.Context;

import space.vvvion.shell.R;

/** Human-readable VPN status, subscription and error texts shared by the screen and the bridge. */
final class VpnText {
    private VpnText() { }

    static int stateText(VpnSession.State state) {
        return switch (state) {
            case OFF -> R.string.vpn_off;
            case STARTING -> R.string.vpn_starting;
            case ON -> R.string.vpn_on;
            case RECONNECTING -> R.string.vpn_reconnecting;
            case ERROR -> R.string.vpn_error;
        };
    }

    static String updatedAgo(Context context, long updated, long now) {
        if (updated <= 0) return "";
        long minutes = Math.max(0, (now - updated) / 60_000);
        if (minutes < 1) return context.getString(R.string.vpn_updated_now);
        if (minutes < 120) return context.getString(R.string.vpn_updated_minutes, (int) minutes);
        return context.getString(R.string.vpn_updated_hours, (int) (minutes / 60));
    }

    /** Explains why there is nothing to connect to, or returns null when servers exist. */
    static String status(Context context, VpnProfile profile, long now) {
        return switch (profile.status(now)) {
            case OK -> null;
            case EXPIRED -> context.getString(R.string.vpn_status_expired);
            case TRAFFIC_USED -> context.getString(R.string.vpn_status_traffic);
            case UNSUPPORTED_ONLY -> context.getString(R.string.vpn_status_unsupported);
            case EMPTY -> context.getString(R.string.vpn_status_empty);
        };
    }

    static String reason(Context context, VpnProfile.Skipped item) {
        return switch (item.reason()) {
            case PROTOCOL -> context.getString(R.string.vpn_reason_protocol, item.detail().toUpperCase(java.util.Locale.ROOT));
            case PINNED_CERT -> context.getString(R.string.vpn_reason_pinned);
            case OBFS -> context.getString(R.string.vpn_reason_obfs);
            case TRANSPORT -> context.getString(R.string.vpn_reason_transport);
            case FLOW -> context.getString(R.string.vpn_reason_flow);
            case SECURITY -> context.getString(R.string.vpn_reason_security);
            case INVALID -> context.getString(R.string.vpn_reason_invalid);
        };
    }

    static String refreshError(Context context, String code) {
        if (code == null || code.isEmpty()) return null;
        if (VpnSubscription.REVOKED.equals(code)) return context.getString(R.string.vpn_refresh_revoked);
        if (VpnSubscription.LIMIT.equals(code)) return context.getString(R.string.vpn_refresh_limit);
        return context.getString(R.string.vpn_refresh_failed);
    }

    static String problem(Context context, VpnSession.Problem problem) {
        return switch (problem) {
            case NONE -> null;
            case PERMISSION -> context.getString(R.string.vpn_problem_permission);
            case NO_PROFILE -> context.getString(R.string.vpn_problem_no_profile);
            case EMPTY_PROFILE -> context.getString(R.string.vpn_problem_empty);
            case NETWORK -> context.getString(R.string.vpn_problem_network);
            case ENGINE -> context.getString(R.string.vpn_problem_engine);
        };
    }
}
