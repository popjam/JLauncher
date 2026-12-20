package app.olauncher.t3

object HoldOrder {

    fun arrange(defaults: List<String>, ranked: List<String>): List<String> {
        val rank = ranked.withIndex().associate { it.value to it.index }
        val slots = defaults.indices.filter { defaults[it] in rank }
        val sorted = slots.map { defaults[it] }.sortedBy { rank.getValue(it) }
        val out = defaults.toMutableList()
        slots.forEachIndexed { n, at -> out[at] = sorted[n] }
        return out
    }

    fun moved(ranked: List<String>, shown: List<String>, key: String): List<String> {
        if (key !in shown) return ranked
        val others = shown.filter { it != key }
        val g = ranked.filter { it != key }.toMutableList()
        others.forEachIndexed { i, k ->
            if (k in g) return@forEachIndexed
            val prev = others.subList(0, i).lastOrNull { it in g }
            if (prev != null) g.add(g.indexOf(prev) + 1, k)
            else {
                val next = others.drop(i + 1).firstOrNull { it in g }
                if (next != null) g.add(g.indexOf(next), k) else g.add(k)
            }
        }
        val at = shown.indexOf(key)
        if (at > 0) g.add(g.indexOf(shown[at - 1]) + 1, key)
        else {
            val next = shown.getOrNull(1)
            if (next != null) g.add(g.indexOf(next), key) else g.add(key)
        }
        return g
    }

    fun parse(saved: String?): List<String> = saved?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()

    fun write(ranked: List<String>): String = ranked.joinToString(",")
}
