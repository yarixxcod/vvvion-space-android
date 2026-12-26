package space.vvvion.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.os.Build;
import org.json.JSONObject;

/** 4.0.6: speed, equaliser and even loudness of the native player. Same presets as the site (src/lib/player/eq.ts). Effects exist only while they are on. */
final class PlayerSound {
    static final float[] BANDS = {60, 230, 910, 3_600, 12_000};
    private static final String PREFS = "playerSound";

    private Equalizer eq;
    private DynamicsProcessing level;
    private int session;

    static float[] gains(String preset) {
        switch (preset == null ? "" : preset) {
            case "bass": return new float[]{6, 3, 0, 0, 1};
            case "vocal": return new float[]{-2, 0, 3, 3, 1};
            case "bright": return new float[]{0, -1, 0, 3, 5};
            case "warm": return new float[]{3, 2, 0, -1, -2};
            case "night": return new float[]{-4, 0, 2, 1, -2};
            default: return new float[]{0, 0, 0, 0, 0};
        }
    }

    static boolean flat(String preset) { for (float g : gains(preset)) if (g != 0) return false; return true; }

    /** Phones have their own set of bands: the gain between two of ours is taken on the logarithmic scale. */
    static float at(float[] gains, float hz) {
        if (hz <= BANDS[0]) return gains[0];
        for (int i = 1; i < BANDS.length; i++) if (hz <= BANDS[i]) {
            double part = Math.log(hz / BANDS[i - 1]) / Math.log(BANDS[i] / BANDS[i - 1]);
            return (float) (gains[i - 1] + (gains[i] - gains[i - 1]) * part);
        }
        return gains[gains.length - 1];
    }

    /** Lowered by the loudest boost, so that nothing clips. */
    static float headroom(float[] gains) { float top = 0; for (float g : gains) top = Math.max(top, g); return top; }

    static float speed(double value) { return Double.isNaN(value) ? 1f : (float) Math.max(0.5, Math.min(2, value)); }

    static void saveSpeed(Context c, float value) { prefs(c).edit().putFloat("speed", value).apply(); }
    static float savedSpeed(Context c) { return speed(prefs(c).getFloat("speed", 1f)); }
    static String savedPreset(Context c) { return prefs(c).getString("preset", "flat"); }
    static boolean savedEven(Context c) { return prefs(c).getBoolean("even", false); }
    static void saveSound(Context c, JSONObject o) { prefs(c).edit().putString("preset", NativePlayer.clip(o.optString("preset", "flat"), 20)).putBoolean("even", o.optBoolean("even", false)).apply(); }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    void apply(Context c, int audioSession) {
        if (audioSession <= 0) return;
        if (audioSession != session) { release(); session = audioSession; }
        String preset = prefs(c).getString("preset", "flat");
        boolean even = prefs(c).getBoolean("even", false);
        try {
            if (flat(preset)) { if (eq != null) { eq.release(); eq = null; } }
            else {
                if (eq == null) eq = new Equalizer(0, session);
                float[] gains = gains(preset);
                float down = headroom(gains);
                short[] range = eq.getBandLevelRange();
                for (short band = 0; band < eq.getNumberOfBands(); band++) {
                    float mb = (at(gains, eq.getCenterFreq(band) / 1000f) - down) * 100;
                    eq.setBandLevel(band, (short) Math.max(range[0], Math.min(range[1], mb)));
                }
                eq.setEnabled(true);
            }
        } catch (RuntimeException e) { Diag.count("eqFailed"); eq = null; }   // some phones have no equaliser: the music plays without it
        if (Build.VERSION.SDK_INT < 28) return;
        try {
            if (!even) { if (level != null) { level.release(); level = null; } }
            else if (level == null) {
                DynamicsProcessing.Config config = new DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, false, 0, true, 1, false, 0, true).build();
                DynamicsProcessing.MbcBand band = new DynamicsProcessing.MbcBand(true, 20_000f, 20f, 350f, 3.2f, -26f, 18f, -90f, 1f, 0f, 8f);
                config.setMbcBandAllChannelsTo(0, band);
                config.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 0, 1f, 120f, 20f, -1f, 0f));
                level = new DynamicsProcessing(0, session, config);
                level.setEnabled(true);
            }
        } catch (RuntimeException e) { Diag.count("levelFailed"); level = null; }
    }

    void release() {
        try { if (eq != null) eq.release(); } catch (RuntimeException ignored) {}
        try { if (level != null && Build.VERSION.SDK_INT >= 28) level.release(); } catch (RuntimeException ignored) {}
        eq = null; level = null; session = 0;
    }
}
