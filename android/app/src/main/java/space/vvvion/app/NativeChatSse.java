package space.vvvion.app;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;

/** Bounded parser for the site's normalized SSE envelope. Used only with local fixtures in this spike. */
final class NativeChatSse {
    enum Result { DONE, ERROR, NEEDS_WEB }
    interface Delta { void onText(String text) throws InterruptedException; }

    private static final int MAX_LINE = 32_768;
    private static final int MAX_CHARS = 98_304;

    private NativeChatSse() {}

    static Result consume(Reader source, Delta sink) throws IOException, InterruptedException {
        BufferedReader reader = new BufferedReader(source);
        String event = "message";
        StringBuilder data = new StringBuilder();
        int chars = 0;
        int deltaChars = 0;
        while (true) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            String line = reader.readLine();
            if (line == null) {
                Result pending = dispatch(event, data, sink, deltaChars);
                return pending == null ? Result.ERROR : pending;
            }
            chars += line.length() + 1;
            if (line.length() > MAX_LINE || chars > MAX_CHARS) return Result.NEEDS_WEB;
            if (line.isEmpty()) {
                if ("delta".equals(event)) {
                    String delta = text(data);
                    if (delta == null) return Result.ERROR;
                    if (delta.length() > NativeChatMarkdown.MAX_TEXT - deltaChars) return Result.NEEDS_WEB;
                    deltaChars += delta.length();
                    if (!delta.isEmpty()) sink.onText(delta);
                } else {
                    Result result = dispatch(event, data, sink, deltaChars);
                    if (result != null) return result;
                }
                event = "message";
                data.setLength(0);
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String value = line.substring(colon + 1);
            if (value.startsWith(" ")) value = value.substring(1);
            if (line.startsWith("event:")) event = value.trim();
            if (line.startsWith("data:")) {
                if (data.length() > 0) data.append('\n');
                data.append(value);
            }
        }
    }

    private static Result dispatch(String event, StringBuilder data, Delta sink, int deltaChars)
            throws InterruptedException {
        if (data.length() == 0) return "message".equals(event) ? null : Result.ERROR;
        if ("delta".equals(event)) {
            String text = text(data);
            if (text == null) return Result.ERROR;
            if (text.length() > NativeChatMarkdown.MAX_TEXT - deltaChars) return Result.NEEDS_WEB;
            if (!text.isEmpty()) sink.onText(text);
            return null;
        }
        try { new JSONObject(data.toString()); } catch (JSONException invalid) { return Result.ERROR; }
        return switch (event) {
            case "done" -> Result.DONE;
            case "error" -> Result.ERROR;
            case "image", "step", "sources", "memory" -> Result.NEEDS_WEB;
            case "reason", "meta", "limit", "usage", "message" -> null;
            default -> Result.NEEDS_WEB;
        };
    }

    private static String text(CharSequence data) {
        try {
            Object value = new JSONObject(data.toString()).opt("text");
            return value instanceof String ? (String) value : null;
        } catch (JSONException invalid) { return null; }
    }
}
