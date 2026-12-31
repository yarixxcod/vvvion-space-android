package space.vvvion.app.vpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import io.nekohasekai.libbox.BridgeOptions;
import io.nekohasekai.libbox.BridgeSession;
import io.nekohasekai.libbox.CommandServer;
import io.nekohasekai.libbox.CommandServerHandler;
import io.nekohasekai.libbox.ConnectionOwner;
import io.nekohasekai.libbox.InterfaceUpdateListener;
import io.nekohasekai.libbox.Libbox;
import io.nekohasekai.libbox.LocalDNSTransport;
import io.nekohasekai.libbox.NeighborUpdateListener;
import io.nekohasekai.libbox.NetworkInterfaceIterator;
import io.nekohasekai.libbox.OverrideOptions;
import io.nekohasekai.libbox.PlatformInterface;
import io.nekohasekai.libbox.PlatformUser;
import io.nekohasekai.libbox.RoutePrefixIterator;
import io.nekohasekai.libbox.SetupOptions;
import io.nekohasekai.libbox.ShellSession;
import io.nekohasekai.libbox.StringIterator;
import io.nekohasekai.libbox.SystemProxyStatus;
import io.nekohasekai.libbox.TunOptions;
import io.nekohasekai.libbox.WIFIState;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

public final class VvVpnService extends VpnService implements PlatformInterface, CommandServerHandler {
    public static final String OPEN = "space.vvvion.app.action.VPN";
    private static final String CONNECT = "space.vvvion.app.action.VPN_CONNECT";
    private static final String STOP = "space.vvvion.app.action.VPN_STOP";
    private static final String RESTART = "space.vvvion.app.action.VPN_RESTART";
    private static final String NEXT = "space.vvvion.app.action.VPN_NEXT";
    private static final String CHANNEL = "vpn";
    private static final int NOTICE = 5321;
    private static final String TAG = "VVVpn";
    private static final ScheduledExecutorService WORK = Executors.newSingleThreadScheduledExecutor();
    private static final java.util.concurrent.ExecutorService NOTES = Executors.newSingleThreadExecutor();
    private static final OkHttpClient PROBE = new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false)
            .proxy(java.net.Proxy.NO_PROXY).callTimeout(6, TimeUnit.SECONDS).build();

    /** Kept as an alias so callers read VvVpnService.State; transitions live in VpnSession. */
    public static final class State {
        public static final VpnSession.State OFF = VpnSession.State.OFF;
        public static final VpnSession.State STARTING = VpnSession.State.STARTING;
        public static final VpnSession.State ON = VpnSession.State.ON;
        public static final VpnSession.State RECONNECTING = VpnSession.State.RECONNECTING;
        public static final VpnSession.State ERROR = VpnSession.State.ERROR;
        private State() { }
    }
    private static final VpnSession session = VpnSession.SHARED;
    static {
        // UI listeners (screen, tile, bridge) always run on the main thread.
        session.deliverOn(new android.os.Handler(android.os.Looper.getMainLooper())::post);
    }

    public static void addListener(VpnSession.Listener listener) { session.addListener(listener); }
    public static void removeListener(VpnSession.Listener listener) { session.removeListener(listener); }
    public static VpnSession.Problem problem() { return session.problem(); }
    private static volatile boolean alwaysOn;
    private static volatile boolean lockdown;
    private volatile boolean destroyed;
    private final Object resources = new Object();
    private volatile Network upstream;
    private volatile LinkProperties upstreamLinks;
    private volatile InterfaceUpdateListener monitor;
    private volatile Call probe;
    private final Call[] subscriptionCall = new Call[1];
    private ParcelFileDescriptor tun;
    private CommandServer core;
    private int owner = -1;
    private ConnectivityManager networkManager;
    private ConnectivityManager.NetworkCallback networks;
    private JSONArray packages;
    private boolean allowList;
    private int attempts;
    // The journal: what the connection is doing now and since when.
    private static volatile String server = "";
    private volatile long upSince, lostSince, networkSince;
    private volatile VpnJournal.Cause ending = VpnJournal.Cause.SYSTEM;
    private volatile java.util.concurrent.ScheduledFuture<?> nextProbe;
    private VpnWatch complaints;
    private static volatile VpnReason reason = VpnReason.NONE;
    private static volatile String complaint = "";

    /** Why nothing goes through while the state is RECONNECTING. */
    static VpnReason reason() { return reason; }
    static String complaint() { return complaint; }
    /** The server of the connection, as the person sees its name. */
    public static String where() { return server; }
    private static void forget() { reason = VpnReason.NONE; complaint = ""; }
    /** Only complaints about the way to the server: a site that is down says nothing about it. */
    private static void hear(String line) {
        if (session.state() == State.ON || line == null || !line.contains("outbound/") && !line.contains("endpoint/") && !line.contains("dns")) return;
        VpnReason found = VpnReason.of(line);
        if (found == VpnReason.NONE) return;
        // The answer "wrong password" says more than the silence that comes after it.
        if (reason != VpnReason.NONE && found == VpnReason.SILENT) return;
        reason = found;
        complaint = VpnReason.shown(line);
    }
    private synchronized void listen(boolean on) {
        VpnWatch old = complaints;
        complaints = null;
        if (old != null) old.stop();
        forget();
        if (on) complaints = VpnWatch.errors(VvVpnService::hear);
    }

    private String net() {
        Network current = upstream;
        NetworkCapabilities can = current == null || networkManager == null ? null : networkManager.getNetworkCapabilities(current);
        return can == null ? "" : can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi" : can.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "mobile" : "other";
    }
    private void note(VpnJournal.Kind kind, VpnJournal.Cause cause, long ms) {
        VpnJournal.Event event = new VpnJournal.Event(System.currentTimeMillis(), kind, cause, server, net(), ms);
        Context app = getApplicationContext();
        NOTES.execute(() -> VpnJournal.add(app, event));
    }
    private void noteEnd(VpnJournal.Kind kind, VpnJournal.Cause cause) {
        if (upSince == 0 && kind == VpnJournal.Kind.OFF) return;
        note(kind, cause, upSince == 0 ? 0 : System.currentTimeMillis() - upSince);
        upSince = lostSince = 0;
    }
    /** Why the tunnel is silent: no network, a network without the Internet, or the server. */
    private VpnJournal.Cause why() {
        Network current = upstream;
        if (current == null) return VpnJournal.Cause.NETWORK_GONE;
        if (System.currentTimeMillis() - networkSince < 20_000) return VpnJournal.Cause.NETWORK_CHANGED;
        for (String host : new String[]{"1.1.1.1", "77.88.8.8", "8.8.8.8"}) {
            try (java.net.Socket socket = new java.net.Socket()) {
                socket.bind(null);
                if (!protect(socket)) continue;
                current.bindSocket(socket);
                socket.connect(new java.net.InetSocketAddress(host, 53), 2_000);
                return VpnJournal.Cause.SERVER;
            } catch (IOException | RuntimeException closed) { /* the next address */ }
        }
        return VpnJournal.Cause.NO_INTERNET;
    }

    public static VpnSession.State state() { return session.state(); }
    static boolean alwaysOn() { return alwaysOn; }
    static boolean lockdown() { return lockdown; }

    public static void connect(Context context) {
        Intent request = new Intent(context, VvVpnService.class).setAction(CONNECT);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(request);
        else context.startService(request);
    }

    /** Another server or another rule was chosen: the running connection starts again with it. */
    public static void restart(Context context) {
        context.startService(new Intent(context, VvVpnService.class).setAction(RESTART));
    }

    /**
     * Disconnect goes through the running service so the TUN descriptor is closed by its owner.
     * stopService() alone is not enough: Android keeps an established VpnService bound, so
     * onDestroy() never ran and the tunnel stayed up. The tile and the notification use the same
     * STOP action. If Android refuses the start (no service, app in background), nothing is running
     * that could hold a tunnel, and the shared state is reset directly.
     */
    public static void disconnect(Context context) {
        session.stop();
        try {
            context.startService(new Intent(context, VvVpnService.class).setAction(STOP));
        } catch (IllegalStateException | SecurityException notRunning) {
            // Background start limits apply only when no foreground VPN service exists.
        }
    }

    private static boolean told;
    /** The widget learns every change, the end of the connection too: this listener lives as long as the app. */
    private void tellWidget() {
        if (told) return;
        told = true;
        Context app = getApplicationContext();
        addListener(state -> space.vvvion.app.Deck.vpn(app, state));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        tellWidget();
        String action = intent == null ? null : intent.getAction();
        android.util.Log.d(TAG, "start command " + action + " state=" + session.state());
        if (STOP.equals(action)) {
            ending = VpnJournal.Cause.USER;
            teardown();
            return START_NOT_STICKY;
        }
        if (RESTART.equals(action) || NEXT.equals(action)) {
            if (VpnSession.active(session.state())) {
                Call checking = probe;
                if (checking != null) checking.cancel();
                WORK.execute(() -> restartTunnel(NEXT.equals(action)));
                return START_STICKY;
            }
        }
        int task = session.start();
        if (task < 0) return START_STICKY;
        destroyed = false;
        ending = VpnJournal.Cause.SYSTEM;
        upSince = lostSince = 0;
        // prepare() also makes this app the current VPN app for this boot when the user has
        // consented before; Android allows the systemExempted foreground type only after that.
        boolean consented = prepare(this) == null;
        try {
            foreground();
        } catch (RuntimeException failure) {
            android.util.Log.w(TAG, "foreground refused: " + failure);
            session.fail(task, consented ? VpnSession.Problem.ENGINE : VpnSession.Problem.PERMISSION);
            stopSelf();
            return START_NOT_STICKY;
        }
        WORK.execute(() -> startTunnel(task));
        return START_STICKY;
    }

    /**
     * Stops the connection now. Runs on the main thread, never waits for the worker executor
     * (a hung engine start must not block Disconnect), and is safe to call repeatedly and on a
     * service that was created only to receive STOP: no startForeground() happens here.
     */
    private void teardown() {
        if (session.stop()) android.util.Log.i(TAG, "teardown");
        VpnMeter.end();
        listen(false);
        noteEnd(VpnJournal.Kind.OFF, ending);
        session.stop();
        cancelCalls();
        alwaysOn = false;
        lockdown = false;
        ParcelFileDescriptor descriptor;
        CommandServer engine;
        synchronized (resources) {
            descriptor = tun;
            engine = core;
            tun = null;
            core = null;
            owner = -1;
        }
        // Closing the descriptor removes the system VPN immediately; Android then unbinds the service.
        closeQuietly(descriptor);
        unregisterMonitor();
        if (engine != null) {
            Thread closer = new Thread(() -> closeEngine(engine), "vpn-teardown");
            closer.setDaemon(true);
            closer.start();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void cancelCalls() {
        Call active = probe;
        if (active != null) active.cancel();
        synchronized (subscriptionCall) {
            if (subscriptionCall[0] != null) subscriptionCall[0].cancel();
        }
    }

    private static void closeEngine(CommandServer engine) {
        try { engine.closeService(); } catch (Exception ignored) { }
        try { engine.close(); } catch (Exception ignored) { }
    }

    private static void closeQuietly(ParcelFileDescriptor descriptor) {
        if (descriptor == null) return;
        try { descriptor.close(); } catch (IOException ignored) { }
    }

    private void foreground() {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "VVVion Connect",
                    NotificationManager.IMPORTANCE_LOW));
        }
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTICE, notification(State.STARTING), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
        } else {
            startForeground(NOTICE, notification(State.STARTING));
        }
    }

    private Notification notification(VpnSession.State value) {
        var open = new Intent(OPEN).setClassName(getPackageName(), getPackageName() + ".MainActivity");
        var stop = new Intent(this, VvVpnService.class).setAction(STOP);
        PendingIntent settings = PendingIntent.getActivity(this, NOTICE, open, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent disconnect = PendingIntent.getService(this, NOTICE, stop, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent another = PendingIntent.getService(this, NOTICE + 1, new Intent(this, VvVpnService.class).setAction(NEXT), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        String place = server;
        // Buttons without a picture are drawn empty by some phones.
        return builder.setSmallIcon(space.vvvion.app.R.drawable.ic_vpn)
                .setContentTitle("VVVion Connect").setContentText(getString(VpnScreen.stateText(value)) + (place.isEmpty() ? "" : " · " + place))
                .setContentIntent(settings).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .addAction(action(space.vvvion.app.R.drawable.ic_power, space.vvvion.app.R.string.vpn_disconnect, disconnect))
                .addAction(action(space.vvvion.app.R.drawable.ic_swap, space.vvvion.app.R.string.vpn_next_server, another)).build();
    }

    private Notification.Action action(int icon, int title, PendingIntent run) {
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), getString(title), run).build();
    }

    private void publish(int task, VpnSession.State value) {
        if (session.publish(task, value) && session.current(task)) {
            getSystemService(NotificationManager.class).notify(NOTICE, notification(value));
        }
    }

    private void startTunnel(int task) {
        VpnSession.Problem reason = VpnSession.Problem.ENGINE;
        try {
            if (!session.current(task)) return;
            if (prepare(this) != null) {
                reason = VpnSession.Problem.PERMISSION;
                throw new IOException("VPN permission required");
            }
            VpnStore storage = new VpnStore(this);
            JSONObject saved = storage.read();
            String url = saved.optString("url");
            if (!VpnProfile.validUrl(url)) {
                reason = VpnSession.Problem.NO_PROFILE;
                throw new IOException("Missing profile");
            }
            VpnCache.migrate(saved);
            VpnProfile profile = VpnCache.profile(saved);
            if (profile.nodes.isEmpty()) {
                // Nothing saved to connect with: wait for the subscription once.
                VpnSubscription.Result result = VpnSubscription.refreshNow(this, subscriptionCall);
                if (!session.current(task)) return;
                saved = storage.read();
                profile = VpnCache.profile(saved);
                if (result.outcome() == VpnSubscription.Outcome.FAILED && profile.nodes.isEmpty()) {
                    reason = VpnSubscription.NETWORK.equals(result.error())
                            ? VpnSession.Problem.NETWORK : VpnSession.Problem.EMPTY_PROFILE;
                    throw new IOException("Subscription refresh failed");
                }
            } else {
                // Connect with the saved copy now; a stale copy is refreshed in the background.
                VpnSubscription.refresh(this, false);
            }
            if (profile.nodes.isEmpty()) {
                reason = VpnSession.Problem.EMPTY_PROFILE;
                throw new IOException("No supported servers");
            }
            if (!session.current(task)) return;
            String chosen = VpnCache.selectedLabel(saved);
            server = chosen == null ? "" : chosen;
            packages = saved.optJSONArray("packages");
            allowList = saved.optBoolean("allowList");
            File base = new File(getNoBackupFilesDir(), "libbox");
            if (!base.isDirectory() && !base.mkdirs()) throw new IOException("Cannot create engine directory");
            File rules = installRules(base);
            // The library itself before any part of it, as in VpnWatch.
            Libbox.touch();
            SetupOptions setup = new SetupOptions();
            setup.setBasePath(base.getAbsolutePath());
            setup.setWorkingPath(base.getAbsolutePath());
            setup.setTempPath(getCacheDir().getAbsolutePath());
            setup.setFixAndroidStack(true);
            Libbox.setup(setup);
            String config = configOf(saved, profile, rules);
            Libbox.checkConfig(config);
            CommandServer engine = Libbox.newCommandServer(this, this);
            synchronized (resources) {
                if (!session.current(task)) {
                    closeEngine(engine);
                    return;
                }
                core = engine;
                owner = task;
            }
            engine.start();
            engine.startOrReloadService(config, new OverrideOptions());
            // Disconnect may have happened while the engine was starting; close what it opened.
            if (!session.current(task)) {
                releaseTask(task);
                return;
            }
            attempts = 0;
            listen(true);
            VpnMeter.begin(this, url);
            probeTunnel(task);
        } catch (Exception | LinkageError failure) {
            // Class name and reason only: messages may contain server addresses.
            android.util.Log.w(TAG, "start failed: " + failure.getClass().getSimpleName() + " " + reason);
            releaseTask(task);
            finishFailed(task, reason);
        }
    }

    private static String configOf(JSONObject saved, VpnProfile profile, File rules) throws Exception {
        return VpnConfig.create(profile,
                VpnConfig.Mode.valueOf(saved.optString("mode", VpnConfig.Mode.ALL.name())),
                saved.optInt("selected", -1), saved.optString("doh", VpnConfig.DEFAULT_DOH), rules,
                VpnSites.list(saved.optJSONArray(VpnSites.DIRECT)), VpnSites.list(saved.optJSONArray(VpnSites.PROXIED))).toString();
    }

    /**
     * The same connection with what is saved now: another server, other rules, other apps. The engine starts anew,
     * its new TUN replaces the old one, so nothing goes around the VPN in between. If the running engine refuses,
     * everything is closed and started from the beginning, as after Disconnect and Connect.
     */
    private void restartTunnel(boolean next) {
        int task;
        CommandServer engine;
        synchronized (resources) { task = owner; engine = core; }
        if (task < 0 || engine == null || !session.current(task)) return;
        java.util.concurrent.ScheduledFuture<?> waiting = nextProbe;
        if (waiting != null) waiting.cancel(false);
        try {
            VpnStore storage = new VpnStore(this);
            if (next) storage.edit(edit -> {
                int count = VpnCache.profile(VpnCache.migrate(edit)).nodes.size();
                if (count > 0) edit.put("selected", (edit.optInt("selected", -1) + 1) % count);
            });
            JSONObject saved = VpnCache.migrate(storage.read());
            VpnProfile profile = VpnCache.profile(saved);
            if (profile.nodes.isEmpty()) return;
            publish(task, State.STARTING);
            String chosen = VpnCache.selectedLabel(saved);
            server = chosen == null ? "" : chosen;
            packages = saved.optJSONArray("packages");
            allowList = saved.optBoolean("allowList");
            getSystemService(NotificationManager.class).notify(NOTICE, notification(State.STARTING));
            String config = configOf(saved, profile, installRules(new File(getNoBackupFilesDir(), "libbox")));
            Libbox.checkConfig(config);
            upSince = lostSince = 0;
            forget();
            // Connections made through the old server answer from it for a while: they are not proof that the new one works.
            PROBE.connectionPool().evictAll();
            engine.startOrReloadService(config, new OverrideOptions());
            if (!session.current(task)) { releaseTask(task); return; }
            attempts = 0;
            probeTunnel(task);
        } catch (Exception | LinkageError failure) {
            android.util.Log.w(TAG, "restart failed: " + failure.getClass().getSimpleName());
            releaseTask(task);
            if (session.current(task)) startTunnel(task);
        }
    }

    private File installRules(File root) throws IOException {
        File folder = new File(root, "rules");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create rules directory");
        byte[] buffer = new byte[8192];
        for (String set : VpnConfig.SETS) {
            String path = set + ".srs";
            File file = new File(folder, path);
            try (InputStream input = getAssets().open("vpn-rules/" + path);
                 OutputStream output = new java.io.FileOutputStream(file)) {
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            }
        }
        return folder;
    }

    private boolean probeOnce() {
        if (upstream == null) return false;
        Call call = PROBE.newCall(new Request.Builder().url(VpnConfig.CHECK_URL).build());
        probe = call;
        try (Response response = call.execute()) {
            return response.code() == 204;
        } catch (IOException unavailable) {
            // The active TUN and its routes stay installed during a failed probe.
            return false;
        } finally {
            probe = null;
        }
    }

    private void probeTunnel(int task) {
        if (!session.current(task) || core == null) return;
        boolean connected = probeOnce();
        // One lost answer is not a break: ask once more before saying so.
        if (!connected && upSince != 0 && lostSince == 0 && session.current(task)) connected = probeOnce();
        if (!session.current(task)) return;
        long now = System.currentTimeMillis();
        if (connected) {
            if (upSince == 0) { upSince = now; note(VpnJournal.Kind.ON, VpnJournal.Cause.NONE, 0); }
            else if (lostSince != 0) note(VpnJournal.Kind.BACK, VpnJournal.Cause.NONE, now - lostSince);
            lostSince = 0;
            forget();
        } else if (upSince != 0 && lostSince == 0) {
            VpnJournal.Cause cause = why();
            if (!session.current(task)) return;
            lostSince = now;
            note(VpnJournal.Kind.LOST, cause, 0);
            // With the automatic choice another server takes over as soon as it is measured.
            if (cause == VpnJournal.Cause.SERVER) VpnWatch.test();
        }
        publish(task, connected ? State.ON : State.RECONNECTING);
        attempts = connected ? 0 : Math.min(attempts + 1, 5);
        nextProbe = WORK.schedule(() -> probeTunnel(task), connected ? 30 : (1L << attempts), TimeUnit.SECONDS);
    }

    private void finishFailed(int task, VpnSession.Problem reason) {
        if (!session.fail(task, reason)) return;
        noteEnd(VpnJournal.Kind.FAIL, switch (reason) {
            case PERMISSION -> VpnJournal.Cause.PERMISSION;
            case NETWORK -> VpnJournal.Cause.NO_INTERNET;
            default -> VpnJournal.Cause.ENGINE;
        });
        new android.os.Handler(getMainLooper()).post(() -> {
            if (session.state() != State.ERROR) return;
            alwaysOn = false;
            lockdown = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        });
    }

    @Override public void onRevoke() {
        android.util.Log.i(TAG, "revoked");
        ending = VpnJournal.Cause.OTHER_VPN;
        teardown();
    }

    @Override public void onDestroy() {
        android.util.Log.d(TAG, "destroy state=" + session.state());
        destroyed = true;
        if (session.state() == State.ERROR) {
            releaseAll();
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            teardown();
        }
        super.onDestroy();
    }

    /** Closes the engine and TUN opened by this task only, on the calling thread. */
    private void releaseTask(int task) {
        VpnMeter.end();
        listen(false);
        ParcelFileDescriptor descriptor;
        CommandServer engine;
        synchronized (resources) {
            if (owner != task && owner != -1) return;
            descriptor = tun;
            engine = core;
            tun = null;
            core = null;
            owner = -1;
        }
        if (engine != null) closeEngine(engine);
        unregisterMonitor();
        closeQuietly(descriptor);
    }

    private void releaseAll() {
        VpnMeter.end();
        listen(false);
        ParcelFileDescriptor descriptor;
        CommandServer engine;
        synchronized (resources) {
            descriptor = tun;
            engine = core;
            tun = null;
            core = null;
            owner = -1;
        }
        closeQuietly(descriptor);
        unregisterMonitor();
        if (engine != null) closeEngine(engine);
    }

    @Override public int openTun(TunOptions options) throws Exception {
        if (VpnService.prepare(this) != null) throw new IOException("VPN permission was revoked");
        Builder builder = new Builder().setSession("VVVion Connect").setMtu(options.getMTU()).setBlocking(false);
        RoutePrefixIterator v4 = options.getInet4Address();
        while (v4.hasNext()) {
            var address = v4.next();
            builder.addAddress(address.address(), address.prefix());
        }
        RoutePrefixIterator v6 = options.getInet6Address();
        while (v6.hasNext()) {
            var address = v6.next();
            builder.addAddress(address.address(), address.prefix());
        }
        builder.addRoute("0.0.0.0", 0).addRoute("::", 0);
        StringIterator dns = options.getDNSServerAddress();
        while (dns.hasNext()) builder.addDnsServer(dns.next());
        if (Build.VERSION.SDK_INT >= 29) {
            builder.setMetered(false);
            alwaysOn = isAlwaysOn();
            lockdown = isLockdownEnabled();
        }
        Network current = upstream;
        if (current != null) builder.setUnderlyingNetworks(new Network[]{current});
        if (allowList) builder.addAllowedApplication(getPackageName());
        for (int i = 0; packages != null && i < packages.length(); i++) {
            String name = packages.optString(i);
            if (name.equals(getPackageName())) continue;
            try {
                if (allowList) builder.addAllowedApplication(name);
                else builder.addDisallowedApplication(name);
            } catch (PackageManager.NameNotFoundException removed) {
                // The app may have been uninstalled after the list was saved.
            }
        }
        ParcelFileDescriptor next = builder.establish();
        if (next == null) throw new IOException("Android could not establish TUN");
        ParcelFileDescriptor previous;
        synchronized (resources) {
            if (owner < 0 || !session.current(owner)) {
                // Disconnect already happened; do not leave a tunnel nobody will close.
                closeQuietly(next);
                throw new IOException("VPN was stopped");
            }
            previous = tun;
            tun = next;
        }
        closeQuietly(previous);
        return next.getFd();
    }

    @Override public boolean usePlatformAutoDetectInterfaceControl() { return true; }

    @Override public void autoDetectInterfaceControl(int fd) throws IOException {
        if (!protect(fd)) throw new IOException("Cannot protect VPN socket");
    }

    @Override public synchronized void startDefaultInterfaceMonitor(InterfaceUpdateListener listener) {
        unregisterMonitor();
        monitor = listener;
        networkManager = getSystemService(ConnectivityManager.class);
        networks = new ConnectivityManager.NetworkCallback() {
            @Override public void onLinkPropertiesChanged(Network network, LinkProperties properties) {
                updateNetwork(this, network, properties);
            }
            @Override public void onLost(Network network) {
                if (network.equals(upstream)) updateNetwork(this, null, null);
            }
        };
        networkManager.requestNetwork(new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), networks);
    }

    private void updateNetwork(ConnectivityManager.NetworkCallback source, Network network, LinkProperties info) {
        InterfaceUpdateListener listener;
        boolean moved;
        synchronized (this) {
            if (destroyed || source != networks || monitor == null) return;
            // Android repeats the same network often, for example with a new DNS answer: that breaks nothing.
            moved = !java.util.Objects.equals(upstream, network)
                    || !java.util.Objects.equals(upstreamLinks == null ? null : upstreamLinks.getInterfaceName(), info == null ? null : info.getInterfaceName());
            upstream = network;
            upstreamLinks = info;
            listener = monitor;
        }
        setUnderlyingNetworks(network == null ? null : new Network[]{network});
        String name = info == null ? null : info.getInterfaceName();
        int index = -1;
        if (name != null) try {
            java.net.NetworkInterface iface = java.net.NetworkInterface.getByName(name);
            if (iface != null) index = iface.getIndex();
        } catch (java.net.SocketException ignored) { }
        listener.updateDefaultInterface(name == null ? "" : name, index, false, false);
        if (!moved) return;
        networkSince = System.currentTimeMillis();
        // A new path needs a fresh probe. Cancel in-flight I/O on the obsolete route.
        int task;
        synchronized (resources) { task = owner; }
        if (!destroyed && task >= 0 && session.state() == State.ON) publish(task, State.RECONNECTING);
        PROBE.connectionPool().evictAll();
        Call active = probe;
        if (active != null) active.cancel();
        // The check does not wait for its turn: the connection is told alive as soon as it is.
        java.util.concurrent.ScheduledFuture<?> waiting = nextProbe;
        if (network != null && task >= 0 && waiting != null && waiting.cancel(false)) {
            int current = task;
            nextProbe = WORK.schedule(() -> probeTunnel(current), 700, TimeUnit.MILLISECONDS);
        }
    }

    @Override public synchronized void closeDefaultInterfaceMonitor(InterfaceUpdateListener listener) {
        unregisterMonitor();
    }

    private synchronized void unregisterMonitor() {
        if (networks != null) {
            try { networkManager.unregisterNetworkCallback(networks); }
            catch (IllegalArgumentException alreadyRemoved) { }
        }
        networks = null;
        monitor = null;
        upstream = null;
        upstreamLinks = null;
    }

    @Override public NetworkInterfaceIterator getInterfaces() throws Exception {
        List<io.nekohasekai.libbox.NetworkInterface> interfaces = new ArrayList<>();
        LinkProperties links = upstreamLinks;
        if (links != null && links.getInterfaceName() != null) {
            var device = java.net.NetworkInterface.getByName(links.getInterfaceName());
            if (device != null) {
                var item = new io.nekohasekai.libbox.NetworkInterface();
                item.setIndex(device.getIndex());
                item.setName(device.getName());
                item.setMTU(device.getMTU());
                item.setFlags((device.isUp() ? 1 : 0) | (device.supportsMulticast() ? 4096 : 0));
                item.setType(Libbox.InterfaceTypeOther);
                List<String> addresses = new ArrayList<>();
                for (LinkAddress address : links.getLinkAddresses()) addresses.add(address.toString());
                item.setAddresses(strings(addresses));
                List<String> dns = new ArrayList<>();
                for (var address : links.getDnsServers()) dns.add(address.getHostAddress());
                item.setDNSServer(strings(dns));
                item.setGateway(strings(java.util.Collections.emptyList()));
                interfaces.add(item);
            }
        }
        Iterator<io.nekohasekai.libbox.NetworkInterface> values = interfaces.iterator();
        return new NetworkInterfaceIterator() {
            @Override public boolean hasNext() { return values.hasNext(); }
            @Override public io.nekohasekai.libbox.NetworkInterface next() { return values.next(); }
        };
    }

    private static StringIterator strings(List<String> values) {
        Iterator<String> iterator = values.iterator();
        return new StringIterator() {
            @Override public int len() { return values.size(); }
            @Override public boolean hasNext() { return iterator.hasNext(); }
            @Override public String next() { return iterator.next(); }
        };
    }

    private final VpnDns names = new VpnDns(() -> upstream);
    @Override public LocalDNSTransport localDNSTransport() { return names; }
    @Override public boolean underAppStore() { return false; }
    @Override public boolean underNetworkExtension() { return false; }
    @Override public boolean includeAllNetworks() { return false; }
    @Override public WIFIState readWIFIState() { return null; }
    @Override public void clearDNSCache() { }
    @Override public void registerMyInterface(String name) { }
    @Override public void sendNotification(io.nekohasekai.libbox.Notification notification) { }
    @Override public void cancelNotification(String identifier, int typeID) { }
    @Override public void startNeighborMonitor(NeighborUpdateListener listener) { }
    @Override public void closeNeighborMonitor(NeighborUpdateListener listener) { }
    @Override public boolean usePlatformShell() { return false; }
    @Override public void checkPlatformShell() throws IOException { throw unavailable(); }
    @Override public ShellSession openShellSession(PlatformUser user, String command, StringIterator environ,
                                                   String term, int rows, int cols) throws IOException { throw unavailable(); }
    @Override public PlatformUser lookupUser(String username) throws IOException { throw unavailable(); }
    @Override public String lookupSFTPServer() throws IOException { throw unavailable(); }
    @Override public String readSystemSSHHostKey() throws IOException { throw unavailable(); }
    @Override public String tailscaleHostname() { return ""; }
    @Override public boolean usePlatformBridge() { return false; }
    @Override public BridgeSession createBridge(BridgeOptions options) throws IOException { throw unavailable(); }

    @Override public ConnectionOwner findConnectionOwner(int protocol, String source, int sourcePort,
                                                         String destination, int destinationPort) throws IOException {
        throw unavailable();
    }

    @Override public void serviceStop() {
        new android.os.Handler(getMainLooper()).post(this::teardown);
    }
    @Override public void serviceReload() throws IOException { throw unavailable(); }
    @Override public SystemProxyStatus getSystemProxyStatus() { return null; }
    @Override public void setSystemProxyEnabled(boolean enabled) throws IOException { throw unavailable(); }
    @Override public void triggerNativeCrash() throws IOException { throw unavailable(); }
    @Override public void writeDebugMessage(String message) { }
    @Override public int connectSSHAgent() throws IOException { throw unavailable(); }

    private static IOException unavailable() { return new IOException("Unavailable for this VPN profile"); }
}
