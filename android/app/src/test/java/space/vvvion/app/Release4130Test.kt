package space.vvvion.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Release4130Test {
    @Before fun russian() { ownLang = "ru" }
    @After fun free() { ownLang = "" }

    @Test fun `one step back from a section inside the services leads to the services`() {
        for (section in listOf("play", "bank", "shop", "weather", "fx", "disk", "projects", "studio")) {
            val order = TabOrder()
            order.visit("services"); order.visit(section)
            assertEquals(section, "services", order.leave(section))
        }
    }
    @Test fun `a section opened straight from another tab leads back to that tab`() {
        val order = TabOrder()
        order.visit("projects")
        assertEquals("ai", order.leave("projects"))
        order.visit("ai"); order.visit("profile"); order.visit("bank")
        // The page says where it is more than once.
        order.visit("bank")
        assertEquals("profile", order.leave("bank"))
        order.visit("profile")
        assertEquals("ai", order.leave("profile"))
    }
    @Test fun `forge goes up to the projects and then where the projects were opened from`() {
        val order = TabOrder()
        order.visit("projects"); order.visit("forge")
        assertEquals("projects", order.leave("forge"))
        order.visit("projects")
        assertEquals("ai", order.leave("projects"))
    }
    @Test fun `the first screen of the services forgets the way around it`() {
        val order = TabOrder()
        order.visit("bank"); order.visit("services"); order.visit("bank")
        assertEquals("services", order.leave("bank"))
    }
    @Test fun `the wallet, the shop, the weather and the rates are screens of the app`() {
        for ((address, section) in listOf("/?place=bank" to "bank", "/c/bank?lang=en" to "bank", "/?place=shop" to "shop", "/?place=services&svc=weather" to "weather", "/?place=services&svc=fx&lang=kk" to "fx"))
            assertEquals(address, ChatPlace.Inner(section), chatPlace("https://vvvion.space$address"))
        // Paying, one thing of the shop and the whole page stay on the site.
        for (address in listOf("/?place=bank&topup=abc", "/?place=bank&web=1", "/?place=shop&s=premium", "/?place=services&svc=weather&web=1", "/?place=services&svc=calendar")) assertNull(address, chatPlace("https://vvvion.space$address"))
    }
    @Test fun `the downloads of the apps are not a section of the app`() {
        assertEquals(ChatPlace.Services, chatPlace("https://vvvion.space/?place=apps"))
        assertEquals(listOf("bank"), readPlaces(JSONArray("""[{"id":"apps","title":"Приложения","path":"/?place=apps"},{"id":"bank","title":"Кошелёк","path":"/?place=bank"}]""")).map { it.id })
    }
    @Test fun `the wallet is read as the server sends it`() {
        val purse = readPurse(JSONObject("""{"balance":1240,"rate":{"baseVubPerRub":10},"history":[{"id":"a","kind":"out","amount":300,"at":"2026-12-26T06:00:00.000Z","title":"Место"},{"id":"b","kind":"in","amount":50,"at":"2026-12-25T06:00:00.000Z","title":""}],"invite":{"code":null,"earned":0}}"""))
        assertEquals(1240L, purse.balance); assertEquals(listOf(true, false), purse.history.map { it.out }); assertNull(purse.code); assertEquals(10.0, purse.rate, 0.0)
        assertEquals(listOf("1 вубль", "22 вубля", "11 вублей", "1 240 вублей"), listOf(1L, 22L, 11L, 1240L).map { vubles(it).replace('\u00a0', ' ') })
    }
    @Test fun `the things of the shop keep their character`() {
        val wares = readWares(JSONObject("""{"items":[{"sku":"premium","title":"Premium","price":900,"section":"subs","note":"30 дней"},{"sku":"persona:captain","title":"Капитан","price":0,"section":"look","note":"x"},{"sku":"","title":"?"}]}"""))
        assertEquals(listOf(null, "captain"), wares.map { it.persona })
        ownLang = "en"
        assertEquals("30 days", wareNote("30 дней")); assertEquals("2 GB, 30 days", wareNote("2 ГБ, 30 дней"))
    }
    @Test fun `money is exchanged through the rouble`() {
        val rates = readRates(JSONArray("""[{"code":"USD","value":0.0125},{"code":"KZT","value":6},{"code":"BAD","value":0},{"code":"X","value":1}]"""))
        assertEquals(setOf("USD", "KZT"), rates.keys)
        assertEquals(80.0, exchange(1.0, "USD", BASE, rates)!!, 1e-9); assertEquals(480.0, exchange(1.0, "USD", "KZT", rates)!!, 1e-9); assertNull(exchange(1.0, "EUR", BASE, rates))
        assertEquals("1 234,50", sumText(1234.5).replace('\u00a0', ' ')); assertEquals("0,0125", sumText(.0125))
    }
    @Test fun `the weather of a day has a sign for it`() {
        assertNull(readSky(null))
        val sky = readSky(JSONObject("""{"city":"Алматы","temp":-4,"feels":-8,"wind":11,"humidity":70,"code":338,"days":[{"date":"2026-12-28","min":-9,"max":-2,"code":113}]}"""))
        assertNotNull(sky); assertEquals("snow", skyKind(sky!!.code)); assertEquals("sun", skyKind(sky.days.single().code)); assertEquals("cloud", skyKind(1))
        assertEquals(listOf("−4°", "0°", "+7°"), listOf(-4, 0, 7).map(::degrees))
    }
    @Test fun `the site is asked for a step back only when it has one of its own`() {
        // Its lowest layer leads out of the section to the talk with the AI and always says that it has handled the step.
        assertTrue(MainActivity.BACK_SECTION_JS.contains("vvNest")); assertTrue(MainActivity.BACK_SECTION_JS.contains("[data-circle]")); assertFalse(MainActivity.BACK_JS.contains("vvNest"))
    }
}
