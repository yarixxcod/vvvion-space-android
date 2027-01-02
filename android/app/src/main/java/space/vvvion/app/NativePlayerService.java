package space.vvvion.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 3.0.0: native music player (Media3). ExoPlayer + MediaSession live in this foreground service (type mediaPlayback), so the music keeps
 * playing with the screen off and after the app is swiped away from recents. Media3 owns the notification, lock screen controls,
 * headset / Bluetooth buttons and audio focus. The page drives it through VvvionApp.playTrack() & co. (see Bridge / NativePlayer).
 * Audio requests to vvvion.space /api/* carry the WebView session cookie (read from CookieManager at request time, never stored).
 */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class NativePlayerService extends MediaSessionService {
    static final int NOTIF_ID = 1002;          // the legacy web-audio service keeps 1001
    static final long IDLE_STOP_MS = 10 * 60_000;

    static volatile NativePlayerService inst;

    private ExoPlayer player;
    private MediaSession session;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable idleStop = this::shutdown;
    private final PlayerSound sound = new PlayerSound();

    void applySound() { ExoPlayer p = player; if (p != null) sound.apply(this, p.getAudioSessionId()); }

    private static DataSource.Factory network;
    /** The same source without the storage of the phone. */
    static synchronized DataSource.Factory raw(android.content.Context context) { if (network == null) network = network(context.getApplicationContext()); return network; }
    /** Where music comes from: the site with the account of the person, kept on the phone. The reader of tags uses the same. */
    static synchronized DataSource.Factory sources(android.content.Context context) {
        final android.content.Context c = context.getApplicationContext();
        if (network == null) network = network(c);
        return PlayerCache.wrap(c, network);
    }
    private static DataSource.Factory network(android.content.Context c) {
        String ua;
        try { ua = WebSettings.getDefaultUserAgent(c); } catch (Throwable t) { ua = "Mozilla/5.0 (Linux; Android) VVVionSpace"; }
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
            .connectTimeout(PlayerRetryPolicy.CONNECT_TIMEOUT_SEC, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(PlayerRetryPolicy.READ_TIMEOUT_SEC, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)   // 3.0.7: HTTPS hops (slash, CDN) are followed; cookies still only on vvvion.space/api/*
            .addNetworkInterceptor(chain -> {
                okhttp3.Request request = chain.request();
                if (!request.url().isHttps()) throw new java.io.IOException("HTTPS media required");
                okhttp3.Request.Builder clean = request.newBuilder().removeHeader("Cookie").removeHeader("Authorization");
                // This interceptor runs again for every redirect, so private cookies cannot escape to a CDN.
                if (NativeUrlPolicy.isTrusted(request.url().toString()) && request.url().encodedPath().startsWith("/api/")) {
                    String cookie = CookieManager.getInstance().getCookie(MainActivity.HOME);
                    if (cookie != null && !cookie.isEmpty()) clean.header("Cookie", cookie);
                    if (PlayerCache.passing(request.url().encodedPath())) clean.header("X-VV-Stream", "1");
                }
                return chain.proceed(clean.build());
            }).build();
        return new androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(client)
            .setUserAgent(ua + " vvvionApp/3.0");
    }

    // ---------- 4.7.0: the sleep timer lives here, so that it works with the screen off ----------
    private static final Handler SLEEP = new Handler(Looper.getMainLooper());
    private static long sleepAt;
    /** 0: off, -1: after this track, otherwise the moment. */
    static long sleepAt() { return sleepAt; }
    static void sleep(int minutes) {
        SLEEP.removeCallbacksAndMessages(null);
        sleepAt = minutes == 0 ? 0 : minutes < 0 ? -1 : System.currentTimeMillis() + minutes * 60_000L;
        if (minutes > 0) SLEEP.postDelayed(NativePlayerService::fallAsleep, minutes * 60_000L);
        NativePlayerService s = inst;
        if (s == null || s.player == null) return;
        s.player.setVolume(1f);   // the music may have been fading out already
        s.player.setPauseAtEndOfMediaItems(minutes < 0);
    }
    /** Ten quiet seconds instead of a cut. */
    private static void fallAsleep() {
        sleepAt = 0;
        NativePlayerService s = inst;
        ExoPlayer p = s == null ? null : s.player;
        if (p == null || !p.isPlaying()) return;
        for (int step = 1; step <= 20; step++) {
            final float volume = 1f - step / 20f;
            SLEEP.postDelayed(() -> { NativePlayerService now = inst; if (now == null || now.player != p) return; p.setVolume(volume); if (volume <= 0f) { p.pause(); p.setVolume(1f); } }, step * 500L);
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        inst = this;
        Diag.init(this);
        AppNotifier.ensureChannels(this);
        Net.INSTANCE.start(this);
        Net.INSTANCE.hear(back);
        player = new ExoPlayer.Builder(this)
            // A song comes whole at once and then the next one: with the screen off Android slows the network down, and the music does not notice it.
            .setLoadControl(new androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(180_000, 900_000, 1_500, 3_000).setPrioritizeTimeOverSizeThresholds(true).build())
            .setMediaSourceFactory(new DefaultMediaSourceFactory(this)
                .setDataSourceFactory(sources(this))
                .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(5)))
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build();
        player.addListener(new Player.Listener() {
            @Override public void onIsPlayingChanged(boolean playing) {
                if (playing) { clearRetry("playing"); skipsThisCycle = 0; rememberPosition(); }
                rearm(); saveSoon(); updateLocks();
                if (playing) h.postDelayed(tick, SAVE_EVERY_MS); else h.removeCallbacks(tick);
            }
            @Override public void onPlayWhenReadyChanged(boolean pwr, int reason) { if (!pwr && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) sleep(0); rearm(); saveSoon(); updateLocks(); }
            @Override public void onMediaItemTransition(MediaItem item, int reason) { rememberPosition(); saveSoon(); }
            @Override public void onPlaybackStateChanged(int st) { if (st == Player.STATE_BUFFERING || st == Player.STATE_READY) rememberPosition(); saveSoon(); updateLocks(); }
            @Override public void onRepeatModeChanged(int m) { saveSoon(); }
            @Override public void onShuffleModeEnabledChanged(boolean on) { saveSoon(); }
            @Override public void onTimelineChanged(androidx.media3.common.Timeline t, int reason) { saveSoon(); }
            @Override public void onPositionDiscontinuity(Player.PositionInfo o, Player.PositionInfo n, int reason) { rememberPosition(); if (reason == Player.DISCONTINUITY_REASON_SEEK) saveSoon(); }
            @Override public void onPlayerError(PlaybackException e) { consumeError(e); }
            @Override public void onAudioSessionIdChanged(int id) { sound.apply(NativePlayerService.this, id); }
        });
        player.setPauseAtEndOfMediaItems(sleepAt < 0);
        player.setPlaybackSpeed(PlayerSound.savedSpeed(this));
        applySound();
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session = new MediaSession.Builder(this, player).setSessionActivity(pi).setId("vvvion-native").setCallback(new MediaSession.Callback() {
            /** Headset / Bluetooth / lock-screen "play" after the service was killed: the saved queue comes back at its saved position. This only answers an explicit media-button press. */
            @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onPlaybackResumption(MediaSession ms, MediaSession.ControllerInfo controller) {
                PlayerStore.Saved sv = PlayerStore.load(NativePlayerService.this);
                if (!sv.usable()) return Futures.immediateFailedFuture(new UnsupportedOperationException("nothing to resume"));
                return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(items(sv), sv.index, sv.positionMs));
            }
        }).build();
        DefaultMediaNotificationProvider np = new DefaultMediaNotificationProvider.Builder(this)
            .setNotificationIdProvider(s -> NOTIF_ID).setChannelId(AppNotifier.CH_PLAYER).setChannelName(R.string.ch_player).build();
        np.setSmallIcon(R.drawable.ic_stat_music);
        setMediaNotificationProvider(np);
    }

    // ---- queue + position persistence (restored paused, never autoplayed) ----
    static final long SAVE_EVERY_MS = 15_000, SAVE_DEBOUNCE_MS = 1500;
    private final Runnable saveR = this::saveNow;
    private final Runnable tick = new Runnable() { @Override public void run() { saveNow(); Player p = player; if (p != null && p.isPlaying()) h.postDelayed(this, SAVE_EVERY_MS); } };
    private void saveSoon() { h.removeCallbacks(saveR); h.postDelayed(saveR, SAVE_DEBOUNCE_MS); }

    /** Writes the current queue (https items only) and position. A finished queue or an empty player clears the store. */
    void saveNow() {
        Player p = player;
        if (p == null) return;
        try {
            int n = p.getMediaItemCount();
            if (n == 0 || p.getPlaybackState() == Player.STATE_ENDED) { PlayerStore.clear(this); return; }
            PlayerStore.Saved s = new PlayerStore.Saved();
            for (int i = 0; i < n && i < PlayerStore.MAX_ITEMS; i++) {
                MediaItem it = p.getMediaItemAt(i);
                if (it.localConfiguration == null) continue;
                MediaMetadata md = it.mediaMetadata;
                s.items.add(new PlayerStore.Entry(it.mediaId, String.valueOf(it.localConfiguration.uri), str(md.title), str(md.artist), str(md.albumTitle), md.artworkUri == null ? "" : md.artworkUri.toString()));
            }
            s.index = Math.max(0, Math.min(p.getCurrentMediaItemIndex(), Math.max(0, s.items.size() - 1)));
            s.positionMs = Math.max(0, p.getCurrentPosition()); s.lengthMs = p.getDuration() == C.TIME_UNSET ? 0 : Math.max(0, p.getDuration());
            s.repeat = NativePlayer.repeatName(p.getRepeatMode()); s.shuffle = p.getShuffleModeEnabled(); s.savedAt = System.currentTimeMillis();
            PlayerStore.save(this, s);
        } catch (Throwable ignored) {}
    }
    private static String str(CharSequence c) { return c == null ? "" : c.toString(); }

    static List<MediaItem> items(PlayerStore.Saved sv) {
        List<MediaItem> out = new ArrayList<>();
        for (PlayerStore.Entry e : sv.items) {
            MediaMetadata.Builder mb = new MediaMetadata.Builder().setTitle(e.title).setArtist(e.artist).setAlbumTitle(e.album);
            if (!e.art.isEmpty()) mb.setArtworkUri(Uri.parse(e.art));
            out.add(new MediaItem.Builder().setMediaId(e.id.isEmpty() ? e.url : e.id).setUri(e.url).setMediaMetadata(mb.build()).build());
        }
        return out;
    }

    /** Paused for a long time (or finished): give the notification and the service back. */
    private void rearm() {
        h.removeCallbacks(idleStop);
        Player p = player;
        if (p != null && (!p.getPlayWhenReady() || p.getPlaybackState() == Player.STATE_ENDED)) h.postDelayed(idleStop, IDLE_STOP_MS);
    }

    @Nullable @Override public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) { return session; }

    /** Swipe from recents: keep playing (or retrying / buffering) if music is in progress, otherwise leave. */
    @Override public void onTaskRemoved(@Nullable Intent rootIntent) {
        saveNow();
        if (!shouldKeepAlive()) shutdown();
    }

    /** True while we must stay in the foreground: playing, intending to play, buffering, or mid-retry. */
    boolean shouldKeepAlive() {
        if (retrying) return true;
        Player p = player;
        if (p == null || p.getMediaItemCount() == 0) return false;
        int st = p.getPlaybackState();
        if (st == Player.STATE_ENDED) return false;
        return p.getPlayWhenReady() || p.isPlaying() || st == Player.STATE_BUFFERING;
    }

    static boolean isRetrying() { NativePlayerService s = inst; return s != null && s.retrying; }

    /** True when the page / user stopped playback on purpose: then nothing is kept to resume. */
    volatile boolean explicitStop = false;

    void shutdown() {
        clearRetry("shutdown");
        h.removeCallbacks(idleStop);
        if (!explicitStop) saveNow();
        try { if (player != null) { player.stop(); player.clearMediaItems(); } } catch (Throwable ignored) {}
        releaseLocks();
        try { pauseAllPlayersAndStopSelf(); } catch (Throwable t) { stopSelf(); }
    }

    @Override public void onDestroy() {
        clearRetry("destroy");
        sound.release();
        Net.INSTANCE.forget(back);
        h.removeCallbacksAndMessages(null);
        if (!explicitStop) saveNow();
        inst = null;
        if (session != null) { session.release(); session = null; }
        if (player != null) { player.release(); player = null; }
        releaseLocks();
        super.onDestroy();
        NativePlayer.onServiceGone();
    }

    // ---------- 3.0.7: retry network / IO errors in-process, do not hand them to a paused WebView ----------
    private boolean retrying;
    private int retryAttempt, retryItemIndex = -1, skipsThisCycle;
    private long lastPositionMs;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private static boolean onSite(MediaItem item) { return item != null && item.localConfiguration != null && PlayerCache.keeps(item.localConfiguration.uri); }
    private final Runnable retryR = this::runRetry;

    /**
     * @return true when the service is handling the error (retry, skip, or a background give-up).
     *         The page-facing listener must not emit {@code event:error} in that case: the site would
     *         call nativeStop() and start Howler, which cannot play while the WebView is paused.
     */
    boolean consumeError(PlaybackException e) {
        Player p = player;
        if (p == null || e == null) return false;
        rememberPosition();
        int index = p.getCurrentMediaItemIndex();
        int http = httpStatus(e);
        if (index != retryItemIndex) { retryItemIndex = index; retryAttempt = 0; }
        boolean retryable = PlayerRetryPolicy.isRetryable(e.errorCode, http);
        boolean gone = PlayerRetryPolicy.networkGone(e.errorCode, http);
        if (gone && !Net.INSTANCE.getOn() && goOnFromPhone(index)) return true;
        if (retryable && retryAttempt < PlayerRetryPolicy.retries(gone)) {
            retryAttempt++;
            retrying = true;
            Diag.count("exoRetry");
            h.removeCallbacks(retryR);
            h.postDelayed(retryR, PlayerRetryPolicy.waitMs(retryAttempt, gone));
            rearm();
            updateLocks();
            return true;
        }
        retryAttempt = 0;
        boolean canSkip = PlayerRetryPolicy.shouldSkipToNext(p.getMediaItemCount(), index, p.getRepeatMode(), p.hasNextMediaItem());
        if (canSkip && skipsThisCycle < Math.max(1, p.getMediaItemCount())) {
            skipsThisCycle++;
            Diag.count("exoSkip");
            lastPositionMs = 0;
            retryItemIndex = -1;
            retrying = true;
            try {
                if (p.hasNextMediaItem()) p.seekToNextMediaItem();
                else if (p.getMediaItemCount() > 0) p.seekTo(0, 0);
                if (p.getPlaybackState() == Player.STATE_IDLE) p.prepare();
                p.setPlayWhenReady(true);
            } catch (Throwable t) {
                giveUp(e.errorCode, e.getErrorCodeName(), String.valueOf(t));
                return true;
            }
            rearm();
            updateLocks();
            return true;
        }
        giveUp(e.errorCode, e.getErrorCodeName(), e.getMessage());
        return true;
    }

    /** The network is back: the song that waited for it goes on at once. */
    private final kotlin.jvm.functions.Function0<kotlin.Unit> back = () -> { if (retrying) { h.removeCallbacks(retryR); h.postDelayed(retryR, 400); } return kotlin.Unit.INSTANCE; };
    /** Without a network the next song that lies on the phone plays. */
    private boolean goOnFromPhone(int index) {
        Player p = player;
        if (p == null || p.getRepeatMode() == Player.REPEAT_MODE_ONE) return false;
        int count = p.getMediaItemCount();
        for (int step = 1; step < count; step++) {
            int at = (index + step) % count;
            if (at < index && p.getRepeatMode() != Player.REPEAT_MODE_ALL) return false;
            MediaItem item = p.getMediaItemAt(at);
            if (item.localConfiguration == null || !PlayerCache.whole(this, String.valueOf(item.localConfiguration.uri))) continue;
            lastPositionMs = 0; retryAttempt = 0; retryItemIndex = -1;
            p.seekTo(at, 0); p.prepare(); p.setPlayWhenReady(true);
            rearm(); updateLocks();
            return true;
        }
        return false;
    }

    private void runRetry() {
        Player p = player;
        if (p == null) { retrying = false; updateLocks(); return; }
        try {
            if (p.getPlaybackState() == Player.STATE_IDLE) p.prepare();
            // A live station goes on from now: there is nothing to seek to in it.
            if (lastPositionMs > 0 && onSite(p.getCurrentMediaItem())) p.seekTo(lastPositionMs);
            p.setPlayWhenReady(true);
        } catch (Throwable t) {
            giveUp(-1, "retry", String.valueOf(t));
            return;
        }
        rearm();
        updateLocks();
    }

    /** Last item failed (or the whole queue did): stay paused, notify the site only if the app is in the foreground. */
    private void giveUp(int errorCode, String errorName, String message) {
        retrying = false;
        h.removeCallbacks(retryR);
        Player p = player;
        try { if (p != null) p.setPlayWhenReady(false); } catch (Throwable ignored) {}
        updateLocks();
        rearm();
        Diag.count("exoGiveUp");
        MainActivity a = MainActivity.inst;
        if (a != null && a.resumed) NativePlayer.reportError(errorCode, errorName, message);
        // In the background we keep the queue and the notification; the page could not play it either.
    }

    private void clearRetry(String reason) {
        retrying = false;
        h.removeCallbacks(retryR);
        if ("playing".equals(reason)) { retryAttempt = 0; retryItemIndex = -1; }
    }

    private void rememberPosition() {
        Player p = player;
        if (p == null) return;
        long pos = p.getCurrentPosition();
        if (pos > 0 && pos != androidx.media3.common.C.TIME_UNSET) lastPositionMs = pos;
    }

    /** Walk the cause chain for an HTTP status without logging the URL. */
    static int httpStatus(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof HttpDataSource.InvalidResponseCodeException)
                return ((HttpDataSource.InvalidResponseCodeException) t).responseCode;
        }
        return 0;
    }

    // Locks in addition to ExoPlayer's WAKE_MODE_NETWORK: that one is released in STATE_IDLE, which is exactly
    // the window of a retry backoff. Held only while playing, buffering, or retrying; WAKE_LOCK is already declared.
    @SuppressWarnings("deprecation")
    private void updateLocks() {
        Player p = player;
        boolean hold = retrying
            || (p != null && p.getMediaItemCount() > 0
                && (p.isPlaying() || p.getPlaybackState() == Player.STATE_BUFFERING
                    || (p.getPlayWhenReady() && p.getPlaybackState() != Player.STATE_ENDED && p.getPlaybackState() != Player.STATE_IDLE)));
        if (hold) acquireLocks(); else releaseLocks();
    }

    @SuppressWarnings("deprecation")
    private void acquireLocks() {
        try {
            if (wake == null) {
                PowerManager pm = getSystemService(PowerManager.class);
                if (pm != null) { wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vvvion:native"); wake.setReferenceCounted(false); }
            }
            if (wake != null && !wake.isHeld()) wake.acquire(6 * 60 * 60_000L);
            if (wifi == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) { wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "vvvion:native"); wifi.setReferenceCounted(false); }
            }
            if (wifi != null && !wifi.isHeld()) wifi.acquire();
        } catch (Exception ignored) {}
    }

    private void releaseLocks() {
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) {}
        try { if (wifi != null && wifi.isHeld()) wifi.release(); } catch (Exception ignored) {}
    }
}
