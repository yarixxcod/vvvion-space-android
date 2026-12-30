package space.vvvion.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release4100Test {
    @Test fun servicesArePlaceOfTheAppAndOneServiceIsAPage() {
        assertEquals(ChatPlace.Services, chatPlace("https://vvvion.space/?place=services"))
        assertEquals(ChatPlace.Services, chatPlace("https://vvvion.space/c/services?lang=en"))
        assertEquals(ChatPlace.Inner("calendar"), chatPlace("https://vvvion.space/?place=services&svc=calendar"))
        assertEquals(ChatPlace.Projects("c1:html:Кафе"), chatPlace("https://vvvion.space/projects?item=c1%3Ahtml%3A%D0%9A%D0%B0%D1%84%D0%B5"))
    }
    @Test fun servicesComeAsTheSiteSendsThem() {
        val all = readServices(JSONArray("""[{"id":"new","title":"Новый","text":"t","cover":"/services/new.webp","fresh":true,"path":"/?place=services&svc=new"},{"id":"bad","title":"x","cover":"https://else.where/x","path":"/x"}]"""))
        assertEquals(listOf("new"), all.map { it.id })
        assertTrue(all[0].fresh)
    }
    @Test fun hitsKeepWhatTheyAre() {
        val song = readHit(JSONObject("""{"id":"s","title":"Ветер","note":"Прибой","path":"","song":{"src":"/api/music/abcdefgh","file":"a.mp3","title":"Ветер","artist":"Прибой"}}"""))
        assertEquals("https://vvvion.space/api/music/abcdefgh", song.song?.url)
        val file = readHit(JSONObject("""{"id":"f","title":"план.pdf","note":"Работа","path":"/api/mega/f?view=1","file":{"place":"mega","id":"f","mime":"","size":10,"folder":false}}""")).file!!
        assertEquals(listOf("/api/mega/f?view=1", "Работа"), listOf(file.url, file.parentName))
    }
    @Test fun wordsStandOutWhereverTheyAre() {
        assertEquals(listOf(0..3, 5..7), marksOf("Ёлка для елей", plainWords("елка для")))
        assertEquals(emptyList<IntRange>(), marksOf("Ветер", plainWords("море")))
    }
    @Test fun albumsAgreeWithTheirNumber() {
        ownLang = "ru"
        assertEquals(listOf("1 альбом", "22 альбома", "95 альбомов", "111 альбомов"), listOf(1, 22, 95, 111).map(::albumsOf))
        ownLang = ""
    }
}
