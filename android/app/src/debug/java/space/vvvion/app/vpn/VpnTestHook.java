package space.vvvion.app.vpn;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

import org.json.JSONObject;

/**
 * Debug-only hook used by scripts/android-emulator-smoke.sh to drive a real connect and
 * disconnect on the CI emulator. The test server address is from TEST-NET-1 and is never
 * reachable, so the engine opens the TUN and stays in RECONNECTING without sending traffic.
 */
public final class VpnTestHook extends Activity {
    private static final String TAG = "VVVpnTest";
    private static final String URL = "https://vvvion.space/api/vpn/ci-emulator-test-token-0001";
    private static final String NODE = "vless://00000000-0000-0000-0000-000000000001@192.0.2.1:443"
            + "?security=tls&sni=example.org&type=tcp#CI%20test";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String op = String.valueOf(getIntent().getStringExtra("op"));
        try {
            switch (op) {
                case "seed": {
                    VpnProfile profile = VpnProfile.parse(NODE, null);
                    JSONObject saved = new JSONObject();
                    VpnCache.apply(saved, URL, profile, true, System.currentTimeMillis());
                    saved.put("updated", System.currentTimeMillis());
                    new VpnStore(this).write(saved);
                    break;
                }
                case "seed-demo": {
                    // Screenshot fixture: several servers, unsupported entries and a quota.
                    String body = String.join("\n",
                            NODE.replace("#CI%20test", "#Алматы"),
                            "vless://00000000-0000-0000-0000-000000000002@192.0.2.2:443?security=reality&pbk="
                                    + "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=01&flow=xtls-rprx-vision#Франкфурт",
                            "hy2://sample-password@192.0.2.3:8443/?sni=example.org#Хельсинки",
                            "vmess://eyJhZGQiOiJ4In0=#Старый VMess",
                            "trojan://secret@192.0.2.4:443#Trojan");
                    long expire = System.currentTimeMillis() / 1000 + 12 * 86_400L;
                    VpnProfile profile = VpnProfile.parse(body,
                            "upload=1073741824; download=4294967296; total=53687091200; expire=" + expire);
                    JSONObject saved = new JSONObject();
                    VpnCache.apply(saved, URL, profile, true, System.currentTimeMillis() - 3 * 60_000);
                    saved.put("selected", 1).put("checked", System.currentTimeMillis());
                    new VpnStore(this).write(saved);
                    break;
                }
                case "seed-link": {
                    // Local test server only (emulator host 10.0.2.2); the link comes from adb, never from a user.
                    VpnProfile profile = VpnProfile.parse(String.valueOf(getIntent().getStringExtra("link")), null);
                    JSONObject saved = new JSONObject();
                    VpnCache.apply(saved, URL, profile, true, System.currentTimeMillis());
                    saved.put("updated", System.currentTimeMillis());
                    new VpnStore(this).write(saved);
                    Log.i(TAG, "seed-link nodes=" + profile.nodes.size() + " skipped=" + profile.skipped);
                    break;
                }
                case "probe": {
                    // Fetches a few public sites through the system network (the app is inside the VPN),
                    // the way a browser resolves and connects; logs only status and address family.
                    String[] sites = String.valueOf(getIntent().getStringExtra("urls")).split(",");
                    new Thread(() -> {
                        for (String site : sites) {
                            String result;
                            try {
                                java.net.InetAddress[] all = java.net.InetAddress.getAllByName(java.net.URI.create(site).getHost());
                                boolean v6 = false;
                                for (java.net.InetAddress address : all) v6 |= address instanceof java.net.Inet6Address;
                                var connection = (java.net.HttpURLConnection) new java.net.URL(site).openConnection();
                                connection.setConnectTimeout(10_000);
                                connection.setReadTimeout(10_000);
                                connection.setInstanceFollowRedirects(false);
                                result = "code=" + connection.getResponseCode() + " aaaa=" + v6;
                                connection.disconnect();
                            } catch (Exception failure) {
                                result = "failed=" + failure.getClass().getSimpleName() + ": " + failure.getMessage();
                            }
                            Log.i(TAG, "probe " + site + " " + result);
                        }
                        Log.i(TAG, "probe done");
                    }, "vpn-probe").start();
                    break;
                }
                case "theme":
                    getSharedPreferences("app", MODE_PRIVATE).edit()
                            .putBoolean("themeLight", getIntent().getBooleanExtra("light", false)).commit();
                    break;
                case "connect": VvVpnService.connect(this); break;
                case "disconnect": VvVpnService.disconnect(this); break;
                default: break;
            }
            Log.i(TAG, "op=" + op + " state=" + VvVpnService.state());
        } catch (Exception failure) {
            Log.e(TAG, "op=" + op + " failed: " + failure);
        }
        finish();
    }
}
