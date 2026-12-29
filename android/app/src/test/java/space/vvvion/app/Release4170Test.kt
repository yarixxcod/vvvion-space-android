package space.vvvion.app

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import space.vvvion.app.vpn.twoWeeks

class Release4170Test {
    @Before fun russian() { ownLang = "ru" }
    @After fun free() { ownLang = "" }

    @Test fun `one day of traffic is one narrow column and not the whole card`() {
        val days = twoWeeks(listOf("2026-12-29" to 50L))
        assertEquals(14, days.size); assertEquals("2026-12-16" to 0L, days.first()); assertEquals("2026-12-29" to 50L, days.last())
        assertEquals(listOf(7L, 0L, 5L), twoWeeks(listOf("2027-01-01" to 5L, "2026-12-30" to 7L)).takeLast(3).map { it.second })
        assertEquals(listOf("?" to 1L), twoWeeks(listOf("?" to 1L)))
    }
    @Test fun `a pet is read from the answer of the server`() {
        val pet = readPet(JSONObject("""{"name":"Рыжик","joy":62.5,"mood":"calm","good":80,"favorite":"sushi","treat":null,"caredToday":false,"foods":[{"id":"apple","price":5,"joy":8,"count":0},{"id":"sushi","price":28,"joy":51,"count":2},{"id":"burger","price":null,"joy":27,"count":0}],
            "path":{"day":3,"days":30,"rests":1,"marks":[{"day":3,"vubli":20,"premiumDays":0,"badge":null,"done":true}]},"gained":8,"gifts":[{"day":3,"vubli":20,"premiumDays":0,"badge":null}]}"""))
        assertNull(pet.treat); assertEquals(8, pet.gained); assertEquals(20L, pet.gifts.single().vubli)
        assertEquals("what is in stock stands first, what is not on sale is hidden", listOf("sushi", "apple"), pet.tray.map { it.id })
        assertEquals("До хорошего дня ещё 18 радости", petHint(pet)); assertEquals("День 3 засчитан. До завтра!", petHint(pet.copy(cared = true)))
        assertEquals(0f, readPet(JSONObject()).joy)
    }
    @Test fun `the price in the app is the price of the server`() {
        // The same numbers as in scripts/pet.test.mjs of the site.
        assertEquals(5L, foodCost(5, 1)); assertEquals(48L, foodCost(5, 10)); assertEquals(425L, foodCost(5, 100)); assertEquals(225L, foodCost(5, 50))
        for (price in 1L..40L) for (count in 1..FOOD_AT_ONCE) { val exact = price * count * (100 - foodDiscount(count)) / 100.0; assertEquals(maxOf(1L, Math.ceil(exact - 1e-9).toLong()), foodCost(price, count)) }
    }
    @Test fun `the badge of care and the days are named right`() {
        assertNull(careTitle(6)); assertEquals("Заботливый друг", careTitle(7)); assertEquals("Лучший друг виона", careTitle(31))
        assertEquals(listOf("3 дня заботы", "7 дней заботы", "21 день заботы"), listOf(3, 7, 21).map(::daysOfCare))
        assertTrue(listOf("apple", "strawberry", "banana", "watermelon", "cookie", "milk", "cheese", "donut", "cupcake", "ice-cream", "pizza", "burger", "sushi").map(::foodPicture).toSet().size == 13)
    }
}
