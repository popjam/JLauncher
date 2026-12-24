package app.olauncher.helper

import android.content.Context
import java.time.LocalDate

object DayTimes {

    const val NOTE = "note"
    private const val KEEP_DAYS = 400L

    private fun prefs(context: Context) = context.getSharedPreferences("day_times", Context.MODE_PRIVATE)

    fun stamp(context: Context, date: LocalDate, what: String, there: Boolean, now: Long = System.currentTimeMillis()) {
        if (date != LocalDate.now()) return
        val prefs = prefs(context)
        val key = "$date/$what"
        if (!there) {
            prefs.edit().remove(key).apply()
            return
        }
        val old = date.minusDays(KEEP_DAYS).toString()
        prefs.edit().putLong(key, now).apply {
            prefs.all.keys.filter { it < old }.forEach { remove(it) }
        }.apply()
    }

    fun at(context: Context, date: LocalDate, what: String): Long? = prefs(context).getLong("$date/$what", 0L).takeIf { it > 0 }
}
