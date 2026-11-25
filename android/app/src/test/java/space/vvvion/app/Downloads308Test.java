package space.vvvion.app;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

/** 3.0.8: the site's CSP (connect-src without blob:/data:) refuses fetch(blob:). The bridge must read blobs from its own registry first. */
public class Downloads308Test {
    private static String js() throws Exception { return new String(Files.readAllBytes(new File("src/main/assets/app/vv-bridge.js").toPath()), StandardCharsets.UTF_8); }

    @Test public void blobsComeFromTheRegistryAndDataUrlsAreDecodedLocally() throws Exception {
        String js = js();
        int i = js.indexOf("function getBlob");
        assertTrue(i > 0);
        String fn = js.substring(i, js.indexOf("function nameFor", i));
        assertTrue(fn.indexOf("dataToBlob") < fn.indexOf("fetch("));
        assertTrue(fn.indexOf("BLOBS[h]") < fn.indexOf("fetch("));
        assertTrue(js.contains("U.createObjectURL = function"));
        assertTrue(js.contains("U.revokeObjectURL = function"));
    }

    @Test public void newApiIsAdvertisedAndDefined() throws Exception {
        String js = js();
        String[][] pairs = {{"saveFile", "saveFile"}, {"shareFile", "shareFile"}, {"scheduleReminder", "reminders"}, {"cancelReminder", "reminders"}, {"scheduledReminders", "reminders"}};
        for (String[] p : pairs) {
            assertTrue("App." + p[0], js.contains("App." + p[0] + " = "));
            assertTrue("'" + p[1] + "'", js.contains("'" + p[1] + "'"));
        }
    }

    @Test public void picturesGoToTheGalleryOthersToDownloads() {
        assertEquals(android.os.Environment.DIRECTORY_PICTURES, FileSink.galleryDir("image/jpeg"));
        assertEquals(android.os.Environment.DIRECTORY_MOVIES, FileSink.galleryDir("video/mp4"));
        assertNull(FileSink.galleryDir("application/pdf"));
        assertNull(FileSink.galleryDir(null));
    }
}
