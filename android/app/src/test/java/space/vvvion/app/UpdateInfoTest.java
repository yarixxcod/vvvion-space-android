package space.vvvion.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class UpdateInfoTest {
    private static String json(String extra) { return "{\"versionCode\":20,\"versionName\":\"3.1.0\"" + extra + "}"; }

    @Test public void newerVersionIsAvailableOlderOrEqualIsCurrent() {
        assertEquals(UpdateInfo.Status.AVAILABLE, UpdateInfo.parse(json(""), 19).status);
        assertEquals(UpdateInfo.Status.CURRENT, UpdateInfo.parse(json(""), 20).status);
        assertEquals(UpdateInfo.Status.CURRENT, UpdateInfo.parse(json(""), 99).status);
    }
    @Test public void malformedFilesAreInvalid() {
        for (String b : new String[]{null, "", "not json", "[]", "{}", "{\"versionCode\":\"abc\"}", "{\"versionCode\":0}", "{\"versionCode\":-5}", "{\"versionCode\":999999999999}", "x".repeat(300_000)})
            assertEquals(String.valueOf(b == null ? null : b.substring(0, Math.min(20, b.length()))), UpdateInfo.Status.INVALID, UpdateInfo.parse(b, 1).status);
    }
    @Test public void downloadPageMustBeHttpsVvvionSpace() {
        assertEquals("https://vvvion.space/app/v3.html", UpdateInfo.parse(json(",\"pageUrl\":\"https://vvvion.space/app/v3.html\""), 1).page);
        assertEquals("https://vvvion.space/files/x.apk", UpdateInfo.parse(json(",\"apkUrl\":\"https://vvvion.space/files/x.apk\""), 1).page);
        for (String bad : new String[]{"http://vvvion.space/a.apk", "https://evil.test/a.apk", "https://vvvion.space.evil.test/a.apk", "https://cdn.vvvion.space/a.apk", "javascript:alert(1)", "file:///sdcard/a.apk", "https://user@vvvion.space/a.apk"}) {
            UpdateInfo u = UpdateInfo.parse(json(",\"pageUrl\":\"" + bad + "\""), 1);
            assertEquals(bad, UpdateInfo.DEFAULT_PAGE, u.page);
            assertTrue(bad, u.pageFallback);
        }
        // an untrusted pageUrl does not stop a trusted apkUrl
        assertEquals("https://vvvion.space/ok.apk", UpdateInfo.parse(json(",\"pageUrl\":\"https://evil.test/x\",\"apkUrl\":\"https://vvvion.space/ok.apk\""), 1).page);
    }
    @Test public void mandatoryByForceOrMinVersion() {
        assertFalse(UpdateInfo.parse(json(""), 10).mandatory);
        assertTrue(UpdateInfo.parse(json(",\"force\":true"), 10).mandatory);
        assertTrue(UpdateInfo.parse(json(",\"minVersionCode\":15"), 10).mandatory);
        assertFalse(UpdateInfo.parse(json(",\"minVersionCode\":15"), 15).mandatory);
    }
    @Test public void changelogIsCleanedAndLimited() {
        UpdateInfo u = UpdateInfo.parse(json(",\"changes\":[\"  первое \",\"\",\"второе\\u0007\"]"), 1);
        assertEquals(2, u.changes.size());
        assertEquals("первое", u.changes.get(0));
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 100; i++) many.append("- пункт ").append(i).append("\\n");
        assertEquals(UpdateInfo.MAX_ITEMS, UpdateInfo.parse(json(",\"changelog\":\"" + many + "\""), 1).changes.size());
        assertTrue(UpdateInfo.parse(json(",\"changes\":[\"" + "я".repeat(1000) + "\"]"), 1).changes.get(0).length() <= UpdateInfo.MAX_ITEM_LEN);
    }
}
