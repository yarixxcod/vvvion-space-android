package space.vvvion.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release450Test {
    @Test fun codeOfAnAnswerThatCanBeSeen() {
        assertEquals("index.html", codeName("html", "<div>1</div>"))
        assertEquals("index.html", codeName("", "<!DOCTYPE html><html></html>"))
        assertEquals("image.svg", codeName("xml", "<?xml version=\"1.0\"?>\n<svg viewBox=\"0 0 1 1\"/>"))
        assertEquals("table.csv", codeName("CSV", "a,b"))
        assertNull(codeName("kotlin", "val a = 1"))
        assertNull(codeName("xml", "<note/>"))
        assertEquals("Магазин & Ко", codeTitle("index.html", "<title>Магазин &amp; Ко</title>"))
    }
    @Test fun stylesAndScriptsOfTheSameAnswerComeAlong() {
        val page = ChatBlock.Code("html", "<!doctype html><html><head><link rel=\"stylesheet\" href=\"css/main.css\"></head><body><h1>1</h1></body></html>")
        val files = pageOf(listOf(page, ChatBlock.Code("css", "h1{color:red}"), ChatBlock.Code("js", "alert(1)"), ChatBlock.Code("bash", "ls")), page, "index.html").toMap()
        assertEquals("h1{color:red}", files["css/main.css"])
        assertEquals("alert(1)", files["vv-0.js"])
        assertTrue(files.getValue("index.html").contains("<script src=\"vv-0.js\"></script></body>"))
        assertTrue(files.getValue("index.html").contains("name=\"viewport\""))
        assertEquals(3, files.size)
    }
    @Test fun aFragmentBecomesAPage() {
        val page = ChatBlock.Code("html", "<p>Привет</p>")
        assertTrue(pageOf(listOf(page), page, "index.html").single().second.startsWith("<!doctype html>"))
    }
    @Test fun aLongPageStaysOnePieceOfCode() {
        val blocks = parseChatMarkdown("Вот:\n\n```html\n" + "<p>строка</p>\n".repeat(4000) + "```\n")
        assertEquals(1, blocks.count { it is ChatBlock.Code })
    }
    @Test fun coloursOfThePhotoEditor() {
        val same = lookMatrix(Look.NONE, Tune())
        for (i in 0 until 20) assertEquals(if (i % 6 == 0) 1f else 0f, same[i], 1e-5f)
        val mono = lookMatrix(Look.MONO, Tune())
        assertEquals(mono[0], mono[5], 1e-5f)
        assertEquals(1f, mono[0] + mono[1] + mono[2], 1e-4f)
        assertTrue(lookMatrix(Look.NONE, Tune(contrast = 60))[4] < 0f)
        assertTrue(lookMatrix(Look.NONE, Tune(warmth = 100)).let { it[0] > 1f && it[12] < 1f })
    }
    @Test fun aCallIsRead() {
        val call = readCall(org.json.JSONObject("""{"id":"c","roomId":"r","video":true,"state":"ringing","reason":null,"mine":false,"peer":{"id":"u","name":"Анна","image":null}}"""))
        assertEquals("Анна", call.peer.name); assertTrue(call.video); assertFalse(call.mine); assertNull(call.reason)
        assertEquals("0:07", clock(7_400)); assertEquals("1:02:05", clock(3_725_000))
    }
}
