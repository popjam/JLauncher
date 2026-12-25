package app.olauncher.helper

/**
 * One value read from a saved string, kept while the string saved is the very same one (SharedPreferences
 * hands back the same String until it's written again), so reads don't parse the same JSON again.
 * Thread-safe: the string and its value are swapped together.
 */
class ParsedCache<T> {
    class Entry<T>(val text: String, val value: T)

    @Volatile private var entry: Entry<T>? = null

    /** [text] read by [parse], or what it gave last time for this very string */
    fun get(text: String, parse: (String) -> T): T {
        entry?.let { if (it.text === text) return it.value }
        return parse(text).also { entry = Entry(text, it) }
    }

    fun known(text: String): Entry<T>? = entry?.takeIf { it.text === text }

    /** Notes that [text], about to be saved, reads as [value] */
    fun put(text: String, value: T) {
        entry = Entry(text, value)
    }

    fun clear() {
        entry = null
    }
}
