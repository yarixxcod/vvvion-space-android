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
    private static final String CHANNEL = "vpn";
    private static final int NOTICE = 5321;
    private static final ScheduledExecutorService WORK = Executors.newSingleThreadScheduledExecutor();
    private static final OkHttpClient PROBE = new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false)
            .proxy(java.net.Proxy.NO_PROXY).callTimeout(6, TimeUnit.SECONDS).build();

    public enum State { OFF, STARTING, ON, RECONNECTING, ERROR }
    private static volatile State state = State.OFF;
    private static volatile boolean alwaysOn;
    private static volatile boolean lockdown;
    private volatile int generation;
    private volatile boolean destroyed;
    private volatile Network upstream;
    private volatile LinkProperties upstreamLinks;
    private volatile InterfaceUpdateListener monitor;
    private volatile Call probe;
    private final Call[] subscriptionCall = new Call[1];
    private ParcelFileDescriptor tun;
    private CommandServer core;
    private ConnectivityManager networkManager;
    private ConnectivityManager.NetworkCallback networks;
    private JSONArray packages;
    private boolean allowList;
    private int attempts;

    public static State state() { return state; }
    static boolean alwaysOn() { return alwaysOn; }
    static boolean lockdown() { return lockdown; }

    public static void connect(Context context) {
        Intent request = new Intent(context, VvVpnService.class).setAction(CONNECT);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(request);
        else context.startService(request);
    }

    public static void disconnect(Context context) {
        context.stopService(new Intent(context, VvVpnService.class));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) {
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        if (state == State.STARTING || state == State.ON || state == State.RECONNECTING) return START_STICKY;
        int task = ++generation;
        try {
            foreground();
            publish(State.STARTING);
            WORK.execute(() -> startTunnel(task));
            return START_STICKY;
        } catch (RuntimeException failure) {
            state = State.ERROR;
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }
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

    private Notification notification(State value) {
        var open = new Intent(OPEN).setClassName(getPackageName(), getPackageName() + ".MainActivity");
        var stop = new Intent(this, VvVpnService.class).setAction(STOP);
        PendingIntent settings = PendingIntent.getActivity(this, NOTICE, open, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent disconnect = PendingIntent.getService(this, NOTICE, stop, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return builder.setSmallIcon(space.vvvion.app.R.drawable.ic_vpn)
                .setContentTitle("VVVion Connect").setContentText(getString(VpnScreen.stateText(value)))
                .setContentIntent(settings).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, getString(space.vvvion.app.R.string.vpn_disconnect),
                        disconnect).build()).build();
    }

    private void publish(State value) {
        state = value;
        getSystemService(NotificationManager.class).notify(NOTICE, notification(value));
    }

    private void startTunnel(int task) {
        try {
            if (task != generation) return;
            if (prepare(this) != null) throw new IOException("VPN permission required");
            VpnStore storage = new VpnStore(this);
            JSONObject saved = storage.read();
            String url = saved.optString("url");
            if (!VpnProfile.validUrl(url)) throw new IOException("Missing profile");
            VpnProfile profile = VpnScreen.cachedProfile(saved);
            boolean stale = System.currentTimeMillis() - saved.optLong("updated", 0) > 300_000;
            if (profile.nodes.isEmpty() || stale) {
                try {
                    VpnProfile refreshed = VpnProfile.fetch(url, subscriptionCall);
                    if (!refreshed.nodes.isEmpty() && task == generation) {
                        storage.edit(latest -> {
                            if (url.equals(latest.optString("url"))) VpnScreen.cacheProfile(latest, url, refreshed, false);
                        });
                        saved = storage.read();
                        profile = VpnScreen.cachedProfile(saved);
                    }
                } catch (Exception refreshFailure) {
                    if (profile.nodes.isEmpty()) throw refreshFailure;
                }
            }
            if (task != generation) return;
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
            core = Libbox.newCommandServer(this, this);
            core.start();
            core.startOrReloadService(config, new OverrideOptions());
            if (task == generation) {
                attempts = 0;
                probeTunnel(task);
            }
        } catch (Exception | LinkageError failure) {
            release();
            finishFailed(task);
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
        if (task != generation || core == null) return;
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
        if (task != generation) return;
        State target = connected ? State.ON : State.RECONNECTING;
        if (state != target) publish(target);
        attempts = connected ? 0 : Math.min(attempts + 1, 5);
        WORK.schedule(() -> probeTunnel(task), connected ? 30 : (1L << attempts), TimeUnit.SECONDS);
    }

    private void finishFailed(int task) {
        if (task != generation) return;
        state = State.ERROR;
        new android.os.Handler(getMainLooper()).post(() -> {
            if (task == generation) stopSelf();
        });
    }

    @Override public void onRevoke() { stopSelf(); }

    @Override public void onDestroy() {
        destroyed = true;
        ++generation;
        Call active = probe;
        if (active != null) active.cancel();
        synchronized (subscriptionCall) {
            if (subscriptionCall[0] != null) subscriptionCall[0].cancel();
        }
        alwaysOn = false;
        lockdown = false;
        if (state != State.ERROR) state = State.OFF;
        stopForeground(STOP_FOREGROUND_REMOVE);
        WORK.execute(this::release);
        super.onDestroy();
    }

    private void release() {
        if (core != null) {
            try { core.closeService(); } catch (Exception ignored) { }
            core.close();
            core = null;
        }
        unregisterMonitor();
        if (tun != null) {
            try { tun.close(); } catch (IOException ignored) { }
            tun = null;
        }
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
        if (tun != null) tun.close();
        tun = next;
        return tun.getFd();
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
        if (!destroyed && state == State.ON) publish(State.RECONNECTING);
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

    @Override public void serviceStop() { stopSelf(); }
    @Override public void serviceReload() throws IOException { throw unavailable(); }
    @Override public SystemProxyStatus getSystemProxyStatus() { return null; }
    @Override public void setSystemProxyEnabled(boolean enabled) throws IOException { throw unavailable(); }
    @Override public void triggerNativeCrash() throws IOException { throw unavailable(); }
    @Override public void writeDebugMessage(String message) { }
    @Override public int connectSSHAgent() throws IOException { throw unavailable(); }

    private static IOException unavailable() { return new IOException("Unavailable for this VPN profile"); }
}
