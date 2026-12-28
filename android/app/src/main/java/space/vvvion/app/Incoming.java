package space.vvvion.app;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.WebResourceResponse;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Text and files that came from another app («Поделиться», «Спросить VVVion») or from the camera shortcut, on their way into the
 * composer. Nothing is sent by itself: the person sees the draft and presses the button. Files are read only by the page of
 * vvvion.space through an address with a random key that lives a few minutes.
 */
final class Incoming {
    static final int MAX_FILES = 10, MAX_TEXT = 12_000;
    static final long MAX_BYTES = 50L * 1024 * 1024, TTL_MS = 5 * 60_000;
    private static final String PATH = "/__vv/incoming/";
    private static volatile Incoming active;

    static final class Item { Uri uri; String name, mime; }

    final String text;
    final List<Item> items = new ArrayList<>();
    boolean skipped;
    private final String key;
    private final long createdAt = System.currentTimeMillis();

    private Incoming(String text) {
        this.text = text == null ? "" : text.trim().length() > MAX_TEXT ? text.trim().substring(0, MAX_TEXT) : text.trim();
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        key = s.toString();
    }

    static boolean handles(String action) {
        return Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action) || Intent.ACTION_PROCESS_TEXT.equals(action);
    }

    /** Only content:// of other apps. A foreign app must not make this one read its own private files. */
    static boolean foreign(String scheme, String authority, String ownPackage) {
        return "content".equals(scheme) && authority != null && !authority.isEmpty()
            && !authority.equals(ownPackage) && !authority.startsWith(ownPackage + ".") && !authority.contains("@");
    }

    @SuppressWarnings("deprecation")
    static Incoming from(Context c, Intent i) {
        try {
            CharSequence text = i.getCharSequenceExtra(Intent.ACTION_PROCESS_TEXT.equals(i.getAction()) ? Intent.EXTRA_PROCESS_TEXT : Intent.EXTRA_TEXT);
            Incoming in = new Incoming(text == null ? "" : text.toString());
            List<Uri> uris = new ArrayList<>();
            if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
                List<Uri> many = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (many != null) uris.addAll(many);
            } else if (Intent.ACTION_SEND.equals(i.getAction())) {
                Uri one = i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (one != null) uris.add(one);
            }
            for (Uri u : uris) {
                if (in.items.size() >= MAX_FILES) break;
                if (u == null || !foreign(u.getScheme(), u.getAuthority(), c.getPackageName())) continue;
                in.add(c, u);
            }
            return in.empty() ? null : in;
        } catch (RuntimeException e) { return null; }
    }

    /** A photo taken by this app. */
    static Incoming photo(Context c, Uri own) {
        Incoming in = new Incoming("");
        in.add(c, own);
        return in.empty() ? null : in;
    }

    private void add(Context c, Uri u) {
        Item it = new Item();
        it.uri = u;
        ContentResolver r = c.getContentResolver();
        String mime = r.getType(u);
        it.mime = mime == null || mime.contains("*") ? "application/octet-stream" : mime;
        it.name = "";
        try (Cursor q = r.query(u, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (q != null && q.moveToFirst()) {
                it.name = q.isNull(0) ? "" : q.getString(0);
                if (!q.isNull(1) && q.getLong(1) > MAX_BYTES) { skipped = true; return; }
            }
        } catch (RuntimeException ignored) {}
        if (it.name.isEmpty()) {
            String ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(it.mime);
            it.name = "file-" + (items.size() + 1) + (ext == null ? "" : "." + ext);
        }
        items.add(it);
    }

    boolean empty() { return text.isEmpty() && items.isEmpty() && !skipped; }

    /** Makes the files readable for the page and returns what the page needs to know. */
    String publish() {
        active = this;
        JSONArray files = new JSONArray();
        try {
            for (int i = 0; i < items.size(); i++)
                files.put(new JSONObject().put("url", PATH + key + "/" + i).put("name", items.get(i).name).put("type", items.get(i).mime));
            return new JSONObject().put("text", text).put("files", files).toString();
        } catch (org.json.JSONException e) { return "{}"; }
    }

    static WebResourceResponse serve(Context c, String url) {
        String prefix = "https://vvvion.space" + PATH;
        if (!url.startsWith(prefix)) return null;
        Incoming in = active;
        try {
            String[] parts = url.substring(prefix.length()).split("/");
            if (in == null || parts.length != 2 || !in.key.equals(parts[0]) || System.currentTimeMillis() - in.createdAt > TTL_MS) return refused();
            Item it = in.items.get(Integer.parseInt(parts[1]));
            InputStream s = c.getContentResolver().openInputStream(it.uri);
            if (s == null) return refused();
            return new WebResourceResponse(it.mime, null, 200, "OK", Collections.singletonMap("Cache-Control", "no-store"), s);
        } catch (Exception e) { return refused(); }
    }

    private static WebResourceResponse refused() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", Collections.singletonMap("Cache-Control", "no-store"),
            new java.io.ByteArrayInputStream(new byte[0]));
    }
}
