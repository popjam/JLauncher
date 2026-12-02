package app.olauncher.ui

import app.olauncher.R
import app.olauncher.helper.PeriodMath
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.Week
import java.time.LocalDate
import java.time.ZoneId

/** A card's period choice: which of its modes, and how many steps back from the present */
data class PeriodState(val mode: Int, val back: Int)

/**
 * What a card's [periodNav] shows now: its [mode], the days [start] to [end] (end is the day after the
 * last), the same as [startMillis] to [endMillis] in the phone's time zone, how many steps back it is,
 * and the label shown between the arrows.
 */
data class PeriodShown(
    val mode: PeriodMode,
    val start: LocalDate,
    val end: LocalDate,
    val startMillis: Long,
    val endMillis: Long,
    val back: Int,
    val label: String,
) {
    /** Every day shown, in order */
    val days: List<LocalDate> get() = PeriodMath.days(start to end)

    /** Whether it's the present period (today is in it) */
    val isPresent: Boolean get() = back == 0

    operator fun contains(millis: Long) = millis in startMillis until endMillis
    operator fun contains(date: LocalDate) = date >= start && date < end
}

/**
 * Period arrows for [card]: with more than one of [modes], their names on the right (Day, Week, Month,
 * Year, All, "14d"), then ‹ label › stepping calendar days, weeks, months or years (or windows of days)
 * back as far as the period holding [first] and forward to the present. "All" has no arrows.
 *
 * The choice is kept per card ([key], its title by default) while the page is open, so a rebuild of the
 * page keeps it; [default] is the mode it starts on. Call it inside the card's draw function and pass
 * that function as [redraw]: it runs again after every change. Returns what to show.
 *
 * ```
 * val card = Card(getString(R.string.spent_each_day))
 * fun draw() {
 *     val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first = firstDay, redraw = ::draw)
 *     val inPeriod = purchases.filter { it.time in shown }
 *     ...
 * }
 * draw()
 * ```
 */
internal fun CardPageFragment.periodNav(
    card: CardPageFragment.Card,
    modes: List<PeriodMode>,
    first: LocalDate?,
    default: PeriodMode = modes.first(),
    key: String = card.titleView.text.toString(),
    redraw: () -> Unit,
): PeriodShown {
    require(modes.isNotEmpty())
    val today = LocalDate.now()
    val weekStart = Week.first
    val saved = periodStates[key] ?: PeriodState(modes.indexOf(default).coerceAtLeast(0), 0)
    val index = saved.mode.coerceIn(0, modes.lastIndex)
    val mode = modes[index]
    val furthest = PeriodMath.furthestBack(mode, today, weekStart, first)
    val back = saved.back.coerceIn(0, furthest)
    periodStates[key] = PeriodState(index, back)

    val words = PeriodMath.Words(
        today = getString(R.string.today),
        thisWeek = getString(R.string.period_this_week),
        all = getString(R.string.period_all),
        lastDays = { getString(R.string.last_days, it) },
        range = { a, b -> getString(R.string.graph_month_range, a, b) },
    )
    val label = PeriodMath.label(mode, back, today, weekStart, words)

    if (modes.size > 1) {
        card.segmentText(modes.map { modeName(it) }, index) {
            periodStates[key] = PeriodState(it, 0)
            redraw()
        }
    } else card.headerEnd.removeAllViews()
    if (mode.span != PeriodMode.Span.ALL) {
        card.stepper(label, canGoBack = back < furthest, canGoForward = back > 0, after = true) { by ->
            periodStates[key] = PeriodState(index, (back - by).coerceIn(0, furthest))
            redraw()
        }
    }
    val range = PeriodMath.range(mode, back, today, weekStart, first)
    val (startMs, endMs) = PeriodMath.millis(range, ZoneId.systemDefault())
    return PeriodShown(mode, range.first, range.second, startMs, endMs, back, label)
}

/** A mode's name in a card's header */
internal fun CardPageFragment.modeName(mode: PeriodMode): String = when (mode.span) {
    PeriodMode.Span.DAY -> getString(R.string.period_day)
    PeriodMode.Span.WEEK -> getString(R.string.period_week)
    PeriodMode.Span.MONTH -> getString(R.string.period_month)
    PeriodMode.Span.YEAR -> getString(R.string.period_year)
    PeriodMode.Span.ALL -> getString(R.string.period_all)
    PeriodMode.Span.DAYS -> getString(R.string.period_days, mode.days)
}
