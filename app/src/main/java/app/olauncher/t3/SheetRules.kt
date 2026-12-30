package app.olauncher.t3

object SheetRules {

    enum class Keys { NONE, BENEATH, PASS, BRING }

    fun keys(typing: Boolean, up: Boolean): Keys = when {
        typing -> if (up) Keys.PASS else Keys.BRING
        up -> Keys.BENEATH
        else -> Keys.NONE
    }

    fun covered(keys: Keys): Boolean = keys == Keys.PASS || keys == Keys.BRING

    fun covers(keys: Keys, picture: Boolean, home: Boolean): Boolean = keys == Keys.BRING && picture && !home

    fun keysGoWithPage(up: Boolean, keys: Keys): Boolean = up && keys != Keys.PASS

    fun freshFor(freshMs: Long, offeredAt: Long?, now: Long): Long = freshMs + (offeredAt?.let { (now - it).coerceAtLeast(0) } ?: 0L)

    fun patch(pixels: IntArray, width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int) {
        val from = left.coerceIn(0, width)
        val to = right.coerceIn(0, width)
        if (from >= to || to - from >= width) return
        for (y in top.coerceIn(0, height) until bottom.coerceIn(0, height)) {
            val row = y * width
            val a = if (from > 0) pixels[row + from - 1] else pixels[row + to]
            val b = if (to < width) pixels[row + to] else a
            for (x in from until to) pixels[row + x] = GlassRules.over(b, (x - from + 1f) / (to - from + 1), a)
        }
    }
}
