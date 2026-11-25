package space.vvvion.app;

/** Pure checks for {@link Reminders} (unit-tested on the JVM). */
final class ReminderPolicy {
    private ReminderPolicy() {}
    static boolean validId(String id) { return id != null && !id.isEmpty() && id.length() <= 120 && id.matches("[A-Za-z0-9:_.\\-]+"); }
    /** Up to 6 h in the past is accepted (shown at once), up to maxAhead in the future. */
    static boolean validTime(long at, long now, long maxAhead) { return at > 0 && at >= now - 6 * 3600_000L && at <= now + maxAhead; }
}
