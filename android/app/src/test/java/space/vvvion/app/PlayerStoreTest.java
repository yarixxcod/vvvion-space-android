package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlayerStoreTest {
    private static PlayerStore.Saved sample() {
        PlayerStore.Saved s = new PlayerStore.Saved();
        s.items.add(new PlayerStore.Entry("a", "https://vvvion.space/api/disk/1", "Один", "Артист", "Альбом", "https://vvvion.space/api/disk/9"));
        s.items.add(new PlayerStore.Entry("b", "https://vvvion.space/api/disk/2", "Два", "", "", ""));
        s.index = 1; s.positionMs = 61_500; s.repeat = "all"; s.shuffle = true; s.savedAt = 123;
        return s;
    }
    @Test public void roundTrip() {
        PlayerStore.Saved r = PlayerStore.parse(PlayerStore.toJson(sample()));
        assertTrue(r.usable());
        assertEquals(2, r.items.size());
        assertEquals("Один", r.items.get(0).title);
        assertEquals("https://vvvion.space/api/disk/9", r.items.get(0).art);
        assertEquals(1, r.index); assertEquals(61_500, r.positionMs); assertEquals("all", r.repeat); assertTrue(r.shuffle);
    }
    @Test public void onlyHttpsUrlsAreKeptAndNoDataArtwork() {
        PlayerStore.Saved s = sample();
        s.items.add(new PlayerStore.Entry("x", "http://vvvion.space/a.mp3", "t", "", "", ""));
        s.items.add(new PlayerStore.Entry("y", "blob:https://vvvion.space/123", "t", "", "", ""));
        s.items.add(new PlayerStore.Entry("z", "https://vvvion.space/z.mp3", "t", "", "", "data:image/png;base64,AAAA"));
        s.items.add(new PlayerStore.Entry("u", "https://user:pw@evil.test/a.mp3", "t", "", "", ""));
        String json = PlayerStore.toJson(s);
        assertFalse(json.contains("blob:")); assertFalse(json.contains("http://")); assertFalse(json.contains("data:image")); assertFalse(json.contains("pw@"));
        PlayerStore.Saved r = PlayerStore.parse(json);
        assertEquals(3, r.items.size());
        assertEquals("", r.items.get(2).art);
    }
    @Test public void corruptOrHostileStoresAreIgnored() {
        for (String j : new String[]{null, "", "nope", "{}", "{\"items\":[]}", "{\"items\":[{\"url\":\"javascript:alert(1)\"}]}", "[1,2]"}) assertFalse(String.valueOf(j), PlayerStore.parse(j).usable());
        PlayerStore.Saved r = PlayerStore.parse("{\"items\":[{\"url\":\"https://vvvion.space/a\"}],\"index\":99,\"pos\":-5,\"repeat\":\"weird\"}");
        assertTrue(r.usable()); assertEquals(0, r.index); assertEquals(0, r.positionMs); assertEquals("off", r.repeat);
    }
    @Test public void summaryForThePage() {
        assertTrue(PlayerStore.summary(sample()).contains("\"title\":\"Два\""));
        assertEquals("{\"has\":false}", PlayerStore.summary(new PlayerStore.Saved()));
    }
}
