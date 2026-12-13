package space.vvvion.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;
import java.util.ArrayDeque;

/** Owns native visibility only; WebView/navigation and its session stay with MainActivity. */
final class NativeShellController {
    static final String CALENDAR = "/?place=services&svc=calendar";
    private static final String PREF = "nativeInterface";
    private static final String PREF_CALENDAR = "nativeCalendar";
    // Web v1 declares readiness via its navigation method and its own HTML shell marker.
    static final String CHECK =
        "(function(){try{var root=document.documentElement;var a=window.VvvionApp;"
        + "if(!root||location.origin!=='https://vvvion.space')return null;"
        + "if(root.classList.contains('vv-android-shell'))root.dataset.vvShellSeen='1';"
        + "if(root.dataset.vvShellSeen!=='1'||!a||typeof a.navigate!=='function'){"
        + "root.classList.remove('vv-android-shell');return null}"
        + "root.classList.add('vv-android-shell');"
        + "var n=document.querySelectorAll('[data-site-nav],[data-shell-header]');"
        + "var visible=Array.prototype.some.call(n,function(e){return e.getClientRects().length>0&&getComputedStyle(e).visibility!=='hidden'});"
        + "if(visible){root.classList.remove('vv-android-shell');return null}"
        + "['top','bottom','left','right'].forEach(function(edge){root.style.setProperty('--vv-shell-inset-'+edge,'0px')});"
        + "return location.pathname+location.search+location.hash}catch(e){return null}})()";
    private static final String RESTORE =
        "(function(){var r=document.documentElement;if(!r||location.origin!=='https://vvvion.space')return;"
        + "if(r.classList.contains('vv-android-shell'))r.dataset.vvShellSeen='1';"
        + "r.classList.remove('vv-android-shell')})()";
    private static final int PROBE_ATTEMPTS = 8;
    private final MainActivity activity;
    private final SharedPreferences prefs;
    private final ScreenRegistry registry = new ScreenRegistry();
    private final ArrayDeque<Entry> stack = new ArrayDeque<>();
    final NativeShellView view;
    private NativeScreen active;
    private View activeView;
    private String activeRoute, failedRoute;
    private boolean explicit, negotiated, closed;
    private String webRoute = "/";
    private long observation;
    private int pendingProbes = PROBE_ATTEMPTS;
    private final Runnable poll = this::observe;
    private boolean pageEventPending;
    private final Runnable pageEvent = () -> { pageEventPending = false; observe(); };

    NativeShellController(MainActivity activity) {
        this.activity = activity;
        prefs = activity.getSharedPreferences("app", Context.MODE_PRIVATE);
        view = new NativeShellView(activity, this::selectTab, activity::handleBack);
        view.setTheme(activity.themeLight);
        renderChrome();
    }

    FrameLayout content() { return view.contentHost(); }

    void register(NativeScreen screen) { registry.register(screen); }

    boolean enabled() { return prefs.getBoolean(PREF, true); }
    boolean calendarEnabled() { return prefs.getBoolean(PREF_CALENDAR, true); }
    void setCalendarEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF_CALENDAR, enabled).apply();
        if (!enabled && NativeRoute.calendar(activeRoute)) openWebCalendar();
        else if (enabled) failedRoute = null;
    }

    void setEnabled(boolean enabled) {
        prefs.edit().putBoolean(PREF, enabled).apply();
        pendingProbes = PROBE_ATTEMPTS;
        activity.syncShellUserAgent(enabled);
        if (!enabled) {
            negotiated = false;
            stack.clear();
            closeScreen();
        }
        observe();
        renderChrome();
    }

    void pageStarted() {
        observation++;
        pendingProbes = PROBE_ATTEMPTS;
        negotiated = false;
        activity.ui.removeCallbacks(poll);
        activity.ui.removeCallbacks(pageEvent);
        pageEventPending = false;
        renderChrome();
    }

    void webRouteChanged(String url) {
        if (url != null && NativeUrlPolicy.isTrusted(url)) webRoute = url;
        else { webRoute = "/"; negotiated = false; }
        pendingProbes = PROBE_ATTEMPTS;
        observe();
    }

    void schedulePageObservation() {
        if (closed || !activity.resumed || pageEventPending) return;
        pageEventPending = true;
        activity.ui.postDelayed(pageEvent, 120);
    }

    void observe() {
        activity.ui.removeCallbacks(poll);
        if (closed) return;
        WebView web = activity.web;
        if (!enabled() && web != null && NativeUrlPolicy.isTrusted(web.getUrl())) web.evaluateJavascript(RESTORE, null);
        if (!enabled() || !activity.resumed || web == null || !NativeUrlPolicy.isTrusted(web.getUrl())
                || activity.loaderVisible || activity.offlineVisible || activity.customView != null) {
            negotiated = false;
            renderChrome();
            return;
        }
        final long revision = ++observation;
        web.evaluateJavascript(CHECK, result -> {
            if (closed || revision != observation || activity.web != web || !activity.resumed) return;
            String route = null;
            try {
                Object decoded = new org.json.JSONTokener(result == null ? "null" : result).nextValue();
                if (decoded instanceof String) route = NativeRoute.shellReportedRoute((String) decoded);
            } catch (org.json.JSONException ignored) {}
            negotiated = NativeRoute.negotiated(enabled(), NativeUrlPolicy.isTrusted(web.getUrl()),
                    1, route != null, false);
            if (negotiated) webRoute = route;
            else if (route == null && !enabled()) web.evaluateJavascript(RESTORE, null);
            if (active == null && negotiated && !NativeRoute.sameDestination(failedRoute, webRoute)) {
                NativeScreen screen = registry.resolve(webRoute, !NativeRoute.calendar(webRoute) || calendarEnabled());
                if (screen != null) show(screen, webRoute, false);
            }
            renderChrome();
            // Only probe while waiting for hydration. After handoff, WebView history
            // and the capability-gated document observer report meaningful changes.
            if (negotiated) pendingProbes = 0;
            else if (active == null && pendingProbes > 0) {
                long delay = Math.min(2000L, 250L * (PROBE_ATTEMPTS - pendingProbes + 1));
                pendingProbes--;
                activity.ui.postDelayed(poll, delay);
            }
        });
    }

    void openCalendar() {
        NativeScreen screen = registry.resolve(CALENDAR, enabled() && calendarEnabled());
        if (screen == null || !isSiteWebAvailable()) { openWebCalendar(); return; }
        failedRoute = null;
        if (!show(screen, CALENDAR, true)) openWebCalendar();
    }

    private boolean isSiteWebAvailable() {
        return activity.web != null && NativeUrlPolicy.isTrusted(activity.web.getUrl())
                && !activity.offlineVisible && !activity.loaderVisible && activity.customView == null;
    }

    private boolean show(NativeScreen screen, String route, boolean explicit) {
        if (active == screen && NativeRoute.sameDestination(activeRoute, route)) return true;
        if (active != null) stack.push(new Entry(active, activeRoute, this.explicit));
        closeScreen();
        try {
            View body = screen.view();
            if (body == null || body.getParent() != null) throw new IllegalStateException("Invalid native screen view");
            active = screen;
            activeView = body;
            activeRoute = route;
            this.explicit = explicit;
            content().addView(body, new FrameLayout.LayoutParams(-1, -1));
            // Trigger onShow on the UI thread only once it is attached.
            if (activity.web != null) activity.web.setVisibility(View.INVISIBLE);
            activity.updateWebPause();
            screen.onShow(route);
            if (active != screen) return true; // synchronous screen-specific fallback
            if (activity.animationsOn()) { body.setAlpha(0.75f); body.animate().alpha(1f).setDuration(170).start(); }
            else body.setAlpha(1f);
            if (active == screen) {
                renderChrome();
                activity.reportContentWhenDrawn(body);
            }
            return true;
        } catch (RuntimeException e) {
            failedRoute = route;
            stack.clear();
            closeScreen();
            return false;
        }
    }

    boolean active() { return active != null; }

    boolean back() {
        if (active == null) return false;
        Entry previous = stack.poll();
        boolean wasExplicit = explicit;
        if (!wasExplicit) failedRoute = webRoute;
        closeScreen();
        if (previous != null) show(previous.screen, previous.route, previous.explicit);
        else if (!wasExplicit) activity.fallbackBack();
        return true;
    }

    // Notification/widget/deep-link navigation always reaches the real WebView route first.
    void beforeWebNavigation() {
        stack.clear();
        closeScreen();
    }

    void openWebCalendar() {
        failedRoute = CALENDAR;
        beforeWebNavigation();
        activity.navigateTo(Uri.parse(MainActivity.HOME + CALENDAR.substring(1)));
    }

    void openWebChat() {
        beforeWebNavigation();
        activity.navigateTo(Uri.parse(MainActivity.HOME));
    }

    private void selectTab(String id) {
        if (!negotiated || !enabled()) return;
        if ("app:calendar".equals(id)) { openCalendar(); return; }
        if ("app:settings".equals(id)) { AppSettings.show(activity); return; }
        String path = NativeRoute.tabDestination(id);
        if (path == null) return;
        Uri uri = Uri.parse(MainActivity.HOME + path.substring(1));
        activity.navigateTo(uri);
    }

    void refreshChrome() { view.setTheme(activity.themeLight); renderChrome(); }

    private void renderChrome() {
        boolean nativeContent = active != null;
        String selected = nativeContent ? NativeRoute.selectedTab(activeRoute) : NativeRoute.selectedTab(webRoute);
        CharSequence title = nativeContent ? active.title() : null;
        view.bind(selected, title, negotiated && enabled());
        view.setNativeContent(nativeContent);
    }

    private void closeScreen() {
        NativeScreen prev = active;
        View prevView = activeView;
        active = null; activeRoute = null; activeView = null; explicit = false;
        if (prev != null) {
            try { prev.onHide(); } catch (RuntimeException ignored) {}
            if (prevView != null) {
                prevView.animate().cancel();
                if (prevView.getParent() == content()) content().removeView(prevView);
            }
        }
        if (activity.web != null && activity.customView == null) activity.web.setVisibility(View.VISIBLE);
        activity.updateWebPause();
        renderChrome();
    }

    void close() {
        closed = true;
        observation++;
        activity.ui.removeCallbacks(poll);
        activity.ui.removeCallbacks(pageEvent);
        pageEventPending = false;
        stack.clear();
        closeScreen();
    }

    private static final class Entry {
        final NativeScreen screen;
        final String route;
        final boolean explicit;
        Entry(NativeScreen screen, String route, boolean explicit) {
            this.screen = screen; this.route = route; this.explicit = explicit;
        }
    }
}
