package space.vvvion.app.vpn;

import android.net.DnsResolver;
import android.net.Network;
import android.os.Build;
import android.os.CancellationSignal;
import android.system.ErrnoException;

import io.nekohasekai.libbox.ExchangeContext;
import io.nekohasekai.libbox.LocalDNSTransport;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Names asked the way the phone itself asks them, on the network under the VPN. Without this the engine looks for
 * /etc/resolv.conf, which Android does not have, and a provider that blocks public DNS leaves the servers without addresses.
 */
final class VpnDns implements LocalDNSTransport {
    private static final int NXDOMAIN = 3, SERVFAIL = 2;
    private final Supplier<Network> network;

    VpnDns(Supplier<Network> network) { this.network = network; }

    private Network now() throws Exception {
        Network current = network.get();
        if (current == null) throw new java.io.IOException("No network");
        return current;
    }

    @Override public boolean raw() { return Build.VERSION.SDK_INT >= 29; }

    @Override public void exchange(ExchangeContext context, byte[] message) throws Exception {
        if (Build.VERSION.SDK_INT < 29) throw new java.io.IOException("Unavailable");
        CancellationSignal stop = new CancellationSignal();
        CountDownLatch done = new CountDownLatch(1);
        // One of the two: an answer that comes after the time is over must not touch the closed question.
        java.util.concurrent.atomic.AtomicBoolean told = new java.util.concurrent.atomic.AtomicBoolean();
        DnsResolver.getInstance().rawQuery(now(), message, DnsResolver.FLAG_NO_RETRY, Runnable::run, stop, new DnsResolver.Callback<byte[]>() {
            @Override public void onAnswer(byte[] answer, int code) {
                if (!told.compareAndSet(false, true)) return;
                if (code == 0) context.rawSuccess(answer); else context.errorCode(code);
                done.countDown();
            }
            @Override public void onError(DnsResolver.DnsException error) {
                if (!told.compareAndSet(false, true)) return;
                if (error.getCause() instanceof ErrnoException cause) context.errnoCode(cause.errno); else context.errorCode(SERVFAIL);
                done.countDown();
            }
        });
        if (!done.await(5, TimeUnit.SECONDS) && told.compareAndSet(false, true)) { stop.cancel(); context.errorCode(SERVFAIL); }
    }

    /** Android before 10: only addresses. */
    @Override public void lookup(ExchangeContext context, String kind, String domain) throws Exception {
        try {
            StringBuilder found = new StringBuilder();
            for (InetAddress address : now().getAllByName(domain.endsWith(".") ? domain.substring(0, domain.length() - 1) : domain)) {
                if (kind.endsWith("4") != address instanceof Inet4Address) continue;
                if (found.length() > 0) found.append('\n');
                found.append(address.getHostAddress());
            }
            context.success(found.toString());
        } catch (java.net.UnknownHostException absent) { context.errorCode(NXDOMAIN); }
    }
}
