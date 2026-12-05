package app.olauncher.helper

/** What Settings › Hidden lists: hidden stats-list rows, then hidden cards grouped by the page they're on. */
object HiddenItems {

    /** A page's hidden cards: [name] as kept in [Arrangement], and the cards' keys */
    data class Group(val name: String, val keys: List<String>)

    /**
     * The pages with hidden cards, from [hidden] ([Arrangement.allHidden]): Overview first, then the stat
     * pages in [pageKinds]' order (stat kinds' names, and SUPPLEMENTS, as the stats list has them), then
     * any other page by name. Home's widgets and the stats list's rows aren't cards, so they're left out.
     * Overview's cards are in [overviewOrder]; the others as they were hidden.
     */
    fun cardGroups(hidden: Map<String, Set<String>>, pageKinds: List<String>, overviewOrder: List<String>): List<Group> {
        val prefix = Arrangement.statPage("")
        fun rank(name: String): Int = when {
            name == Arrangement.STATS_HOME -> 0
            name.startsWith(prefix) -> pageKinds.indexOf(name.removePrefix(prefix)).let { if (it < 0) 10_000 else 1 + it }
            else -> 20_000
        }
        // The list pages' hidden rows (list.places, …) are rows, shown by their lists' names
        return hidden.filterKeys { it != Arrangement.HOME && it != Arrangement.STATS_LIST && !it.startsWith(LIST_PREFIX) }
            .map { (name, keys) ->
                Group(name, if (name == Arrangement.STATS_HOME) keys.sortedBy { overviewOrder.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } } else keys.toList())
            }
            .sortedWith(compareBy<Group>({ rank(it.name) }, { it.name }))
    }

    /** How the list pages' hidden rows are kept in [Arrangement]: `list.places` and so on */
    const val LIST_PREFIX = "list."

    /** The stats list's hidden rows, in the list's order ([ids], every row's id) */
    fun sections(hidden: Set<String>, ids: List<String>): List<String> = ids.filter { it in hidden }

    /** [order] (the stat pages' ids) without the hidden ones, keeping [keep] (a page opened on purpose) */
    fun visiblePages(order: List<String>, hidden: Set<String>, keep: String? = null): List<String> =
        order.filter { it !in hidden || it == keep }
}
