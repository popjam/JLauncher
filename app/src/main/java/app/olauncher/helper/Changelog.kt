package app.olauncher.helper

import android.content.Context
import java.time.LocalDate

/**
 * JLauncher's changes, from the git history: the build writes the latest commits' dates and subjects
 * into the `changelog.txt` asset (one "yyyy-MM-dd<TAB>subject" a line, newest first; empty when git
 * wasn't there), and the JLauncher project page lists them by day.
 */
object Changelog {

    const val ASSET = "changelog.txt"

    /** The commits' subjects by day, newest day first, each day's newest first */
    fun parse(text: String): List<Pair<LocalDate, List<String>>> {
        val byDay = LinkedHashMap<LocalDate, MutableList<String>>()
        text.lineSequence().forEach { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@forEach
            val date = runCatching { LocalDate.parse(line.substring(0, tab).trim()) }.getOrNull() ?: return@forEach
            val subject = line.substring(tab + 1).trim()
            // The same subject twice on one day (committed on two branches) shows once
            if (subject.isNotEmpty()) byDay.getOrPut(date) { mutableListOf() }.let { if (subject !in it) it.add(subject) }
        }
        return byDay.entries.sortedByDescending { it.key }.map { it.key to it.value.toList() }
    }

    fun read(context: Context): List<Pair<LocalDate, List<String>>> =
        runCatching { context.assets.open(ASSET).bufferedReader().use { parse(it.readText()) } }.getOrDefault(emptyList())
}
