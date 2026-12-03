package space.vvvion.app;

import java.util.LinkedHashMap;
import java.util.Map;

final class ScreenRegistry {
    private final Map<String, NativeScreen> screens = new LinkedHashMap<>();
    void register(NativeScreen screen) {
        if (screen == null || screen.id() == null || screen.id().isEmpty() || screens.containsKey(screen.id())) {
            throw new IllegalArgumentException("Duplicate or missing native screen ID");
        }
        screens.put(screen.id(), screen);
    }

    NativeScreen resolve(String route, boolean enabled) {
        if (!enabled) return null;
        for (NativeScreen screen : screens.values()) {
            try { if (screen.canHandle(route)) return screen; }
            catch (RuntimeException ignored) { return null; } // website remains available
        }
        return null;
    }
}
