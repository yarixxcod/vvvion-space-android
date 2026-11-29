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
