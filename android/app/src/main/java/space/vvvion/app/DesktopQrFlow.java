package space.vvvion.app;

/** In-memory state of a single user-initiated scanner activity. */
final class DesktopQrFlow {
    enum State { CAMERA, SCANNING, INSPECTING, CONFIRM, APPROVING, DONE }
    private State state = State.CAMERA;
    private String code;
    private String displayCode;

    boolean permissionResult(boolean granted) {
        if (state != State.CAMERA) return false;
        state = granted ? State.SCANNING : State.DONE;
        return granted;
    }

    boolean frame(String text) {
        if (state != State.SCANNING) return false;
        String parsed = DesktopQrProtocol.scan(text);
        if (parsed == null) return false;
        code = parsed;
        state = State.INSPECTING;
        return true;
    }

    boolean inspected(String display) {
        if (state != State.INSPECTING || !DesktopQrProtocol.validDisplayCode(display)) return false;
        displayCode = display;
        state = State.CONFIRM;
        return true;
    }

    boolean approve() {
        if (state != State.CONFIRM) return false;
        state = State.APPROVING;
        return true;
    }

    boolean inspectRetryAllowed() { return state == State.INSPECTING; }

    boolean retryApprove() {
        if (state != State.APPROVING) return false;
        state = State.CONFIRM;
        return true;
    }

    boolean isScanning() { return state == State.SCANNING; }
    boolean isApproving() { return state == State.APPROVING; }
    String code() { return code; }
    String displayCode() { return displayCode; }

    void resetScanner() {
        if (state == State.DONE) return;
        code = null;
        displayCode = null;
        state = State.SCANNING;
    }

    void cancel() {
        state = State.DONE;
        code = null;
        displayCode = null;
    }
}
