package app.olauncher.helper

object OnPhone {

    class Stopped : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class Reading(val stop: () -> Boolean) {
        var stopped = false
        var short = false
    }

    private val only = ThreadLocal<Reading>()

    val now: Boolean get() = only.get() != null

    val short: Boolean get() = only.get()?.short == true

    fun nothingKept() {
        only.get()?.short = true
    }

    fun <T> only(stop: () -> Boolean = { false }, read: () -> T): T {
        val before = only.get()
        only.set(Reading(stop))
        try {
            return read()
        } finally {
            if (before == null) only.remove() else only.set(before)
        }
    }

    fun goOn() {
        val reading = only.get() ?: return
        if (!reading.stopped && reading.stop()) reading.stopped = true
        if (reading.stopped) throw Stopped()
    }
}
