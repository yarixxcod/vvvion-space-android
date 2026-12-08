package space.vvvion.shell.vpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** Point 3: servers stay current, unsupported entries are explained, the saved link survives. */
public class VpnSubscriptionTest {
    private static final String URL = "https://vvvion.space/api/vpn/abcdefghijklmnopqrstuvwxyz";
    private static final String A = "vless://00000000-0000-0000-0000-000000000001@a.example.org:443?security=tls#Almaty";
    private static final String B = "vless://00000000-0000-0000-0000-000000000002@b.example.org:443?security=tls#Frankfurt";
    private static final String HY = "hy2://sample-password@192.0.2.1:8443/?sni=example.org#Helsinki";
    private static final long NOW = 1_800_000_000_000L;

    private static VpnProfile parse(String body, String info) throws Exception {
        return VpnProfile.parse(body, info);
    }

    @Test public void supportedAndUnsupportedNodesAreSeparated() throws Exception {
        String body = String.join("\n", A,
                "vmess://eyJhZGQiOiJ4In0=#Old%20VMess",
                "trojan://secret@t.example.org:443#Trojan",
                "ss://YWVzLTEyOC1nY206cGFzcw@s.example.org:8388#Shadow",
                HY,
                "hy2://sample-password@192.0.2.2:443/?pinSHA256=AB:CD#Pinned",
                "vless://00000000-0000-0000-0000-000000000003@c.example.org:443?type=xhttp#XHTTP",
                "https://vvvion.space/help",
                "# comment");
        VpnProfile profile = parse(Base64.getEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8)), null);
        assertEquals(2, profile.nodes.size());
        assertEquals("Almaty", profile.nodes.get(0).label());
        assertEquals("Helsinki", profile.nodes.get(1).label());
        assertEquals(5, profile.skipped.size());
        assertEquals(new VpnProfile.Skipped("Old VMess", VpnProfile.Reason.PROTOCOL, "vmess"), profile.skipped.get(0));
        assertEquals(VpnProfile.Reason.PROTOCOL, profile.skipped.get(1).reason());
        assertEquals("ss", profile.skipped.get(2).detail());
        assertEquals(new VpnProfile.Skipped("Pinned", VpnProfile.Reason.PINNED_CERT, "hysteria2"), profile.skipped.get(3));
        assertEquals(VpnProfile.Reason.TRANSPORT, profile.skipped.get(4).reason());
        assertEquals(VpnProfile.Status.OK, profile.status(NOW));
    }

    @Test public void jsonOutboundsReportProxiesButIgnoreServiceOutbounds() throws Exception {
        String body = "{\"outbounds\":[{\"type\":\"vmess\",\"tag\":\"VM\"},{\"type\":\"direct\",\"tag\":\"direct\"},"
                + "{\"type\":\"selector\",\"tag\":\"proxy\"},{\"type\":\"dns\",\"tag\":\"dns-out\"},"
                + "{\"type\":\"trojan\",\"tag\":\"TJ\"}]}";
        VpnProfile profile = parse(body, null);
        assertTrue(profile.nodes.isEmpty());
        assertEquals(2, profile.skipped.size());
        assertEquals(VpnProfile.Status.UNSUPPORTED_ONLY, profile.status(NOW));
    }

    @Test public void expiredSubscriptionExplainsEmptyList() throws Exception {
        long past = NOW / 1000 - 3600;
        VpnProfile profile = parse("", "upload=0; download=0; total=0; expire=" + past);
        assertTrue(profile.nodes.isEmpty());
        assertEquals(VpnProfile.Status.EXPIRED, profile.status(NOW));
        // Expiry in the past wins over the unsupported reason: renewing is what helps.
        VpnProfile mixed = parse("trojan://x@t.example.org:443#T", "expire=" + past);
        assertEquals(VpnProfile.Status.EXPIRED, mixed.status(NOW));
    }

    @Test public void usedUpTrafficAndEmptyListAreDistinguished() throws Exception {
        assertEquals(VpnProfile.Status.TRAFFIC_USED, parse("", "upload=60; download=40; total=100").status(NOW));
        assertEquals(VpnProfile.Status.EMPTY, parse("", null).status(NOW));
        assertEquals(VpnProfile.Status.EMPTY, parse("#subscription-userinfo: total=100\n", null).status(NOW));
        long future = NOW / 1000 + 86_400;
        assertEquals(VpnProfile.Status.EMPTY, parse("", "expire=" + future).status(NOW));
    }

    @Test public void emptyAnswerReplacesServersAndResetsSelection() throws Exception {
        JSONObject saved = new JSONObject();
        VpnCache.apply(saved, URL, parse(A + "\n" + B, null), true, NOW);
        saved.put("selected", 1);
        VpnCache.Change change = VpnCache.apply(saved, URL, parse("", "expire=1"), false, NOW + 1000);
        assertTrue(change.serversChanged());
        assertTrue(change.selectionReset());
        assertEquals("Frankfurt", change.lostLabel());
        assertEquals(0, saved.getJSONArray("cache").length());
        assertEquals(-1, saved.getInt("selected"));
        assertEquals(VpnProfile.Status.EXPIRED, VpnCache.profile(saved).status(NOW));
    }

    @Test public void selectedServerFollowsReorderAndRevertsToAutoWhenGone() throws Exception {
        JSONObject saved = new JSONObject();
        VpnCache.apply(saved, URL, parse(A + "\n" + B, null), true, NOW);
        saved.put("selected", 1);
        VpnCache.Change moved = VpnCache.apply(saved, URL, parse(HY + "\n" + B + "\n" + A, null), false, NOW);
        assertFalse(moved.selectionReset());
        assertEquals(1, saved.getInt("selected"));
        assertEquals("Frankfurt", VpnCache.selectedLabel(saved));

        // Same label, rotated credentials: still the user's server.
        String rotated = B.replace("000000000002", "000000000009");
        VpnCache.apply(saved, URL, parse(A + "\n" + rotated, null), false, NOW);
        assertEquals("Frankfurt", VpnCache.selectedLabel(saved));

        VpnCache.Change gone = VpnCache.apply(saved, URL, parse(A + "\n" + HY, null), false, NOW);
        assertTrue(gone.selectionReset());
        assertEquals("Frankfurt", gone.lostLabel());
        assertEquals(-1, saved.getInt("selected"));
        assertNull(VpnCache.selectedLabel(saved));
    }

    @Test public void unchangedServersAreNotReportedAsChanged() throws Exception {
        JSONObject saved = new JSONObject();
        VpnCache.apply(saved, URL, parse(A, null), true, NOW);
        VpnCache.Change same = VpnCache.apply(saved, URL, parse(A, "total=5"), false, NOW + 5);
        assertFalse(same.serversChanged());
        assertFalse(same.selectionReset());
    }

    @Test public void skippedEntriesSurviveTheEncryptedCopy() throws Exception {
        JSONObject saved = new JSONObject();
        VpnCache.apply(saved, URL, parse(A + "\ntrojan://x@t.example.org:443#T", null), true, NOW);
        JSONObject reread = new JSONObject(saved.toString());
        VpnProfile profile = VpnCache.profile(reread);
        assertEquals(1, profile.nodes.size());
        assertEquals(new VpnProfile.Skipped("T", VpnProfile.Reason.PROTOCOL, "trojan"), profile.skipped.get(0));
    }

    @Test public void copyOlderThanSixtySecondsIsStale() throws Exception {
        JSONObject saved = new JSONObject();
        assertTrue(VpnCache.stale(saved, NOW));
        VpnCache.apply(saved, URL, parse(A, null), true, NOW);
        assertFalse(VpnCache.stale(saved, NOW + 59_000));
        assertTrue(VpnCache.stale(saved, NOW + 61_000));
        assertTrue("clock moved back", VpnCache.stale(saved, NOW - 3_600_000));
    }

    @Test public void failedRefreshKeepsTheSavedServers() throws Exception {
        JSONObject saved = new JSONObject();
        VpnCache.apply(saved, URL, parse(A + "\n" + B, null), true, NOW);
        saved.put("selected", 0);
        VpnCache.failed(saved, VpnSubscription.NETWORK, NOW + 120_000);
        assertEquals(2, VpnCache.profile(saved).nodes.size());
        assertEquals(0, saved.getInt("selected"));
        assertEquals(NOW, saved.getLong("updated"));
        assertEquals(VpnSubscription.NETWORK, saved.getString("refreshError"));
        assertFalse("a failed attempt is not retried every screen open", VpnCache.stale(saved, NOW + 150_000));
        VpnCache.apply(saved, URL, parse(A + "\n" + B, null), false, NOW + 200_000);
        assertFalse(saved.has("refreshError"));
    }

    @Test public void httpFailuresAreClassified() {
        assertEquals(VpnSubscription.REVOKED, VpnSubscription.classify(new VpnProfile.HttpFailure(404)));
        assertEquals(VpnSubscription.REVOKED, VpnSubscription.classify(new VpnProfile.HttpFailure(403)));
        assertEquals(VpnSubscription.LIMIT, VpnSubscription.classify(new VpnProfile.HttpFailure(429)));
        assertEquals(VpnSubscription.SERVER, VpnSubscription.classify(new VpnProfile.HttpFailure(502)));
        assertEquals(VpnSubscription.NETWORK, VpnSubscription.classify(new java.net.SocketTimeoutException()));
        assertEquals(VpnSubscription.FORMAT, VpnSubscription.classify(new org.json.JSONException("bad")));
    }

    /** Mandatory: a profile saved by the feat/vpn build keeps its link, servers and settings. */
    @Test public void featVpnProfileIsMigratedWithoutLosingTheLink() throws Exception {
        JSONObject outbound = parse(A, null).nodes.get(0).outbound();
        JSONObject v1 = new JSONObject()
                .put("url", URL)
                .put("cache", new JSONArray().put(new JSONObject().put("label", "Almaty").put("outbound", outbound)))
                .put("selected", 0)
                .put("updated", NOW - 10 * 60_000)
                .put("quota", new JSONObject().put("total", 100).put("upload", 1).put("download", 2))
                .put("mode", "REGIONAL")
                .put("doh", "https://dns.example/dns-query")
                .put("packages", new JSONArray().put("org.example"))
                .put("allowList", true);
        String original = v1.toString();
        JSONObject migrated = VpnCache.migrate(new JSONObject(original));
        assertEquals(URL, migrated.getString("url"));
        assertEquals(0, migrated.getInt("selected"));
        assertEquals("REGIONAL", migrated.getString("mode"));
        assertEquals("https://dns.example/dns-query", migrated.getString("doh"));
        assertEquals("org.example", migrated.getJSONArray("packages").getString(0));
        assertTrue(migrated.getBoolean("allowList"));
        assertEquals(VpnCache.SCHEMA, migrated.getInt("v"));
        assertEquals(0, migrated.getJSONArray("skipped").length());
        assertEquals(1, VpnCache.profile(migrated).nodes.size());
        assertEquals(Long.valueOf(100), VpnCache.profile(migrated).quota.total());
        assertTrue(VpnCache.stale(migrated, NOW));
        // Idempotent.
        assertEquals(migrated.toString(), VpnCache.migrate(new JSONObject(migrated.toString())).toString());
        // A broken index from an old build becomes Auto instead of crashing the screen.
        JSONObject broken = new JSONObject(original).put("selected", 7);
        assertEquals(-1, VpnCache.migrate(broken).getInt("selected"));
        assertEquals(URL, broken.getString("url"));
    }

    @Test public void storeFileFormatIsUnchanged() throws Exception {
        String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/space/vvvion/shell/vpn/VpnStore.java")), StandardCharsets.UTF_8);
        assertTrue(source.contains("\"vvvion-connect-profile-v1\""));
        assertTrue(source.contains("\"connect-profile\""));
        assertTrue(source.contains("data[0] != 1"));
    }
}
