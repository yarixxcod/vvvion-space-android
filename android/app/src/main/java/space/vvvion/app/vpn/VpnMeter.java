package space.vvvion.app.vpn;

import android.content.Context;
import android.content.SharedPreferences;

import io.nekohasekai.libbox.CommandClient;
import io.nekohasekai.libbox.CommandClientHandler;
import io.nekohasekai.libbox.CommandClientOptions;
import io.nekohasekai.libbox.Connection;
import io.nekohasekai.libbox.ConnectionEvent;
import io.nekohasekai.libbox.ConnectionEventIterator;
import io.nekohasekai.libbox.ConnectionEvents;
import io.nekohasekai.libbox.DnsQuery;
import io.nekohasekai.libbox.Libbox;
import io.nekohasekai.libbox.LogIterator;
import io.nekohasekai.libbox.OutboundGroupIterator;
import io.nekohasekai.libbox.OutboundGroupItemIterator;
import io.nekohasekai.libbox.StatusMessage;
import io.nekohasekai.libbox.StringIterator;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Counts what goes through the servers of the VVVion subscription while the tunnel is up; sites that go directly are not counted. The sums only grow and
 * belong to one link, so a report sent twice changes nothing. Subscriptions of other services are neither counted nor reported, and the report holds two
 * numbers: no addresses and no names of sites.
 */
final class VpnMeter implements CommandClientHandler {
    static final String OWN = "https://vvvion.space/api/vpn/";
    private static final long SEND_BYTES = 20L * 1024 * 1024;
    private static final ScheduledExecutorService WORK = Executors.newSingleThreadScheduledExecutor(run -> { Thread thread = new Thread(run, "vpn-meter"); thread.setDaemon(true); return thread; });
    private static VpnMeter now;

    /** The part of a VVVion link that names the subscription, or null for any other address. */
    static String tokenOf(String url) {
        if (url == null || !url.startsWith(OWN)) return null;
        String token = url.substring(OWN.length());
        int end = token.indexOf('?');
        if (end >= 0) token = token.substring(0, end);
        return token.matches("[A-Za-z0-9_-]{16,128}") ? token : null;
    }

    /** Traffic of the last day by hour, "hour:bytes" one after another; it stays on the phone and is only for the picture. */
    static String withHour(String old, long hour, long bytes) {
        java.util.TreeMap<Long, Long> all = readHours(old);
        all.merge(hour, bytes, Long::sum);
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Long, Long> one : all.tailMap(hour - 25).entrySet()) out.append(out.length() == 0 ? "" : " ").append(one.getKey()).append(':').append(one.getValue());
        return out.toString();
    }
    static java.util.TreeMap<Long, Long> readHours(String text) {
        java.util.TreeMap<Long, Long> all = new java.util.TreeMap<>();
        for (String one : text.split(" ")) { int at = one.indexOf(':'); if (at > 0) try { all.put(Long.parseLong(one.substring(0, at)), Long.parseLong(one.substring(at + 1))); } catch (NumberFormatException broken) { /* skipped */ } }
        return all;
    }
    static Map<Long, Long> hours(Context context) { return readHours(context.getSharedPreferences("vpnMeter", Context.MODE_PRIVATE).getString("hours", "")); }

    /** What every open connection has given so far, and the sums of all of them. Knows nothing of the engine, so it can be tested. */
    static final class Sums {
        private final Map<String, long[]> open = new HashMap<>();
        long up, down;
        void opened(String id, boolean direct, long upTotal, long downTotal) {
            long[] known = open.get(id);
            if (known == null) open.put(id, known = new long[]{0, 0, direct ? 1 : 0});
            add(known, upTotal - known[0], downTotal - known[1]);
        }
        void moved(String id, long upDelta, long downDelta) { long[] known = open.get(id); if (known != null) add(known, upDelta, downDelta); }
        void closed(String id) { open.remove(id); }
        private void add(long[] known, long upDelta, long downDelta) {
            if (upDelta > 0) { known[0] += upDelta; if (known[2] == 0) up += upDelta; }
            if (downDelta > 0) { known[1] += downDelta; if (known[2] == 0) down += downDelta; }
        }
    }

    private final Context app;
    private final String token;
    private final SharedPreferences prefs;
    private final Sums sums = new Sums();
    private String source = "";
    private long upBefore, downBefore;
    private volatile CommandClient client;
    private volatile boolean open = true;
    /** Only in the queue of the work. Without the sums of before nothing may be written. */
    private boolean ready;
    private ScheduledFuture<?> keeper;
    private long sentAt;

    private VpnMeter(Context app, String token) {
        this.app = app;
        this.token = token;
        prefs = app.getSharedPreferences("vpnMeter", Context.MODE_PRIVATE);
    }
    /** In the queue of the work, after the meter before this one has written its last sums: read earlier, they would be lost. */
    private synchronized void recall() {
        String mark = Integer.toHexString(token.hashCode());
        if (!mark.equals(prefs.getString("mark", null)) || prefs.getString("source", null) == null)
            prefs.edit().clear().putString("mark", mark).putString("source", UUID.randomUUID().toString()).apply();
        source = prefs.getString("source", "");
        upBefore = prefs.getLong("up", 0);
        downBefore = prefs.getLong("down", 0);
    }

    /** The engine has started with this subscription. */
    static synchronized void begin(Context context, String url) {
        end();
        String token = tokenOf(url);
        if (token == null) return;
        VpnMeter meter = now = new VpnMeter(context.getApplicationContext(), token);
        WORK.execute(meter::connect);
    }
    static synchronized void end() {
        VpnMeter old = now;
        now = null;
        if (old != null) old.stop();
    }

    private void connect() {
        if (!open) return;
        recall();
        ready = true;
        try {
            Libbox.touch();
            CommandClientOptions options = new CommandClientOptions();
            options.addCommand(Libbox.CommandConnections);
            options.setStatusInterval(3_000_000_000L);
            CommandClient made = Libbox.newCommandClient(this, options);
            client = made;
            made.connect();
            if (!open) made.disconnect();
        } catch (Exception | LinkageError notRunning) { /* the engine stopped meanwhile */ }
        keeper = WORK.scheduleWithFixedDelay(() -> keep(false), 30, 30, TimeUnit.SECONDS);
    }
    private void stop() {
        open = false;
        WORK.execute(() -> {
            if (keeper != null) keeper.cancel(false);
            CommandClient old = client;
            client = null;
            if (old != null) try { old.disconnect(); } catch (Exception gone) { /* already closed */ }
            keep(true);
        });
    }
    /** Keeps the sums, and reports them every five minutes, after every 20 MB and at the end. */
    private void keep(boolean last) {
        if (!ready) return;
        long up, down;
        synchronized (this) { up = upBefore + sums.up; down = downBefore + sums.down; }
        long moved = up + down - prefs.getLong("up", 0) - prefs.getLong("down", 0);
        SharedPreferences.Editor edit = prefs.edit().putLong("up", up).putLong("down", down);
        if (moved > 0) edit.putString("hours", withHour(prefs.getString("hours", ""), System.currentTimeMillis() / 3_600_000L, moved));
        edit.apply();
        long fresh = up + down - prefs.getLong("sent", 0);
        long now = System.currentTimeMillis();
        if (fresh <= 0 || !last && fresh < SEND_BYTES && now - sentAt < 5 * 60_000) return;
        sentAt = now;
        if (CabinetKt.reportTraffic(app, token, source, up, down)) prefs.edit().putLong("sent", up + down).apply();
    }

    @Override public synchronized void writeConnectionEvents(ConnectionEvents events) {
        if (!open || events == null) return;
        for (ConnectionEventIterator all = events.iterator(); all.hasNext(); ) {
            ConnectionEvent event = all.next();
            Connection connection = event.getConnection();
            if (connection != null) sums.opened(event.getID(), "direct".equals(connection.getOutbound()), connection.getUplinkTotal(), connection.getDownlinkTotal());
            if (event.getType() == Libbox.ConnectionEventUpdate) sums.moved(event.getID(), event.getUplinkDelta(), event.getDownlinkDelta());
            if (event.getType() == Libbox.ConnectionEventClosed) sums.closed(event.getID());
        }
    }
    @Override public void writeStatus(StatusMessage message) { }
    @Override public void writeGroups(OutboundGroupIterator groups) { }
    @Override public void connected() { }
    @Override public void disconnected(String message) { }
    @Override public void setDefaultLogLevel(int level) { }
    @Override public void clearLogs() { }
    @Override public void writeLogs(LogIterator messages) { }
    @Override public void writeOutbounds(OutboundGroupItemIterator items) { }
    @Override public void writeDNSQuery(DnsQuery query) { }
    @Override public void initializeClashMode(StringIterator modes, String current) { }
    @Override public void updateClashMode(String mode) { }
}
