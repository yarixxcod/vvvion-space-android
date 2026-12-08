package space.vvvion.shell.vpn;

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
        Skip(Reason reason) {
            super(null, null, false, false);
            this.reason = reason;
        }
    }

    /** Server protocols that are reported as unsupported; service outbounds such as direct or dns are ignored. */
    private static final List<String> OTHER_PROTOCOLS = Arrays.asList("vmess", "trojan", "ss", "shadowsocks",
            "shadowsocksr", "ssr", "tuic", "hysteria", "hy", "wireguard", "wg", "socks", "socks5", "http", "https",
            "anytls", "shadowtls", "naive", "mieru", "ssh", "juicity", "snell");

    static boolean validUrl(String url) {
        return url != null && url.matches("https://vvvion\\.space/api/vpn/[A-Za-z0-9_-]{20,80}");
    }

    static VpnProfile fetch(String url, okhttp3.Call[] active) throws IOException, JSONException {
        if (!validUrl(url)) throw new IOException("Invalid subscription URL");
        Request request = new Request.Builder().url(url)
                .header("User-Agent", "VVVionAndroid/3.1.0").build();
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
        if (nodes.size() + skipped.size() > MAX_NODES) throw new JSONException("Too many nodes");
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
            skip(skipped, label, e.reason, kind);
            return null;
        }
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
        fields.put("type", value(transport, "type", item.optString("network")));
        fields.put("path", value(transport, "path", value(item.optJSONObject("ws-opts"), "path", "")));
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
        String credential = kind.equals("vless") ? item.optString("uuid") : item.optString("password");
        return node(kind, item.optString("tag", item.optString("name")), item.optString("server"),
                item.optInt("server_port", item.optInt("port", 443)), credential, fields);
    }

    private static Node node(String kind, String label, String host, int port, String credential,
                             Map<String, String> fields) throws JSONException, Skip {
        host = host.replaceFirst("^\\[", "").replaceFirst("\\]$", "");
        if (!host.matches("[A-Za-z0-9.:%_-]{1,253}") || port < 1 || port > 65535
                || credential.isEmpty() || credential.length() > 4096) throw new Skip(Reason.INVALID);
        JSONObject output = json("type", kind, "server", host, "server_port", port);
        String security = get(fields, "security");
        boolean hy = kind.equals("hysteria2");
        if (hy) {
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
            if (!credential.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw new Skip(Reason.INVALID);
            if (!Arrays.asList("", "none").contains(get(fields, "encryption"))
                    || !Arrays.asList("", "none", "tls", "reality").contains(security)) throw new Skip(Reason.SECURITY);
            output.put("uuid", credential);
            String transport = get(fields, "type");
            if (transport.isEmpty() || transport.equals("none")) transport = "tcp";
            if (transport.equals("tcp") && get(fields, "headerType").equals("http")) transport = "http";
            if (!Arrays.asList("tcp", "ws", "grpc", "http", "httpupgrade", "quic").contains(transport)) {
                throw new Skip(Reason.TRANSPORT);
            }
            String flow = get(fields, "flow");
            if (!flow.isEmpty()) {
                if (!flow.equals("xtls-rprx-vision") || !transport.equals("tcp")
                        || !Arrays.asList("tls", "reality").contains(security)) throw new Skip(Reason.FLOW);
                output.put("flow", flow);
            }
            if (!transport.equals("tcp")) {
                JSONObject options = json("type", transport);
                if (transport.equals("grpc")) {
                    if (get(fields, "mode").equals("multi")) throw new Skip(Reason.TRANSPORT);
                    options.put("service_name", get(fields, "serviceName"));
                } else if (Arrays.asList("ws", "http", "httpupgrade").contains(transport)) {
                    String path = get(fields, "path");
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
        if (hy || security.equals("tls") || security.equals("reality")) {
            String sni = get(fields, "sni");
            JSONObject tls = json("enabled", true, "server_name", sni.isEmpty() ? host : sni);
            if (hy) tls.put("alpn", new JSONArray(Arrays.asList("h3")));
            JSONArray pins = hy ? certificatePins(pinField(fields)) : null;
            JSONArray keyPins = hy ? keyPins(get(fields, "publicKeySHA256")) : null;
            if (pins != null || keyPins != null) {
                // Pinned server (usually a self-signed certificate): the pin replaces CA verification,
                // a certificate that does not match is refused. "insecure" is not needed then.
                if (pins != null) tls.put("certificate_sha256", pins);
                if (keyPins != null) tls.put("certificate_public_key_sha256", keyPins);
            } else if (Arrays.asList("1", "true").contains(get(fields, "insecure"))
                    || get(fields, "allowInsecure").equals("1")) tls.put("insecure", true);
            String fingerprint = get(fields, "fp");
            if (security.equals("reality")) {
                String key = get(fields, "pbk");
                if (key.isEmpty()) throw new Skip(Reason.SECURITY);
                tls.put("reality", json("enabled", true, "public_key", key, "short_id", get(fields, "sid")));
                if (fingerprint.isEmpty()) fingerprint = "chrome";
            }
            if (!hy && !fingerprint.isEmpty()) tls.put("utls", json("enabled", true, "fingerprint", fingerprint));
            output.put("tls", tls);
        }
        String clean = label.replaceAll("[\\p{Cc}\\p{Cf}]", "").trim();
        return new Node(clean.isEmpty() ? host : clean.substring(0, Math.min(100, clean.length())), output);
    }

    private static String pinField(Map<String, String> fields) {
        for (String key : Arrays.asList("pinSHA256", "pinsha256", "pin-sha256", "pin_sha256")) {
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
        if ("vless".equals(kind)) return "vless";
        return "hy2".equals(kind) || "hysteria2".equals(kind) ? "hysteria2" : null;
    }

    static JSONObject json(Object... pairs) throws JSONException {
        JSONObject result = new JSONObject();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }
}
