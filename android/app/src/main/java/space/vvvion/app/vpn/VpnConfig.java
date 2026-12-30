package space.vvvion.app.vpn;

import java.io.File;
import java.net.URI;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static space.vvvion.app.vpn.VpnProfile.json;

final class VpnConfig {
    static final String CHECK_URL = "https://www.gstatic.com/generate_204";
    static final String DEFAULT_DOH = "https://1.1.1.1/dns-query";
    static final String[] SETS = {
            "geosite-category-ru", "geoip-ru", "geoip-kz", "geosite-ru-blocked", "geoip-ru-blocked"
    };

    enum Mode { ALL, REGIONAL_DIRECT, BLOCKED_ONLY }

    static URI dohUri(String url) {
        if (url.length() > 2048) throw new IllegalArgumentException("DNS URL too long");
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getPort() == 0 || uri.getPort() > 65535) throw new IllegalArgumentException("Invalid DNS URL");
        return uri;
    }

    static JSONObject create(VpnProfile profile, Mode mode, int selected, String doh, File directory)
            throws JSONException {
        return create(profile, mode, selected, doh, directory, java.util.List.of(), java.util.List.of());
    }

    /** {@code direct} and {@code proxied} are the sites of the person; they win over the mode. */
    static JSONObject create(VpnProfile profile, Mode mode, int selected, String doh, File directory,
                             java.util.List<String> direct, java.util.List<String> proxied) throws JSONException {
        if (profile.nodes.isEmpty()) throw new JSONException("No compatible nodes");
        JSONArray tested = new JSONArray();
        JSONArray nodes = new JSONArray(), endpoints = new JSONArray();
        String defaultNode = "auto";
        for (int index = 0; index < profile.nodes.size(); index++) {
            JSONObject node = new JSONObject(profile.nodes.get(index).outbound().toString());
            String tag = "node-" + index;
            node.put("tag", tag);
            // WireGuard and AmneziaWG are not outbounds for the engine but ends of a tunnel; a group takes both.
            if ("wireguard".equals(node.optString("type"))) endpoints.put(node); else nodes.put(node);
            tested.put(tag);
            if (selected == index) defaultNode = tag;
        }
        JSONArray outbounds = array(
                // Exactly one way out: the chosen server or the automatic group. With all of them in the list the engine takes
                // the one it once wrote down in its own cache, whatever is chosen here, and there is no getting away from it.
                json("type", "selector", "tag", "proxy", "outbounds", array(defaultNode), "default", defaultNode,
                        "interrupt_exist_connections", true),
                json("type", "urltest", "tag", "auto", "outbounds", tested, "url", CHECK_URL,
                        "interval", "3m", "tolerance", 50),
                json("type", "direct", "tag", "direct"));
        for (int i = 0; i < nodes.length(); i++) outbounds.put(nodes.get(i));

        // IPv6 is not carried through the servers: many of them have no IPv6 route, and a browser that
        // got an AAAA answer then sees ERR_CONNECTION_CLOSED / QUIC errors. Global IPv6 is refused
        // before sniffing, so the TUN answers the SYN with a reset and Happy Eyeballs falls back to
        // IPv4 at once (also when AAAA comes from Android Private DNS in strict mode). The TUN keeps
        // its IPv6 route, so IPv6 does not leak around the VPN. NekoBox defaults: IPv6 off.
        JSONArray rules = array(json("ip_cidr", array("2000::/3"), "action", "reject"),
                json("action", "sniff"),
                json("protocol", "dns", "action", "hijack-dns"),
                json("domain", array("vvvion.space"), "outbound", "direct"),
                json("domain", array("www.gstatic.com"), "outbound", "proxy"),
                json("ip_is_private", true, "outbound", "direct"));
        JSONArray dnsRules = array(json("domain", array("vvvion.space"), "server", "dns-direct"));
        if (!proxied.isEmpty()) {
            rules.put(json("domain_suffix", new JSONArray(proxied), "outbound", "proxy"));
            dnsRules.put(json("domain_suffix", new JSONArray(proxied), "server", "dns-vpn"));
        }
        if (!direct.isEmpty()) {
            rules.put(json("domain_suffix", new JSONArray(direct), "outbound", "direct"));
            dnsRules.put(json("domain_suffix", new JSONArray(direct), "server", "dns-direct"));
        }
        JSONArray sets = new JSONArray();
        String finalRoute = "proxy";
        if (mode == Mode.REGIONAL_DIRECT) {
            JSONArray suffixes = array("ru", "xn--p1ai", "kz");
            rules.put(json("domain_suffix", suffixes, "outbound", "direct"));
            rules.put(json("rule_set", array(SETS[0], SETS[1], SETS[2]), "outbound", "direct"));
            dnsRules.put(json("domain_suffix", suffixes, "server", "dns-direct"));
            dnsRules.put(json("rule_set", array(SETS[0]), "server", "dns-direct"));
            for (int i = 0; i < 3; i++) sets.put(ruleSet(directory, SETS[i]));
        } else if (mode == Mode.BLOCKED_ONLY) {
            rules.put(json("rule_set", array(SETS[3], SETS[4]), "outbound", "proxy"));
            for (int i = 3; i < SETS.length; i++) sets.put(ruleSet(directory, SETS[i]));
            finalRoute = "direct";
        }
        JSONArray servers = new JSONArray();
        // Straight names (addresses of the servers too): the DNS of the phone first of all, public ones when it is silent.
        // One public address was the only way before, and with a provider that blocks it nothing worked at all.
        servers.put(json("type", "local", "tag", "dns-phone"));
        servers.put(https("dns-cloudflare", "1.1.1.1", "cloudflare-dns.com", null));
        servers.put(https("dns-google", "8.8.8.8", "dns.google", null));
        servers.put(https("dns-yandex", "77.88.8.8", "common.dot.dns.yandex.net", null));
        servers.put(json("type", "group", "tag", "dns-direct", "mode", "fastest",
                "servers", array("dns-phone", "dns-cloudflare", "dns-google", "dns-yandex")));
        if (DEFAULT_DOH.equals(doh)) {
            servers.put(https("vpn-cloudflare", "1.1.1.1", "cloudflare-dns.com", "proxy"));
            servers.put(https("vpn-google", "8.8.8.8", "dns.google", "proxy"));
            servers.put(https("vpn-quad9", "9.9.9.9", "dns.quad9.net", "proxy"));
            servers.put(json("type", "tcp", "tag", "vpn-plain", "server", "1.1.1.1", "detour", "proxy"));
            servers.put(json("type", "group", "tag", "dns-vpn", "mode", "stable",
                    "servers", array("vpn-cloudflare", "vpn-google", "vpn-quad9", "vpn-plain")));
        } else {
            URI endpoint = dohUri(doh);
            String path = endpoint.getRawPath();
            servers.put(json("type", "https", "tag", "dns-vpn", "server", endpoint.getHost().replace("[", "").replace("]", ""),
                    "server_port", endpoint.getPort() < 0 ? 443 : endpoint.getPort(),
                    "path", path == null || path.isEmpty() || path.equals("/") ? "/dns-query" : path,
                    "detour", "proxy", "domain_resolver", "dns-direct"));
        }
        JSONObject route = json("rules", rules, "rule_set", sets, "final", finalRoute,
                "default_domain_resolver", "dns-direct", "auto_detect_interface", true);
        JSONObject tun = json("type", "tun", "tag", "tun-in", "address",
                array("172.19.0.1/30", "fdfe:dcba:9876::1/126"), "mtu", 1500, "auto_route", true,
                "strict_route", true, "stack", "mixed", "dns_mode", "hijack");
        // Errors only, kept in memory while connected: they explain a silent tunnel (VpnReason). Nothing is written to disk.
        return json("log", json("level", "warn", "timestamp", false), "inbounds", array(tun), "outbounds", outbounds,
                "endpoints", endpoints, "route", route, "dns", json("servers", servers, "rules", dnsRules,
                        "final", "dns-vpn", "strategy", "ipv4_only"));
    }

    private static JSONObject https(String tag, String address, String name, String detour) throws JSONException {
        JSONObject server = json("type", "https", "tag", tag, "server", address, "path", "/dns-query",
                "tls", json("enabled", true, "server_name", name));
        return detour == null ? server : server.put("detour", detour);
    }

    private static JSONObject ruleSet(File directory, String tag) throws JSONException {
        return json("type", "local", "tag", tag, "format", "binary",
                "path", new File(directory, tag + ".srs").toString());
    }

    private static JSONArray array(Object... values) {
        return new JSONArray(Arrays.asList(values));
    }
}
