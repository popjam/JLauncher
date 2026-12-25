package app.olauncher.helper

object AheadRules {

    const val EVERY_MIN = 1
    const val EVERY_MAX = 120
    const val EVERY = 5

    const val ROUND_MS = 5_000L
    const val LOOK_MS = 250L
    private const val UNCHANGED_TIMES = 6

    class Now(val on: Boolean, val showing: Boolean, val locked: Boolean, val saving: Boolean, val screenOn: Boolean = true)

    fun reads(now: Now): Boolean = now.on && now.showing && now.screenOn && !now.locked && !now.saving

    fun again(readAt: Long?, now: Long, freshMs: Long, changed: () -> Boolean): Boolean =
        due(readAt, now, freshMs) && (due(readAt, now, freshMs * UNCHANGED_TIMES) || changed())

    fun rests(gaveUpAt: Long?, now: Long, freshMs: Long): Boolean = gaveUpAt != null && !due(gaveUpAt, now, freshMs * UNCHANGED_TIMES)

    fun over(began: Long, now: Long): Boolean = now - began >= ROUND_MS

    fun gaveUp(began: Long, now: Long): Boolean = now - began >= ROUND_MS / 2

    fun due(readAt: Long?, now: Long, freshMs: Long): Boolean = readAt == null || readAt > now || now - readAt >= freshMs

    fun keeps(newestAt: Long?, startedAt: Long): Boolean = newestAt == null || newestAt <= startedAt

    fun covers(readFrom: Long?, since: Long): Boolean = since == 0L || readFrom != null && readFrom >= since

    fun everyMs(minutes: Int): Long = minutes.coerceIn(EVERY_MIN, EVERY_MAX) * 60_000L
}
