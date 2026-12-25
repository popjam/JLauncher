package app.olauncher.helper

object SheetPeek {

    fun height(rows: List<Pair<Int, Int>>, max: Int, most: Int): Int {
        val end = rows.lastOrNull()?.second ?: return max
        if (end <= max) return max
        if (end <= most) return end
        val middles = rows.map { (top, bottom) -> (top + bottom) / 2 }
        return middles.firstOrNull { it in max..most } ?: middles.lastOrNull { it <= max } ?: max
    }
}
