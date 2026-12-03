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
    // Future opt-in contract, not present in today's web bundle. Fail closed and confirm real DOM chrome.
    private static final String CHECK =
        "(function(){try{var a=window.__vvvionNativeShell;var n=document.querySelectorAll('[data-site-nav=sections]');"
        + "var visible=Array.prototype.some.call(n,function(e){return e.getClientRects().length>0&&getComputedStyle(e).visibility!=='hidden'});"
        + "return !!a&&a.version===1&&a.siteNavHidden===true&&!visible}catch(e){return false}})()";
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
    private final Runnable poll = this::observe;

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
        negotiated = false;
        activity.ui.removeCallbacks(poll);
        renderChrome();
    }

    void webRouteChanged(String url) {
        if (url != null && NativeUrlPolicy.isTrusted(url)) webRoute = url;
        else { webRoute = "/"; negotiated = false; }
        observe();
    }

    void observe() {
        activity.ui.removeCallbacks(poll);
        if (closed) return;
        WebView web = activity.web;
        if (!enabled() || !activity.resumed || web == null || !NativeUrlPolicy.isTrusted(web.getUrl())
                || activity.loaderVisible || activity.offlineVisible || activity.customView != null) {
            negotiated = false;
            renderChrome();
            return;
        }
        final long revision = ++observation;
        web.evaluateJavascript(CHECK, result -> {
            if (closed || revision != observation || activity.web != web) return;
            negotiated = NativeRoute.negotiated(enabled(), NativeUrlPolicy.isTrusted(web.getUrl()),
                    1, "true".equals(result), false);
            if (active == null && negotiated && !NativeRoute.sameDestination(failedRoute, webRoute)) {
                NativeScreen screen = registry.resolve(webRoute, !NativeRoute.calendar(webRoute) || calendarEnabled());
                if (screen != null) show(screen, webRoute, false);
            }
            renderChrome();
            // Unacknowledged sites do not cost a long-running poll. Known sites
            // can change their native chrome on SPA/layer transitions.
            if (negotiated && active == null) activity.ui.postDelayed(poll, 900);
        });
    }

    void openCalendar() {
        NativeScreen screen = registry.resolve(CALENDAR, enabled() && calendarEnabled());
        if (screen == null || !isSiteWebAvailable()) { openWebCalendar(); return; }
        failedRoute = null;
        if (!show(screen, CALENDAR, true)) openWebCalendar();
    }

    void openPrototype(NativeScreen screen) {
        if (!enabled() || !isSiteWebAvailable() || screen == null) return;
        show(screen, "/", true);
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
