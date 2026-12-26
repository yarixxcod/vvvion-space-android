package space.vvvion.app;

import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONObject;

/**
 * Builds the script that exposes the JS bridge to the TOP frame of the trusted page only. The per-navigation capability stays in a closure
 * (never a window property); every wrapper passes it as the first argument and {@link Bridge} verifies it. The method table is the single list of
 * what the page can call; BridgeScriptTest checks it against the real @JavascriptInterface methods of {@link Bridge} by reflection.
 */
final class BridgeScript {
    private BridgeScript() {}

    /** "name:argumentCountWithoutCapability" */
    static final String[] SPEC = {
        "pullToRefresh:1", "backDefault:0", "perf:0", "pushAvailable:0", "pushToken:0", "notificationsEnabled:0",
        "requestNotificationPermission:0", "openNotificationSettings:0", "notify:1", "cancelNotification:1", "mediaState:1", "haptic:1",
        "onTheme:2", "share:1", "copy:1", "badge:1", "debugLog:0", "webViewVersion:0",
        "isTablet:0", "rail:0", "screen:0", "keyboard:0", "info:0", "plTrack:1", "plQueue:1",
        "plPlay:0", "plPause:0", "plNext:0", "plPrev:0", "plSeek:1", "plStop:0",
        "plRepeat:1", "plShuffle:1", "plMeta:1", "plInsert:1", "plMove:2", "plRemove:1", "plJump:1", "plSpeed:1", "plSound:1", "plForget:0", "plUi:1", "plSleep:1", "toast:1", "setWidgetCity:1", "plState:0", "openExternal:1", "viewFile:1", "viewSite:1", "startCall:2",
        "dlBegin:3", "dlChunk:2", "dlEnd:1", "dlFail:1", "openAppSettings:0", "checkForUpdates:0",
        "diagnostics:0", "widgetSessionChanged:0", "plSaved:0", "plRestore:0",
        "saveUrl:2", "schedule:1", "unschedule:1", "scheduled:0", "shareBegin:3", "shellChanged:0", "bars:1"
    };

    static Map<String, Integer> methods() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String s : SPEC) { int i = s.indexOf(':'); m.put(s.substring(0, i), Integer.parseInt(s.substring(i + 1))); }
        return m;
    }

    /** The trusted bundled asset is a factory expression receiving only the capability wrapper. */
    static String build(String capability, String bridgeJs) {
        return build(capability, bridgeJs, null);
    }

    static String build(String capability, String bridgeJs, String typingHapticsJs) {
        StringBuilder sb = new StringBuilder(4096 + (bridgeJs == null ? 0 : bridgeJs.length())
                + (typingHapticsJs == null ? 0 : typingHapticsJs.length()));
        sb.append("(function(cap){if(window.top!==window||location.origin!=='https://vvvion.space')return;var raw=window.VvvionNative;var nativeApi={};");
        for (Map.Entry<String, Integer> e : methods().entrySet()) {
            sb.append("nativeApi.").append(e.getKey()).append("=function(");
            for (int i = 0; i < e.getValue(); i++) sb.append(i == 0 ? "" : ",").append('p').append(i);
            sb.append("){return raw.").append(e.getKey()).append("(cap");
            for (int i = 0; i < e.getValue(); i++) sb.append(",p").append(i);
            sb.append(");};");
        }
        if (bridgeJs != null && !bridgeJs.trim().isEmpty()) {
            sb.append("if(!raw||!document.documentElement)return false;var ready=(")
                .append(bridgeJs).append("\n)(nativeApi)===true;");
            if (typingHapticsJs != null && !typingHapticsJs.trim().isEmpty()) {
                sb.append("if(ready){try{(").append(typingHapticsJs).append("\n)(nativeApi)}catch(e){}}");
            }
            sb.append("return ready;");
        }
        sb.append("})(").append(JSONObject.quote(capability)).append(");");
        return sb.toString();
    }
}
