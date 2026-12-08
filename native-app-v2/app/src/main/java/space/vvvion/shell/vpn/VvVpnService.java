package space.vvvion.shell.vpn;

import android.Manifest;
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
    public static final String OPEN = "space.vvvion.shell.action.VPN";
    private static final String CONNECT = "space.vvvion.shell.action.VPN_CONNECT";
    private static final String CONNECT_ACCOUNT = "space.vvvion.shell.action.VPN_CONNECT_ACCOUNT";
    private static final String STOP = "space.vvvion.shell.action.VPN_STOP";
    private static final String CHANNEL = "vpn";
    private static final int NOTICE = 5321;
    private static final String TAG = "VVVpn";
    private static final ScheduledExecutorService WORK = Executors.newSingleThreadScheduledExecutor();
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
    private static final android.os.Handler ACCOUNT_CLOCK =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private static volatile VvVpnService accountOwner;
    private final Runnable checkAccount = new Runnable() {
        @Override public void run() {
            if (accountOwner != VvVpnService.this) return;
            if (!AccountVpnLease.SHARED.allowed(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())) {
                teardown();
            } else {
                ACCOUNT_CLOCK.postDelayed(this, 1000);
            }
        }
    };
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

    public static VpnSession.State state() { return session.state(); }
    static boolean alwaysOn() { return alwaysOn; }
    static boolean lockdown() { return lockdown; }

    public static void connect(Context context) {
        Intent request = new Intent(context, VvVpnService.class).setAction(CONNECT);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(request);
        else context.startService(request);
    }

    static boolean accountRunning() { return accountOwner != null; }

    static boolean connectAccount(Context context, VpnProfile profile, String proof, long expiry) {
        if (VpnSession.active(state()) || !AccountVpnLease.SHARED.stage(profile, proof, expiry,
                System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())) return false;
        try {
            context.startForegroundService(new Intent(context, VvVpnService.class).setAction(CONNECT_ACCOUNT));
            return true;
        } catch (RuntimeException ignored) {
            AccountVpnLease.SHARED.clear();
            return false;
        }
    }

    static void invalidateAccount() {
        AccountVpnLease.SHARED.clear();
        // Impacts an account-owned tunnel only, not a separately imported manual tunnel.
        VvVpnService owner = accountOwner;
        if (owner != null) ACCOUNT_CLOCK.post(owner.checkAccount);
    }

    static boolean renewAccount(String proof, long expiry) {
        return AccountVpnLease.SHARED.renew(proof, expiry,
                System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime());
    }

    private void endAccount() {
        ACCOUNT_CLOCK.removeCallbacks(checkAccount);
        if (accountOwner == this) {
            accountOwner = null;
            AccountVpnLease.SHARED.clear();
        }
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

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        android.util.Log.d(TAG, "start command " + action + " state=" + session.state());
        if (STOP.equals(action)) {
            teardown();
            return START_NOT_STICKY;
        }
        final boolean account = CONNECT_ACCOUNT.equals(action);
        int task = session.start();
        if (task < 0) {
            if (account) AccountVpnLease.SHARED.dropPending();
            return START_STICKY;
        }
        destroyed = false;
        // prepare() also makes this app the current VPN app for this boot when the user has
        // consented before; Android allows the systemExempted foreground type only after that.
        boolean consented = prepare(this) == null;
        try {
            foreground();
        } catch (RuntimeException failure) {
            if (account) AccountVpnLease.SHARED.dropPending();
            android.util.Log.w(TAG, "foreground refused: " + failure.getClass().getSimpleName());
            session.fail(task, consented ? VpnSession.Problem.ENGINE : VpnSession.Problem.PERMISSION);
            stopSelf();
            return START_NOT_STICKY;
        }
        final AccountVpnLease.Grant grant = account ? AccountVpnLease.SHARED.take(
                System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime()) : null;
        if (account) {
            if (grant == null) {
                finishFailed(task, VpnSession.Problem.NO_PROFILE);
                return START_NOT_STICKY;
            }
            accountOwner = this;
            ACCOUNT_CLOCK.post(checkAccount);
        }
        WORK.execute(() -> startTunnel(task, grant));
        return account ? START_NOT_STICKY : START_STICKY;
    }

    /**
     * Stops the connection now. Runs on the main thread, never waits for the worker executor
     * (a hung engine start must not block Disconnect), and is safe to call repeatedly and on a
     * service that was created only to receive STOP: no startForeground() happens here.
     */
    private void teardown() {
        endAccount();
        if (session.stop()) android.util.Log.i(TAG, "teardown");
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
        var open = new Intent(OPEN).setClassName(getPackageName(), "space.vvvion.shell.MainActivity");
        var stop = new Intent(this, VvVpnService.class).setAction(STOP);
        PendingIntent settings = PendingIntent.getActivity(this, NOTICE, open, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent disconnect = PendingIntent.getService(this, NOTICE, stop, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return builder.setSmallIcon(space.vvvion.shell.R.drawable.ic_vpn)
                .setContentTitle("VVVion Connect").setContentText(getString(VpnText.stateText(value)))
                .setContentIntent(settings).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, getString(space.vvvion.shell.R.string.vpn_disconnect),
                        disconnect).build()).build();
    }

    private void publish(int task, VpnSession.State value) {
        if (!session.publish(task, value) || !session.current(task)) return;
        // Foreground VPN startup is independent of the optional notification-shade permission.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            getSystemService(NotificationManager.class).notify(NOTICE, notification(value));
        }
    }

    private void startTunnel(int task, AccountVpnLease.Grant account) {
        VpnSession.Problem reason = VpnSession.Problem.ENGINE;
        try {
            if (!session.current(task)) return;
            if (prepare(this) != null) {
                reason = VpnSession.Problem.PERMISSION;
                throw new IOException("VPN permission required");
            }
            JSONObject saved;
            VpnProfile profile;
            if (account != null) {
                if (!AccountVpnLease.SHARED.allowed(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())) {
                    reason = VpnSession.Problem.NO_PROFILE;
                    throw new IOException("Account permission expired");
                }
                saved = new JSONObject();
                profile = account.profile;
            } else {
                VpnStore storage = new VpnStore(this);
                saved = storage.read();
                String url = saved.optString("url");
                if (!VpnProfile.validUrl(url)) {
                    reason = VpnSession.Problem.NO_PROFILE;
                    throw new IOException("Missing profile");
                }
                VpnCache.migrate(saved);
                profile = VpnCache.profile(saved);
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
            }
            if (profile.nodes.isEmpty()) {
                reason = VpnSession.Problem.EMPTY_PROFILE;
                throw new IOException("No supported servers");
            }
            if (!session.current(task)) return;
            packages = saved.optJSONArray("packages");
            allowList = saved.optBoolean("allowList");
            File base = new File(getNoBackupFilesDir(), "libbox");
            if (!base.isDirectory() && !base.mkdirs()) throw new IOException("Cannot create engine directory");
            File rules = installRules(base);
            SetupOptions setup = new SetupOptions();
            setup.setBasePath(base.getAbsolutePath());
            setup.setWorkingPath(base.getAbsolutePath());
            setup.setTempPath(getCacheDir().getAbsolutePath());
            setup.setFixAndroidStack(true);
            Libbox.setup(setup);
            String config = VpnConfig.create(profile,
                    VpnConfig.Mode.valueOf(saved.optString("mode", VpnConfig.Mode.ALL.name())),
                    saved.optInt("selected", -1), saved.optString("doh", VpnConfig.DEFAULT_DOH), rules).toString();
            Libbox.checkConfig(config);
            if (account != null && !AccountVpnLease.SHARED.allowed(System.currentTimeMillis(),
                    android.os.SystemClock.elapsedRealtime())) return;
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
            probeTunnel(task);
        } catch (Exception | LinkageError failure) {
            // Class name and reason only: messages may contain server addresses.
            android.util.Log.w(TAG, "start failed: " + failure.getClass().getSimpleName() + " " + reason);
            releaseTask(task);
            finishFailed(task, reason);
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

    private void probeTunnel(int task) {
        if (!session.current(task) || core == null) return;
        boolean connected = false;
        if (upstream != null) {
            Call call = PROBE.newCall(new Request.Builder().url(VpnConfig.CHECK_URL).build());
            probe = call;
            try (Response response = call.execute()) {
                connected = response.code() == 204;
            } catch (IOException unavailable) {
                // The active TUN and its routes stay installed during a failed probe.
            } finally {
                probe = null;
            }
        }
        if (!session.current(task)) return;
        publish(task, connected ? State.ON : State.RECONNECTING);
        attempts = connected ? 0 : Math.min(attempts + 1, 5);
        WORK.schedule(() -> probeTunnel(task), connected ? 30 : (1L << attempts), TimeUnit.SECONDS);
    }

    private void finishFailed(int task, VpnSession.Problem reason) {
        if (!session.fail(task, reason)) return;
        new android.os.Handler(getMainLooper()).post(() -> {
            if (session.state() != State.ERROR) return;
            alwaysOn = false;
            lockdown = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        });
    }

    @Override public void onRevoke() {
        endAccount();
        android.util.Log.i(TAG, "revoked");
        teardown();
    }

    @Override public void onDestroy() {
        endAccount();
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
        synchronized (this) {
            if (destroyed || source != networks || monitor == null) return;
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
        // A new path needs a fresh probe. Cancel in-flight I/O on the obsolete route.
        int task;
        synchronized (resources) { task = owner; }
        if (!destroyed && task >= 0 && session.state() == State.ON) publish(task, State.RECONNECTING);
        PROBE.connectionPool().evictAll();
        Call active = probe;
        if (active != null) active.cancel();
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

    @Override public LocalDNSTransport localDNSTransport() { return null; }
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
