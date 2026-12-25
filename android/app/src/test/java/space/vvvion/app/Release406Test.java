package space.vvvion.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

public class Release406Test {
    @Test public void presetsFollowTheBandsOfAnyPhone() {
        for (String p : new String[]{"bass", "vocal", "bright", "warm", "night"}) {
            assertFalse(p, PlayerSound.flat(p));
            assertEquals(PlayerSound.BANDS.length, PlayerSound.gains(p).length);
        }
        assertTrue(PlayerSound.flat("flat")); assertTrue(PlayerSound.flat(null)); assertTrue(PlayerSound.flat("unknown"));
        float[] bass = PlayerSound.gains("bass");
        assertEquals(6, PlayerSound.at(bass, 20), .001);
        assertEquals(3, PlayerSound.at(bass, 230), .001);
        assertEquals(1, PlayerSound.at(bass, 18_000), .001);
        float between = PlayerSound.at(bass, 120);
        assertTrue(between > 3 && between < 6);
        assertEquals(6, PlayerSound.headroom(bass), .001);
        assertEquals(0, PlayerSound.headroom(PlayerSound.gains("flat")), .001);
    }

    @Test public void speedStaysInRange() {
        assertEquals(1.25f, PlayerSound.speed(1.25), 0);
        assertEquals(2f, PlayerSound.speed(40), 0);
        assertEquals(.5f, PlayerSound.speed(-1), 0);
        assertEquals(1f, PlayerSound.speed(Double.NaN), 0);
    }

    @Test public void aFileHasOneRecordAndNoTokenInIt() {
        assertEquals("/api/disk/abc", PlayerCache.key("/api/disk/abc", null));
        assertEquals("/api/disk/abc?r=17", PlayerCache.key("/api/disk/abc", "17"));
    }

    @Test public void onlyTheTwoChannelsWithOwnSoundsWereRenamed() {
        assertEquals("messages_2", NotifySpec.wire("messages"));
        assertEquals("ai_2", NotifySpec.wire("ai"));
        for (String ch : new String[]{"subs", "player", "money", "calendar", "security", "system", "badge", "downloads"}) assertEquals(ch, NotifySpec.wire(ch));
    }

    @Test public void everyTunableKindHasItsOwnChannelMelodyAndVibration() {
        assertEquals("messages_3", NotifySound.channelId("messages", 0));
        assertEquals("ai_7", NotifySound.channelId("ai", 7));
        assertEquals("downloads", NotifySound.channelId("downloads", 7));
        for (String kind : NotifySound.KINDS) assertTrue(kind, new File("src/main/res/raw/" + NotifySound.usualTone(kind) + ".ogg").isFile());
        for (String tone : NotifySound.TONES) assertTrue(tone, !tone.startsWith("vv_") || new File("src/main/res/raw/" + tone + ".ogg").isFile());
        for (String buzz : NotifySound.BUZZES) if (!"off".equals(buzz)) assertEquals(buzz, NotifySound.buzzOf(NotifySound.pattern(buzz)));
    }

    @Test public void playerToolsAreAdvertisedAndDefined() throws Exception {
        String js = new String(Files.readAllBytes(new File("src/main/assets/app/vv-bridge.js").toPath()), StandardCharsets.UTF_8);
        assertTrue(js.contains("'playerTools'"));
        for (String m : new String[]{"insertTracks", "moveTrack", "removeTrack", "jumpTo", "setSpeed", "setSound", "forgetMusic"}) assertTrue(m, js.contains("App." + m + " = "));
    }
}
