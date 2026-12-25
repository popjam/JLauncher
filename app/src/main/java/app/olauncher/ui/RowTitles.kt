package app.olauncher.ui

import android.content.Context
import app.olauncher.R

internal object RowTitles {

    private val shorter = mapOf(
        R.string.people_who_messages to R.string.lists_short_messages,
        R.string.sleep_times to R.string.lists_short_bed,
        R.string.battery_own to R.string.lists_short_own_use,
        R.string.social_when_out to R.string.lists_short_times_out,
        R.string.music_when to R.string.lists_short_listening,
    )

    fun name(context: Context, title: Int): String = context.getString(shorter[title] ?: title)

    fun ofKey(context: Context, key: String): String {
        val title = key.substringBefore('#')
        return shorter.entries.firstOrNull { context.getString(it.key) == title }?.let { context.getString(it.value) } ?: title
    }
}
