package space.vvvion.app

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Release4140Test {
    @Before fun russian() { ownLang = "ru" }
    @After fun free() { ownLang = "" }

    @Test fun `an ordinary address raises nothing and an odd one is named`() {
        for (address in listOf("https://example.com/a?b=1", "https://www.sberbank.ru/ru", "https://docs.google.com/x", "https://news.google.co.uk/", "https://web.telegram.org/")) assertEquals(address, emptySet<LinkSign>(), linkSigns(address))
        assertEquals(setOf(LinkSign.PLAIN), linkSigns("http://example.com/"))
        assertEquals(setOf(LinkSign.SHORT), linkSigns("https://clck.ru/abc"))
        assertEquals(setOf(LinkSign.FILE), linkSigns("https://example.com/app.apk?x=1"))
        assertEquals(setOf(LinkSign.PLAIN, LinkSign.IP, LinkSign.PORT), linkSigns("http://10.1.1.1:8080/"))
        assertTrue(LinkSign.LIKE in linkSigns("https://sber-bank.login-pay.com/")); assertTrue(LinkSign.LIKE in linkSigns("https://g00gle.com/"))
        assertTrue(LinkSign.PUNY in linkSigns("https://пример.рф/"))
    }
    @Test fun `only an address of the web has a host`() {
        assertEquals("example.com", linkHost("HTTPS://Example.com:443/a")); assertNull(linkHost("tel:+7")); assertNull(linkHost("https://vvvion.space@evil.example/"))
    }
    @Test fun `the warning page of the site gives its inside address`() {
        assertEquals("https://example.com/a?b=2#c", outside("https://vvvion.space/out?url=https%3A%2F%2Fexample.com%2Fa%3Fb%3D2%23c"))
        assertNull(outside("https://example.com/out?url=https%3A%2F%2Fa.example")); assertNull(outside("https://vvvion.space/out?url=javascript%3Aalert(1)")); assertNull(outside("https://vvvion.space/disk"))
    }
    @Test fun `video and voice are sections of the app`() {
        assertEquals(ChatPlace.Inner("studio"), chatPlace("https://vvvion.space/studio")); assertEquals(ChatPlace.Inner("voice"), chatPlace("https://vvvion.space/?place=services&svc=voice"))
        assertNull(chatPlace("https://vvvion.space/studio?web=1"))
        for (section in listOf("studio", "voice")) { val order = TabOrder(); order.visit("services"); order.visit(section); assertEquals("services", order.leave(section)) }
    }
    @Test fun `the wallet knows the bonus, the debt and the packs`() {
        val purse = readPurse(JSONObject("""{"balance":543,"free":43,"number":"48201177","rate":{"baseVubPerRub":10.01},"loan":{"principal":500,"left":500,"dueAt":1798300000000},"promo":{"code":"NY","amount":20,"minRub":300},"history":[],"invite":{"code":"t6cfbw5y","earned":300,"reward":300,"people":[{"id":"a","name":"Аня","image":null}]},
            "topup":{"ready":true,"presets":[{"rub":100,"vubli":1001,"bonusPct":0}],"minRub":50,"maxRub":15000,"tiers":[{"fromRub":50,"vubPerRub":10},{"fromRub":1000,"vubPerRub":11}],"rateVersion":"f1"}}"""))
        assertEquals(43L, purse.free); assertEquals(20, purse.bonus!!.percent); assertEquals(500L, purse.loan!!.left); assertEquals(listOf("Аня"), purse.friends.map { it.name })
        assertEquals(listOf(1000L, 11000L), listOf(100, 1000).map(purse.top!!::vubli))
    }
    @Test fun `a server without the new fields still opens the wallet`() {
        val purse = readPurse(JSONObject("""{"balance":10,"history":[]}"""))
        assertEquals(10L, purse.free); assertNull(purse.top); assertNull(purse.loan); assertNull(purse.bonus)
    }
    @Test fun `the extra limit is shown as two chips`() { assertEquals(listOf("+100 запросов", "+400 тыс. токенов на 24 часа"), boostParts("+100 запросов и +400 тыс. токенов на 24 часа")) }
    @Test fun `the hours ahead begin now and go on tomorrow`() {
        val sky = readSky(JSONObject("""{"city":"А","temp":1,"feels":1,"wind":1,"humidity":1,"code":113,"more":{"pressure":1013},"days":[
            {"date":"2026-12-29","min":0,"max":1,"code":113,"uv":2,"hours":[{"label":"09:00","temp":1,"code":113,"rain":10},{"label":"12:00","temp":2,"code":113,"rain":70},{"label":"15:00","temp":3,"code":113}]},{"date":"2026-12-30","min":0,"max":1,"code":113,"hours":[{"label":"00:00","temp":0,"code":113}]}]}"""))!!
        assertEquals(listOf("12:00", "15:00", "00:00"), hoursAhead(sky.days, 13).map { it.label })
        assertEquals(70, sky.days.first().rain); assertEquals(1013, sky.more!!.pressure); assertNull(sky.more.gust); assertNull(sky.days[1].uv)
    }
    @Test fun `a model of video says what it can do`() {
        val model = readVideoModel(JSONObject("""{"name":"m","displayName":"M","premiumOnly":true,"dailyLimit":3,"caps":{"seconds":[4,8,12],"aspects":["16:9"],"resolutions":["720p"],"first":true,"refs":2}}"""))
        assertEquals(listOf(4, 8, 12), model.can.seconds); assertTrue(model.can.first); assertFalse(model.can.last); assertEquals(8, nearest(model.can.seconds, 7))
        assertEquals(9f / 16, shapeOf("9:16"), 1e-6f); assertEquals(16f / 9, shapeOf(""), 1e-6f)
    }
    @Test fun `the kind of a sound is read from its beginning`() { assertEquals(listOf("ogg", "wav", "mp3", "mp3"), listOf("OggS", "RIFF", "ID3x", "").map { soundKind(it.toByteArray()) }) }
}
