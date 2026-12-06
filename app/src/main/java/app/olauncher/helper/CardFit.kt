package app.olauncher.helper

/**
 * The sums behind cards that keep one height across their toggle states (Week / Month, Places /
 * Suggested): which height to hold, and how a shorter state fills the room it's given. Pure, so it's
 * tested; [app.olauncher.ui.CardRoot] does the measuring and laying out.
 */
object CardFit {

    /**
     * The height to hold a card at: the tallest of [states] (each state's natural height, measured once
     * when the card's data is drawn) and what was already held ([held], 0 for none). Never shrinks while
     * the data's the same, so toggling back and forth never jumps.
     */
    fun held(states: List<Int>, held: Int = 0): Int = maxOf(held, states.maxOrNull() ?: 0)

    /**
     * How far down each of [count] body parts moves so [extra] spare pixels are spread evenly: the same gap
     * above the first, between each and after the last (not all of it at the bottom). The part after the
     * last (a footer, bottom tags) moves by all of [extra].
     */
    fun spread(extra: Int, count: Int): IntArray {
        if (count <= 0 || extra <= 0) return IntArray(maxOf(count, 0))
        return IntArray(count) { i -> (extra.toLong() * (i + 1) / (count + 1)).toInt() }
    }

    /**
     * How many blank placeholder rows of [rowHeight] fit in [room] under [rows] real ones, so a shorter
     * list keeps the rows of the longest (what lists with fewer rows show instead of a gap).
     */
    fun placeholderRows(room: Float, rowHeight: Float, rows: Int): Int {
        if (rowHeight <= 0f || room <= 0f) return 0
        val fits = ((room + 0.5f) / rowHeight).toInt()
        return maxOf(0, fits - rows)
    }

    /**
     * What a chart drawn [natural] high does with [room] (the height the card holds for it): it grows to
     * fill it (never shrinks), up to [maxGrowth] times its natural height so it doesn't turn into a tower;
     * what's left over is spread around it.
     */
    fun stretched(natural: Float, room: Float, maxGrowth: Float = 2f): Float =
        if (room <= natural) natural else minOf(room, natural * maxGrowth)
}
