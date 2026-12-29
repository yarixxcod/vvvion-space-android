package space.vvvion.app

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Release4160Test {
    @Before fun russian() { ownLang = "ru" }
    @After fun free() { ownLang = "" }

    @Test fun `both sides of a call see the same four pictures as the site shows`() {
        assertEquals(listOf("target", "sunflower", "lightning", "cake"), signsOf("sha-256 aa01", "sha-256 bb02", "1".repeat(64), "2".repeat(64)).map { it.en })
        assertEquals(64, PROOF_SIGNS.map { it.sign }.toSet().size)
        fun letter(key: String) = "v=0\r\na=fingerprint:sha-256 $key\r\n"
        var here: List<ProofSign>? = null; var there: List<ProofSign>? = null
        val caller = CallProof { here = it }; val callee = CallProof { there = it }
        val offer = caller.write(true, letter("AA:01"))!!
        callee.read(true, letter("AA:01"), offer.second)
        val answer = callee.write(false, letter("BB:02"))!!
        callee.open(caller.read(false, letter("BB:02"), answer.second)!!)
        assertEquals(4, here!!.size); assertEquals(here, there)
        // A server that put its own key in the middle shows different pictures on the two phones.
        var one: List<ProofSign>? = null; var two: List<ProofSign>? = null
        val a = CallProof { one = it }; val b = CallProof { two = it }
        val sent = a.write(true, letter("AA:01"))!!; b.read(true, letter("EE:09"), sent.second)
        val back = b.write(false, letter("BB:02"))!!; b.open(a.read(false, letter("EE:08"), back.second)!!)
        assertFalse(one == two)
    }
    @Test fun `the moves of a face stay in their place`() {
        for (mood in FaceMood.entries) for (step in 0..400) { val pose = poseOf(mood, step * .03f); assertTrue(pose.up in -.02f..(.21f)); assertTrue(pose.wide in .85f..1.15f && pose.tall in .85f..1.15f); assertTrue(pose.lean in -8f..8f); assertTrue(blinkAt(step * .03f) in .09f..1f) }
        assertEquals(AiFaceKind.Pebble, AiFaceKind.of("nobody")); assertEquals(AiFaceKind.Visor, AiFaceKind.of("visor"))
    }
    @Test fun `a story and a file for download are read`() {
        val story = readStory(JSONObject("""{"title":"Т","blocks":[{"kind":"p","text":"${"а".repeat(3_300)}"},{"kind":"img","src":"javascript:x"},{"kind":"script","text":"x"},{"kind":"img","src":"https://a/b.jpg","text":"подпись"}]}"""))!!
        assertEquals(listOf("p", "img"), story.parts.map { it.kind }); assertEquals(3, story.minutes)
        assertNull(readStory(JSONObject("""{"blocks":[]}"""))); assertNull(readStory(null))
        assertEquals("https://vm.tiktok.com/Z1/", linkIn("Смотри, это смешно https://vm.tiktok.com/Z1/, скачай TikTok")); assertNull(linkIn("просто слова"))
        val task = readGrab(JSONObject("""{"task":"t","state":"done","files":[{"name":"a.mp4","url":"/api/grab?file=t&n=0","kind":"video"},{"name":"b","url":"https://evil.test/x"}]}"""))
        assertFalse(task.live); assertEquals(listOf("a.mp4"), task.files.map { it.name })
    }
    @Test fun `the new pages of the site open as screens`() {
        for (id in listOf("grab", "api")) { assertEquals(ChatPlace.Inner(id), chatPlace("/?place=services&svc=$id")); assertEquals("services", upOf(id)) }
        val desk = readApi(JSONObject("""{"openaiBase":"https://api.vvvion.space/v1","anthropicBase":"https://api.vvvion.space","models":[{"id":"gpt-5","name":"GPT-5","type":"chat"}],"keys":[]}"""))
        for ((id, _) in API_TOOLS) assertTrue(id, apiSample(id, desk).contains("api.vvvion.space"))
        assertTrue(apiSample("curl", desk).contains("gpt-5"))
    }
}
