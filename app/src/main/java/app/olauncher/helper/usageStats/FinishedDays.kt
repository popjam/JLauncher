package app.olauncher.helper.usageStats

class FinishedDays<T> {

    private class Kept<T>(val value: T, val clock: Long)

    private val days = HashMap<Pair<Long, Long>, Kept<T>>()

    @Synchronized
    fun get(start: Long, end: Long, wall: Long, elapsed: Long, read: () -> T): T {
        val clock = wall - elapsed
        days.values.removeAll { Math.abs(it.clock - clock) > UsageEventSession.DRIFT_MS }
        days.keys.removeAll { it.first < start - KEEP_MS }
        days[start to end]?.let { return it.value }
        val value = read()
        if (wall - end > SETTLE_MS) days[start to end] = Kept(value, clock)
        return value
    }

    companion object {
        const val SETTLE_MS = 24 * 60 * 60_000L
        private const val KEEP_MS = 10 * 24 * 60 * 60_000L
    }
}
