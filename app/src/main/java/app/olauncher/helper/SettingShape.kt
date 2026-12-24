package app.olauncher.helper

object SettingShape {

    class Item(val heading: Boolean = false, val level: Int? = 0, val last: Boolean = false)

    class Placed(val from: Int, val level: Int, val parent: Boolean = false)

    const val DEEPEST = 1

    fun place(items: List<Item>): List<Placed> {
        var parent = false
        val placed = items.mapIndexedNotNull { i, item ->
            if (item.heading) {
                parent = (items.getOrNull(i + 1)?.takeIf { !it.heading }?.level ?: 0) > 0
                return@mapIndexedNotNull if (parent) Placed(i, 0, parent = true) else null
            }
            val level = item.level ?: return@mapIndexedNotNull Placed(i, 0)
            if (level == 0) parent = true
            Placed(i, (if (parent) level else level - 1).coerceIn(0, DEEPEST))
        }
        val (last, rest) = placed.partition { items[it.from].last }
        return rest + last.map { Placed(it.from, 0) }
    }
}
