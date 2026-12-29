package space.vvvion.app.vpn;

import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The way to a server while our VPN is off: how long one round trip takes. With the VPN on the engine measures it itself.
 * Another VPN on the phone answers for every address by itself, that is where "1 ms to America" came from. So the sockets
 * are tied to the real network under it, and what cannot be tied is not measured at all.
 */
final class VpnPing {
    static final int NONE = -1;
    private static final Pattern TIME = Pattern.compile("time[=<]([0-9.]+) ?ms");
    /** The network without any VPN; {@code device} is not empty when another VPN stands over it. */
    record Path(Network network, String device) { }
    private VpnPing() { }

    static Path path(ConnectivityManager manager) {
        if (manager == null) return null;
        Network active = manager.getActiveNetwork();
        NetworkCapabilities can = active == null ? null : manager.getNetworkCapabilities(active);
        if (can == null) return null;
        if (!can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return new Path(active, "");
        Network best = null;
        for (Network one : manager.getAllNetworks()) {
            NetworkCapabilities its = manager.getNetworkCapabilities(one);
            if (its == null || !its.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) || !its.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
            if (best == null || its.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) best = one;
        }
        LinkProperties links = best == null ? null : manager.getLinkProperties(best);
        return links == null || links.getInterfaceName() == null ? null : new Path(best, links.getInterfaceName());
    }

    /** Milliseconds, or NONE when the server did not answer. */
    static int measure(JSONObject outbound, Path path) {
        JSONArray peers = outbound.optJSONArray("peers");
        JSONObject peer = peers == null ? null : peers.optJSONObject(0);
        String host = peer == null ? outbound.optString("server") : peer.optString("address");
        if (host.isEmpty() || path == null) return NONE;
        try {
            InetAddress address = path.network().getByName(host);
            if (quic(outbound)) { int answer = greet(address, port(outbound), path); if (answer != NONE) return answer; }
            else if (peer == null) {
                int best = knock(address, port(outbound), path);
                if (best != NONE) { int again = knock(address, port(outbound), path); return again == NONE ? best : Math.min(best, again); }
            }
            return echo(address, path);
        } catch (IOException | RuntimeException unavailable) { return NONE; }
    }

    static boolean quic(JSONObject outbound) {
        String type = outbound.optString("type");
        if (type.equals("hysteria2") || type.equals("tuic") || outbound.optBoolean("quic")) return true;
        JSONObject tls = outbound.optJSONObject("tls");
        JSONArray alpn = tls == null ? null : tls.optJSONArray("alpn");
        return alpn != null && alpn.length() == 1 && "h3".equals(alpn.optString(0));
    }

    static int port(JSONObject outbound) {
        int port = outbound.optInt("server_port");
        if (port > 0) return port;
        JSONArray ranges = outbound.optJSONArray("server_ports");
        try { return ranges == null ? 443 : Integer.parseInt(ranges.optString(0).split(":")[0]); } catch (NumberFormatException odd) { return 443; }
    }

    private static int spent(long start) { return (int) Math.max(1, (System.nanoTime() - start) / 1_000_000); }

    private static int knock(InetAddress address, int port, Path path) {
        try (Socket socket = new Socket()) {
            path.network().bindSocket(socket);
            long start = System.nanoTime();
            socket.connect(new InetSocketAddress(address, port), 2_500);
            return spent(start);
        } catch (IOException closed) { return NONE; }
    }

    /** The first packet of QUIC with a version nobody has: the server must answer with the versions it knows (RFC 9000, 6.1). */
    static byte[] hello(byte[] random) {
        byte[] packet = new byte[1200];
        System.arraycopy(random, 0, packet, 0, Math.min(random.length, packet.length));
        packet[0] = (byte) 0xC0;
        packet[1] = 0x1a; packet[2] = 0x2a; packet[3] = 0x3a; packet[4] = 0x4a;
        packet[5] = 8;
        packet[14] = 8;
        return packet;
    }

    private static int greet(InetAddress address, int port, Path path) {
        byte[] random = new byte[1200];
        new java.security.SecureRandom().nextBytes(random);
        byte[] hello = hello(random);
        try (DatagramSocket socket = new DatagramSocket()) {
            path.network().bindSocket(socket);
            socket.connect(address, port);
            socket.setSoTimeout(1_200);
            for (int go = 0; go < 2; go++) try {
                long start = System.nanoTime();
                socket.send(new DatagramPacket(hello, hello.length));
                socket.receive(new DatagramPacket(new byte[1500], 1500));
                return spent(start);
            } catch (java.net.SocketTimeoutException silent) { /* once more: the packet may be lost */ }
        } catch (IOException closed) { /* the port is closed or hidden by obfuscation */ }
        return NONE;
    }

    private static int echo(InetAddress address, Path path) throws IOException {
        List<String> command = new ArrayList<>(List.of(address instanceof java.net.Inet6Address ? "/system/bin/ping6" : "/system/bin/ping", "-c", "2", "-i", "0.3", "-W", "2"));
        if (!path.device().isEmpty()) command.addAll(List.of("-I", path.device()));
        command.add(address.getHostAddress());
        Process ping = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            byte[] buffer = new byte[2048];
            StringBuilder text = new StringBuilder();
            int count;
            while ((count = ping.getInputStream().read(buffer)) > 0 && text.length() < 8_000) text.append(new String(buffer, 0, count, java.nio.charset.StandardCharsets.US_ASCII));
            return time(text.toString());
        } finally { ping.destroy(); }
    }

    static int time(String output) {
        double best = -1;
        for (Matcher found = TIME.matcher(output); found.find(); ) { double value = Double.parseDouble(found.group(1)); if (best < 0 || value < best) best = value; }
        return best < 0 ? NONE : (int) Math.max(1, Math.round(best));
    }
}
