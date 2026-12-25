package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.Formats
import app.olauncher.helper.OwnUse
import app.olauncher.helper.Transcript
import java.time.LocalDate

internal object UseRows {
    const val SOURCE = "jlauncher.use"

    fun source() = DataLists.Source(
        title = { c, _ -> c.getString(R.string.project_your_use) },
        icon = { _, _ -> FolderIcons.CHART },
        iconColor = { _, _ -> color },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, ProjectRegistry.JLAUNCHER) } },
        settings = { f, _ -> f.context?.let { ProjectFolders.settingsRoute(f, ProjectRegistry.JLAUNCHER) } },
        searchable = { false },
        loadsWhenShown = { true },
        preloads = false,
        load = { c, _ -> rows(c) },
    )

    private val color get() = ProjectRegistry.upgraded.firstOrNull { it.id == ProjectRegistry.JLAUNCHER }?.color ?: Style.Palette.GOLD

    private fun rows(context: Context): List<DataRow> {
        OwnUse.refreshTime(context)
        val time = OwnUse.time(context)
        val opens = OwnUse.opens(context)
        val days = MoodStore(context).load().days.mapNotNull { (key, day) -> runCatching { LocalDate.parse(key) }.getOrNull()?.let { it to day } }.toMap()
        fun fact(key: String, name: String, icon: String, value: String) = DataRow(key, name, icon, color, value)
        fun counts(of: List<LocalDate>): List<DataRow> {
            val shown = of.mapNotNull { days[it] }
            val notes = shown.mapNotNull { it.note?.takeIf { n -> n.isNotBlank() } }
            return listOf(
                fact("time", context.getString(R.string.project_your_use), FolderIcons.CLOCK, Formats.duration(of.sumOf { time[it] ?: 0L })),
                fact("pages", context.getString(R.string.project_tile_pages), FolderIcons.CARDS, of.sumOf { opens[it] ?: 0 }.toString()),
                fact("checkins", context.getString(R.string.project_tile_checkins), StatIcons.CHECK, shown.count { it.mood != null }.toString()),
                fact("journal", context.getString(R.string.project_tile_journal), StatIcons.BOOK, notes.size.toString()),
                fact("tracked", context.getString(R.string.lists_days_tracked), DayIcons.CALENDAR,
                    shown.count { it.mood != null || it.values.isNotEmpty() || !it.note.isNullOrBlank() }.toString()),
                fact("words", context.getString(R.string.lists_words), FolderIcons.LIST, notes.sumOf { Transcript.wordCount(it) }.toString()),
            )
        }
        val part = RowPart.Bars(
            values = (time.keys + opens.keys + days.keys).associateWith { (time[it] ?: 0L) / 60_000f },
            color = color,
            name = context.getString(R.string.project_your_use),
            icon = FolderIcons.CLOCK,
            text = { Formats.duration((it * 60_000).toLong()) },
            total = true,
            opensDay = false,
            dayRows = { day -> counts(listOf(day)).filter { it.key != "time" && it.key != "tracked" } },
            rows = ::counts,
        )
        return listOf(DataRow("chart", context.getString(R.string.project_your_use), FolderIcons.CHART, color, part = part))
    }
}
