package app.olauncher.helper

/**
 * The rule every page-to-page jump follows ([app.olauncher.ui.Nav.open]), on a plain model of the back
 * stack so it can be tested: a page is its destination plus its key (which place, which stat, which
 * list). If the page asked for is already on the stack, go back to it (the topmost copy); otherwise
 * push it. So loops (place → shop → place) never pile pages up, and Back always unwinds what's shown.
 */
object NavStack {

    /** One page on the stack: its destination id and its key ("" when the destination has no key) */
    data class Page(val destination: Int, val key: String)

    /** What to do to show a page */
    sealed class Step {
        /** Push the page */
        object Push : Step()

        /** Pop back to the page at [index] (stays put when it's already the top) */
        data class PopTo(val index: Int) : Step()
    }

    /** What to do to show [target] with [stack] (bottom first) as it is */
    fun step(stack: List<Page>, target: Page): Step {
        val at = stack.indexOfLast { it == target }
        return if (at >= 0) Step.PopTo(at) else Step.Push
    }

    /** The stack after [step]: for checking the rule */
    fun apply(stack: List<Page>, target: Page): List<Page> = when (val s = step(stack, target)) {
        Step.Push -> stack + target
        is Step.PopTo -> stack.subList(0, s.index + 1).toList()
    }

    /**
     * A key made from a page's arguments when its destination has no key of its own: every argument
     * but [ignored] ones (which way a swipe came from, a row to light up), sorted, so the same
     * arguments always give the same key.
     */
    fun argsKey(args: Map<String, Any?>, ignored: Set<String>): String =
        args.filterKeys { it !in ignored }.toSortedMap().entries.joinToString("&") { (k, v) -> "$k=${valueText(v)}" }

    private fun valueText(v: Any?): String = when (v) {
        null -> ""
        is IntArray -> v.joinToString(",")
        is LongArray -> v.joinToString(",")
        is DoubleArray -> v.joinToString(",")
        is FloatArray -> v.joinToString(",")
        is BooleanArray -> v.joinToString(",")
        is Array<*> -> v.joinToString(",")
        else -> v.toString()
    }
}
