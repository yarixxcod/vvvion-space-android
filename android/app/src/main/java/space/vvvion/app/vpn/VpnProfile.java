package space.vvvion.app.vpn;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import okio.ByteString;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okio.BufferedSource;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class VpnProfile {
    private static final int MAX_BODY = 2 * 1024 * 1024;
    private static final int MAX_NODES = 500;
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .proxy(java.net.Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build();

    record Node(String label, JSONObject outbound) {}
    record Quota(Long upload, Long download, Long total, Long expire) {}

    /** Why a server from the subscription cannot be used by this app; PINNED_CERT is a malformed certificate pin. */
    enum Reason { PROTOCOL, PINNED_CERT, OBFS, TRANSPORT, FLOW, SECURITY, INVALID }
    /** A server the subscription listed but this app dropped; {@code detail} is the protocol name for PROTOCOL. */
    record Skipped(String label, Reason reason, String detail) {}

    /** Overall subscription condition, used to explain an empty server list. */
    enum Status { OK, EXPIRED, TRAFFIC_USED, UNSUPPORTED_ONLY, EMPTY }

    final List<Node> nodes;
    final List<Skipped> skipped;
    final Quota quota;

    VpnProfile(List<Node> nodes, Quota quota) { this(nodes, Collections.emptyList(), quota); }

    VpnProfile(List<Node> nodes, List<Skipped> skipped, Quota quota) {
        this.nodes = Collections.unmodifiableList(new ArrayList<>(nodes));
        this.skipped = Collections.unmodifiableList(new ArrayList<>(skipped));
        this.quota = quota;
    }

    Status status(long nowMillis) {
        if (!nodes.isEmpty()) return Status.OK;
        if (quota != null && quota.expire() != null && quota.expire() * 1000 <= nowMillis) return Status.EXPIRED;
        if (quota != null && quota.total() != null && quota.total() > 0
                && (quota.upload() == null ? 0 : quota.upload()) + (quota.download() == null ? 0 : quota.download())
                >= quota.total()) return Status.TRAFFIC_USED;
        return skipped.isEmpty() ? Status.EMPTY : Status.UNSUPPORTED_ONLY;
    }

    /** HTTP answer other than 2xx; 403/404 mean the link was revoked or mistyped. */
    static final class HttpFailure extends IOException {
        final int code;
        HttpFailure(int code) {
            super("Subscription unavailable: HTTP " + code);
            this.code = code;
        }
    }

    private static final class Skip extends Exception {
        final Reason reason;
        String label = "";
        Skip(Reason reason) {
            super(null, null, false, false);
            this.reason = reason;
        }
    }

    /** Server protocols that are reported as unsupported; service outbounds such as direct or dns are ignored. */
    private static final List<String> OTHER_PROTOCOLS = Arrays.asList("shadowsocksr", "ssr",
            "hysteria", "hy", "socks", "socks5", "http", "https", "shadowtls", "mieru", "ssh", "juicity", "snell", "masque", "warp", "sudoku");

    static boolean validUrl(String url) {
        return url != null && url.matches("https://vvvion\\.space/api/vpn/[A-Za-z0-9_-]{20,80}");
    }

    static VpnProfile fetch(String url, okhttp3.Call[] active) throws IOException, JSONException {
        if (!validUrl(url)) throw new IOException("Invalid subscription URL");
        Request request = new Request.Builder().url(url)
                .header("User-Agent", "VVVionAndroid/4.33.0").build();
        var call = HTTP.newCall(request);
        if (active != null) synchronized (active) {
            if (active[0] != null) throw new IOException("Subscription refresh already running");
            active[0] = call;
        }
        try (Response response = call.execute()) {
            var body = response.body();
            if (!response.isSuccessful()) throw new HttpFailure(response.code());
            if (body == null || body.contentLength() > MAX_BODY) throw new IOException("Subscription unavailable");
            BufferedSource source = body.source();
            if (source.request(MAX_BODY + 1L)) throw new IOException("Subscription too large");
            return parse(source.readUtf8(), response.header("subscription-userinfo"));
        } finally {
            if (active != null) synchronized (active) { active[0] = null; }
        }
    }

    static VpnProfile parse(String body, String userInfo) throws JSONException {
        if (body.length() > MAX_BODY) throw new JSONException("Subscription too large");
        String input = body.replaceFirst("^\\uFEFF", "").trim();
        List<Node> nodes = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();
        if (input.startsWith("{") || input.startsWith("[")) {
            JSONArray items;
            if (input.startsWith("[")) {
                items = new JSONArray(input);
            } else {
                JSONObject root = new JSONObject(input);
                items = root.optJSONArray("outbounds");
                if (items == null) items = root.optJSONArray("proxies");
                JSONArray ends = root.optJSONArray("endpoints");
                if (ends != null && ends.length() <= MAX_NODES) {
                    if (items == null) items = new JSONArray();
                    for (int i = 0; i < ends.length(); i++) items.put(ends.opt(i));
                }
            }
            if (items == null || items.length() > MAX_NODES) throw new JSONException("Invalid node list");
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item != null) append(nodes, skipped, readObject(item, skipped));
            }
        } else {
            if (!input.startsWith("#") && !input.contains("://") && !input.isEmpty()) {
                String compact = input.replaceAll("\\s", "");
                ByteString decoded = ByteString.decodeBase64(compact);
                if (decoded == null) throw new JSONException("Invalid subscription encoding");
                input = decoded.utf8().replaceFirst("^\\uFEFF", "");
            }
            for (String line : input.split("\\R")) {
                String clean = line.trim();
                if (clean.startsWith("#subscription-userinfo:") && userInfo == null) {
                    userInfo = clean.substring("#subscription-userinfo:".length());
                }
                append(nodes, skipped, readLink(clean, skipped));
            }
        }
        return new VpnProfile(nodes, skipped, readQuota(userInfo));
    }

    private static void append(List<Node> nodes, List<Skipped> skipped, Node node) throws JSONException {
        if (node == null) return;
        if (nodes.size() + skipped.size() >= MAX_NODES) throw new JSONException("Too many nodes");
        nodes.add(node);
    }

    private static void skip(List<Skipped> skipped, String label, Reason reason, String detail) throws JSONException {
        if (skipped.size() == MAX_NODES) throw new JSONException("Too many nodes");
        String clean = label == null ? "" : label.replaceAll("[\\p{Cc}\\p{Cf}]", "").trim();
        if (clean.length() > 100) clean = clean.substring(0, 100);
        skipped.add(new Skipped(clean, reason, detail == null ? "" : detail));
    }

    private static String fragment(String input) {
        int hash = input.lastIndexOf('#');
        if (hash < 0) return "";
        try { return decode(input.substring(hash + 1)); } catch (IllegalArgumentException e) { return ""; }
    }

    private static Node readLink(String input, List<Skipped> skipped) throws JSONException {
        int separator = input.indexOf("://");
        if (separator <= 0 || input.startsWith("#")) return null;
        String scheme = input.substring(0, separator).toLowerCase(java.util.Locale.ROOT);
        String kind = normalize(scheme);
        if (kind == null) {
            // Plain web links in a subscription body are not servers.
            if (OTHER_PROTOCOLS.contains(scheme) && !scheme.startsWith("http")) {
                skip(skipped, fragment(input), Reason.PROTOCOL, scheme);
            }
            return null;
        }
        if (input.length() > 8192) {
            skip(skipped, "", Reason.INVALID, kind);
            return null;
        }
        String label = "";
        try {
            Map<String, String> fields = new HashMap<>();
            if (kind.equals("hysteria2")) {
                int authorityEnd = separator + 3;
                while (authorityEnd < input.length() && "/?#".indexOf(input.charAt(authorityEnd)) < 0) {
                    authorityEnd++;
                }
                String authority = input.substring(0, authorityEnd);
                int portStart = authority.lastIndexOf(':');
                if (portStart > authority.lastIndexOf('@') && portStart > authority.lastIndexOf(']')) {
                    String ports = authority.substring(portStart + 1);
                    if (ports.matches("[0-9,\\-:]+") && (ports.contains(",") || ports.contains("-"))) {
                        fields.put("mport", ports);
                        input = authority.substring(0, portStart + 1) + "443" + input.substring(authorityEnd);
                    }
                }
            }
            if (kind.equals("vmess")) return vmess(input.substring(separator + 3));
            if (kind.equals("shadowsocks")) input = shadowsocks(input, separator + 3);
            if (scheme.equals("naive+quic")) fields.put("quic", "true");
            URI uri = URI.create(input);
            if (uri.getRawQuery() != null) {
                for (String pair : uri.getRawQuery().split("&")) {
                    String[] parts = pair.split("=", 2);
                    if (parts.length == 2) fields.put(decode(parts[0]), decode(parts[1]));
                }
            }
            label = uri.getRawFragment() == null ? "" : decode(uri.getRawFragment());
            if (uri.getHost() == null || uri.getRawUserInfo() == null) throw new Skip(Reason.INVALID);
            return node(kind, label, uri.getHost(), uri.getPort() < 0 ? 443 : uri.getPort(),
                    decode(uri.getRawUserInfo()), fields);
        } catch (IllegalArgumentException e) {
            skip(skipped, label.isEmpty() ? fragment(input) : label, Reason.INVALID, kind);
            return null;
        } catch (Skip e) {
            skip(skipped, e.label.isEmpty() ? label : e.label, e.reason, kind);
            return null;
        }
    }

    private static Node vmess(String body) throws JSONException, Skip {
        JSONObject item;
        try { item = new JSONObject(VpnShare.base64(body.split("[?#]", 2)[0])); }
        catch (JSONException broken) { throw new Skip(Reason.INVALID); }
        Map<String, String> fields = VpnShare.vmess(item);
        try { return node("vmess", item.optString("ps"), item.optString("add"), item.optInt("port", 443), item.optString("id"), fields); }
        catch (Skip why) { why.label = item.optString("ps"); throw why; }
    }

    /** ss://base64(method:password)@host, ss://base64(method:password@host:port) and the plain one become the plain one. */
    private static String shadowsocks(String input, int from) {
        int end = from;
        while (end < input.length() && "/?#".indexOf(input.charAt(end)) < 0) end++;
        String place = input.substring(from, end), tail = input.substring(end);
        int at = place.lastIndexOf('@');
        String who = at < 0 ? VpnShare.base64(decode(place)) : decode(place.substring(0, at));
        if (at < 0) {
            int inner = who.lastIndexOf('@');
            if (inner < 0) return input;
            place = who;
            at = inner;
            who = who.substring(0, inner);
        } else if (!who.contains(":")) who = VpnShare.base64(who);
        try { return "ss://" + java.net.URLEncoder.encode(who, "UTF-8").replace("+", "%20") + place.substring(at) + tail; }
        catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }

    private static String decode(String value) {
        // The provider puts literal plus signs in some labels and credentials.
        try {
            return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name());
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static Node readObject(JSONObject item, List<Skipped> skipped) throws JSONException {
        String type = item.optString("type").toLowerCase(java.util.Locale.ROOT);
        String kind = normalize(type);
        String label = item.optString("tag", item.optString("name"));
        if (kind == null) {
            if (OTHER_PROTOCOLS.contains(type)) skip(skipped, label, Reason.PROTOCOL, type);
            return null;
        }
        try {
            return readServer(kind, item);
        } catch (Skip e) {
            skip(skipped, label, e.reason, kind);
            return null;
        }
    }

    private static Node readServer(String kind, JSONObject item) throws JSONException, Skip {
        Map<String, String> fields = new HashMap<>();
        JSONObject tls = item.optJSONObject("tls");
        JSONObject reality = object(tls, "reality");
        JSONObject transport = item.optJSONObject("transport");
        JSONObject obfs = item.optJSONObject("obfs");
        fields.put("sni", value(tls, "server_name", item.optString("sni", item.optString("servername"))));
        fields.put("fp", value(object(tls, "utls"), "fingerprint", item.optString("client-fingerprint")));
        fields.put("insecure", value(tls, "insecure", item.optString("skip-cert-verify")));
        fields.put("security", reality != null ? "reality"
                : tls != null && tls.optBoolean("enabled") || item.optBoolean("tls") ? "tls" : "");
        fields.put("pbk", value(reality, "public_key", value(item.optJSONObject("reality-opts"), "public-key", "")));
        fields.put("sid", value(reality, "short_id", value(item.optJSONObject("reality-opts"), "short-id", "")));
        if (!get(fields, "pbk").isEmpty()) fields.put("security", "reality");
        fields.put("flow", item.optString("flow"));
        fields.put("encryption", item.optString("encryption"));
        JSONArray alpn = tls == null ? item.optJSONArray("alpn") : tls.optJSONArray("alpn");
        if (alpn != null) { var names = new java.util.StringJoiner(","); for (int i = 0; i < alpn.length(); i++) names.add(alpn.optString(i)); fields.put("alpn", names.toString()); }
        JSONObject xhttp = item.optJSONObject("xhttp-opts");
        if (transport != null && "xhttp".equals(transport.optString("type"))) xhttp = transport;
        if (xhttp != null) {
            fields.put("extra", xhttp.toString());
            fields.put("mode", xhttp.optString("mode"));
        }
        // The rest is flat in every format: the names of the engine and of Clash.
        for (String same : Arrays.asList("method", "cipher", "security", "alter_id", "alterId", "congestion_control", "congestion-controller", "udp_relay_mode",
                "udp-relay-mode", "plugin", "plugin_opts", "username", "quic", "private_key", "private-key", "public_key", "public-key", "pre_shared_key", "pre-shared-key",
                "mtu", "jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5", "header_protection_key")) {
            String value = item.optString(same);
            if (!value.isEmpty() && !same.equals("security")) fields.put(same.replace('-', '_'), value);
        }
        if (kind.equals("vmess")) { fields.put("scy", item.optString("security", item.optString("cipher"))); fields.put("aid", item.optString("alter_id", item.optString("alterId"))); }
        fields.put("type", value(transport, "type", item.optString("network")));
        fields.put("path", value(transport, "path", value(item.optJSONObject("ws-opts"), "path", value(item.optJSONObject("xhttp-opts"), "path", ""))));
        fields.put("host", value(object(transport, "headers"), "Host",
                value(object(item.optJSONObject("ws-opts"), "headers"), "Host", value(transport, "host", ""))));
        fields.put("serviceName", value(transport, "service_name", value(item.optJSONObject("grpc-opts"), "grpc-service-name", "")));
        fields.put("obfs", value(obfs, "type", obfs == null ? item.optString("obfs") : ""));
        fields.put("obfs-password", value(obfs, "password", item.optString("obfs-password")));
        // Hysteria2 certificate pin: hysteria/v2rayN "pinSHA256", mihomo "fingerprint" (hex), sing-box
        // 1.15 "certificate_sha256" (base64). sing-box "certificate_public_key_sha256" is kept as is.
        String pin = item.optString("pinSHA256", item.optString("pin-sha256",
                kind.equals("hysteria2") ? item.optString("fingerprint") : ""));
        JSONArray certificateHashes = tls == null ? null : tls.optJSONArray("certificate_sha256");
        for (int i = 0; certificateHashes != null && i < certificateHashes.length(); i++) {
            pin = pin.isEmpty() ? certificateHashes.optString(i) : pin + "," + certificateHashes.optString(i);
        }
        fields.put("pinSHA256", pin);
        JSONArray keyHashes = tls == null ? null : tls.optJSONArray("certificate_public_key_sha256");
        if (keyHashes != null) fields.put("publicKeySHA256", keyHashes.join(",").replace("\"", ""));
        JSONArray ports = item.optJSONArray("server_ports");
        if (ports != null && ports.length() > 0) {
            var ranges = new java.util.StringJoiner(",");
            for (int i = 0; i < ports.length(); i++) ranges.add(ports.optString(i));
            fields.put("mport", ranges.toString());
        } else {
            fields.put("mport", item.optString("ports"));
        }
        fields.put("up", item.optString("up_mbps", item.optString("up")));
        fields.put("down", item.optString("down_mbps", item.optString("down")));
        String server = item.optString("server");
        int port = item.optInt("server_port", item.optInt("port", 443));
        String credential = switch (kind) {
            case "vless", "vmess" -> item.optString("uuid");
            case "tuic" -> item.optString("uuid") + ":" + item.optString("password");
            case "naive", "trusttunnel" -> item.optString("username") + ":" + item.optString("password");
            case "shadowsocks" -> item.optString("method", item.optString("cipher")) + ":" + item.optString("password");
            case "wireguard" -> item.optString("private_key", item.optString("private-key"));
            default -> item.optString("password");
        };
        if (kind.equals("wireguard")) {
            JSONArray peers = item.optJSONArray("peers"), address = item.optJSONArray("address");
            JSONObject peer = peers == null ? null : peers.optJSONObject(0);
            if (peer != null) {
                server = peer.optString("address", server);
                port = peer.optInt("port", port);
                fields.put("public_key", peer.optString("public_key"));
                fields.put("pre_shared_key", peer.optString("pre_shared_key"));
                fields.put("keepalive", peer.optString("persistent_keepalive_interval"));
                JSONArray reserved = peer.optJSONArray("reserved");
                if (reserved != null) fields.put("reserved", reserved.join(","));
            }
            if (address == null) address = item.optJSONArray("local_address");
            JSONObject amnezia = item.optJSONObject("amnezia-wg-option");
            if (amnezia != null) for (var names = amnezia.keys(); names.hasNext(); ) { String name = names.next(); fields.put(name, amnezia.optString(name)); }
            fields.put("address", address != null ? address.join(",").replace("\"", "").replace("\\", "") : item.optString("ip") + "," + item.optString("ipv6"));
        }
        return node(kind, item.optString("tag", item.optString("name")), server, port, credential, fields);
    }

    private static Node node(String kind, String label, String host, int port, String credential,
                             Map<String, String> fields) throws JSONException, Skip {
        host = host.replaceFirst("^\\[", "").replaceFirst("\\]$", "");
        if (!host.matches("[A-Za-z0-9.:%_-]{1,253}") || port < 1 || port > 65535
                || credential.isEmpty() || credential.length() > 4096) throw new Skip(Reason.INVALID);
        String clean = label.replaceAll("[\\p{Cc}\\p{Cf}]", "").trim();
        String name = clean.isEmpty() ? host : clean.substring(0, Math.min(100, clean.length()));
        if (kind.equals("wireguard")) {
            JSONObject tunnel = VpnShare.wireguard(host, port, credential, fields);
            if (tunnel == null) throw new Skip(Reason.INVALID);
            return new Node(name, tunnel);
        }
        JSONObject output = json("type", kind, "server", host, "server_port", port);
        String security = get(fields, "security");
        boolean hy = kind.equals("hysteria2");
        // Always TLS inside: the link does not have to say so.
        boolean always = hy || Arrays.asList("trojan", "tuic", "anytls", "naive", "trusttunnel").contains(kind);
        int half = credential.indexOf(':');
        String left = half < 0 ? credential : credential.substring(0, half), right = half < 0 ? "" : credential.substring(half + 1);
        if (kind.equals("shadowsocks")) {
            left = left.toLowerCase(java.util.Locale.ROOT).replace("chacha20-poly1305", "chacha20-ietf-poly1305").replace("ietf-ietf", "ietf");
            if (!VpnShare.METHODS.contains(left) || right.isEmpty() && !left.equals("none")) throw new Skip(Reason.SECURITY);
            output.put("method", left).put("password", right);
            String plugin = get(fields, "plugin");
            if (!plugin.isEmpty()) {
                String[] parts = plugin.split(";", 2);
                String called = parts[0].equals("simple-obfs") || parts[0].equals("obfs") ? "obfs-local" : parts[0];
                if (!Arrays.asList("obfs-local", "v2ray-plugin").contains(called)) throw new Skip(Reason.OBFS);
                output.put("plugin", called).put("plugin_opts", parts.length > 1 ? parts[1] : get(fields, "plugin_opts"));
            }
            return new Node(name, output);
        }
        if (kind.equals("tuic")) {
            if (!uuid(left)) throw new Skip(Reason.INVALID);
            output.put("uuid", left).put("password", right);
            String control = VpnShare.first(fields, "congestion_control", "congestion_controller");
            if (Arrays.asList("cubic", "new_reno", "bbr").contains(control)) output.put("congestion_control", control);
            if (get(fields, "udp_relay_mode").equals("quic")) output.put("udp_relay_mode", "quic");
        } else if (kind.equals("anytls")) {
            output.put("password", credential);
        } else if (kind.equals("naive") || kind.equals("trusttunnel")) {
            if (left.isEmpty() || right.isEmpty()) throw new Skip(Reason.INVALID);
            output.put("username", left).put("password", right);
            if (get(fields, "quic").equals("true")) output.put("quic", true);
        } else if (hy) {
            output.put("password", credential);
            String obfs = get(fields, "obfs");
            if (!obfs.isEmpty()) {
                String password = get(fields, "obfs-password");
                if (!Arrays.asList("salamander", "gecko").contains(obfs) || password.isEmpty()) throw new Skip(Reason.OBFS);
                output.put("obfs", json("type", obfs, "password", password));
            }
            for (String rate : Arrays.asList("up", "down")) {
                Long number = positive(get(fields, rate));
                if (number != null && number > 0 && number <= Integer.MAX_VALUE) output.put(rate + "_mbps", number);
            }
            String mport = get(fields, "mport");
            if (!mport.isEmpty()) {
                JSONArray ranges = new JSONArray();
                for (String range : mport.split(",")) {
                    String[] ends = range.split("[:-]", -1);
                    Long first = positive(ends[0]);
                    Long last = ends.length == 2 ? positive(ends[1]) : first;
                    if (ends.length > 2 || first == null || last == null || first < 1 || last > 65535 || last < first) {
                        throw new Skip(Reason.INVALID);
                    }
                    ranges.put(first + ":" + last);
                }
                if (ranges.length() == 0) throw new Skip(Reason.INVALID);
                output.remove("server_port");
                output.put("server_ports", ranges);
                output.put("hop_interval", "30s");
            }
        } else {
            if (!Arrays.asList("", "none", "tls", "reality").contains(security)) throw new Skip(Reason.SECURITY);
            if (kind.equals("trojan")) output.put("password", credential);
            else {
                if (!uuid(credential)) throw new Skip(Reason.INVALID);
                output.put("uuid", credential);
            }
            if (kind.equals("vmess")) {
                String cipher = get(fields, "scy");
                output.put("security", Arrays.asList("none", "zero", "aes-128-gcm", "chacha20-poly1305").contains(cipher) ? cipher : "auto");
                Long old = positive(get(fields, "aid"));
                if (old != null && old > 0 && old < 65536) output.put("alter_id", old);
            }
            String layer = get(fields, "encryption");
            if (kind.equals("vless") && !Arrays.asList("", "none").contains(layer)) {
                // The post-quantum layer of Xray inside VLESS.
                if (!layer.matches("mlkem768x25519plus\\.(native|xorpub|random)\\.(0rtt|1rtt)\\.[A-Za-z0-9_.-]{20,6000}")) throw new Skip(Reason.SECURITY);
                output.put("encryption", layer);
            }
            // UDP in one stream, as Xray and NekoBox do: calls and games pass where plain VLESS UDP does not.
            if (!kind.equals("trojan")) output.put("packet_encoding", "xudp");
            String transport = get(fields, "type");
            if (Arrays.asList("", "none", "raw").contains(transport)) transport = "tcp";
            if (transport.equals("splithttp")) transport = "xhttp";
            if (transport.equals("h2")) transport = "http";
            boolean head = transport.equals("tcp") && get(fields, "headerType").equals("http");
            if (head) {
                // The engine speaks HTTP/2 over TLS there, the server waits for HTTP/1.1.
                if (Arrays.asList("tls", "reality").contains(security)) throw new Skip(Reason.TRANSPORT);
                transport = "http";
            }
            if (!Arrays.asList("tcp", "ws", "grpc", "http", "httpupgrade", "quic", "xhttp").contains(transport)) {
                throw new Skip(Reason.TRANSPORT);
            }
            String flow = get(fields, "flow");
            if (!flow.isEmpty()) {
                // "-udp443" of Xray only lets UDP 443 through, which happens here anyway.
                flow = flow.replace("-udp443", "");
                boolean inside = output.has("encryption");
                if (!kind.equals("vless") || !flow.equals("xtls-rprx-vision") || !inside && (!transport.equals("tcp")
                        || !Arrays.asList("tls", "reality").contains(security))) throw new Skip(Reason.FLOW);
                output.put("flow", flow);
            }
            if (!transport.equals("tcp")) {
                JSONObject options = json("type", transport);
                if (transport.equals("xhttp")) {
                    options = VpnShare.xhttp(get(fields, "host"), get(fields, "path"), get(fields, "mode"), get(fields, "extra"));
                } else if (transport.equals("grpc")) {
                    // A server that offers "multi" listens to the plain one as well.
                    options.put("service_name", get(fields, "serviceName"));
                } else if (Arrays.asList("ws", "http", "httpupgrade").contains(transport)) {
                    String path = head ? get(fields, "path").split(",")[0] : get(fields, "path");
                    if (head) options.put("method", "GET");
                    int early = transport.equals("ws") ? path.indexOf("?ed=") : -1;
                    if (early >= 0) {
                        // Early data of Xray lives in the path; the engine has its own fields for it.
                        Long bytes = positive(path.substring(early + 4).split("&")[0]);
                        path = path.substring(0, early);
                        if (bytes != null && bytes > 0 && bytes <= 8192) options.put("max_early_data", bytes).put("early_data_header_name", "Sec-WebSocket-Protocol");
                    }
                    if (!path.isEmpty()) options.put("path", path);
                    String header = get(fields, "host");
                    if (!header.isEmpty()) {
                        switch (transport) {
                            case "ws": options.put("headers", json("Host", header)); break;
                            case "http": options.put("host", new JSONArray(Arrays.asList(header.split(",")))); break;
                            default: options.put("host", header);
                        }
                    }
                }
                output.put("transport", options);
            }
        }
        if (always || security.equals("tls") || security.equals("reality")) {
            String sni = VpnShare.first(fields, "sni", "peer");
            JSONObject tls = json("enabled", true, "server_name", sni.isEmpty() ? host : sni);
            boolean quic = hy || kind.equals("tuic") || output.optBoolean("quic");
            String carrier = output.optJSONObject("transport") == null ? "" : output.optJSONObject("transport").optString("type");
            List<String> alpn = VpnShare.list(get(fields, "alpn"));
            if (quic && !kind.equals("naive")) tls.put("alpn", new JSONArray(Arrays.asList("h3")));
            // WebSocket and HTTPUpgrade live only in HTTP/1.1, a list with h2 from the link breaks them.
            else if (!alpn.isEmpty() && !kind.equals("naive") && !Arrays.asList("ws", "httpupgrade").contains(carrier)) tls.put("alpn", new JSONArray(alpn));
            JSONArray pins = certificatePins(pinField(fields));
            JSONArray keyPins = hy ? keyPins(get(fields, "publicKeySHA256")) : null;
            if (pins != null || keyPins != null) {
                // Pinned server (usually a self-signed certificate): the pin replaces CA verification,
                // a certificate that does not match is refused. "insecure" is not needed then.
                if (pins != null) tls.put("certificate_sha256", pins);
                if (keyPins != null) tls.put("certificate_public_key_sha256", keyPins);
            } else if (!security.equals("reality") && Arrays.asList("1", "true").contains(VpnShare.first(fields, "insecure", "allowinsecure", "allow_insecure", "skip-cert-verify"))) tls.put("insecure", true);
            String fingerprint = get(fields, "fp");
            // A Go program is recognised by its first packet, a browser is not. HTTP/3 has a look of its own.
            boolean webby = quic || kind.equals("naive") || alpn.size() == 1 && alpn.get(0).equals("h3");
            if (fingerprint.isEmpty() || !FINGERPRINTS.contains(fingerprint)) fingerprint = "chrome";
            if (security.equals("reality")) {
                String key = get(fields, "pbk");
                if (key.isEmpty() || !get(fields, "sid").matches("([0-9a-fA-F]{2}){0,8}")) throw new Skip(Reason.SECURITY);
                tls.put("reality", json("enabled", true, "public_key", key, "short_id", get(fields, "sid")));
                // New Xray servers turn away the looks without the post-quantum key: Edge, iOS, Android, 360, QQ.
                if (!Arrays.asList("firefox", "safari", "random", "randomized", "chrome").contains(fingerprint)) fingerprint = "chrome";
                webby = false;
            }
            if (!webby) tls.put("utls", json("enabled", true, "fingerprint", fingerprint));
            output.put("tls", tls);
        }
        return new Node(name, output);
    }

    private static final List<String> FINGERPRINTS = Arrays.asList("chrome", "firefox", "edge", "safari", "360", "qq", "ios", "android", "random", "randomized");
    private static boolean uuid(String value) { return value.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"); }

    private static String pinField(Map<String, String> fields) {
        for (String key : Arrays.asList("pinSHA256", "pinsha256", "pin-sha256", "pin_sha256", "pcs")) {
            String value = get(fields, key);
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    /**
     * Hysteria2 pinSHA256 is the SHA-256 of the whole DER certificate (hex, colons allowed), the value
     * sing-box takes as tls.certificate_sha256 in base64 (bundled core: backport from 1.15, see
     * scripts/sing-box-certificate-sha256.py). Several pins may be separated by commas.
     */
    private static JSONArray certificatePins(String input) throws Skip {
        if (input == null || input.isBlank()) return null;
        JSONArray result = new JSONArray();
        for (String part : input.split(",")) {
            String value = part.trim();
            String hex = value.replaceAll("[:\\s-]", "").toLowerCase(java.util.Locale.ROOT);
            byte[] hash = null;
            if (hex.matches("[0-9a-f]{64}")) {
                hash = new byte[32];
                for (int i = 0; i < 32; i++) hash[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            } else if (value.matches("[A-Za-z0-9+/]{43}=")) {
                ByteString decoded = ByteString.decodeBase64(value);
                if (decoded != null && decoded.size() == 32) hash = decoded.toByteArray();
            }
            if (hash == null) throw new Skip(Reason.PINNED_CERT);
            result.put(ByteString.of(hash).base64());
        }
        return result;
    }

    private static JSONArray keyPins(String input) throws Skip {
        if (input == null || input.isBlank()) return null;
        JSONArray result = new JSONArray();
        for (String part : input.split(",")) {
            ByteString decoded = ByteString.decodeBase64(part.trim());
            if (decoded == null || decoded.size() != 32) throw new Skip(Reason.PINNED_CERT);
            result.put(decoded.base64());
        }
        return result;
    }

    static Quota readQuota(String input) {
        Map<String, Long> values = new HashMap<>();
        if (input != null) for (String part : input.split(";")) {
            String[] sides = part.split("=", 2);
            if (sides.length == 2) values.put(sides[0].trim(), positive(sides[1].trim()));
        }
        Long expire = values.get("expire");
        return new Quota(values.get("upload"), values.get("download"), values.get("total"),
                expire != null && expire != 0 ? expire : null);
    }

    private static Long positive(String value) {
        if (!value.matches("[0-9]{1,19}")) return null;
        try { return Long.valueOf(value); } catch (NumberFormatException e) { return null; }
    }

    private static JSONObject object(JSONObject parent, String key) {
        return parent == null ? null : parent.optJSONObject(key);
    }

    private static String value(JSONObject parent, String key, String fallback) {
        return parent == null ? fallback : parent.optString(key, fallback);
    }

    private static String get(Map<String, String> map, String key) {
        return map.getOrDefault(key, "");
    }

    private static String normalize(String kind) {
        return switch (kind) {
            case "vless", "vmess", "trojan", "tuic", "anytls", "naive", "trusttunnel" -> kind;
            case "hy2", "hysteria2" -> "hysteria2";
            case "ss", "shadowsocks" -> "shadowsocks";
            case "naive+https", "naive+quic" -> "naive";
            case "wg", "wireguard", "awg", "amneziawg" -> "wireguard";
            default -> null;
        };
    }

    static JSONObject json(Object... pairs) throws JSONException {
        JSONObject result = new JSONObject();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }
}
