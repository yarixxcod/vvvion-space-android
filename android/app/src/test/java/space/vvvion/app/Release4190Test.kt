package space.vvvion.app

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import space.vvvion.app.vpn.pulseTop
import space.vvvion.app.vpn.trafficDays

class Release4190Test {
    private val looks = JSONArray(String(javaClass.getResourceAsStream("/looks.json")!!.readBytes()))

    /** looks.json was made by look-core.ts of the site: what the server keeps, the phone reads. */
    @Test fun `the code of a look is read whole`() {
        for (at in 0 until looks.length()) {
            val rows = looks.getJSONArray(at); val look = readLook(rows)!!
            assertEquals((0 until rows.length()).count { rows.getJSONObject(it).optString("k") == "part" }, look.parts.size)
            assertEquals(look.parts.size, look.back.size + look.on.size + look.front.size); assertEquals(rows.length(), look.size)
        }
        val cat = readLook(looks.getJSONArray(1))!!
        assertEquals("slit", cat.eyes); assertNull("none is none", cat.brow); assertNull(cat.cheek); assertEquals("fangs", cat.mouth)
    }
    @Test fun `half a look and rubbish do not break the pet`() {
        assertNull(readLook(null)); assertNull(readLook(JSONArray()))
        val some = readLook(JSONArray("""[{"k":"part","t":"star"},{"k":"part","t":"oval","x":9999,"fill":"red"},{"k":"skin","middle":"#zzzzzz"},{"k":"new"},5]"""))!!
        assertEquals(1, some.parts.size); assertNull(some.parts[0].fill); assertEquals(LOOK_BODY, some.body); assertEquals(6.2f, some.eyeR)
    }
    @Test fun `an old server has no shelf and a dark pet has a lighter room`() {
        assertNull(readLookShelf(JSONObject("""{"joy":4}"""))); assertEquals(2, readLookShelf(JSONObject("""{"limit":5,"left":2,"looks":[]}"""))!!.left)
        val black = readLook(JSONArray("""[{"k":"skin","light":"#101010","middle":"#050505","shade":"#000000"}]"""))!!
        assertTrue(Skin(AiFaceKind.Pebble, black).light.red > .3f); assertEquals(Color(0xFF101010), black.light); assertEquals(.625f, Skin(AiFaceKind.Pebble).lips)
    }
    @Test fun `the scale of the speed is round and never touches the line`() {
        assertEquals(20_000L, pulseTop(0)); assertEquals(50_000L, pulseTop(40_000)); assertEquals(5_000_000L, pulseTop(2_400_000)); assertTrue(pulseTop(1_000_000) > 1_000_000)
    }
    @Test fun `days before the first traffic are not shown`() {
        assertEquals(7, trafficDays(listOf("2026-12-29" to 5L)).size)
        assertEquals("2026-12-20", trafficDays(listOf("2026-12-20" to 1L, "2026-12-29" to 5L)).first().first)
    }
}
