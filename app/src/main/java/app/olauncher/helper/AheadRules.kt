package app.olauncher.helper

object AheadRules {

    const val EVERY_MIN = 1
    const val EVERY_MAX = 120
    const val EVERY = 5

    class Now(val on: Boolean, val showing: Boolean, val locked: Boolean, val saving: Boolean)

    fun reads(now: Now): Boolean = now.on && now.showing && !now.locked && !now.saving

    fun due(readAt: Long?, now: Long, freshMs: Long): Boolean = readAt == null || readAt > now || now - readAt >= freshMs

    fun keeps(newestAt: Long?, startedAt: Long): Boolean = newestAt == null || newestAt <= startedAt

    fun covers(readFrom: Long?, since: Long): Boolean = since == 0L || readFrom != null && readFrom >= since

    fun everyMs(minutes: Int): Long = minutes.coerceIn(EVERY_MIN, EVERY_MAX) * 60_000L
}
