package space.vvvion.app

import org.junit.Assert.assertEquals
import org.junit.Test

class Release4330Test {
    @Test fun the_mark_of_a_reaction_is_never_words() {
        assertEquals("Но ты же не за этим пришёл, да?", withoutMarks("Но ты же не за этим пришёл, да? [[reaction:heart]]"))
        assertEquals("Ого.\n", withoutMarks("Ого.\n[[reaction: thumbs_up ]]"))
        assertEquals("Так пишут `[[reaction:heart]]` в коде", withoutMarks("Так пишут `[[reaction:heart]]` в коде"))
        assertEquals("[[sticker:fox-wave]]", withoutMarks("[[sticker:fox-wave]]"))
        assertEquals("Привет", plainText("Привет [[like]]"))
    }
    @Test fun a_sticker_stays_a_picture_beside_the_mark() {
        val pieces = answerPieces("Готово!\n\n[[sticker:fox-done]]\n[[reaction:sparkles]]")
        assertEquals(listOf(AnswerPiece.Words("Готово!"), AnswerPiece.Sticker("fox-done")), pieces)
    }
}
