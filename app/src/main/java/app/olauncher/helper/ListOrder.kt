package app.olauncher.helper

object ListOrder {

    fun moved(order: String?, off: String?, lists: List<String>): Pair<List<String>, Set<String>>? {
        if (order == null && off == null) return null
        fun keys(csv: String?) = csv?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        return Arrangement.merge(lists, keys(order)) to keys(off).filter { it in lists }.toSet()
    }
}
