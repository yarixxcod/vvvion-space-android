package space.vvvion.shell.vpn;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Call;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Keeps the saved server list current. One refresh at a time; results go to listeners on the
 * main thread. A failed refresh never removes the saved servers.
 */
public final class VpnSubscription {
    public enum Outcome { UPDATED, FAILED }
    /** Error codes stored in the profile as refreshError and shown by the screen. */
    static final String NETWORK = "network", REVOKED = "revoked", LIMIT = "limit", SERVER = "server", FORMAT = "format";

    public record Result(Outcome outcome, String error, VpnCache.Change change) {}
    public interface Listener { void onSubscription(Result result); }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "vpn-subscription");
        thread.setDaemon(true);
        return thread;
    });
    private static Handler main;
    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final Call[] active = new Call[1];
    private static volatile boolean running;

    private VpnSubscription() { }

    public static void addListener(Listener listener) { listeners.add(listener); }
    public static void removeListener(Listener listener) { listeners.remove(listener); }
    public static boolean running() { return running; }

    /** Starts a background refresh when forced or when the saved copy is older than 60 s. */
    public static void refresh(Context context, boolean force) {
        Context app = context.getApplicationContext();
        synchronized (VpnSubscription.class) {
            if (running) return;
            try {
                JSONObject saved = new VpnStore(app).read();
                if (!VpnProfile.validUrl(saved.optString("url"))) return;
                if (!force && !VpnCache.stale(saved, System.currentTimeMillis())) return;
            } catch (Exception unreadable) {
                return;
            }
            running = true;
        }
        notifyListeners(null);
        IO.execute(() -> {
            Result result;
            try {
                result = refreshNow(app, active);
            } finally {
                running = false;
            }
            notifyListeners(result);
        });
    }

    private static final Object LOCK = new Object();

    /** Blocking refresh; the service uses it when there is no saved server at all. */
    static Result refreshNow(Context context, Call[] holder) {
        synchronized (LOCK) {
            return fetchAndStore(context, holder);
        }
    }

    private static Result fetchAndStore(Context context, Call[] holder) {
        VpnStore store = new VpnStore(context);
        String url;
        try {
            url = store.read().optString("url");
        } catch (Exception unreadable) {
            return new Result(Outcome.FAILED, FORMAT, null);
        }
        if (!VpnProfile.validUrl(url)) return new Result(Outcome.FAILED, FORMAT, null);
        try {
            VpnProfile profile = VpnProfile.fetch(url, holder);
            VpnCache.Change[] change = new VpnCache.Change[1];
            store.edit(latest -> {
                if (url.equals(latest.optString("url"))) {
                    change[0] = VpnCache.apply(latest, url, profile, false, System.currentTimeMillis());
                }
            });
            return new Result(Outcome.UPDATED, null, change[0]);
        } catch (Exception failure) {
            String error = classify(failure);
            try {
                store.edit(latest -> {
                    if (url.equals(latest.optString("url"))) VpnCache.failed(latest, error, System.currentTimeMillis());
                });
            } catch (Exception ignored) { }
            return new Result(Outcome.FAILED, error, null);
        }
    }

    static String classify(Exception failure) {
        if (failure instanceof VpnProfile.HttpFailure http) {
            if (http.code == 403 || http.code == 404 || http.code == 410) return REVOKED;
            if (http.code == 429) return LIMIT;
            return SERVER;
        }
        if (failure instanceof JSONException) return FORMAT;
        return NETWORK;
    }

    private static synchronized Handler main() {
        if (main == null) main = new Handler(Looper.getMainLooper());
        return main;
    }

    private static void notifyListeners(Result result) {
        main().post(() -> {
            for (Listener listener : listeners) listener.onSubscription(result);
        });
    }
}
