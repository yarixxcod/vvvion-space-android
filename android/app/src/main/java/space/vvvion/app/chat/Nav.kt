package space.vvvion.app

import java.net.URI
import java.net.URISyntaxException

/** The five places of the only menu, in its order. Everything else is inside one of them. */
internal val TABS = listOf("ai", "chat", "feed", "services", "profile")
internal fun tabOf(section: String) = when (section) {
    "ai", "home" -> "ai"
    "chat", "people" -> "chat"
    "feed" -> "feed"
    "profile", "bank", "shop", "admin" -> "profile"
    else -> "services"
}
/** Where one step back leads inside a tab. Null: this is the first screen of the tab already. */
internal fun upOf(section: String): String? = when (section) {
    "forge", "artifacts" -> "projects"
    "people", "home" -> null
    in TABS -> null
    else -> tabOf(section)
}
/** The section of the site an address belongs to, by the names of the menu. */
internal fun sectionOf(address: String?): String {
    val uri = try { URI(address ?: return "") } catch (_: URISyntaxException) { return "" }
    val place = uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("place=") }?.removePrefix("place=")
    return place?.ifEmpty { null } ?: uri.path.orEmpty().trim('/').substringBefore('/').ifEmpty { "ai" }
}

/**
 * The way back between the tabs. Every tab is remembered once, with the section it was left at; the talk with the AI is always at the bottom,
 * and choosing it starts the way anew.
 */
internal class TabOrder {
    private val way = LinkedHashMap<String, String>().apply { put("ai", "ai") }
    /** The section that was opened straight from another tab, past the first screen of its own one. */
    private var aside = ""
    fun visit(section: String) {
        val tab = tabOf(section)
        if (upOf(section) == null) aside = "" else if (tab != way.keys.last()) aside = section
        if (tab == "ai") way.clear()
        way.remove(tab)
        way[tab] = section
    }
    /** Leaves the tab on the screen. The section the previous one was left at, or null when there is only the AI. */
    fun back(): String? {
        if (way.size < 2) return null
        aside = ""
        way.remove(way.keys.last())
        return way.values.last()
    }
    /** One step back from a section: to the tab it was opened from, else up inside its own tab, else to the previous tab. */
    fun leave(section: String): String? = if (section == aside && way.size > 1) back() else upOf(section) ?: back()
}
