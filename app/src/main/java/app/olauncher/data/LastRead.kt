package app.olauncher.data

internal class LastRead<S : Any, T : Any> {

    private class Kept<S, T>(val stamp: S, val value: T)

    @Volatile private var kept: Kept<S, T>? = null

    fun known(fits: (S) -> Boolean): T? = kept?.takeIf { fits(it.stamp) }?.value

    fun keep(stamp: S, value: T) {
        kept = Kept(stamp, value)
    }

    fun get(lock: Any, stamp: () -> S, read: () -> T): T {
        val now = stamp()
        known { it == now }?.let { return it }
        return synchronized(lock) {
            val at = stamp()
            known { it == at } ?: read().also { keep(at, it) }
        }
    }
}
