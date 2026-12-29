package space.vvvion.app

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Release4180Test {
    @Before fun russian() { ownLang = "ru" }
    @After fun free() { ownLang = "" }

    /** rounds.txt was played by src/lib/games/run.ts of the site: any other end of a round here would make it void on the server. */
    private fun look(run: Run): String = when (run) {
        is SnakeRun -> run.body.flatMap { listOf(it.first, it.second) } + listOf(run.apple.first, run.apple.second, if (run.dead) 1 else 0)
        is MineRun -> run.cells.map { (if (it.mine) 100 else 0) + (if (it.open) 50 else 0) + (if (it.flag) 20 else 0) + it.near }
        is TilesRun -> run.board
        is GardenRun -> run.board + run.turns
        is BlocksRun -> run.field.flatten() + listOf(run.piece.kind, run.piece.x, run.piece.y, run.lines, if (run.full) 1 else 0)
        is SlideRun -> run.board + run.steps
        else -> emptyList()
    }.joinToString(",")
    @Test fun `every round goes here exactly as on the server`() {
        val rounds = javaClass.getResource("/rounds.txt")!!.readText().trim().lines()
        assertEquals(30, rounds.size)
        for (line in rounds) { val (game, seed, log, score, won, start) = line.split('|'); val end = line.split('|')[6]
            val run = Run.of(game, seed.toLong())
            assertEquals("$game $seed at the start", start, look(run))
            val width = when (game) { "mine" -> 3; "garden" -> 4; "slide" -> 2; else -> 1 }
            for (move in log.chunked(width)) assertTrue("$game $seed: $move", run.play(move))
            assertEquals("$game $seed", end, look(run)); assertEquals(score.toInt(), run.score); assertEquals(won == "1", run.won); assertEquals(log, run.log)
        }
    }
    private operator fun <T> List<T>.component6() = this[5]

    @Test fun `an impossible move is not written down`() {
        val run = Run.of("slide", 5)
        assertFalse(run.play("99")); assertFalse(run.play("x")); assertEquals("", run.log)
        assertFalse(Run.of("garden", 5).play("0035"))
    }
    @Test fun `the stall merges, rests and survives a restart`() {
        val now = 1_000_000_000L
        val table = StallTable.fresh(now)
        assertEquals(StallTable.CELLS, table.cells.size); assertNull(table.cells[0])
        val merged = table.moved(1, 2)
        assertNull(merged.cells[1]); assertEquals(StallWare("bake", 2), merged.cells[2])
        assertEquals("the bag is not a place for things", table, table.moved(1, 0))
        assertEquals(StallTable.CELLS, StallTable.read(merged.json(), now).cells.size); assertEquals(merged, StallTable.read(merged.json(), now))
        val tired = table.copy(energy = 3, energyAt = now)
        assertEquals(5, tired.rested(now + 2 * StallTable.REST + 10).energy); assertEquals(StallTable.ENERGY, tired.rested(now + 99 * StallTable.REST).energy)
        assertEquals("a clock moved back does not stop the bag", 3, tired.rested(now - 5_000).energy); assertEquals(now - 5_000, tired.rested(now - 5_000).energyAt)
        assertEquals(StallTable.CELLS, StallTable.read("{", now).cells.size)
    }
    private fun file(name: String, bytes: ByteArray) = File.createTempFile("book", name).apply { writeBytes(bytes); deleteOnExit() }
    @Test fun `FB2 becomes chapters with marks, pictures and an author`() {
        val text = """<?xml version="1.0" encoding="windows-1251"?><FictionBook xmlns:l="http://www.w3.org/1999/xlink"><description><title-info><author><first-name>Анна</first-name><last-name>Северная</last-name></author><book-title>Маяк</book-title><lang>ru</lang><coverpage><image l:href="#c.jpg"/></coverpage></title-info></description>
            <body><section><title><p>Первая</p></title><p>Он <emphasis>долго</emphasis> молчал.</p><image l:href="#c.jpg"/><section><title><p>Внутри</p></title><p>Ещё.</p></section></section></body><binary id="c.jpg" content-type="image/jpeg">AQID
            BA==</binary></FictionBook>"""
        val book = BookText.open(file(".fb2", text.toByteArray(charset("windows-1251"))), "m.fb2")
        assertEquals("Маяк", book.title); assertEquals("Анна Северная", book.author); assertEquals("fb2", book.format); assertArrayEquals(byteArrayOf(1, 2, 3, 4), book.cover)
        assertEquals(listOf("Первая", "Внутри"), book.chapters.map { it.title })
        val parts = book.chapters[0].parts
        assertEquals(listOf("h", "p", "img"), parts.map { it.kind }); assertEquals("Он долго молчал.", parts[1].text)
        assertEquals("долго", parts[1].marks.single().let { parts[1].text.substring(it.from, it.to) })
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), book.picture(parts[2].image))
    }
    @Test fun `EPUB keeps the order of the spine and finds its pictures`() {
        val zip = java.io.ByteArrayOutputStream()
        ZipOutputStream(zip).use { out -> fun put(name: String, text: String) { out.putNextEntry(ZipEntry(name)); out.write(text.toByteArray()); out.closeEntry() }
            put("META-INF/container.xml", """<container><rootfiles><rootfile full-path="OEBPS/a.opf"/></rootfiles></container>""")
            put("OEBPS/a.opf", """<package xmlns:dc="x"><metadata><dc:title>Дороги</dc:title><dc:creator>Илья</dc:creator><meta name="cover" content="pic"/></metadata><manifest><item id="two" href="t/2.xhtml" media-type="application/xhtml+xml"/><item id="one" href="t/1.xhtml" media-type="application/xhtml+xml"/><item id="pic" href="i/c.png" media-type="image/png"/></manifest><spine><itemref idref="one"/><itemref idref="two"/></spine></package>""")
            put("OEBPS/t/1.xhtml", """<html><head><title/></head><body><h1>Начало</h1><p>Первый <b>важный</b> абзац, и он достаточно длинный, чтобы быть текстом.</p><img src="../i/c.png"/></body></html>""")
            put("OEBPS/t/2.xhtml", """<html><body><div>Второй &amp; последний.</div></body></html>"""); put("OEBPS/i/c.png", "png") }
        val book = BookText.open(file(".epub", zip.toByteArray()), "d.epub")
        assertEquals("Дороги", book.title); assertEquals("Илья", book.author); assertEquals("png", book.cover?.let { String(it) })
        assertEquals(listOf("Начало", "Глава 2"), book.chapters.map { it.title }); assertEquals("Второй & последний.", book.chapters[1].parts.single().text)
        assertEquals("png", book.picture(book.chapters[0].parts.last().image)?.let { String(it) })
    }
    @Test fun `plain text is cut by its headings and the place is kept by letters`() {
        val book = BookText.plain("Глава 1\n\nОдин.\n\nДва.\nСтрока.\n\nГлава 2\n\nТри.", "old_book.txt")
        assertEquals("old book", book.title); assertEquals(listOf("Глава 1", "Глава 2"), book.chapters.map { it.title })
        val chapter = BookChapter("", listOf(BookPart("p", "x".repeat(100)), BookPart("p", "x".repeat(300))))
        assertEquals(1 to .5f, chapterSpot(chapter, chapterRatio(chapter, 1, .5f))); assertEquals(0 to 0f, chapterSpot(chapter, 0f)); assertEquals(1, chapterSpot(chapter, 1f).first)
        assertEquals("Имя", BookText.fileTitle("Имя.fb2.zip"))
    }
    @Test fun `the rooms have their own addresses`() {
        assertEquals(ChatPlace.Inner("play", "listen"), chatPlace("https://vvvion.space/?place=play&view=listen"))
        assertEquals(ChatPlace.Inner("play", "", "0f0f0f0f-aaaa-bbbb-cccc-0123456789ab"), chatPlace("/?place=play&book=0f0f0f0f-aaaa-bbbb-cccc-0123456789ab"))
        assertNull(chatPlace("/?place=play&view=other")); assertNull(chatPlace("/?place=play&view=listen&desk=1"))
    }
    @Test fun `the hall is read from the answer of the server`() {
        val arena = readArena(JSONObject("""{"game":"snake","endsAt":5,"triesLeft":3,"best":null,"points":0,"streak":{"days":2,"freezes":0,"doneToday":true},"quests":[{"id":"daily","now":0,"goal":1,"pay":5,"done":false}],"today":[{"place":1,"id":"a","name":"A","image":null,"score":7,"me":true}],"week":[],"weekEndsAt":9,"prize":null}"""))
        assertNull(arena.best); assertNull(arena.prize); assertEquals(7, arena.today.single().score); assertEquals(5L, arena.endsAt)
        assertEquals(RADIO.size, RADIO.map { it.stream }.toSet().size)
    }
}
