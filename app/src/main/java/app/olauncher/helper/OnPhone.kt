package app.olauncher.helper

object OnPhone {

    private val only = ThreadLocal<Boolean>()

    val now: Boolean get() = only.get() == true

    fun <T> only(read: () -> T): T {
        val before = only.get()
        only.set(true)
        try {
            return read()
        } finally {
            if (before == null) only.remove() else only.set(before)
        }
    }
}
