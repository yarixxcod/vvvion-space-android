package space.vvvion.app.vpn;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/** The way to a server while the VPN is off: how long one round trip takes. With the VPN on the engine measures it itself. */
final class VpnPing {
    static final int NONE = -1;
    private static final Pattern TIME = Pattern.compile("time[=<]([0-9.]+) ?ms");
    private VpnPing() { }

    /** Milliseconds, or NONE when the server did not answer. */
    static int measure(JSONObject outbound) {
        String host = outbound.optString("server");
        if (host.isEmpty()) return NONE;
        try {
            InetAddress address = InetAddress.getByName(host);
            // Hysteria2 lives on UDP: nothing answers a TCP knock there.
            if (!"hysteria2".equals(outbound.optString("type"))) {
                int best = knock(address, port(outbound));
                if (best != NONE) { int again = knock(address, port(outbound)); return again == NONE ? best : Math.min(best, again); }
            }
            return echo(address);
        } catch (IOException | SecurityException unavailable) { return NONE; }
    }

    static int port(JSONObject outbound) {
        int port = outbound.optInt("server_port");
        if (port > 0) return port;
        JSONArray ranges = outbound.optJSONArray("server_ports");
        try { return ranges == null ? 443 : Integer.parseInt(ranges.optString(0).split(":")[0]); } catch (NumberFormatException odd) { return 443; }
    }

    private static int knock(InetAddress address, int port) {
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), 2_500);
            return (int) Math.max(1, (System.nanoTime() - start) / 1_000_000);
        } catch (IOException closed) { return NONE; }
    }

    private static int echo(InetAddress address) throws IOException {
        Process ping = new ProcessBuilder(address instanceof java.net.Inet6Address ? "/system/bin/ping6" : "/system/bin/ping", "-c", "2", "-i", "0.3", "-W", "2", address.getHostAddress())
                .redirectErrorStream(true).start();
        try {
            byte[] buffer = new byte[2048];
            StringBuilder text = new StringBuilder();
            int count;
            while ((count = ping.getInputStream().read(buffer)) > 0 && text.length() < 8_000) text.append(new String(buffer, 0, count, java.nio.charset.StandardCharsets.US_ASCII));
            ping.waitFor(1, TimeUnit.SECONDS);
            return time(text.toString());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return NONE;
        } finally { ping.destroy(); }
    }

    static int time(String output) {
        double best = -1;
        for (Matcher found = TIME.matcher(output); found.find(); ) { double value = Double.parseDouble(found.group(1)); if (best < 0 || value < best) best = value; }
        return best < 0 ? NONE : (int) Math.max(1, Math.round(best));
    }
}
