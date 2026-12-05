package app.olauncher.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.DetailMath
import app.olauncher.helper.Formats
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.StatKind
import app.olauncher.helper.Week
import app.olauncher.helper.allStats
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// The cards every place, shop, category and project page has, from one number a day, and the icons
// and colours those pages (and the lists they're opened from) show them with.

/** What a page's number a day counts */
internal enum class DailyUnit { HOURS, DOLLARS, COUNT }

/**
 * One number a day ([values]: hours there, dollars spent, hours worked on it), counted from [first]
 * (days without one are 0), in [unit], drawn in [color].
 */
internal class DailySeries(val values: Map<LocalDate, Float>, val first: LocalDate, val unit: DailyUnit, val color: Int) {

    /** In full: "1h 12m", "$12.40" */
    fun full(value: Float): String = when (unit) {
        DailyUnit.HOURS -> Formats.duration((value * 3_600_000L).roundToLong())
        DailyUnit.DOLLARS -> money(value)
        DailyUnit.COUNT -> countText(value)
    }

    /** Short, for a chart: "1.2h", "40m", "$12" */
    fun short(value: Float): String = when (unit) {
        DailyUnit.HOURS -> if (value > 0f && value < 1f) "${(value * 60).roundToInt()}m" else String.format(Locale.getDefault(), "%.1fh", value).replace(".0h", "h")
        // Cents only under $10, and not on whole dollars (an axis's $5)
        DailyUnit.DOLLARS -> if (value > 0f && value < 10f && (value * 100).roundToInt() % 100 != 0) String.format(Locale.getDefault(), "$%.2f", value)
            else "$" + value.roundToInt()
        DailyUnit.COUNT -> countText(value)
    }

    /** A count: whole, or with one decimal for an average under 10 */
    private fun countText(value: Float): String =
        if (value != value.roundToInt().toFloat() && value < 10f) String.format(Locale.getDefault(), "%.1f", value) else value.roundToInt().toString()

    private fun money(value: Float): String {
        val cents = (value * 100).roundToLong()
        return if (cents < 0) "−" + money(-value) else String.format(Locale.getDefault(), "$%,d.%02d", cents / 100, cents % 100)
    }

    companion object {
        /** Cents a day as dollars */
        fun dollars(cents: Map<LocalDate, Long>, first: LocalDate, color: Int) = DailySeries(cents.mapValues { it.value / 100f }, first, DailyUnit.DOLLARS, color)
    }
}

/**
 * Trends, All time, How often and By weekday for [series], in that order; [usualDays] (a place's)
 * goes under By weekday.
 */
internal fun CardPageFragment.dailyCards(series: DailySeries, usualDays: String? = null) {
    if (series.first > LocalDate.now()) return
    dailyTrendCard(series)
    dailyAllTimeCard(series)
    dailyHowOftenCard(series)
    dailyWeekdayCard(series, usualDays)
}

/** The average a day each week, month or year (a choice in the card), as a line */
internal fun CardPageFragment.dailyTrendCard(series: DailySeries) {
    val options = listOf(getString(R.string.trend_weeks), getString(R.string.trend_months), getString(R.string.trend_years))
    toggleCard(getString(R.string.stat_trend), options) { card, picked ->
        val grouping = DetailMath.Grouping.entries[picked]
        val today = LocalDate.now()
        val points = DetailMath.trend(series.values, series.first, today, grouping, Week.first)
        if (points.isEmpty()) return@toggleCard card.showNote(getString(R.string.no_data))
        val max = DetailMath.niceMax(points.maxOf { it.average })
        val ticks = listOf(0f, max / 2, max)
        val color = series.color
        fun name(point: DetailMath.Point): String = when (grouping) {
            DetailMath.Grouping.WEEKS -> getString(R.string.week_number, point.start.get(Week.fields.weekOfWeekBasedYear()))
            DetailMath.Grouping.MONTHS -> point.start.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
            DetailMath.Grouping.YEARS -> point.start.year.toString()
        }
        fun label(point: DetailMath.Point): String = when (grouping) {
            DetailMath.Grouping.WEEKS -> getString(R.string.week_short, point.start.get(Week.fields.weekOfWeekBasedYear()))
            DetailMath.Grouping.MONTHS -> point.start.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            DetailMath.Grouping.YEARS -> point.start.year.toString()
        }
        card.describe = { key ->
            val i = key as Int
            val point = points[i]
            listOf(
                if (i == points.lastIndex) getString(R.string.graph_so_far, name(point)) else name(point),
                getString(R.string.stat_label, getString(R.string.detail_a_day), series.full(point.average)),
                getString(R.string.stat_label, getString(R.string.total), series.full(point.total)),
            ).joinToString("\n")
        }
        card.draw { s ->
            val labelSize = s.sp(11.5f)
            val left = (ticks.maxOf { s.textWidth(series.short(it), labelSize) }) + s.dp(8f)
            val right = s.width - s.dp(10f)
            val top = s.dp(10f)
            val bottom = top + s.dp(120f)
            val count = points.size
            fun x(i: Int) = if (count == 1) (left + right) / 2 else left + i * (right - left) / (count - 1)
            fun y(value: Float) = bottom - (value / max).coerceIn(0f, 1f) * (bottom - top)
            ticks.forEach { tick ->
                s.line(left, y(tick), right, y(tick), faint(30), s.dp(1f))
                s.text(series.short(tick), left - s.dp(8f), y(tick) + labelSize * 0.35f, faint(140), labelSize, Paint.Align.RIGHT)
            }
            val line = points.mapIndexed { i, p -> PointF(x(i), y(p.average)) }
            if (line.size > 1) s.area(line, bottom, ColorUtils.setAlphaComponent(color, 70))
            s.polyline(line, color, s.dp(3f))
            line.forEachIndexed { i, p ->
                if (i == points.lastIndex) s.ring(p.x, p.y, s.dp(5.5f), color, s.dp(2.5f)) else s.circle(p.x, p.y, s.dp(4f), color)
            }
            val labelY = bottom + s.dp(20f)
            labelIndices(count, maxOf(1, (count + 3) / 4)).forEach { i ->
                val align = when {
                    count == 1 -> Paint.Align.CENTER
                    i == 0 -> Paint.Align.LEFT
                    i == count - 1 -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
                s.text(label(points[i]), x(i), labelY, faint(140), s.sp(12f), align)
            }
            s.height = labelY + s.dp(6f)
            val half = if (count == 1) right - left else (right - left) / (count - 1) / 2
            points.indices.forEach { i ->
                s.target(i, RectF(x(i) - half, 0f, x(i) + half, s.height), RectF(x(i) - s.dp(11f), top - s.dp(8f), x(i) + s.dp(11f), bottom + s.dp(8f)), s.dp(11f))
            }
        }
    }
}

/** The total so far, the average a day, the best day, and the first and last day with anything */
internal fun CardPageFragment.dailyAllTimeCard(series: DailySeries) {
    val today = LocalDate.now()
    val all = DetailMath.allTime(series.values, series.first, today)
    val card = Card(getString(R.string.stat_over_time))
    if (all.activeDays == 0) return card.showNote(getString(R.string.no_data))
    fun day(date: LocalDate) = date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yy", Locale.getDefault()))
    // Rows of tiles: a figure, what it is, and the day it stands for (tapped for its details, held to open it)
    class Tile(val value: String, val label: String, val date: LocalDate?)
    val rows = listOf(
        listOf(
            Tile(series.full(all.total), getString(R.string.detail_total), null),
            Tile(series.full(all.perDay), getString(R.string.detail_a_day_lower), null),
            Tile(series.full(all.best), getString(R.string.detail_best_day), all.bestDay),
        ),
        listOf(
            Tile(all.firstActive?.let(::day) ?: "–", getString(R.string.detail_first_day), all.firstActive),
            Tile(all.lastActive?.let(::day) ?: "–", getString(R.string.detail_last_day), all.lastActive),
        ),
    )
    card.describe = { key -> (key as LocalDate).let { listOf(dateText(it), series.full(series.values[it] ?: 0f)).joinToString(" · ") } }
    card.draw { s ->
        val gap = s.dp(8f)
        val height = s.dp(64f)
        var y = 0f
        rows.forEach { row ->
            val width = (s.width - gap * (row.size - 1)) / row.size
            row.forEachIndexed { i, tile ->
                val x = i * (width + gap)
                s.rect(x, y, x + width, y + height, faint(18), s.dp(14f))
                s.text(tile.value, x + width / 2, y + s.dp(30f), ink, s.sp(17f), bold = true)
                s.text(tile.label, x + width / 2, y + s.dp(50f), faint(150), s.sp(12f))
                tile.date?.let { s.target(it, RectF(x, y, x + width, y + height), RectF(x, y, x + width, y + height), s.dp(14f)) }
            }
            y += height + gap
        }
        s.height = y - gap
    }
}

/** How many days of the period had anything, and a dot for each day, filled on those days */
internal fun CardPageFragment.dailyHowOftenCard(series: DailySeries) {
    periodCard(getString(R.string.stat_how_often), listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), series.first, PeriodMode.MONTH) { card, shown ->
        val today = LocalDate.now()
        val days = shown.days.filter { it >= series.first && it <= today }
        val active = DetailMath.activeDays(series.values, shown.start, shown.end)
        val count = days.count { it in active }
        card.describe = { key -> (key as LocalDate).let { listOf(dateText(it), series.full(series.values[it] ?: 0f)).joinToString(" · ") } }
        if (days.isEmpty()) return@periodCard card.showNote(getString(R.string.no_data))
        val headline = getString(R.string.n_of_days, count, days.size)
        card.draw { s ->
            s.text(headline, 0f, s.sp(17f), ink, s.sp(17f), Paint.Align.LEFT, bold = true)
            val top = s.sp(17f) + s.dp(14f)
            val dots = calendarDots(days, s.width, s.dp(12f), s.dp(34f))
            dots.forEach { (date, at) ->
                val cx = at.x
                val cy = top + at.y
                s.circle(cx, cy, dots.radius, if (date in active) series.color else faint(35))
                s.target(date, RectF(cx - dots.cell / 2, cy - dots.cell / 2, cx + dots.cell / 2, cy + dots.cell / 2),
                    RectF(cx - dots.radius - s.dp(2f), cy - dots.radius - s.dp(2f), cx + dots.radius + s.dp(2f), cy + dots.radius + s.dp(2f)), dots.radius + s.dp(2f))
            }
            s.height = top + dots.height
        }
    }
}

/** Where each day's dot goes: centres in a calendar [width] wide, with the [radius] and [cell] they get and the [height] they take */
internal class CalendarDots(private val at: List<Pair<LocalDate, PointF>>, val radius: Float, val cell: Float, val height: Float) : Iterable<Pair<LocalDate, PointF>> {
    override fun iterator() = at.iterator()
}

/**
 * A dot per day of [days] (in order, no gaps): up to six weeks as a month calendar (a column per
 * weekday); more as weeks side by side (a row per weekday), wrapping into more blocks if they don't fit
 * with cells at least [minCell] (and at most [maxCell]) across.
 */
internal fun calendarDots(days: List<LocalDate>, width: Float, minCell: Float, maxCell: Float): CalendarDots {
    if (days.isEmpty()) return CalendarDots(emptyList(), 0f, 0f, 0f)
    val lead = Week.column(days.first())
    val places = days.indices.map { lead + it }
    val weeks = (places.last() / 7) + 1
    return if (weeks <= 6) {
        val cell = minOf(width / 7, maxCell)
        val left = (width - cell * 7) / 2
        CalendarDots(days.mapIndexed { i, d -> d to PointF(left + places[i] % 7 * cell + cell / 2, places[i] / 7 * cell + cell / 2) }, cell * 0.34f, cell, weeks * cell)
    } else {
        val perBlock = maxOf(1, minOf(weeks, (width / minCell).toInt()))
        val cell = minOf(width / perBlock, maxCell)
        val blockGap = cell
        val blockHeight = 7 * cell
        val blocks = (weeks + perBlock - 1) / perBlock
        CalendarDots(days.mapIndexed { i, d ->
            val week = places[i] / 7
            val block = week / perBlock
            d to PointF(week % perBlock * cell + cell / 2, block * (blockHeight + blockGap) + places[i] % 7 * cell + cell / 2)
        }, cell * 0.34f, cell, blocks * blockHeight + (blocks - 1) * blockGap)
    }
}

/** The average of every Monday, every Tuesday and so on, as bars; [usualDays] under them */
internal fun CardPageFragment.dailyWeekdayCard(series: DailySeries, usualDays: String? = null) {
    val today = LocalDate.now()
    val card = Card(getString(R.string.stat_by_weekday))
    card.subtitle(getString(when (series.unit) {
        DailyUnit.HOURS -> R.string.average_hours
        DailyUnit.DOLLARS -> R.string.average_spent
        DailyUnit.COUNT -> R.string.average_contacts
    }))
    if (java.time.temporal.ChronoUnit.DAYS.between(series.first, today) < 6) return card.showNote(getString(R.string.needs_more_days))
    val averages = DetailMath.weekdayAverages(series.values, series.first, today, Week.first)
    val order = (0 until 7).map { Week.first.plus(it.toLong()) }
    val max = DetailMath.niceMax(averages.filterNotNull().maxOrNull() ?: 0f)
    card.describe = { key ->
        val i = key as Int
        listOf(order[i].getDisplayName(TextStyle.FULL, Locale.getDefault()),
            getString(R.string.stat_label, getString(R.string.average), averages[i]?.let { series.full(it) } ?: "–")).joinToString("\n")
    }
    card.draw { s ->
        val column = s.width / 7
        val top = s.dp(18f)
        val bottom = top + s.dp(80f)
        averages.forEachIndexed { i, average ->
            val x = i * column + s.dp(7f)
            val barWidth = column - s.dp(14f)
            if (average == null || average <= 0f) s.rect(x, bottom - s.dp(2f), x + barWidth, bottom, faint(45), s.dp(1f))
            else {
                val barTop = bottom - minOf(average, max) / max * (bottom - top)
                s.rect(x, barTop, x + barWidth, bottom, series.color, s.dp(6f))
                s.text(series.short(average), x + barWidth / 2, barTop - s.dp(6f), faint(220), s.sp(11.5f))
            }
            s.text(order[i].getDisplayName(TextStyle.NARROW, Locale.getDefault()), x + barWidth / 2, bottom + s.dp(18f), faint(140), s.sp(12f))
            s.target(i, RectF(i * column, 0f, (i + 1) * column, bottom + s.dp(24f)), RectF(x - s.dp(3f), top - s.dp(4f), x + barWidth + s.dp(3f), bottom + s.dp(2f)))
        }
        s.height = bottom + s.dp(24f)
    }
    if (!usualDays.isNullOrEmpty()) card.root.addView(card.textView(Style.TEXT_SMALL, 160).apply {
        text = getString(R.string.detail_usual_days, usualDays)
        updatePadding(top = 10.dpToPx())
    }, card.root.indexOfChild(card.scene) + 1)
}

// --- Icons and colours of places' kin: shops, categories and projects ---

/** Money's gold, for shops and categories */
internal val moneyGoldColor: Int get() = StatKind.MONEY.shades!!.let { ColorUtils.blendARGB(it.first, it.second, 0.3f) }

/** Vibecoding's own colour, for projects */
internal fun vibecodingColor(context: Context): Int =
    runCatching { context.allStats(MoodStore(context).load()).firstOrNull { it.kind == StatKind.VIBECODING }?.themeColor }.getOrNull() ?: Style.Palette.PURPLE

/** The colour [kind]'s icons and pages are in: gold for money, Vibecoding's colour for projects */
internal fun itemColor(context: Context, kind: ItemIcons.Kind): Int = when (kind) {
    ItemIcons.Kind.SHOP, ItemIcons.Kind.CATEGORY -> moneyGoldColor
    ItemIcons.Kind.PROJECT -> vibecodingColor(context)
}

/**
 * A grid of every icon in the place icon set ([PlaceIcons]) in [color], [current] outlined, titled
 * [title]; [onPick] gets the one tapped.
 */
internal fun Fragment.pickIcon(title: String, current: String?, color: Int, onPick: (String) -> Unit) {
    val context = requireContext()
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val columns = 6
    val cell = 48.dpToPx()
    var dialog: androidx.appcompat.app.AlertDialog? = null
    val grid = GridLayout(context).apply {
        columnCount = columns
        PlaceIcons.KEYS.forEach { key ->
            addView(FrameLayout(context).apply {
                contentDescription = key
                if (key == current) background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = Style.radiusSmall
                    setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 120))
                }
                addView(View(context).apply { background = PlaceIcons.drawable(key, color, 26.dpToPx()) },
                    FrameLayout.LayoutParams(26.dpToPx(), 26.dpToPx(), Gravity.CENTER))
                setOnClickListener {
                    onPick(key)
                    dialog?.dismiss()
                }
            }, GridLayout.LayoutParams().apply {
                width = cell
                height = cell
            })
        }
    }
    dialog = AppDialog(context)
        .setTitle(title)
        .setView(android.widget.ScrollView(context).apply {
            addView(FrameLayout(context).apply {
                setPadding(16.dpToPx(), 8.dpToPx(), 16.dpToPx(), 0)
                addView(grid, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
            })
        })
        .setNegativeButton(R.string.cancel, null)
        .show()
        .also { AppDialog.fitScreen(it) }
}

/** The icon picker for a shop's, category's or project's icon; [onPicked] runs once a new one is kept */
internal fun Fragment.pickItemIcon(kind: ItemIcons.Kind, name: String, onPicked: () -> Unit) {
    val context = requireContext()
    pickIcon(getString(R.string.places_icon), ItemIcons.icon(context, kind, name), itemColor(context, kind)) { key ->
        ItemIcons.set(context, kind, name, key)
        onPicked()
    }
}
