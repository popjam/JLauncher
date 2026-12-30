package app.olauncher.helper

import app.olauncher.t3.HoldOrder

object HoldRowOrder {

    const val APPS = "apps"

    private val RANK = mapOf(
        "lock" to 0, "replace" to 1, "open" to 2, "rename" to 3, "edit" to 3, "remove" to 4,
        "icon" to 5, "hide" to 5, "unhide" to 5, "info" to 6,
        "settings" to 50, "select" to 60, "delete" to 70, "uninstall" to 70,
    )
    private val LAST = mapOf("stop" to 62, "decline" to 62, "cancel" to 62, "remove-later" to 64, "remove" to 65)
    private const val OWN = 10
    private const val STOP_UPDATE = "stop-update"
    private val AFTER_STOP = mapOf("lock" to 80, "rename" to 81, "icon" to 82)
    private val APP_ORDER = listOf("lock", "rename", "icon", "info", "replace", "remove", "hide", "uninstall")

    private fun isApp(ids: List<String>) = ids.isNotEmpty() && "rename" in ids && "uninstall" in ids && APP_ORDER.containsAll(ids)

    fun starting(ids: List<String>, lists: Boolean = false): List<String> = if (lists && isApp(ids)) APP_ORDER.filter { it in ids } else ids.withIndex()
        .sortedWith(compareBy({ AFTER_STOP[it.value].takeIf { lists && STOP_UPDATE in ids } ?: rank(it.value, lists) }, { it.index })).map { it.value }

    private fun rank(id: String, lists: Boolean): Int =
        (if (!lists) null else if (id == "open") -1 else LAST[id]) ?: RANK[id] ?: OWN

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
