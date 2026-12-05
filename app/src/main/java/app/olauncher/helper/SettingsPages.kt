package app.olauncher.helper

/**
 * The pure parts of the settings pages: which page a sideways swipe goes to, how a page's rows split into
 * bubbles at their labels, and where a list page keeps its hidden rows.
 */
object SettingsPages {

    /** The page [direction] (1 = next, -1 = previous) from [current] in [order]; null past either end or when it isn't there */
    fun neighbour(order: List<String>, current: String?, direction: Int): String? {
        val at = order.indexOf(current ?: return null)
        if (at < 0) return null
        return order.getOrNull(at + direction)
    }

    /**
     * [items] split into groups at each label ([labelOf] gives an item's label text, null for a row): each
     * group is its label (null for rows before the first one) and the rows under it. A label with nothing
     * under it still makes a group, so a heading over a list that's empty shows.
     */
    fun <T> groups(items: List<T>, labelOf: (T) -> String?): List<Pair<String?, List<T>>> {
        val groups = mutableListOf<Pair<String?, MutableList<T>>>()
        items.forEach { item ->
            val label = labelOf(item)
            if (label != null) groups.add(label to mutableListOf())
            else {
                if (groups.isEmpty()) groups.add(null to mutableListOf())
                groups.last().second.add(item)
            }
        }
        return groups
    }

    /**
     * The [Arrangement] name a list page ([app.olauncher.ui.ListPages] id) keeps its row order and hidden
     * rows under, so its settings page can show the hidden ones again. The Stats list keeps its own.
     */
    fun listArrangement(listId: String): String =
        if (listId == "stats") Arrangement.STATS_LIST else "list.$listId"
}
