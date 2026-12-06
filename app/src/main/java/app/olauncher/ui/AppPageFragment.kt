package app.olauncher.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.AppGroups
import app.olauncher.helper.AppHabits
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.PhoneHabits
import app.olauncher.helper.ScreenHeat
import app.olauncher.helper.dpToPx
import app.olauncher.ui.StatPageFragment.Companion.HABIT_DAYS
import app.olauncher.ui.StatPageFragment.Companion.NOT_APPS
import app.olauncher.ui.StatPageFragment.Companion.PHONE
import app.olauncher.ui.StatPageFragment.Source
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * An app's page (hold it on Screen time's Apps card): its time on the phone, the Mac and the TV
 * together, each device's share, the hours it's usually used, its opens on the phone, and the names
 * it's combined from, with "Combine with…" and "Split".
 */
class AppPageFragment : DetailPageFragment() {

    companion object {
        const val APP = "app"
        fun args(app: String) = bundleOf(APP to app)
    }

    private val app get() = requireArguments().getString(APP).orEmpty()
    override val title get() = app
    override val icon get() = StatIcons.SCREEN
    override val arrangeName get() = "page.app"

    /** Pulling up: Screen time's page, where the apps are */
    override val parentRoute get() = Routes.stat(MoodStore.USAGE)

    /** By device key, then day: the app's time in ms */
    private var mine: Map<String, Map<LocalDate, Long>> = emptyMap()
    private var sources: List<Source> = emptyList()

    override fun render() {
        val context = requireContext()
        val usage = AppGroups.usage(context, NOT_APPS)
        val totals = AppGroups.totals(usage)
        val manual = AppGroups.manual(context)
        val members = AppGroups.members(totals, manual, app)
        mine = usage.mapValues { (_, days) -> days.mapValues { (_, apps) -> members.sumOf { apps[it] ?: 0L } }.filterValues { it > 0 } }
        sources = deviceSources(context, MoodStore(context).load().usageColor)
        val first = mine.values.flatMap { it.keys }.minOrNull()
        if (first != null) {
            timeCard(first)
            devicesCard(first)
            hoursCard(first, members)
        }
        opensCard(members)
        namesCard(members, totals, manual)
    }

    private fun ms(source: Source, date: LocalDate) = mine[source.key]?.get(date) ?: 0L

    /** Days, or months for a year or more, each device's time stacked; a headline of the total and a day's average */
    private fun timeCard(first: LocalDate) {
        val card = Card(getString(R.string.time))
        val used = sources.filter { s -> mine[s.key].orEmpty().isNotEmpty() }
        if (used.size > 1) used.forEach { card.keyItem(it.color, it.name, icon = it.icon) }
        var headline: View? = null
        fun draw() {
            val period = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first, default = PeriodMode.MONTH, redraw = ::draw)
            val today = LocalDate.now()
            val days = period.days.filter { it <= today }
            val total = days.sumOf { d -> used.sumOf { ms(it, d) } }
            headline = card.replaceHeadline(headline, duration(total),
                if (days.isEmpty()) "" else getString(R.string.a_day, duration(total / days.size)))
            val byMonth = period.mode.span == PeriodMode.Span.YEAR || period.mode.span == PeriodMode.Span.ALL
            if (!byMonth) {
                card.describe = { key -> dayText(key as LocalDate, used) }
                stackedColumns(card, period.days, used.map { s -> period.days.map { ms(s, it) } }, used.map { it.color },
                    labelStep = if (period.days.size > 10) 5 else 1) { i -> if (period.days.size > 10) period.days[i].dayOfMonth.toString()
                    else period.days[i].format(DateTimeFormatter.ofPattern("EEEEE", Locale.getDefault())) }
            } else {
                val months = generateSequence(YearMonth.from(period.start)) { it.plusMonths(1) }.takeWhile { !it.atDay(1).isAfter(period.end.minusDays(1)) }.toList()
                fun monthMs(s: Source, m: YearMonth) = mine[s.key].orEmpty().filterKeys { YearMonth.from(it) == m }.values.sum()
                card.describe = { key ->
                    val m = key as YearMonth
                    (listOf(m.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())),
                        getString(R.string.stat_label, getString(R.string.total), duration(used.sumOf { monthMs(it, m) })))
                        + used.filter { monthMs(it, m) > 0 }.map { getString(R.string.stat_label, it.name, duration(monthMs(it, m))) }).joinToString("\n")
                }
                stackedColumns(card, months, used.map { s -> months.map { monthMs(s, it) } }, used.map { it.color },
                    labelStep = if (months.size > 12) 3 else 2) { i -> months[i].format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault())) }
            }
        }
        draw()
    }

    private fun dayText(date: LocalDate, used: List<Source>): String =
        (listOf(dateText(date), getString(R.string.stat_label, getString(R.string.total), duration(used.sumOf { ms(it, date) })))
            + used.filter { ms(it, date) > 0 }.map { getString(R.string.stat_label, it.name, duration(ms(it, date))) }).joinToString("\n")

    /** Each device's time in the period, longest first, with its share */
    private fun devicesCard(first: LocalDate) {
        val card = Card(getString(R.string.app_devices))
        fun draw() {
            val period = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first, default = PeriodMode.MONTH, redraw = ::draw)
            val rows = sources.map { s -> s to period.days.sumOf { ms(s, it) } }.filter { it.second > 0 }.sortedByDescending { it.second }
            val total = rows.sumOf { it.second }
            if (rows.isEmpty()) return card.showNote(getString(R.string.no_data))
            card.describe = { key ->
                val (s, ms) = rows[key as Int]
                listOf(s.name, getString(R.string.stat_label, getString(R.string.time), duration(ms)),
                    getString(R.string.stat_label, getString(R.string.share_of), "${(ms * 100f / total).roundToInt()}%")).joinToString("\n")
            }
            stackedBars(card, rows.map { (s, ms) -> s.name to listOf(s.color to ms) }, rows.map { it.first.icon }) { ms ->
                duration(ms) + " · " + (ms * 100f / total).roundToInt() + "%"
            }
        }
        draw()
    }

    /**
     * Minutes in each hour on an average day the app was used: the phone's from its opens and closes,
     * the Mac's and TV's spread over the times the device was in use that day, by the app's share of it.
     */
    private fun hoursCard(first: LocalDate, members: List<String>) {
        val context = requireContext()
        val habits = AppHabits.days(context)
        val phoneSpans = PhoneHabits.days(context)
        val deviceDays = DeviceTime.Device.values().associate { it.key to DeviceTime.days(context, it) }
        val card = Card(getString(R.string.app_usual_hours))
        val used = sources.filter { s -> mine[s.key].orEmpty().isNotEmpty() }
        if (used.size > 1) used.forEach { card.keyItem(it.color, it.name, icon = it.icon) }
        fun hours(source: Source, date: LocalDate): DoubleArray {
            val ms = ms(source, date)
            if (ms <= 0) return DoubleArray(24)
            if (source.key == PHONE) {
                val day = habits[date]
                val known = members.mapNotNull { day?.get(it) }
                if (known.any { it.hours.sum() > 0 }) return DoubleArray(24) { h -> known.sumOf { it.hours[h] }.toDouble() }
                return ScreenHeat.spread(phoneSpans[date]?.spans.orEmpty(), ms / 60_000.0)
            }
            return ScreenHeat.spread(deviceDays[source.key]?.get(date)?.spans.orEmpty(), ms / 60_000.0)
        }
        fun draw() {
            val period = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first, default = PeriodMode.MONTH, redraw = ::draw)
            val days = period.days.filter { d -> used.any { ms(it, d) > 0 } }
            if (days.isEmpty()) return card.showNote(getString(R.string.no_data))
            val bySource = used.map { s ->
                val sum = DoubleArray(24)
                days.forEach { d -> hours(s, d).forEachIndexed { h, m -> sum[h] += m } }
                sum.map { (it / days.size * 60_000).toLong() }
            }
            if (bySource.all { list -> list.all { it == 0L } }) return card.showNote(getString(R.string.no_data))
            val hourKeys = (0 until 24).toList()
            card.describe = { key ->
                val h = key as Int
                (listOf(getString(R.string.sleep_span, hourText(h), hourText(h + 1)),
                    getString(R.string.stat_label, getString(R.string.total), duration(bySource.sumOf { it[h] })))
                    + used.indices.filter { bySource[it][h] > 0 }.map { getString(R.string.stat_label, used[it].name, duration(bySource[it][h])) }).joinToString("\n")
            }
            stackedColumns(card, hourKeys, bySource, used.map { it.color }, labelStep = 6) { i ->
                // Not the first and last hours: their labels would run off the edges
                if (i == 0 || i == 23) "" else hourText(i).replace(":00", "")
            }
        }
        draw()
    }

    private fun hourText(h: Int) = clock(LocalTime.of(h % 24, 0))

    /** The phone's opens a day, where the phone has counted them */
    private fun opensCard(members: List<String>) {
        val habits = AppHabits.days(requireContext())
        val opens = habits.mapValues { (_, apps) -> members.sumOf { apps[it]?.opens ?: 0 } }.filterValues { it > 0 }
        val first = opens.keys.minOrNull() ?: return
        val card = Card(getString(R.string.app_opens), icon = StatIcons.PHONE)
        val color = sources.first().color
        var headline: View? = null
        card.describe = { key ->
            val date = key as LocalDate
            listOf(dateText(date), getString(R.string.stat_label, getString(R.string.app_opens), (opens[date] ?: 0).toString())).joinToString("\n")
        }
        fun draw() {
            val period = periodNav(card, listOf(PeriodMode.days(HABIT_DAYS)), first, redraw = ::draw)
            val known = period.days.filter { it in habits }
            val average = if (known.isEmpty()) 0 else (known.sumOf { opens[it] ?: 0 }.toFloat() / known.size).roundToInt()
            headline = card.replaceHeadline(headline, average.toString(), getString(R.string.app_opens_a_day))
            stackedColumns(card, period.days, listOf(period.days.map { (opens[it] ?: 0).toLong() }), listOf(color), labelStep = 2,
                axis = { it.toString() }) { i -> period.days[i].dayOfMonth.toString() }
        }
        draw()
    }

    /** The names the app goes by on each device, and the buttons to combine it with others or split it */
    private fun namesCard(members: List<String>, totals: Map<String, Long>, manual: Map<String, String>) {
        val card = Card(getString(R.string.app_names))
        val usage = AppGroups.usage(requireContext(), NOT_APPS)
        val shown = members.ifEmpty { listOf(app) }
        card.draw { s ->
            val row = s.dp(28f)
            shown.forEachIndexed { i, name ->
                val y = i * row
                s.text(name, 0f, y + s.dp(17f), faint(220), s.sp(13.5f), Paint.Align.LEFT)
                // The devices it's on, at the right
                var x = s.width
                sources.reversed().filter { src -> usage[src.key].orEmpty().values.any { (it[name] ?: 0L) > 0 } }.forEach { src ->
                    x -= s.dp(22f)
                    s.icon(src.icon, x, y + s.dp(5f), s.dp(16f), src.color)
                }
            }
            s.height = shown.size * row
        }
        val buttons = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        buttons.addView(pillButton(requireContext(), ink, getString(R.string.app_combine), null) { combine(totals, manual) })
        if (AppGroups.isCombined(manual, app)) {
            buttons.addView(pillButton(requireContext(), ink, getString(R.string.app_split), null) {
                AppGroups.setManual(requireContext(), AppGroups.split(manual, app))
                val still = AppGroups.members(totals, AppGroups.manual(requireContext()), app)
                if (still.isEmpty()) findNavController().popBackStack() else rebuild()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 10.dpToPx() })
        }
        card.root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 14.dpToPx()
        })
    }

    /** Picks apps to combine with this one, then the name they're shown under */
    private fun combine(totals: Map<String, Long>, manual: Map<String, String>) {
        val context = requireContext()
        val resolved = AppGroups.resolve(totals, manual)
        val others = resolved.entries.groupBy({ it.value }, { totals[it.key] ?: 0L }).mapValues { it.value.sum() }
            .filterKeys { it != app }.entries.sortedByDescending { it.value }.map { it.key }
        if (others.isEmpty()) return
        val picked = BooleanArray(others.size)
        Sheet(context)
            .setTitle(R.string.app_combine)
            .setMultiChoiceItems(others.toTypedArray(), picked) { _, i, on -> picked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.next) { _, _ ->
                val names = listOf(app) + others.filterIndexed { i, _ -> picked[i] }
                if (names.size < 2) return@setPositiveButton
                Sheet(context)
                    .setTitle(R.string.app_shown_name)
                    .setItems(names.toTypedArray()) { _, i ->
                        AppGroups.setManual(context, AppGroups.combine(manual, names, names[i]))
                        reopen(names[i])
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            .show()
    }

    /** The page again, for the app under [name] */
    private fun reopen(name: String) {
        if (!isAdded) return
        if (name == app) return rebuild()
        val nav = findNavController()
        nav.popBackStack()
        runCatching { nav.navigate(R.id.appPageFragment, args(name)) }
    }
}

/** The phone, the Mac and the TV, in shades of Screen time's [color] (as on its page) */
internal fun CardPageFragment.deviceSources(context: Context, color: Int): List<Source> = listOf(
    Source(PHONE, context.getString(R.string.device_phone), StatIcons.PHONE, color),
    Source(DeviceTime.Device.MAC.key, context.getString(R.string.device_mac), StatIcons.LAPTOP, ColorUtils.blendARGB(color, android.graphics.Color.WHITE, 0.45f)),
    Source(DeviceTime.Device.TV.key, context.getString(R.string.device_tv), StatIcons.TV, ColorUtils.blendARGB(color, android.graphics.Color.BLACK, 0.4f)),
)

/** A headline in place of [old] (the last one this card showed, if any); returns it, for next time */
internal fun CardPageFragment.Card.replaceHeadline(old: View?, figure: String, caption: String): View? {
    old?.let { root.removeView(it) }
    headline(figure, caption)
    return root.getChildAt(root.indexOfChild(scene) - 1)
}

/** The text between a card's ‹ › arrows, changed to [text] */
internal fun CardPageFragment.Card.relabel(text: String) {
    val period = periodUi ?: return
    periodUi = period.copy(label = text)
    renderControls()
}

/**
 * A column per key, each of [values]' series stacked bottom up in its [colors], on a scale with its top
 * labelled ([axis], hours by default); [label] under every [labelStep]th. Tapping one picks its key.
 */
internal fun CardPageFragment.stackedColumns(
    card: CardPageFragment.Card,
    keys: List<Any>,
    values: List<List<Long>>,
    colors: List<Int>,
    labelStep: Int,
    axis: ((Long) -> String)? = null,
    label: (Int) -> String,
) {
    val totals = keys.indices.map { i -> values.sumOf { it.getOrElse(i) { 0L } } }
    val most = totals.maxOrNull() ?: 0L
    // Counts up to the next 5; times up to the next of a few round durations
    val top = if (axis != null) maxOf(most, 1L).let { m -> if (m <= 5) 5L else (ceil(m / 5.0) * 5).toLong() }
    else listOf(10L, 30L, 60L, 120L, 240L, 360L, 480L, 720L, 960L, 1440L).map { it * 60_000L }.firstOrNull { it >= most } ?: (ceil(most / 3_600_000.0).toLong() * 3_600_000L)
    val topText = axis?.invoke(top) ?: duration(top)
    card.draw { s ->
        val textSize = s.sp(11f)
        val head = s.dp(14f)
        val bottom = head + s.dp(110f)
        val column = s.width / keys.size.coerceAtLeast(1)
        val gap = minOf(s.dp(2f), column * 0.15f)
        s.text(topText, 0f, s.sp(10f), faint(130), textSize, Paint.Align.LEFT)
        s.line(0f, head, s.width, head, faint(22), s.dp(1f))
        s.line(0f, bottom, s.width, bottom, faint(40), s.dp(1f))
        keys.forEachIndexed { i, key ->
            val x = i * column
            var y = bottom
            if (totals[i] <= 0L) s.rect(x + gap, bottom - s.dp(2f), x + column - gap, bottom, faint(45), s.dp(1f))
            values.forEachIndexed { series, list ->
                val v = list.getOrElse(i) { 0L }
                if (v <= 0L) return@forEachIndexed
                val h = v.toFloat() / top * (bottom - head)
                s.rect(x + gap, y - h, x + column - gap, y, colors[series], minOf(s.dp(3f), column / 4))
                y -= h
            }
            s.target(key, RectF(x, 0f, x + column, bottom + s.dp(22f)), RectF(x, head - s.dp(2f), x + column, bottom + s.dp(2f)))
        }
        labelIndices(keys.size, labelStep).forEach { i ->
            s.text(label(i), i * column + column / 2, bottom + s.dp(16f), faint(140), textSize)
        }
        s.height = bottom + s.dp(22f)
    }
}

/**
 * A bar per row with its name (and [icons] before the names), split into its parts' colours, with
 * [text] of its total after it. Each row's index is its key, to tap or hold.
 */
internal fun CardPageFragment.stackedBars(card: CardPageFragment.Card, rows: List<Pair<String, List<Pair<Int, Long>>>>, icons: List<String?>?, text: (Long) -> String) {
    val totals = rows.map { r -> r.second.sumOf { it.second } }
    val most = totals.maxOrNull() ?: 0L
    if (most <= 0L) return card.showNote(getString(R.string.no_data))
    card.draw { s ->
        val nameSize = s.sp(13f)
        val textPaint = TextPaint().apply { textSize = nameSize }
        val iconSpace = if (icons != null) s.dp(20f) else 0f
        val countWidth = totals.maxOf { s.textWidth(text(it), s.sp(12f)) } + s.dp(10f)
        val left = minOf(maxOf(s.dp(60f), rows.maxOf { s.textWidth(it.first, nameSize) } + s.dp(12f)), s.width * 0.42f) + iconSpace
        val longest = s.width - left - countWidth
        val rowHeight = s.dp(28f)
        rows.forEachIndexed { i, (name, parts) ->
            val y = i * rowHeight
            icons?.getOrNull(i)?.let { s.icon(it, 0f, y + s.dp(4f), s.dp(14f), faint(190)) }
            val shownName = TextUtils.ellipsize(name, textPaint, left - iconSpace - s.dp(8f), TextUtils.TruncateAt.END).toString()
            s.text(shownName, iconSpace, y + s.dp(16f), faint(220), nameSize, Paint.Align.LEFT)
            val length = maxOf(longest * totals[i] / most, s.dp(3f))
            var x = left
            parts.filter { it.second > 0 }.forEach { (color, ms) ->
                val w = length * ms / totals[i]
                s.rect(x, y + s.dp(5f), x + w, y + s.dp(19f), color, s.dp(2f))
                x += w
            }
            s.text(text(totals[i]), left + length + s.dp(8f), y + s.dp(16.5f), faint(150), s.sp(12f), Paint.Align.LEFT)
            s.target(i, RectF(0f, y, s.width, y + rowHeight))
        }
        s.height = rows.size * rowHeight
    }
}
