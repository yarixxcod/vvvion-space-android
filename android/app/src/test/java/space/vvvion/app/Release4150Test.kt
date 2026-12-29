package space.vvvion.app

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.InputStream
import java.net.ServerSocket
import java.net.SocketException
import kotlin.concurrent.thread

class Release4150Test {
    @Before fun russian() { ownLang = "ru" }
    @After fun free() { ownLang = "" }

    @Test fun `the pace leaves out the warming up of the line`() {
        val marks = listOf(SpeedMark(1_000.0, 100_000), SpeedMark(1_500.0, 500_000), SpeedMark(5_000.0, 4_875_000))
        assertEquals(10.0, pace(marks), .01)
        assertEquals(0.0, pace(emptyList()), .0)
        assertEquals(2.0, middle(listOf(9.0, 1.0, 2.0)), .0); assertEquals(1.5, middle(listOf(1.0, 2.0)), .0)
        assertEquals(3.0, wobble(listOf(10.0, 14.0, 12.0))!!, .0); assertNull(wobble(listOf(1.0)))
        assertEquals(0f, onDial(0.0), 0f); assertEquals(1f, onDial(5_000.0), 0f)
        assertTrue(onDial(10.0) > .3f && onDial(100.0) > onDial(10.0))
    }
    @Test fun `a slow line is not promised films`() {
        val poor = goodFor(Speed(3.0, .5, 40.0, 5.0, 900.0)); val fine = goodFor(Speed(300.0, 90.0, 12.0, 2.0, 30.0))
        assertEquals(0, poor["hd"]); assertEquals(0, poor["games"]); assertEquals(0, poor["calls"])
        assertTrue(fine.values.all { it == 2 })
    }
    /** A server that gives and takes as much as it is asked, on this very machine. */
    @Test(timeout = 60_000) fun `the test measures both ways and stops at its limit`() {
        val server = ServerSocket(0)
        thread(isDaemon = true) { try { while (true) { val socket = server.accept(); thread(isDaemon = true) { try { socket.use {
            val input = it.getInputStream().buffered(); val output = it.getOutputStream()
            while (true) {
                val first = line(input) ?: break; var length = 0L
                while (true) { val header = line(input) ?: break; if (header.isEmpty()) break; if (header.startsWith("content-length:", true)) length = header.substringAfter(':').trim().toLong() }
                val piece = ByteArray(16_384)
                while (length > 0) { val got = input.read(piece, 0, minOf(length, piece.size.toLong()).toInt()); if (got < 0) break; length -= got }
                var size = Regex("bytes=(\\d+)").find(first)?.groupValues?.get(1)?.toLong() ?: 0
                output.write("HTTP/1.1 200 OK\r\nContent-Length: $size\r\ncf-meta-city: Almaty\r\ncf-meta-colo: ALA\r\n\r\n".toByteArray())
                while (size > 0) { val count = minOf(size, piece.size.toLong()).toInt(); output.write(piece, 0, count); size -= count }
                output.flush()
            }
        } } catch (_: java.io.IOException) { } } } } catch (_: SocketException) { } }
        val plan = SpeedPlan(3, 3, 1_000_000, 12_000_000, 6_000_000)
        val phases = mutableSetOf<String>()
        val speed = runBlocking { SpeedTest("http://127.0.0.1:${server.localPort}").run(plan) { phase, _, _ -> synchronized(phases) { phases += phase } } }
        server.close()
        assertEquals(setOf("ping", "down", "up"), phases)
        assertTrue("$speed", speed.down!! > 1 && speed.up!! > 1 && speed.ping!! >= 0)
        assertTrue("$speed", speed.spent in 1_000_000..19_000_000)
        assertEquals("Almaty, ALA", speed.place)
    }
    private fun line(input: InputStream): String? { val out = StringBuilder(); while (true) { val sign = input.read(); if (sign < 0) return null; if (sign == '\n'.code) return out.toString().trimEnd('\r'); out.append(sign.toChar()) } }

    @Test fun `news without a real address are left out and a saved one comes back whole`() {
        val rows = readNews(JSONArray("""[{"id":"1","title":"Первая","url":"https://a.example/1","source":"A","country":"KZ","publishedAt":"2026-12-29T07:40:00Z","image":"https://a.example/1.jpg","description":"Да"},{"id":"2","title":"Чужая","url":"javascript:alert(1)"},{"id":"3","title":" ","url":"https://a.example/3"},{"id":"4","title":"Без фото","url":"https://a.example/4","image":"http://a.example/x.jpg"}]"""))
        assertEquals(listOf("1", "4"), rows.map { it.id })
        assertTrue(rows[0].at > 0); assertEquals("", rows[1].image)
        assertEquals(rows, readNews(JSONArray().apply { rows.forEach { put(it.keep()) } }))
    }
    @Test fun `the new screens have addresses`() {
        assertEquals(ChatPlace.Inner("speed"), chatPlace("https://vvvion.space/?place=services&svc=speed"))
        assertEquals(ChatPlace.Inner("news"), chatPlace("/?place=services&svc=news"))
        assertEquals("Скорость интернета", sectionTitle("speed")); assertEquals("Новости", sectionTitle("news"))
    }
    @Test fun `the second step is read and its codes are checked`() {
        val held = readHeld(JSONObject("""{"secondStep":true,"ticket":"abc","ways":["mail","spare","sms"]}"""))!!
        assertEquals(listOf("mail", "spare"), held.ways)
        assertNull(readHeld(JSONObject("""{"token":"x","user":{}}""")))
        assertNull(readSecond(null)); assertNull(readSecond(JSONObject()))
        assertEquals(listOf("app", "spare"), readSecond(JSONObject("""{"on":true,"app":true,"mail":false,"spare":3,"password":true,"email":"a@b.c","trusted":2}"""))!!.ways)
        assertEquals("123456", codeTyped("123 456 7", "app")); assertTrue(codeReady("123456", "app")); assertFalse(codeReady("12345", "mail"))
        assertEquals("ab3de-fg4hj", codeTyped("AB3DE-FG4HJ ", "spare")); assertTrue(codeReady("ab3de-fg4hj", "spare")); assertFalse(codeReady("ab3de", "spare"))
    }
}
