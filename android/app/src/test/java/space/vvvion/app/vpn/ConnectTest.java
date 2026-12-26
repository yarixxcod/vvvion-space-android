package space.vvvion.app.vpn;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class ConnectTest {
    @Test public void sitesAreReadFromAnyText() {
        assertEquals(List.of("kaspi.kz", "2gis.kz"), VpnSites.read("https://www.kaspi.kz/shop?q=1, 2gis.kz kaspi.kz"));
        assertEquals(List.of("ru", "com"), VpnSites.read("ru .com"));
        assertEquals(List.of("com"), VpnSites.list(new org.json.JSONArray(List.of("com"))));
        assertTrue(VpnSites.read("не сайт, 10.0.0.1/8 http://").isEmpty());
    }
    @Test public void journalCountsBreaks() {
        long hour = 3_600_000L;
        List<VpnJournal.Event> events = List.of(
            new VpnJournal.Event(0, VpnJournal.Kind.ON, VpnJournal.Cause.USER, "A", "Wi-Fi", 0),
            new VpnJournal.Event(2 * hour, VpnJournal.Kind.LOST, VpnJournal.Cause.SERVER, "A", "Wi-Fi", 0),
            new VpnJournal.Event(3 * hour, VpnJournal.Kind.BACK, VpnJournal.Cause.SERVER, "A", "Wi-Fi", hour));
        VpnJournal.Summary summary = VpnJournal.summary(events, 0, 5 * hour, true);
        assertEquals(1, summary.drops());
        assertEquals(VpnJournal.Cause.SERVER, summary.mainCause());
        assertEquals(hour, summary.downMs());
        assertEquals(4 * hour, summary.upMs());
        assertEquals(events, VpnJournal.parse(VpnJournal.format(events)));
        assertTrue(VpnJournal.parse("мусор").isEmpty());
    }
}
