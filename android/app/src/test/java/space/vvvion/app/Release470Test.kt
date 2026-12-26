package space.vvvion.app

import org.junit.Assert.*
import org.junit.Test

class Release470Test {
    private fun words(nodes: List<CardNode>): String = nodes.joinToString("") { if (it is CardNode.Words) it.text else words((it as CardNode.Box).children) }

    @Test fun cardOfAModelBecomesNodes() {
        val card = readCard("<section><h3>Итоги &amp; план</h3><div class=\"grid\"><div class='metric'><span class=label>Цена</span><strong class=\"value accent\">5 &lt; 7</strong></div></div><ul><li>Раз<li>Два</ul></section>")!!
        val section = card.single() as CardNode.Box
        assertEquals(listOf("h3", "div", "ul"), section.children.map { (it as CardNode.Box).tag })
        assertEquals("Итоги & план", words(listOf(section.children[0])))
        assertEquals(2, (section.children[2] as CardNode.Box).children.size)
        assertEquals("a < b", words(readCard("<p>a < b</p>")!!))
        val table = readCard("<table><tr><th>A<th>B<tr><td>1<td>2</table>")!!.single() as CardNode.Box
        assertEquals(2, table.children.size)
    }
    @Test fun cardWithAnythingElseIsNotShown() {
        for (bad in listOf("<script>alert(1)</script>", "<p onclick=\"x()\">a</p>", "<p style=\"color:red\">a</p>", "<img src=x>", "<p class=\"hero\">a</p>", "просто текст", "<p></p>", "", "<p>" + "а".repeat(12_000) + "</p>")) assertNull(bad.take(40), readCard(bad))
    }
    @Test fun answerWithCardsStepsAndFormulas() {
        val blocks = parseChatMarkdown("Смотри:\n\n```vvvion-card\n<p>Готово</p>\n```\n\n$$\nx^2\n$$\n\n<Sequence>\n<Step title=\"Первый\" subtitle=\"5 минут\">Сделай **это**</Step>\n<Step title=\"Второй\">И это</Step>\n</Sequence>\n\n```calc\n2+2*2\n```\n- [x] да\n- [ ] нет\n  - глубже")
        assertTrue((blocks[1] as ChatBlock.Card).closed)
        assertEquals("x^2", (blocks[2] as ChatBlock.Formula).tex)
        assertEquals(listOf("Первый", "Второй"), (blocks[3] as ChatBlock.Steps).steps.map { it.title })
        assertEquals("5 минут", (blocks[3] as ChatBlock.Steps).steps[0].note)
        assertEquals(listOf("2+2*2"), (blocks[4] as ChatBlock.Calc).lines)
        assertEquals(listOf(true, false, null), blocks.filterIsInstance<ChatBlock.Item>().map { it.done })
        assertEquals(1, blocks.filterIsInstance<ChatBlock.Item>().last().depth)
        assertFalse((parseChatMarkdown("```vvvion-card\n<p>Пиш").single() as ChatBlock.Card).closed)
        assertEquals(listOf(false, false, false, false, true), parseChatMarkdown("```vvvion-card\n<p>a</p>\n```\n".repeat(5)).map { (it as ChatBlock.Card).overflow })
    }
    @Test fun moneyIsNotAFormula() {
        for (prose in listOf("Цена \$5, потом \$7", "от \$100 до \$200", "`\$x^2\$`", "```\n\$x^2\$\n```")) assertEquals(prose, prepareMath(prose))
        assertEquals("Пусть ${MATH_IN}x^2$MATH_END и ${MATH_IN}a+b$MATH_END.", prepareMath("Пусть \$x^2\$ и \\(a+b\\)."))
        assertEquals("(Z)_{\\text{CH}}", showTex(prepareMath("\$(Z)_\\text{CH}\$").trim(MATH_IN, MATH_END)))
    }
    @Test fun sums() {
        assertEquals(6.0, evaluate("2+2*2")!!, 1e-9); assertEquals(20.0, evaluate("10% от 200")!!, 1e-9); assertEquals(212.0, evaluate("100 c в f")!!, 1e-9); assertEquals(1.5, evaluate("1500 м в км")!!, 1e-9)
        assertEquals(3.0, evaluate("sqrt(9)")!!, 1e-9); assertNull(evaluate("1/0")); assertNull(evaluate("hello world")); assertNull(evaluate("2+"))
    }
    @Test fun wordsOfASong() {
        val lines = parseLrc("[ar:Кино]\n[00:12.50]Первая\n[00:03.00]<00:03.00> Раз <00:03.40> два\n[01:00.00][00:30.00]Припев")
        assertEquals(listOf(3f, 12.5f, 30f, 60f), lines.map { it.at })
        assertEquals("Раз два", lines[0].text); assertEquals(2, lines[0].words.size)
    }
    @Test fun musicians() {
        assertEquals(listOf("Miyagi", "Эндшпиль", "Рем Дигга"), splitArtists("Miyagi & Эндшпиль feat. Рем Дигга"))
        assertEquals(listOf("Tyler, The Creator"), splitArtists("Tyler, The Creator")); assertEquals(listOf("A-ha", "Кино"), splitArtists("A-ha, Кино"))
    }
    @Test fun sceneStaysDark() { val c = tintOf(IntArray(256) { 0xFFFFF0A0.toInt() }); assertTrue(((c shr 16 and 255) * .2126 + (c shr 8 and 255) * .7152 + (c and 255) * .0722) / 255 < .33); assertEquals(NO_TINT, tintOf(IntArray(0))) }
    @Test fun colouredCodeKeepsEveryLetter() { val code = "fun main() { // так\n  val x = \"a\\\"b\" + 0x1F\n}\n<div class='a'># not</div>"; assertEquals(code, paintCode(code, false).text); assertTrue(paintCode(code, true).spanStyles.size > 5) }
    @Test fun pageTellsWhereTheSmallPlayerStands() { assertEquals(90, PageBars.parse("""{"v":1,"tabs":"circle","mini":90}""")!!.mini); assertNull(PageBars.parse("""{"v":1,"tabs":"circle","mini":null}""")!!.mini) }
}
