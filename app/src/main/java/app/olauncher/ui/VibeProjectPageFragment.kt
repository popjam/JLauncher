package app.olauncher.ui

import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import app.olauncher.R
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.VibeProjects
import app.olauncher.helper.Vibecoding
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A project's page: its own cards first (the upgraded projects' pages are subclasses that add them,
 * [ownCards]), then its vibecoding: its time over time with prompts, spend and tokens, the days worked
 * on it and the streak, when in the day, and its commits. The header is the project's icon and name on
 * its colour, or on its banner ([ProjectRegistry]).
 */
open class VibeProjectPageFragment : DetailPageFragment() {

    companion object {
        const val PROJECT = "project"
        fun args(project: String) = bundleOf(PROJECT to project)
    }

    /** The project's name, as vibecoding records it ([app.olauncher.helper.ProjectNames.canonical]) */
    internal val name get() = requireArguments().getString(PROJECT).orEmpty()
    internal val project: Project get() = ProjectRegistry.named(name)
    override val title get() = project.name
    override val icon get() = project.icon
    override val arrangeName = "page.vibeProject"
    override val parentRoute get() = Routes.list(this, ListPages.PROJECTS)
    /** Holding the header: this project's own settings, Settings › Projects › the project */
    override val settingsRoute get() = Routes.itemSettings(this, SettingsFragment.PROJECTS, project.id)
    override val headerColor: Int get() = project.color
    override val headerBanner get() = project.banner

    /** The project's colour, for its bars */
    internal val color get() = project.color
    internal val integers get() = NumberFormat.getIntegerInstance(Locale.getDefault())

    /** The cards of the project's own, above its vibecoding ones; none on the generic page */
    internal open fun ownCards() {}

    override fun render() {
        ownCards()
        vibeCards()
    }

    /** The vibecoding cards, or (with no cards of its own either) a note that there's nothing yet */
    internal fun vibeCards() {
        val days = VibeProjects.days(Vibecoding.days(requireContext()), project.name)
        if (days.isEmpty()) {
            if (cards.childCount == 0) Card(getString(R.string.vibe_project_time)).showNote(getString(R.string.no_data))
            return
        }
        timeCard(days)
        daysCard(days)
        dailyCards(DailySeries(days.mapValues { it.value.minutes / 60f }, days.keys.min(), DailyUnit.HOURS, color))
        hoursCard(days)
        commitsCard(days)
    }

    /** Time a day (or a month) over the chosen period, with its prompts, spend and tokens */
    private fun timeCard(days: Map<LocalDate, Vibecoding.Project>) {
        val card = Card(getString(R.string.vibe_project_time))
        val first = days.keys.min()
        val headline = HeadlineSlot(card)
        fun draw() {
            val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first,
                default = PeriodMode.WEEK, redraw = ::draw)
            val inPeriod = days.filterKeys { it in shown }
            val total = VibeProjects.total(inPeriod.values)
            headline.set(duration(total.minutes * 60_000L), listOf(
                resources.getQuantityString(R.plurals.vibe_prompts, total.prompts, total.prompts),
                resources.getQuantityString(R.plurals.day_count, inPeriod.size, inPeriod.size),
            ).joinToString(" · "))
            val buckets = VibeProjects.buckets(shown.start, shown.end)
            val sums = VibeProjects.sums(days, buckets)
            bars(card, buckets, sums.map { it.minutes.toFloat() }, tiles = listOf(
                integers.format(total.prompts) to getString(R.string.vibe_tile_prompts_total),
                String.format(Locale.getDefault(), "$%.2f", total.cost) to getString(R.string.vibe_tile_spend),
                tokens(total.tokens) to getString(R.string.vibe_tile_tokens),
            )) { i ->
                val p = sums[i]
                listOfNotNull(
                    bucketText(buckets[i]), duration(p.minutes * 60_000L),
                    resources.getQuantityString(R.plurals.vibe_prompts, p.prompts, p.prompts),
                    p.cost.takeIf { it > 0 }?.let { String.format(Locale.getDefault(), "$%.2f", it) },
                    p.tokens.takeIf { it > 0 }?.let { "${tokens(it)} ${getString(R.string.vibe_tile_tokens)}" },
                    p.commits.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.vibe_commits, it, it) },
                ).joinToString(" · ")
            }
        }
        draw()
    }

    /** Days worked on it, the streak now and the longest, and the first and last day */
    private fun daysCard(days: Map<LocalDate, Vibecoding.Project>) {
        val card = Card(getString(R.string.vibe_project_days))
        val (current, longest) = VibeProjects.streaks(days.keys, LocalDate.now())
        tiles(card, getString(R.string.vibe_project_span, dayText(days.keys.min()), dayText(days.keys.max())), listOf(
            integers.format(days.size) to getString(R.string.vibe_tile_days),
            integers.format(current) to getString(R.string.vibe_tile_streak),
            integers.format(longest) to getString(R.string.vibe_tile_longest),
        ))
    }

    /** Its time by hour of the day, over every day */
    private fun hoursCard(days: Map<LocalDate, Vibecoding.Project>) {
        val hours = VibeProjects.total(days.values).hours
        if (hours.sum() == 0) return
        val card = Card(getString(R.string.vibe_project_when))
        card.describe = { key ->
            val h = key as Int
            listOf(getString(R.string.sleep_span, hourClock(h), hourClock(h + 1)), duration(hours[h] * 60_000L)).joinToString(" · ")
        }
        val most = hours.max().toFloat()
        card.draw { s ->
            val top = s.dp(6f)
            val bottom = top + s.dp(100f)
            val column = s.width / 24
            s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
            (0 until 24).forEach { h ->
                val x = h * column
                if (hours[h] > 0) s.rect(x + s.dp(1f), bottom - hours[h] / most * (bottom - top), x + column - s.dp(1f), bottom, color, s.dp(3f))
                s.target(h, RectF(x, 0f, x + column, bottom + s.dp(24f)), RectF(x, top - s.dp(2f), x + column, bottom + s.dp(2f)))
            }
            listOf(0, 6, 12, 18).forEach { h ->
                val text = hourClock(h).replace(":00", "")
                if (h == 0) s.text(text, 0f, bottom + s.dp(18f), faint(140), s.sp(11f), Paint.Align.LEFT)
                else s.text(text, h * column + column / 2, bottom + s.dp(18f), faint(140), s.sp(11f))
            }
            s.height = bottom + s.dp(24f)
        }
    }

    /** Commits a day over a week or month, with the lines added and removed; none written yet, no card */
    private fun commitsCard(days: Map<LocalDate, Vibecoding.Project>) {
        val withCommits = days.filterValues { it.commits > 0 }
        if (withCommits.isEmpty()) return
        val card = Card(getString(R.string.vibe_project_commits))
        val headline = HeadlineSlot(card)
        fun draw() {
            val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.ALL), withCommits.keys.min(),
                default = PeriodMode.WEEK, redraw = ::draw)
            val total = VibeProjects.total(days.filterKeys { it in shown }.values)
            headline.set(resources.getQuantityString(R.plurals.vibe_commits, total.commits, total.commits),
                getString(R.string.vibe_project_lines, integers.format(total.added), integers.format(total.removed)))
            val buckets = VibeProjects.buckets(shown.start, shown.end)
            val sums = VibeProjects.sums(days, buckets)
            bars(card, buckets, sums.map { it.commits.toFloat() }) { i ->
                val p = sums[i]
                listOf(bucketText(buckets[i]), resources.getQuantityString(R.plurals.vibe_commits, p.commits, p.commits),
                    getString(R.string.vibe_project_lines, integers.format(p.added), integers.format(p.removed))).joinToString(" · ")
            }
        }
        draw()
    }

    /** A card's headline, set again each time its period changes */
    internal inner class HeadlineSlot(private val card: Card) {
        private var view: android.view.View? = null
        fun set(figure: String, caption: String) {
            view?.let { card.root.removeView(it) }
            val at = card.root.indexOfChild(card.scene)
            card.headline(figure, caption)
            view = card.root.getChildAt(at)
        }
    }

    /**
     * A bar per bucket (a day, or a month), labelled under it, with [tiles] under the bars if given.
     * A day's bar held opens that day.
     */
    internal fun bars(card: Card, buckets: List<Pair<LocalDate, LocalDate>>, values: List<Float>, tiles: List<Pair<String, String>>? = null, text: (Int) -> String) {
        val daily = buckets.all { it.second == it.first.plusDays(1) }
        val keys = buckets.map { if (daily) it.first else it }
        card.describe = { key -> text(keys.indexOf(key)) }
        val max = maxOf(values.maxOrNull() ?: 0f, 1f)
        val today = LocalDate.now()
        card.draw { s ->
            val top = s.dp(6f)
            val bottom = top + s.dp(110f)
            val column = s.width / buckets.size.coerceAtLeast(1)
            val gap = minOf(s.dp(2f), column * 0.15f)
            s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
            buckets.forEachIndexed { i, (from, to) ->
                val x = i * column
                val value = values[i]
                // A few months' bars stay bar-shaped rather than filling the card
                val inset = maxOf(gap, (column - s.dp(36f)) / 2)
                if (value <= 0f) s.rect(x + inset, bottom - s.dp(2f), x + column - inset, bottom, faint(45), s.dp(1f))
                else s.rect(x + inset, bottom - value / max * (bottom - top), x + column - inset, bottom,
                    if (today >= from && today < to) color else ColorUtils.setAlphaComponent(color, 190), minOf(s.dp(4f), column / 4))
                s.target(keys[i], RectF(x, 0f, x + column, bottom + s.dp(24f)), RectF(x, top - s.dp(2f), x + column, bottom + s.dp(2f)))
            }
            val step = if (daily) (if (buckets.size > 10) 5 else 1) else (if (buckets.size > 8) 3 else 1)
            labelIndices(buckets.size, step).forEach { i ->
                val from = buckets[i].first
                val label = if (daily) (if (buckets.size <= 7) from.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) else from.dayOfMonth.toString())
                    else from.format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault()))
                s.text(label, i * column + column / 2, bottom + s.dp(18f), faint(140), s.sp(12f))
            }
            var y = bottom + s.dp(24f)
            if (tiles != null) {
                y += s.dp(12f)
                val tileGap = s.dp(8f)
                val width = (s.width - tileGap * (tiles.size - 1)) / tiles.size
                tiles.forEachIndexed { i, (value, label) ->
                    val x = i * (width + tileGap)
                    s.rect(x, y, x + width, y + s.dp(64f), faint(18), s.dp(14f))
                    s.text(value, x + width / 2, y + s.dp(30f), ink, s.sp(17f), bold = true)
                    s.text(label, x + width / 2, y + s.dp(50f), faint(150), s.sp(12f))
                }
                y += s.dp(64f)
            }
            s.height = y
        }
    }

    /** "Tue 3 Nov" for a day's bar, "Nov 2026" for a month's (or the part of it shown) */
    internal fun bucketText(bucket: Pair<LocalDate, LocalDate>): String =
        if (bucket.second == bucket.first.plusDays(1)) dateText(bucket.first)
        else bucket.first.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))

    internal fun dayText(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(if (date.year == LocalDate.now().year) "d MMM" else "d MMM yyyy", Locale.getDefault()))

    private fun hourClock(hour: Int) = clock(java.time.LocalTime.of(hour % 24, 0))

    /** "4.2M", "380k", "900" */
    private fun tokens(count: Long): String = when {
        count >= 1_000_000 -> String.format(Locale.getDefault(), "%.1fM", count / 1_000_000.0)
        count >= 1_000 -> "${count / 1_000}k"
        else -> count.toString()
    }
}
