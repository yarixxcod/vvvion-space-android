package space.vvvion.shell.vpn;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class VpnProfileTest {
    private static final String VLESS = "vless://00000000-0000-0000-0000-000000000001@example.org:443"
            + "?security=reality&flow=xtls-rprx-vision&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=0123abcd#Test";
    private static final String HY = "hy2://sample-password@192.0.2.1:8443/"
            + "?insecure=1&sni=example.org&obfs=salamander&obfs-password=sample-obfs#Example";
    /** Hysteria2 link with a certificate pin, as hysteria/v2rayN export it (test certificate hash). */
    private static final String PIN_HEX = "e94da2c6044e61a42ea9df2aebc886e84a35eca300b5976b41be4e2d757850c1";
    private static final String PIN_B64 = "6U2ixgROYaQuqd8q68iG6Eo17KMAtZdrQb5OLXV4UME=";
    private static final String HY_PINNED = "hy2://sample-password@192.0.2.5:443/?sni=hy.test&insecure=1&pinSHA256="
            + PIN_HEX.replaceAll("(..)(?!$)", "$1:").toUpperCase() + "#Russia%20%5Bwhitelist%5D";

    @Test public void subscriptionOriginAndPathAreExact() {
        String prefix = "https://vvvion.space/api/vpn/";
        assertTrue(VpnProfile.validUrl(prefix + "a".repeat(20)));
        for (String wrong : new String[] {prefix + "a".repeat(19), prefix + "a".repeat(81),
                prefix + "a".repeat(20) + "?q=a", prefix + "a".repeat(20) + "#b",
                prefix.replace("space/", "space:443/") + "a".repeat(20),
                prefix.replace("space/", "space.example/") + "a".repeat(20)}) {
            assertFalse(VpnProfile.validUrl(wrong));
        }
    }

    @Test public void vlessRealityAndHysteriaObfsSurviveBase64Import() throws Exception {
        String value = VLESS + "\n" + HY;
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
        VpnProfile profile = VpnProfile.parse(encoded, "upload=1; download=2; total=100; expire=0");
        assertEquals(2, profile.nodes.size());
        assertEquals(100L, profile.quota.total().longValue());
        assertNull(profile.quota.expire());
        JSONObject vless = profile.nodes.get(0).outbound();
        assertEquals("xtls-rprx-vision", vless.getString("flow"));
        assertTrue(vless.getJSONObject("tls").getJSONObject("reality").getBoolean("enabled"));
        JSONObject hy = profile.nodes.get(1).outbound();
        assertEquals(8443, hy.getInt("server_port"));
        assertEquals("salamander", hy.getJSONObject("obfs").getString("type"));
        assertTrue(hy.getJSONObject("tls").getBoolean("insecure"));
    }

    @Test public void hysteriaPortRangesSurviveImport() throws Exception {
        VpnProfile profile = VpnProfile.parse("hysteria2://sample-password@example.org:2200-2300,8443#Test", null);
        assertEquals(1, profile.nodes.size());
        JSONObject outbound = profile.nodes.get(0).outbound();
        assertFalse(outbound.has("server_port"));
        assertEquals("2200:2300", outbound.getJSONArray("server_ports").getString(0));
        assertEquals("8443:8443", outbound.getJSONArray("server_ports").getString(1));
    }

    @Test public void jsonImportCopiesOnlyKnownFields() throws Exception {
        String source = """
                {"outbounds":[{"type":"vless","server":"example.org","server_port":443,
                "uuid":"00000000-0000-0000-0000-000000000001","detour":"unexpected"}]}
                """;
        VpnProfile profile = VpnProfile.parse(source, null);
        assertEquals(1, profile.nodes.size());
        assertFalse(profile.nodes.get(0).outbound().has("detour"));
    }

    @Test public void allModesConfigureTunAndProxiedDoh() throws Exception {
        VpnProfile profile = VpnProfile.parse(VLESS + "\n" + HY + "\n" + HY_PINNED, null);
        assertEquals(3, profile.nodes.size());
        String rules = System.getenv("VV_VPN_RULES");
        String output = System.getenv("VV_VPN_CONFIGS");
        for (VpnConfig.Mode mode : VpnConfig.Mode.values()) {
            JSONObject config = VpnConfig.create(profile, mode, 0, VpnConfig.DEFAULT_DOH,
                    new File(rules == null ? "." : rules));
            assertEquals("tun", config.getJSONArray("inbounds").getJSONObject(0).getString("type"));
            assertEquals("proxy", config.getJSONObject("dns").getJSONArray("servers").getJSONObject(1).getString("detour"));
            assertEquals(mode == VpnConfig.Mode.BLOCKED_ONLY ? "direct" : "proxy",
                    config.getJSONObject("route").getString("final"));
            // No AAAA answers and global IPv6 refused before sniffing: browsers use IPv4 through the server.
            assertEquals("ipv4_only", config.getJSONObject("dns").getString("strategy"));
            JSONObject first = config.getJSONObject("route").getJSONArray("rules").getJSONObject(0);
            assertEquals("reject", first.getString("action"));
            assertEquals("2000::/3", first.getJSONArray("ip_cidr").getString(0));
            assertEquals("sniff", config.getJSONObject("route").getJSONArray("rules").getJSONObject(1).getString("action"));
            JSONObject tun = config.getJSONArray("inbounds").getJSONObject(0);
            assertEquals(2, tun.getJSONArray("address").length());   // IPv6 stays inside the TUN, no leak
            if (output != null) {
                Files.createDirectories(new File(output).toPath());
                Files.write(new File(output, mode.name() + ".json").toPath(),
                        config.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    @Test public void hysteriaCertificatePinMapsToCertificateSha256() throws Exception {
        VpnProfile profile = VpnProfile.parse(HY_PINNED, null);
        assertTrue(profile.skipped.isEmpty());
        assertEquals("Russia [whitelist]", profile.nodes.get(0).label());
        JSONObject tls = profile.nodes.get(0).outbound().getJSONObject("tls");
        assertEquals(PIN_B64, tls.getJSONArray("certificate_sha256").getString(0));
        assertFalse("the pin replaces CA checks; it is never turned into plain insecure", tls.has("insecure"));
        assertEquals("hy.test", tls.getString("server_name"));
    }

    @Test public void certificatePinFromClashAndSingBoxFormats() throws Exception {
        String clash = "{\"proxies\":[{\"name\":\"Clash\",\"type\":\"hysteria2\",\"server\":\"192.0.2.6\",\"port\":443,"
                + "\"password\":\"p\",\"sni\":\"hy.test\",\"skip-cert-verify\":true,\"fingerprint\":\"" + PIN_HEX + "\"}]}";
        JSONObject tls = VpnProfile.parse(clash, null).nodes.get(0).outbound().getJSONObject("tls");
        assertEquals(PIN_B64, tls.getJSONArray("certificate_sha256").getString(0));
        assertFalse(tls.has("insecure"));
        String singBox = "{\"outbounds\":[{\"type\":\"hysteria2\",\"tag\":\"SB\",\"server\":\"192.0.2.7\",\"server_port\":443,"
                + "\"password\":\"p\",\"tls\":{\"enabled\":true,\"server_name\":\"hy.test\",\"certificate_sha256\":[\"" + PIN_B64 + "\"],"
                + "\"certificate_public_key_sha256\":[\"" + PIN_B64 + "\"]}}]}";
        tls = VpnProfile.parse(singBox, null).nodes.get(0).outbound().getJSONObject("tls");
        assertEquals(PIN_B64, tls.getJSONArray("certificate_sha256").getString(0));
        assertEquals(PIN_B64, tls.getJSONArray("certificate_public_key_sha256").getString(0));
    }

    @Test public void malformedPinIsReportedNotIgnored() throws Exception {
        VpnProfile profile = VpnProfile.parse("hy2://p@192.0.2.8:443/?pinSHA256=AB:CD#Bad", null);
        assertTrue(profile.nodes.isEmpty());
        assertEquals(VpnProfile.Reason.PINNED_CERT, profile.skipped.get(0).reason());
    }
}
