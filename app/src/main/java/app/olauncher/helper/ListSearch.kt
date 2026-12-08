package app.olauncher.helper

import android.content.Context

/**
 * Search on data lists: each list's mode (Auto, On, Off; Auto by default), kept by the real list
 * (`massage.clients`, `newsletter.issues/daily`) so a list reached two ways shares one setting, and a
 * global switch for Auto. Auto shows the box when the list has more than [AUTO_ROWS] rows; with the
 * global switch off, Auto counts as Off. [filter] is what the box does to the rows.
 */
object ListSearch {

    enum class Mode { AUTO, ON, OFF }

    /** Auto shows the box on lists longer than this (about two screens) */
    const val AUTO_ROWS = 20

    private const val PREFS = "list_search"
    private const val AUTO = "@auto"

    /** Whether the box shows: always for On; for Auto, when auto is on and the list has more than [AUTO_ROWS] rows */
    fun shows(mode: Mode, autoOn: Boolean, rowCount: Int): Boolean = when (mode) {
        Mode.ON -> true
        Mode.OFF -> false
        Mode.AUTO -> autoOn && rowCount > AUTO_ROWS
    }

    /**
     * The rows that match [query]: every word of it found in the row's [text], ignoring case. A
     * [section] heading stays only when a row under it (up to the next heading) matches. A blank query
     * keeps everything.
     */
    fun <T> filter(rows: List<T>, query: String, section: (T) -> Boolean, text: (T) -> String): List<T> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return rows
        val out = ArrayList<T>()
        var heading: T? = null
        rows.forEach { row ->
            if (section(row)) {
                heading = row
                return@forEach
            }
            val haystack = text(row).lowercase()
            if (words.all { it in haystack }) {
                heading?.let { out.add(it) }
                heading = null
                out.add(row)
            }
        }
        return out
    }

    fun mode(context: Context, listId: String): Mode =
        prefs(context).getString(listId, null)?.let { runCatching { Mode.valueOf(it) }.getOrNull() } ?: Mode.AUTO

    fun setMode(context: Context, listId: String, mode: Mode) {
        prefs(context).edit().apply { if (mode == Mode.AUTO) remove(listId) else putString(listId, mode.name) }.apply()
    }

    /** The global switch: whether Auto shows the box on long lists */
    fun autoOn(context: Context): Boolean = prefs(context).getBoolean(AUTO, true)

    fun setAutoOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(AUTO, on).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
