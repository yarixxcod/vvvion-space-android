/* VVVion Space app bridge — injected by the Android app on every page load (idempotent).
 * 1) CSS: no tap highlight / no focus box on mouse/touch.
 * 2) window.VvvionApp: API for the web app (notify, push token, permissions).
 * 3) Media: finds audio playback on its own (HTMLMediaElement hooks + navigator.mediaSession + player DOM),
 *    reports it to the native foreground service and executes notification buttons.
 */
(function (N) {
  'use strict';
  var H = document.documentElement;
  var DECOR = '.orb{display:none!important}'
    + '.chat-paper{animation:none!important}'
    + '.circle-glow,.mark-ring-2,.mark-core,.mark-dot,.mic-live,.player-wash,.player-cover{animation:none!important}';
  var APP_CSS = '*,*::before,*::after{-webkit-tap-highlight-color:rgba(0,0,0,0)!important}'
    + ':focus:not(:focus-visible){outline:none!important}'
    /* 3.0.0-beta3: a touch app has no keyboard focus ring; the site's light accent :focus-visible ring showed as a light square around round buttons (play/pause) after programmatic focus */
    + 'html.vv-app button:focus-visible,html.vv-app a:focus-visible,html.vv-app [role=button]:focus-visible,html.vv-app [role=tab]:focus-visible,html.vv-app summary:focus-visible{outline:none!important}'
    + 'html,body{overscroll-behavior:none}'
    /* 3.0.4: variables for the site's own layout (the native shell already applies the insets, so nothing is padded here) and no image ghost-drag */
    + ':root{--vv-safe-top:env(safe-area-inset-top,0px);--vv-safe-right:env(safe-area-inset-right,0px);--vv-safe-bottom:env(safe-area-inset-bottom,0px);--vv-safe-left:env(safe-area-inset-left,0px)}'
    + 'html.vv-app{-webkit-text-size-adjust:100%;text-size-adjust:100%}'
    + 'html.vv-app img{-webkit-user-drag:none}'
    /* 3.0.5: chat-history drawer. Each <li class="group relative overflow-hidden rounded-xl"> holds the swipe buttons «Закрепить»/«Удалить» (bg-danger = #e7a19c, 72px each,
       absolutely positioned at its right edge) UNDER the row. Both are clipped by the same anti-aliased rounded corners, so the pink button leaks through as small
       triangles at the right corners of every row. The buttons are only needed while the row is dragged (the site sets an inline transform then): hide them otherwise. */
    + '@supports selector(:has(a)){'
    + 'html.vv-app aside li.group>div.absolute.inset-y-0.right-0{visibility:hidden}'
    + 'html.vv-app aside li.group:has(>div[style*="transform"])>div.absolute.inset-y-0.right-0{visibility:visible}'
    + '}'
    /* Also protect installed apps while the server still runs an older keyboard bridge. */
    + 'html.vv-app.vv-kb-open .app-root{height:100dvh!important;max-height:100dvh!important}'
    + 'html.vv-app.vv-kb-open aside[data-circle]{bottom:0!important}'
    + 'button,a,[role=button]{-webkit-user-select:none;user-select:none}'
    /* 3.0.6: the site's «Продолжить» bar (marked by the bridge): room for the × button, one line, hidden while typing */
    + 'html.vv-app [data-vv-resume]{padding-right:46px!important;touch-action:pan-y;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;display:block}'
    + 'html.vv-app [data-vv-resume] .vv-resume-x{position:absolute;right:6px;top:50%;width:34px;height:34px;margin-top:-17px;display:flex;align-items:center;justify-content:center;border-radius:999px;font-size:22px;line-height:1;opacity:.65}'
    + 'html.vv-app.vv-kb-open [data-vv-resume]{visibility:hidden}'
    + 'html.vv-app [data-vv-connect-center]{display:flex;justify-content:center;margin-inline:auto;width:min(100%,22rem);min-height:48px;text-align:center}'
    /* no 300 ms / double-tap-zoom heuristics on anything tappable: a tap is a tap, a drag is a scroll */
    + 'a,button,[role=button],[role=tab],[role=menuitem],[role=switch],summary,label,input,select,textarea{touch-action:manipulation}'
    /* low-end devices / "remove animations": switch off decorative infinite animations that keep the main thread busy 24/7 */
    + DECOR.replace(/(^|\})([^{]+)\{/g, function (m, p, sel) { return p + sel.split(',').map(function (x) { return 'html.vv-lowend ' + x + ',html.vv-reduce-motion ' + x; }).join(',') + '{'; })
    + 'html.vv-lowend *,html.vv-lowend *::before,html.vv-lowend *::after{backdrop-filter:none!important;-webkit-backdrop-filter:none!important}';
  /* 4.5.0: on a big screen the app has its own menu at the left edge, so every menu of the page goes, with the room it took. */
  APP_CSS += 'html.vv-native-rail [data-site-nav="sections"],html.vv-native-rail .wd,html.vv-native-rail .wd-page{display:none!important}'
    + 'html.vv-native-rail{--nav-room:1rem!important}';
  function css() {
    try {
      H = H || document.documentElement; if (!H) return;
      H.classList.add('vv-app');
      if (document.getElementById('vv-app-css')) return;
      var host = document.head || H; if (!host) return;
      var s = document.createElement('style'); s.id = 'vv-app-css'; s.textContent = APP_CSS; host.appendChild(s);
    } catch (e) {}
  }
  css();
  if (window.__vvInit) return window.__vvInit === true;
  if (!N || !H) return false;
  window.__vvInit = 'installing';
  var PERF = {};
  var TAB = false;   /* 2.9.2: tablet flag (native: shorter display side >= 600 dp) */
  function isTab() { try { TAB = !!N.isTablet(); } catch (e) { TAB = false; } return TAB; }   /* cheap; not cached: a foldable can become a tablet when unfolded */
  try { PERF = JSON.parse(N.perf() || '{}'); } catch (e) {}
  var LK = 'vv.lowend';
  function storedLow() { try { var t = +localStorage.getItem(LK) || 0; return !!t && Date.now() - t < 7 * 864e5; } catch (e) { return false; } }
  function applyCls() {
    try {
      if (!H.classList.contains('vv-app')) H.classList.add('vv-app');
      if ((PERF.lowEnd || storedLow()) && !H.classList.contains('vv-lowend')) H.classList.add('vv-lowend');
      if (PERF.reduceMotion && !H.classList.contains('vv-reduce-motion')) H.classList.add('vv-reduce-motion');
      H.classList.toggle('vv-tablet', isTab());
      try { H.classList.toggle('vv-native-rail', !!N.rail()); } catch (e) {}
    } catch (e) {}
  }
  applyCls();
  /* Observers: ONE throttled callback (<= 4/s), only attribute 'class' on <html> and direct children of <head>/<html> (no subtree). */
  var pend = 0;
  function later() { if (pend) return; pend = setTimeout(function () { pend = 0; css(); applyCls(); }, 250); }
  try {
    var mo = new MutationObserver(later);
    mo.observe(H, { childList: true, attributes: true, attributeFilter: ['class'] });
    if (document.head) mo.observe(document.head, { childList: true });
  } catch (e) {}
  /* Runtime FPS probe: on the first touch after the page settled (>6 s), look at 2.5 s of frames. > 20 % of frames slower than 45 ms
     => this phone cannot afford the decorative effects: add html.vv-lowend and remember it for a week. One passive listener, removed afterwards. */
  (function () {
    if (H.classList.contains('vv-lowend')) return;
    function probe() {
      if (performance.now() < 6000 || document.hidden) return;
      document.removeEventListener('touchstart', probe, true);
      var n = 0, bad = 0, last = 0, t0 = 0;
      (function f(t) {
        if (!last) { last = t0 = t; } else { n++; if (t - last > 45) bad++; last = t; }
        if (t - t0 < 2500) requestAnimationFrame(f);
        else if (n > 20 && bad / n > 0.2) { try { localStorage.setItem(LK, String(Date.now())); } catch (e) {} H.classList.add('vv-lowend'); }
      })(performance.now());
    }
    document.addEventListener('touchstart', probe, { passive: true, capture: true });
  })();

  var VERSION = '4.22.0';
  function safe(f) { try { return f(); } catch (e) { return undefined; } }

  /* 3.0.5: best-effort text of the answer that was just rendered (the site's markdown container .prose-y), for notifications that come without a preview. */
  function lastAnswer() {
    var n = document.querySelectorAll('.prose-y');
    for (var i = n.length - 1; i >= 0; i--) {
      var t = String(n[i].innerText || n[i].textContent || '').replace(/[ \t]+\n/g, '\n').replace(/\n{3,}/g, '\n\n').trim();
      if (t.length > 1) return t.length > 1500 ? t.slice(0, 1499) + '\u2026' : t;
    }
    return '';
  }
  function withPreview(o) {
    var r = {}; for (var k in o) r[k] = o[k];
    if (r.channel === 'ai' && !r.preview && (!r.kind || r.kind === 'ai_ready') && /^\s*\u041e\u0442\u0432\u0435\u0442 \u0433\u043e\u0442\u043e\u0432[.!\s]*$/i.test(String(r.body || '')) && /(^|[?&])chat=/.test(String(r.url || ''))) {
      var t = safe(lastAnswer); if (t) r.preview = t;
    }
    return r;
  }

  /* ---------- window.VvvionApp ---------- */
  var App = {
    isApp: true,
    version: VERSION,
    /** notify({id, channel:'messages'|'ai'|'subs'|'money'|'security'|'system', title, body, url, onlyWhenBackground=true,
     *   3.0.5 optional: preview, chat, model, ts, icon, group, actions:[{title,url}], kind:'ai_ready'|'ai_fail'|'message'|'info'}) -> boolean shown.
     *  An 'ai' notification with the generic body «Ответ готов» and no preview gets the text of the last answer on the page (best effort). */
    notify: function (o) { return !!safe(function () { return N.notify(JSON.stringify(withPreview(o || {}))); }); },
    cancelNotification: function (id) { safe(function () { N.cancelNotification(String(id)); }); },
    /** Asks the Android 13+ permission (no-op below 13 / already granted). Result: event 'vvvion-app-notifications'. */
    requestNotificationPermission: function () { safe(function () { N.requestNotificationPermission(); }); },
    notificationsEnabled: function () { return !!safe(function () { return N.notificationsEnabled(); }); },
    openNotificationSettings: function () { safe(function () { N.openNotificationSettings(); }); },
    /** FCM token or '' (empty when the build has no Firebase or the token is not ready yet). Event: 'vvvion-app-push-token'. */
    getPushToken: function () { return safe(function () { return N.pushToken(); }) || ''; },
    pushAvailable: function () { return !!safe(function () { return N.pushAvailable(); }); },
    /** haptic('light'|'medium'|'heavy'|'success'|'warning'|'error'|'selection') */
    haptic: function (t) { safe(function () { N.haptic(String(t || 'light')); }); },
    /** Device hints: {lowEnd, reduceMotion, hz, ramMb, cores, sdk, lowEndActive} -- lowEndActive reflects html.vv-lowend (native hint or runtime FPS probe). */
    perf: function () { var o = {}; for (var k in PERF) o[k] = PERF[k]; o.lowEndActive = H.classList.contains('vv-lowend'); return o; },
    /** Force the low-end profile on/off for this device (persisted ~7 days). */
    setLowEnd: function (on) { try { if (on) localStorage.setItem(LK, String(Date.now())); else localStorage.removeItem(LK); } catch (e) {} H.classList.toggle('vv-lowend', !!on); },
    /** The app ships its own native pull-to-refresh; call pullToRefresh(false) if the site's own PTR should be the only one. */
    pullToRefresh: function (on) { safe(function () { N.pullToRefresh(!!on); }); },
    /** 2.9.0: share({title?, text?, url?}) -> system share sheet (text/plain); returns false if nothing to share. */
    share: function (o) { o = o || {}; if (!o.text && !o.url) return false; return !!safe(function () { return N.share(JSON.stringify({ title: o.title || '', text: o.text || '', url: o.url || '' })); }); },
    /** Copies plain text through the Android clipboard (works without a user-gesture check). */
    copy: function (t) { safe(function () { N.copy(String(t == null ? '' : t)); }); },
    /** Unread counter on the launcher icon (via a silent notification; 0 clears). Returns false if notifications are not allowed. */
    badge: function (n) { return !!safe(function () { return N.badge(Math.max(0, Math.min(999, n | 0))); }); },
    /** Last 50 console.error entries: [{t, msg, src, line}] */
    debugLog: function () { return safe(function () { return JSON.parse(N.debugLog() || '[]'); }) || []; },
    webViewVersion: function () { return safe(function () { return N.webViewVersion(); }) || ''; },
    /** {version, versionCode, sdk, device, webView, webViewMajor, webViewPackage} */
    info: function () { return safe(function () { return JSON.parse(N.info() || '{}'); }) || {}; },
    /** 2.9.2: true on tablets (shorter display side >= 600 dp); also html.vv-tablet and the user agent token "VvvionTablet". */
    isTablet: function () { return isTab(); },
    /** 2.9.2: {tablet, smallestWidthDp, widthDp, heightDp, landscape}. Changes (rotation, split-screen, fold): event 'vvvion-app-screen'. */
    screen: function () { return safe(function () { return JSON.parse(N.screen() || '{}'); }) || {}; },
    /** Current keyboard state {height (css px), visible}. Changes: event 'vvvion-app-keyboard', CSS var --vv-kb, class html.vv-kb-open. */
    keyboard: function () { return safe(function () { return JSON.parse(N.keyboard() || '{}'); }) || { height: 0, visible: false }; },
    /** Feature detection for the site: VvvionApp.has('share'). */
    features: ['notify', 'push', 'haptic', 'perf', 'downloads', 'media', 'back', 'theme', 'keyboard', 'share', 'copy', 'badge', 'debugLog', 'webViewVersion', 'info',
      'backFallback', 'fileChooser', 'capture', 'deepLinks', 'fullscreenVideo', 'pullToRefresh', 'tablet', 'screen', 'nativePlayer', 'openExternal', 'bundledStatic', 'widgets',
      /* 3.0.4: detect with VvvionApp.has(..) before showing the button */ 'appSettings', 'checkUpdates', 'diagnostics', 'widgetSession', 'playerRestore',
      /* 3.0.5: notify() accepts preview/chat/model/ts/icon/group/actions/kind */ 'richNotify',
      /* 3.0.8 */ 'saveFile', 'shareFile', 'reminders', 'imageMenu', 'calendar',
      /* 4.0.5 */ 'attachPanel', 'camera', 'notifyReply', 'shareTarget',
      /* 4.0.6 */ 'playerTools', 'musicForget',
      /* 4.3.0: a live station plays in the native player; viewFile(url, name) */ 'radio', 'viewFile',
      /* 4.4.0: viewSite(name, entry, [{path, url}]) */ 'viewSite',
      /* 4.5.0: startCall(roomId, video) */ 'calls',
      /* 4.7.0: the app draws the player and the notices */ 'playerScreen', 'toasts'],
    has: function (f) { return App.features.indexOf(f) >= 0; }
  };
  // VPN uses the separately origin-scoped WebView message channel.
  var vpnNative = window.VvvionVpnNative;
  App.vpnAvailable = function () { return !!(vpnNative && typeof vpnNative.postMessage === 'function'); };
  var vpnId = 0;
  var vpnReplies = Object.create(null);
  if (App.vpnAvailable()) {
    App.features.push('vpn');
    vpnNative.onmessage = function (event) {
      var result = safe(function () { return JSON.parse(event.data); });
      if (result && vpnReplies[result.id]) vpnReplies[result.id](result);
    };
  }
  function vpnCall(method, url) {
    if (!App.vpnAvailable()) return Promise.resolve({accepted: false});
    return new Promise(function (resolve) {
      var id = ++vpnId;
      var timer = setTimeout(function () { done({accepted: false}); }, 2000);
      function done(result) {
        clearTimeout(timer);
        delete vpnReplies[id];
        resolve(result);
      }
      vpnReplies[id] = done;
      try {
        vpnNative.postMessage(JSON.stringify({id: id, method: method, url: url, capability: cap}));
      } catch (error) { done({accepted: false}); }
    });
  }
  App.vpnState = function () { return vpnCall('state'); };
  App.vpnImport = function (url) { return vpnCall('import', String(url || '').slice(0, 150)); };
  App.vpnConnect = function () { return vpnCall('connect'); };
  App.vpnDisconnect = function () { return vpnCall('disconnect'); };
  /* Same entry points as VVVion Desktop (window.VvvionDesktop.importVpn / openVpn): resolve to a boolean.
     importVpn: the app fetches the subscription, shows one native preview and, after «Подключить», saves it and connects. */
  var VPN_LINK = /^https:\/\/vvvion\.space\/api\/vpn\/[A-Za-z0-9_-]{20,80}$/;
  App.importVpn = function (url) {
    if (typeof url !== 'string' || !VPN_LINK.test(url)) return Promise.resolve(false);
    return vpnCall('import', url).then(function (r) { return !!(r && r.accepted); });
  };
  App.openVpn = function () { return vpnCall('open').then(function (r) { return !!(r && r.accepted); }); };
  if (App.vpnAvailable()) App.features.push('importVpn', 'openVpn');

  /* Account status for the native VVVion Connect screen, read with the site's own read-only server function — a copy of
     VVVion Desktop's src-tauri/src/vpn/account.js. Called by the app with a one-time challenge; only the fields the screen needs go back. */
  var VPN_RPC = '3b12d5a40329d89e076d9b8889542cf5089490fd39943fb26666f27924464b73';
  window.__vvVpnAccount = function (challenge) {
    if (!App.vpnAvailable() || typeof challenge !== 'string' || !/^[0-9a-f]{32}$/.test(challenge)) return;
    if (location.origin !== 'https://vvvion.space') return;
    function send(account) {
      try { vpnNative.postMessage(JSON.stringify({id: 0, method: 'account', challenge: challenge, account: account, capability: cap})); } catch (e) {}
    }
    var client = null;
    var links = document.querySelectorAll('link[rel="modulepreload"][href]');
    for (var i = 0; i < links.length && !client; i++) {
      var u = safe(function () { return new URL(links[i].getAttribute('href'), location.href); });
      if (u && u.origin === location.origin && /^\/assets\/createServerFn-[A-Za-z0-9_-]+\.js$/.test(u.pathname)) client = u.href;
    }
    if (!client) { send({state: 'unavailable'}); return; }
    import(client).then(function (module) {
      var factory = module.createClientRpc || module.n;
      if (typeof factory !== 'function') throw new Error('transport');
      var rpc = factory(VPN_RPC);
      if (typeof rpc !== 'function' || rpc.url !== '/_serverFn/' + VPN_RPC) throw new Error('rpc');
      return rpc({method: 'GET', signal: AbortSignal.timeout ? AbortSignal.timeout(12000) : undefined});
    }).then(function (request) {
      var response = {state: 'unavailable'};
      if (request && request.error && request.error.message === 'Unauthorized') response = {state: 'guest'};
      else if (request && !request.error && request.result && typeof request.result.active === 'boolean'
        && typeof request.result.blocked === 'boolean') {
        var plan = request.result;
        var bytes = function (v) { return Number.isSafeInteger(v) && v >= 0 ? v : null; };
        var expires = typeof plan.until === 'string' ? Date.parse(plan.until) : NaN;
        if (plan.token === null && !plan.active && !plan.blocked && plan.until === null) response = {state: 'none'};
        else if ((plan.token === null && !plan.active) || (typeof plan.token === 'string' && /^[A-Za-z0-9_-]{20,80}$/.test(plan.token))) {
          response = {state: 'plan', token: plan.token, active: plan.active, blocked: plan.blocked,
            quota: {upload: bytes(plan.uploadBytes), download: bytes(plan.downloadBytes), total: bytes(plan.trafficBytes),
              expire: isFinite(expires) && expires > 0 ? Math.floor(expires / 1000) : null}};
        }
      }
      send(response);
    }).catch(function (error) {
      send({state: error && error.message === 'Unauthorized' ? 'guest' : 'unavailable'});
    });
  };

  /* The site already owns the native-import action. Keep one button (and its React
     handler) rather than injecting a second card. Find it only in the subscription section. */
  var CONNECT_ACTION_LABELS = [
    'Подключить в приложении', 'Connect in the app', 'Қолданбада қосылу'
  ];
  function centerVpnCabinetAction() {
    var action = null;
    if (/[?&]svc=vpn(?:&|$)/.test(location.search)) {
      var links = document.querySelectorAll('details p.font-mono');
      for (var i = 0; i < links.length && !action; i++) {
        if (!VPN_LINK.test((links[i].textContent || '').trim())) continue;
        var section = links[i].closest('section');
        if (!section) continue;
        var buttons = section.querySelectorAll(':scope > button');
        for (var j = 0; j < buttons.length; j++) {
          var title = (buttons[j].textContent || '').replace(/\s+/g, ' ').trim();
          if (CONNECT_ACTION_LABELS.indexOf(title) !== -1) { action = buttons[j]; break; }
        }
      }
    }
    var old = document.querySelector('[data-vv-connect-center]');
    if (old === action) return;
    if (old) old.removeAttribute('data-vv-connect-center');
    if (action) action.setAttribute('data-vv-connect-center', '');
  }
  // Only react to changes that can affect shell chrome or the site-owned Connect action.
  var NAV_CHROME = '[data-site-nav],[data-shell-header]';
  var CONNECT_CHROME = 'section,details,p.font-mono,button';
  var chromeTimer = 0, lastShellMarker = H.classList.contains('vv-android-shell');
  function vpnCabinet() { return /[?&]svc=vpn(?:&|$)/.test(location.search); }
  function scheduleChromeChange() {
    if (chromeTimer || document.hidden) return;
    chromeTimer = setTimeout(function () {
      chromeTimer = 0;
      if (document.hidden) return;
      if (App.vpnAvailable()) safe(centerVpnCabinetAction);
      safe(function () { N.shellChanged(); });
    }, 120);
  }
  function containsMatch(node, selector) {
    return node.nodeType === 1 && (node.matches(selector) || node.querySelector(selector));
  }
  function closestElement(node, selector) {
    var element = node.nodeType === 1 ? node : node.parentElement;
    return element && element.closest(selector);
  }
  if (typeof MutationObserver === 'function') {
    var shellObserver = new MutationObserver(function (records) {
      var vpn = vpnCabinet();
      var shellMarker = H.classList.contains('vv-android-shell');
      if (shellMarker && !lastShellMarker) scheduleChromeChange();
      lastShellMarker = shellMarker;
      for (var i = 0; i < records.length; i++) {
        var record = records[i], target = record.target;
        if ((target.nodeType === 1 && target.matches(NAV_CHROME))
          || (vpn && closestElement(target, 'details,button'))) {
          scheduleChromeChange(); break;
        }
        if (record.type === 'childList') {
          var selector = vpn ? NAV_CHROME + ',' + CONNECT_CHROME : NAV_CHROME;
          if (Array.prototype.some.call(record.addedNodes, function (node) { return containsMatch(node, selector); })
            || Array.prototype.some.call(record.removedNodes, function (node) { return containsMatch(node, selector); })) {
            scheduleChromeChange(); break;
          }
        }
      }
    });
    shellObserver.observe(H, { attributes: true, attributeFilter: ['class'] });
    // The header and the menu of a section are drawn by the app; the page only says what they show.
    var sendBars = function () { safe(function () { N.bars(H.dataset.vvBars || ''); }); };
    new MutationObserver(sendBars).observe(H, { attributes: true, attributeFilter: ['data-vv-bars'] });
    sendBars();
    function watchChrome() {
      if (document.body) shellObserver.observe(document.body, {
        childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ['hidden', 'aria-hidden', 'class']
      });
      scheduleChromeChange();
    }
    if (document.body) watchChrome();
    else document.addEventListener('DOMContentLoaded', watchChrome, { once: true });
  }
  window.addEventListener('popstate', scheduleChromeChange);
  window.addEventListener('hashchange', scheduleChromeChange);
  window.addEventListener('vvvion-app-screen', scheduleChromeChange);
  document.addEventListener('visibilitychange', scheduleChromeChange);
  scheduleChromeChange();
  window.VvvionApp = App;

  /* ---------- 4.0.5: text and files shared from another app, or a photo from the shortcut ---------- */
  /* Fills the composer of the open chat the way a person would: a draft and attachments. Nothing is sent. */
  window.__vvIncoming = function (data) {
    if (!data || location.origin !== 'https://vvvion.space') return;
    var wanted = Array.isArray(data.files) ? data.files : [];
    var files = Promise.all(wanted.map(function (f) {
      if (!/^\/__vv\/incoming\/[0-9a-f]{32}\/[0-9]$/.test(f.url)) return null;
      return fetch(f.url, { cache: 'no-store' }).then(function (r) { return r.ok ? r.blob() : null; })
        .then(function (b) { return b && new File([b], String(f.name || 'file'), { type: String(f.type || b.type) }); })
        .catch(function () { return null; });
    }));
    var tries = 0;
    function ready(node) { return node && Object.keys(node).some(function (k) { return k.indexOf('__reactProps') === 0; }); }
    (function look() {
      var input = document.getElementById('chat-file');
      var form = input && input.closest('form');
      var field = form && form.querySelector('textarea');
      if (!ready(input) || (data.text && !ready(field))) { if (++tries < 80) setTimeout(look, 150); return; }
      if (data.text && field) {
        var old = field.value ? field.value + '\n' : '';
        Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(field, old + data.text);
        field.dispatchEvent(new Event('input', { bubbles: true }));
      }
      files.then(function (list) {
        list = list.filter(Boolean);
        if (!list.length) return;
        var box = new DataTransfer();
        list.forEach(function (f) { box.items.add(f); });
        input.files = box.files;
        input.dispatchEvent(new Event('change', { bubbles: true }));
      });
    })();
  };

  /* ---------- message hold compatibility ---------- */
  (function installMessageHold() {
    // The site's shared message menu listens for contextmenu on the body. Chromium can
    // hand a stationary touch to its native text recognizer and cancel Pointer Events
    // before the site's 450ms timer. A passive Touch Events fallback keeps scrolling,
    // swiping and the explicit Select Text sheet intact.
    var groupSelector = '[class~="group/msg"],[data-circle-message]';
    var triggerSelector = 'button[aria-haspopup="dialog"][aria-expanded][data-state]';
    var skipSelector = 'a,button,input,textarea,select,[contenteditable]:not([contenteditable="false"]),' +
      '[role="button"],[role="link"],video,audio,img,pre,[data-long-press-skip],.select-sheet';
    var messageLabels = ['Действия с сообщением', 'Message actions', 'Хабарлама әрекеттері'];
    var hold = null, timer = 0;
    function clear() {
      if (timer) window.clearTimeout(timer);
      timer = 0;
      hold = null;
    }
    function selectionActive() {
      var selection = window.getSelection();
      return !!(selection && !selection.isCollapsed);
    }
    function triggerFor(target) {
      var group = target.closest(groupSelector);
      if (!group || target.closest(skipSelector)) return null;
      var triggers = group.querySelectorAll(triggerSelector);
      for (var i = 0; i < triggers.length; i++) {
        var trigger = triggers[i];
        if (trigger.disabled || trigger.closest(groupSelector) !== group ||
            messageLabels.indexOf(trigger.getAttribute('aria-label')) === -1) continue;
        // Shared menu markup: [message body] [footer with the trigger]. Don't infer
        // ownership from localized body text or activate elements outside the body.
        var footer = trigger.parentElement;
        var body = footer && footer.previousElementSibling;
        if (body && body.contains(target)) return trigger;
      }
      return null;
    }
    function start(event) {
      clear();
      if (!event.isTrusted || document.hidden || event.touches.length !== 1 || selectionActive()) return;
      var target = event.target;
      if (!target || target.nodeType !== 1 || !target.closest) return;
      var trigger = triggerFor(target);
      if (!trigger || trigger.getAttribute('aria-expanded') !== 'false') return;
      var touch = event.touches[0];
      var state = { target: target, trigger: trigger, id: touch.identifier, x: touch.clientX, y: touch.clientY, handled: false };
      hold = state;
      timer = window.setTimeout(function () {
        timer = 0;
        if (hold !== state || document.hidden || !state.target.isConnected ||
            selectionActive() || triggerFor(state.target) !== state.trigger ||
            state.trigger.getAttribute('aria-expanded') !== 'false') return;
        // Route through the React handler, not through a reconstructed menu or native action.
        var menu = new MouseEvent('contextmenu', { bubbles: true, cancelable: true,
          button: 2, buttons: 2, clientX: state.x, clientY: state.y });
        state.target.dispatchEvent(menu);
        state.handled = menu.defaultPrevented;
        if (state.handled && !H.classList.contains('vv-reduce-motion') &&
            !window.matchMedia('(prefers-reduced-motion: reduce)').matches) App.haptic('heavy');
      }, 420);
    }
    function move(event) {
      if (!hold) return;
      var touch = event.touches[0];
      if (event.touches.length !== 1 || !touch || touch.identifier !== hold.id ||
          Math.hypot(touch.clientX - hold.x, touch.clientY - hold.y) > 10) clear();
    }
    function nativeMenu(event) {
      if (!event.isTrusted || !hold || !event.target || event.target.nodeType !== 1 ||
          triggerFor(event.target) !== hold.trigger) return;
      // Don't open a second menu for the same hold, or swallow native controls.
      if (hold.handled && !selectionActive()) {
        event.preventDefault();
        event.stopPropagation();
      }
      clear();
    }
    var capture = { passive: true, capture: true };
    document.addEventListener('touchstart', start, capture);
    document.addEventListener('touchmove', move, capture);
    document.addEventListener('touchend', clear, capture);
    document.addEventListener('touchcancel', clear, capture);
    document.addEventListener('scroll', clear, capture);
    document.addEventListener('contextmenu', nativeMenu, true);
    document.addEventListener('visibilitychange', clear);
    window.addEventListener('pagehide', clear);
  })();

  /* ---------- 3.0.0: native player (Media3 foreground service) + external links ---------- */
  /* The page keeps its own <audio> player as the fallback: every method below returns false / does nothing when it cannot work.
     Feature detection: VvvionApp.has('nativePlayer').  State pushes: window event 'vvvion-app-player', detail = {event, ...getState()}
     event: 'queue' | 'track' | 'play' | 'pause' | 'buffering' | 'ready' | 'seek' | 'progress' (1 s, foreground only) | 'ended' | 'error' | 'stop' | 'sync' | 'state' */
  function plPausePage() {
    safe(function () {
      var all = Array.prototype.slice.call(document.querySelectorAll('audio'));
      var pool = window.Howler && window.Howler._html5AudioPool; if (pool && pool.length) all = all.concat(Array.prototype.slice.call(pool));
      all.forEach(function (a) { try { if (isMusic(a) && !a.paused) a.pause(); } catch (e) {} });
    });
  }
  function plJson(o) { try { return JSON.stringify(o); } catch (e) { return ''; } }
  function plCall(name, arg) { return safe(function () { return N[name](arg); }); }
  /** playTrack({url, title?, artist?, album?, artwork?, id?, positionMs?, autoplay?, repeat?, shuffle?}) -> boolean (false: not playable natively, keep using <audio>). url: https URL or a site path like /api/disk/<id>. */
  App.playTrack = function (o) {
    if (!o || typeof o !== 'object') return false;
    var j = plJson(o); if (!j) return false;
    var ok = !!plCall('plTrack', j);
    if (ok) plPausePage();
    return ok;
  };
  /** setQueue([{url, title, artist, album, artwork, id}], startIndex = 0, {positionMs?, autoplay?, repeat?, shuffle?}) -> boolean */
  App.setQueue = function (items, startIndex, opts) {
    if (!Array.isArray(items) || !items.length) return false;
    var o = {}; if (opts) for (var k in opts) o[k] = opts[k];
    o.items = items; o.startIndex = startIndex | 0;
    var j = plJson(o); if (!j) return false;
    var ok = !!plCall('plQueue', j);
    if (ok) plPausePage();
    return ok;
  };
  /** 3.0.0-beta3: setWidgetCity('Алматы') -> city of the home-screen weather widget (same name the site uses for wttr.in). */
  App.setWidgetCity = function (c) { if (typeof c === 'string') safe(function () { N.setWidgetCity(c); }); };
  App.play = function () { safe(function () { N.plPlay(); }); };
  App.pause = function () { safe(function () { N.plPause(); }); };
  App.next = function () { safe(function () { N.plNext(); }); };
  App.prev = function () { safe(function () { N.plPrev(); }); };
  App.seek = function (ms) { ms = +ms; if (isFinite(ms) && ms >= 0) safe(function () { N.plSeek(ms); }); };
  App.stop = function () { safe(function () { N.plStop(); }); };
  App.setRepeat = function (m) { safe(function () { N.plRepeat(m === 'one' || m === 'all' ? m : 'off'); }); };
  App.setShuffle = function (on) { safe(function () { N.plShuffle(!!on); }); };
  /** updateMeta({index?, title?, artist?, album?, artwork?}) -> late tags / cover for a queued item (playback is not interrupted). */
  App.updateMeta = function (o) { var j = o && plJson(o); if (j) safe(function () { N.plMeta(j); }); };
  /** 4.0.6 (feature 'playerTools'): edits of the running queue without a break in the music. Items as in setQueue. */
  App.insertTracks = function (items, at) { if (!Array.isArray(items) || !items.length) return; var j = plJson({ items: items, at: at | 0 }); if (j) safe(function () { N.plInsert(j); }); };
  App.moveTrack = function (from, to) { safe(function () { N.plMove(from | 0, to | 0); }); };
  App.removeTrack = function (index) { safe(function () { N.plRemove(index | 0); }); };
  App.jumpTo = function (index) { safe(function () { N.plJump(index | 0); }); };
  /** 0.5 … 2, kept between launches. */
  App.setSpeed = function (rate) { rate = +rate; if (isFinite(rate)) safe(function () { N.plSpeed(rate); }); };
  /** {preset: 'flat'|'bass'|'vocal'|'bright'|'warm'|'night', even: boolean}, kept between launches. */
  App.setSound = function (o) { var j = o && plJson({ preset: String(o.preset || 'flat'), even: !!o.even }); if (j) safe(function () { N.plSound(j); }); };
  /** 4.0.6 (feature 'musicForget'): sign-out. Stops the player and deletes the music kept on the phone. */
  App.playerUi = function (mode) { safe(function () { N.plUi(mode === 'full' ? 'full' : 'mini'); }); };
  App.setSleep = function (minutes) { minutes = +minutes; if (isFinite(minutes)) safe(function () { N.plSleep(minutes); }); };
  App.toast = function (o) { var j = o && plJson(o); if (j) safe(function () { N.toast(j); }); };
  App.forgetMusic = function () { safe(function () { N.plForget(); }); };
  /** {available, active, playing, playWhenReady, buffering, state:'idle'|'buffering'|'ready'|'ended', index, count, id, url, title, artist, album, positionMs, durationMs, bufferedMs, repeat, shuffle, updatedAt} */
  App.getState = function () { return safe(function () { return JSON.parse(N.plState() || '{}'); }) || { available: false, active: false }; };
  /** 3.0.3: savedQueue() -> {has, count, index, id, title, artist, positionMs, savedAt}: the queue the native player had before the app/service was killed. */
  function rawSaved() { return safe(function () { return JSON.parse(N.plSaved() || '{}'); }) || { has: false }; }
  /*  3.0.6: {has:false} when the site's «Продолжить» bar must not appear (see RS below: shown already this launch, dismissed for this track,
      the native player already plays, offline, login screen). Unchanged data otherwise. */
  App.savedQueue = function () { var s = rawSaved(); if (!s || s.has !== true) return { has: false }; return safe(function () { return rsGate(s); }) === false ? { has: false } : s; };
  /** 3.0.3: restoreQueue() -> boolean. Loads that queue into the native player PAUSED at the saved position; call App.play() only on a user tap. */
  /*  3.0.6: when the restore comes from a tap on the «Продолжить» bar (an explicit user action) the track also starts playing. */
  App.restoreQueue = function () {
    var ok = !!plCall('plRestore');
    if (ok && rsTapAt && Date.now() - rsTapAt < 2000) { rsTapAt = 0; App.play(); }
    return ok;
  };
  /** 3.0.3: native settings sheet (notifications, update check, cache, diagnostics) and a manual update check. */
  /** 3.0.8: local calendar reminders that work with the app closed and without FCM.
   *  scheduleReminder({id, at (ms), title, body?, url? ('/?place=services&svc=calendar&event=<id>'), channel? (default 'calendar'), actions?, onlyWhenBackground? (default false)}) -> boolean.
   *  Same id = replace. Delivery: ~2 min early to ~8 min late (no exact-alarm permission); missed ones are shown on the next app start (< 6 h). */
  App.scheduleReminder = function (o) { var j = o && plJson(o); return !!(j && safe(function () { return N.schedule(j); })); };
  App.cancelReminder = function (id) { safe(function () { N.unschedule(String(id)); }); };
  /** [{id, at}] of the reminders still waiting on this phone. */
  App.scheduledReminders = function () { return safe(function () { return JSON.parse(N.scheduled() || '[]'); }) || []; };
  App.openAppSettings = function () { safe(function () { N.openAppSettings(); }); };
  App.checkForUpdates = function () { safe(function () { N.checkForUpdates(); }); };
  /** 3.0.3: anonymous counters (start time, crashes, downloads, memory). No URLs, tokens or messages. */
  App.diagnostics = function () { return safe(function () { return JSON.parse(N.diagnostics() || '{}'); }) || {}; };
  /** 3.0.3: call after login / logout so the home-screen balance widget updates at once. */
  App.widgetSessionChanged = function () { safe(function () { N.widgetSessionChanged(); }); };
  /** openExternal(url) -> boolean. https/http/tg/mailto/tel; t.me and tg: go to the Telegram app (browser if it is missing). */
  /** 4.3.0: a document of the site over the page: PDF pages, Word, Excel, slides, tables, HTML, ZIP. */
  App.viewFile = function (url, name) { return !!plCall('viewFile', JSON.stringify({ url: new URL(url, location.href).href, name: String(name || '') })); };
  App.viewSite = function (name, entry, files) { return !!plCall('viewSite', JSON.stringify({ name: String(name || ''), entry: String(entry || ''), files: (files || []).map(function (f) { return { path: String(f.path), url: new URL(f.url, location.href).href }; }) })); };
  /** 4.5.0: a call to the person of a private chat, on the app's own screen. */
  App.startCall = function (roomId, video) { return !!safe(function () { return N.startCall(String(roomId || '').slice(0, 80), video ? '1' : '0'); }); };
  App.openExternal = function (url) { return !!plCall('openExternal', String(url == null ? '' : url)); };

  /* ---------- 3.0.6: the site's «Продолжить: <трек>» bar ----------
     The site (player bar, messenger chunk) renders a fixed button over the bottom of the page when savedQueue().has. Its handler calls
     restoreQueue() and then reads getState() synchronously; the native restore used to be asynchronous, so the handler gave up: the tap did
     nothing and the bar stayed forever (it only re-checks on remount), covering the chat composer. Native now publishes the restored track at once
     (NativePlayer.provisional); here the bar gets: a × button, swipe-to-dismiss, auto-hide after 8 s, at most once per app launch, never again for a
     dismissed track, a position above the composer/keyboard, and it goes away as soon as anything plays. */
  /* RESUME-POLICY-BEGIN (pure functions; ResumeBarTest runs them with node) */
  var RS = {
    AUTO_HIDE_MS: 8000,
    PREFIX: /^\s*(\u041f\u0440\u043e\u0434\u043e\u043b\u0436\u0438\u0442\u044c|Continue|\u0416\u0430\u043b\u0493\u0430\u0441\u0442\u044b\u0440\u0443):\s*/,
    NO_SCREEN: /^\/(login|signin|sign-in|signup|sign-up|register|auth|reset|verify|onboarding)(\/|$)/i,
    /** identity of one saved track (a newer save of the same track counts as new) */
    key: function (s) { return s && s.has === true ? String(s.id || s.title || '') + '|' + String(s.savedAt || 0) : ''; },
    /** may the bar be shown? s: savedQueue summary, st: native getState(), c: {shownThisLaunch, dismissedKey, path, online} */
    allowed: function (s, st, c) {
      c = c || {};
      if (!s || s.has !== true || !String(s.title || '').trim() || !(s.id || s.count > 0)) return false;   // nothing valid to resume
      if (st && (st.active === true || st.playing === true)) return false;                                // something is loaded / playing already
      if (c.shownThisLaunch) return false;
      if (c.dismissedKey && c.dismissedKey === RS.key(s)) return false;
      if (c.online === false) return false;                                                               // the track streams from the site
      if (RS.NO_SCREEN.test(String(c.path || ''))) return false;                                          // no session there: restore cannot play
      return true;
    },
    /** is this text the site's resume bar? */
    isBar: function (text) { return RS.PREFIX.test(String(text || '')); },
    /** a horizontal swipe that dismisses */
    swipeOut: function (dx, dy, width) { dx = Math.abs(+dx || 0); return dx > Math.max(64, (+width || 0) * 0.3) && dx > Math.abs(+dy || 0) * 1.5; },
    /** CSS bottom (px) so the bar sits above the composer (its top edge, 0 = none) and the keyboard */
    bottom: function (viewportH, composerTop, keyboardH, gap) {
      gap = gap || 8;
      var b = composerTop > 0 && composerTop < viewportH ? viewportH - composerTop + gap : 0;
      return Math.max(b, (keyboardH > 0 ? keyboardH : 0) + gap, 12);
    }
  };
  /* RESUME-POLICY-END */
  var RS_DISMISSED = 'vv.resume.dismissed', RS_SHOWN = 'vv.resume.shown';
  var rsTapAt = 0, rsBar = null, rsTimer = 0, rsLayoutTimer = 0, rsFind = 0;
  function rsCtx() {
    var c = { path: location.pathname, online: navigator.onLine !== false };
    try { c.shownThisLaunch = sessionStorage.getItem(RS_SHOWN) === '1'; } catch (e) { c.shownThisLaunch = !!window.__vvResumeShown; }
    try { c.dismissedKey = localStorage.getItem(RS_DISMISSED) || ''; } catch (e) {}
    return c;
  }
  function rsGate(s) {
    var ok = RS.allowed(s, App.getState(), rsCtx());
    if (ok && !rsFind) rsLookFor(s);   // the site renders its bar right after this call
    return ok;
  }
  function rsCompTop() {
    var vh = window.innerHeight || 0, best = 0;
    var els = document.querySelectorAll('textarea,[contenteditable="true"],input[type="text"],input[type="search"],input:not([type])');
    for (var i = 0; i < els.length; i++) {
      var el = els[i], r = el.getBoundingClientRect();
      if (!r.width || !r.height || r.bottom < vh * 0.5 || r.top > vh) continue;
      var top = r.top, p = el.parentElement;
      for (var k = 0; p && k < 4; k++, p = p.parentElement) {   // the composer box around the field (attach/send buttons), not the whole page
        var q = p.getBoundingClientRect();
        if (q.height > vh * 0.4 || q.top < vh * 0.4) break;
        top = Math.min(top, q.top);
      }
      if (!best || top < best) best = top;
    }
    return best;
  }
  function rsLayout() {
    var b = rsBar; if (!b || !b.isConnected) return;
    var kb = safe(function () { return JSON.parse(N.keyboard() || '{}').height; }) || 0;
    b.style.bottom = RS.bottom(window.innerHeight || 0, rsCompTop(), kb, 8) + 'px';
  }
  function rsHide(dismiss) {
    var b = rsBar; rsBar = null;
    clearTimeout(rsTimer); clearInterval(rsLayoutTimer);
    window.removeEventListener('vvvion-app-player', rsOnPlayer); window.removeEventListener('resize', rsLayout); window.removeEventListener('vvvion-app-keyboard', rsLayout);
    document.removeEventListener('play', rsOnPlay, true);
    if (dismiss) { var k = RS.key(rawSaved()); if (k) try { localStorage.setItem(RS_DISMISSED, k); } catch (e) {} }
    if (!b) return;
    b.style.transition = 'opacity .18s ease,transform .18s ease'; b.style.opacity = '0';
    setTimeout(function () { b.style.display = 'none'; b.setAttribute('aria-hidden', 'true'); }, 190);   // React keeps its node; it is just not shown
  }
  function rsOnPlayer(e) { var d = e && e.detail; if (d && (d.playing || d.event === 'play' || d.event === 'stop' || d.event === 'error')) rsHide(false); }
  function rsOnPlay(e) { var t = e && e.target; if (t && t.tagName === 'AUDIO' || t && t.tagName === 'VIDEO') rsHide(false); }
  function rsLookFor(s) {
    var n = 0;
    rsFind = setInterval(function () {
      var bs = document.querySelectorAll('button.fixed'), hit = null;
      for (var i = 0; i < bs.length; i++) if (!bs[i].hasAttribute('data-vv-resume') && RS.isBar(bs[i].textContent)) { hit = bs[i]; break; }
      if (hit || ++n > 40) { clearInterval(rsFind); rsFind = 0; }
      if (hit) safe(function () { rsEnhance(hit, s); });
    }, 75);
  }
  function rsEnhance(b, s) {
    b.setAttribute('data-vv-resume', '1');
    try { sessionStorage.setItem(RS_SHOWN, '1'); } catch (e) { window.__vvResumeShown = true; }
    rsBar = b;
    var x = document.createElement('span');
    x.className = 'vv-resume-x'; x.setAttribute('role', 'button'); x.setAttribute('aria-label', '\u0417\u0430\u043a\u0440\u044b\u0442\u044c'); x.textContent = '\u00d7';
    b.appendChild(x);
    var sx = 0, sy = 0, dx = 0, dy = 0, drag = false, swiped = false;
    b.addEventListener('touchstart', function (e) { var t = e.touches[0]; sx = t.clientX; sy = t.clientY; dx = dy = 0; drag = true; swiped = false; b.style.transition = 'none'; }, { passive: true });
    b.addEventListener('touchmove', function (e) {
      if (!drag) return; var t = e.touches[0]; dx = t.clientX - sx; dy = t.clientY - sy;
      if (Math.abs(dx) > 8 && Math.abs(dx) > Math.abs(dy)) { swiped = true; b.style.transform = 'translateX(' + dx + 'px)'; b.style.opacity = String(Math.max(0.2, 1 - Math.abs(dx) / 260)); }
    }, { passive: true });
    function end() {
      if (!drag) return; drag = false;
      if (swiped && RS.swipeOut(dx, dy, b.getBoundingClientRect().width)) { b.style.transition = 'transform .18s ease,opacity .18s ease'; b.style.transform = 'translateX(' + (dx > 0 ? 120 : -120) + '%)'; rsHide(true); return; }
      b.style.transition = 'transform .18s ease,opacity .18s ease'; b.style.transform = ''; b.style.opacity = '';
    }
    b.addEventListener('touchend', end, { passive: true }); b.addEventListener('touchcancel', end, { passive: true });
    /* capture on the button itself runs before React's root listener: the × and a swipe never reach the site's handler */
    b.addEventListener('click', function (e) {
      if (swiped || e.target === x) { e.stopPropagation(); e.preventDefault(); swiped = false; if (e.target === x) rsHide(true); return; }
      rsTapAt = Date.now();
      setTimeout(function () {
        /* the site's handler restored and switched to its mini player (App.restoreQueue plays it). If it did not (older/changed site code), do it here. */
        var st = App.getState();
        if (!st.active) { rsTapAt = Date.now(); App.restoreQueue(); }
        rsTapAt = 0; rsHide(false);
      }, 350);
    }, true);
    window.addEventListener('vvvion-app-player', rsOnPlayer);
    window.addEventListener('resize', rsLayout); window.addEventListener('vvvion-app-keyboard', rsLayout);
    document.addEventListener('play', rsOnPlay, true);
    rsLayout(); rsLayoutTimer = setInterval(rsLayout, 500);
    rsTimer = setTimeout(function () { rsHide(false); }, RS.AUTO_HIDE_MS);
    if (!RS.allowed(rawSaved(), App.getState(), { path: location.pathname, online: navigator.onLine !== false })) rsHide(false);   // state went invalid meanwhile
  }

  /* ---------- saving blob:/data: files (a[download], FileSaver-style clicks) ---------- */
  var CHUNK = 196608;   // 192 KB, divisible by 3 -> every chunk is standalone base64
  function readB64(blob) {
    return new Promise(function (res, rej) {
      var fr = new FileReader();
      fr.onload = function () { var r = String(fr.result); res(r.slice(r.indexOf(',') + 1)); };
      fr.onerror = function () { rej(fr.error); };
      fr.readAsDataURL(blob);
    });
  }
  /* 3.0.8: the site's Content-Security-Policy (connect-src 'self' ...) has no blob:/data:, so fetch(blob:...) was REFUSED and every in-page save
     (chat photos, Диск, AI pictures, exports) ended with «Не удалось сохранить файл». The bridge now keeps its own map url -> Blob (no network, no CSP)
     and decodes data: URLs itself. fetch() stays only as a last resort for blobs created before the bridge was injected. */
  var BLOBS = {};
  safe(function () {
    var U = window.URL; if (!U || U.__vvBlobReg) return;
    var oc = U.createObjectURL, orv = U.revokeObjectURL;
    U.createObjectURL = function (o) {
      var u = oc.call(U, o);
      try { if (o && typeof o.size === 'number' && typeof o.slice === 'function' && typeof u === 'string') BLOBS[u] = o; } catch (e) {}
      return u;
    };
    U.revokeObjectURL = function (u) {
      var r = orv.call(U, u);
      if (BLOBS[u]) setTimeout(function () { delete BLOBS[u]; }, 60000);   // sites revoke right after a.click(); our read is async
      return r;
    };
    try { Object.defineProperty(U, '__vvBlobReg', { value: true }); } catch (e) { U.__vvBlobReg = true; }
  });
  function dataToBlob(h) {
    var c = h.indexOf(','); if (c < 0) throw new Error('bad data url');
    var head = h.slice(5, c), body = h.slice(c + 1), mt = head.split(';')[0] || 'text/plain';
    if (/;base64/i.test(head)) {
      var bin = atob(body.replace(/\s+/g, '')), n = bin.length, u8 = new Uint8Array(n);
      for (var i = 0; i < n; i++) u8[i] = bin.charCodeAt(i);
      return new Blob([u8], { type: mt });
    }
    return new Blob([decodeURIComponent(body)], { type: mt });
  }
  function imgByUrl(h) {
    var all = document.images;
    for (var i = 0; i < all.length; i++) if (all[i].src === h || all[i].currentSrc === h) return all[i];
    return null;
  }
  /* A picture already on screen can be re-encoded through a canvas (same-origin blob/data images do not taint it). */
  function imgToBlob(h, mime) {
    return new Promise(function (res, rej) {
      var im = imgByUrl(h);
      if (!im || !im.complete || !im.naturalWidth) { rej(new Error('no image')); return; }
      var cv = document.createElement('canvas'); cv.width = im.naturalWidth; cv.height = im.naturalHeight;
      cv.getContext('2d').drawImage(im, 0, 0);
      var t = /^image\/(png|jpeg|webp)$/.test(mime || '') ? mime : 'image/png';
      cv.toBlob(function (b) { b ? res(b) : rej(new Error('encode')); }, t, 0.95);
    });
  }
  function getBlob(h, mime) {
    if (h.indexOf('data:') === 0) return Promise.resolve().then(function () { return dataToBlob(h); });
    if (BLOBS[h]) return Promise.resolve(BLOBS[h]);
    return fetch(h).then(function (r) { return r.blob(); }).catch(function (e) { return imgToBlob(h, mime).catch(function () { throw e; }); });
  }
  function nameFor(h, name, b) {
    if (name) return name;
    var im = imgByUrl(h), alt = im && String(im.alt || '').trim();
    if (alt && /\.[a-z0-9]{2,5}$/i.test(alt) && alt.length < 120) return alt;
    var d = new Date(), p = function (x) { return (x < 10 ? '0' : '') + x; };
    return 'VVVion_' + d.getFullYear() + p(d.getMonth() + 1) + p(d.getDate()) + '_' + p(d.getHours()) + p(d.getMinutes()) + p(d.getSeconds());   // the app adds the extension from the type
  }
  var saving = {};
  window.__vvSaveBlob = function (href, name, mime, share) {
    var id = '', key = (share ? 's|' : 'd|') + href;
    if (saving[key] && Date.now() - saving[key] < 1500) return;   // the same click reached us twice (capture listener + patched click)
    saving[key] = Date.now();
    getBlob(href, mime).then(function (b) {
      id = share ? N.shareBegin(nameFor(href, name, b), mime || b.type || '', b.size) : N.dlBegin(nameFor(href, name, b), mime || b.type || '', b.size);
      if (!id) return;
      var p = Promise.resolve(), ok = true;
      for (var o = 0; o < b.size; o += CHUNK) (function (o) {
        p = p.then(function () { return ok ? readB64(b.slice(o, o + CHUNK)).then(function (s) { ok = N.dlChunk(id, s) !== false && ok; }) : 0; });
      })(o);
      return p.then(function () { if (ok) N.dlEnd(id); });
    }).catch(function () { safe(function () { N.dlFail(id || ''); }); })
      .then(function () { delete saving[key]; });
  };
  /** 3.0.8: VvvionApp.shareFile(blobOrUrl, name?) -> system share sheet with the file itself (photo to Telegram, PDF to mail...). Up to 50 MB. */
  App.shareFile = function (x, name) {
    try {
      if (x && typeof x === 'object' && typeof x.slice === 'function') { var u = URL.createObjectURL(x); window.__vvSaveBlob(u, name || '', x.type || '', true); setTimeout(function () { URL.revokeObjectURL(u); }, 5000); return true; }
      if (typeof x === 'string' && x) { window.__vvSaveBlob(blobLike(x) ? x : new URL(x, location.href).href, name || '', '', true); return true; }
    } catch (e) {}
    return false;
  };
  /** 3.0.8: VvvionApp.saveFile(blobOrUrl, name?) -> saves a Blob / blob: / data: / https URL natively (photos -> Галерея, rest -> Загрузки). */
  App.saveFile = function (x, name) {
    try {
      if (x && typeof x === 'object' && typeof x.slice === 'function') { var u = URL.createObjectURL(x); window.__vvSaveBlob(u, name || '', x.type || ''); setTimeout(function () { URL.revokeObjectURL(u); }, 5000); return true; }
      if (typeof x === 'string' && blobLike(x)) { window.__vvSaveBlob(x, name || '', ''); return true; }
      if (typeof x === 'string') return !!safe(function () { return N.saveUrl(new URL(x, location.href).href, name || ''); });
    } catch (e) {}
    return false;
  };
  function blobLike(h) { return typeof h === 'string' && (h.indexOf('blob:') === 0 || h.indexOf('data:') === 0); }
  function saveAnchor(a) { window.__vvSaveBlob(a.href, a.getAttribute('download') || '', a.type || ''); }
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest && e.target.closest('a[download]');
    if (a && blobLike(a.href)) { e.preventDefault(); e.stopPropagation(); saveAnchor(a); }
  }, true);
  safe(function () {
    var A = HTMLAnchorElement.prototype, oc = A.click, od = A.dispatchEvent;
    A.click = function () { if (this.hasAttribute('download') && blobLike(this.href)) { saveAnchor(this); return; } return oc.apply(this, arguments); };
    A.dispatchEvent = function (ev) {
      if (ev && ev.type === 'click' && this.hasAttribute('download') && blobLike(this.href)) { saveAnchor(this); return true; }
      return od.apply(this, arguments);
    };
  });

  /* ---------- media ---------- */
  var handlers = {};
  var ms = navigator.mediaSession;
  if (ms && typeof ms.setActionHandler === 'function' && !ms.__vvPatched) {
    var origSet = ms.setActionHandler;
    try {
      ms.setActionHandler = function (a, h) { handlers[a] = h; return origSet.call(ms, a, h); };
      ms.__vvPatched = true;
    } catch (e) {}
  }

  var active = null, lastSent = '', timer = 0, pauseTimer = 0, tick = 0;
  var cover = { key: '', data: '' };
  var last = { title: '', artist: '', album: '', coverSrc: '' };
  var IGNORE_ARTIST = { 'Неизвестный исполнитель': 1, 'Музыка': 1, 'Unknown artist': 1, 'Music': 1, 'Белгісіз орындаушы': 1 };

  function srcOf(el) { return (el && (el.currentSrc || el.src)) || ''; }
  function isMusic(el) {
    if (!el || el.tagName !== 'AUDIO') return false;
    // 3.0.7: site-side mark for voice messages, disk previews, TTS (see docs/WEB-3.0.7-RU.md)
    if (el.hasAttribute && (el.hasAttribute('data-vv-not-music') || (el.dataset && el.dataset.vvNotMusic))) return false;
    var s = srcOf(el);
    if (s.indexOf('data:') === 0) return false;       // Howler's "empty" placeholder between tracks
    if (s.indexOf('/sounds/') >= 0) return false;      // UI sounds (message/notice/fail)
    return true;
  }
  /* 3.0.0-beta3 diagnostics: goes to the app's debug log (Settings -> debug info). No query string, no cookies, no tokens. */
  function diag(el, what) {
    try {
      var u = el.currentSrc || el.src || '', p = '';
      try { var uu = new URL(u, location.href); p = uu.protocol + '//' + uu.host + uu.pathname.replace(/[0-9a-f]{8,}/gi, '#'); } catch (e) { p = String(u).slice(0, 12); }
      var er = el.error;
      console.error('[vv-audio] ' + what + ' | code=' + (er ? er.code : '-') + ' ready=' + el.readyState + ' net=' + el.networkState + ' t=' + (+el.currentTime || 0).toFixed(1) + ' src=' + p);
    } catch (e) {}
  }
  var EVENTS = ['play', 'playing', 'pause', 'ended', 'emptied', 'seeked', 'loadedmetadata', 'durationchange', 'ratechange', 'error'];
  function track(el) {
    if (!el || el.__vvT) return;
    el.__vvT = 1;
    EVENTS.forEach(function (ev) { el.addEventListener(ev, function (e) { onEv(el, e); }, true); });
    el.addEventListener('error', function () { diag(el, 'media error'); }, true);
    el.addEventListener('stalled', function () { if (!el.paused && el.readyState < 3) diag(el, 'stalled'); }, true);
  }
  var proto = window.HTMLMediaElement && HTMLMediaElement.prototype;
  if (proto && !proto.__vvPlayPatched) {
    var origPlay = proto.play;
    proto.play = function () {
      var el = this; safe(function () { track(el); });
      var r = origPlay.apply(this, arguments);
      safe(function () {
        if (r && typeof r.catch === 'function') r.catch(function (e) { diag(el, 'play() rejected: ' + (e && e.name) + ' ' + String(e && e.message || '').slice(0, 80)); });
        if (isMusic(el)) setTimeout(function () { if (!el.paused && el.currentTime < 0.2 && el.readyState < 3) diag(el, 'no progress 5s after play()'); }, 5000);
      });
      return r;
    };
    proto.__vvPlayPatched = true;
  }
  safe(function () { Array.prototype.forEach.call(document.querySelectorAll('audio'), track); });
  safe(function () { var pool = window.Howler && window.Howler._html5AudioPool; if (pool) pool.forEach(track); });

  function onEv(el, e) {
    if (!isMusic(el)) { if (el === active && (e.type === 'emptied' || e.type === 'pause' || e.type === 'ended')) schedule(false); return; }
    if (e.type === 'play' || e.type === 'playing') active = el;
    if (el !== active) return;
    var playing = !el.paused && !el.ended;
    if (e.type === 'seeked' || e.type === 'durationchange' || e.type === 'loadedmetadata') { if (playing) report(true); else schedule(false); return; }
    schedule(playing);
    if (playing) { setTimeout(function () { report(true); }, 700); setTimeout(function () { report(true); }, 2500); }
  }
  function schedule(playing) {
    if (playing) {                      // going/staying "playing": report right away
      clearTimeout(pauseTimer); pauseTimer = 0;
      report(false);
      if (!tick) tick = setInterval(function () { report(false); }, 4000);
    } else if (!pauseTimer) {           // "paused": wait a bit so a track change (ended -> next src) doesn't flicker
      pauseTimer = setTimeout(function () { pauseTimer = 0; report(false); if (!isPlaying()) { clearInterval(tick); tick = 0; } }, 700);
    }
  }
  function isPlaying() { return !!active && isMusic(active) && !active.paused && !active.ended; }

  /* ----- metadata: mediaSession (if the site sets it) > player DOM > fallback ----- */
  var L = { play: 'Слушать', pause: 'Пауза', next: 'Дальше', prev: 'Назад' };
  function q(sel, root) { return (root || document).querySelector(sel); }
  function playerRoot() {
    var b = q('button[aria-label="' + L.play + '"],button[aria-label="' + L.pause + '"]');
    if (!b) return null;
    var r = b.closest('[role="dialog"]') || b.closest('.fixed');
    if (!r) { r = b; for (var i = 0; i < 6 && r.parentElement; i++) { r = r.parentElement; if (q('button[aria-label="' + L.next + '"]', r)) break; } }
    return r;
  }
  function txt(el) { return el ? (el.textContent || '').replace(/\s+/g, ' ').trim() : ''; }
  function metaFromSession() {
    var m = safe(function () { return navigator.mediaSession && navigator.mediaSession.metadata; });
    if (!m || !m.title) return null;
    var art = '';
    var list = m.artwork || [];
    if (list.length) { var best = list[list.length - 1]; art = best && best.src || ''; }
    return { title: m.title, artist: m.artist || '', album: m.album || '', coverSrc: art };
  }
  function metaFromDom(root) {
    var o = { title: '', artist: '', album: '', coverSrc: '' }, im;
    if (root.getAttribute('role') === 'dialog') {
      var tp = q('p.text-3xl.font-serif', root);
      if (tp) { o.title = txt(tp); o.artist = txt(tp.nextElementSibling); }
      if (!o.title) o.title = root.getAttribute('aria-label') || '';
      im = q('img.player-cover', root) || q('img', root);
    } else {
      var tb = q('button.text-left', root);
      if (tb) { o.title = txt(tb); o.artist = txt(tb.nextElementSibling); }
      im = q('img', root);
    }
    if (IGNORE_ARTIST[o.artist]) o.artist = '';
    if (im) o.coverSrc = im.currentSrc || im.src || '';
    return o;
  }
  function currentMeta() {
    var m = metaFromSession(), has = !!m, root = null;
    if (!m) { root = playerRoot(); if (root) { m = metaFromDom(root); has = true; } }
    if (!m) m = { title: '', artist: '', album: '', coverSrc: '' };
    if (!m.title) m.title = last.title || fileName(srcOf(active)) || document.title || 'VVVion Space';
    if (m.title === last.title) {       // lyrics view hides artist/cover: keep what we knew about the same track
      if (!m.artist) m.artist = last.artist;
      if (!m.coverSrc) m.coverSrc = last.coverSrc;
    }
    last = { title: m.title, artist: m.artist, album: m.album || '', coverSrc: m.coverSrc };
    m.hasPlayer = has;
    return m;
  }
  function fileName(s) {
    try { var u = new URL(s, location.href); var n = u.searchParams.get('name') || u.pathname.split('/').pop() || ''; return decodeURIComponent(n).replace(/\.[^.]+$/, ''); } catch (e) { return ''; }
  }

  /* ----- cover -> small JPEG data URL ----- */
  function ensureCover(src) {
    if (src === cover.key) return;
    cover.key = src; cover.data = '';
    if (!src) return;
    var img = new Image();
    img.onload = function () {
      if (cover.key !== src) return;
      try {
        var c = document.createElement('canvas'), S = 320; c.width = S; c.height = S;
        var w = img.naturalWidth, h = img.naturalHeight, side = Math.min(w, h);
        if (!side) return;
        c.getContext('2d').drawImage(img, (w - side) / 2, (h - side) / 2, side, side, 0, 0, S, S);
        cover.data = c.toDataURL('image/jpeg', 0.82);
        lastSent = ''; report(true);
      } catch (e) { /* tainted canvas: no cover */ }
    };
    img.onerror = function () {};
    img.src = src;
  }

  function report(force) {
    var el = active, playing = isPlaying();
    if (!el && !force) return;
    var m = currentMeta();
    ensureCover(m.coverSrc);
    var dur = el && isFinite(el.duration) ? Math.round(el.duration * 1000) : 0;
    var pos = el && isFinite(el.currentTime) ? Math.round(el.currentTime * 1000) : 0;
    var o = {
      playing: playing, hasPlayer: !!m.hasPlayer || !!el, title: m.title, artist: m.artist, album: m.album,
      coverKey: m.coverSrc ? String(m.coverSrc).slice(0, 200) : '', duration: dur, position: pos,
      buffering: !!el && playing && el.readyState < 3
    };
    var sig = [o.playing, o.hasPlayer, o.title, o.artist, o.coverKey, cover.data ? 1 : 0, dur, o.buffering].join('|');
    if (!force && sig === lastSent) return;
    // position is extrapolated natively; we re-send only on state/metadata change and on seek
    lastSent = sig;
    o.cover = cover.data || '';
    safe(function () { N.mediaState(JSON.stringify(o)); });
  }

  /* ----- commands from the notification / lock screen ----- */
  function call(name, details) {
    var h = handlers[name]; if (typeof h !== 'function') return false;
    try { h(details || { action: name }); return true; } catch (e) { return false; }
  }
  function click(label) {
    var r = playerRoot(); var b = r && q('button[aria-label="' + label + '"]', r);
    if (b) { b.click(); return true; } return false;
  }
  window.__vvMedia = {
    cmd: function (a, arg) {
      var el = active;
      switch (a) {
        case 'play': if (!(call('play') || click(L.play)) && el) safe(function () { el.play(); }); break;
        case 'pause': if (!(call('pause') || click(L.pause)) && el) safe(function () { el.pause(); }); break;
        case 'next': call('nexttrack') || click(L.next); break;
        case 'prev': call('previoustrack') || click(L.prev); break;
        case 'seek': if (!call('seekto', { action: 'seekto', seekTime: (arg || 0) / 1000 }) && el) safe(function () { el.currentTime = (arg || 0) / 1000; }); break;
        case 'stop': if (!(call('stop')) && el) safe(function () { el.pause(); }); break;
      }
      setTimeout(function () { report(true); }, 350);
    },
    state: function () { return { playing: isPlaying(), meta: currentMeta() }; }
  };

  /* ---------- theme -> status / navigation bar colour (native follows meta[name=theme-color] and html.light) ---------- */
  var lastTheme = '', tpend = 0, headObs = 0;
  function readTheme() {
    var m = document.querySelector('meta[name="theme-color"]'), c = m && m.getAttribute('content'), light = H.classList.contains('light');
    if (/^#[0-9a-f]{6}$/i.test(c || '')) {
      var r = parseInt(c.substr(1, 2), 16), g = parseInt(c.substr(3, 2), 16), b = parseInt(c.substr(5, 2), 16);
      light = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255 > 0.6;
    } else c = light ? '#f4f2ee' : '#0c0c0e';
    return { c: c.toLowerCase(), l: light };
  }
  function pushTheme() {
    var t = readTheme(), k = t.c + (t.l ? 1 : 0);
    if (k === lastTheme) return; lastTheme = k;
    safe(function () { N.onTheme(t.c, t.l); });
  }
  function schedTheme() { if (tpend) return; tpend = setTimeout(function () { tpend = 0; pushTheme(); }, 60); }
  function attachTheme() {
    try {
      if (!headObs) { new MutationObserver(schedTheme).observe(H, { attributes: true, attributeFilter: ['class'] }); headObs = 1; }
      if (document.head && headObs === 1) { new MutationObserver(schedTheme).observe(document.head, { childList: true, subtree: true, attributes: true, attributeFilter: ['content'] }); headObs = 2; }
    } catch (e) {}
    schedTheme();
  }
  attachTheme();
  document.addEventListener('DOMContentLoaded', attachTheme);

  /* ---------- keyboard: called by native on every change (coalesced) ---------- */
  window.__vvKb = function (h, vis) {
    try {
      // The native host has already resized the WebView for IME; do not subtract its height twice.
      H.style.setProperty('--vv-kb', h + 'px'); H.style.setProperty('--kb', '0px');
      H.classList.toggle('vv-kb-open', !!vis);
      window.dispatchEvent(new CustomEvent('vvvion-app-keyboard', { detail: { height: h, visible: !!vis, open: !!vis } }));
    } catch (e) {}
  };

  /* ---------- native back: dispatcher + fallback for sub-screens the site does not put into history ----------
     Native calls window.__vvBackDispatch() on every system "Back" and treats `true` as "consumed".
     Order: (0) site declares ownership (window.__vvvionBackOwned = true) -> only the site handler;
            (1) a sheet/menu/dialog is open or the site has a nested history screen (history.state.vvNest) -> the site handler first, then Escape/close button;
            (2) Circle is open and shows an in-section "back" control (chevron-left + label, e.g. Сервисы -> Курсы) -> click it;
            (3) the site handler (closes Circle / other layers); (4) false -> native default (history / minimise).
     Never traps: one consumed press per distinct page state; if the state did not change within 400 ms native default runs. */
  var lastBack = { sig: '', t: 0 };
  function vis(e) {
    var r = e.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0 || r.bottom <= 0 || r.top >= innerHeight || r.right <= 0 || r.left >= innerWidth) return false;
    var s = getComputedStyle(e); return s.visibility !== 'hidden' && s.display !== 'none' && +s.opacity > 0.01;
  }
  function circlePanel() { return document.querySelector('aside[role="dialog"][aria-label="Круг"]') || document.querySelector('aside[role="dialog"]'); }
  function overlays() {
    var c = circlePanel(), out = [];
    document.querySelectorAll('[role="dialog"],[role="alertdialog"],[role="menu"],[role="listbox"],[aria-modal="true"]').forEach(function (e) {
      if (e === c || e.contains(c) || !vis(e)) return; out.push(e);
    });
    return out;
  }
  function sectionBack(c) {
    var best = null, bt = 1e9;
    c.querySelectorAll('button').forEach(function (b) {
      if (!vis(b)) return;
      var r = b.getBoundingClientRect(); if (r.top > 170) return;                       // header area only (carousel arrows live lower)
      var lab = (b.getAttribute('aria-label') || '').trim(), txt = (b.textContent || '').trim();
      if (!lab && !txt) return;                                                             // icon without a name: unknown meaning
      if (/предыд|след|prev|next|слайд|carousel/i.test(lab + ' ' + txt)) return;
      var sv = b.querySelector('svg'), cls = sv ? String(sv.getAttribute('class') || '') : '';
      if (!(/lucide-(chevron-left|arrow-left)(\s|$)/.test(cls) || /^назад$/i.test(lab || txt))) return;
      if (r.top < bt) { bt = r.top; best = b; }
    });
    return best;
  }
  function pageSig() {
    var st = history.state || {}, c = circlePanel(), s = location.pathname + location.search + '#' + (st.__TSR_index == null ? '' : st.__TSR_index) + '|' + (st.vvNest || '');
    if (c) s += '|' + [].map.call(c.querySelectorAll('h1,h2,h3'), function (h) { return vis(h) ? h.textContent.trim() : ''; }).join(',') + '|' + (sectionBack(c) ? 'B' : '');
    return s + '|' + overlays().length;
  }
  function closeOverlay(list) {
    var o = list[list.length - 1], done = false;
    try { (document.activeElement || document.body).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true })); } catch (e) {}
    if (!vis(o)) return true;
    [].some.call(o.querySelectorAll('button,[role="button"]'), function (b) {
      var t = ((b.getAttribute('aria-label') || '') + ' ' + (b.textContent || '')).trim();
      if (vis(b) && /^(закрыть|отмена|close|cancel|назад|готово)$/i.test(t.replace(/\s+/g, ' ').trim())) { b.click(); done = true; return true; }
    });
    return done || !vis(o);
  }
  /* Handles only what the site does not: returns true when it acted. */
  function backFallback() {
    var ov = overlays(); if (ov.length) return closeOverlay(ov);
    var c = circlePanel(); if (!c) return false;
    var b = sectionBack(c); if (!b) return false;
    b.click(); return true;
  }
  function siteBack() { var f = window.__vvvionHandleBack; return typeof f === 'function' ? safe(function () { return f() === true; }) === true : false; }
  window.__vvvionBackFallback = backFallback;
  window.__vvBackDispatch = function () {
    var st = history.state || {}, before = pageSig(), now = Date.now(), res = false;
    if (window.__vvvionBackOwned === true) return siteBack();
    if (before === lastBack.sig && now - lastBack.t < 450) { lastBack.sig = ''; return false; }   // we already tried in this state: let the default run
    var consumedByFallback = false;
    if (overlays().length || st.vvNest) {
      res = siteBack();
      if (!res) { res = safe(backFallback) === true; consumedByFallback = res; }
    } else {
      var c = circlePanel();
      if (c && sectionBack(c)) { res = safe(backFallback) === true; consumedByFallback = res; }
      else res = siteBack();
    }
    if (res && consumedByFallback) {
      lastBack = { sig: before, t: now };
      setTimeout(function () { if (pageSig() === before) safe(function () { N.backDefault(); }); else if (lastBack.sig === before) lastBack.sig = ''; }, 400);   // click had no effect: do not trap the user
    }
    return res;
  };

  /* ---------- native -> web events ---------- */
  window.__vvEmit = function (name, detail) {
    try { window.dispatchEvent(new CustomEvent(name, { detail: detail })); } catch (e) {}
  };
  /* 2.9.2: native onConfigurationChanged -> event + html classes vv-landscape / vv-portrait */
  window.__vvScreen = function (d) {
    safe(function () { H.classList.toggle('vv-landscape', !!d.landscape); H.classList.toggle('vv-portrait', !d.landscape); H.classList.toggle('vv-tablet', !!d.tablet); });
    window.__vvEmit('vvvion-app-screen', d);
  };
  setTimeout(function () {
    safe(function () { var d = JSON.parse(N.screen() || '{}'); H.classList.toggle('vv-landscape', !!d.landscape); H.classList.toggle('vv-portrait', !d.landscape); });
    window.__vvEmit('vvvion-app-ready', { version: VERSION });
    var t = App.getPushToken(); if (t) window.__vvEmit('vvvion-app-push-token', { token: t });
  }, 0);
  window.__vvInit = true;
  return true;
})
