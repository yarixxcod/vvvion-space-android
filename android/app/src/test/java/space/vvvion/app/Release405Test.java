package space.vvvion.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import okhttp3.Request;
import okio.Buffer;
import org.json.JSONObject;
import org.junit.Test;

public class Release405Test {
    private static final String H = "https://vvvion.space";

    @Test public void filesWithAVersionInTheNameAreKeptForever() {
        for (String p : new String[]{"/fonts/exo2-latin.36cd6f64d1.woff2", "/gifts/cat-v2-384.webp", "/games/snake-v2.webp", "/services/bench-v2.svg", "/personas/anna-v3.webp"})
            assertEquals(p, 1, AssetCache.classify(H + p));
        assertEquals(2, AssetCache.classify(H + "/personas/anna.svg"));
        assertEquals(2, AssetCache.classify(H + "/services/voice-studio.svg"));
        for (String p : new String[]{"/gifts/cat-v2.webp?u=1", "/gifts/../api/me-v2.webp", "/services/list", "/s/cat-v2.webp"})
            assertEquals(p, 0, AssetCache.classify(H + p));
    }

    @Test public void onlyARoomOrAChatTakesAnAnswer() {
        assertTrue(NotifyReply.allowed("/messages/0f8fad5b-d9cb"));
        assertTrue(NotifyReply.allowed("/?chat=0f8fad5b-d9cb"));
        for (String u : new String[]{null, "", "/c/shop", "/messages/x", "https://evil.test/messages/0f8fad5b-d9cb", "/?chat=0f8fad5b-d9cb&x=1"})
            assertFalse(String.valueOf(u), NotifyReply.allowed(u));
    }

    @Test public void answerGoesOnlyToTheSiteWithoutACookie() throws Exception {
        Request r = NotifyReply.request("token.sig", "/messages/0f8fad5b-d9cb", "Привет", "ru", "key-12345678");
        assertEquals(H + "/api/mobile/v1/reply", r.url().toString());
        assertEquals("Bearer token.sig", r.header("Authorization"));
        assertEquals(H, r.header("Origin"));
        assertNull(r.header("Cookie"));
        Buffer b = new Buffer();
        r.body().writeTo(b);
        JSONObject o = new JSONObject(b.readUtf8());
        assertEquals("Привет", o.getString("text"));
        assertEquals("/messages/0f8fad5b-d9cb", o.getString("url"));
    }

    @Test public void replyFlagComesFromTheServerAndSurvivesTheRedraw() throws Exception {
        NotifySpec old = NotifySpec.fromJson(new JSONObject().put("id", "msg:1").put("title", "Аня").put("url", "/messages/0f8fad5b-d9cb"));
        assertFalse(old.reply);
        java.util.Map<String, String> push = new java.util.HashMap<>();
        push.put("id", "msg:1"); push.put("channel", "messages"); push.put("url", "/messages/0f8fad5b-d9cb"); push.put("reply", "1"); push.put("preview", "Как дела?\nПриедешь?");
        NotifySpec s = NotifySpec.fromMap(push, "Аня", "Как дела?");
        assertTrue(s.reply);
        NotifySpec again = NotifySpec.fromJson(new JSONObject(s.toJson()));
        assertTrue(again.reply);
        assertEquals(s.title, again.title);
        assertEquals(s.preview, again.preview);
        assertEquals("message", again.kind);
    }

    @Test public void panelOpensForPicturesAndForAnyFile() {
        assertArrayEquals(new boolean[]{true, true, false}, Chooser.visual(new String[]{""}));
        assertArrayEquals(new boolean[]{true, false, true}, Chooser.visual(new String[]{"image/png,image/jpeg"}));
        assertArrayEquals(new boolean[]{true, true, false}, Chooser.visual(new String[]{"*/*"}));
        assertArrayEquals(new boolean[]{false, false, false}, Chooser.visual(new String[]{".zip,.json,.svg,image/svg+xml"}));
        assertArrayEquals(new boolean[]{false, false, false}, Chooser.visual(new String[]{"audio/*"}));
    }

    @Test public void anotherAppCannotNameOurOwnFiles() {
        String me = "space.vvvion.app";
        assertTrue(Incoming.foreign("content", "media", me));
        assertFalse(Incoming.foreign("file", "", me));
        assertFalse(Incoming.foreign("content", me + ".captures", me));
        assertFalse(Incoming.foreign("content", "0@" + me + ".captures", me));
        assertFalse(Incoming.foreign("content", null, me));
    }

    @Test public void firstPageNeverRepeatsCookiesOrConditions() {
        assertTrue(HtmlPrefetch.reusable("Accept"));
        assertTrue(HtmlPrefetch.reusable("sec-ch-ua-platform"));
        for (String n : new String[]{null, "Cookie", "Authorization", "If-None-Match", "Referer", "Range"}) assertFalse(HtmlPrefetch.reusable(n));
    }

    @Test public void scannerReadsTheNewComputerCode() throws Exception {
        for (int size : new int[]{272, 140}) {
            byte[] gray = new byte[size * size];
            try (java.io.DataInputStream in = new java.io.DataInputStream(getClass().getResourceAsStream("/desktop-qr-" + size + ".gray"))) { in.readFully(gray); }
            PlanarYUVLuminanceSource picture = new PlanarYUVLuminanceSource(gray, size, size, 0, 0, size, size, false);
            String text = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(picture))).getText();
            assertEquals("Qm7xK2_pTz9-LrW4vNcY8sHfJ1dGbE6uAo3iXq5ZkMw", DesktopQrProtocol.scan(text));
        }
    }

    @Test public void videoLengthIsReadable() {
        assertEquals("0:07", AttachSheet.time(7400));
        assertEquals("1:02:05", AttachSheet.time(3725_000));
    }
}
