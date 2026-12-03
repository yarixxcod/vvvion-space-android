package space.vvvion.app;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict subset used by the local chat prototype. Never interpret HTML or unsupported rich content. */
final class NativeChatMarkdown {
    static final int MAX_TEXT = 24_000;
    enum Kind { PARAGRAPH, HEADING, LIST, CODE }
    enum Format { BOLD, EMPHASIS, MONOSPACE, LINK }

    record Span(int start, int end, Format type, String target) {}
    record Block(Kind kind, String text, List<Span> spans) {}
    record Document(List<Block> blocks, boolean needsWeb) {}

    private static final Pattern HEADING = Pattern.compile("^#{1,6}[ \\t]+(.+)$");
    private static final Pattern ITEM = Pattern.compile("^(?:([-+*])|(\\d{1,8}[.)]))[ \\t]+(.+)$");
    private static final Pattern LINK = Pattern.compile("\\[([^\\[\\]\\r\\n]+)]\\(([^\\s()]+)\\)");
    private static final Pattern INLINE = Pattern.compile(
            "\u0060([^\u0060\\r\\n]+)\u0060|\\*\\*([^*\\r\\n]+)\\*\\*|__([^_\\r\\n]+)__|"
            + "(?<!\\*)\\*([^*\\r\\n]+)\\*(?!\\*)|(?<!\\w)_([^_\\r\\n]+)_(?!\\w)|"
            + LINK.pattern());
    private static final Pattern RICH = Pattern.compile(
            "(?:!\\[[^\\]]*\\]\\(|\\\\[\\[(]|\\$\\$|(?<![\\p{L}\\p{N}])\\$[^\\s$][^$\\r\\n]*\\$(?![\\p{L}\\p{N}])|"
            + "</?[a-z][^>]*>|\\[\\[(?:artifact|file|sticker)[^\\]]*\\]\\]|(?:^|\\s)(?:graph|flowchart)\\s+(?:TD|TB|LR|RL|BT)\\b)",
            Pattern.CASE_INSENSITIVE);

    private NativeChatMarkdown() {}

    static Document parse(String input, boolean complete) {
        if (input == null || input.length() > MAX_TEXT) return unsupported();
        List<Block> blocks = new ArrayList<>();
        String[] lines = input.split("\\r\\n|\\n|\\r", -1);
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;

            if (trimmed.startsWith("\u0060\u0060\u0060") || trimmed.startsWith("~~~")) {
                char marker = trimmed.charAt(0);
                int fence = 0;
                while (fence < trimmed.length() && trimmed.charAt(fence) == marker) fence++;
                String language = trimmed.substring(fence).trim().toLowerCase(Locale.ROOT);
                if (language.matches("(?:mermaid|plantuml|graphviz|dot|d2|vega(?:-lite)?|html|jsx|tsx|svg|artifact)(?:\\s.*)?"))
                    return unsupported();
                StringBuilder code = new StringBuilder();
                boolean closed = false;
                boolean firstCodeLine = true;
                while (++index < lines.length) {
                    String ending = lines[index].trim();
                    if (ending.length() >= fence && all(ending, marker)) { closed = true; break; }
                    if (!firstCodeLine) code.append('\n');
                    firstCodeLine = false;
                    code.append(lines[index]);
                }
                if (!closed && complete) return unsupported();
                blocks.add(new Block(Kind.CODE, code.toString(), Collections.emptyList()));
                continue;
            }

            String textWithoutCode = line.replaceAll("\u0060[^\u0060\\r\\n]+\u0060", "");
            if (RICH.matcher(textWithoutCode).find()) return unsupported();
            if (index + 1 < lines.length && line.indexOf('|') >= 0 && lines[index + 1].contains("|")
                    && lines[index + 1].trim().matches("\\|?[ \\t]*:?-{3,}:?(?:[ \\t]*\\|[ \\t]*:?-{3,}:?)+[ \\t]*\\|?"))
                return unsupported();
            Matcher heading = HEADING.matcher(trimmed);
            Matcher item = ITEM.matcher(trimmed);
            if (heading.matches()) blocks.add(inline(Kind.HEADING, heading.group(1)));
            else if (item.matches()) blocks.add(inline(Kind.LIST, (item.group(1) != null ? "•" : item.group(2)) + " " + item.group(3)));
            else if (trimmed.startsWith(">") || (complete && trimmed.matches("[-*_]{3,}"))) return unsupported();
            else blocks.add(inline(Kind.PARAGRAPH, line));
        }
        return new Document(Collections.unmodifiableList(blocks), false);
    }

    private static boolean all(String value, char target) {
        for (int i = 0; i < value.length(); i++) if (value.charAt(i) != target) return false;
        return true;
    }

    private static Document unsupported() {
        return new Document(Collections.emptyList(), true);
    }

    private static Block inline(Kind kind, String line) {
        Matcher matcher = INLINE.matcher(line);
        List<Span> spans = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        int offset = 0;
        while (matcher.find()) {
            text.append(line, offset, matcher.start());
            String target = null;
            Format format;
            String value;
            if (matcher.group(1) != null) { format = Format.MONOSPACE; value = matcher.group(1); }
            else if (matcher.group(2) != null || matcher.group(3) != null) {
                format = Format.BOLD;
                value = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
            } else if (matcher.group(4) != null || matcher.group(5) != null) {
                format = Format.EMPHASIS;
                value = matcher.group(4) != null ? matcher.group(4) : matcher.group(5);
            } else {
                format = Format.LINK;
                value = matcher.group(6);
                target = safeHttps(matcher.group(7)) ? matcher.group(7) : null;
            }
            int start = text.length();
            text.append(value);
            if (target != null || format != Format.LINK) spans.add(new Span(start, text.length(), format, target));
            offset = matcher.end();
        }
        text.append(line, offset, line.length());
        return new Block(kind, text.toString(), Collections.unmodifiableList(spans));
    }

    static boolean safeHttps(String target) {
        try {
            URI uri = new URI(target);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (Exception ignored) { return false; }
    }
}
