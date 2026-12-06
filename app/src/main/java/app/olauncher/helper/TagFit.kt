package app.olauncher.helper

import kotlin.math.ceil

/**
 * The sums behind card toggles that never move or resize (Settings › Cards): every tag (and every
 * corner option) is as wide as the widest label it can ever show, slots only grow, Spread splits the
 * bottom edge evenly, and a card without bottom tags gets the tags' room below it so the page keeps one
 * rhythm. Pure, so it's tested; [app.olauncher.ui.CardRoot] and the controls do the drawing.
 */
object TagFit {

    /**
     * The width (px) a label slot needs to fit every one of [labels] as [measure] says (measure them in
     * the boldest way they're drawn), plus [padding] on the outside; at least [kept] (a slot never shrinks).
     */
    fun widest(labels: Collection<String>, padding: Int = 0, kept: Int = 0, measure: (String) -> Float): Int {
        val text = labels.maxOfOrNull { measure(it) } ?: 0f
        val width = if (labels.isEmpty()) 0 else ceil(text).toInt() + padding
        return maxOf(kept, width)
    }

    /**
     * Spread: [count] tags across [total] px with [gap] px between them, as equal as whole pixels allow
     * (the first ones take the odd pixels). Their widths and gaps add up to exactly [total].
     */
    fun spread(total: Int, count: Int, gap: Int): List<Int> {
        if (count <= 0) return emptyList()
        val room = (total - gap * (count - 1)).coerceAtLeast(0)
        val each = room / count
        val odd = room - each * count
        return List(count) { i -> each + if (i < odd) 1 else 0 }
    }

    /**
     * The extra room (px) under a card so the page keeps the rhythm of the cards with bottom tags: a card
     * without tags ([cardHasTags] false) gets [gap] when any card on the page has them ([pageHasTags]);
     * otherwise none.
     */
    fun extraBelow(pageHasTags: Boolean, cardHasTags: Boolean, gap: Int): Int =
        if (pageHasTags && !cardHasTags) gap else 0
}
