package space.vvvion.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeChatsTest {
    @Test fun `only addresses the chats can show leave the page`() {
        assertEquals(ChatPlace.Ai(), chatPlace("https://vvvion.space/"))
        assertEquals(ChatPlace.Ai(), chatPlace("https://vvvion.space/?app=1&lang=ru"))
        assertEquals(ChatPlace.Ai("chat-0001"), chatPlace("https://vvvion.space/?chat=chat-0001"))
        assertEquals(ChatPlace.People(), chatPlace("https://vvvion.space/?place=chat"))
        assertEquals(ChatPlace.People("room-0001"), chatPlace("https://vvvion.space/messages/room-0001"))
        assertEquals(ChatPlace.People("room-0001"), chatPlace("https://vvvion.space/?place=chat&room=room-0001&lang=kk"))
        assertEquals(ChatPlace.Feed(), chatPlace("https://vvvion.space/?place=feed"))
        assertEquals(ChatPlace.Feed("00000000-0000-4000-8000-000000000001"), chatPlace("https://vvvion.space/c/feed?post=00000000-0000-4000-8000-000000000001"))
        for (page in listOf(null, "about:blank", "https://vvvion.space.evil.example/", "https://example.com/", "https://vvvion.space/?place=play", "https://vvvion.space/?place=feed&x=1", "https://vvvion.space/?new=1", "https://vvvion.space/login",
            "https://vvvion.space/?place=chat&story=1", "https://vvvion.space/#circle-invite=x", "https://vvvion.space/messages/$AGENT_ROOM", "https://vvvion.space/?place=chat&room=$AGENT_ROOM")) assertNull(page, chatPlace(page))
    }
    @Test fun `server time is read with and without a zone`() {
        assertEquals(1798225392123L, serverTime("2026-12-25 19:03:12.123456+00"))
        assertEquals(1798225392000L, serverTime("2026-12-26 00:03:12+05"))
        assertEquals(1798225392000L, serverTime("2026-12-26 00:33:12+05:30"))
        assertEquals(1798225392120L, serverTime("2026-12-25T19:03:12.12Z"))
        assertEquals(0L, serverTime("yesterday"))
    }
    @Test fun `events are put together from lines`() {
        val reader = EventReader()
        val lines = listOf("retry: 3000", ": connected", "", "id: a.1", "data: {\"delta\":\"При\"}", "", "event: step", "data: one", "data: two", "", ": ping", "")
        val events = lines.mapNotNull(reader::line)
        assertEquals(listOf(ServerEvent("", "{\"delta\":\"При\"}", "a.1"), ServerEvent("step", "one\ntwo", "a.1")), events)
    }
    @Test fun `an answer grows from events and ends once`() {
        var turn = AiTurn("a", false, "", 1, live = true)
        fun next(name: String, data: String) = applyEvent(turn, ServerEvent(name, data, ""))
        turn = next("", "{\"delta\":\"При\"}")!!; turn = next("", "{\"delta\":\"вет\"}")!!
        turn = next("step", "{\"id\":\"s\",\"label\":\"Ищу\",\"status\":\"running\"}")!!; turn = next("step", "{\"id\":\"s\",\"label\":\"Ищу\",\"status\":\"done\"}")!!
        turn = next("", "{\"usage\":{\"in\":1,\"out\":2}}")!!; turn = next("", "not json")!!
        assertEquals("Привет", turn.text)
        assertEquals(listOf("done"), turn.steps.map { it.status })
        assertNull(next("", "{\"done\":true,\"messageId\":\"a\"}"))
        assertEquals("Лимит", next("error", "{\"message\":\"Лимит\"}")!!.error)
    }
    @Test fun `the model gets whole recent turns and the question last`() {
        val turns = listOf(AiTurn("1", true, "старый вопрос", 1), AiTurn("2", false, "x".repeat(300), 2), AiTurn("3", true, "вопрос", 3), AiTurn("4", false, "", 4, error = "нет"), AiTurn("5", true, "ещё", 5), AiTurn("6", false, "ответ", 6))
        val told = aiHistory(turns, "новый", 60)
        assertEquals(listOf("вопрос", "ещё", "ответ", "новый"), (0 until told.length()).map { told.getJSONObject(it).getString("content") })
        assertEquals("user", told.getJSONObject(0).getString("role"))
        assertEquals("user", told.getJSONObject(told.length() - 1).getString("role"))
    }
    @Test fun `a sent message is shown once and an unsent one stays`() {
        fun row(id: String, at: Long, local: Boolean = false) = Message(id, "u", "n", null, id, true, "", at, local = local)
        val old = listOf(row("m1", 1), row("m2", 2), row("local-1", 3, true), row("local-2", 4, true))
        assertEquals(listOf("m1", "m2", "m3", "local-2"), mergeMessages(old, listOf(row("m2", 2), row("m3", 3)), setOf("local-1")).map { it.id })
        // Deleted for everyone: gone from the latest page, gone here.
        assertEquals(listOf("m1", "m3"), mergeMessages(listOf(row("m1", 1), row("m2", 2), row("m3", 3)), listOf(row("m1", 1), row("m3", 3)), emptySet()).map { it.id })
    }
    @Test fun `commands, links and files are recognised`() {
        assertEquals("", aiCommand(" /ai ")); assertEquals("что решили?", aiCommand("/ии что решили?")); assertNull(aiCommand("/aidan")); assertNull(aiCommand("см. /ai"))
        assertEquals(listOf("https://hh.kz/a", "http://b.kz"), links("Вот https://hh.kz/a, и http://b.kz. https://hh.kz/a"))
        assertEquals("hh.kz/mobile", shortLink("https://www.hh.kz/mobile/"))
        assertTrue(ChatFile("", "nginx.conf", "", 1).readable); assertFalse(ChatFile("", "a.pdf", "application/pdf", 1).readable)
        assertTrue(ChatFile("", "voice.m4a", "audio/mp4", 1).voice); assertFalse(ChatFile("", "invoice.pdf", "application/pdf", 1).voice)
    }
    @Test fun `the theme of the page is taken only when it is complete and of the same kind`() {
        val text = JSONObject().put("light", false).put("bg", "rgb(18, 16, 13)").put("accent", "rgb(233 196 143)").put("fg", "url(x)").toString()
        val dark = ChatPalette.parse(text, false)
        assertEquals(ChatPalette.Dark.fg, dark.fg)
        assertEquals(0xFF12100D.toInt(), cssColor("rgb(18, 16, 13)")); assertNull(cssColor("rgba(1, 2, 3, 0.5)")); assertNull(cssColor("rgb(300, 0, 0)"))
        assertEquals(ChatPalette.Light, ChatPalette.parse(text, true))
        assertEquals(ChatPalette.Dark, ChatPalette.parse("broken", false))
    }
    @Test fun `messages of the mobile API are read`() {
        val m = readMessage(JSONObject("""{"id":"1","userId":"u","name":"A","image":null,"body":"текст","mine":false,"createdAt":"2026-12-25 19:03:12+00","likes":2,"liked":true,"ai":false,"sticker":{"code":"c","url":"/stickers/c.webp","label":"Привет"},"files":[{"id":"f","name":"a.png","mime":"image/png","size":5}],"reactions":[{"reaction":"wow","count":1,"mine":true}],"replyTo":{"id":"0","name":"B","body":"b"},"cards":[]}"""))
        assertEquals("/stickers/c.webp", m.sticker); assertNull(m.image); assertFalse(m.edited); assertEquals(2, m.likes)
        assertTrue(m.files.single().picture); assertEquals("B", m.quote?.name); assertEquals(Reaction("wow", 1, true), m.reactions.single())
    }
    @Test fun `the page tells what its bars show`() {
        val bars = PageBars.parse("""{"v":1,"tabs":"circle","tab":"play","title":"Досуг","head":true,"back":"home","unread":4,"admin":true,"over":true,"low":12,"cover":false}""")!!
        assertEquals(PageBars("circle", "play", "Досуг", true, "home", 4, true, false, 12), bars)
        assertNull(PageBars.parse("""{"v":1,"tabs":"work","tab":"forge","low":null}""")!!.low)
        for (text in listOf(null, "", "null", "[]", """{"v":2}""")) assertNull(PageBars.parse(text))
    }
    @Test fun `pictures keep their shape and albums have full rows`() {
        val (width, height) = shotSize(.46f)
        assertEquals(380f, height, .5f); assertEquals(190f, width, .5f)
        assertEquals(268f, shotSize(1.78f).first, .1f); assertTrue(shotSize(9f).second > 100)
        for (count in 1..10) assertEquals(count, albumRows(count).sum())
    }
    @Test fun `answers are cut into words, stickers and a question`() {
        val card = "```vvvion-question\n{\"v\":1,\"steps\":[{\"id\":\"a\",\"title\":\"Стиль?\",\"type\":\"multi\",\"options\":[{\"label\":\"Строгий\"},{\"label\":\"Игривый\"},]}]}\n```"
        val parts = answerPieces("Привет [[sticker:cosmo-hi]]\n$card")
        assertEquals(listOf("Words", "Sticker", "Ask"), parts.map { it.javaClass.simpleName })
        val question = (parts[2] as AnswerPiece.Ask).question!!
        assertEquals("Строгий", questionAnswer(question, listOf(listOf("Строгий")), listOf("")))
        assertEquals("• Стиль? — Строгий; Игривый; своё: «синий»", questionAnswer(question, listOf(listOf("Строгий", "Игривый")), listOf("синий")))
        assertNull((answerPieces("```vvvion-question\n{\"v\":1").single() as AnswerPiece.Ask).question)
        assertNull(readQuestion("{\"v\":1,\"steps\":[{\"title\":\"x\",\"options\":[]}]}"))
        assertEquals("cosmo-hi", stickerOnly(" [[sticker:cosmo-hi]] ")); assertEquals("/api/sticker/" + "a".repeat(24), stickerAddress("u-" + "a".repeat(24)))
        assertEquals("Итог\nжирный и ссылка", plainText("## Итог\n**жирный** и [ссылка](https://a.b)"))
        assertTrue(speechPieces("Раз. ".repeat(400)).all { it.length <= 900 })
    }
    @Test fun `music and voice are not the same`() {
        assertTrue(ChatFile("", "song.mp3", "audio/mpeg", 1).music); assertFalse(ChatFile("", "voice.ogg", "audio/ogg", 1).music); assertTrue(ChatFile("", "a.mp4", "video/mp4", 1).video)
    }
    @Test fun `a wave keeps its shape`() {
        val wave = waveOf(List(100) { if (it < 50) .1f else .5f }, 4)
        assertEquals(4, wave.size); assertEquals(1f, wave[3], .001f); assertTrue(wave[0] < .4f)
    }
}
