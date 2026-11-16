package space.vvvion.app;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class AssetPrefetchTest {
    @Test public void acceptsOnlyValidHashedAssetPaths() {
        List<String> l = AssetPrefetch.parse("{\"version\":1,\"assets\":[\"/assets/index-EiExP_x9.css\",{\"path\":\"/assets/app-QQ7uEeCY.js\"},"
            + "\"/assets/index-EiExP_x9.css\",\"/api/me\",\"https://evil.example/assets/a-AAAAAAAA.js\",\"/assets/../x-AAAAAAAA.js\",\"/assets/plain.js\",\"/assets/a-AAAAAAAA.wasm\",123,null]}");
        assertEquals(2, l.size());
        assertEquals("/assets/index-EiExP_x9.css", l.get(0));
        assertEquals("/assets/app-QQ7uEeCY.js", l.get(1));
    }
    @Test public void garbageAndWrongVersionGiveNothing() {
        assertTrue(AssetPrefetch.parse("<html>").isEmpty());
        assertTrue(AssetPrefetch.parse("{\"version\":2,\"assets\":[\"/assets/a-AAAAAAAA.js\"]}").isEmpty());
        assertTrue(AssetPrefetch.parse("{\"version\":1}").isEmpty());
        assertTrue(AssetPrefetch.parse("").isEmpty());
    }
    @Test public void listIsCapped() {
        StringBuilder sb = new StringBuilder("{\"version\":1,\"assets\":[");
        for (int i = 0; i < 1000; i++) sb.append(i == 0 ? "" : ",").append("\"/assets/f").append(i).append("-AAAAAAAA.js\"");
        assertEquals(AssetPrefetch.MAX_FILES, AssetPrefetch.parse(sb.append("]}").toString()).size());
    }
}
