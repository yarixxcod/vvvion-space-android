package space.vvvion.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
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

    @Override public void onCreate() {
        super.onCreate();
        inst = this;
        AppNotifier.ensureChannels(this);
        String ua;
        try { ua = WebSettings.getDefaultUserAgent(this); } catch (Throwable t) { ua = "Mozilla/5.0 (Linux; Android) VVVionSpace"; }
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .followSslRedirects(false)
            .addNetworkInterceptor(chain -> {
                okhttp3.Request request = chain.request();
                if (!request.url().isHttps()) throw new java.io.IOException("HTTPS media required");
                okhttp3.Request.Builder clean = request.newBuilder().removeHeader("Cookie").removeHeader("Authorization");
                // This interceptor runs again for every redirect, so private cookies cannot escape to a CDN.
                if (NativeUrlPolicy.isTrusted(request.url().toString()) && request.url().encodedPath().startsWith("/api/")) {
                    String cookie = CookieManager.getInstance().getCookie(MainActivity.HOME);
                    if (cookie != null && !cookie.isEmpty()) clean.header("Cookie", cookie);
                }
                return chain.proceed(clean.build());
            }).build();
        DataSource.Factory df = new androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(client)
            .setUserAgent(ua + " vvvionApp/3.0.3");
        player = new ExoPlayer.Builder(this)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(this).setDataSourceFactory(df))
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build();
        player.addListener(new Player.Listener() {
            @Override public void onIsPlayingChanged(boolean playing) { rearm(); saveSoon(); if (playing) h.postDelayed(tick, SAVE_EVERY_MS); else h.removeCallbacks(tick); }
            @Override public void onPlayWhenReadyChanged(boolean pwr, int reason) { rearm(); saveSoon(); }
            @Override public void onMediaItemTransition(MediaItem item, int reason) { saveSoon(); }
            @Override public void onPlaybackStateChanged(int st) { saveSoon(); }
            @Override public void onRepeatModeChanged(int m) { saveSoon(); }
            @Override public void onShuffleModeEnabledChanged(boolean on) { saveSoon(); }
            @Override public void onTimelineChanged(androidx.media3.common.Timeline t, int reason) { saveSoon(); }
            @Override public void onPositionDiscontinuity(Player.PositionInfo o, Player.PositionInfo n, int reason) { if (reason == Player.DISCONTINUITY_REASON_SEEK) saveSoon(); }
        });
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
            s.positionMs = Math.max(0, p.getCurrentPosition());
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

    /** Swipe from recents: keep playing if music is playing, otherwise leave. */
    @Override public void onTaskRemoved(@Nullable Intent rootIntent) {
        saveNow();
        Player p = player;
        if (p == null || !p.getPlayWhenReady() || p.getMediaItemCount() == 0 || p.getPlaybackState() == Player.STATE_ENDED || p.getPlaybackState() == Player.STATE_IDLE) shutdown();
    }

    /** True when the page / user stopped playback on purpose: then nothing is kept to resume. */
    volatile boolean explicitStop = false;

    void shutdown() {
        h.removeCallbacks(idleStop);
        if (!explicitStop) saveNow();
        try { if (player != null) { player.stop(); player.clearMediaItems(); } } catch (Throwable ignored) {}
        try { pauseAllPlayersAndStopSelf(); } catch (Throwable t) { stopSelf(); }
    }

    @Override public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (!explicitStop) saveNow();
        inst = null;
        if (session != null) { session.release(); session = null; }
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
        NativePlayer.onServiceGone();
    }
}
