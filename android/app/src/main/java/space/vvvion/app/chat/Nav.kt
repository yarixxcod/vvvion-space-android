package space.vvvion.app

import java.net.URI
import java.net.URISyntaxException

/** The five places of the only menu, in its order. Everything else is inside one of them. */
internal val TABS = listOf("ai", "chat", "feed", "services", "profile")
internal fun tabOf(section: String) = when (section) {
    "ai", "home" -> "ai"
    "chat", "people" -> "chat"
    "feed" -> "feed"
    "profile", "admin" -> "profile"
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
    private val left = HashMap<String, String>()
    fun visit(section: String) {
        val tab = tabOf(section)
        if (tab == "ai") way.clear()
        way.remove(tab)
        way[tab] = section
        left[tab] = section
    }
    /** Leaves the tab on the screen. The section the previous one was left at, or null when there is only the AI. */
    fun back(): String? {
        if (way.size < 2) return null
        way.remove(way.keys.last())
        return way.values.last()
    }
    /** Where the tab was left, if it has been open. */
    fun last(tab: String) = left[tab] ?: tab
}
