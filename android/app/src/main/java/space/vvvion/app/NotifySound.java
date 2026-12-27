package space.vvvion.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import androidx.annotation.RequiresApi;
import java.util.Arrays;

/**
 * Every kind of notification has its own melody and its own vibration. Android never lets an app change a channel it has made, so a new choice
 * makes the next version of the channel and carries over everything else the person had set.
 */
final class NotifySound {
    private NotifySound() {}

    /** Kinds the person can tune. The rest (player, downloads, news) stay quiet. */
    static final String[] KINDS = {AppNotifier.CH_MESSAGES, AppNotifier.CH_AI, AppNotifier.CH_CALENDAR, AppNotifier.CH_MONEY, AppNotifier.CH_SUBS, AppNotifier.CH_SECURITY};
    /** Names of files in res/raw; "phone" is the melody of the phone, "none" is silence. */
    static final String[] TONES = {"vv_message", "vv_ready", "vv_glass", "vv_wood", "vv_bell", "vv_coin", "vv_alert", "phone", "none"};
    static final String[] BUZZES = {"off", "short", "double", "triple", "long"};
    private static final String PREF = "notifySound";
    private static final int FIRST = 3;   // 4.0.6 used "messages_2" and "ai_2"

    static boolean tunable(String kind) { return Arrays.asList(KINDS).contains(kind); }

    static long[] pattern(String buzz) {
        switch (buzz) {
            case "short": return new long[] {0, 45};
            case "double": return new long[] {0, 45, 70, 45};
            case "triple": return new long[] {0, 40, 60, 40, 60, 40};
            case "long": return new long[] {0, 360};
            default: return new long[0];
        }
    }
    static String buzzOf(long[] pattern) {
        for (String buzz : BUZZES) if (!"off".equals(buzz) && Arrays.equals(pattern, pattern(buzz))) return buzz;
        return "short";
    }
    static String usualTone(String kind) {
        switch (kind) {
            case AppNotifier.CH_MESSAGES: return "vv_message";
            case AppNotifier.CH_AI: return "vv_ready";
            case AppNotifier.CH_CALENDAR: return "vv_bell";
            case AppNotifier.CH_MONEY: return "vv_coin";
            case AppNotifier.CH_SECURITY: return "vv_alert";
            default: return "vv_glass";
        }
    }
    static String usualBuzz(String kind) {
        switch (kind) {
            case AppNotifier.CH_MESSAGES: return "double";
            case AppNotifier.CH_CALENDAR: return "triple";
            case AppNotifier.CH_SECURITY: return "long";
            default: return "short";
        }
    }
    private static int importance(String kind) {
        return AppNotifier.CH_MESSAGES.equals(kind) || AppNotifier.CH_AI.equals(kind) || AppNotifier.CH_CALENDAR.equals(kind) || AppNotifier.CH_SECURITY.equals(kind) ? NotificationManager.IMPORTANCE_HIGH : NotificationManager.IMPORTANCE_DEFAULT;
    }

    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE); }
    static String channelId(String kind, int version) { return tunable(kind) ? kind + "_" + Math.max(FIRST, version) : kind; }
    /** The channel a notification goes to now. */
    static String wire(Context c, String kind) { return tunable(kind) ? channelId(kind, prefs(c).getInt(kind, FIRST)) : kind; }

    static Uri address(Context c, String tone) {
        if ("none".equals(tone)) return null;
        return "phone".equals(tone) ? Settings.System.DEFAULT_NOTIFICATION_URI : Uri.parse("android.resource://" + c.getPackageName() + "/raw/" + tone);
    }
    private static AudioAttributes attributes(String kind) {
        return new AudioAttributes.Builder().setUsage(AppNotifier.CH_MESSAGES.equals(kind) ? AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT : AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    }

    @RequiresApi(26)
    static void ensure(Context c, NotificationManager nm, String kind, int name, int about) {
        String id = wire(c, kind);
        NotificationChannel own = nm.getNotificationChannel(id);
        if (own != null) { raise(c, nm, kind, own); return; }
        // 4.0.6 and older versions: what the person had set for the kind stays.
        NotificationChannel old = nm.getNotificationChannel(NotifySpec.wire(kind));
        if (old == null) old = nm.getNotificationChannel(kind);
        NotificationChannel next = new NotificationChannel(id, c.getString(name), old == null ? importance(kind) : old.getImportance());
        Uri sound = old == null ? null : old.getSound();
        boolean theirs = old != null && (sound == null || !Settings.System.DEFAULT_NOTIFICATION_URI.equals(sound) && !String.valueOf(sound).contains("/raw/vv_"));
        if (theirs) next.setSound(sound, old.getAudioAttributes()); else next.setSound(address(c, usualTone(kind)), attributes(kind));
        buzz(next, AppNotifier.CH_MESSAGES.equals(kind) && old != null && !old.shouldVibrate() ? "off" : usualBuzz(kind));
        finish(c, nm, next, old, about);
    }
    /**
     * Channels made by older versions had the importance that shows no pop-up, and Android keeps it for ever. Once, such a channel gives place
     * to a new one that pops up; a level the person has set in the phone stays.
     */
    @RequiresApi(26)
    private static void raise(Context c, NotificationManager nm, String kind, NotificationChannel own) {
        String mark = "raised_" + kind;
        if (prefs(c).getBoolean(mark, false)) return;
        boolean theirs = Build.VERSION.SDK_INT >= 29 && own.hasUserSetImportance();
        if (importance(kind) == NotificationManager.IMPORTANCE_HIGH && own.getImportance() == NotificationManager.IMPORTANCE_DEFAULT && !theirs) {
            int version = prefs(c).getInt(kind, FIRST) + 1;
            NotificationChannel next = new NotificationChannel(channelId(kind, version), own.getName(), NotificationManager.IMPORTANCE_HIGH);
            next.setSound(own.getSound(), own.getAudioAttributes());
            if (own.shouldVibrate()) next.setVibrationPattern(own.getVibrationPattern() == null ? pattern("short") : own.getVibrationPattern()); else buzz(next, "off");
            next.setDescription(own.getDescription());
            prefs(c).edit().putInt(kind, version).putBoolean(mark, true).apply();
            finish(c, nm, next, own, 0);
        } else prefs(c).edit().putBoolean(mark, true).apply();
    }
    /** Whether notices of this kind may pop up over the screen now. */
    static boolean popsUp(Context c, String kind) {
        if (Build.VERSION.SDK_INT < 26) return true;
        AppNotifier.ensureChannels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel own = nm == null ? null : nm.getNotificationChannel(wire(c, kind));
        return own == null || own.getImportance() >= NotificationManager.IMPORTANCE_HIGH;
    }
    @RequiresApi(26)
    private static void buzz(NotificationChannel channel, String buzz) {
        if ("off".equals(buzz)) { channel.setVibrationPattern(null); channel.enableVibration(false); } else channel.setVibrationPattern(pattern(buzz));
    }
    @RequiresApi(26)
    private static void finish(Context c, NotificationManager nm, NotificationChannel next, NotificationChannel old, int about) {
        next.setLightColor(Color.parseColor("#c4b5e8"));
        if (about != 0) next.setDescription(c.getString(about));
        if (old != null) { next.setShowBadge(old.canShowBadge()); next.enableLights(old.shouldShowLights()); next.setLockscreenVisibility(old.getLockscreenVisibility()); }
        nm.createNotificationChannel(next);
        if (old != null) nm.deleteNotificationChannel(old.getId());
    }

    /** {tone, vibration} as they really are now, also when they were changed in the settings of the phone. "own" is a melody chosen there. */
    static String[] now(Context c, String kind) {
        if (Build.VERSION.SDK_INT < 26) return new String[] {"phone", "short"};
        AppNotifier.ensureChannels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = nm == null ? null : nm.getNotificationChannel(wire(c, kind));
        if (channel == null) return new String[] {usualTone(kind), usualBuzz(kind)};
        String sound = channel.getSound() == null ? "none" : channel.getSound().toString(), tone = "own";
        if (channel.getSound() == null || channel.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) tone = "none";
        else if (Settings.System.DEFAULT_NOTIFICATION_URI.equals(channel.getSound())) tone = "phone";
        else for (String item : TONES) if (sound.endsWith("/raw/" + item)) tone = item;
        return new String[] {tone, channel.shouldVibrate() ? buzzOf(channel.getVibrationPattern()) : "off"};
    }

    /** A choice of the person. An empty value keeps what was. */
    static void choose(Context c, String kind, String tone, String buzz) {
        if (Build.VERSION.SDK_INT < 26 || !tunable(kind)) return;
        AppNotifier.ensureChannels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel old = nm == null ? null : nm.getNotificationChannel(wire(c, kind));
        if (old == null) return;
        int version = prefs(c).getInt(kind, FIRST) + 1;
        int level = old.getImportance();
        if (!tone.isEmpty() && !"none".equals(tone) && level < NotificationManager.IMPORTANCE_DEFAULT) level = importance(kind);   // a quiet channel makes no sound at all
        NotificationChannel next = new NotificationChannel(channelId(kind, version), old.getName(), level);
        if (tone.isEmpty()) next.setSound(old.getSound(), old.getAudioAttributes()); else next.setSound(address(c, tone), "none".equals(tone) ? null : attributes(kind));
        if (buzz.isEmpty()) { if (old.shouldVibrate()) next.setVibrationPattern(old.getVibrationPattern() == null ? pattern("short") : old.getVibrationPattern()); else buzz(next, "off"); } else buzz(next, buzz);
        prefs(c).edit().putInt(kind, version).apply();
        next.setDescription(old.getDescription());
        finish(c, nm, next, old, 0);
    }

    private static MediaPlayer sample;
    /** Lets the person hear a melody before choosing it. */
    static void play(Context c, String tone) {
        if (sample != null) { try { sample.release(); } catch (RuntimeException ignored) {} sample = null; }
        Uri address = address(c, tone);
        if (address == null) return;
        try {
            MediaPlayer player = new MediaPlayer();
            sample = player;
            player.setAudioAttributes(attributes(AppNotifier.CH_AI));
            player.setDataSource(c, address);
            player.setOnCompletionListener(done -> { done.release(); if (sample == done) sample = null; });
            player.prepare();
            player.start();
        } catch (java.io.IOException | RuntimeException unavailable) { sample = null; }
    }
    static void shake(Context c, String buzz) {
        if ("off".equals(buzz)) return;
        Vibrator vibrator = c.getSystemService(Vibrator.class);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createWaveform(pattern(buzz), -1)); else vibrator.vibrate(pattern(buzz), -1);
        } catch (RuntimeException ignored) {}
    }
    static boolean silentPhone(Context c) {
        AudioManager audio = c.getSystemService(AudioManager.class);
        return audio != null && audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL;
    }
    /** A message came while the app is open: no banner over the chat, only a short touch, if the person wants vibration at all. */
    static void touch(Context c) {
        AudioManager audio = c.getSystemService(AudioManager.class);
        if (audio != null && audio.getRingerMode() == AudioManager.RINGER_MODE_SILENT) return;
        if (!"off".equals(now(c, AppNotifier.CH_MESSAGES)[1])) shake(c, "short");
    }
}
