package app.olauncher.helper.usageStats

class UsageEventSession(private val query: (from: Long, to: Long) -> List<UsageLogEvent>) {

    private var start = Long.MIN_VALUE
    private var settled = 0L
    private var offset = 0L
    private var fullAt = 0L
    private var unsureUntil = Long.MIN_VALUE
    private val kept = ArrayList<UsageLogEvent>()
    private val opened = HashMap<Triple<String, Long, Long>, Boolean>()

    @Synchronized
    fun read(from: Long, to: Long, wall: Long, elapsed: Long): List<UsageLogEvent> {
        val clock = wall - elapsed
        val moved = start != Long.MIN_VALUE && Math.abs(clock - offset) > DRIFT_MS
        if (moved || from != start) unsureUntil = elapsed + UNSURE_MS
        var before = -1
        if (moved || from != start || settled > to || to - from < YOUNG_MS || elapsed - fullAt >= FULL_EVERY_MS || elapsed < unsureUntil) {
            if (!moved && from == start) before = kept.size
            val checked = settled
            kept.clear()
            opened.clear()
            start = from
            settled = from
            offset = clock
            fullAt = elapsed
            val whole = query(from, to)
            if (before >= 0 && whole.count { it.timeStamp < checked } != before) unsureUntil = elapsed + UNSURE_MS
            return keep(whole, to)
        }
        val tail = query(settled, to)
        val all = ArrayList<UsageLogEvent>(kept.size + tail.size)
        all.addAll(kept)
        all.addAll(tail)
        keep(tail, to, all.isNotEmpty())
        return all
    }

    private fun keep(tail: List<UsageLogEvent>, to: Long, any: Boolean = tail.isNotEmpty()): List<UsageLogEvent> {
        val until = to - SETTLE_MS
        if (until > settled && any) {
            tail.filterTo(kept) { it.timeStamp < until }
            settled = until
        }
        return tail
    }

    fun opened(packageName: String, timeStamp: Long, queryStart: Long, wall: Long, ask: () -> Boolean): Boolean {
        val key = Triple(packageName, timeStamp, queryStart)
        synchronized(this) { opened[key] }?.let { return it }
        val open = ask()
        if (wall - queryStart > SETTLE_MS) synchronized(this) { opened[key] = open }
        return open
    }

    companion object {
        const val SETTLE_MS = 60_000L
        const val DRIFT_MS = 2_000L
        const val FULL_EVERY_MS = 5 * 60_000L
        const val UNSURE_MS = 2 * 60_000L
        const val YOUNG_MS = 10 * 60_000L
    }
}
