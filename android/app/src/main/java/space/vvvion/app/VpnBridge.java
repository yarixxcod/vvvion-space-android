package space.vvvion.app;

import android.os.SystemClock;
import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.ArrayDeque;
import java.util.Collections;
import org.json.JSONException;
import org.json.JSONObject;
import space.vvvion.app.vpn.VvVpnService;

final class VpnBridge {
    private static final String ORIGIN = "https://vvvion.space";
    private final ArrayDeque<Long> imports = new ArrayDeque<>();

    void install(MainActivity activity, WebView web) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return;
        WebViewCompat.addWebMessageListener(web, "VvvionVpnNative", Collections.singleton(ORIGIN),
                (view, message, origin, isMainFrame, reply) -> {
                    if (message.getType() != androidx.webkit.WebMessageCompat.TYPE_STRING) return;
                    String data = message.getData();
                    if (data == null || data.length() > 2048 || !isMainFrame
                            || !NativeUrlPolicy.isTrusted(origin.toString())) return;
                    try {
                        JSONObject call = new JSONObject(data);
                        String capability = call.optString("capability");
                        if (!accepts(activity, view, capability)) return;
                        String method = call.optString("method");
                        JSONObject result = new JSONObject()
                                .put("id", call.optInt("id", 0))
                                .put("state", VvVpnService.state().name());
                        boolean accepted;
                        switch (method) {
                            case "state":
                                accepted = true;
                                break;
                            case "import":
                                // One tap on the site: fetch, one native preview, then save and connect.
                                accepted = allowImport() && activity.vpnScreen.requestImport(call.optString("url"),
                                        () -> accepts(activity, view, capability), true);
                                break;
                            case "open":
                                activity.vpnScreen.show();
                                accepted = true;
                                break;
                            case "account":
                                // Answer to the screen's own challenge; anything else is dropped there.
                                activity.vpnScreen.onAccount(call.optString("challenge"), call.optJSONObject("account"));
                                return;
                            case "connect":
                                activity.vpnScreen.connect();
                                accepted = true;
                                break;
                            case "disconnect":
                                activity.vpnScreen.disconnect();
                                accepted = true;
                                break;
                            default:
                                accepted = false;
                        }
                        reply.postMessage(result.put("accepted", accepted).toString());
                    } catch (JSONException ignored) {
                        // Reject malformed messages without logging their contents.
                    }
                });
    }

    private static boolean accepts(MainActivity activity, WebView view, String capability) {
        return MainActivity.trustedPage && NativeUrlPolicy.isTrusted(view.getUrl())
                && activity.bridgeCapability.accepts(capability)
                && !activity.isFinishing() && !activity.isDestroyed();
    }

    private boolean allowImport() {
        long now = SystemClock.elapsedRealtime();
        while (!imports.isEmpty() && now - imports.peekFirst() >= 30_000) imports.removeFirst();
        if (imports.size() >= 3) return false;
        imports.addLast(now);
        return true;
    }
}
