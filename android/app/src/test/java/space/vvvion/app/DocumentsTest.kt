package space.vvvion.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentsTest {
    @get:Rule val room = TemporaryFolder()
    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayInputStream(ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { zip -> for ((name, bytes) in files) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } } }.toByteArray())
    private fun sample(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!
    private fun office(name: String): String { val root = room.newFolder(); unpack(sample(name), root, 4000); return officeHtml(root)!! }

    @Test fun `an archive never writes outside of its folder`() {
        val root = room.newFolder("in")
        assertEquals(listOf("a/index.html"), unpack(zip("../evil.txt" to byteArrayOf(1), "a/../../evil.txt" to byteArrayOf(1), "/etc/evil" to byteArrayOf(1), "..\\evil.txt" to byteArrayOf(1), "__MACOSX/a/._index.html" to byteArrayOf(1), "a/index.html" to byteArrayOf(1)), root))
        assertEquals(setOf("in"), room.root.list()!!.toSet())
    }
    @Test fun `an archive that grows too much is refused`() {
        try { unpack(zip("bomb" to ByteArray(2_000_000)), room.newFolder(), bytes = 1_000_000); fail() } catch (_: DocLimit) { }
        try { unpack(zip("1" to byteArrayOf(1), "2" to byteArrayOf(1), "3" to byteArrayOf(1)), room.newFolder(), files = 2); fail() } catch (_: DocLimit) { }
    }
    @Test fun `a folder opens with its main page`() {
        assertEquals("site/index.html", firstPage(listOf("site/deep/index.html", "site/about.html", "site/index.html")))
        assertEquals("b/about.htm", firstPage(listOf("b/style.css", "b/about.htm")))
        assertNull(firstPage(listOf("a.css")))
    }
    @Test fun `kinds are told by names`() {
        assertEquals(DocKind.PDF, docKind("Отчёт.PDF")); assertEquals(DocKind.TABLE, docKind("a.csv")); assertEquals(DocKind.TEXT, docKind("app.kt")); assertNull(docKind("setup.apk"))
        assertTrue(Viewer.can("index.html")); assertFalse(Viewer.can("photo.jpg"))
    }
    @Test fun `tables keep quotes and lines`() {
        assertEquals(listOf(listOf("a", "b"), listOf("x;\n\"y\"", "2")), tableRows("a;b\r\n\"x;\n\"\"y\"\"\";2\r\n", false))
        assertTrue(tableHtml(listOf(listOf("<script>"))).contains("&lt;script&gt;"))
    }
    @Test fun `word, sheets and slides are read`() {
        val plan = office("plan.docx")
        for (part in listOf("<h1>План запуска</h1>", "<b>переезжает</b>", "<li>Скопировать базу</li>", "<img src=\"/word/media/", "<td><p>Копия базы</p></td>")) assertTrue(part + " in " + plan, part in plan)
        val budget = office("budget.xlsx")
        for (part in listOf("<h2>Бюджет</h2>", "<td>1250.5</td>", "<td>0.3</td>", "<td>далеко</td>", "Готово &lt;ok&gt;")) assertTrue(part + " in " + budget, part in budget)
        val deck = office("deck.pptx")
        assertEquals(2, Regex("<section>").findAll(deck).count()); assertTrue(deck, deck.indexOf("Первый слайд") < deck.indexOf("Второй слайд") && "Тезис &amp; вывод" in deck)
    }
    @Test fun `circles and stickers`() {
        val circle = ChatFile("1", "circle-23.mp4", "video/mp4", 1)
        assertTrue(circle.round); assertEquals(23, roundSeconds(circle.name)); assertFalse(circle.copy(name = "holiday.mp4").round); assertEquals("circle-60.mp4", roundName(75f))
        assertEquals("/stickers/neko-hello-v1.webp", stickerAddress("neko-hello")); assertEquals("\uD83D\uDE00", stickerAddress("1F600")); assertEquals("\u2764\uFE0F", stickerGlyph("2764")); assertEquals("", stickerGlyph("cosmo-1"))
    }
    @Test fun `own stories first, then new ones`() {
        fun row(id: String, who: String, at: String, seen: Boolean) = """{"id":"$id","author":{"id":"$who","name":"$who","image":null},"kind":"photo","createdAt":"2026-12-26T$at:00.000Z","seen":$seen}"""
        val piles = storyPiles(org.json.JSONObject("""{"viewerId":"me","stories":[${row("1", "a", "09:00", true)},${row("2", "b", "07:00", true)},${row("3", "b", "08:00", false)},${row("4", "me", "01:00", true)}]}"""))
        assertEquals(listOf("me", "b", "a"), piles.map { it.author.id }); assertEquals(1, piles[1].first); assertTrue(piles[0].mine)
    }
}
