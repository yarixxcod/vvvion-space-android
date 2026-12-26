package space.vvvion.app

import java.net.URI

internal sealed interface ChatBlock {
    data class Heading(val level: Int, val text: String) : ChatBlock
    data class Paragraph(val text: String) : ChatBlock
    data class Quote(val text: String) : ChatBlock
    data class Item(val marker: String, val text: String) : ChatBlock
    data class Code(val language: String, val text: String) : ChatBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : ChatBlock
    data class Unformatted(val text: String) : ChatBlock
    data object Rule : ChatBlock
}

private val mdFence = Regex("^[ ]{0,3}(`{3,}|~{3,})(.*)$")
private val mdHeading = Regex("^[ ]{0,3}(#{1,6})[ \\t]+(.+)$")
private val mdItem = Regex("^[ ]{0,3}([-+*]|[0-9]{1,6}[.)])[ \\t]+(.+)$")
private val mdAlignment = Regex("^:?-{3,}:?$")
private val mdImage = Regex("!\\[[^\\]\\n]*]\\([^\\n]*\\)")
private val mdHtml = Regex("</?[A-Za-z][A-Za-z0-9:-]*(?=[\\s/>])[^>]*>")
private val mdRule = Regex("^[ ]{0,3}([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$")

/** Deliberately a bounded, inert Markdown subset. Never interprets HTML or fetches URLs. */
internal fun parseChatMarkdown(raw: String): List<ChatBlock> {
    if (raw.isEmpty()) return emptyList()
    if (raw.length > 400_000 || raw.count { it == '\n' } > 12_000) return listOf(ChatBlock.Unformatted(raw))
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val out = mutableListOf<ChatBlock>()
    var cursor = 0

    fun cells(line: String): List<String> = line.trim().removePrefix("|").let {
        (if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it)
            .split(Regex("(?<!\\\\)\\|"), limit = 9).map { part -> part.trim().replace("\\|", "|") }
    }
    fun requiresWeb(line: String): Boolean =
        line.contains("\$\$") || line.contains("\\[") || line.contains("\\(") ||
            mdHtml.containsMatchIn(line) || mdImage.containsMatchIn(line)
    while (cursor < lines.size) {
        if (out.size >= 600) {
            out += ChatBlock.Unformatted(lines.subList(cursor, lines.size).joinToString("\n"))
            break
        }
        val line = lines[cursor]
        val trimmed = line.trimStart()
        if (trimmed.isBlank()) { cursor++; continue }

        val fence = mdFence.matchEntire(line)
        if (fence != null) {
            val marker = fence.groupValues[1]
            val language = fence.groupValues[2].trim().take(32)
            val start = cursor + 1
            cursor++
            while (cursor < lines.size) {
                val close = lines[cursor].trim()
                if (close.length >= marker.length && close.all { it == marker[0] }) break
                cursor++
            }
            val body = lines.subList(start, cursor).joinToString("\n")
            out += if (language.equals("vvvion-card", ignoreCase = true) ||
                language.equals("math", ignoreCase = true) || language.equals("latex", ignoreCase = true)) {
                ChatBlock.Unformatted(lines.subList(start - 1, (cursor + 1).coerceAtMost(lines.size)).joinToString("\n"))
            } else ChatBlock.Code(language, body)
            if (cursor < lines.size) cursor++
            continue
        }

        // Treat display math as one literal block so dollar signs and formulas survive.
        if (trimmed.startsWith("\$\$") || trimmed.startsWith("\\[")) {
            val closing = if (trimmed.startsWith("\$\$")) "\$\$" else "\\]"
            val start = cursor++
            if (!trimmed.drop(2).contains(closing)) {
                while (cursor < lines.size && !lines[cursor].contains(closing)) cursor++
                if (cursor < lines.size) cursor++
            }
            out += ChatBlock.Unformatted(lines.subList(start, cursor).joinToString("\n"))
            continue
        }

        if (cursor + 1 < lines.size && '|' in line && '|' in lines[cursor + 1]) {
            val header = cells(line)
            val align = cells(lines[cursor + 1])
            if (header.size in 2..8 && align.size == header.size && align.all(mdAlignment::matches)) {
                val rows = mutableListOf<List<String>>()
                cursor += 2
                while (cursor < lines.size && rows.size < 60 && '|' in lines[cursor]) {
                    val row = cells(lines[cursor])
                    if (row.size != header.size) break
                    rows += row
                    cursor++
                }
                out += ChatBlock.Table(header, rows)
                continue
            }
        }

        val heading = mdHeading.matchEntire(line)
        val item = mdItem.matchEntire(line)
        out += when {
            requiresWeb(line) -> ChatBlock.Unformatted(line)
            heading != null -> ChatBlock.Heading(heading.groupValues[1].length, heading.groupValues[2])
            mdRule.matches(line) -> ChatBlock.Rule
            item != null -> ChatBlock.Item(item.groupValues[1].let { if (it in listOf("-", "+", "*")) "•" else it }, item.groupValues[2])
            trimmed.startsWith(">") -> ChatBlock.Quote(trimmed.drop(1).trimStart())
            else -> {
                val start = cursor
                while (cursor + 1 < lines.size) {
                    val next = lines[cursor + 1]
                    if (next.isBlank() || mdFence.matches(next) || mdHeading.matches(next) || mdItem.matches(next) ||
                        mdRule.matches(next) || next.trimStart().startsWith(">") || '|' in next || requiresWeb(next)) break
                    cursor++
                }
                ChatBlock.Paragraph(lines.subList(start, cursor + 1).joinToString("\n"))
            }
        }
        cursor++
    }
    return out
}

internal fun safeChatUrl(raw: String): String? {
    if (raw.length > 2048 || raw.any { it <= ' ' || it.isISOControl() || it == '\\' }) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    return raw.takeIf { uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null }
}
