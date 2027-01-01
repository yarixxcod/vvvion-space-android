package space.vvvion.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.graphics.Rect;
import android.graphics.Insets;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.app.ActivityManager;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.HapticFeedbackConstants;
import android.view.animation.DecelerateInterpolator;
import android.net.ConnectivityManager;
import android.window.OnBackInvokedDispatcher;
import java.util.ArrayDeque;
import android.net.Network;
import android.os.SystemClock;
import android.provider.Settings;
import android.webkit.*;
import android.widget.FrameLayout;
import java.io.*;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends androidx.activity.ComponentActivity {
    static final String HOME = "https://vvvion.space/";
    static final int BG = 0xFF0C0C0E;
    static final long SPLASH_MAX_MS = 2500;
    /** Waits until the server-rendered page has visible content + fonts, then two frames, then hides the native loader. */
    static final String READY_JS = "(function(){if(window.__vvReady)return;window.__vvReady=1;var t0=Date.now();"
        + "function has(){var b=document.body;return !!b&&(b.innerText||'').trim().length>0&&b.getBoundingClientRect().height>0}"
        + "function go(){requestAnimationFrame(function(){requestAnimationFrame(function(){try{VVLoad.ready()}catch(e){}})})}"
        + "(function w(){if(document.readyState!=='loading'&&(has()||Date.now()-t0>4000)){var d=0;function f(){if(!d){d=1;go()}}"
        + "if(document.fonts&&document.fonts.ready)document.fonts.ready.then(f);setTimeout(f,500)}else setTimeout(w,60)})()})()";
    static volatile MainActivity inst;
    /** True while the top-level page is https://vvvion.space (or a subdomain). The JS bridge ignores calls otherwise. */
    static volatile boolean trustedPage = false;
    boolean resumed = false, webPaused = false;
    AssetCache cache;
    Downloads downloads;
    OfflineScreen offline;
    View progressBar;
    boolean offlineVisible = false, splashHeld = true, navActive = false, barShown = false;
    int commits = 0;
    /** Site theme (meta[name=theme-color] / html.light) reported by the bridge; dark by default. */
    int themeColor = BG; boolean themeLight = false;
    int appliedBar = 0; boolean appliedLight = false;
    int[] lastPad = new int[4];
    boolean backPending = false;
    int kbPx = 0, kbSent = -1;
    static final ArrayDeque<String[]> consoleLog = new ArrayDeque<>();
    String wvVersion = "", wvPackage = ""; int wvMajor = 0;
    final Runnable backTimeout = () -> { if (backPending) { backPending = false; fallbackBack(); } };
    final Runnable kbR = this::sendKeyboard;
    long lastAutoRetry = 0;
    ConnectivityManager.NetworkCallback netCb;
    final Runnable splashTimeout = this::onSplashTimeout, showBarR = this::showBar;
    int launches = 0;
    boolean coldLoaderDone = false;
    volatile String bridgeJs, typingHapticsJs;

    private boolean bridgeLoadStarted, bundleIndexStarted, bridgeDocumentReady;
    private String submittedBridgeCapability;
    space.vvvion.app.vpn.VpnScreen vpnScreen;
    AttachSheet attach;
    private Incoming incoming;
    final BridgeCapability bridgeCapability = new BridgeCapability();
    WebView web;
    WebChromeClient chrome;
    FrameLayout root;
    NativeShellController nativeShell;
    /** 4.1.0: the chats of people and of the models, drawn natively over the page. */
    NativeChats nativeChats;
    private boolean contentReported;
    private long navigateSequence;
    View customView;
    WebChromeClient.CustomViewCallback customCb;
    private volatile String userAgent = "";
    ValueCallback<Uri[]> fileCb;
    WebChromeClient.FileChooserParams pendingCameraCapture;
    PermissionRequest pendingPerm;
    PullToRefresh ptr;
    Updater updater;
    final Handler ui = new Handler(Looper.getMainLooper());
    NativeLoader loader;
    boolean loaderVisible = false, mainFailed = false;
    long loaderShownAt = 0;
    String failedUrl;
    final Runnable loaderTimeout = this::onLoaderTimeout;
    final Runnable readyAfterLoaderMinimum = this::onPageReady;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        vpnScreen = new space.vvvion.app.vpn.VpnScreen(this);
        inst = this;
        // The request for the first page goes out before Android starts building the WebView.
        if (state == null && isOnline()) HtmlPrefetch.start(this, startUrl(null));
        SharedPreferences ap = getSharedPreferences("app", Context.MODE_PRIVATE);
        launches = ap.getInt("launches", 0) + 1; ap.edit().putInt("launches", launches).apply();
        AppNotifier.ensureChannels(this);
        themeColor = ap.getInt("themeColor", BG); themeLight = ap.getBoolean("themeLight", false);   // last site theme, applied once the launch loader is gone (no flash)
        new Thread(() -> { try { CaptureProvider.cleanup(getApplicationContext()); } catch (Exception ignored) {} try { Reminders.rearm(getApplicationContext()); } catch (Exception ignored) {} }, "vv-clean").start();
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.getOverlay().add(topScrim);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> topScrim.setBounds(0, 0, r - l, root.getPaddingTop()));
        Diag.onCreate(this);
        setContentView(root);
        holdSplash();
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        getWindow().getDecorView().setBackgroundColor(BG);
        setupWindowInsets();
        setupLoader(); // the first app frame is native, before constructing WebView
        progressBar = new View(this);
        progressBar.setBackgroundColor(0xFFC4B5E8);
        progressBar.setPivotX(0f);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, new FrameLayout.LayoutParams(-1, Math.max(2, (int) (2 * getResources().getDisplayMetrics().density + 0.5f)), Gravity.TOP));
        offline = new OfflineScreen(this, () -> { autoRetries = 0; retryLoad(); });
        root.addView(offline, new FrameLayout.LayoutParams(-1, -1));   // above everything
        updater = new Updater(this);
        nativeChats = new NativeChats(this, root);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { handleBack(); }
        });
        final ViewTreeObserver.OnDrawListener first = new ViewTreeObserver.OnDrawListener() {
            private boolean posted;
            @Override public void onDraw() {
                if (posted) return;
                posted = true;
                root.post(() -> {
                    if (root.getViewTreeObserver().isAlive()) root.getViewTreeObserver().removeOnDrawListener(this);
                    startWeb(state);
                });
            }
        };
        root.getViewTreeObserver().addOnDrawListener(first);
    }

    private void startWeb(Bundle state) {
        if (isFinishing() || isDestroyed() || web != null) return;
        cache = new AssetCache(this, lowEnd());
        downloads = new Downloads(this);
        installSiteIntercepts();
        if (!bridgeLoadStarted) {
            bridgeLoadStarted = true;
            new Thread(() -> {
                loadBridgeJs();
                ui.post(() -> {
                    if (bridgeJs == null) { bridgeLoadStarted = false; Diag.count("bridgeAssetError"); }
                    if (web != null && !isDestroyed()) inject(web);
                });
            }, "vv-bridge-asset").start();
        }
        nativeShell = new NativeShellController(this);
        try { web = new WebView(this); }
        catch (RuntimeException unavailable) {
            nativeShell.close();
            nativeShell = null;
            shownWebUnavailable();
            return;
        }
        root.addView(nativeShell.view, 0, new FrameLayout.LayoutParams(-1, -1));
        web.setBackgroundColor(BG);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        nativeShell.content().addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
        if (nativeChats != null) nativeChats.attach(nativeShell.content());
        ptr = new PullToRefresh(nativeShell.content(), web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        // Hybrid shell: never allow HTTP resources inside the authenticated HTTPS app.
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        // Touch / layout sanity: the page's own viewport meta rules, the system font scale must not rescale the layout,
        // no pinch / double-tap zoom (accidental zoom on a laggy frame looks like "jumpy" input).
        applyTextZoom(s);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        s.setUserAgentString(NativeRoute.shellUserAgent(s.getUserAgentString() + " vvvionApp/3.0 VVVionAndroid/" + appVersion() + (isTablet() ? " VvvionTablet" : ""), true));   // 3.0.8: exact version, like VVVionDesktop/<ver>
        userAgent = s.getUserAgentString();
        if (Build.VERSION.SDK_INT >= 23) s.setOffscreenPreRaster(!lowEnd());   // pre-raster costs RAM: not on 4 GB-class devices
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        if (Build.VERSION.SDK_INT >= 26) web.setDefaultFocusHighlightEnabled(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);

        detectWebView();
        ui.postDelayed(this::maybeWebViewHint, 6000);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public void ready() { if (trustedPage) ui.post(MainActivity.this::onPageReady); }
        }, "VVLoad");
        web.addJavascriptInterface(new Bridge(this), "VvvionNative");
        new VpnBridge().install(this, web);
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (r.isForMainFrame() && isTrusted(r.getUrl().toString())) {
                    HtmlPrefetch.remember(MainActivity.this, r.getRequestHeaders(), userAgent);
                    WebResourceResponse first = HtmlPrefetch.take(r);
                    if (first != null) return first;
                }
                return SiteIntercept.handle(MainActivity.this, cache, r);   // bundled file -> disk cache -> network (see SiteIntercept)
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // Subframe navigations must not launch external apps or change top-level trust.
                if (!r.isForMainFrame()) return false;
                Uri u = r.getUrl();
                // A tapped subscription link or vvvion://vpn link opens VVVion Connect instead of raw text / another app.
                if (vpnLink(u)) return true;
                if (Links.fromPage(MainActivity.this, u.toString())) return true;
                if (isTrusted(u.toString())) return false;
                String up = NativeUrlPolicy.upgradeHttp(u.toString());
                if (!up.equals(u.toString())) { ui.post(() -> { if (web != null) web.loadUrl(up); }); return true; }   // http://vvvion.space/... -> https inside the app
                openExternal(u);
                return true;
            }
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap fav) {
                if (failedUrl == null || !failedUrl.equals(url)) mainFailed = false;
                Diag.pageStarted();
                bridgeCapability.rotate();
                bridgeDocumentReady = false;
                submittedBridgeCapability = null;
                trustedPage = isTrusted(url);
                if (nativeShell != null) nativeShell.pageStarted();
                if (nativeChats != null) nativeChats.pageStarted();
                navStart();
            }
            @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
                // The page has its own warning; in the app the native one stands in for it and the page steps back.
                if (!reload && Links.fromPage(MainActivity.this, url)) { v.post(() -> { if (v.canGoBack()) v.goBack(); else v.loadUrl(HOME); }); return; }
                trustedPage = isTrusted(url);
                rememberSection(url);
                if (nativeShell != null) nativeShell.webRouteChanged(url);
                if (nativeChats != null) nativeChats.route(url);
            }
            @Override public void onPageCommitVisible(WebView v, String url) {
                bridgeDocumentReady = v == web && isTrusted(url);
                inject(v);
                if (loaderVisible && !mainFailed) v.evaluateJavascript(READY_JS, null);
                else if (!loaderVisible && !splashHeld && !offlineVisible && commits > 0) fadeWeb(0.55f, 150);   // subtle cross-fade on full page loads
                commits++;
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (loaderVisible && !mainFailed) v.evaluateJavascript(READY_JS, null);
                v.evaluateJavascript(PullToRefresh.JS, null);
                ptr.done();
                navEnd();
                if (!mainFailed) autoRetries = 0;   // a page that really loaded ends any automatic retry series
                scheduleCookieFlush();              // a fresh login / session cookie reaches disk even if the process is killed in the background
                if (v == web && isTrusted(url)) Widgets.onSessionMaybeChanged(MainActivity.this);
                Diag.pageFinished(MainActivity.this);
                if (v == web && isTrusted(url)) bridgeDocumentReady = true;
                inject(v);   // fallback for documents that did not report onPageCommitVisible
                kbSent = -1; sendKeyboard();   // new document: CSS var --vv-kb / class vv-kb-open start from the real state
                if (nativeShell != null) nativeShell.webRouteChanged(url);
                if (nativeChats != null) nativeChats.route(url);
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                // Android can kill the Chromium renderer under memory pressure (or it crashes). A WebView whose renderer is gone cannot be
                // reused: discard it, null the field (so no posted runnable touches a dead view) and recreate the Activity on the UI thread.
                boolean crashed = false;
                try { crashed = Build.VERSION.SDK_INT >= 26 && detail != null && detail.didCrash(); } catch (Throwable ignored) {}
                Diag.count(crashed ? "renderCrash" : "renderKilled");
                trustedPage = false;
                String lastUrl = null;
                try { lastUrl = v.getUrl(); } catch (Throwable ignored) {}
                if (lastUrl != null && isTrusted(lastUrl)) recoveryUrl = lastUrl;
                if (fileCb != null) { fileCb.onReceiveValue(null); fileCb = null; }
                if (pendingPerm != null) { try { pendingPerm.deny(); } catch (Exception ignored) {} pendingPerm = null; }
                if (web == v) web = null;
                if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
                try { v.destroy(); } catch (Throwable ignored) {}
                int attempts = nextRecoveryAttempt(getSharedPreferences("webview_recovery", MODE_PRIVATE));
                if (attempts <= 2) {
                    ui.post(() -> { if (!isFinishing() && !isDestroyed()) recreate(); });
                } else {
                    // Avoid an infinite crash/restart loop on a broken WebView installation.
                    ui.post(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            new android.app.AlertDialog.Builder(MainActivity.this)
                                .setTitle(R.string.activity_webview_unavailable)
                                .setMessage(R.string.activity_webview_repeated_error)
                                .setPositiveButton(R.string.activity_close, (d, which) -> finish())
                                .setCancelable(false).show();
                        }
                    });
                }
                return true;
            }
            @Override public void onReceivedSslError(WebView v, SslErrorHandler handler, android.net.http.SslError error) {
                // Certificate errors must never be bypassed, even when offline or reconnecting.
                handler.cancel();
                if (!NativeUrlPolicy.certificateBreaksPage(error == null ? null : error.getUrl(), v.getUrl())) { Diag.count("sslElsewhere"); return; }
                mainFailed = true;
                failedUrl = error == null ? null : error.getUrl();
                showOfflineScreen(failedUrl == null ? HOME : failedUrl);
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse resp) {
                // Only a gateway failure of the top-level document gets the native "server unavailable" screen; site pages with 4xx / app-level 500 keep their own UI.
                if (r.isForMainFrame() && resp != null && isGatewayFailure(resp.getStatusCode())) {
                    mainFailed = true; failedUrl = r.getUrl().toString(); Diag.count("serverError");
                    releaseSplash(false); showLoader(true, R.string.native_loader_gateway); ptr.done(); navEnd();
                }
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame()) return;   // sub-resource errors (and HTTP 4xx/5xx) never trigger the offline screen
                String url = r.getUrl().toString();
                if (isNetworkError(e.getErrorCode())) { showOfflineScreen(url); return; }
                Diag.count("loadError");   // no network is not a trouble of the app: the offline screen has its own counter
                mainFailed = true; failedUrl = url; releaseSplash(false); showLoader(true, 0); ptr.done(); navEnd();
            }
        });
        web.setWebChromeClient(chrome = new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) { onProgress(p); }
            /** beta3: without these the WebView draws its own grey/white default poster / spinner square when a media element starts. */
            @Override public android.graphics.Bitmap getDefaultVideoPoster() {
                return android.graphics.Bitmap.createBitmap(new int[]{0}, 1, 1, android.graphics.Bitmap.Config.ARGB_8888);
            }
            @Override public View getVideoLoadingProgressView() {
                View v = new View(MainActivity.this); v.setBackgroundColor(Color.TRANSPARENT); return v;
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pendingCameraCapture != null) { cb.onReceiveValue(null); return true; }
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                if (attach != null) { attach.dismissNow(); attach = null; }
                boolean[] visual = Chooser.visual(p.getAcceptTypes());
                if (MainActivity.isTrusted(v.getUrl()) && (visual[0] || visual[1])) {
                    if (!p.isCaptureEnabled()) { showAttach(p, visual); return true; }
                    if (visual[0] && !visual[1]) { takePhoto(Chooser.REQ_SHOT); return true; }
                }
                if (MainActivity.isTrusted(v.getUrl()) && Chooser.captureRequestsCamera(MainActivity.this, p)) {
                    pendingCameraCapture = p;
                    try { AppLock.errand(); requestPermissions(new String[]{Manifest.permission.CAMERA}, Chooser.REQ_CAMERA); }
                    catch (RuntimeException denied) {
                        pendingCameraCapture = null;
                        android.widget.Toast.makeText(MainActivity.this, R.string.capture_permission_denied, android.widget.Toast.LENGTH_LONG).show();
                        launchFileChooser(p);
                    }
                } else launchFileChooser(p);
                return true;
            }
            @Override public void onPermissionRequest(PermissionRequest req) { handlePermissionRequest(req); }
            @Override public void onPermissionRequestCanceled(PermissionRequest req) { if (pendingPerm == req) pendingPerm = null; }
            @Override public boolean onJsAlert(WebView v, String url, String msg, android.webkit.JsResult r) { return jsDialog(url, msg, 0, null, r); }
            @Override public boolean onJsConfirm(WebView v, String url, String msg, android.webkit.JsResult r) { return jsDialog(url, msg, 1, null, r); }
            @Override public boolean onJsPrompt(WebView v, String url, String msg, String def, android.webkit.JsPromptResult r) { return jsDialog(url, msg, 2, def == null ? "" : def, r); }
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) logConsole(m.message(), m.sourceId(), m.lineNumber());
                return false;
            }
            @Override public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) { cb.onCustomViewHidden(); return; }
                customView = view; customCb = cb;
                view.setBackgroundColor(Color.BLACK); view.setKeepScreenOn(true);
                root.addView(view, new FrameLayout.LayoutParams(-1, -1));
                web.setVisibility(View.GONE);
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR);   // let the video rotate even with the system rotation lock on
                reapplyPadding(); applyBarColors(); applySystemBars();
            }
            @Override public void onHideCustomView() {
                if (customView == null) return;
                customView.setKeepScreenOn(false);
                root.removeView(customView);
                customView = null; web.setVisibility(View.VISIBLE); settleWeb();
                if (customCb != null) { try { customCb.onCustomViewHidden(); } catch (Exception ignored) {} customCb = null; }
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                reapplyPadding(); applyBarColors(); applySystemBars();
            }
        });
        web.setDownloadListener((url, ua, cd, mt, len) -> downloads.onDownloadStart(url, ua, cd, mt, len));
        // 3.0.8: long press on a picture -> «Сохранить в Галерею». Only reached when the page did not handle the long press itself (contextmenu not prevented).
        web.setOnLongClickListener(v -> onWebLongPress());

        if (state == null || web.restoreState(state) == null) {
            String start = startUrl(state);
            nativeChats.atStart(start);
            if (isOnline()) web.loadUrl(start);
            else showOfflineScreen(start);
        }
        if (nativeChats != null) nativeChats.restore();
        vpnScreen.setHost(new space.vvvion.app.vpn.VpnScreen.Host() {
            @Override public boolean requestAccount(String challenge) {
                if (web == null || !trustedPage || !isTrusted(web.getUrl())) return false;
                web.evaluateJavascript("window.__vvVpnAccount&&window.__vvVpnAccount(" + org.json.JSONObject.quote(challenge) + ")", null);
                return true;
            }
            @Override public void openSite(String path) { navigateTo(Uri.parse(HOME + path)); }
        });
        PushStore.init(this);
        registerNet();
        handleSettingsIntent(getIntent());
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            android.os.StrictMode.setThreadPolicy(new android.os.StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build());
        }
    }

    private String startUrl(Bundle state) {
        Intent intent = getIntent();
        if (Incoming.handles(intent.getAction()) || ACTION_CAMERA.equals(intent.getAction())) return HOME + "?new=1";
        Uri data = intent.getData();
        String back = state == null ? null : state.getString("vv_url");   // renderer was killed: come back to the page the user was on
        if (isVpnLink(data)) data = null;   // handled by handleSettingsIntent below
        return data != null ? safeUrl(data).toString() : (back != null && isTrusted(back) ? back : lastSection());
    }

    void reportContentWhenDrawn(View view) {
        if (contentReported || view == null || !view.isAttachedToWindow()) return;
        view.postOnAnimation(() -> view.postOnAnimation(() -> {
            if (!contentReported && !isFinishing() && !isDestroyed() && view.isShown()) {
                contentReported = true;
                reportFullyDrawn();
            }
        }));
    }

    void updateWebPause() {
        if (web == null) return;
        boolean shouldPause = WebPausePolicy.shouldPause(resumed, nativeShell != null && nativeShell.active(), keepWebViewAlive());
        if (webPaused == shouldPause) return;
        if (shouldPause) web.onPause(); else web.onResume();
        webPaused = shouldPause;
    }

    int imeBottom = 0, cutTop = 0;
    /** Opaque dark plate drawn ABOVE the WebView over the whole top padding (status-bar / cutout strip). Whatever the
     *  system or an OEM paints behind a visible status bar (Material-You surface, windowBackgroundFallback, ...), this wins. */
    final android.graphics.drawable.ColorDrawable topScrim = new android.graphics.drawable.ColorDrawable(BG);

    void setRootPadding(int l, int t, int r, int b) {
        lastPad[0] = l; lastPad[1] = t; lastPad[2] = r; lastPad[3] = b;
        if (customView != null) { l = t = r = b = 0; }   // fullscreen video: edge to edge, no status-bar strip, no keyboard padding
        root.setPadding(l, t, r, b);
        if (nativeChats != null) nativeChats.insets(l, t, r, b);
        topScrim.setBounds(0, 0, Math.max(root.getWidth(), getResources().getDisplayMetrics().widthPixels), t);
        root.invalidate();
    }

    void reapplyPadding() { setRootPadding(lastPad[0], lastPad[1], lastPad[2], lastPad[3]); }

    private boolean chatsOnTop() { return nativeChats != null && nativeChats.active() && !splashHeld && customView == null; }
    /** The page under the native chats neither draws nor speaks, but keeps running: music, the account and notifications live there. */
    void chatsShown(boolean on) {
        if (nativeShell != null) {
            nativeShell.view.setVisibility(on && !loaderVisible && nativeChats != null && nativeChats.covers() ? View.INVISIBLE : View.VISIBLE);
            nativeShell.view.setImportantForAccessibility(on ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
        applyBarColors(); applySystemBars();
        settleWeb();
    }
    /** A page nobody sees must not be drawn: under the native screens it took a part of every frame. Its scripts go on. */
    void settleWeb() {
        if (web == null || customView != null) return;
        int want = chatsOnTop() && nativeChats.covers() && !loaderVisible && !offlineVisible ? View.INVISIBLE : View.VISIBLE;
        if (web.getVisibility() != want) web.setVisibility(want);
    }

    /** Match the active overlay; the offline screen and fullscreen video still use a dark background. */
    int barColor() {
        if (chatsOnTop()) return nativeChats.barColor();
        if (splashHeld || offlineVisible || customView != null) return BG;
        if (loaderVisible) return themeLight ? VvDialog.L_CARD : BG;
        return themeColor;
    }
    /** For VVVion Connect, which is drawn over everything in its own colours. */
    public void barsChanged() { applyBarColors(); if (Build.VERSION.SDK_INT < 30) applySystemBars(); }
    boolean barLight() { if (vpnScreen != null && vpnScreen.light() != null) return vpnScreen.light(); return (nativeChats == null || !nativeChats.playerOpen()) && (chatsOnTop() ? themeLight : !(splashHeld || offlineVisible || customView != null) && themeLight); }

    /** Site theme from the injected script (meta[name=theme-color] / html.light). Untrusted pages are filtered in Bridge. */
    void setTheme(String color, boolean light) {
        int c;
        try { c = 0xFF000000 | (Color.parseColor(color) & 0xFFFFFF); } catch (Exception e) { return; }
        if (color == null || color.length() != 7) return;
        if (c == themeColor && light == themeLight) return;
        if (nativeChats != null && nativeChats.ownLook()) return;   // the look is chosen in the app, the page takes it over
        dressed(c, light);
        if (nativeChats != null) nativeChats.syncTheme();
    }
    /** Where the finger was last: a new look opens from there. */
    float touchX, touchY;
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) { if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { touchX = e.getX(); touchY = e.getY(); } return super.dispatchTouchEvent(e); }
    /** The bars, the loader and the menus in the colours of the theme. */
    void dressed(int c, boolean light) {
        themeColor = c; themeLight = light;
        if (loader != null) loader.setLight(light);
        getSharedPreferences("app", Context.MODE_PRIVATE).edit().putInt("themeColor", c).putBoolean("themeLight", light).apply();
        if (nativeShell != null) nativeShell.refreshChrome();
        if (vpnScreen != null) vpnScreen.onConfigurationChanged();
        applyBarColors();
        if (Build.VERSION.SDK_INT < 30) applySystemBars();   // re-sets the legacy system-UI flags including the light-icon bits
    }

    final android.graphics.drawable.ColorDrawable winBg = new android.graphics.drawable.ColorDrawable(BG);

    /** Re-asserts every colour the window could show behind/around the page. Cheap and idempotent, so it is safe in the insets listener. */
    void applyBarColors() {
        Window w = getWindow();
        if (nativeChats != null) nativeChats.refreshBars();
        final int bc = barColor(); final boolean lt = barLight();
        if (appliedBar != bc) {
            appliedBar = bc;
            topScrim.setColor(bc); winBg.setColor(bc);
            if (root != null) root.setBackgroundColor(bc);
            if (web != null) web.setBackgroundColor(bc);
            w.getDecorView().setBackgroundColor(bc);
        }
        // The player goes from edge to edge: its own colours stand behind the clock and the buttons.
        final int edge = nativeChats != null && nativeChats.playerOpen() ? 0 : bc;
        if (w.getStatusBarColor() != edge) w.setStatusBarColor(edge);
        if (w.getNavigationBarColor() != edge) w.setNavigationBarColor(edge);
        if (Build.VERSION.SDK_INT >= 28 && w.getNavigationBarDividerColor() != edge) w.setNavigationBarDividerColor(edge);
        w.setBackgroundDrawable(winBg);   // same instance -> PhoneWindow ignores repeats
        View d = w.getDecorView();
        android.graphics.drawable.Drawable bg = d.getBackground();
        if (!(bg instanceof android.graphics.drawable.ColorDrawable) || ((android.graphics.drawable.ColorDrawable) bg).getColor() != bc) d.setBackgroundColor(bc);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            final int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (c != null && (c.getSystemBarsAppearance() & mask) != (lt ? mask : 0)) c.setSystemBarsAppearance(lt ? mask : 0, mask);
        } else if (Build.VERSION.SDK_INT >= 23) {
            int f = d.getSystemUiVisibility() & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
            f |= lightFlags();
            if (f != d.getSystemUiVisibility()) d.setSystemUiVisibility(f);
        }
        appliedLight = lt;
    }

    int lightFlags() {
        if (!barLight()) return 0;
        return View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
    }

    void setupWindowInsets() {
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 28) setTaskDescription(new ActivityManager.TaskDescription("VVVion Space", null, Color.parseColor("#0c0c0e")));
        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 28) w.setNavigationBarDividerColor(BG);
        if (Build.VERSION.SDK_INT >= 29) { w.setStatusBarContrastEnforced(false); w.setNavigationBarContrastEnforced(false); }
        w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, ins) -> {
            androidx.core.graphics.Insets safe = ins.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars()
                | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            int ime = ins.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())
                ? ins.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom : 0;
            // Fit the native view once. React's viewport is already the remaining usable area.
            setRootPadding(safe.left, safe.top, safe.right, Math.max(safe.bottom, ime));
            imeBottom = ime;
            if (nativeShell != null) nativeShell.view.setKeyboardVisible(ime > safe.bottom);
            if (nativeChats != null) nativeChats.keyboard(ime > safe.bottom);
            postKeyboard(ime);
            applyBarColors();
            return androidx.core.view.WindowInsetsCompat.CONSUMED;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(root);
        applySystemBars();
    }

    final Runnable systemBarsR = this::applySystemBars;
    void refreshSystemBars() { ui.removeCallbacks(systemBarsR); ui.post(systemBarsR); ui.postDelayed(systemBarsR, 350); }

    /** Only fullscreen video hides system controls. Chat always respects status/navigation bars. */
    void applySystemBars() {
        androidx.core.view.WindowInsetsControllerCompat controller =
            androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (customView != null) {
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            controller.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) applySystemBars(); }

    // ---------- tablet support (2.9.2) ----------
    /** Physical device class: the shorter side of the whole display is >= 600 dp. Independent of rotation and of split-screen, so it is stable for the process. */
    boolean isTablet() { return shortestSideDp() >= 600; }

    int shortestSideDp() {
        try {
            float d = getResources().getDisplayMetrics().density;
            int w, h;
            if (Build.VERSION.SDK_INT >= 30) { Rect b = getWindowManager().getMaximumWindowMetrics().getBounds(); w = b.width(); h = b.height(); }
            else { android.util.DisplayMetrics m = new android.util.DisplayMetrics(); getWindowManager().getDefaultDisplay().getRealMetrics(m); w = m.widthPixels; h = m.heightPixels; }
            return Math.round(Math.min(w, h) / d);
        } catch (Exception e) { return getResources().getConfiguration().smallestScreenWidthDp; }
    }

    /** {tablet, smallestWidthDp, widthDp, heightDp, landscape} -- window size in the current orientation / split-screen. */
    String screenJson() {
        android.content.res.Configuration c = getResources().getConfiguration();
        try {
            return new org.json.JSONObject().put("tablet", isTablet()).put("smallestWidthDp", shortestSideDp())
                .put("widthDp", c.screenWidthDp).put("heightDp", c.screenHeightDp)
                .put("landscape", c.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE).toString();
        } catch (Exception e) { return "{}"; }
    }

    /** Rotation / split-screen / fold: the manifest keeps the activity alive (no recreate, no WebView reload); tell the page. */
    @Override public void onConfigurationChanged(android.content.res.Configuration nc) {
        super.onConfigurationChanged(nc);
        if (nativeChats != null) nativeChats.dayNight();
        if (vpnScreen != null) vpnScreen.onConfigurationChanged();
        if (web != null) applyTextZoom(web.getSettings());
        if (nativeShell != null) nativeShell.refreshChrome();
        if (web != null && trustedPage) web.evaluateJavascript("window.__vvScreen&&window.__vvScreen(" + screenJson() + ")", null);
        applySystemBars();
    }

    // ---------- launch loader: a native View, independent of the website ----------
    void setupLoader() {
        if (loader != null) return;
        loader = new NativeLoader(this, themeLight, this::animationsOn, this::retryLoad);
        root.addView(loader, new FrameLayout.LayoutParams(-1, -1));
        loaderVisible = true;
        settleWeb();
        loaderShownAt = SystemClock.uptimeMillis();
        ui.postDelayed(loaderTimeout, NativeLoaderTiming.TIMEOUT_MS);
    }

    void showLoader(boolean error, @androidx.annotation.StringRes int message) {
        if (loader == null) { if (root == null || isFinishing() || isDestroyed()) return; setupLoader(); }
        if (!error || !loaderVisible) loaderShownAt = SystemClock.uptimeMillis();
        loaderVisible = true;
        settleWeb();
        loader.setLight(themeLight);
        if (error) loader.showError(message); else loader.showLoading();
        applyBarColors();
        ui.removeCallbacks(readyAfterLoaderMinimum);
        ui.removeCallbacks(loaderTimeout);
        if (!error) ui.postDelayed(loaderTimeout, NativeLoaderTiming.TIMEOUT_MS);
    }

    void onPageReady() {
        if (!loaderVisible || mainFailed) return;
        if (splashHeld) releaseSplash(false);
        long wait = NativeLoaderTiming.revealDelay(coldLoaderDone, loaderShownAt, SystemClock.uptimeMillis());
        ui.removeCallbacks(readyAfterLoaderMinimum);
        if (wait > 0) { ui.postDelayed(readyAfterLoaderMinimum, wait); return; }
        coldLoaderDone = true;
        riseWeb();
        hideLoader();
        if (nativeShell != null && web != null) nativeShell.webRouteChanged(web.getUrl());
        reportContentWhenDrawn(web);
        ui.postDelayed(() -> AssetPrefetch.maybeRun(this, cache), 10_000);   // new site files, on unmetered networks only
        if (launches >= 2) ui.postDelayed(() -> askNotifications(false), 3000);   // from the 2nd launch on, once
    }

    void hideLoader() {
        if (!loaderVisible) return;
        loaderVisible = false; applyBarColors();
        ui.removeCallbacks(readyAfterLoaderMinimum);
        ui.removeCallbacks(loaderTimeout);
        if (loader != null) loader.fadeOut();
        if (nativeChats != null && nativeChats.active()) chatsShown(true);
    }

    void onLoaderTimeout() {
        if (web == null || !loaderVisible || mainFailed) return;
        if (!isOnline()) { showOfflineScreen(web.getUrl() != null ? web.getUrl() : HOME); return; }
        if (web.getProgress() >= 50) hideLoader();   // slow but alive: show whatever the site has drawn
        else { mainFailed = true; failedUrl = web.getUrl(); web.stopLoading();
               showLoader(true, R.string.native_loader_timeout); }
    }

    /** The site registers a service worker whose fetches never reach the WebViewClient: give it the same bundle/cache decisions. */
    private void installSiteIntercepts() {
        SiteIntercept.cache = cache;
        final Context app = getApplicationContext();
        if (!bundleIndexStarted) {
            bundleIndexStarted = true;
            new Thread(() -> BundledAssets.index(app), "vv-bundle-index").start();
        }
        try {
            android.webkit.ServiceWorkerController.getInstance().setServiceWorkerClient(new android.webkit.ServiceWorkerClient() {
                @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) { return SiteIntercept.handle(app, SiteIntercept.cache, r); }
            });
        } catch (Throwable ignored) { /* no service-worker support: the page requests still go through the WebViewClient */ }
    }

    private void shownWebUnavailable() {
        mainFailed = true;
        releaseSplash(false);
        showLoader(true, R.string.native_loader_timeout);
    }

    void retryLoad() {
        if (web == null) {
            if (isFinishing() || isDestroyed()) return;
            mainFailed = false;
            if (cache != null) { cache.close(); cache = null; }
            if (downloads != null) { downloads.close(); downloads = null; }
            showLoader(false, 0);
            startWeb(null);
            return;
        }
        String u = failedUrl != null ? failedUrl : (web.getUrl() != null ? web.getUrl() : HOME);
        if (!isTrusted(u)) u = HOME;
        mainFailed = false; failedUrl = null;
        hideOfflineScreen();
        showLoader(false, 0);
        web.loadUrl(u);
    }

    void showOffline() {
        try (InputStream in = getAssets().open("www/offline.html")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            web.loadDataWithBaseURL(HOME + "offline.html", b.toString("UTF-8"), "text/html", "utf-8", null);
        } catch (IOException ignored) {}
    }

    private static final java.util.Set<String> NO_EXTERNAL = new java.util.HashSet<>(java.util.Arrays.asList(
        "file", "content", "javascript", "data", "blob", "about", "vbscript", "ws", "wss", "ftp", "filesystem"));
    private static final String[] TG_PACKAGES = {"org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram", "org.telegram.plus"};

    static boolean isTelegramLink(Uri u) {
        String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.ROOT);
        if (sc.equals("tg")) return true;
        String h = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
        return sc.equals("https") && (h.equals("t.me") || h.equals("telegram.me") || h.equals("telegram.dog") || h.equals("www.t.me"));
    }

    /** 3.0.0: hands a link to another app. tg: and t.me go to the Telegram app first (browser if it is not installed); intent: links use their
     *  browser_fallback_url when the app is missing. No file/content/javascript/data schemes. Returns false when nothing could open it. */
    boolean openExternal(Uri u) {
        if (u == null || u.getScheme() == null) return false;
        String sc = u.getScheme().toLowerCase(java.util.Locale.ROOT);
        // Never dispatch untrusted custom schemes to other apps. Explicitly allow only
        // web, email, phone and Telegram links; intent: is handled separately below.
        if (!(sc.equals("https") || sc.equals("http") || sc.equals("mailto")
                || sc.equals("tel") || sc.equals("tg") || sc.equals("intent"))) return false;
        if (NO_EXTERNAL.contains(sc)) return false;
        try {
            if ("intent".equals(sc)) {
                Intent parsed = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME);
                String fallback = parsed.getStringExtra("browser_fallback_url");
                Uri target = fallback == null ? null : Uri.parse(fallback);
                return target != null && "https".equals(target.getScheme()) && openExternal(target);
            }
            if (isTelegramLink(u)) {
                for (String pkg : TG_PACKAGES) {
                    try {
                        Intent t = new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg);
                        startActivity(t); return true;
                    } catch (ActivityNotFoundException ignored) {}
                }
            }
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            i.addCategory(Intent.CATEGORY_BROWSABLE); i.setComponent(null); i.setSelector(null);
            startActivity(i);
            return true;
        } catch (Exception e) { return false; }
    }

    static final String ACTION_SETTINGS = "space.vvvion.app.action.SETTINGS";

    /** The settings sheet is opened by the launcher shortcut / the system «App settings» entry. Returns true when the intent was only that request. */
    boolean handleSettingsIntent(Intent intent) {
        if (intent == null) return false;
        String act = intent.getAction();
        if (space.vvvion.app.vpn.VvVpnService.OPEN.equals(act)) {
            intent.setAction(Intent.ACTION_MAIN);
            vpnScreen.show();
            return true;
        }
        if (Intent.ACTION_VIEW.equals(act) && isVpnLink(intent.getData())) {
            Uri link = intent.getData();
            intent.setAction(Intent.ACTION_MAIN);   // a recreate() must not import again
            intent.setData(null);
            vpnLink(link);
            return true;
        }
        if (Incoming.handles(act)) {
            Incoming next = Incoming.from(this, intent);
            intent.setAction(Intent.ACTION_MAIN);   // a recreate() must not attach again
            openIncoming(next);
            return true;
        }
        if (Deck.DOOR.equals(act)) {
            String door = String.valueOf(intent.getStringExtra("door"));
            intent.setAction(Intent.ACTION_MAIN);
            ui.postDelayed(() -> { if (!isFinishing() && nativeChats != null) nativeChats.door(door); }, 250);
            return true;
        }
        if (ACTION_CAMERA.equals(act)) {
            intent.setAction(Intent.ACTION_MAIN);
            takePhoto(Chooser.REQ_SHORTCUT);
            return true;
        }
        if (ACTION_QR.equals(act)) {
            intent.setAction(Intent.ACTION_MAIN);
            startActivity(new Intent(this, DesktopQrActivity.class));
            return true;
        }
        if (ACTION_SETTINGS.equals(act) || Intent.ACTION_APPLICATION_PREFERENCES.equals(act)) {
            intent.setAction(Intent.ACTION_MAIN);   // a recreate() must not show the sheet again
            ui.postDelayed(() -> { if (nativeChats != null) nativeChats.settings(); }, 350);
            return true;
        }
        return false;
    }

    static boolean isVpnLink(Uri u) {
        if (u == null) return false;
        String s = u.toString();
        return space.vvvion.app.vpn.VpnLinks.subscription(s) != null || space.vvvion.app.vpn.VpnLinks.opensScreen(s);
    }

    /** vvvion://vpn, vvvion://vpn/import?url=…&name=… (as on VVVion Desktop) and https://vvvion.space/api/vpn/<token>. */
    private boolean vpnLink(Uri u) {
        if (!isVpnLink(u)) return false;
        String url = space.vvvion.app.vpn.VpnLinks.subscription(u.toString());
        ui.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            // Opened from outside: always a native preview, never a silent connect.
            if (url == null || !vpnScreen.requestImport(url, () -> true, false)) vpnScreen.show();
        });
        return true;
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (handleSettingsIntent(intent)) return;
        if (intent.getData() != null) navigateTo(safeUrl(intent.getData()));
    }

    // ---------- 4.0.5: attachment panel, camera, sharing from other apps ----------
    private void showAttach(WebChromeClient.FileChooserParams params, boolean[] visual) {
        boolean multiple = params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
        View focused = web == null ? null : web.findFocus();
        if (focused != null) androidx.core.view.WindowCompat.getInsetsController(getWindow(), focused).hide(androidx.core.view.WindowInsetsCompat.Type.ime());
        attach = new AttachSheet(this, multiple, visual[0], visual[1], new AttachSheet.Host() {
            @Override public void picked(Uri[] uris) { attach = null; answerFiles(uris); }
            @Override public void cancelled() { attach = null; answerFiles(null); }
            @Override public void camera() { attach = null; takePhoto(Chooser.REQ_SHOT); }
            @Override public void files() { attach = null; launchFileChooser(params, false); }
            @Override public void gallery() {
                attach = null;
                androidx.activity.result.PickVisualMediaRequest request = new androidx.activity.result.PickVisualMediaRequest.Builder()
                    .setMediaType(visual[0] && visual[1] ? androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo.INSTANCE
                        : visual[0] ? androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE
                        : androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE).build();
                try {
                    startActivityForResult(multiple
                        ? new androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(AttachSheet.MAX).createIntent(MainActivity.this, request)
                        : new androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia().createIntent(MainActivity.this, request), Chooser.REQ_PICK);
                } catch (RuntimeException e) { launchFileChooser(params, false); }
            }
            @Override public void allowMedia() {
                String[] wanted = AttachSheet.mediaPermissions(visual[0], visual[1]);
                SharedPreferences sp = getSharedPreferences("app", Context.MODE_PRIVATE);
                boolean canAsk = !sp.getBoolean("mediaAsked", false) || shouldShowRequestPermissionRationale(wanted[0])
                    || (Build.VERSION.SDK_INT >= 34 && checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED);
                sp.edit().putBoolean("mediaAsked", true).apply();
                if (canAsk) { AppLock.errand(); requestPermissions(wanted, REQ_MEDIA); }
                else try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (RuntimeException ignored) {}
            }
        });
        try { attach.show(); }
        catch (RuntimeException e) { AttachSheet broken = attach; attach = null; if (broken != null) broken.dismissNow(); launchFileChooser(params, true); }
    }

    private static final int REQ_MEDIA = 104;
    static final String ACTION_CAMERA = "space.vvvion.app.action.CAMERA", ACTION_QR = "space.vvvion.app.action.DESKTOP_QR";

    private void answerFiles(Uri[] uris) {
        ValueCallback<Uri[]> callback = fileCb;
        fileCb = null;
        if (callback != null) callback.onReceiveValue(uris);
    }

    /** Another app opens for a photo, a file or a permission: coming back from it is not an entrance. */
    @Override public void startActivityForResult(Intent intent, int code, Bundle options) { AppLock.errand(); super.startActivityForResult(intent, code, options); }

    private void takePhoto(int request) {
        try {
            startActivityForResult(new Intent(this, CameraActivity.class), request);
            overridePendingTransition(android.R.anim.fade_in, 0);
        } catch (RuntimeException e) { if (request == Chooser.REQ_SHOT) answerFiles(null); }
    }

    /** Opens a new chat and puts the shared text and files into its composer. The person reads the draft and sends it. */
    private void openIncoming(Incoming next) {
        if (next == null) return;
        if (next.skipped) android.widget.Toast.makeText(this, R.string.share_too_big, android.widget.Toast.LENGTH_LONG).show();
        if (next.text.isEmpty() && next.items.isEmpty()) return;
        if (nativeChats != null) {
            java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
            for (Incoming.Item item : next.items) uris.add(item.uri);
            if (nativeChats.receive(next.text, uris)) return;
        }
        incoming = next;
        if (web == null) return;
        String url = web.getUrl();
        // A cold start is already loading the new chat; inject() delivers there.
        if (url != null && isTrusted(url) && !loaderVisible) { navigateTo(Uri.parse(HOME + "?new=1")); ui.postDelayed(this::deliverIncoming, 250); }
        else if (submittedBridgeCapability != null) ui.postDelayed(this::deliverIncoming, 250);
    }

    private void deliverIncoming() {
        if (incoming == null || web == null || !trustedPage || !bridgeDocumentReady) return;
        String payload = incoming.publish();
        incoming = null;
        web.evaluateJavascript("window.__vvIncoming&&window.__vvIncoming(" + payload + ")", null);
    }

    private void launchFileChooser(WebChromeClient.FileChooserParams params) { launchFileChooser(params, true); }

    private void launchFileChooser(WebChromeClient.FileChooserParams params, boolean cameras) {
        try { startActivityForResult(Chooser.build(this, params, cameras), Chooser.REQ); }
        catch (Exception ex) {
            ValueCallback<Uri[]> callback = fileCb;
            fileCb = null;
            if (callback != null) callback.onReceiveValue(null);
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        AppLock.home();
        super.onActivityResult(req, res, data);
        if (req == Chooser.REQ) {
            Uri[] r = Chooser.result(this, res, data);
            if (fileCb != null) { fileCb.onReceiveValue(r); fileCb = null; }
        } else if (req == Chooser.REQ_SHOT || req == Chooser.REQ_PICK) answerFiles(multi(res, data));
        else if (req == Chooser.REQ_SHORTCUT) {
            Uri photo = res == RESULT_OK && data != null ? data.getData() : null;
            if (photo != null) openIncoming(Incoming.photo(this, photo));
        }
    }

    Uri[] multi(int res, Intent data) {
        if (res != RESULT_OK || data == null) return null;
        if (data.getClipData() != null) {
            Uri[] out = new Uri[data.getClipData().getItemCount()];
            for (int i = 0; i < out.length; i++) out[i] = data.getClipData().getItemAt(i).getUri();
            return out;
        }
        return data.getData() != null ? new Uri[]{data.getData()} : null;
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == 3) { emitNotificationState(); if (r.length > 0 && r[0] != PackageManager.PERMISSION_GRANTED) android.widget.Toast.makeText(this, R.string.activity_notification_denied, android.widget.Toast.LENGTH_LONG).show(); return; }
        if (code == REQ_MEDIA) { if (attach != null) attach.refresh(); return; }
        if (code == Chooser.REQ_CAMERA) {
            WebChromeClient.FileChooserParams params = pendingCameraCapture;
            pendingCameraCapture = null;
            if (params != null && fileCb != null) {
                if (r.length == 0 || r[0] != PackageManager.PERMISSION_GRANTED) {
                    android.widget.Toast.makeText(this, R.string.capture_permission_denied, android.widget.Toast.LENGTH_LONG).show();
                }
                launchFileChooser(params);
            }
            return;
        }
        if (code == Downloads.REQ_STORAGE) { downloads.onPermissionResult(r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED); return; }
        if (code == 2 && pendingPerm != null) {
            PermissionRequest pr = pendingPerm; pendingPerm = null;
            try { if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED && isTrusted(pr.getOrigin().toString())) pr.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE}); else pr.deny(); } catch (Exception ignored) {}
        }
    }

    // 2.9.1: the bridge dispatcher (site handler + Circle sub-screen fallback) when present, else the site handler alone
    static final String BACK_JS = "(function(){try{var f=window.__vvBackDispatch||window.__vvvionHandleBack;return !!f&&f()===true}catch(e){return false}})()";

    /**
     * Over a section the site keeps one more layer under everything, and it leads to the talk with the AI. So the site is asked only when it has
     * a step of its own: a dialog, a menu or an inner screen. The step out of the section is made by the app.
     */
    static final String BACK_SECTION_JS = "(function(){try{var s=history.state||{},deep=!!s.vvNest&&(!s.vvNestPath||s.vvNestPath===location.pathname+location.search);"
        + "if(!deep&&![].some.call(document.querySelectorAll(\"[aria-modal='true'],dialog[open],[data-vv-cover],[role$='dialog'][data-state='open'],[role='menu'],[role='listbox'][data-state='open']\"),"
        + "function(e){return !e.matches('[data-circle]')&&!e.closest('[inert]')&&e.getClientRects().length>0}))return false;"
        + "var f=window.__vvBackDispatch||window.__vvvionHandleBack;return !!f&&f()===true}catch(e){return false}})()";

    // AndroidX dispatches both legacy buttons and Android 16 predictive back to handleBack.

    void handleBack() {
        if (customView == null && nativeChats != null && nativeChats.back()) return;
        if (web == null) { moveTaskToBack(true); return; }   // renderer is being replaced
        if (customView != null) { chrome.onHideCustomView(); return; }
        if (nativeShell != null && nativeShell.back()) return;
        if (offlineVisible || (loaderVisible && mainFailed)) {
            hideOfflineScreen();
            if (web.canGoBack()) { mainFailed = false; failedUrl = null; hideLoader(); web.goBack(); } else fallbackBack();
            return;
        }
        if (backPending) return;   // a previous press is still waiting for the page's answer
        if (trustedPage && !loaderVisible && web.getUrl() != null) {
            // 1) let the site close its top layer (sheet, sidebar, popover, lightbox, Circle sub-screen): it answers true when it consumed the press
            backPending = true;
            ui.removeCallbacks(backTimeout); ui.postDelayed(backTimeout, 700);
            web.evaluateJavascript(nativeChats != null && nativeChats.overSection() ? BACK_SECTION_JS : BACK_JS, r -> {
                if (!backPending) return;   // already timed out
                backPending = false; ui.removeCallbacks(backTimeout);
                if (!"true".equals(r)) fallbackBack();
            });
            return;
        }
        fallbackBack();
    }

    /** Called by the bridge when a back press it consumed changed nothing (400 ms): run the default so the user is never trapped. */
    void backDefault() { ui.post(() -> { backPending = false; if (!offlineVisible) fallbackBack(); }); }

    /** 2) the way back between the tabs, then WebView history  3) minimise while music plays  4) system default (leave / move task to back). */
    void fallbackBack() {
        if (web == null) { moveTaskToBack(true); return; }
        if (nativeChats != null && nativeChats.pageBack()) return;   // one step up in the section, then the previous tab
        if (web.canGoBack()) web.goBack();
        else if (MediaPlaybackService.active() && MediaPlaybackService.state.playing) moveTaskToBack(true);   // keep the music going
        else moveTaskToBack(true);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) {
            web.saveState(out);
            String u = web.getUrl(); if (u != null && isTrusted(u)) out.putString("vv_url", u);
        } else if (recoveryUrl != null) out.putString("vv_url", recoveryUrl);
    }
    String recoveryUrl;
    @Override protected void onPause() {
        super.onPause(); resumed = false; leftFront = android.os.SystemClock.elapsedRealtime();
        if (nativeChats != null) nativeChats.resumed(false);
        // While either player needs the page (Howler keepalive, or native play/retry), the WebView must keep running.
        updateWebPause();
        if (nativeShell != null) nativeShell.observe();
        CookieManager.getInstance().flush();
        Widgets.onSessionMaybeChanged(this);
    }
    @Override protected void onResume() {
        super.onResume(); resumed = true;
        if (nativeChats != null) nativeChats.resumed(true);
        updateWebPause();
        if (nativeShell != null) nativeShell.observe();
        applyBarColors(); applySystemBars(); if (updater != null) updater.onResume();
        emitNotificationState();
        NativePlayer.onAppResumed();
        Widgets.refreshOnResume(this);
    }
    @Override protected void onStop() {
        super.onStop(); CookieManager.getInstance().flush();
        if (!lastSaved.isEmpty()) getSharedPreferences("app", Context.MODE_PRIVATE).edit().putLong("lastAt", System.currentTimeMillis()).apply();   // "left the app at" for the 12 h limit
    }
    @Override protected void onDestroy() {
        VvDialog.dismissActive();
        if (attach != null) { attach.dismissNow(); attach = null; }
        HtmlPrefetch.drop();
        if (nativeChats != null) { nativeChats.close(); nativeChats = null; }
        if (nativeShell != null) nativeShell.close();
        if (netCb != null) { try { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(netCb); } catch (Exception ignored) {} netCb = null; }
        if (inst == this) inst = null;
        trustedPage = false;
        bridgeCapability.rotate();
        MediaPlaybackService.stop(this);
        if (downloads != null) downloads.close();
        if (SiteIntercept.cache == cache) SiteIntercept.cache = null;
        if (cache != null) cache.close();
        // answer every callback the WebView is still waiting for, exactly once
        if (fileCb != null) { try { fileCb.onReceiveValue(null); } catch (Throwable ignored) {} fileCb = null; }
        if (pendingPerm != null) { try { pendingPerm.deny(); } catch (Throwable ignored) {} pendingPerm = null; }
        if (customCb != null) { try { customCb.onCustomViewHidden(); } catch (Throwable ignored) {} customCb = null; customView = null; }
        ui.removeCallbacksAndMessages(null);
        try { CookieManager.getInstance().flush(); } catch (Throwable ignored) {}
        try { if (root != null) root.removeAllViews(); } catch (Exception ignored) {}
        destroyWeb(web); web = null;
        loader = null;
        super.onDestroy();
    }

    /** Detaches every callback and JS object before destroy(): a WebView must not call back into a finished Activity (leak / crash). */
    static void destroyWeb(WebView w) {
        if (w == null) return;
        try {
            w.stopLoading();
            w.setWebViewClient(new WebViewClient());
            w.setWebChromeClient(null);
            w.setDownloadListener(null);
            w.setOnTouchListener(null);
            for (String n : new String[]{"VvvionNative", "VVLoad", "VVPtr"}) { try { w.removeJavascriptInterface(n); } catch (Throwable ignored) {} }
            w.destroy();
        } catch (Throwable ignored) {}
    }

    /** At most one disk flush every 2 s after page loads / logins. */
    final Runnable cookieFlushR = () -> { try { CookieManager.getInstance().flush(); } catch (Throwable ignored) {} };
    void scheduleCookieFlush() { ui.removeCallbacks(cookieFlushR); ui.postDelayed(cookieFlushR, 2000); }

    // ---------- 2.9.0: permissions, console log, WebView version, keyboard, share ----------
    /** WebView getUserMedia is microphone-only. CAMERA is used by the native QR
     * scanner and system capture chooser, never granted directly to the page. */
    void handlePermissionRequest(PermissionRequest req) {
        boolean origin = false;
        try { origin = trustedPage && isTrusted(req.getOrigin().toString()); } catch (Exception ignored) {}
        // Reject combined or unexpected resource requests; never implicitly grant camera,
        // protected media IDs or future WebView permission types alongside the mic.
        String[] resources = req.getResources();
        boolean audioOnly = resources != null && resources.length == 1
            && PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resources[0]);
        if (!origin || !audioOnly) { req.deny(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
        } else {
            if (pendingPerm != null) { try { pendingPerm.deny(); } catch (Exception ignored) {} }
            pendingPerm = req;
            AppLock.errand();
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
        }
    }

    void logConsole(String msg, String src, int line) {
        if (msg == null) msg = "";
        if (msg.length() > 600) msg = msg.substring(0, 600) + "…";
        if (src == null) src = "";
        if (src.length() > 200) src = src.substring(src.length() - 200);
        android.util.Log.e("VVWeb", msg + " (" + src + ":" + line + ")");
        synchronized (consoleLog) {
            consoleLog.addLast(new String[]{String.valueOf(System.currentTimeMillis()), msg, src, String.valueOf(line)});
            while (consoleLog.size() > 50) consoleLog.removeFirst();
        }
    }

    static String consoleLogJson() {
        org.json.JSONArray a = new org.json.JSONArray();
        synchronized (consoleLog) {
            for (String[] e : consoleLog) {
                try { a.put(new org.json.JSONObject().put("t", Long.parseLong(e[0])).put("msg", e[1]).put("src", e[2]).put("line", Integer.parseInt(e[3]))); } catch (Exception ignored) {}
            }
        }
        return a.toString();
    }

    void detectWebView() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                android.content.pm.PackageInfo pi = WebView.getCurrentWebViewPackage();
                if (pi != null) { wvVersion = pi.versionName == null ? "" : pi.versionName; wvPackage = pi.packageName == null ? "" : pi.packageName; }
            }
            if (wvVersion.isEmpty()) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/([0-9.]+)").matcher(web.getSettings().getUserAgentString());
                if (m.find()) wvVersion = m.group(1);
            }
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("^(\\d+)").matcher(wvVersion);
            if (m2.find()) wvMajor = Integer.parseInt(m2.group(1));
        } catch (Exception ignored) {}
    }

    /** Once per install (per WebView major): the site needs a reasonably modern WebView. */
    void maybeWebViewHint() {
        if (isFinishing() || !resumed || wvMajor <= 0 || wvMajor >= 111) return;
        SharedPreferences sp = getSharedPreferences("app", Context.MODE_PRIVATE);
        if (sp.getBoolean("wvHintShown", false)) return;
        sp.edit().putBoolean("wvHintShown", true).apply();
        final String pkg = wvPackage.isEmpty() ? "com.google.android.webview" : wvPackage;
        try {
            new VvDialog(this)
                .title(getString(R.string.wv_title))
                .chip(wvVersion.isEmpty() ? null : "WebView " + wvMajor)
                .message(getString(R.string.wv_msg, wvVersion))
                .primary(getString(R.string.wv_update), () -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                    catch (Exception e) { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {} }
                })
                .secondary(getString(R.string.wv_later), null)
                .show();
        } catch (Exception ignored) {}
    }

    /** window.alert / confirm / prompt of the page in the app's own dialog style (the WebView's stock dialog is never shown). Every JsResult is answered exactly once. */
    boolean jsDialog(String url, String msg, int kind, String promptDefault, android.webkit.JsResult res) {   // kind: 0 alert, 1 confirm, 2 prompt
        if (isFinishing() || isDestroyed()) { res.cancel(); return true; }
        final boolean[] done = {false};
        String host = "";
        try { host = Uri.parse(url).getHost(); } catch (Exception ignored) {}
        VvDialog d = new VvDialog(this).title(host == null || host.isEmpty() ? getString(R.string.app_name) : host)
            .message(msg == null ? "" : msg).cancelable(true);
        if (kind == 2) {
            android.webkit.JsPromptResult pr = (android.webkit.JsPromptResult) res;
            d.input("", promptDefault, t -> { if (!done[0]) { done[0] = true; pr.confirm(t); } }).primary(getString(R.string.js_ok), null);
        } else d.primary(getString(R.string.js_ok), () -> { if (!done[0]) { done[0] = true; res.confirm(); } });
        if (kind >= 1) d.secondary(getString(R.string.js_cancel), () -> { if (!done[0]) { done[0] = true; res.cancel(); } });
        d.onDismiss(() -> {
            if (done[0]) return;
            done[0] = true;
            if (kind == 0) res.confirm(); else res.cancel();   // dismissing = OK for alert, Cancel for confirm / prompt
        });
        d.show();
        return true;
    }

    /** IME height (px) -> page: CSS var --vv-kb / --kb, class vv-kb-open and event vvvion-app-keyboard {height, visible, open} (CSS px). Coalesced, only on change. */
    void postKeyboard(int px) {
        kbPx = px;
        ui.removeCallbacks(kbR);
        ui.postDelayed(kbR, 30);
    }

    void sendKeyboard() {
        if (web == null) return;
        int h = Math.round(kbPx / getResources().getDisplayMetrics().density);
        if (h == kbSent) return;
        if (!trustedPage) return;
        kbSent = h;
        web.evaluateJavascript("window.__vvKb&&window.__vvKb(" + h + "," + (h > 0) + ")", null);
    }

    String keyboardJson() { return "{\"height\":" + Math.round(kbPx / getResources().getDisplayMetrics().density) + ",\"visible\":" + (kbPx > 0) + "}"; }

    boolean shareText(String title, String text, String url) {
        StringBuilder b = new StringBuilder();
        if (text != null && !text.isEmpty()) b.append(text);
        if (url != null && !url.isEmpty() && (text == null || !text.contains(url))) { if (b.length() > 0) b.append('\n'); b.append(url); }
        if (b.length() == 0 || !resumed) return false;
        if (b.length() > 100000) b.setLength(100000);
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, b.toString());
        if (title != null && !title.isEmpty()) send.putExtra(Intent.EXTRA_SUBJECT, AppNotifier.clip(title, 200));
        try { startActivity(Intent.createChooser(send, title != null && !title.isEmpty() ? AppNotifier.clip(title, 60) : null)); return true; }
        catch (Exception e) { return false; }
    }

    void copyText(String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("vvvion", text == null ? "" : text));
        } catch (Exception ignored) {}
    }

    // ---------- bridge helpers ----------
    static void ui(Runnable work) { MainActivity a = inst; if (a != null) a.ui.post(work); }
    private static volatile long leftFront = -1;
    /** Milliseconds since the app was on the screen; -1: not since it was started. */
    static long sinceFront() { long at = leftFront; return isForeground() ? 0 : at < 0 ? -1 : android.os.SystemClock.elapsedRealtime() - at; }
    static boolean isForeground() { MainActivity a = inst; return a != null && a.resumed; }
    static boolean hasWeb() { MainActivity a = inst; return a != null && a.web != null; }

    static boolean isTrusted(String url) {
        if (url == null) return false;
        return NativeUrlPolicy.isTrusted(url);
    }

    /** Only vvvion.space URLs (or paths on it) may be opened inside the app; anything else falls back to the home page. */
    static Uri safeUrl(Uri u) {
        if (u == null) return Uri.parse(HOME);
        if (u.getScheme() == null && u.getHost() == null) {
            String p = u.toString();
            return Uri.parse(HOME + (p.startsWith("/") ? p.substring(1) : p));
        }
        return isTrusted(u.toString()) ? u : Uri.parse(HOME);
    }

    void loadBridgeJs() {
        try (InputStream in = getAssets().open("app/typing-haptics.js")) { typingHapticsJs = Updater.read(in); } catch (IOException ignored) {}
        try (InputStream in = getAssets().open("app/vv-bridge.js")) { bridgeJs = Updater.read(in); } catch (IOException ignored) {}
    }

    private String injectCap, injectScript;

    void inject(WebView v) {
        if (v != web || !bridgeDocumentReady || bridgeJs == null || !trustedPage || !isTrusted(v.getUrl())) return;
        // Heavy asset submits once per committed document. The capability stays in
        // a closure, and Java also rejects calls from previous navigations.
        String cap = bridgeCapability.value();
        if (cap.equals(submittedBridgeCapability)) return;
        if (!cap.equals(injectCap)) {
            injectScript = BridgeScript.build(cap, bridgeJs, typingHapticsJs);
            injectCap = cap;
        }
        submittedBridgeCapability = cap;
        v.evaluateJavascript(injectScript, result -> {
            if (v != web || !cap.equals(bridgeCapability.value())) return;
            if (!"true".equals(result)) {
                // Allow one fallback at onPageFinished, not an ongoing retry.
                submittedBridgeCapability = null;
                Diag.count("bridgeInstallError");
            } else {
                kbSent = -1; sendKeyboard();
                if (nativeShell != null) nativeShell.schedulePageObservation();
                deliverIncoming();
                if (trustedPage && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                    // Non-sensitive emulator evidence: prove authenticated and forged bridge calls reach native code.
                    v.evaluateJavascript("(function(){try{return JSON.stringify({version:window.VvvionApp.info().version,forgedRejected:window.VvvionNative.info('')==='{}'})}catch(e){return 'bridge-not-ready'}})()",
                        evidence -> android.util.Log.i("VVBridge", evidence));
                }
            }
        });
    }

    /** Opens a link (notification tap, VIEW intent) without reloading the SPA, so music/streams keep running. */
    void navigateTo(Uri target) {
        if (web == null || target == null || !isTrusted(target.toString())) return;
        if (nativeChats != null && nativeChats.open(target)) return;
        if (nativeShell != null) nativeShell.beforeWebNavigation();
        final WebView current = web;
        final long sequence = ++navigateSequence;
        final String url = target.toString();
        if (web.getUrl() == null || !isTrusted(web.getUrl()) || loaderVisible || mainFailed || offlineVisible) { hideOfflineScreen(); mainFailed = false; web.loadUrl(url); return; }
        final String q = org.json.JSONObject.quote(url);
        String js = "(function(){try{var u=new URL(" + q + ");if(u.origin!==location.origin)return 'no';var p=u.pathname+u.search+u.hash;"
            + "if(window.VvvionApp&&typeof window.VvvionApp.navigate==='function'&&window.VvvionApp.navigate(p)!==false)return 'ok';"
            + "if(window.__vvvionNavigate){window.__vvvionNavigate(p);return 'ok'}"
            + "if(u.pathname+u.search!==location.pathname+location.search){history.pushState(history.state,'',p);"
            + "window.dispatchEvent(new PopStateEvent('popstate',{state:history.state}))}return 'ok'}catch(e){return 'no'}})()";
        current.evaluateJavascript(js, r -> {
            if (web != current || sequence != navigateSequence) return;
            if (!"\"ok\"".equals(r)) { current.loadUrl(url); return; }
            // The site removes ?new=1 as soon as the chat is open. Taking that for a failure reloaded the page and lost the draft.
            if (url.equals(HOME + "?new=1")) return;
            ui.postDelayed(() -> {
                if (web != current || sequence != navigateSequence) return;
                current.evaluateJavascript("(location.pathname+location.search+location.hash)", raw -> {
                    if (web != current || sequence != navigateSequence) return;
                    String have = null;
                    try { have = new org.json.JSONTokener(raw == null ? "null" : raw).nextValue().toString(); }
                    catch (org.json.JSONException ignored) {}
                    if (!NativeRoute.sameDestination(url, have)) current.loadUrl(url);
                    else if (nativeShell != null) nativeShell.webRouteChanged(HOME + have.substring(1));
                });
            }, 1200);
        });
    }

    /** From the media service / lock screen: forwarded to the injected script. */
    static void mediaCmd(String cmd, long arg) {
        final MainActivity a = inst;
        if (a == null || a.web == null) return;
        a.ui.post(() -> {
            if (a.web == null) return;
            a.web.evaluateJavascript("window.__vvMedia&&window.__vvMedia.cmd(" + org.json.JSONObject.quote(cmd) + "," + arg + ")", null);
        });
    }

    /** Howler path needs the WebView; the native path needs it only while playing / buffering / retrying. */
    static boolean keepWebViewAlive() { return MediaPlaybackService.active() || NativePlayer.holdsWebView(); }

    /** Service started/stopped: keep the WebView running while the service lives, pause it again once it is gone in background. */
    static void onMediaServiceState() {
        final MainActivity a = inst;
        if (a == null) return;
        a.ui.post(() -> {
            a.updateWebPause();
        });
    }

    static void emitToPage(String event, String jsObjectLiteral) {
        final MainActivity a = inst;
        if (a == null || a.web == null) return;
        a.ui.post(() -> { if (a.web != null && trustedPage) a.web.evaluateJavascript("window.__vvEmit&&window.__vvEmit('" + event + "'," + jsObjectLiteral + ")", null); });
    }

    void emitNotificationState() {
        emitToPage("vvvion-app-notifications", "{enabled:" + AppNotifier.canNotify(this) + "}");
    }

    /** False once Android will no longer show the notification permission dialog (denied twice): only the system settings page can help. */
    boolean canAskNotifications() {
        if (Build.VERSION.SDK_INT < 33) return false;
        SharedPreferences sp = getSharedPreferences("app", Context.MODE_PRIVATE);
        return !sp.getBoolean("notifAsked", false) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS);
    }

    /** Android 13+ runtime permission. fromWeb=true: the site asked (always allowed); false: automatic, at most once. */
    void askNotifications(boolean fromWeb) {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) { emitNotificationState(); return; }
        SharedPreferences sp = getSharedPreferences("app", Context.MODE_PRIVATE);
        if (!fromWeb && sp.getBoolean("notifAsked", false)) return;
        sp.edit().putBoolean("notifAsked", true).apply();
        if (resumed) { AppLock.errand(); requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3); }
    }

    /** First time music plays: ask for the notification permission so the player controls can be shown. */
    void onMusicStarted() { askNotifications(false); }
    static void musicStarted() { final MainActivity a = inst; if (a != null) a.ui.post(a::onMusicStarted); }

    // ---------- smooth start: keep the system splash until the page is ready ----------
    void holdSplash() {
        final View content = findViewById(android.R.id.content);
        content.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (splashHeld) return false;
                ViewTreeObserver o = content.getViewTreeObserver();
                if (o.isAlive()) o.removeOnPreDrawListener(this);
                return true;
            }
        });
        ui.postDelayed(splashTimeout, SPLASH_MAX_MS);
        ui.postDelayed(() -> releaseSplash(false), 120);   // beta2: let the system splash go almost at once, the branded loader takes over
    }

    void onSplashTimeout() {
        if (!splashHeld) return;
        releaseSplash(web != null && web.getProgress() >= 70 && !mainFailed && !offlineVisible);
    }

    /** @param pageReady true: the page is drawable, hide the native loader and fade the WebView in; false: show the native loader. */
    void releaseSplash(boolean pageReady) {
        if (!splashHeld) return;
        splashHeld = false;
        settleWeb();
        ui.removeCallbacks(splashTimeout);
        if (pageReady) {
            hideLoaderNow();
            fadeWeb(0f, 200);
        } else loaderShownAt = SystemClock.uptimeMillis();
        applyBarColors();
        root.invalidate();
    }

    /** Hints for the web app (window.VvvionApp.perf()). Computed once. */
    static String perfCache;
    String perfJson() {
        if (perfCache != null) return perfCache;
        boolean low = false; long ramMb = 0; int hz = 60;
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo(); am.getMemoryInfo(mi);
            ramMb = mi.totalMem / (1024 * 1024);
            low = am.isLowRamDevice() || ramMb <= 3300 || Build.VERSION.SDK_INT <= 27;
        } catch (Exception ignored) {}
        try { hz = Math.round(getWindowManager().getDefaultDisplay().getRefreshRate()); } catch (Exception ignored) {}
        int cores = Runtime.getRuntime().availableProcessors();
        boolean reduce = false;
        try {
            reduce = Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Exception ignored) {}
        try {
            perfCache = new org.json.JSONObject().put("lowEnd", low).put("reduceMotion", reduce).put("hz", hz)
                .put("ramMb", ramMb).put("cores", cores).put("sdk", Build.VERSION.SDK_INT).toString();
        } catch (Exception e) { perfCache = "{}"; }
        return perfCache;
    }

    /** True for 4 GB-class and weaker devices (same rule that the page receives as perf().lowEnd). */
    boolean lowEnd() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo(); am.getMemoryInfo(mi);
            return am.isLowRamDevice() || mi.totalMem / (1024 * 1024) <= 3300 || Build.VERSION.SDK_INT <= 27;
        } catch (Exception e) { return false; }
    }

    /** The page keeps its own layout (textZoom 100 by default), but follows the system font size from 1.0 up to 1.3 so large-text users are not locked out. */
    static int textZoomFor(float fontScale) { return Stability.textZoomFor(fontScale); }
    void applyTextZoom(WebSettings s) { s.setTextZoom(textZoomFor(getResources().getConfiguration().fontScale)); }

    boolean animationsOn() {
        try { return Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f; } catch (Exception e) { return true; }
    }

    void fadeWeb(float from, long ms) {
        if (web == null || !animationsOn()) { if (web != null) web.setAlpha(1f); return; }
        web.animate().cancel();
        web.setAlpha(from);
        web.animate().alpha(1f).setDuration(ms).setInterpolator(new DecelerateInterpolator()).withEndAction(() -> web.setAlpha(1f)).start();
    }

    /** The page comes forward a little while the loader fades: one movement instead of a cut. */
    private void riseWeb() {
        if (web == null || !animationsOn() || lowEnd()) return;
        web.animate().cancel();
        web.setAlpha(1f);
        web.setScaleX(.985f); web.setScaleY(.985f);
        web.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new DecelerateInterpolator(1.8f))
            .withEndAction(() -> { if (web != null) { web.setScaleX(1f); web.setScaleY(1f); } }).start();
    }

    void hideLoaderNow() {
        loaderVisible = false; applyBarColors();
        ui.removeCallbacks(loaderTimeout);
        ui.removeCallbacks(readyAfterLoaderMinimum);
        if (loader != null) loader.hideImmediately();
        if (nativeChats != null && nativeChats.active()) chatsShown(true);
    }

    // ---------- thin top progress bar (only for navigations slower than 300 ms) ----------
    void navStart() {
        if (splashHeld || loaderVisible || offlineVisible) return;
        navActive = true;
        ui.removeCallbacks(showBarR);
        ui.postDelayed(showBarR, 300);
    }

    void showBar() {
        if (!navActive || progressBar == null || web == null) return;
        progressBar.animate().cancel();
        progressBar.setScaleX(Math.max(0.05f, web.getProgress() / 100f));
        progressBar.setAlpha(1f);
        progressBar.setVisibility(View.VISIBLE);
        barShown = true;
    }

    void onProgress(int p) {
        if (web == null) return;
        if (splashHeld && p >= 70 && loaderVisible && !mainFailed) web.evaluateJavascript(READY_JS, null);
        if (!barShown) return;
        float sx = Math.max(0.05f, p / 100f);
        if (animationsOn()) progressBar.animate().scaleX(sx).setDuration(120).start(); else progressBar.setScaleX(sx);
    }

    void navEnd() {
        navActive = false;
        ui.removeCallbacks(showBarR);
        if (!barShown || progressBar == null) return;
        barShown = false;
        progressBar.animate().cancel();
        if (animationsOn()) {
            progressBar.animate().scaleX(1f).setDuration(120).withEndAction(() ->
                progressBar.animate().alpha(0f).setDuration(180).withEndAction(() -> progressBar.setVisibility(View.GONE)).start()).start();
        } else progressBar.setVisibility(View.GONE);
    }

    // ---------- offline screen ----------
    boolean isOnline() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            android.net.NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) { return true; }
    }

    boolean isNetworkError(int code) {
        switch (code) {
            case WebViewClient.ERROR_HOST_LOOKUP: case WebViewClient.ERROR_CONNECT: case WebViewClient.ERROR_IO: case WebViewClient.ERROR_TIMEOUT:
                return true;
            case WebViewClient.ERROR_UNKNOWN: return !isOnline();
            default: return !isOnline() && code != WebViewClient.ERROR_UNSUPPORTED_SCHEME;
        }
    }

    void showOfflineScreen(String url) {
        failedUrl = url; mainFailed = true;
        navEnd(); ptr.done();
        releaseSplash(false);
        hideLoaderNow();
        if (!offlineVisible) {
            offlineVisible = true; applyBarColors();
            offline.animate().cancel();
            offline.setVisibility(View.VISIBLE);
            if (animationsOn()) { offline.setAlpha(0f); offline.animate().alpha(1f).setDuration(160).start(); } else offline.setAlpha(1f);
        }
    }

    void hideOfflineScreen() {
        if (!offlineVisible) return;
        offlineVisible = false; applyBarColors();
        offline.animate().cancel();
        offline.setVisibility(View.GONE);
    }

    void registerNet() {
        if (netCb != null) return;
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { ui.post(MainActivity.this::onNetBack); Widgets.refreshOnNetwork(MainActivity.this); }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Exception ignored) { netCb = null; }
    }

    /** Connectivity is back: if the offline screen is up, retry once (rate limited). Music keeps playing meanwhile. */
    void onNetBack() {
        if (!offlineVisible) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastAutoRetry < autoRetryDelay(autoRetries)) return;   // exponential backoff: a flapping network cannot cause a reload storm
        if (autoRetries >= MAX_AUTO_RETRIES) return;                      // then wait for the user's «Повторить»
        lastAutoRetry = now; autoRetries++;
        retryLoad();
    }

    static final int MAX_AUTO_RETRIES = 6;
    int autoRetries = 0;
    static long autoRetryDelay(int attempt) { return Stability.autoRetryDelay(attempt); }

    int nextRecoveryAttempt(SharedPreferences crash) {
        long now = SystemClock.elapsedRealtime();
        int attempts = Stability.recoveryAttempts(now, crash.getLong("last", 0L), crash.getInt("count", 0));
        crash.edit().putLong("last", now).putInt("count", attempts).apply();
        return attempts;
    }

    static boolean isGatewayFailure(int status) { return Stability.isGatewayFailure(status); }

    // ---------- downloads of blob: URLs the page cannot hand to DownloadManager ----------
    void runBlobSave(String url, String name, String mime) {
        ui.post(() -> {
            if (web == null) return;
            web.evaluateJavascript("window.__vvSaveBlob&&window.__vvSaveBlob(" + org.json.JSONObject.quote(url) + ","
                + org.json.JSONObject.quote(name == null ? "" : name) + "," + org.json.JSONObject.quote(mime == null ? "" : mime) + ")", null);
        });
    }

    // ---------- 3.0.8: reopen the last section on a cold start (as the desktop app does) ----------
    private String lastSaved = "";
    void rememberSection(String url) {
        if (url == null || url.equals(lastSaved) || !LastSection.allowed(url)) return;
        lastSaved = url;
        getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString("lastUrl", url).putLong("lastAt", System.currentTimeMillis()).apply();
    }
    String lastSection() {
        SharedPreferences p = getSharedPreferences("app", Context.MODE_PRIVATE);
        String u = p.getString("lastUrl", null);
        return u != null && LastSection.allowed(u) && LastSection.fresh(p.getLong("lastAt", 0), System.currentTimeMillis()) ? u : HOME;
    }

    // ---------- 3.0.8: saving pictures / files ----------
    String appVersion() {
        try { String n = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; return n == null ? "0" : n; } catch (Exception e) { return "0"; }
    }

    /** From VvvionApp.saveFile(url) and the long-press menu. */
    void saveUrl(String url, String name) {
        if (url == null || web == null) return;
        String low = url.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("blob:") || low.startsWith("data:")) { runBlobSave(url, name, ""); return; }
        if (!low.startsWith("https://")) { android.widget.Toast.makeText(this, R.string.dl_failed, android.widget.Toast.LENGTH_SHORT).show(); return; }
        String cd = name == null || name.trim().isEmpty() ? null : "attachment; filename*=UTF-8''" + Uri.encode(name.trim());
        downloads.onDownloadStart(url, web.getSettings().getUserAgentString(), cd, null, 0);
    }

    void shareFile(Uri u, String mime) {
        if (u == null || isFinishing()) return;
        try {
            Intent send = new Intent(Intent.ACTION_SEND).setType(mime == null || mime.isEmpty() ? "*/*" : mime).putExtra(Intent.EXTRA_STREAM, u)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(android.content.ClipData.newRawUri("", u));
            startActivity(Intent.createChooser(send, getString(R.string.activity_share)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) { android.widget.Toast.makeText(this, R.string.activity_share_error, android.widget.Toast.LENGTH_SHORT).show(); }
    }

    private final Handler imageRefHandler = new Handler(Looper.getMainLooper(), msg -> {
        if (!trustedPage || web == null || isFinishing() || isDestroyed()) return true;
        String url = msg.getData().getString("src");
        if (url == null || url.isEmpty()) url = msg.getData().getString("url");
        if (url != null && !url.isEmpty()) showImageMenu(url);
        return true;
    });

    boolean onWebLongPress() {
        if (web == null || !trustedPage || isFinishing()) return false;
        WebView.HitTestResult h = web.getHitTestResult();
        if (h == null) return false;
        int t = h.getType();
        if (t == WebView.HitTestResult.IMAGE_TYPE) { String u = h.getExtra(); if (u == null || u.isEmpty()) return false; showImageMenu(u); return true; }
        if (t == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
            web.requestImageRef(imageRefHandler.obtainMessage());
            return true;
        }
        return false;
    }

    void showImageMenu(String url) {
        if (isFinishing() || isDestroyed() || VvDialog.showing() || url == null) return;
        String low = url.toLowerCase(java.util.Locale.ROOT);
        if (!(low.startsWith("blob:") || low.startsWith("data:") || low.startsWith("https://"))) return;
        haptic("medium");
        VvDialog d = new VvDialog(this).title(getString(R.string.activity_image)).cancelable(true);
        d.row(new VvDialog.Row(getString(R.string.activity_gallery), getString(R.string.activity_album), () -> { VvDialog.dismissActive(); saveUrl(url, null); }));
        if (!low.startsWith("https://") || isTrusted(url)) d.row(new VvDialog.Row(getString(R.string.activity_share), getString(R.string.activity_share_help), () -> { VvDialog.dismissActive(); runBlobShare(url); }));
        if (low.startsWith("https://") && !isTrusted(url)) d.row(new VvDialog.Row(getString(R.string.activity_open_browser), url.length() > 60 ? url.substring(0, 59) + "…" : url, () -> { VvDialog.dismissActive(); openExternal(Uri.parse(url)); }));
        d.secondary(getString(R.string.activity_cancel), null);
        d.show();
    }

    void runBlobShare(String url) {
        ui.post(() -> { if (web != null) web.evaluateJavascript("window.__vvSaveBlob&&window.__vvSaveBlob(" + org.json.JSONObject.quote(url) + ",'','',true)", null); });
    }

    // ---------- haptics (VvvionApp.haptic) ----------

    void assistantTypingHaptic(String capability) {
        ui.post(() -> {
            if (!resumed || webPaused || !trustedPage || loaderVisible || offlineVisible
                    || web == null || !web.isShown() || !hasWindowFocus() || VvDialog.showing()
                    || (nativeShell != null && nativeShell.active()) || !bridgeCapability.accepts(capability)) return;
            Buzz.typing(this);
        });
    }

    void haptic(String type) { Buzz.named(this, type); }
}
