package space.vvvion.app;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** Checks the real bundle that is committed under src/main/assets/www (not a fixture): every file exists with the listed size and SHA-256. */
public class BundleManifestTest {
    private static final File WWW = new File("src/main/assets/www");

    private static String sha(byte[] b) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) sb.append(String.format("%02x", x));
        return sb.toString();
    }
    private static JSONObject manifest() throws Exception {
        File f = new File(WWW, "manifest.json");
        assertTrue("manifest missing: run tools/bundle_live.py", f.isFile());
        return new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    @Test public void everyListedFileExistsWithTheRecordedSizeAndHash() throws Exception {
        JSONObject m = manifest();
        int n = 0;
        for (String key : new String[]{"files", "external"}) {
            JSONArray a = m.getJSONArray(key);
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.getJSONObject(i);
                File f = new File(new File("src/main/assets"), e.getString("file"));
                assertTrue("missing " + f, f.isFile());
                byte[] b = Files.readAllBytes(f.toPath());
                assertEquals("size " + f, e.getLong("size"), b.length);
                assertEquals("sha256 " + f, e.getString("sha256"), sha(b));
                n++;
            }
        }
        assertTrue("bundle should be heavy: " + n, n > 100);
    }

    @Test public void noFileOutsideTheManifestAndNoServerOnlyFiles() throws Exception {
        JSONObject m = manifest();
        Set<String> listed = new HashSet<>();
        for (String key : new String[]{"files", "external"}) {
            JSONArray a = m.getJSONArray(key);
            for (int i = 0; i < a.length(); i++) listed.add(new File("src/main/assets", a.getJSONObject(i).getString("file")).getPath());
        }
        java.util.List<File> all = new java.util.ArrayList<>();
        walk(WWW, all);
        for (File f : all) {
            if (f.getName().equals("manifest.json")) continue;
            assertTrue("not in manifest: " + f, listed.contains(f.getPath()));
            String n = f.getName().toLowerCase();
            assertFalse("server-only or unused file bundled: " + n, n.startsWith("pglite") || n.startsWith("initdb") || n.endsWith(".wasm") || n.endsWith(".data") || n.endsWith(".ttf") || n.endsWith(".woff") || n.endsWith(".html"));
        }
    }

    @Test public void theBundleHasNoDanglingImportsOfItsOwnFiles() throws Exception {
        BundleIndex ix = BundleIndex.parse(new String(Files.readAllBytes(new File(WWW, "manifest.json").toPath()), StandardCharsets.UTF_8));
        assertEquals("every entry passes validation", 0, ix.rejected);
        Pattern cand = Pattern.compile("[\"'`(](?:\\./|/assets/|assets/)?([A-Za-z0-9_.\\-]+-[A-Za-z0-9_\\-]{6,12}\\.(?:js|css|woff2|svg|png|webp|jpg))");
        java.util.List<String> missing = new java.util.ArrayList<>();
        JSONArray a = manifest().getJSONArray("files");
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.getJSONObject(i);
            String u = e.getString("url");
            if (!(u.endsWith(".js") || u.endsWith(".css"))) continue;
            Matcher mt = cand.matcher(new String(Files.readAllBytes(new File("src/main/assets", e.getString("file")).toPath()), StandardCharsets.UTF_8));
            while (mt.find()) {
                String p = "/assets/" + mt.group(1);
                if (!ix.isBundledPath(p)) missing.add(u + " -> " + p);
            }
        }
        assertTrue("imports that are not in the bundle (they would be fetched from the network): " + missing, missing.isEmpty());
    }

    private static void walk(File d, java.util.List<File> out) {
        File[] l = d.listFiles();
        if (l == null) return;
        for (File f : l) { if (f.isDirectory()) walk(f, out); else out.add(f); }
    }
}
