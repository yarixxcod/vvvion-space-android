package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class BundleIndexTest {
    private static final String SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static String file(String url, String mime, String kind) {
        return "{\"url\":\"" + url + "\",\"file\":\"www" + (kind.equals("static") ? "/static" : "") + url + "\",\"size\":10,\"sha256\":\"" + SHA + "\",\"mime\":\"" + mime + "\",\"kind\":\"" + kind + "\"}";
    }
    private static String ext(String url, String mime) {
        return "{\"url\":\"" + url + "\",\"file\":\"www/ext/a.bin\",\"size\":10,\"sha256\":\"" + SHA + "\",\"mime\":\"" + mime + "\",\"kind\":\"ext\"}";
    }
    private static BundleIndex sample() {
        return BundleIndex.parse("{\"schema\":1,\"origin\":\"https://vvvion.space\",\"files\":["
            + file("/assets/index-EiExP_x9.css", "text/css", "hashed") + ","
            + file("/assets/index-CyJp18X4.js", "text/javascript", "hashed") + ","
            + file("/sounds/message.mp3", "audio/mpeg", "static") + ","
            + file("/personas/chef.svg", "image/svg+xml", "static") + "],\"external\":["
            + ext("https://fonts.gstatic.com/s/outfit/v15/a.woff2", "font/woff2") + ","
            + ext("https://fonts.googleapis.com/css2?family=Outfit:wght@400&display=swap", "text/css") + "]}");
    }

    @Test public void exactUrlOnTheCanonicalOriginIsFound() {
        BundleIndex ix = sample();
        assertEquals(6, ix.size());
        assertEquals("www/assets/index-CyJp18X4.js", ix.lookup("https://vvvion.space/assets/index-CyJp18X4.js").file);
        assertEquals("audio/mpeg", ix.lookup("https://vvvion.space/sounds/message.mp3").mime);
        assertNotNull(ix.lookup("https://vvvion.space:443/assets/index-EiExP_x9.css"));
    }
    @Test public void nothingElseOnTheCanonicalOriginMatches() {
        BundleIndex ix = sample();
        assertNull("subdomain", ix.lookup("https://cdn.vvvion.space/assets/index-CyJp18X4.js"));
        assertNull("lookalike host", ix.lookup("https://vvvion.space.evil.example/assets/index-CyJp18X4.js"));
        assertNull("user info", ix.lookup("https://vvvion.space@evil.example/assets/index-CyJp18X4.js"));
        assertNull("http", ix.lookup("http://vvvion.space/assets/index-CyJp18X4.js"));
        assertNull("foreign port", ix.lookup("https://vvvion.space:8443/assets/index-CyJp18X4.js"));
        assertNull("query", ix.lookup("https://vvvion.space/assets/index-CyJp18X4.js?v=1"));
        assertNull("other hash = redeployed site", ix.lookup("https://vvvion.space/assets/index-NEWHASH1.js"));
        assertNull("html", ix.lookup("https://vvvion.space/"));
        assertNull("api", ix.lookup("https://vvvion.space/api/disk/1"));
        assertNull("case", ix.lookup("https://vvvion.space/assets/INDEX-CyJp18X4.js"));
        assertNull("traversal", ix.lookup("https://vvvion.space/assets/../assets/index-CyJp18X4.js"));
        assertNull(ix.lookup(null));
        assertNull(ix.lookup("not a url"));
    }
    @Test public void googleFontsAreAnExactUrlAllowList() {
        BundleIndex ix = sample();
        BundleIndex.Entry f = ix.lookup("https://fonts.gstatic.com/s/outfit/v15/a.woff2");
        assertNotNull(f);
        assertEquals("https://vvvion.space", BundleIndex.corsFor(f));
        assertNull("same host, other file", ix.lookup("https://fonts.gstatic.com/s/outfit/v15/b.woff2"));
        assertNull("other scheme", ix.lookup("http://fonts.gstatic.com/s/outfit/v15/a.woff2"));
        assertNotNull(ix.lookup("https://fonts.googleapis.com/css2?family=Outfit:wght@400&display=swap"));
        assertNull("other query", ix.lookup("https://fonts.googleapis.com/css2?family=Outfit:wght@900&display=swap"));
        assertNull("site files get no CORS header", BundleIndex.corsFor(ix.lookup("https://vvvion.space/assets/index-CyJp18X4.js")));
    }
    @Test public void malformedOrDangerousEntriesAreDropped() {
        String json = "{\"schema\":1,\"origin\":\"https://vvvion.space\",\"files\":["
            + file("/assets/../x-AAAAAAAA.js", "text/javascript", "hashed") + ","
            + file("/api/me", "text/javascript", "hashed") + ","
            + file("/assets/a-BBBBBBBB.js", "text/html", "hashed") + ","
            + file("/index.html", "text/css", "static") + ","
            + "{\"url\":\"/assets/c-CCCCCCCC.js\",\"file\":\"../../etc/passwd\",\"size\":1,\"sha256\":\"" + SHA + "\",\"mime\":\"text/javascript\",\"kind\":\"hashed\"},"
            + file("/assets/ok-DDDDDDDD.js", "text/javascript", "hashed") + "],\"external\":["
            + ext("https://evil.example/s/a.woff2", "font/woff2") + "]}";
        BundleIndex ix = BundleIndex.parse(json);
        assertEquals(1, ix.size());
        assertEquals(6, ix.rejected);
        assertNotNull(ix.lookup("https://vvvion.space/assets/ok-DDDDDDDD.js"));
        assertNull(ix.lookup("https://evil.example/s/a.woff2"));
    }
    @Test public void brokenManifestMeansNothingBundled() {
        assertEquals(0, BundleIndex.parse("not json").size());
        assertEquals(0, BundleIndex.parse("{\"schema\":2}").size());
        assertEquals(0, BundleIndex.parse("{\"schema\":1,\"origin\":\"https://evil.example\",\"files\":[" + file("/assets/a-AAAAAAAA.js", "text/javascript", "hashed") + "]}").size());
    }
    @Test public void cacheControlByKind() {
        BundleIndex ix = sample();
        assertTrue(BundleIndex.cacheControl(ix.lookup("https://vvvion.space/assets/index-CyJp18X4.js")).contains("immutable"));
        assertTrue(BundleIndex.cacheControl(ix.lookup("https://vvvion.space/personas/chef.svg")).contains("must-revalidate"));
    }
}
