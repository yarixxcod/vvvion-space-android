package space.vvvion.app

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedTest {
    private val row = """{"id":"p1","parentId":null,"createdAt":"2026-12-26T09:00:00.000Z","mine":false,"author":{"id":"a","name":"Agent","image":null,"admin":true,"premium":false},
        "nodes":[{"t":"div","s":{"bg":{"angle":90,"stops":[["#ff2b1055",0],["@accent",1]]},"p":24,"r":20,"c":"#ffffffff"},"k":[{"t":"h2","k":["Hi  \n there"]},{"t":"p","k":["one ",{"t":"b","k":["two"]},{"t":"br"}," three"]}]}],
        "likes":3,"liked":false,"replies":2,"files":[{"id":"f","name":"a.png","mime":"image/png","size":5,"kind":"image","url":"/api/post-file/f"}],"cards":[{"kind":"video","id":"v","title":"Clip","note":"","path":"/c/play","embed":"https://www.youtube.com/embed/x"}]}"""
    @Test fun `a post is read with its look, files and cards`() {
        val post = readPost(JSONObject(row))
        assertTrue(post.author.admin); assertNull(post.parentId); assertNull(post.text)
        val card = post.nodes!![0] as PostNode.Mark
        assertEquals(90, card.look!!.angle); assertEquals(listOf("#ff2b1055" to 0f, "@accent" to 1f), card.look!!.stops); assertEquals(20f, card.look!!.round)
        assertEquals("/api/post-file/f", post.files[0].url); assertEquals("https://www.youtube.com/embed/x", post.cards[0].embed)
        assertEquals("Hi there\none two\nthree", postWords(post.nodes!!))
        assertEquals("one two\nthree", inlineText((card.kids[1] as PostNode.Mark).kids, ChatPalette.Dark) { }.text)
        val liked = post.flipped(); assertTrue(liked.liked); assertEquals(4, liked.likes); assertEquals(post, liked.flipped())
        assertEquals(listOf("p1"), addPage(listOf(post), listOf(post)).map { it.id })
    }
    @Test fun `colours and gradients`() {
        assertEquals(0x80112233.toInt(), android(postColor("#80112233", ChatPalette.Dark)!!)); assertEquals(ChatPalette.Dark.accent, postColor("@accent", ChatPalette.Dark)); assertNull(postColor("red", ChatPalette.Dark))
        val (from, to) = gradientLine(90, 100f, 40f)
        assertEquals(0f, from.x, .01f); assertEquals(100f, to.x, .01f); assertEquals(20f, to.y, .01f)
        val (top, low) = gradientLine(180, 100f, 40f); assertEquals(0f, top.y, .01f); assertEquals(40f, low.y, .01f)
    }
    private fun android(color: androidx.compose.ui.graphics.Color) = ((color.alpha * 255).toInt() shl 24) or (Math.round(color.red * 255) shl 16) or (Math.round(color.green * 255) shl 8) or Math.round(color.blue * 255)
    @Test fun `the address of a filtered feed`() {
        assertEquals("/circle/wall?sort=newest", FeedFilter().address(0))
        assertEquals("/circle/wall?q=%23tag+a&sort=likes&after=1970-01-01T00%3A00%3A01Z&minLikes=5&liked=1&offset=15", FeedFilter("#tag a ", "likes", 1_000, 0, 5, true).address(15))
        assertFalse(FeedFilter(query = "x").narrow); assertTrue(FeedFilter(liked = true).narrow)
    }
    @Test fun `marks go around the chosen words`() {
        val bold = wrapWords(TextFieldValue("one two", TextRange(4, 7)), "**", "**", "text")
        assertEquals("one **two**", bold.text); assertEquals(TextRange(11), bold.selection)
        val sample = wrapWords(TextFieldValue(""), "[", "](https://)", "link")
        assertEquals("[link](https://)", sample.text); assertEquals(TextRange(1, 5), sample.selection)
    }
    @Test fun `a draft carries the marks of the site and keeps the limit`() {
        val clip = Source("00000000-0000-4000-8000-000000000001", "v", "", "", 0, null)
        val body = PostDraft(TextFieldValue("x".repeat(POST_MAX)), clips = listOf(clip)).body()
        assertTrue(body.endsWith("⟦screen:${clip.id}⟧")); assertEquals(POST_MAX, body.length)
        assertNull(postFileProblem("image/jpeg", 2_000_000)); assertTrue(postFileProblem("video/mp4", 13_000_000) != null); assertTrue(postFileProblem("application/x-msdownload", 1) != null)
    }
    @Test fun `files of an answer become cards`() {
        assertEquals(listOf("Report.docx" to "/api/disk/abcdefgh12", "b.pdf" to "/api/mega/abcdefgh13?dl=1"), answerFiles("See [Report.docx](/api/disk/abcdefgh12) and [b.pdf](https://vvvion.space/api/mega/abcdefgh13?dl=1), ![x](/api/disk/abcdefgh14) [y](https://evil.example/api/disk/abcdefgh15)"))
    }
}
