package space.vvvion.shell.vpn;

/**
 * Process-only grant. Never write it, or profile contents, to an Intent or disk.
 * The service expires a running tunnel even after its activity is gone.
 */
final class AccountVpnLease {
    static final long START_WINDOW_MS = 30_000L;
    static final long RECHECK_WINDOW_MS = 120_000L;
    static final AccountVpnLease SHARED = new AccountVpnLease();

    static final class Grant {
        final VpnProfile profile;
        final String proof;
        final long expiresAt;
        final long startUntil;
        final long validUntilElapsed;
        Grant(VpnProfile profile, String proof, long expiresAt, long startUntil, long validUntilElapsed) {
            this.profile = profile;
            this.proof = proof;
            this.expiresAt = expiresAt;
            this.startUntil = startUntil;
            this.validUntilElapsed = validUntilElapsed;
        }
    }

    private Grant pending;
    // Do not retain the plaintext profile here after the VPN worker has consumed it.
    private String runningProof;
    private long runningExpiresAt;
    private long runningExpiresElapsed;
    private long recheckBy;

    synchronized boolean stage(VpnProfile profile, String proof, long expiry, long now, long elapsed) {
        if (profile == null || profile.nodes.size() != 1 || proof == null || expiry <= now ||
                now < 0 || elapsed < 0 || runningProof != null) return false;
        pending = new Grant(profile, proof, expiry, elapsed + START_WINDOW_MS, elapsed + (expiry - now));
        return true;
    }

    synchronized Grant take(long now, long elapsed) {
        Grant value = pending;
        pending = null;
        if (value == null || elapsed >= value.startUntil || now >= value.expiresAt || elapsed >= value.validUntilElapsed) return null;
        runningProof = value.proof;
        runningExpiresAt = value.expiresAt;
        runningExpiresElapsed = value.validUntilElapsed;
        recheckBy = elapsed + RECHECK_WINDOW_MS;
        return value;
    }

    synchronized boolean renew(String proof, long expiry, long now, long elapsed) {
        if (!allowed(now, elapsed) || !java.util.Objects.equals(runningProof, proof) || expiry <= now) return false;
        // Status may shorten the validity but never extend the lifetime of an already-issued key.
        runningExpiresAt = Math.min(runningExpiresAt, expiry);
        runningExpiresElapsed = Math.min(runningExpiresElapsed, elapsed + (expiry - now));
        recheckBy = elapsed + RECHECK_WINDOW_MS;
        return true;
    }

    synchronized boolean allowed(long now, long elapsed) {
        return runningProof != null && now < runningExpiresAt && elapsed < runningExpiresElapsed && elapsed < recheckBy;
    }

    synchronized void dropPending() { pending = null; }

    synchronized void clear() {
        pending = null;
        runningProof = null;
        runningExpiresAt = 0;
        runningExpiresElapsed = 0;
        recheckBy = 0;
    }
}
