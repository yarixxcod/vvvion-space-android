package space.vvvion.app;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DownloadIdsTest {
    @Test public void distinctIdsAcrossTransferTypesAndThreads() {
        Set<Integer> seen = ConcurrentHashMap.newKeySet();
        IntStream.range(0, 2_000).parallel().forEach(i -> {
            int id = DownloadIds.next();
            assertTrue(id >= DownloadIds.FIRST && id <= DownloadIds.LAST);
            seen.add(id);
        });
        assertEquals(2_000, seen.size());
    }
}
