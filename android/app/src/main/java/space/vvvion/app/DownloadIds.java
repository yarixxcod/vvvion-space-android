package space.vvvion.app;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/** One ID space for HTTP and blob downloads, independent of Activity lifetimes. */
final class DownloadIds {
    // Keep room for the offsets added by DownloadNotes, including PendingIntents.
    static final int FIRST = 10_000, LAST = 1_999_999_999;
    private static final AtomicInteger NEXT = new AtomicInteger(
        ThreadLocalRandom.current().nextInt(FIRST, LAST + 1));

    private DownloadIds() {}

    static int next() {
        return NEXT.getAndUpdate(id -> id == LAST ? FIRST : id + 1);
    }
}
