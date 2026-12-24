package app.olauncher.ui

import android.content.Context
import android.view.View
import androidx.core.view.doOnLayout
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.DayRange
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The Days list page: every day that has a day page, oldest at the top, opening scrolled to today at the
 * bottom. Each row has the day's mood face (a ring without a check-in), its name (Today, Yesterday, or
 * the date) and its weekday. Tap opens the day's page; a day with a journal note can be held for Open
 * journal. Not reorderable. It's the day pages' parent: pulling up from one lands here on its row
 * ([Routes.days] sets [Routes.FOCUS]).
 */
class DayListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.days)
    override val titleIcon: String get() = DayIcons.CALENDAR
    override val settingsRoute: NavRoute get() = Routes.settings(this, Routes.SETTINGS_LISTS)

    /** What the rows show, read off the main thread: the days, each day's mood and the days with a note */
    private data class Data(val today: LocalDate, val days: List<LocalDate>, val moods: Map<LocalDate, Int>, val notes: Set<LocalDate>)

    override val loadsOffMain = true

    override fun load(context: Context): Any {
        val today = LocalDate.now()
        val data = MoodStore(context).load()
        val moods = HashMap<LocalDate, Int>()
        val notes = HashSet<LocalDate>()
        data.days.forEach { (key, day) ->
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@forEach
            day.mood?.let { moods[date] = it }
            if (!day.note.isNullOrBlank()) notes.add(date)
        }
        return Data(today, DayRange.days(DayRange.earliest(data.days.keys, today), today), moods, notes)
    }

    /** No order and no Select: holding a row only offers what that day has (Open journal) */
    private val days = holdList<LocalDate>()

    /** Whether the list has been put at today once (it opens at the bottom; afterwards it keeps where it was) */
    private var placed = false

    override fun render() {
        val context = requireContext()
        val data = loaded as? Data ?: return
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val faint = androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 120)
        val date = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        val dateYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
        val weekday = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
        val today = data.today
        val todayText = getString(R.string.today)
        val yesterdayText = getString(R.string.yesterday)
        val openJournal = getString(R.string.day_open_journal)
        days.attach(rows, scroll)
        val lists = app.olauncher.helper.Lists.on(context)
        val byDate = HashMap<LocalDate, View>(data.days.size)
        data.days.forEach { day ->
            val name = when (DayRange.name(day, today)) {
                DayRange.Name.TODAY -> todayText
                DayRange.Name.YESTERDAY -> yesterdayText
                DayRange.Name.DATE -> day.format(date)
                DayRange.Name.DATE_WITH_YEAR -> day.format(dateYear)
            }
            val mood = data.moods[day]
            val row = row(name, DayIcons.face(mood), if (mood != null) PixelFaceView.moodColor(context, mood) else faint,
                if (DayRange.showsWeekday(day, today)) day.format(weekday) else null) { openDay(day) }
            rows.addView(row)
            byDate[day] = row
            // Only a day with a note has something to hold for
            val route = if (lists) NavRoute(R.id.dayFragment, DayFragment.args(day)) else null
            if (day in data.notes || lists) days.item(row, day, label = name, selectable = false, open = route, onTap = { openDay(day) },
                actions = if (day in data.notes) listOf(HoldList.Action(openJournal) { openNote(day) }) else emptyList())
        }
        val focus = takeFocus()
        val target = focus?.let { byDate[it] } ?: if (!placed && !cameBack) byDate[today] else null
        placed = true
        if (target != null) bringIntoView(target, centred = focus != null && focus != today, pulse = focus != null)
    }

    private fun takeFocus(): LocalDate? {
        val args = listOfNotNull(parentFragment?.arguments, arguments).firstOrNull { it.containsKey(Routes.FOCUS) } ?: return null
        val focus = args.getString(Routes.FOCUS)
        args.remove(Routes.FOCUS)
        forgetScroll()
        return focus?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }

    /** Scrolls [row] into view once it's laid out: near the middle when [centred], else the list's end; [pulse] lights it up briefly */
    private fun bringIntoView(row: View, centred: Boolean, pulse: Boolean) {
        val scroll = scroll
        row.doOnLayout {
            scroll.post {
                if (view == null) return@post
                val content = scroll.getChildAt(0) ?: return@post
                val end = maxOf(0, content.height - scroll.height)
                val y = if (centred) rows.top + row.top - (scroll.height - row.height) / 2 else end
                scroll.scrollTo(0, y.coerceIn(0, end))
                if (pulse) {
                    row.background?.setHotspot(row.width / 2f, row.height / 2f)
                    row.isPressed = true
                    row.postDelayed({ row.isPressed = false }, PULSE_MS)
                }
            }
        }
    }

    private fun openDay(date: LocalDate) = Nav.open(this, R.id.dayFragment, DayFragment.args(date))

    private companion object {
        const val PULSE_MS = 600L
    }
}
