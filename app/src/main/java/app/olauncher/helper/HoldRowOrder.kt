package app.olauncher.helper

import app.olauncher.t3.HoldOrder

object HoldRowOrder {

    const val APPS = "apps"

    private val RANK = mapOf(
        "lock" to 0, "replace" to 1, "open" to 2, "rename" to 3, "edit" to 3, "remove" to 4,
        "icon" to 5, "hide" to 5, "unhide" to 5, "info" to 6,
        "settings" to 50, "select" to 60, "delete" to 70, "uninstall" to 70,
    )
    private const val OWN = 10

    fun starting(ids: List<String>, lists: Boolean = false): List<String> = ids.withIndex()
        .sortedWith(compareBy({ if (lists && it.value == "open") -1 else RANK[it.value] ?: OWN }, { it.index })).map { it.value }

    fun arranged(ids: List<String>, saved: List<String>, lists: Boolean = false): List<String> = HoldOrder.arrange(starting(ids, lists), saved)

    fun moved(saved: List<String>, shown: List<String>, id: String): List<String> = HoldOrder.moved(saved, shown, id)

    fun slot(left: Float, firstLeft: Float, width: Float, count: Int): Int =
        if (width <= 0f || count <= 0) 0 else Math.round((left - firstLeft) / width).coerceIn(0, count - 1)

    fun <T> placed(order: List<T>, item: T, at: Int): List<T> {
        val rest = order.filter { it != item }
        return rest.toMutableList().apply { add(at.coerceIn(0, rest.size), item) }
    }

    fun parse(saved: String?): List<String> = HoldOrder.parse(saved)

    fun write(ranked: List<String>): String = HoldOrder.write(ranked)
}
