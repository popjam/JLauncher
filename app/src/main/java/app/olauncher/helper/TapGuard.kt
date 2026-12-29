package app.olauncher.helper

class TapGuard {

    private var last = 0L
    private var good = false
    private val gaps = ArrayDeque<Long>()

    fun down(at: Long, real: Boolean) {
        val gap = at - last
        val first = last == 0L
        last = at
        if (!first) {
            gaps.addLast(gap)
            if (gaps.size > SAME) gaps.removeFirst()
        }
        val even = gaps.size == SAME && gaps.max() - gaps.min() <= EVEN_MS
        good = real && (first || gap >= FAST_MS) && !even
    }

    fun counts(): Boolean = good.also { good = false }

    companion object {
        const val FAST_MS = 60L
        const val EVEN_MS = 2L
        const val SAME = 8
    }
}
