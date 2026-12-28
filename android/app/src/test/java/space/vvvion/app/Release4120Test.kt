package space.vvvion.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Release4120Test {
    private fun row(id: String, at: Long, local: Boolean = false) = Message(id, "u", "n", null, id, true, "", at, local = local)
    private fun picture(name: String) = Picked(File("/x/$name"), name, "image/png")
    private fun paper(name: String) = Picked(File("/x/$name"), name, "application/pdf")

    @Test fun `every section has one place in the menu and one step up`() {
        assertEquals(listOf("ai", "chat", "feed", "services", "profile"), TABS)
        for (section in listOf("projects", "forge", "studio", "disk", "play", "apps", "bank", "shop")) assertEquals(section, "services", tabOf(section))
        assertEquals("chat", tabOf("people")); assertEquals("profile", tabOf("admin"))
        for (tab in TABS + "people") assertNull(tab, upOf(tab))
        assertEquals("services", upOf("bank")); assertEquals("projects", upOf("forge")); assertEquals("profile", upOf("admin"))
    }
    @Test fun `back goes through the tabs once each and ends at the AI`() {
        val order = TabOrder()
        assertNull(order.back())
        for (section in listOf("chat", "services", "bank", "feed", "chat")) order.visit(section)
        // The chats were open twice and are met once; the services come back at the wallet, where they were left.
        assertEquals("feed", order.back()); assertEquals("bank", order.back()); assertEquals("ai", order.back()); assertNull(order.back())
    }
    @Test fun `choosing the AI starts the way anew but the tabs remember themselves`() {
        val order = TabOrder()
        order.visit("disk"); order.visit("profile"); order.visit("ai")
        assertNull(order.back())
        assertEquals("disk", order.last("services")); assertEquals("feed", order.last("feed"))
    }
    @Test fun `the section of an address of the site`() {
        assertEquals("shop", sectionOf("https://vvvion.space/?place=shop&item=4")); assertEquals("forge", sectionOf("https://vvvion.space/forge/abc?x=1"))
        assertEquals("ai", sectionOf("https://vvvion.space/")); assertEquals("ai", sectionOf("https://vvvion.space/?chat=1")); assertEquals("", sectionOf(null)); assertEquals("", sectionOf("a b"))
    }
    @Test fun `one message never has two rows with one key`() {
        val waiting = row("local-1", 3, true)
        // The live line told about the message before the answer to its sending came.
        assertEquals(listOf("m1", "m2"), settleMessages(listOf(row("m1", 1), row("m2", 2), waiting), "local-1", "m2").map { it.id })
        val settled = settleMessages(listOf(row("m1", 1), waiting), "local-1", "m2")
        assertEquals(listOf("m1", "m2"), settled.map { it.id }); assertFalse(settled.last().local)
        assertEquals(listOf("m2"), mergeMessages(emptyList(), listOf(row("m2", 2), row("m2", 2)), emptySet()).map { it.id })
        // Files are still going: the row with the progress stands for the message the server has begun.
        assertEquals(listOf("m1", "local-1"), mergeMessages(listOf(row("m1", 1), waiting), listOf(row("m1", 1), row("m2", 2)), emptySet(), setOf("m2")).map { it.id })
    }
    @Test fun `an unsent message survives a restart and keeps its key`() {
        val item = Unsent("local-1", "room-1", 1_000, "Привет", quote = Quote("q", "Аня", "?"), files = listOf(Picked(File("/x/a.png"), "a.png", "image/png")), sent = 1, messageId = "m9")
        val back = readUnsent(writeUnsent(item).toString())!!
        assertEquals(item.copy(files = emptyList()), back.copy(files = emptyList())); assertEquals("a.png", back.files.single().name); assertEquals(File("/x/a.png"), back.files.single().file)
        for (broken in listOf(null, "", "{}", "[]")) assertNull(readUnsent(broken))
    }
    @Test fun `only what the server still recognises is sent again by itself`() {
        val hour = 3_600_000L
        val item = Unsent("k", "r", 0, "текст")
        assertTrue(sendsItself(item, hour)); assertFalse(sendsItself(item, 24 * hour)); assertFalse(sendsItself(item, -hour))
        assertFalse(sendsItself(item.copy(refused = true), hour)); assertFalse(sendsItself(item.copy(files = listOf(picture("a"))), hour))
    }
    @Test fun `files over the limit are told about and not lost in silence`() {
        val (kept, left) = fitPicked(listOf(picture("1"), picture("2")), listOf(picture("3"), paper("a"), picture("4"), picture("5")))
        assertEquals(listOf("1", "2", "3", "a", "4"), kept.map { it.name }); assertEquals(listOf("5"), left.map { it.name })
        assertEquals(6, fitPicked(emptyList(), (1..9).map { paper("$it") }).first.size)
    }
    @Test fun `a repeated question takes its unsent files along`() {
        val files = listOf(ChatFile("local-1", "a.png", "image/png", 1, "/data/a.png"), ChatFile("0f8fad5b-d9cb-469f-a165-70867728950e", "b.pdf", "application/pdf", 1, "/data/b.pdf"),
            ChatFile("local-2", "gone.pdf", "application/pdf", 1, "/data/gone.pdf"), ChatFile("x", "site.pdf", "application/pdf", 1, "/api/files/1"))
        assertEquals(listOf("a.png"), filesToRepeat(files) { it != "/data/gone.pdf" }.map { it.name })
    }
    @Test fun `services are found by any of their words`() {
        assertTrue(fits(plainWords("Ёлк нов"), "Новая ёлка")); assertFalse(fits(plainWords("погода завтра"), "Погода", "Прогноз"))
    }
}
