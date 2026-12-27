package space.vvvion.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Release480Test {
    private fun item(name: String, size: Long = 1, at: Long = 0, folder: Boolean = false) = Stored(name, folder, name, size, "", at, place = "disk")

    @Test fun storageOpensNatively() {
        assertEquals(ChatPlace.Storage, chatPlace("https://vvvion.space/disk"))
        assertEquals(ChatPlace.Storage, chatPlace("https://vvvion.space/?place=disk&lang=ru"))
        assertNull(chatPlace("https://vvvion.space/disk?web=1"))
        assertNull(chatPlace("https://vvvion.space/projects"))
    }

    @Test fun foldersGoFirstInEveryOrder() {
        val all = listOf(item("б.txt", 5, 10), item("Папка", folder = true), item("А.png", 9, 5))
        assertEquals(listOf("Папка", "б.txt", "А.png"), inOrder(all, "new", "all").map { it.name })
        assertEquals(listOf("Папка", "А.png", "б.txt"), inOrder(all, "name", "all").map { it.name })
        assertEquals(listOf("Папка", "А.png", "б.txt"), inOrder(all, "size", "all").map { it.name })
        assertEquals(listOf("Папка", "А.png"), inOrder(all, "new", "picture").map { it.name })
    }

    @Test fun aTakenNameGetsANumber() {
        assertEquals("фото.jpg", freeName("фото.jpg", emptySet()))
        assertEquals("фото (3).jpg", freeName("фото.jpg", setOf("фото.jpg", "фото (2).jpg")))
        assertEquals(".env (2)", freeName(".env", setOf(".env")))
    }

    @Test fun filesAreKnownByTheirNames() {
        assertEquals("image/jpeg", kind("a.JPG", "text/plain"))
        assertEquals("video/mp4", kind("a.bin", "video/mp4"))
        assertTrue(spoken(ChatFile("1", "voice.mp3", "audio/mpeg", 1)))
        assertFalse(spoken(ChatFile("1", "Полночный эфир.mp3", "audio/mpeg", 1)))
        assertTrue(item("song.flac").sound)
    }
}
