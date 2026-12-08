package space.vvvion.shell.vpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class VpnSessionTest {
    private final VpnSession session = new VpnSession();
    private final List<VpnSession.State> seen = new ArrayList<>();

    { session.addListener(seen::add); }

    @Test public void startingCanBeStopped() {
        int task = session.start();
        assertEquals(VpnSession.State.STARTING, session.state());
        assertTrue(session.stop());
        assertEquals(VpnSession.State.OFF, session.state());
        assertFalse(session.current(task));
        assertEquals(List.of(VpnSession.State.STARTING, VpnSession.State.OFF), seen);
    }

    @Test public void connectedCanBeStopped() {
        int task = session.start();
        assertTrue(session.publish(task, VpnSession.State.ON));
        assertTrue(session.stop());
        assertEquals(VpnSession.State.OFF, session.state());
        assertEquals(List.of(VpnSession.State.STARTING, VpnSession.State.ON, VpnSession.State.OFF), seen);
    }

    @Test public void reconnectingCanBeStopped() {
        int task = session.start();
        session.publish(task, VpnSession.State.ON);
        session.publish(task, VpnSession.State.RECONNECTING);
        assertTrue(session.stop());
        assertEquals(VpnSession.State.OFF, session.state());
    }

    @Test public void repeatedStopIsHarmless() {
        assertFalse("STOP without a running service", session.stop());
        session.start();
        assertTrue(session.stop());
        assertFalse(session.stop());
        assertFalse(session.stop());
        assertEquals(VpnSession.State.OFF, session.state());
        assertEquals(List.of(VpnSession.State.STARTING, VpnSession.State.OFF), seen);
    }

    @Test public void stopDuringStartingMakesTheStartStale() {
        int task = session.start();
        session.stop();
        // The worker thread finishes the engine start later and must not resurrect the state.
        assertFalse(session.publish(task, VpnSession.State.ON));
        assertFalse(session.fail(task, VpnSession.Problem.ENGINE));
        assertFalse(session.current(task));
        assertEquals(VpnSession.State.OFF, session.state());
        assertEquals(VpnSession.Problem.NONE, session.problem());
    }

    @Test public void staleTaskCannotTouchANewConnection() {
        int first = session.start();
        session.stop();
        int second = session.start();
        assertTrue(second > first);
        assertFalse(session.publish(first, VpnSession.State.ON));
        assertTrue(session.current(second));
        assertTrue(session.publish(second, VpnSession.State.ON));
        assertEquals(VpnSession.State.ON, session.state());
    }

    @Test public void secondStartWhileActiveIsIgnored() {
        session.start();
        assertEquals(-1, session.start());
    }

    @Test public void failureKeepsReasonUntilNextAttemptOrStop() {
        int task = session.start();
        assertTrue(session.fail(task, VpnSession.Problem.PERMISSION));
        assertEquals(VpnSession.State.ERROR, session.state());
        assertEquals(VpnSession.Problem.PERMISSION, session.problem());
        assertFalse(session.current(task));
        int retry = session.start();
        assertTrue(retry > 0);
        assertEquals(VpnSession.Problem.NONE, session.problem());
    }

    @Test public void stopClearsErrorToOff() {
        int task = session.start();
        session.fail(task, VpnSession.Problem.NETWORK);
        assertFalse(session.stop());
        assertEquals(VpnSession.State.OFF, session.state());
    }

    @Test public void listenersRunOnTheProvidedExecutor() {
        List<Runnable> queue = new ArrayList<>();
        session.deliverOn(queue::add);
        session.start();
        assertTrue(seen.isEmpty());
        queue.forEach(Runnable::run);
        assertEquals(List.of(VpnSession.State.STARTING), seen);
    }

    @Test(expected = IllegalArgumentException.class)
    public void publishCannotEndATask() {
        session.publish(session.start(), VpnSession.State.OFF);
    }
}
