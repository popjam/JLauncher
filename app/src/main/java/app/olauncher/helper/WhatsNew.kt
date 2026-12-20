package app.olauncher.helper

object WhatsNew {

    const val MAX_SHOWN = 6

    class Entry(val date: String, val points: List<String>)

    fun parse(text: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        var date: String? = null
        var points = mutableListOf<String>()
        fun close() { date?.let { if (points.isNotEmpty()) entries += Entry(it, points) } }
        text.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("# ") -> { close(); date = line.removePrefix("# ").trim(); points = mutableListOf() }
                line.startsWith("- ") && date != null -> line.removePrefix("- ").trim().takeIf { it.isNotEmpty() }?.let { points += it }
            }
        }
        close()
        return entries
    }

    fun key(date: String, point: String) = "$date|$point"

    fun allKeys(entries: List<Entry>): Set<String> = entries.flatMap { e -> e.points.map { key(e.date, it) } }.toSet()

    fun toShow(entries: List<Entry>, seen: Set<String>?, max: Int = MAX_SHOWN): List<String> {
        val fresh = if (seen == null) entries.firstOrNull()?.points.orEmpty()
        else entries.flatMap { e -> e.points.filter { key(e.date, it) !in seen } }
        return fresh.distinct().take(max)
    }
}
