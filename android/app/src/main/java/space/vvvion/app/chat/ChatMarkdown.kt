package space.vvvion.app

import java.net.URI

internal sealed interface ChatBlock {
    data class Heading(val level: Int, val text: String) : ChatBlock
    data class Paragraph(val text: String) : ChatBlock
    data class Quote(val text: String) : ChatBlock
    /** [done]: a line of a checklist; null for a usual one. */
    data class Item(val marker: String, val text: String, val depth: Int = 0, val done: Boolean? = null) : ChatBlock
    data class Code(val language: String, val text: String) : ChatBlock
    data class Table(val header: List<String>, val rows: List<List<String>>, /** 'l', 'c' or 'r' for every column. */ val align: String = "") : ChatBlock
    data class Unformatted(val text: String) : ChatBlock
    data class Card(val html: String, val closed: Boolean, val overflow: Boolean) : ChatBlock
    data class Formula(val tex: String) : ChatBlock
    data class Calc(val lines: List<String>) : ChatBlock
    data class Art(val text: String) : ChatBlock
    data class Picture(val url: String, val label: String) : ChatBlock
    data class Steps(val steps: List<AnswerStep>) : ChatBlock
    data object Rule : ChatBlock
}

/** Code inside a list stands further from the edge. */
private val mdFence = Regex("^([ \\t]{0,12})(`{3,}|~{3,})(.*)$")
private val mdHeading = Regex("^[ ]{0,3}(#{1,6})[ \\t]+(.+?)(?:[ \\t]+#+)?[ \\t]*$")
private val mdItem = Regex("^([ \\t]{0,12})([-+*]|[0-9]{1,6}[.)])[ \\t]+(.+)$")
private val mdTask = Regex("^\\[([ xX])][ \\t]+(.+)$")
private val mdAlignment = Regex("^:?-+:?$")
private val mdImage = Regex("^!\\[([^\\]\\n]*)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)$")
private val mdRule = Regex("^[ ]{0,3}([-*_])(?:[ \\t]*\\1){2,}[ \\t]*$")

/** An answer: the cards with steps are taken apart first, formulas are hidden from Markdown, then everything becomes blocks to draw. */
internal fun parseChatMarkdown(raw: String): List<ChatBlock> {
    if (raw.isEmpty()) return emptyList()
    val parts = splitSteps(raw)
    val out = parts.flatMap { part -> if (part.steps != null) listOf(ChatBlock.Steps(part.steps)) else parseBlocks(prepareMath(part.text)) }
    // Four cards in one answer are enough, as on the site.
    var cards = 0
    return if (out.count { it is ChatBlock.Card } <= 4) out else out.map { if (it is ChatBlock.Card && ++cards > 4) it.copy(overflow = true) else it }
}
/** Deliberately a bounded, inert Markdown subset. Never interprets HTML or fetches URLs. */
private fun parseBlocks(raw: String): List<ChatBlock> {
    if (raw.length > 400_000 || raw.count { it == '\n' } > 12_000) return listOf(ChatBlock.Unformatted(raw))
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val out = mutableListOf<ChatBlock>()
    var cursor = 0

    fun cells(line: String): List<String> = line.trim().removePrefix("|").let {
        (if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it)
            .split(Regex("(?<!\\\\)\\|"), limit = 13).map { part -> part.trim().replace("\\|", "|") }
    }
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
            val aside = fence.groupValues[1].length
            val marker = fence.groupValues[2]
            val language = fence.groupValues[3].trim().take(32)
            val start = cursor + 1
            cursor++
            while (cursor < lines.size) {
                val close = lines[cursor].trim()
                if (close.length >= marker.length && close.all { it == marker[0] }) break
                cursor++
            }
            val body = lines.subList(start, cursor).joinToString("\n") { row -> if (aside == 0) row else row.drop(minOf(aside, row.indexOfFirst { it != ' ' && it != '\t' }.let { if (it < 0) row.length else it })) }
            val kind = language.substringBefore(' ').lowercase()
            out += when {
                kind == "vvvion-card" -> ChatBlock.Card(body, cursor < lines.size, false)
                kind == "math" || kind == "latex" || kind == "tex" -> ChatBlock.Formula(body.trim())
                kind == "calc" -> ChatBlock.Calc(body.lines().map { it.trim() }.filter { it.isNotEmpty() })
                kind == "ascii" || kind == "art" || kind.isEmpty() && looksDrawn(body) -> ChatBlock.Art(body)
                else -> ChatBlock.Code(language, body)
            }
            if (cursor < lines.size) cursor++
            continue
        }

        if (trimmed.startsWith(MATH_ROW)) { out += ChatBlock.Formula(showTex(trimmed.substringAfter(MATH_ROW).substringBefore(MATH_END))); cursor++; continue }
        val image = mdImage.matchEntire(line.trim())
        if (image != null) {
            val url = image.groupValues[2].let { if (it.startsWith("/api/")) DesktopQrProtocol.ORIGIN + it else safeChatUrl(it) }
            if (url != null) { out += ChatBlock.Picture(url, image.groupValues[1]); cursor++; continue }
        }

        if (cursor + 1 < lines.size && '|' in line && '|' in lines[cursor + 1]) {
            val header = cells(line)
            val align = cells(lines[cursor + 1])
            if (header.size in 2..12 && align.size == header.size && align.all(mdAlignment::matches)) {
                val rows = mutableListOf<List<String>>()
                cursor += 2
                while (cursor < lines.size && rows.size < 200 && '|' in lines[cursor]) {
                    val row = cells(lines[cursor])
                    // A row with a cell missing or left over is still a row, as on the site.
                    rows += List(header.size) { row.getOrElse(it) { "" } }
                    cursor++
                }
                out += ChatBlock.Table(header, rows, align.joinToString("") { if (it.startsWith(':') && it.endsWith(':')) "c" else if (it.endsWith(':')) "r" else "l" })
                continue
            }
        }

        val heading = mdHeading.matchEntire(line)
        val item = mdItem.matchEntire(line)
        out += when {
            heading != null -> ChatBlock.Heading(heading.groupValues[1].length, heading.groupValues[2])
            mdRule.matches(line) -> ChatBlock.Rule
            item != null -> {
                val task = mdTask.matchEntire(item.groupValues[3])
                // The next lines of the same item stand under its words.
                var words = task?.groupValues?.get(2) ?: item.groupValues[3]
                while (cursor + 1 < lines.size) {
                    val more = lines[cursor + 1]
                    if (more.isBlank() || !more.startsWith("  ") || mdFence.matches(more) || mdItem.matches(more) || more.trimStart().let { it.startsWith(">") || it.startsWith(MATH_ROW) || it.startsWith("|") }) break
                    words += "\n" + more.trim(); cursor++
                }
                val depth = (item.groupValues[1].replace("\t", "    ").length + 1) / 3
                ChatBlock.Item(item.groupValues[2].let { if (it in listOf("-", "+", "*")) (if (depth == 0) "•" else "◦") else it }, words, depth.coerceAtMost(4), task?.let { it.groupValues[1] != " " })
            }
            trimmed.startsWith(">") -> {
                fun bare(row: String) = row.trimStart().drop(1).removePrefix(" ")
                val said = StringBuilder(bare(line))
                while (cursor + 1 < lines.size && lines[cursor + 1].trimStart().startsWith(">")) { cursor++; said.append('\n').append(bare(lines[cursor])) }
                ChatBlock.Quote(said.toString().trim())
            }
            else -> {
                val start = cursor
                while (cursor + 1 < lines.size) {
                    val next = lines[cursor + 1]
                    if (next.isBlank() || mdFence.matches(next) || mdHeading.matches(next) || mdItem.matches(next) ||
                        mdRule.matches(next) || next.trimStart().startsWith(">") || next.trimStart().startsWith(MATH_ROW) || '|' in next && lines.getOrNull(cursor + 2)?.contains("---") == true || mdImage.matches(next.trim())) break
                    cursor++
                }
                ChatBlock.Paragraph(lines.subList(start, cursor + 1).joinToString("\n"))
            }
        }
        cursor++
    }
    return out
}

/** What stands inside a quote of several lines: its formulas are hidden already. */
internal fun quoted(text: String): List<ChatBlock> = parseBlocks(text)

internal fun safeChatUrl(raw: String): String? {
    if (raw.length > 2048 || raw.any { it <= ' ' || it.isISOControl() || it == '\\' }) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    return raw.takeIf { uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null }
}

// ---------- a drawing of characters ----------

private const val BOX_SIGNS = "─│┌┐└┘├┤┬┴┼═║╔╗╚╝╠╣╦╩╬╭╮╯╰▀▄█░▒▓▲▼◆○●□■"
/** True when the text is a drawing made of characters, not a program (src/lib/ascii.ts). */
internal fun looksDrawn(text: String): Boolean {
    val filled = text.trimEnd().lines().filter { it.isNotBlank() }
    if (filled.size < 2) return false
    val art = filled.count { line ->
        val signs = line.count { !it.isLetterOrDigit() && !it.isWhitespace() }
        val clean = line.trim()
        clean.length >= 4 && (line.any { it in BOX_SIGNS } || ("  " in line.trimEnd() && signs >= 3 && !Regex("[{};]\\s*$").containsMatchIn(line)) || signs.toFloat() / clean.length >= .45f && signs >= 4 && clean.length >= 6)
    }
    return art >= 2 && art.toFloat() / filled.size >= .45f && filled.any { line -> line.any { it in BOX_SIGNS } || Regex("""[|/\\_+-]{2,}""").containsMatchIn(line) }
}

// ---------- <Sequence> and <Step> ----------

internal data class AnswerStep(val title: String, val note: String, val body: String)
internal class AnswerPart(val text: String, val steps: List<AnswerStep>?)
private val stepField = Regex("([A-Za-z_:][\\w:-]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
private val stepOpen = Regex("<Step\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>", RegexOption.IGNORE_CASE)
private val stepClose = Regex("</Step>", RegexOption.IGNORE_CASE)
/** Cards with steps that some models write as tags (src/lib/ai/steps.ts). The rest of the answer stays Markdown. */
internal fun splitSteps(input: String): List<AnswerPart> {
    if (!input.contains("<Step", true)) return listOf(AnswerPart(input, null))
    val text = input.replace(Regex("```(?:ascii|xml|html|markdown|md)?[ \\t]*\\r?\\n?(?=<Step\\b|<Sequence\\b)", RegexOption.IGNORE_CASE), "").replace(Regex("</Sequence>[ \\t]*```", RegexOption.IGNORE_CASE), "</Sequence>")
    val out = ArrayList<AnswerPart>()
    fun words(part: String) { val clean = part.replace(Regex("</?Sequence\\b[^>]*>", RegexOption.IGNORE_CASE), "").trim('\n'); if (clean.isNotBlank()) out += AnswerPart(clean, null) }
    var at = 0
    while (true) {
        var open = stepOpen.find(text, at) ?: break
        words(text.substring(at, open.range.first))
        val steps = ArrayList<AnswerStep>()
        while (true) {
            val fields = stepField.findAll(open.groupValues[1]).associate { it.groupValues[1].lowercase() to (it.groupValues[2] + it.groupValues[3]).trim() }
            val close = stepClose.find(text, open.range.last + 1)
            val body = text.substring(open.range.last + 1, close?.range?.first ?: text.length).trim()
            steps += AnswerStep(fields["title"] ?: fields["name"].orEmpty(), fields["subtitle"] ?: fields["time"] ?: fields["note"].orEmpty(), body)
            at = close?.range?.last?.plus(1) ?: text.length
            val next = stepOpen.find(text, at)
            if (close == null || next == null || text.substring(at, next.range.first).replace(Regex("```|ascii|xml|html|\\s", RegexOption.IGNORE_CASE), "").isNotEmpty()) break
            open = next
        }
        out += AnswerPart("", steps)
    }
    words(text.substring(at))
    return out.ifEmpty { listOf(AnswerPart(input, null)) }
}

// ---------- exact arithmetic ----------

private val calcUnits = listOf(
    mapOf("мм" to .001, "см" to .01, "м" to 1.0, "метр" to 1.0, "метра" to 1.0, "метров" to 1.0, "км" to 1000.0, "километр" to 1000.0, "километра" to 1000.0, "миля" to 1609.344, "мили" to 1609.344, "миль" to 1609.344, "фут" to .3048, "фута" to .3048, "футов" to .3048),
    mapOf("мг" to .000001, "г" to .001, "грамм" to .001, "грамма" to .001, "кг" to 1.0, "килограмм" to 1.0, "килограмма" to 1.0, "т" to 1000.0, "тонна" to 1000.0, "тонны" to 1000.0, "фунт" to .45359237, "фунта" to .45359237),
    mapOf("с" to 1.0, "сек" to 1.0, "секунда" to 1.0, "секунды" to 1.0, "мин" to 60.0, "минута" to 60.0, "минуты" to 60.0, "минут" to 60.0, "ч" to 3600.0, "час" to 3600.0, "часа" to 3600.0, "часов" to 3600.0, "день" to 86400.0, "дня" to 86400.0, "дней" to 86400.0))
private val calcTurn = Regex("^(-?\\d+(?:[.,]\\d+)?)\\s*([^\\d]+?)\\s+(?:в|to|in)\\s+([^\\d]+)$")
/** The same sums as on the site (src/lib/ai/calc.ts). Null: it is not a single expression. */
internal fun evaluate(input: String): Double? {
    calcTurn.matchEntire(input.trim().lowercase())?.let { m ->
        val value = m.groupValues[1].replace(',', '.').toDouble()
        val from = m.groupValues[2].trim().replace("°", ""); val to = m.groupValues[3].trim().replace("°", "")
        fun cold(name: String) = name == "c" || name == "ц" || name.startsWith("цельс")
        fun warm(name: String) = name == "f" || name.startsWith("фар")
        if (cold(from) && warm(to)) return value * 9 / 5 + 32
        if (warm(from) && cold(to)) return (value - 32) * 5 / 9
        for (table in calcUnits) { val a = table[from.replace(".", "")]; val b = table[to.replace(".", "")]; if (a != null && b != null) return value * a / b }
    }
    val text = input.trim().lowercase().replace(',', '.').replace('×', '*').replace('÷', '/').replace('−', '-').replace('–', '-')
        .replace(Regex("(\\d+(?:\\.\\d+)?)%\\s*(?:от|of)\\s*"), "($1/100)*").replace(Regex("(\\d+(?:\\.\\d+)?)%"), "($1/100)").replace(Regex("\\s+"), "")
    if (text.isEmpty() || text.length > 160 || !Regex("^[\\d.+\\-*/^()a-z]+$").matches(text)) return null
    var i = 0
    fun fail(): Nothing = throw ArithmeticException()
    lateinit var sum: () -> Double
    fun one(): Double {
        when (text.getOrNull(i)) { '-' -> { i++; return -one() }; '+' -> { i++; return one() }; '(' -> { i++; val value = sum(); if (text.getOrNull(i) != ')') fail(); i++; return value } }
        val name = text.drop(i).takeWhile { it in 'a'..'z' }
        if (name == "pi") { i += 2; return Math.PI }
        if (name == "e") { i++; return Math.E }
        if (name.isNotEmpty()) {
            i += name.length
            if (text.getOrNull(i) != '(') fail()
            i++; val value = sum(); if (text.getOrNull(i) != ')') fail(); i++
            return when (name) { "sqrt" -> if (value < 0) fail() else Math.sqrt(value); "abs" -> Math.abs(value); "round" -> Math.floor(value + .5); "floor" -> Math.floor(value); "ceil" -> Math.ceil(value); else -> fail() }
        }
        val number = Regex("\\d+(?:\\.\\d+)?").matchAt(text, i) ?: fail()
        i += number.value.length
        return number.value.toDouble()
    }
    fun power(): Double { val left = one(); if (text.getOrNull(i) != '^') return left; i++; return Math.pow(left, one()) }
    fun product(): Double { var left = power(); while (text.getOrNull(i) == '*' || text.getOrNull(i) == '/') { val times = text[i++] == '*'; val right = power(); if (!times && right == 0.0) fail(); left = if (times) left * right else left / right }; return left }
    sum = { var left = product(); while (text.getOrNull(i) == '+' || text.getOrNull(i) == '-') { val plus = text[i++] == '+'; val right = product(); left = if (plus) left + right else left - right }; left }
    return try { sum().takeIf { i == text.length && !it.isNaN() && !it.isInfinite() } } catch (_: ArithmeticException) { null }
}
internal fun formatCalc(value: Double): String {
    val size = Math.abs(value)
    return java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("ru-RU")).apply { maximumFractionDigits = if (size != 0.0 && (size >= 1e10 || size < 1e-6)) 8 else 10; isGroupingUsed = size >= 10_000; roundingMode = java.math.RoundingMode.HALF_UP }.format(value)
}
