package space.vvvion.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * JS interface "VvvionNative" (wrapped on the page as window.VvvionApp by assets/app/vv-bridge.js).
 * Every call requires a per-navigation capability held only in the top-frame JS closure.
 * Cross-origin child frames see the Java object but cannot authorize a call.
 */
final class Bridge {
    private final MainActivity a;
    private String lastCoverKey = ""; private Bitmap lastCover;

    Bridge(MainActivity a) { this.a = a; }

    private boolean ok(String capability) { return MainActivity.trustedPage && a.bridgeCapability.accepts(capability); }

    @JavascriptInterface public void pullToRefresh(String capability, boolean on) { if (ok(capability) && a.ptr != null) a.ptr.setEnabled(on); }

    /** The bridge's back fallback consumed a press but nothing changed within 400 ms: run the app's default back. */
    @JavascriptInterface public void backDefault(String capability) { if (ok(capability)) a.backDefault(); }

    @JavascriptInterface public String perf(String capability) { return ok(capability) ? a.perfJson() : "{}"; }

    @JavascriptInterface public boolean pushAvailable(String capability) { return ok(capability) && PushStore.available(); }
    @JavascriptInterface public String pushToken(String capability) { return ok(capability) ? PushStore.token(a) : ""; }
    @JavascriptInterface public boolean notificationsEnabled(String capability) { return ok(capability) && AppNotifier.canNotify(a); }
    @JavascriptInterface public void requestNotificationPermission(String capability) { if (ok(capability)) a.ui.post(() -> a.askNotifications(true)); }

    @JavascriptInterface public void openNotificationSettings(String capability) {
        if (!ok(capability)) return;
        a.ui.post(() -> {
            try {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName());
                a.startActivity(i);
            } catch (Exception ignored) {}
        });
    }

    /** JSON: {id, channel, title, body, url, onlyWhenBackground (default true)} plus the optional 3.0.5 fields of {@link NotifySpec}: preview, chat, model, ts, icon, group, actions[{title,url}], kind. */
    @JavascriptInterface public boolean notify(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 20000) return false;
        try {
            NotifySpec spec = NotifySpec.fromJson(new JSONObject(json));
            // 4.5.0: a notice the page has made can be answered like the one from the server.
            if (("message".equals(spec.kind) || "ai_ready".equals(spec.kind)) && NotifyReply.allowed(spec.url)) spec.reply = true;
            return AppNotifier.show(a, spec);
        } catch (Exception e) { return false; }
    }

    @JavascriptInterface public void cancelNotification(String capability, String id) { if (ok(capability)) AppNotifier.cancel(a, id); }

    /** Reported by the injected script: {playing, hasPlayer, title, artist, album, coverKey, cover(dataURL), duration, position, buffering} */
    @JavascriptInterface public void mediaState(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 2_830_000) return;
        try {
            JSONObject o = new JSONObject(json);
            if (NativePlayer.active()) {
                // 3.0.7: a voice message, disk preview or TTS must not tear down the native queue.
                // Audio focus already ducks/pauses ExoPlayer and resumes when the other audio ends.
                if (o.optBoolean("playing")) Diag.count("mediaIgnored");
                return;
            }
            MediaPlaybackService.State s = new MediaPlaybackService.State();
            s.playing = o.optBoolean("playing"); s.hasPlayer = o.optBoolean("hasPlayer", true); s.buffering = o.optBoolean("buffering");
            s.title = AppNotifier.clip(o.optString("title", ""), 200); s.artist = AppNotifier.clip(o.optString("artist", ""), 200);
            s.album = AppNotifier.clip(o.optString("album", ""), 200);
            s.durationMs = Math.max(0, o.optLong("duration")); s.positionMs = Math.max(0, o.optLong("position"));
            String key = o.optString("coverKey", ""), data = o.optString("cover", "");
            if (!data.isEmpty() && (!key.equals(lastCoverKey) || lastCover == null)) {
                lastCover = decodeCover(data); lastCoverKey = key;
            } else if (key.isEmpty()) { lastCover = null; lastCoverKey = ""; }
            else if (!key.equals(lastCoverKey)) { lastCover = null; lastCoverKey = key; }
            s.cover = lastCover;
            MediaPlaybackService.sync(a, s);
            Widgets.player(a, s.hasPlayer && (s.playing || !s.title.isEmpty()), s.playing, s.title, s.artist, "web");
            if (s.playing) a.ui.post(a::onMusicStarted);
        } catch (Exception ignored) {}
    }

    /** type: light | medium | heavy | success | warning | error | selection | typing. Rate-limited, uses the system haptic setting. */
    @JavascriptInterface public void haptic(String capability, String type) {
        if (!ok(capability)) return;
        if ("typing".equals(type)) a.assistantTypingHaptic(capability); else a.haptic(type);
    }

    // ----- 2.9.0 -----
    /** Site theme: color '#rrggbb' (meta[name=theme-color]), light = dark system-bar icons. */
    @JavascriptInterface public void onTheme(String capability, String color, boolean light) { if (ok(capability)) a.ui.post(() -> a.setTheme(color, light)); }

    /** JSON {title?, text?, url?} -> system share sheet (text/plain). */
    @JavascriptInterface public boolean share(String capability, String json) {
        if (!ok(capability)) return false;
        try {
            final JSONObject o = new JSONObject(json);
            final String text = o.optString("text", ""), url = o.optString("url", ""), title = o.optString("title", "");
            if (text.isEmpty() && url.isEmpty()) return false;
            a.ui.post(() -> a.shareText(title, text, url));
            return true;
        } catch (Exception e) { return false; }
    }

    @JavascriptInterface public void copy(String capability, String text) { if (ok(capability) && text != null && text.length() <= 200000) a.ui.post(() -> a.copyText(text)); }

    /** Unread counter shown by the launcher through a silent notification (0 clears it). Returns false if notifications are not allowed. */
    @JavascriptInterface public boolean badge(String capability, int n) { return ok(capability) && AppNotifier.badge(a, n); }

    /** Last 50 console.error entries of the page: [{t, msg, src, line}] */
    @JavascriptInterface public String debugLog(String capability) { return ok(capability) ? MainActivity.consoleLogJson() : "[]"; }

    /** 3.0.3: opens the native «Настройки» sheet (notifications, update check, cache, diagnostics). The site can call it from its own settings page. */
    @JavascriptInterface public void openAppSettings(String capability) { if (ok(capability)) a.ui.post(() -> { if (a.nativeChats != null) a.nativeChats.settings(); }); }
    /** 3.0.3: manual update check (always answers with a dialog). */
    @JavascriptInterface public void checkForUpdates(String capability) { if (ok(capability)) a.ui.post(() -> { if (a.updater != null) a.updater.checkNow(); }); }
    /** 3.0.3: anonymous counters and memory figures (no URLs, tokens or messages) as JSON. */
    @JavascriptInterface public String diagnostics(String capability) { return ok(capability) ? Diag.json(a) : "{}"; }
    /** 3.0.3: the site tells the app that the user logged in or out: account widgets are refreshed / cleared at once. */
    @JavascriptInterface public void widgetSessionChanged(String capability) {
        if (!ok(capability)) return;
        Widgets.onSessionMaybeChanged(a);
        if (Widgets.hasSession()) { Widgets.refreshAccountNow(a); }
    }

    /** Coalesced event from the bundled main-frame script; route comes from the WebView, not its caller. */
    @JavascriptInterface public void shellChanged(String capability) {
        if (!ok(capability)) return;
        a.ui.post(() -> {
            if (ok(capability) && a.nativeShell != null) a.nativeShell.schedulePageObservation();
        });
    }

    /** What the page's own header and menu show (JSON); the app draws them. */
    @JavascriptInterface public void bars(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 4000) return;
        a.ui.post(() -> { if (ok(capability) && a.nativeChats != null) a.nativeChats.pageBars(json); });
    }

    @JavascriptInterface public String webViewVersion(String capability) { return ok(capability) ? a.wvVersion : ""; }

    /** 2.9.2: true on tablets (shorter display side >= 600 dp). The user agent carries the token "VvvionTablet" too. */
    @JavascriptInterface public boolean rail(String capability) { return ok(capability) && a.nativeChats != null && a.nativeChats.getRailOn(); }
    @JavascriptInterface public boolean isTablet(String capability) { return ok(capability) && a.isTablet(); }

    /** 2.9.2: {tablet, smallestWidthDp, widthDp, heightDp, landscape} */
    @JavascriptInterface public String screen(String capability) { return ok(capability) ? a.screenJson() : "{}"; }

    @JavascriptInterface public String keyboard(String capability) { return ok(capability) ? a.keyboardJson() : "{}"; }

    /** {version, versionCode, sdk, device, webView, webViewMajor, webViewPackage} */
    @JavascriptInterface public String info(String capability) {
        if (!ok(capability)) return "{}";
        try {
            int code = 0; String name = "";
            try { android.content.pm.PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0); name = pi.versionName; code = (int) (Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode); } catch (Exception ignored) {}
            return new JSONObject().put("version", name).put("versionCode", code).put("sdk", Build.VERSION.SDK_INT)
                .put("device", Build.MANUFACTURER + " " + Build.MODEL).put("webView", a.wvVersion).put("webViewMajor", a.wvMajor)
                .put("webViewPackage", a.wvPackage).put("tablet", a.isTablet()).toString();
        } catch (Exception e) { return "{}"; }
    }

    // ----- 3.0.0: native player (Media3) and external links -----
    /** JSON {url|src, title?, artist?, album?, artwork? (https URL or data: URL), id?, positionMs?, autoplay? (default true), repeat?, shuffle?}. false = cannot be played natively (blob:, data:, http:, bad JSON): use <audio>. */
    @JavascriptInterface public boolean plTrack(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 8_000_000) return false;
        try {
            JSONObject o = new JSONObject(json);
            androidx.media3.common.MediaItem it = NativePlayer.item(o, true);
            if (it == null) return false;
            startNative(java.util.Collections.singletonList(it), 0, o);
            return true;
        } catch (Throwable e) { return false; }
    }

    /** JSON {items:[{url,title,artist,album,artwork,id}], startIndex?, positionMs?, autoplay?, repeat?, shuffle?}. All items must be playable natively, otherwise false. Only the start item keeps a data: artwork. */
    @JavascriptInterface public boolean plQueue(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 8_000_000) return false;
        try {
            JSONObject o = new JSONObject(json);
            JSONArray arr = o.optJSONArray("items");
            if (arr == null || arr.length() == 0 || arr.length() > NativePlayer.MAX_ITEMS) return false;
            int start = Math.max(0, Math.min(o.optInt("startIndex", 0), arr.length() - 1));
            java.util.List<androidx.media3.common.MediaItem> items = new java.util.ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject io = arr.optJSONObject(i);
                androidx.media3.common.MediaItem it = io == null ? null : NativePlayer.item(io, i == start);
                if (it == null) return false;
                items.add(it);
            }
            startNative(items, start, o);
            return true;
        } catch (Throwable e) { return false; }
    }

    private void startNative(java.util.List<androidx.media3.common.MediaItem> items, int start, JSONObject o) {
        final long pos = Math.max(0, o.optLong("positionMs", 0));
        final boolean auto = o.optBoolean("autoplay", true);
        final String repeat = o.has("repeat") ? o.optString("repeat", "off") : null;
        final Boolean shuffle = o.has("shuffle") ? o.optBoolean("shuffle") : null;
        a.ui.post(() -> MediaPlaybackService.stop(a));          // the old WebView-audio service must not show a second notification
        NativePlayer.exec(a, c -> NativePlayer.playQueue(c, items, start, pos, auto, repeat, shuffle));
    }

    @JavascriptInterface public void plPlay(String capability) { if (ok(capability)) NativePlayer.exec(a, c -> { if (c.getPlaybackState() == androidx.media3.common.Player.STATE_ENDED) c.seekToDefaultPosition(0); if (c.getPlaybackState() == androidx.media3.common.Player.STATE_IDLE && c.getMediaItemCount() > 0) c.prepare(); c.play(); }); }
    @JavascriptInterface public void plPause(String capability) { if (ok(capability)) NativePlayer.exec(a, c -> c.pause()); }
    @JavascriptInterface public void plNext(String capability) { if (ok(capability)) NativePlayer.exec(a, c -> c.seekToNextMediaItem()); }
    @JavascriptInterface public void plPrev(String capability) { if (ok(capability)) NativePlayer.exec(a, c -> c.seekToPrevious()); }
    @JavascriptInterface public void plSeek(String capability, double ms) { if (ok(capability) && ms >= 0 && ms < 1e10) NativePlayer.exec(a, c -> c.seekTo((long) ms)); }
    @JavascriptInterface public void plStop(String capability) { if (ok(capability)) NativePlayer.stopIfAny(a); }
    @JavascriptInterface public void plRepeat(String capability, String mode) { if (ok(capability)) NativePlayer.exec(a, c -> c.setRepeatMode(NativePlayer.repeatOf(mode))); }
    @JavascriptInterface public void plShuffle(String capability, boolean on) { if (ok(capability)) NativePlayer.exec(a, c -> c.setShuffleModeEnabled(on)); }
    /** JSON {index? (default: current), title?, artist?, album?, artwork?}: late tags / cover for an item that is already queued (playback is not interrupted). */
    @JavascriptInterface public void plMeta(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 8_000_000 || !NativePlayer.active()) return;
        try { final JSONObject o = new JSONObject(json); final int idx = o.optInt("index", -1); NativePlayer.exec(a, c -> NativePlayer.updateMeta(c, idx, o)); } catch (Throwable ignored) {}
    }
    // ----- 4.0.6: queue edits, speed and sound of the native player -----
    /** JSON {items:[...], at}. Items as in plQueue; data: pictures are left out, they come later through plMeta. */
    @JavascriptInterface public void plInsert(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 2_000_000 || !NativePlayer.active()) return;
        try {
            JSONObject o = new JSONObject(json);
            JSONArray arr = o.optJSONArray("items");
            if (arr == null || arr.length() == 0 || arr.length() > NativePlayer.MAX_ITEMS) return;
            final java.util.List<androidx.media3.common.MediaItem> items = new java.util.ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject io = arr.optJSONObject(i);
                androidx.media3.common.MediaItem it = io == null ? null : NativePlayer.item(io, false);
                if (it != null) items.add(it);
            }
            final int at = o.optInt("at", Integer.MAX_VALUE);
            if (!items.isEmpty()) NativePlayer.exec(a, c -> NativePlayer.insert(c, items, at));
        } catch (Throwable ignored) {}
    }
    @JavascriptInterface public void plMove(String capability, int from, int to) { if (ok(capability) && NativePlayer.active()) NativePlayer.exec(a, c -> NativePlayer.move(c, from, to)); }
    @JavascriptInterface public void plRemove(String capability, int index) { if (ok(capability) && NativePlayer.active()) NativePlayer.exec(a, c -> NativePlayer.remove(c, index)); }
    @JavascriptInterface public void plJump(String capability, int index) { if (ok(capability) && NativePlayer.active()) NativePlayer.exec(a, c -> NativePlayer.jump(c, index)); }
    @JavascriptInterface public void plSpeed(String capability, double rate) {
        if (!ok(capability)) return;
        final float speed = PlayerSound.speed(rate);
        PlayerSound.saveSpeed(a, speed);
        if (NativePlayer.active()) NativePlayer.exec(a, c -> c.setPlaybackSpeed(speed));
    }
    /** JSON {preset, even}. */
    @JavascriptInterface public void plSound(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 500) return;
        try { PlayerSound.saveSound(a, new JSONObject(json)); } catch (Throwable e) { return; }
        a.ui.post(() -> { NativePlayerService s = NativePlayerService.inst; if (s != null) s.applySound(); });
    }
    // ----- 4.7.0: the app draws the player and the notices itself -----
    /** "full" opens the player of the app, "mini" folds it. */
    @JavascriptInterface public void plUi(String capability, String mode) { if (ok(capability)) a.ui.post(() -> { if (a.nativeChats != null) a.nativeChats.showPlayer("full".equals(mode)); }); }
    /** Minutes until the music stops; -1: after this track, 0: off. */
    @JavascriptInterface public void plSleep(String capability, double minutes) { if (ok(capability)) a.ui.post(() -> NativePlayerService.sleep((int) Math.max(-1, Math.min(600, minutes)))); }
    /** JSON {id, type, title, text?, action?, ms?, gone?}: a short notice of the page in the look of the app. */
    @JavascriptInterface public void toast(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 4000) return;
        a.ui.post(() -> Banners.INSTANCE.fromPage(json));
    }

    /** The person leaves the account: the music kept on the phone goes too. */
    @JavascriptInterface public void plForget(String capability) { if (ok(capability)) { NativePlayer.stopIfAny(a); PlayerCache.clear(a); } }

    /** 3.0.0-beta3: the page tells the weather widget which city to show (the user's first saved city). Same validation as the site's cleanCity(). */
    @JavascriptInterface public void setWidgetCity(String capability, String city) { if (ok(capability) && city != null && city.length() <= 200) Widgets.setCity(a, city); }

    /** 3.0.3: summary of the queue saved before the player was killed: {has, count, index, id, title, artist, positionMs, savedAt}. */
    @JavascriptInterface public String plSaved(String capability) { return ok(capability) ? PlayerStore.summary(PlayerStore.load(a)) : "{}"; }
    /** 3.0.3: loads the saved queue into the native player PAUSED at the saved position (never starts playback by itself). false = nothing saved. */
    @JavascriptInterface public boolean plRestore(String capability) {
        if (!ok(capability)) return false;
        final PlayerStore.Saved sv = PlayerStore.load(a);
        if (!sv.usable() || NativePlayer.active()) return false;
        final java.util.List<androidx.media3.common.MediaItem> items = NativePlayerService.items(sv);
        if (items.isEmpty()) return false;
        a.ui.post(() -> MediaPlaybackService.stop(a));
        NativePlayer.provisional(sv);   // 3.0.6: getState() is active immediately (the site checks it synchronously)
        NativePlayer.exec(a, c -> NativePlayer.playQueue(c, items, sv.index, sv.positionMs, false, sv.repeat, sv.shuffle));
        return true;
    }

    @JavascriptInterface public String plState(String capability) { return ok(capability) ? NativePlayer.stateJson() : "{}"; }

    /** http(s), tg:, mailto:, tel: only. Opens in another app / the browser (t.me and tg: prefer the Telegram app). Waits for the result (max 1.5 s). */
    @JavascriptInterface public boolean openExternal(String capability, String url) {
        if (!ok(capability) || url == null || url.length() > 4096) return false;
        final Uri u = Uri.parse(url.trim());
        String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.ROOT);
        if (!(sc.equals("https") || sc.equals("http") || sc.equals("tg") || sc.equals("mailto") || sc.equals("tel"))) return false;
        final java.util.concurrent.atomic.AtomicBoolean begun = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.FutureTask<Boolean> f = new java.util.concurrent.FutureTask<>(() -> { begun.set(true); return a.openExternal(u); });
        a.ui.post(f);
        try { return f.get(1500, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (java.util.concurrent.TimeoutException e) {
            // Already opening: the page must not open it a second time. Not begun: it never will.
            if (begun.get()) return true;
            f.cancel(false); return begun.get();
        } catch (Throwable e) { return false; }
    }

    /** 4.3.0: a document of the site in the viewer of the app. */
    @JavascriptInterface public boolean viewFile(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 9000) return false;
        try {
            JSONObject o = new JSONObject(json);
            final String url = o.optString("url"), name = o.optString("name");
            if (!NativeUrlPolicy.isTrusted(url) || !NativeChats.Companion.viewable(name)) return false;
            a.ui.post(() -> { if (a.nativeChats != null) a.nativeChats.look(url, name); });
            return true;
        } catch (org.json.JSONException e) { return false; }
    }

    /** 4.5.0: a call to the person of a private chat, on the screen of the app. */
    @JavascriptInterface public boolean startCall(String capability, String roomId, String video) {
        if (!ok(capability) || roomId == null || !roomId.matches("[A-Za-z0-9_-]{8,80}") || a.nativeChats == null) return false;
        a.ui.post(() -> { if (a.nativeChats != null) a.nativeChats.call(roomId, "1".equals(video)); });
        return true;
    }

    /** 4.4.0: a page of the disk with its styles, scripts and pictures: {name, entry, files: [{path, url}]}. */
    @JavascriptInterface public boolean viewSite(String capability, String json) {
        if (!ok(capability) || json == null || json.length() > 400_000) return false;
        try {
            JSONObject o = new JSONObject(json);
            org.json.JSONArray rows = o.getJSONArray("files");
            final java.util.List<kotlin.Pair<String, String>> files = new java.util.ArrayList<>();
            for (int i = 0; i < rows.length() && i < 400; i++) {
                String url = rows.getJSONObject(i).getString("url");
                if (!NativeUrlPolicy.isTrusted(url)) return false;
                files.add(new kotlin.Pair<>(rows.getJSONObject(i).getString("path"), url));
            }
            if (files.isEmpty()) return false;
            final String name = NativePlayer.clip(o.optString("name"), 160), entry = o.optString("entry");
            a.ui.post(() -> { if (a.nativeChats != null) a.nativeChats.lookSite(name, entry, files); });
            return true;
        } catch (org.json.JSONException e) { return false; }
    }

    // ----- 3.0.8 -----
    /** Saves an https file natively (cookies only for vvvion.space): photos to the gallery, the rest to Downloads. blob:/data: go through the page. */
    @JavascriptInterface public boolean saveUrl(String capability, String url, String name) {
        if (!ok(capability) || url == null || url.length() > 8192) return false;
        a.ui.post(() -> a.saveUrl(url, name));
        return true;
    }
    /** Calendar reminder that fires without FCM: JSON = notify() fields + at (ms). @return false on bad input. */
    @JavascriptInterface public boolean schedule(String capability, String json) { return ok(capability) && json != null && json.length() <= 20000 && Reminders.schedule(a, json); }
    @JavascriptInterface public void unschedule(String capability, String id) { if (ok(capability)) Reminders.cancel(a, id); }
    @JavascriptInterface public String scheduled(String capability) { return ok(capability) ? Reminders.list(a) : "[]"; }

    // ----- saving blob:/data: files (called by the injected script, in chunks) -----
    @JavascriptInterface public String dlBegin(String capability, String name, String mime, double size) { return ok(capability) ? a.downloads.begin(name, mime, (long) size) : ""; }
    /** 3.0.8: like dlBegin, but the file goes to the system share sheet (dlChunk/dlEnd as usual). */
    @JavascriptInterface public String shareBegin(String capability, String name, String mime, double size) { return ok(capability) ? a.downloads.begin(name, mime, (long) size, true) : ""; }
    @JavascriptInterface public boolean dlChunk(String capability, String id, String base64) { return ok(capability) && a.downloads.chunk(id, base64); }
    @JavascriptInterface public void dlEnd(String capability, String id) { if (ok(capability)) a.downloads.end(id); }
    @JavascriptInterface public void dlFail(String capability, String id) { if (ok(capability)) a.downloads.fail(id); }

    /** A small file can hold a huge picture: the notification and the lock screen need no more than this. */
    private static final int COVER_PX = 640;
    private static Bitmap decodeCover(String dataUrl) {
        try {
            int i = dataUrl.indexOf(',');
            byte[] b = Base64.decode(i >= 0 ? dataUrl.substring(i + 1) : dataUrl, Base64.DEFAULT);
            if (b.length > 2_000_000) return null;
            BitmapFactory.Options size = new BitmapFactory.Options(); size.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(b, 0, b.length, size);
            if (size.outWidth <= 0 || size.outHeight <= 0) return null;
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 1;
            while (Math.max(size.outWidth, size.outHeight) / (o.inSampleSize * 2) >= COVER_PX) o.inSampleSize *= 2;
            return BitmapFactory.decodeByteArray(b, 0, b.length, o);
        } catch (Exception e) { return null; }
    }
}
