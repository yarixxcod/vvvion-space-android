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
    /** Hysteria2 link with a certificate pin, as hysteria/v2rayN export it (test certificate hash). */
    private static final String PIN_HEX = "e94da2c6044e61a42ea9df2aebc886e84a35eca300b5976b41be4e2d757850c1";
    private static final String PIN_B64 = "6U2ixgROYaQuqd8q68iG6Eo17KMAtZdrQb5OLXV4UME=";
    private static final String HY_PINNED = "hy2://sample-password@192.0.2.5:443/?sni=hy.test&insecure=1&pinSHA256="
            + PIN_HEX.replaceAll("(..)(?!$)", "$1:").toUpperCase() + "#Russia%20%5Bwhitelist%5D";

    private static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
    private static final String ID = "00000000-0000-0000-0000-000000000001";
    /** One link of every kind; the generated config is checked by the engine itself in CI. */
    private static final String[] MASKED = {
            "vless://" + ID + "@192.0.2.20:443?security=reality&type=xhttp&path=%2Fup&host=a.example&mode=auto&fp=qq&pbk=" + KEY + "&sid=01"
                    + "&extra=%7B%22xPaddingBytes%22%3A%22100-1000%22%2C%22noGRPCHeader%22%3Atrue%2C%22scMaxEachPostBytes%22%3A1000000%2C%22xmux%22%3A%7B%22maxConcurrency%22%3A%2216-32%22%2C%22maxConnections%22%3A0%2C%22hMaxRequestTimes%22%3A%7B%22from%22%3A600%2C%22to%22%3A900%7D%2C%22hKeepAlivePeriod%22%3A30%7D%7D#Ru%20-%20Kz%20%5BVvvion%20-%20Happ%5D",
            "vless://" + ID + "@192.0.2.21:443?security=tls&sni=b.example&type=xhttp&alpn=h3&path=/x#XHTTP%203",
            "vless://" + ID + "@192.0.2.22:80?type=ws&path=%2Fws%3Fed%3D2560&encryption=mlkem768x25519plus.native.0rtt." + KEY + "#PQ",
            "vless://" + ID + "@192.0.2.23:443?security=reality&type=grpc&serviceName=s&mode=multi&pbk=" + KEY + "&sid=#gRPC",
            "vless://" + ID + "@192.0.2.24:80?type=tcp&headerType=http&host=c.example&path=/a,/b#Header",
            "vmess://" + b64("{\"v\":\"2\",\"ps\":\"VM\",\"add\":\"192.0.2.25\",\"port\":\"443\",\"id\":\"" + ID + "\",\"aid\":\"0\",\"net\":\"ws\",\"path\":\"/\",\"tls\":\"tls\",\"sni\":\"d.example\",\"alpn\":\"h2,http/1.1\"}"),
            "trojan://secret@192.0.2.26:443?sni=e.example#Trojan",
            "ss://" + b64("chacha20-ietf-poly1305:pw") + "@192.0.2.27:8388#SS",
            "ss://" + b64("aes-256-gcm:p@ss@192.0.2.28:8388") + "#Old%20SS",
            "tuic://" + ID + ":pw@192.0.2.29:443?congestion_control=bbr&sni=f.example&alpn=h3#TUIC",
            "anytls://pw@192.0.2.30:443?sni=g.example#AnyTLS",
            "naive+https://user:pw@h.example:443#Naive",
            "awg://" + KEY.replace('A', 'a') + "%3D@192.0.2.31:51820?publickey=" + KEY + "%3D&address=10.0.0.2/32&jc=4&jmin=40&jmax=70&s1=20&s2=30&h1=5-10&h2=11&h3=12&h4=13#AWG",
    };
    private static String b64(String value) { return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8)); }

    @Test public void linksOfEveryKindBecomeServers() throws Exception {
        VpnProfile profile = VpnProfile.parse(String.join("\n", MASKED), null);
        assertEquals(profile.skipped.toString(), MASKED.length, profile.nodes.size());
        JSONObject xhttp = profile.nodes.get(0).outbound(), carrier = xhttp.getJSONObject("transport");
        assertEquals("Ru - Kz [Vvvion - Happ]", profile.nodes.get(0).label());
        assertEquals("xhttp", carrier.getString("type"));
        assertEquals("/up", carrier.getString("path"));
        assertTrue(carrier.getBoolean("no_grpc_header"));
        assertEquals("1000000", carrier.getString("sc_max_each_post_bytes"));
        assertEquals("16-32", carrier.getJSONObject("xmux").getString("max_concurrency"));
        assertEquals("600-900", carrier.getJSONObject("xmux").getString("h_max_request_times"));
        assertFalse(carrier.getJSONObject("xmux").has("max_connections"));
        assertEquals("a look new Xray turns away becomes Chrome", "chrome", xhttp.getJSONObject("tls").getJSONObject("utls").getString("fingerprint"));
        assertFalse("HTTP/3 has a look of its own", profile.nodes.get(1).outbound().getJSONObject("tls").has("utls"));
        JSONObject ws = profile.nodes.get(2).outbound().getJSONObject("transport");
        assertEquals("/ws", ws.getString("path"));
        assertEquals(2560, ws.getInt("max_early_data"));
        assertEquals("/a", profile.nodes.get(4).outbound().getJSONObject("transport").getString("path"));
        assertFalse("h2 breaks WebSocket", profile.nodes.get(5).outbound().getJSONObject("tls").has("alpn"));
        assertEquals("p@ss", profile.nodes.get(8).outbound().getString("password"));
        assertEquals("192.0.2.28", profile.nodes.get(8).outbound().getString("server"));
        assertEquals("wireguard", profile.nodes.get(12).outbound().getString("type"));
        assertEquals("5-10", profile.nodes.get(12).outbound().getString("h1"));
    }

    /** The engine keeps the last choice of a list with several ways out and prefers it to ours: the list must hold only the chosen one. */
    @Test public void onlyTheChosenServerIsAWayOut() throws Exception {
        VpnProfile profile = VpnProfile.parse(String.join("\n", MASKED), null);
        for (int chosen : new int[]{-1, 0, 7}) {
            org.json.JSONArray out = VpnConfig.create(profile, VpnConfig.Mode.ALL, chosen, VpnConfig.DEFAULT_DOH, new File(".")).getJSONArray("outbounds");
            String tag = chosen < 0 ? "auto" : "node-" + chosen;
            assertEquals("proxy", out.getJSONObject(0).getString("tag"));
            assertEquals("[\"" + tag + "\"]", out.getJSONObject(0).getJSONArray("outbounds").toString());
            assertEquals(tag, out.getJSONObject(0).getString("default"));
            assertEquals("every server is still measured", MASKED.length, out.getJSONObject(1).getJSONArray("outbounds").length());
        }
    }

    @Test public void complaintsOfTheEngineAreUnderstood() {
        assertEquals(VpnReason.CERTIFICATE, VpnReason.of("ERROR outbound/hysteria2[node-0]: unrecognized remote certificate: 6U2i="));
        assertEquals(VpnReason.PASSWORD, VpnReason.of("authentication failed, status code: 404"));
        assertEquals(VpnReason.NAME, VpnReason.of("lookup example.org: context deadline exceeded"));
        assertEquals(VpnReason.SILENT, VpnReason.of("timeout: no recent network activity"));
        assertEquals(VpnReason.REALITY, VpnReason.of("reality verification failed"));
        String shown = VpnReason.shown("\u001B[31mERROR\u001B[0m open connection to secret.example.org:443: dial 192.0.2.1:443: timeout");
        assertFalse(shown.contains("example")); assertFalse(shown.contains("192.0")); assertTrue(shown.contains("timeout"));
    }

    @Test public void quicHelloAsksForAVersionNobodyHas() {
        byte[] hello = VpnPing.hello(new byte[1200]);
        assertEquals(1200, hello.length);
        assertEquals((byte) 0xC0, hello[0]);
        assertEquals(0x1a, hello[1]);
        assertEquals(8, hello[5]);
        assertEquals(8, hello[14]);
    }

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
        VpnProfile profile = VpnProfile.parse(VLESS + "\n" + HY + "\n" + HY_PINNED + "\n" + String.join("\n", MASKED), null);
        assertEquals(profile.skipped.toString(), 3 + MASKED.length, profile.nodes.size());
        String rules = System.getenv("VV_VPN_RULES");
        String output = System.getenv("VV_VPN_CONFIGS");
        for (VpnConfig.Mode mode : VpnConfig.Mode.values()) {
            JSONObject config = VpnConfig.create(profile, mode, 0, VpnConfig.DEFAULT_DOH,
                    new File(rules == null ? "." : rules));
            assertEquals("tun", config.getJSONArray("inbounds").getJSONObject(0).getString("type"));
            // The phone's own DNS stands behind the straight names, and no public address is the only way.
            JSONObject dns = config.getJSONObject("dns");
            java.util.Map<String, JSONObject> servers = new java.util.HashMap<>();
            for (int i = 0; i < dns.getJSONArray("servers").length(); i++) servers.put(dns.getJSONArray("servers").getJSONObject(i).getString("tag"), dns.getJSONArray("servers").getJSONObject(i));
            assertEquals("local", servers.get("dns-phone").getString("type"));
            assertTrue(servers.get("dns-direct").getJSONArray("servers").toString().contains("dns-phone"));
            assertEquals("group", servers.get("dns-vpn").getString("type"));
            for (String tag : new String[]{"vpn-cloudflare", "vpn-google", "vpn-quad9", "vpn-plain"}) assertEquals("proxy", servers.get(tag).getString("detour"));
            assertEquals("dns-direct", config.getJSONObject("route").getString("default_domain_resolver"));
            assertEquals(1, config.getJSONArray("endpoints").length());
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
