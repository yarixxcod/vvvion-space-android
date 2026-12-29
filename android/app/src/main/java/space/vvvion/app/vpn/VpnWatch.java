package space.vvvion.app.vpn;

import io.nekohasekai.libbox.CommandClient;
import io.nekohasekai.libbox.CommandClientHandler;
import io.nekohasekai.libbox.CommandClientOptions;
import io.nekohasekai.libbox.ConnectionEvents;
import io.nekohasekai.libbox.DnsQuery;
import io.nekohasekai.libbox.Libbox;
import io.nekohasekai.libbox.LogIterator;
import io.nekohasekai.libbox.OutboundGroup;
import io.nekohasekai.libbox.OutboundGroupItem;
import io.nekohasekai.libbox.OutboundGroupItemIterator;
import io.nekohasekai.libbox.OutboundGroupIterator;
import io.nekohasekai.libbox.StatusMessage;
import io.nekohasekai.libbox.StringIterator;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** What the running engine says about itself, only while the Connect screen is open: speed, the chosen server and the delays. */
final class VpnWatch implements CommandClientHandler {
    /** {@code delays}: milliseconds by the number of the server. {@code current}: that number, or -1. */
    record View(long up, long down, long upTotal, long downTotal, Map<Integer, Integer> delays, int current) { }
    static final View EMPTY = new View(0, 0, 0, 0, Map.of(), -1);

    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private final Consumer<View> tell;
    private volatile CommandClient client;
    private volatile boolean open = true;
    private volatile View view = EMPTY;

    private final Consumer<String> errors;

    private VpnWatch(Consumer<View> tell, Consumer<String> errors) { this.tell = tell; this.errors = errors; }

    static VpnWatch start(Consumer<View> tell) { return new VpnWatch(tell, null).open(); }
    /** What the engine complains about, line by line. */
    static VpnWatch errors(Consumer<String> errors) { return new VpnWatch(view -> { }, errors).open(); }

    private VpnWatch open() {
        VpnWatch watch = this;
        WORK.execute(() -> {
            if (!watch.open) return;
            try {
                // The library itself first: its parts loaded from two threads at once wait for each other for ever.
                Libbox.touch();
                CommandClientOptions options = new CommandClientOptions();
                if (watch.errors != null) options.addCommand(Libbox.CommandLog);
                else { options.addCommand(Libbox.CommandStatus); options.addCommand(Libbox.CommandGroup); }
                options.setStatusInterval(1_000_000_000L);
                CommandClient client = Libbox.newCommandClient(watch, options);
                watch.client = client;
                client.connect();
                if (!watch.open) client.disconnect();
            } catch (Exception | LinkageError notRunning) { /* the engine stopped meanwhile */ }
        });
        return watch;
    }
    void stop() {
        open = false;
        CommandClient old = client;
        client = null;
        if (old != null) WORK.execute(() -> { try { old.disconnect(); } catch (Exception gone) { /* already closed */ } });
    }
    /** Measures every server again; the automatic choice follows the result. */
    static void test() {
        WORK.execute(() -> { try { Libbox.newStandaloneCommandClient().urlTest("auto"); } catch (Exception | LinkageError notRunning) { /* nothing to measure with */ } });
    }

    private void put(View next) { view = next; if (open) tell.accept(next); }
    private static int number(String tag) {
        if (tag == null || !tag.startsWith("node-")) return -1;
        try { return Integer.parseInt(tag.substring(5)); } catch (NumberFormatException other) { return -1; }
    }

    @Override public synchronized void writeStatus(StatusMessage message) {
        put(new View(message.getUplink(), message.getDownlink(), message.getUplinkTotal(), message.getDownlinkTotal(), view.delays(), view.current()));
    }
    @Override public synchronized void writeGroups(OutboundGroupIterator groups) {
        Map<Integer, Integer> delays = new HashMap<>();
        String chosen = "", auto = "";
        while (groups.hasNext()) {
            OutboundGroup group = groups.next();
            if ("proxy".equals(group.getTag())) chosen = group.getSelected(); else if ("auto".equals(group.getTag())) auto = group.getSelected();
            for (OutboundGroupItemIterator items = group.getItems(); items.hasNext(); ) {
                OutboundGroupItem item = items.next();
                int at = number(item.getTag());
                if (at >= 0 && item.getURLTestDelay() > 0) delays.put(at, (int) item.getURLTestDelay());
            }
        }
        put(new View(view.up(), view.down(), view.upTotal(), view.downTotal(), delays, number("auto".equals(chosen) ? auto : chosen)));
    }
    @Override public void connected() { }
    @Override public void disconnected(String message) { }
    @Override public void setDefaultLogLevel(int level) { }
    @Override public void clearLogs() { }
    @Override public void writeLogs(LogIterator messages) { while (messages.hasNext()) { String line = messages.next().getMessage(); if (open && errors != null) errors.accept(line); } }
    @Override public void writeDNSQuery(DnsQuery query) { }
    @Override public void writeOutbounds(OutboundGroupItemIterator items) { }
    @Override public void initializeClashMode(StringIterator modes, String current) { }
    @Override public void updateClashMode(String mode) { }
    @Override public void writeConnectionEvents(ConnectionEvents events) { }
}
