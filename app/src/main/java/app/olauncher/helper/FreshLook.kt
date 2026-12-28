package app.olauncher.helper

internal class FreshLook<T>(
    private val now: () -> Long,
    private val list: () -> Listing<T>?,
    private val refresh: () -> Unit,
    private val pause: (Long) -> Unit,
) {

    class Listing<T>(val found: T?, val loading: Boolean)

    class Result<T>(val found: T?, val sure: Boolean)

    fun find(limitMs: Long, askAgain: Boolean): Result<T> {
        val end = now() + limitMs
        var step = FIRST_STEP_MS
        var asked: Long? = null
        while (true) {
            val listing = list()
            if (listing?.found != null) return Result(listing.found, true)
            val sure = listing != null && !listing.loading
            val at = now()
            if (at >= end || !askAgain && (sure || listing == null)) return Result(null, sure)
            if (askAgain && sure && asked.let { it == null || at - it >= ASK_EVERY_MS }) {
                asked = at
                refresh()
            }
            pause(minOf(step, end - at))
            step = minOf(step * 2, LAST_STEP_MS)
        }
    }

    companion object {
        const val FIRST_STEP_MS = 500L
        const val LAST_STEP_MS = 4_000L
        const val ASK_EVERY_MS = 10_000L
    }
}
