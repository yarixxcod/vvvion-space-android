package space.vvvion.shell.vpn;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Connection state machine shared by the service, the screen, the tile and the site bridge.
 * It has no Android dependencies so the transitions are covered by JVM tests.
 *
 * Every start receives a task number. stop() and fail() advance the generation, so a start
 * that is still running on the worker thread sees that it is stale and closes what it opened.
 */
public final class VpnSession {
    public enum State { OFF, STARTING, ON, RECONNECTING, ERROR }

    /** Why the last attempt ended in ERROR; shown to the user. */
    public enum Problem { NONE, PERMISSION, NO_PROFILE, EMPTY_PROFILE, NETWORK, ENGINE }

    public interface Listener { void onVpnState(State state); }

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile Executor main = Runnable::run;
    private State state = State.OFF;
    private Problem problem = Problem.NONE;
    private int generation;

    public static final VpnSession SHARED = new VpnSession();

    /** Listeners are always called through this executor; the app installs the main thread. */
    public void deliverOn(Executor executor) { main = executor; }

    public void addListener(Listener listener) { listeners.add(listener); }
    public void removeListener(Listener listener) { listeners.remove(listener); }

    public synchronized State state() { return state; }
    public synchronized Problem problem() { return problem; }
    public synchronized int generation() { return generation; }

    public static boolean active(State value) {
        return value == State.STARTING || value == State.ON || value == State.RECONNECTING;
    }

    /** Begins a connection. Returns the task number, or -1 when one is already active. */
    public int start() {
        int task;
        synchronized (this) {
            if (active(state)) return -1;
            task = ++generation;
            state = State.STARTING;
            problem = Problem.NONE;
        }
        notifyListeners(State.STARTING);
        return task;
    }

    public synchronized boolean current(int task) { return task == generation && active(state); }

    /** Moves a running task between STARTING, ON and RECONNECTING. Stale tasks are ignored. */
    public boolean publish(int task, State value) {
        if (!active(value)) throw new IllegalArgumentException("Use stop() or fail()");
        synchronized (this) {
            if (task != generation || !active(state) || state == value) return false;
            state = value;
        }
        notifyListeners(value);
        return true;
    }

    /**
     * Ends the current task immediately. Idempotent: returns true only if a task was active.
     * An ERROR state is cleared to OFF so the user sees the result of pressing Disconnect.
     */
    public boolean stop() {
        boolean wasActive;
        boolean changed;
        synchronized (this) {
            wasActive = active(state);
            changed = state != State.OFF;
            ++generation;
            state = State.OFF;
            if (wasActive) problem = Problem.NONE;
        }
        if (changed) notifyListeners(State.OFF);
        return wasActive;
    }

    /** Marks the task as failed. Returns false if it was already stopped or replaced. */
    public boolean fail(int task, Problem reason) {
        synchronized (this) {
            if (task != generation || !active(state)) return false;
            ++generation;
            state = State.ERROR;
            problem = reason;
        }
        notifyListeners(State.ERROR);
        return true;
    }

    private void notifyListeners(State value) {
        if (listeners.isEmpty()) return;
        main.execute(() -> {
            for (Listener listener : listeners) listener.onVpnState(value);
        });
    }
}
