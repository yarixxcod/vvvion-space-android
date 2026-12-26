package space.vvvion.app

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/** What can be shown inside the app. Pure code without the screen, so that it is tested on a computer. */
internal enum class DocKind { PDF, SITE, OFFICE, TABLE, MARKDOWN, TEXT, IMAGE, ARCHIVE }

private val EXT = mapOf(
    "pdf" to DocKind.PDF, "html" to DocKind.SITE, "htm" to DocKind.SITE, "docx" to DocKind.OFFICE, "xlsx" to DocKind.OFFICE, "pptx" to DocKind.OFFICE, "odt" to DocKind.OFFICE, "ods" to DocKind.OFFICE, "odp" to DocKind.OFFICE,
    "csv" to DocKind.TABLE, "tsv" to DocKind.TABLE, "md" to DocKind.MARKDOWN, "markdown" to DocKind.MARKDOWN, "zip" to DocKind.ARCHIVE,
    "png" to DocKind.IMAGE, "jpg" to DocKind.IMAGE, "jpeg" to DocKind.IMAGE, "gif" to DocKind.IMAGE, "webp" to DocKind.IMAGE, "svg" to DocKind.IMAGE,
)
internal fun docKind(name: String): DocKind? = EXT[name.substringAfterLast('.', "").lowercase()] ?: if (ChatFile("", name, "", 0).readable || Regex("\\.(srt|vtt|properties|rtfd|toml)$", RegexOption.IGNORE_CASE).containsMatchIn(name)) DocKind.TEXT else null

internal const val DOC_FILES = 400
internal const val DOC_BYTES = 80L * 1024 * 1024
internal class DocLimit : java.io.IOException("limit")

/** A path inside a folder, or null for one that points outside of it. */
internal fun innerPath(raw: String): String? {
    val parts = raw.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
    return if (parts.isEmpty() || raw.startsWith("/") || parts.any { it == ".." || it.any { c -> c < ' ' } || it.length > 200 }) null else parts.joinToString("/")
}

/** Unpacks an archive into an empty folder. An archive that would grow beyond the limits is refused halfway. */
internal fun unpack(source: InputStream, into: File, files: Int = DOC_FILES, bytes: Long = DOC_BYTES): List<String> {
    val names = ArrayList<String>()
    var total = 0L
    ZipInputStream(source.buffered()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val path = innerPath(entry.name)
            if (entry.isDirectory || path == null || path.startsWith("__MACOSX/") || path.substringAfterLast('/').startsWith("._")) continue
            if (names.size >= files) throw DocLimit()
            val target = File(into, path)
            target.parentFile?.mkdirs()
            if (target.isDirectory || target.parentFile?.isDirectory != true) continue
            target.outputStream().use { out ->
                val buffer = ByteArray(32 * 1024)
                while (true) { val n = zip.read(buffer); if (n < 0) break; total += n; if (total > bytes) throw DocLimit(); out.write(buffer, 0, n) }
            }
            names += path
        }
    }
    return names
}

/** The page a folder opens with: index.html closest to the top, or any page. */
internal fun firstPage(paths: List<String>): String? = paths.filter { docKind(it) == DocKind.SITE }.minWithOrNull(compareBy({ !Regex("(^|/)index\\.html?$", RegexOption.IGNORE_CASE).containsMatchIn(it) }, { it.count { c -> c == '/' } }, { it }))

private val MIME = mapOf("html" to "text/html", "htm" to "text/html", "css" to "text/css", "js" to "text/javascript", "mjs" to "text/javascript", "json" to "application/json", "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif", "webp" to "image/webp", "ico" to "image/x-icon", "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf", "otf" to "font/otf", "mp4" to "video/mp4", "webm" to "video/webm", "mp3" to "audio/mpeg", "ogg" to "audio/ogg", "wav" to "audio/wav", "wasm" to "application/wasm", "xml" to "application/xml", "txt" to "text/plain", "md" to "text/plain", "csv" to "text/csv")
internal fun webMime(path: String) = MIME[path.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"

internal fun htmlText(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** Rows of a CSV or TSV file, quotes included. */
internal fun tableRows(text: String, tab: Boolean, limit: Int = 1000): List<List<String>> {
    val head = text.lineSequence().firstOrNull().orEmpty()
    val split = if (tab) '\t' else if (head.count { it == ';' } > head.count { it == ',' }) ';' else ','
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val cell = StringBuilder()
    var quoted = false
    var i = 0
    fun endCell() { row.add(cell.toString()); cell.setLength(0) }
    while (i < text.length && rows.size < limit) {
        val c = text[i]
        when {
            quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
            c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
            quoted -> cell.append(c)
            c == split -> endCell()
            c == '\n' -> { endCell(); rows.add(row); row = ArrayList() }
            c != '\r' -> cell.append(c)
        }
        i++
    }
    if (cell.isNotEmpty() || row.isNotEmpty()) { endCell(); if (rows.size < limit) rows.add(row) }
    return rows
}
internal fun tableHtml(rows: List<List<String>>, head: Boolean = true) = buildString {
    append("<div class=\"wide\"><table>")
    rows.forEachIndexed { index, row -> append("<tr>"); for (cell in row.take(60)) { val tag = if (head && index == 0) "th" else "td"; append("<$tag>").append(htmlText(cell)).append("</$tag>") }; append("</tr>") }
    append("</table></div>")
}

private open class Reader : DefaultHandler() {
    fun read(file: File): Boolean {
        if (!file.isFile) return false
        val factory = SAXParserFactory.newInstance()
        // Nothing outside of the document is ever loaded, whatever it asks for.
        for ((name, on) in listOf("http://xml.org/sax/features/external-general-entities" to false, "http://xml.org/sax/features/external-parameter-entities" to false)) try { factory.setFeature(name, on) } catch (_: Exception) { }
        file.inputStream().use { factory.newSAXParser().parse(InputSource(it), this) }
        return true
    }
    override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(java.io.StringReader(""))
}
private fun name(uri: String?, local: String?, q: String?) = if (!q.isNullOrEmpty()) q else local.orEmpty()

private fun links(root: File, path: String): Map<String, String> {
    val out = HashMap<String, String>()
    val base = path.substringBeforeLast('/', "")
    object : Reader() {
        override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
            if (name(uri, local, q) != "Relationship" || a.getValue("TargetMode") == "External") return
            val target = a.getValue("Target") ?: return
            val parts = ArrayList(if (target.startsWith("/")) emptyList() else base.split('/').filter { it.isNotEmpty() })
            for (part in target.split('/')) if (part == "..") parts.removeLastOrNull() else if (part.isNotEmpty() && part != ".") parts.add(part)
            out[a.getValue("Id").orEmpty()] = parts.joinToString("/")
        }
    }.read(File(root, "$base/_rels/${path.substringAfterLast('/')}.rels"))
    return out
}

/** Text of Word, slides and OpenDocument as a simple page: headings, lists, tables, pictures. [root] is the unpacked file. */
private class Flow(val root: File, val links: Map<String, String>) : Reader() {
    val html = StringBuilder()
    private var text = StringBuilder()
    private var words = false
    private var style = ""
    private var listed = false
    private val marks = LinkedHashSet<String>()
    private var skip = 0
    private fun flush() { if (text.isEmpty()) return; val open = marks.joinToString("") { "<$it>" }; html.append(open).append(htmlText(text.toString())).append(marks.toList().asReversed().joinToString("") { "</$it>" }); text.setLength(0) }
    private fun mark(tag: String, a: Attributes) { val value = a.getValue("w:val"); if (value == "0" || value == "false" || value == "none") marks.remove(tag) else marks.add(tag) }
    private var opened = false
    private fun paragraph() { if (opened) return; opened = true; val level = Regex("(?:heading|title|заголовок)\\s*(\\d)?", RegexOption.IGNORE_CASE).find(style) ?: Regex("^([1-6])$").find(style); tag = when { level != null -> "h${(level.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 6)}"; listed || Regex("^(?:list|список)", RegexOption.IGNORE_CASE).containsMatchIn(style) -> "li"; else -> "p" }; html.append("<$tag>") }
    private var tag = "p"
    override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
        when (val it = name(uri, local, q)) {
            "w:p", "a:p", "text:p", "text:h" -> { style = a.getValue("text:style-name")?.takeIf { _ -> it == "text:h" }?.let { "heading " + (a.getValue("text:outline-level") ?: "1") }.orEmpty(); listed = false; opened = false; marks.clear(); if (it.startsWith("text:")) { paragraph(); words = true } }
            "w:pStyle" -> style = a.getValue("w:val").orEmpty()
            "w:numPr" -> listed = true
            "w:r", "a:r" -> { paragraph(); marks.clear() }
            "w:b" -> mark("b", a)
            "w:i" -> mark("i", a)
            "w:u" -> mark("u", a)
            "w:strike" -> mark("s", a)
            "a:rPr" -> { if (a.getValue("b") == "1") marks.add("b"); if (a.getValue("i") == "1") marks.add("i") }
            "w:t", "a:t" -> words = true
            "w:tab", "text:tab" -> text.append("\u2003")
            "text:s" -> text.append(" ")
            "w:br", "a:br", "text:line-break" -> { flush(); html.append(if (a.getValue("w:type") == "page") "<hr>" else "<br>") }
            "w:tbl", "a:tbl", "table:table" -> html.append("<div class=\"wide\"><table>")
            "w:tr", "a:tr", "table:table-row" -> html.append("<tr>")
            "w:tc", "a:tc", "table:table-cell" -> html.append("<td>")
            "a:blip" -> picture(links[a.getValue("r:embed").orEmpty()])
            "draw:image" -> picture(a.getValue("xlink:href"))
            // The same drawing is written twice for old programs.
            "mc:Fallback" -> skip++
        }
    }
    private fun picture(path: String?) { val clean = path?.let(::innerPath) ?: return; if (skip == 0 && File(root, clean).isFile && webMime(clean).startsWith("image/")) { flush(); html.append("<img src=\"/").append(htmlText(clean.split('/').joinToString("/") { escape(it).replace("+", "%20") })).append("\">") } }
    override fun characters(ch: CharArray, start: Int, length: Int) { if (words && skip == 0) text.append(ch, start, length) }
    override fun endElement(uri: String?, local: String?, q: String?) {
        when (val it = name(uri, local, q)) {
            "w:t", "a:t" -> words = false
            "w:r", "a:r", "text:span" -> flush()
            "w:p", "a:p", "text:p", "text:h" -> { flush(); if (opened) html.append("</$tag>") else if (it == "w:p") html.append("<br>"); opened = false; words = false }
            "w:tbl", "a:tbl", "table:table" -> html.append("</table></div>")
            "w:tr", "a:tr", "table:table-row" -> html.append("</tr>")
            "w:tc", "a:tc", "table:table-cell" -> html.append("</td>")
            "mc:Fallback" -> skip--
        }
    }
}

internal fun columnOf(cell: String): Int { var n = 0; for (c in cell) if (c in 'A'..'Z') n = n * 26 + (c - 'A' + 1) else break; return n - 1 }

private fun sheets(root: File): String {
    val shared = ArrayList<String>()
    object : Reader() {
        val text = StringBuilder(); var on = false
        override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) { when (name(uri, local, q)) { "si" -> text.setLength(0); "t" -> on = true; "rPh" -> on = false } }
        override fun characters(ch: CharArray, start: Int, length: Int) { if (on) text.append(ch, start, length) }
        override fun endElement(uri: String?, local: String?, q: String?) { when (name(uri, local, q)) { "t" -> on = false; "si" -> shared.add(text.toString()) } }
    }.read(File(root, "xl/sharedStrings.xml"))
    val links = links(root, "xl/workbook.xml")
    val names = ArrayList<Pair<String, String>>()
    object : Reader() { override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) { if (name(uri, local, q) == "sheet" && a.getValue("state") != "hidden") links[a.getValue("r:id").orEmpty()]?.let { names.add(a.getValue("name").orEmpty() to it) } } }.read(File(root, "xl/workbook.xml"))
    return buildString { for ((title, path) in names.take(20)) {
        val rows = ArrayList<List<String>>()
        object : Reader() {
            var row = ArrayList<String>(); var at = 0; var kind = ""; val text = StringBuilder(); var on = false
            override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) { when (name(uri, local, q)) {
                "row" -> row = ArrayList()
                "c" -> { at = columnOf(a.getValue("r").orEmpty()).let { if (it < 0) row.size else it }; kind = a.getValue("t").orEmpty(); text.setLength(0) }
                "v", "t" -> on = true
            } }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (on) text.append(ch, start, length) }
            override fun endElement(uri: String?, local: String?, q: String?) { when (name(uri, local, q)) {
                "v", "t" -> on = false
                "c" -> if (at < 60 && text.isNotEmpty()) { while (row.size <= at) row.add(""); row[at] = when (kind) { "s" -> shared.getOrNull(text.toString().trim().toIntOrNull() ?: -1).orEmpty(); "b" -> if (text.toString() == "1") "✓" else "—"; else -> number(text.toString()) } }
                "row" -> if (rows.size < 1000) rows.add(row)
            } }
        }.read(File(root, path))
        if (names.size > 1) append("<h2>").append(htmlText(title)).append("</h2>")
        append(tableHtml(rows))
    } }
}
/** Spreadsheets keep 0.1 + 0.2 as it is; a person expects 0.3. */
private fun number(raw: String): String { val value = raw.toDoubleOrNull() ?: return raw; if (raw.length < 13 || value.isInfinite() || value.isNaN()) return raw; return java.math.BigDecimal(value).round(java.math.MathContext(12)).stripTrailingZeros().toPlainString() }

/** The body of a page for an unpacked office file, or null if there is nothing to read in it. */
internal fun officeHtml(root: File): String? {
    fun flow(path: String) = Flow(root, links(root, path)).takeIf { it.read(File(root, path)) }?.html?.toString()
    if (File(root, "word/document.xml").isFile) return flow("word/document.xml")
    if (File(root, "xl/workbook.xml").isFile) return sheets(root)
    val slides = File(root, "ppt/slides").listFiles { file -> Regex("slide\\d+\\.xml").matches(file.name) }.orEmpty().sortedBy { it.name.filter(Char::isDigit).toInt() }
    if (slides.isNotEmpty()) return slides.mapIndexed { index, file -> "<section><small>${index + 1}</small>${flow("ppt/slides/${file.name}").orEmpty()}</section>" }.joinToString("")
    return if (File(root, "content.xml").isFile) flow("content.xml") else null
}

// ---------- code of an answer that can be looked at ----------

private val PAGE = Regex("^\\s*(?:<!doctype html|<html[\\s>])", RegexOption.IGNORE_CASE)
private val DRAWING = Regex("^\\s*(?:<\\?xml[^>]*>\\s*)?(?:<!--.*?-->\\s*)?<svg[\\s>]", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
/** The name of the file such code would be, or null when there is nothing to look at. */
internal fun codeName(language: String, code: String): String? {
    val key = language.trim().lowercase().substringBefore(' ').substringBefore(':')
    return when {
        code.isBlank() -> null
        (key.isEmpty() || key in setOf("svg", "xml", "html")) && DRAWING.containsMatchIn(code) -> "image.svg"
        key == "html" || key == "htm" || key == "xhtml" || key.isEmpty() && PAGE.containsMatchIn(code) -> "index.html"
        key == "md" || key == "markdown" -> "document.md"
        key == "csv" || key == "tsv" -> "table.$key"
        else -> null
    }
}
internal fun codeTitle(name: String, code: String): String = when (name.substringAfterLast('.')) {
    "html" -> Regex("<title[^>]*>([^<]{1,120})", RegexOption.IGNORE_CASE).find(code)?.groupValues?.get(1)?.replace("&amp;", "&")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    "md" -> Regex("(?m)^#\\s+(.{1,80})$").find(code)?.groupValues?.get(1)?.trim().orEmpty()
    else -> ""
}
/** The file with the styles and scripts written beside it in the same answer. */
internal fun pageOf(all: List<ChatBlock.Code>, page: ChatBlock.Code, name: String): List<Pair<String, String>> {
    if (name != "index.html") return listOf(name to page.text)
    var html = if (PAGE.containsMatchIn(page.text)) page.text else "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head><body>${page.text}</body></html>"
    if (!Regex("name=[\"']?viewport", RegexOption.IGNORE_CASE).containsMatchIn(html)) html = html.changeFirst(Regex("<head[^>]*>", RegexOption.IGNORE_CASE)) { it + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" }
    val files = ArrayList<Pair<String, String>>()
    for ((kind, languages) in listOf("css" to setOf("css"), "js" to setOf("js", "javascript"))) {
        val parts = all.filter { it !== page && it.language.trim().lowercase().substringBefore(' ') in languages && it.text.isNotBlank() }
        val named = Regex("(?:href|src)=[\"']?(?!https?:|//|data:)([^\"'\\s>]{1,120}\\.$kind)(?:\\?[^\"'\\s>]*)?[\"'\\s>]", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { innerPath(it.groupValues[1]) }.distinct().toList()
        parts.forEachIndexed { index, part ->
            val path = named.getOrNull(index)
            if (path != null) files += path to part.text
            // Nothing in the page names this file, but it was written for it.
            else if (named.isEmpty()) {
                val own = "vv-$index.$kind"
                files += own to part.text
                html = if (kind == "css") html.changeFirst(Regex("</head>|<body", RegexOption.IGNORE_CASE)) { "<link rel=\"stylesheet\" href=\"$own\">" + it } else if (html.contains("</body>", true)) html.changeFirst(Regex("</body>", RegexOption.IGNORE_CASE)) { "<script src=\"$own\"></script>" + it } else "$html<script src=\"$own\"></script>"
            }
        }
    }
    return listOf(name to html) + files.distinctBy { it.first }
}
private fun String.changeFirst(what: Regex, change: (String) -> String) = what.find(this)?.let { replaceRange(it.range, change(it.value)) } ?: this
