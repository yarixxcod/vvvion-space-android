package space.vvvion.app.vpn;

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
        VpnProfile profile = VpnProfile.parse(VLESS + "\n" + HY, null);
        String rules = System.getenv("VV_VPN_RULES");
        String output = System.getenv("VV_VPN_CONFIGS");
        for (VpnConfig.Mode mode : VpnConfig.Mode.values()) {
            JSONObject config = VpnConfig.create(profile, mode, 0, VpnConfig.DEFAULT_DOH,
                    new File(rules == null ? "." : rules));
            assertEquals("tun", config.getJSONArray("inbounds").getJSONObject(0).getString("type"));
            assertEquals("proxy", config.getJSONObject("dns").getJSONArray("servers").getJSONObject(1).getString("detour"));
            assertEquals(mode == VpnConfig.Mode.BLOCKED_ONLY ? "direct" : "proxy",
                    config.getJSONObject("route").getString("final"));
            if (output != null) {
                Files.createDirectories(new File(output).toPath());
                Files.write(new File(output, mode.name() + ".json").toPath(),
                        config.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
    }
}
