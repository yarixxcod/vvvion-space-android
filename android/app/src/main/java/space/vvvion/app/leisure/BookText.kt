package space.vvvion.app

import okio.ByteString.Companion.decodeBase64
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.zip.ZipFile

/** [look]: 'b', 'i', 's' (above the line) or 'l' with its address. */
internal class BookMark(val from: Int, val to: Int, val look: Char, val link: String = "")
/** [kind]: "h", "p", "q", "li", "pre" or "img"; [image] is a name for [OpenBook.picture]. */
internal class BookPart(val kind: String, val text: String, val marks: List<BookMark> = emptyList(), val image: String = "")
internal class BookChapter(val title: String, val parts: List<BookPart>) {
    val letters = parts.sumOf { it.weight }
    val words get() = parts.sumOf { part -> part.text.split(' ', '\n').count { it.isNotEmpty() } }
}
/** A picture takes a place on the page too, about as much as a paragraph. */
internal val BookPart.weight get() = if (kind == "img") 300 else maxOf(1, text.length)
internal class OpenBook(val title: String, val author: String, val language: String, val format: String, val cover: ByteArray?, val chapters: List<BookChapter>, /** Bytes of a picture, read when it is shown. */ val picture: (String) -> ByteArray?) { val words = chapters.sumOf { it.words } }
internal class BookError(message: String) : IOException(message)

internal const val BOOK_BYTES = 20 * 1024 * 1024L

/** The text of a book, cut into the same chapters as the reading room of the site does: the place in a book is common for all devices. */
internal object BookText {
    fun open(file: File, name: String): OpenBook {
        if (file.length() > BOOK_BYTES) throw BookError(tr("Книга больше 20 МБ", "The book exceeds 20 MB", "Кітап 20 МБ-тан үлкен"))
        if (file.length() < 16) throw BookError(tr("Файл пустой", "The file is empty", "Файл бос"))
        val start = file.inputStream().use { input -> ByteArray(400).let { it.copyOf(maxOf(0, input.read(it))) } }
        val low = name.lowercase()
        fun starts(mark: String) = start.size >= mark.length && mark.indices.all { start[it].toInt().toChar() == mark[it] }
        return when {
            starts("%PDF") || low.endsWith(".pdf") -> OpenBook(pdfTitle(file).ifEmpty { fileTitle(name) }, "", "", "pdf", null, emptyList()) { null }
            starts("PK") -> archive(file, name)
            "<fictionbook" in decode(start).lowercase() || low.endsWith(".fb2") -> fiction(file.readBytes(), name)
            else -> plain(decode(file.readBytes()), name)
        }
    }

    fun fileTitle(name: String) = name.replace(Regex("\\.[^.]+$"), "").replace(Regex("\\.fb2$", RegexOption.IGNORE_CASE), "").replace('_', ' ').replace(Regex("\\s+"), " ").trim().take(180).ifEmpty { tr("Без названия", "Untitled", "Атаусыз") }
    private fun pdfTitle(file: File): String {
        val head = file.inputStream().use { input -> val all = ByteArray(350_000); var size = 0; while (size < all.size) { val got = input.read(all, size, all.size - size); if (got < 0) break; size += got }; String(all, 0, size, Charsets.ISO_8859_1) }
        val raw = Regex("/Title\\s*\\(([^)]{2,180})\\)").find(head)?.groupValues?.get(1)?.replace(Regex("\\\\([()\\\\])"), "$1")?.trim().orEmpty()
        // Titles in other encodings would come out as a mess of signs.
        return raw.takeIf { text -> text.none { it.code < 32 || it.code >= 127 } }.orEmpty()
    }

    // ---------- letters ----------

    fun decode(bytes: ByteArray): String {
        fun at(i: Int) = bytes[i].toInt() and 255
        val text = when {
            bytes.size >= 2 && at(0) == 0xff && at(1) == 0xfe -> String(bytes, Charsets.UTF_16LE)
            bytes.size >= 2 && at(0) == 0xfe && at(1) == 0xff -> String(bytes, Charsets.UTF_16BE)
            else -> { val head = String(bytes, 0, minOf(240, bytes.size), Charsets.ISO_8859_1).lowercase()
                val named = if (Regex("(?:encoding|charset)\\s*=\\s*[\"']?[^\"'>\\s]*1251").containsMatchIn(head)) "windows-1251" else if ("koi8-r" in head) "KOI8-R" else null
                if (named != null) String(bytes, Charset.forName(named)) else String(bytes, Charsets.UTF_8).let { if ('\uFFFD' in it.dropLast(3)) String(bytes, Charset.forName("windows-1251")) else it } }
        }
        return text.removePrefix("\uFEFF")
    }

    private val HEADING = Regex("^\\s*(?:глава|chapter|часть|пролог|эпилог|вступление|послесловие|предисловие)(?:\\s+\\S.{0,80})?\\s*$", RegexOption.IGNORE_CASE)
    fun plain(raw: String, name: String): OpenBook {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (text.isEmpty()) throw BookError(tr("В файле не нашлось текста", "There is no text in the file", "Файлда мәтін табылмады"))
        val whole = tr("Текст", "Text", "Мәтін")
        val pieces = ArrayList<Pair<String, MutableList<String>>>()
        var now = whole to ArrayList<String>()
        for (line in text.split('\n')) {
            if (HEADING.matches(line.trim())) { val title = line.trim().take(80); if (now.second.any { it.isNotBlank() } || pieces.isNotEmpty()) pieces += now; now = title to ArrayList() } else now.second += line
        }
        pieces += now
        val chapters = pieces.mapNotNull { (title, lines) ->
            val parts = lines.joinToString("\n").split(Regex("\\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }.map { BookPart("p", it) }
            if (parts.isEmpty()) null else BookChapter(title, if (title == whole) parts else listOf(BookPart("h", title)) + parts)
        }
        return OpenBook(fileTitle(name), "", "", "txt", null, chapters.ifEmpty { listOf(BookChapter(whole, listOf(BookPart("p", text)))) }) { null }
    }

    // ---------- marked text ----------

    private val Element.local get() = tagName().substringAfterLast(':').lowercase()
    private fun Element.all(name: String) = getAllElements().filter { it.local == name }
    private fun Element.first(name: String) = getAllElements().firstOrNull { it.local == name }
    private fun Element?.words() = this?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    private fun Element.href() = attributes().firstOrNull { it.key.substringAfterLast(':').lowercase() == "href" }?.value.orEmpty()

    /** Turns a tree of tags into paragraphs. [picture] names an image by its address, or refuses it. */
    private class Writer(private val picture: (String) -> String?) {
        val parts = ArrayList<BookPart>()
        private val line = StringBuilder()
        private val marks = ArrayList<BookMark>()
        private var kind = "p"
        private fun flush() {
            var from = 0; var to = line.length
            while (from < to && line[from].isWhitespace()) from++
            while (to > from && line[to - 1].isWhitespace()) to--
            if (to > from) parts += BookPart(kind, line.substring(from, to), marks.mapNotNull { BookMark((it.from - from).coerceIn(0, to - from), (it.to - from).coerceIn(0, to - from), it.look, it.link).takeIf { mark -> mark.to > mark.from } })
            line.setLength(0); marks.clear()
        }
        private fun say(text: String) {
            if (kind == "pre") { line.append(text); return }
            for (c in text) { val gap = c.isWhitespace() && c != '\u00a0'; if (!gap) line.append(c) else if (line.isNotEmpty() && !line.last().isWhitespace()) line.append(' ') }
        }
        private fun block(name: String, node: Element, skip: Set<String>) { flush(); val before = kind; kind = name; inside(node, skip); flush(); kind = before }
        fun inside(node: Node, skip: Set<String>) { for (one in node.childNodes()) add(one, skip) }
        fun add(node: Node, skip: Set<String>) {
            if (node is TextNode) { say(node.wholeText); return }
            val it = node as? Element ?: return
            val name = it.local
            if (name in skip || name in QUIET) return
            when (name) {
                "br", "empty-line", "hr" -> if (name == "br") line.append('\n') else flush()
                "img", "image" -> { flush(); (it.attr("src").ifEmpty { it.href() }).takeIf { src -> src.isNotEmpty() }?.let(picture)?.let { src -> parts += BookPart("img", "", image = src) } }
                "h1", "h2", "h3", "h4", "h5", "h6", "subtitle" -> block("h", it, skip)
                "blockquote", "epigraph", "cite" -> if (name == "cite" && it.childNodes().none { child -> child is Element && child.local == "p" }) mark('i', "", it, skip) else block("q", it, skip)
                "li" -> block("li", it, skip)
                "pre" -> block("pre", it, skip)
                "p", "div", "section", "article", "figure", "figcaption", "ul", "ol", "table", "tr", "v", "stanza", "poem", "text-author", "dt", "dd", "header", "footer", "aside", "main" -> block(kind, it, skip)
                "td", "th" -> { inside(it, skip); say(" ") }
                "b", "strong" -> mark('b', "", it, skip)
                "i", "em", "emphasis", "style" -> mark('i', "", it, skip)
                "sup" -> mark('s', "", it, skip)
                "a" -> it.href().let { to -> if (to.startsWith("https://") || to.startsWith("http://")) mark('l', to, it, skip) else inside(it, skip) }
                else -> inside(it, skip)
            }
        }
        private fun mark(look: Char, link: String, node: Element, skip: Set<String>) { val from = line.length; val size = parts.size; inside(node, skip); if (parts.size == size && line.length > from) marks += BookMark(from, line.length, look, link) }
        fun end(): List<BookPart> { flush(); return parts }
    }
    private val QUIET = setOf("script", "iframe", "link", "meta", "noscript", "head", "title", "binary")

    // ---------- FB2 ----------

    private val BINARY = Regex("<binary\\b([^>]*)>([^<]*)</binary>", RegexOption.IGNORE_CASE)
    private fun fiction(bytes: ByteArray, name: String): OpenBook {
        val source = decode(bytes)
        val images = HashMap<String, String>()
        val text = StringBuilder(); var from = 0
        for (hit in BINARY.findAll(source)) { text.append(source, from, hit.range.first); from = hit.range.last + 1; Regex("\\bid\\s*=\\s*[\"']([^\"']+)").find(hit.groupValues[1])?.let { images[it.groupValues[1]] = hit.groupValues[2] } }
        text.append(source, from, source.length)
        val doc = Jsoup.parse(text.toString(), "", Parser.xmlParser())
        fun picture(id: String): ByteArray? = images[id]?.decodeBase64()?.toByteArray()
        val refer = { src: String -> src.removePrefix("#").takeIf(images::containsKey) }
        val chapters = ArrayList<BookChapter>()
        val skip = setOf("section", "title")
        fun parts(node: Element) = Writer(refer).apply { inside(node, skip) }.end()
        fun section(node: Element, fallback: String) {
            val title = node.children().firstOrNull { it.local == "title" }.words().ifEmpty { fallback }
            val own = parts(node)
            if (own.isNotEmpty()) chapters += BookChapter(title, listOf(BookPart("h", title)) + own)
            node.children().filter { it.local == "section" }.forEachIndexed { at, child -> section(child, "$title · ${at + 1}") }
        }
        val info = doc.first("title-info") ?: doc
        info.first("annotation")?.let(::parts)?.takeIf { it.isNotEmpty() }?.let { chapters += BookChapter(tr("О книге", "About the book", "Кітап туралы"), it) }
        for (body in doc.all("body").filter { it.attr("name") != "notes" }) {
            val sections = body.children().filter { it.local == "section" }
            if (sections.isEmpty()) parts(body).takeIf { it.isNotEmpty() }?.let { chapters += BookChapter(tr("Текст", "Text", "Мәтін"), it) } else for (one in sections) section(one, tr("Часть", "Part", "Бөлім"))
        }
        if (chapters.isEmpty()) throw BookError(tr("В книге не нашлось текста", "There is no text in the book", "Кітапта мәтін табылмады"))
        val author = info.all("author").take(3).map { one -> listOf("first-name", "middle-name", "last-name").map { one.first(it).words() }.filter { it.isNotEmpty() }.joinToString(" ") }.filter { it.isNotEmpty() }.joinToString(", ")
        val cover = info.first("coverpage")?.first("image")?.href()?.let(refer)?.let(::picture)
        return OpenBook(info.first("book-title").words().ifEmpty { fileTitle(name) }.take(180), author.take(180), info.first("lang").words(), "fb2", cover, chapters, ::picture)
    }

    // ---------- EPUB ----------

    private fun tidy(path: String): String {
        val out = ArrayList<String>()
        val clean = try { URLDecoder.decode(path.trim().replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { path.trim() }
        for (part in clean.replace('\\', '/').split('/')) when (part) { "", "." -> { }; ".." -> out.removeLastOrNull(); else -> out += part }
        return out.joinToString("/")
    }
    private fun beside(base: String, to: String) = to.substringBefore('#').substringBefore('?').let { if (it.startsWith("/")) tidy(it) else tidy(base.substringBeforeLast('/', "").let { folder -> if (folder.isEmpty()) "" else "$folder/" } + it) }
    private class Spine(val href: String, val type: String, val title: String = "")

    private class Files(private val file: File) {
        val names = LinkedHashMap<String, String>()
        init { try { ZipFile(file).use { zip -> for (one in zip.entries()) if (!one.isDirectory) names[tidy(one.name)] = one.name } } catch (_: IOException) { throw BookError(tr("Архив не открылся", "The archive did not open", "Мұрағат ашылмады")) } catch (_: IllegalArgumentException) { throw BookError(tr("Архив не открылся", "The archive did not open", "Мұрағат ашылмады")) } }
        fun read(key: String): ByteArray? = try { ZipFile(file).use { zip -> val one = zip.getEntry(names[key] ?: return null) ?: return null; if (one.size > 40_000_000) null else zip.getInputStream(one).use { input -> input.readBytes() } } } catch (_: IOException) { null }
        fun find(vararg paths: String): String? {
            for (path in paths) { if (path.isEmpty()) continue; if (path in names) return path; names.keys.firstOrNull { it.equals(path, true) }?.let { return it } }
            for (path in paths.filter { it.isNotEmpty() }.sortedBy { it.length }) names.keys.filter { it.endsWith("/$path", true) }.singleOrNull()?.let { return it }
            return null
        }
    }

    private fun archive(file: File, name: String): OpenBook {
        val files = Files(file)
        val box = files.names.keys.firstOrNull { it.equals("META-INF/container.xml", true) } ?: files.names.keys.firstOrNull { it.endsWith("/META-INF/container.xml", true) }
        if (box == null) {
            val inner = files.names.keys.firstOrNull { it.endsWith(".fb2", true) } ?: throw BookError(tr("В архиве нет книги. Подойдут EPUB, FB2, TXT и PDF.", "There is no book in the archive. EPUB, FB2, TXT and PDF will do.", "Мұрағатта кітап жоқ. EPUB, FB2, TXT және PDF жарайды."))
            return fiction(files.read(inner) ?: ByteArray(0), name)
        }
        val broken = tr("В EPUB нет оглавления", "The EPUB has no contents", "EPUB-та мазмұн жоқ")
        val listed = Regex("full-path\\s*=\\s*[\"']([^\"']+)").find(decode(files.read(box) ?: ByteArray(0)))?.groupValues?.get(1) ?: throw BookError(broken)
        val main = files.find(tidy(box.dropLast("META-INF/container.xml".length) + listed), tidy(listed)) ?: throw BookError(broken)
        val doc = Jsoup.parse(decode(files.read(main) ?: ByteArray(0)), "", Parser.xmlParser())
        val items = LinkedHashMap<String, Spine>()
        for (one in doc.all("item")) { val href = one.attr("href").substringBefore('#'); if (one.attr("id").isNotEmpty() && href.isNotBlank()) items[one.attr("id").trim().lowercase()] = Spine(href.trim(), one.attr("media-type").trim().lowercase()) }
        fun spine(hidden: Boolean) = doc.all("itemref").filter { hidden || it.attr("linear").lowercase() != "no" }.mapNotNull { items[it.attr("idref").trim().lowercase()] }.filter(::content)
        var chapters = load(files, spine(false).ifEmpty { spine(true) }, main, name)
        fun rich(all: List<BookChapter>) = all.any { chapter -> chapter.parts.sumOf { it.text.length } >= 40 }
        fun letters(all: List<BookChapter>) = all.sumOf { chapter -> chapter.parts.sumOf { it.text.length } }
        for (other in listOf({ contents(files, main) }, { files.names.keys.filter { Regex("\\.(xhtml|html|htm)$", RegexOption.IGNORE_CASE).containsMatchIn(it) && !Regex("(^|/)(toc|nav|navigation|cover|wrap\\d*|title[-_]?page)\\b", RegexOption.IGNORE_CASE).containsMatchIn(it) }.sorted().map { Spine("/$it", "") } }))
            if (!rich(chapters)) load(files, other(), main, name).let { if (letters(it) > letters(chapters)) chapters = it }
        if (chapters.isEmpty()) throw BookError(if (files.find("META-INF/encryption.xml")?.let(files::read)?.let(::decode)?.contains("EncryptedData", true) == true) tr("Книга с защитой магазина: текст закрыт, здесь её не открыть.", "The book is locked by its shop, it cannot be opened here.", "Кітап дүкен қорғауымен жабылған, мұнда ашылмайды.") else tr("В книге не нашлось текста", "There is no text in the book", "Кітапта мәтін табылмады"))
        fun meta(tag: String) = doc.all(tag).firstOrNull { one -> one.parents().none { it.local == "manifest" } }.words()
        val marked = doc.all("meta").firstOrNull { it.attr("name").lowercase() == "cover" }?.attr("content")?.trim()?.lowercase()?.let(items::get)?.href ?: doc.all("item").firstOrNull { "cover-image" in it.attr("properties") }?.attr("href")
        val cover = marked?.let { files.find(beside(main, it), tidy(it)) }?.let(files::read)
        return OpenBook(meta("title").ifEmpty { fileTitle(name) }.take(180), doc.all("creator").map { it.words() }.filter { it.isNotEmpty() }.take(3).joinToString(", ").take(180), meta("language"), "epub", cover, chapters.take(500)) { files.read(it) }
    }
    private fun content(item: Spine): Boolean {
        val href = item.href.lowercase().substringBefore('?')
        val page = Regex("\\.(xhtml|html|htm|xml|svg|txt|fb2)$").containsMatchIn(href)
        return when { href.endsWith(".ncx") || href.endsWith(".css") || "dtbncx" in item.type || "css" in item.type || "font" in item.type -> false; item.type.startsWith("image/") && !href.endsWith(".svg") -> false; "octet-stream" in item.type -> page; else -> page || Regex("html|xml|svg|text/plain|fictionbook").containsMatchIn(item.type) }
    }
    /** The list of chapters from the old kind of contents (NCX), else from the page with them. */
    private fun contents(files: Files, main: String): List<Spine> {
        val old = files.names.keys.firstOrNull { it.endsWith(".ncx", true) }
        if (old != null) Jsoup.parse(decode(files.read(old) ?: ByteArray(0)), "", Parser.xmlParser()).all("navpoint").mapNotNull { one -> one.first("content")?.attr("src")?.takeIf { it.isNotEmpty() }?.let { Spine("/" + beside(old, it), "", one.first("text").words()) } }.takeIf { it.isNotEmpty() }?.let { return it }
        val nav = files.names.keys.firstOrNull { Regex("(^|/)nav[^/]*\\.(xhtml|html|htm)$", RegexOption.IGNORE_CASE).containsMatchIn(it) } ?: return emptyList()
        return Jsoup.parse(decode(files.read(nav) ?: ByteArray(0))).select("a[href]").map { Spine("/" + beside(nav, it.attr("href")), "", it.text()) }.filter { "://" !in it.href }
    }
    private fun load(files: Files, items: List<Spine>, main: String, name: String): List<BookChapter> {
        val out = ArrayList<BookChapter>()
        val seen = HashSet<String>()
        for (item in items) {
            val key = files.find(beside(main, item.href), tidy(item.href)) ?: continue
            if (!seen.add(key)) continue
            val bytes = files.read(key) ?: continue
            val source = decode(bytes)
            if ("<fictionbook" in source.take(400).lowercase()) { try { out += fiction(bytes, name).chapters } catch (_: BookError) { }; continue }
            // Self-closed tags of XHTML confuse a reader of HTML: an empty title or script would swallow the whole page.
            val page = Jsoup.parse(source.replace(Regex("<(title|script|style|a|div|p|span|i|b|em|strong)\\b([^<>]*)/>", RegexOption.IGNORE_CASE), "<$1$2></$1>"))
            val parts = Writer { src -> if (src.startsWith("data:")) null else files.find(beside(key, src), tidy(src))?.takeIf { !it.endsWith(".svg", true) } }.apply { inside(page.body(), emptySet()) }.end()
            if (parts.isEmpty()) continue
            val heading = page.select("h1, h2, h3").firstOrNull().words().take(80)
            out += BookChapter(heading.ifEmpty { item.title }.ifEmpty { tr("Глава", "Chapter", "Тарау") + " ${out.size + 1}" }, parts)
        }
        return out
    }
}
