package space.vvvion.app.vpn;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import okio.ByteString;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static space.vvvion.app.vpn.VpnProfile.json;

/** How the formats of other programs are called in the engine: the fields of XHTTP, AmneziaWG and the links in base64. */
final class VpnShare {
    private VpnShare() { }

    static final List<String> METHODS = Arrays.asList("none", "aes-128-gcm", "aes-192-gcm", "aes-256-gcm", "chacha20-ietf-poly1305",
            "xchacha20-ietf-poly1305", "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305",
            "aes-128-ctr", "aes-192-ctr", "aes-256-ctr", "aes-128-cfb", "aes-192-cfb", "aes-256-cfb", "rc4-md5", "chacha20-ietf", "xchacha20");

    /** Xray writes camelCase in "extra", the engine takes snake_case. */
    private static final Map<String, String> XHTTP = new LinkedHashMap<>();
    static {
        for (String pair : ("xPaddingBytes:x_padding_bytes noGRPCHeader:no_grpc_header sessionPlacement:session_placement sessionIDPlacement:session_placement "
                + "sessionKey:session_key sessionIDKey:session_key seqPlacement:seq_placement seqKey:seq_key sessionIDTable:session_table sessionIDLength:session_length "
                + "uplinkDataPlacement:uplink_data_placement uplinkDataKey:uplink_data_key uplinkChunkSize:uplink_chunk_size uplinkHTTPMethod:uplink_http_method "
                + "xPaddingObfsMode:x_padding_obfs_mode xPaddingKey:x_padding_key xPaddingHeader:x_padding_header xPaddingPlacement:x_padding_placement "
                + "xPaddingMethod:x_padding_method scMaxEachPostBytes:sc_max_each_post_bytes scMinPostsIntervalMs:sc_min_posts_interval_ms").split(" ")) {
            String[] sides = pair.split(":");
            XHTTP.put(sides[0], sides[1]);
        }
    }
    private static final List<String> SWITCHES = Arrays.asList("no_grpc_header", "x_padding_obfs_mode");
    private static final String[] XMUX = {"maxConcurrency:max_concurrency", "maxConnections:max_connections", "cMaxReuseTimes:c_max_reuse_times",
            "hMaxRequestTimes:h_max_request_times", "hMaxReusableSecs:h_max_reusable_secs"};

    /** "100-1000", 100 or {"from":100,"to":1000}: the engine knows only the first two, as text. */
    static String range(Object value) {
        if (value instanceof JSONObject ends) return ends.optLong("from") + "-" + ends.optLong("to");
        return value == null || value == JSONObject.NULL ? "" : String.valueOf(value);
    }

    /** The transport of XHTTP from the parameters of a link and its "extra". */
    static JSONObject xhttp(String host, String path, String mode, String extra) throws JSONException {
        JSONObject more = null;
        if (!extra.isEmpty()) try { more = new JSONObject(extra); } catch (JSONException broken) { more = null; }
        JSONObject output = json("type", "xhttp");
        if (more != null) {
            if (host.isEmpty()) host = more.optString("host");
            if (path.isEmpty()) path = more.optString("path");
            if (mode.isEmpty()) mode = more.optString("mode");
        }
        if (!host.isEmpty()) output.put("host", host);
        output.put("path", path.isEmpty() ? "/" : path);
        if (Arrays.asList("packet-up", "stream-up", "stream-one").contains(mode)) output.put("mode", mode);
        if (more == null) return output;
        JSONObject headers = more.optJSONObject("headers"), kept = new JSONObject();
        if (headers != null) for (Iterator<String> names = headers.keys(); names.hasNext(); ) {
            String name = names.next();
            if (!name.equalsIgnoreCase("host") && name.matches("[A-Za-z0-9-]{1,64}")) kept.put(name, headers.optString(name));
        }
        if (kept.length() > 0) output.put("headers", kept);
        for (Map.Entry<String, String> field : XHTTP.entrySet()) {
            Object value = more.has(field.getKey()) ? more.opt(field.getKey()) : more.opt(field.getValue());
            String text = range(value);
            if (text.isEmpty()) continue;
            if (SWITCHES.contains(field.getValue())) { if (text.equals("true")) output.put(field.getValue(), true); }
            else output.put(field.getValue(), text);
        }
        JSONObject pool = more.optJSONObject("xmux");
        if (pool != null) {
            JSONObject mux = new JSONObject();
            for (String pair : XMUX) {
                String[] sides = pair.split(":");
                String text = range(pool.has(sides[0]) ? pool.opt(sides[0]) : pool.opt(sides[1]));
                if (!text.isEmpty() && !text.equals("0") && !text.equals("0-0")) mux.put(sides[1], text);
            }
            // Xray refuses both at once; the first one means more.
            if (mux.has("max_concurrency")) mux.remove("max_connections");
            long keep = pool.optLong("hKeepAlivePeriod", pool.optLong("h_keep_alive_period"));
            if (keep != 0) mux.put("h_keep_alive_period", keep);
            if (mux.length() > 0) output.put("xmux", mux);
        }
        return output;
    }

    static String base64(String value) {
        ByteString decoded = ByteString.decodeBase64(value.replaceAll("\\s", ""));
        return decoded == null ? "" : decoded.utf8();
    }

    /** vmess:// carries a JSON in base64; here its fields get the names of the other links. */
    static Map<String, String> vmess(JSONObject item) {
        Map<String, String> fields = new LinkedHashMap<>();
        String net = item.optString("net", "tcp"), head = item.optString("type");
        fields.put("type", net);
        fields.put("headerType", "tcp".equals(net) || "raw".equals(net) ? head : "");
        fields.put("mode", "xhttp".equals(net) || "splithttp".equals(net) ? head : "");
        fields.put("host", item.optString("host"));
        fields.put("path", item.optString("path"));
        if ("grpc".equals(net)) fields.put("serviceName", item.optString("path"));
        fields.put("security", item.optString("tls"));
        for (String same : new String[]{"sni", "alpn", "fp", "pbk", "sid", "extra"}) fields.put(same, item.optString(same));
        fields.put("insecure", item.optString("insecure", item.optString("allowInsecure")));
        fields.put("scy", item.optString("scy"));
        fields.put("aid", item.optString("aid"));
        return fields;
    }

    private static final String[] NUMBERS = {"jc", "jmin", "jmax", "s1", "s2", "s3", "s4"};
    private static final String[] TEXTS = {"h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5", "id", "ip", "ib", "header_protection_key"};

    /** WireGuard and AmneziaWG: one peer, all traffic. Returns null when a key is wrong. */
    static JSONObject wireguard(String host, int port, String key, Map<String, String> fields) throws JSONException {
        String peer = first(fields, "publickey", "public_key", "peer_public_key"), shared = first(fields, "presharedkey", "pre_shared_key", "psk");
        if (!key(key) || !key(peer) || !shared.isEmpty() && !key(shared)) return null;
        JSONArray address = new JSONArray();
        for (String one : first(fields, "address", "local_address", "ip_address").split(",")) {
            String clean = one.trim();
            if (clean.matches("[0-9.]{7,15}(/\\d{1,2})?")) address.put(clean.contains("/") ? clean : clean + "/32");
            else if (clean.matches("[0-9A-Fa-f:]{2,39}(/\\d{1,3})?")) address.put(clean.contains("/") ? clean : clean + "/128");
        }
        if (address.length() == 0) return null;
        JSONObject side = json("address", host, "port", port, "public_key", peer, "allowed_ips", new JSONArray(Arrays.asList("0.0.0.0/0", "::/0")));
        if (!shared.isEmpty()) side.put("pre_shared_key", shared);
        String keep = first(fields, "keepalive", "persistentkeepalive", "persistent_keepalive_interval");
        if (keep.matches("\\d{1,5}(-\\d{1,5})?")) side.put("persistent_keepalive_interval", keep.contains("-") ? keep : (Object) Integer.valueOf(keep));
        String reserved = first(fields, "reserved");
        if (reserved.matches("\\d{1,3},\\d{1,3},\\d{1,3}")) {
            JSONArray bytes = new JSONArray();
            for (String one : reserved.split(",")) bytes.put(Math.min(255, Integer.parseInt(one)));
            side.put("reserved", bytes);
        }
        JSONObject output = json("type", "wireguard", "address", address, "private_key", key, "peers", new JSONArray(List.of(side)));
        boolean masked = false;
        for (String name : NUMBERS) { String value = first(fields, name); if (value.matches("\\d{1,9}")) { output.put(name, Long.parseLong(value)); masked = true; } }
        for (String name : TEXTS) { String value = first(fields, name); if (!value.isEmpty() && value.length() < 16_000) { output.put(name, value); masked = true; } }
        String mtu = first(fields, "mtu");
        output.put("mtu", mtu.matches("\\d{3,4}") ? Math.max(1280, Math.min(1500, Integer.parseInt(mtu))) : masked ? 1280 : 1408);
        return output;
    }

    private static boolean key(String value) { ByteString bytes = ByteString.decodeBase64(value); return bytes != null && bytes.size() == 32; }

    /** A field in any letter case and under any of its names. */
    static String first(Map<String, String> fields, String... names) {
        for (String name : names) for (Map.Entry<String, String> one : fields.entrySet())
            if (one.getKey().toLowerCase(Locale.ROOT).equals(name) && !one.getValue().isEmpty()) return one.getValue();
        return "";
    }

    static List<String> list(String value) {
        List<String> found = new ArrayList<>();
        for (String one : value.split(",")) if (!one.trim().isEmpty()) found.add(one.trim());
        return found;
    }
}
