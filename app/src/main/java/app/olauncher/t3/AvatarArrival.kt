package app.olauncher.t3

class AvatarArrival {

    var pending = false
        private set
    private var since = 0L

    fun arrive() {
        pending = true
        since = 0L
    }

    fun played() {
        pending = false
    }

    fun check(now: Long, focused: Boolean): Boolean {
        if (!focused) since = 0L
        if (!pending || !focused) return pending
        if (since == 0L) since = now
        if (now - since > WAIT_MS) pending = false
        return pending
    }

    companion object {
        const val WAIT_MS = 3000L
    }
}
