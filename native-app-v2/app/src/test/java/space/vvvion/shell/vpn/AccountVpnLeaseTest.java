package space.vvvion.shell.vpn;

import org.junit.Test;
import static org.junit.Assert.*;

public class AccountVpnLeaseTest {
    private static final long NOW = 1_000_000L;
    private static final long ELAPSED = 10_000L;
    private static final long EXP = NOW + 600_000L;
    private static VpnProfile profile() throws Exception {
        return VpnProfile.parse("hysteria2://example-auth@vpn.example.test:443?sni=vpn.example.test#Sample", null);
    }

    @Test public void singleUseAndClear() throws Exception {
        AccountVpnLease lease = new AccountVpnLease();
        assertTrue(lease.stage(profile(), "scope-a", EXP, NOW, ELAPSED));
        assertNotNull(lease.take(NOW + 100, ELAPSED + 100));
        assertNull(lease.take(NOW + 101, ELAPSED + 101));
        assertTrue(lease.allowed(NOW + 110L, ELAPSED + 110L));
        lease.clear();
        assertFalse(lease.allowed(NOW + 111L, ELAPSED + 111L));
    }

    @Test public void stalePendingGrantNeverStarts() throws Exception {
        AccountVpnLease lease = new AccountVpnLease();
        assertTrue(lease.stage(profile(), "scope-a", EXP, NOW, ELAPSED));
        assertNull(lease.take(NOW + AccountVpnLease.START_WINDOW_MS, ELAPSED + AccountVpnLease.START_WINDOW_MS));
    }

    @Test public void leaseRequiresMatchingProofAndStopsWithoutRecheck() throws Exception {
        AccountVpnLease lease = new AccountVpnLease();
        assertTrue(lease.stage(profile(), "scope-a", EXP, NOW, ELAPSED));
        assertNotNull(lease.take(NOW, ELAPSED));
        assertFalse(lease.renew("scope-b", EXP, NOW + 20_000, ELAPSED + 20_000));
        assertTrue(lease.renew("scope-a", EXP, NOW + 20_000, ELAPSED + 20_000));
        assertTrue(lease.allowed(NOW + 139_999, ELAPSED + 139_999));
        assertFalse(lease.allowed(NOW + 140_000, ELAPSED + 140_000));
    }

    @Test public void clockRollbackCannotExtendSharedKeyExpiry() throws Exception {
        AccountVpnLease lease = new AccountVpnLease();
        assertTrue(lease.stage(profile(), "scope-a", NOW + 40_000, NOW, ELAPSED));
        assertNotNull(lease.take(NOW, ELAPSED));
        assertTrue(lease.renew("scope-a", EXP, 0, ELAPSED + 5_000));
        assertFalse(lease.allowed(0, ELAPSED + 40_000));
    }
}
