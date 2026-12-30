package app.olauncher.ui

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.updatePadding
import app.olauncher.helper.Formats
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.BlockItems
import app.olauncher.helper.Breaks
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownLog
import app.olauncher.helper.LockdownStats
import app.olauncher.helper.MacHeartbeat
import app.olauncher.helper.MacWatch
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.dpToPx
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Lockdown's stat page: time locked each day, what's on now and what it blocks, the longest stretches,
// breaks, each device, whole days in lockdown, and blocked attempts

/** All of Lockdown's cards, one step each so the page builds a few a frame; what they read is read by the first */
internal fun StatPageFragment.lockdownCards(): List<() -> Unit> {
    val prefs by lazy { Prefs(requireContext()) }
    val days by lazy { LockdownLog.days(prefs) }
    val log by lazy { Breaks.trim(Lockdown.breakLog(prefs), System.currentTimeMillis(), Breaks.LOG_KEEP_MS) }
    val total by lazy { LockdownStats.totalDays(days, MacHeartbeat.spans(requireContext()), LocalDate.now()) }
    return listOf(
        { lockdownTimeCard(days, log, total) },
        { lockdownNowCard() },
        { lockdownLongestCard(days) },
        { lockdownBreaksCard(days, log) },
        { lockdownDevicesCard(days) },
        { lockdownTotalCard(days, total) },
        { lockdownBlockedCard() },
    )
}

private fun StatPageFragment.openLockdown() {
    Nav.open(this, Routes.settings(this, SettingsFragment.LOCKDOWN))
}

/** At the top: on or off and until when, on each device; what it blocks; and the way to its settings */
private fun StatPageFragment.lockdownNowCard() {
    val context = requireContext()
    val prefs = Prefs(context)
    val on = Lockdown.isOn(context, prefs)
    val card = Card(getString(R.string.lockdown_now))
    card.headerEnd.addView(card.textView(Style.TEXT_SMALL, 200).apply {
        text = getString(R.string.settings)
        setPadding(12.dpToPx(), 4.dpToPx(), 0, 4.dpToPx())
        setOnClickListener { openLockdown() }
    })
    val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val colour = if (on) stat.color else faint(120)
    // The lock and the big status
    body.addView(LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        val open = Lockdown.onBreak(prefs) || !on
        addView(View(context).apply { background = StatIcons.drawable(if (open) StatIcons.UNLOCK else StatIcons.LOCK, colour, 34.dpToPx()) },
            LinearLayout.LayoutParams(34.dpToPx(), 34.dpToPx()).apply { marginEnd = 14.dpToPx() })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = LockdownGate.status(context)
                textSize = Style.TEXT_LARGE
                setTextColor(ink)
            })
            val left = Lockdown.activeUntil(context, prefs)?.takeIf { on }?.let { it - System.currentTimeMillis() }
            val why = LockdownGate.whyText(context)?.takeIf { on }
            listOfNotNull(left?.let { getString(R.string.lockdown_left, Formats.duration(it)) }, why).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                addView(card.textView(Style.TEXT_BODY, 165).apply { text = it })
            }
        })
    })
    // Each device, when there's more than the phone
    if (Lockdown.several(context)) {
        body.addView(card.textView(Style.TEXT_BODY, 200).apply {
            text = Lockdown.deviceList(context).joinToString("\n") {
                LockdownGate.deviceName(context, it.bit) + " · " + LockdownGate.deviceStatus(context, it)
            }
            setLineSpacing(0f, 1.25f)
            updatePadding(top = 12.dpToPx())
        })
    }
    // What it blocks, on each device
    val items = BlockItems.effective(prefs.lockdownItems, app.olauncher.helper.LockdownSync.macInstalled(context), app.olauncher.helper.LockdownSync.tvInstalled(context))
    fun counts(apps: Int, sites: Int) = listOfNotNull(
        resources.getQuantityString(R.plurals.lockdown_apps_count, apps, apps).takeIf { apps > 0 },
        resources.getQuantityString(R.plurals.lockdown_sites_count, sites, sites).takeIf { sites > 0 },
    ).joinToString(" · ").ifEmpty { getString(R.string.lockdown_none) }
    val phoneApps: Int? = BlockItems.phoneApps(items).size
    val lines = mutableListOf<Pair<String, String>>()
    lines += LockdownGate.deviceName(context, Lockdown.Device.PHONE.bit) to
        (phoneApps?.let { counts(it, BlockItems.phoneSites(items).size) } ?: getString(R.string.lockdown_all_but, prefs.lockdownAllowedApps.size))
    if (Lockdown.macPaired(context)) lines += LockdownGate.deviceName(context, Lockdown.Device.MAC.bit) to
        counts(BlockItems.macCount(items) - BlockItems.macSites(items).size, BlockItems.macSites(items).size)
    if (Lockdown.tvPaired(context)) lines += LockdownGate.deviceName(context, Lockdown.Device.TV.bit) to counts(BlockItems.tvApps(items).size, 0)
    body.addView(card.textView(Style.TEXT_SMALL, 140).apply {
        text = getString(R.string.lockdown_blocks).uppercase()
        letterSpacing = 0.1f
        updatePadding(top = 16.dpToPx(), bottom = 4.dpToPx())
    })
    lines.forEach { (device, text) ->
        body.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(card.textView(Style.TEXT_BODY, 230).apply { this.text = device }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(card.textView(Style.TEXT_BODY, 190).apply { this.text = text })
            updatePadding(top = 3.dpToPx(), bottom = 3.dpToPx())
            setOnClickListener {
                Nav.open(this@lockdownNowCard, R.id.lockdownPageFragment,
                        androidx.core.os.bundleOf(LockdownPageFragment.PAGE to LockdownPageFragment.BLOCKS))
            }
        })
    }
    // The way to the settings
    body.addView(FlowLayout(context).apply {
        updatePadding(top = 14.dpToPx())
        fun pill(text: String, onTap: () -> Unit) = TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = text
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(faint(36))
            }
            setPadding(18.dpToPx(), 9.dpToPx(), 18.dpToPx(), 9.dpToPx())
            setOnClickListener { onTap() }
        }
        addView(pill(getString(R.string.lockdown_settings)) { openLockdown() })
    })
    card.addBody(body)
}


private val GREEN = Style.Palette.GREEN
private val AMBER = Style.Palette.AMBER

/** The card's big figure in [color] (headline draws it in ink) */
private fun CardPageFragment.Card.colorHeadline(color: Int) {
    val block = root.getChildAt(root.indexOfChild(scene) - 1) as? LinearLayout ?: return
    (block.getChildAt(0) as? TextView)?.setTextColor(color)
}

private fun shortDate(date: LocalDate) = date.format(DateTimeFormatter.ofPattern("EEE d", Locale.getDefault()))

/** Today's locked hours, coloured from red (none) to green (16 hours), and 14 days as strips of the day: locked, not, and breaks */
private fun StatPageFragment.lockdownTimeCard(days: Map<LocalDate, LockdownLog.Day>, log: List<Breaks.Entry>, total: Set<LocalDate>) {
    val context = requireContext()
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val card = Card(getString(R.string.lockdown_time_locked))
    val todayMs = days[today]?.phoneMs ?: 0L
    val hours = LockdownStats.hoursByDay(days, today)
    val week = (1..7L).mapNotNull { hours[today.minusDays(it)] }
    card.headline(Formats.duration(todayMs),
        if (week.isEmpty()) getString(R.string.lockdown_locked_today) else getString(R.string.lockdown_locked_caption, Formats.duration((week.average() * 3_600_000L).toLong())))
    card.colorHeadline(stat.faceColor(context, LockdownStats.faceFor(todayMs)))
    val alive = MacHeartbeat.spans(context)
    val stopped = MacWatch.log(context)
    val is24 = Formats.is24(context)
    val breaksOn = log.groupBy { Lockdown.localTime(it.start, zone).toLocalDate() }
    card.describe = { key ->
        val date = key as LocalDate
        val day = days[date]
        val dayBreaks = breaksOn[date].orEmpty()
        val start = Lockdown.epoch(date.atStartOfDay(), zone)
        val end = minOf(Lockdown.epoch(date.plusDays(1).atStartOfDay(), zone), System.currentTimeMillis())
        listOfNotNull(
            dateText(date) + if (date in total) " · " + getString(R.string.lockdown_total) else "",
            getString(R.string.stat_label, getString(R.string.lockdown_locked_label), Formats.duration(day?.phoneMs ?: 0L)),
            day?.spans?.takeIf { it.isNotEmpty() }?.joinToString(", ") {
                if (it.first <= 0 && it.last >= 24 * 60 - 1) getString(R.string.lockdown_all_day)
                else Formats.timeRange(Formats.minutesOfDay(it.first), Formats.minutesOfDay(it.last + 1), is24)
            },
            getString(R.string.stat_label, getString(R.string.lockdown_breaks_label), dayBreaks.size.toString()).takeIf { dayBreaks.isNotEmpty() },
            // The Mac's heartbeats stopping, on a day it was switched on
            day?.takeIf { it.devices and Lockdown.Device.MAC.bit != 0 }?.let {
                MacHeartbeat.gaps(alive, start, end).sumOf { (s, e) -> e - s }.takeIf { it > 0 }
                    ?.let { ms -> getString(R.string.stat_label, getString(R.string.lockdown_mac_gaps), Formats.duration(ms)) }
            },
        ).plus(stopped.filter { it.start < end && (it.open || it.end > start) }.map { o ->
            // The Mac stopped during lockdown (MacWatch)
            getString(R.string.mac_stopped_row, if (o.open) LockdownGate.time(context, o.start)
                else Formats.timeRange(Lockdown.localTime(o.start, zone).toLocalTime(), Lockdown.localTime(o.end, zone).toLocalTime(), is24))
        }).joinToString("\n")
    }
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.days(14)), days.keys.minOrNull(), redraw = ::draw)
        val rows = shown.days.reversed()
        val nowMinute = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        card.draw { s ->
            val labelSize = s.sp(11.5f)
            val left = rows.maxOf { s.textWidth(shortDate(it), labelSize) } + s.dp(10f)
            val right = s.width
            val rowHeight = s.dp(14f)
            val step = rowHeight + s.dp(7f)
            val top = s.dp(4f)
            fun x(minute: Int) = left + minute.coerceIn(0, 1440) / 1440f * (right - left)
            rows.forEachIndexed { i, date ->
                val y = top + i * step
                s.text(shortDate(date), 0f, y + rowHeight * 0.78f, if (date in total) GREEN else faint(if (date == today) 230 else 150), labelSize,
                    Paint.Align.LEFT, bold = date in total)
                if (date > today) return@forEachIndexed
                // Unlocked: dark; the rest of today fainter
                s.rect(left, y, right, y + rowHeight, faint(34), s.dp(3f))
                if (date == today) s.rect(x(nowMinute), y, right, y + rowHeight, faint(10), s.dp(3f))
                days[date]?.spans?.forEach { span ->
                    s.rect(x(span.first), y, maxOf(x(span.last + 1), x(span.first) + s.dp(1.5f)), y + rowHeight, GREEN, s.dp(2f))
                }
                breaksOn[date].orEmpty().forEach { b ->
                    val from = Lockdown.localTime(b.start, zone).let { it.hour * 60 + it.minute }
                    val to = from + ((b.end - b.start) / 60_000L).toInt()
                    s.rect(x(from), y - s.dp(2f), maxOf(x(to), x(from) + s.dp(2.5f)), y + rowHeight + s.dp(2f), AMBER, s.dp(1f))
                }
                s.target(date, RectF(0f, y - s.dp(3f), s.width, y + rowHeight + s.dp(3f)), RectF(left - s.dp(2f), y - s.dp(3f), right, y + rowHeight + s.dp(3f)))
            }
            val axis = top + rows.size * step + s.dp(8f)
            listOf(6, 12, 18).forEach { h ->
                s.line(x(h * 60), top, x(h * 60), axis - s.dp(10f), faint(40), s.dp(1f))
                s.text(Formats.hour(h, is24), x(h * 60), axis + s.dp(4f), faint(140), s.sp(11f))
            }
            s.height = axis + s.dp(8f)
        }
    }
    draw()
}

/** The longest stretches locked on the phone, with when they were */
private fun StatPageFragment.lockdownLongestCard(days: Map<LocalDate, LockdownLog.Day>) {
    if (days.values.none { it.spans.isNotEmpty() }) return
    val is24 = Formats.is24(requireContext())
    val card = Card(getString(R.string.lockdown_longest))
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), days.keys.minOrNull(), default = PeriodMode.ALL, redraw = ::draw)
        val list = LockdownStats.longest(days, shown.start, shown.end)
        if (list.isEmpty()) return card.showNote(getString(R.string.no_data))
        // The end's day too when it isn't the next morning
        fun whenText(it: LockdownStats.Stretch) = getString(R.string.lockdown_longest_row, dateText(it.start.toLocalDate()),
            Formats.time(it.start.toLocalTime(), is24),
            // An end on another day says which (one at the next midnight too, so it doesn't read as 12 am–12 am)
            (if (it.end.toLocalDate() > it.start.toLocalDate().plusDays(1) || (it.end.toLocalDate() > it.start.toLocalDate() && it.end.toLocalTime() == java.time.LocalTime.MIDNIGHT))
                shortDate(it.end.toLocalDate()) + " " else "") + Formats.time(it.end.toLocalTime(), is24))
        card.describe = { key -> list[key as Int].let { Formats.duration(it.minutes * 60_000L) + "\n" + whenText(it) } }
        val most = list.first().minutes.coerceAtLeast(1)
        card.draw { s ->
            val rowHeight = s.dp(42f)
            list.forEachIndexed { i, stretch ->
                val y = i * rowHeight
                s.text(Formats.duration(stretch.minutes * 60_000L), 0f, y + s.dp(16f), ink, s.sp(15f), Paint.Align.LEFT, bold = true)
                s.text(whenText(stretch), s.width, y + s.dp(16f), faint(160), s.sp(12f), Paint.Align.RIGHT)
                s.rect(0f, y + s.dp(24f), s.width, y + s.dp(29f), faint(24), s.dp(2.5f))
                s.rect(0f, y + s.dp(24f), maxOf(s.dp(5f), s.width * stretch.minutes / most), y + s.dp(29f), GREEN, s.dp(2.5f))
                s.target(i, RectF(0f, y, s.width, y + rowHeight))
            }
            s.height = list.size * rowHeight - s.dp(8f)
        }
    }
    draw()
}

/** Breaks over a week, month, year or all: how many a day, how long, in all, how often, and at what time of day */
private fun StatPageFragment.lockdownBreaksCard(days: Map<LocalDate, LockdownLog.Day>, log: List<Breaks.Entry>) {
    if (log.isEmpty()) return
    val is24 = Formats.is24(requireContext())
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val first = listOfNotNull(days.keys.minOrNull(), log.minOfOrNull { Lockdown.localTime(it.start, zone).toLocalDate() }).minOrNull()
    val card = Card(getString(R.string.lockdown_breaks_label))
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first, redraw = ::draw)
        val from = maxOf(shown.start, first ?: shown.start)
        val until = minOf(shown.end, today.plusDays(1))
        val dayCount = java.time.temporal.ChronoUnit.DAYS.between(from, until).toInt().coerceAtLeast(1)
        val locked = days.filterKeys { it in shown }.values.sumOf { it.phoneMs }
        val summary = LockdownStats.breakSummary(log, shown.startMillis, shown.endMillis, dayCount, locked, zone)
        if (summary.count == 0) return card.showNote(getString(R.string.lockdown_breaks_none))
        val tiles = listOf(
            String.format(Locale.getDefault(), "%.1f", summary.perDay) to getString(R.string.lockdown_breaks_per_day),
            Formats.duration(summary.averageMs) to getString(R.string.lockdown_breaks_average),
            Formats.duration(summary.totalMs) to getString(R.string.lockdown_breaks_total),
        )
        val line = listOfNotNull(
            summary.lockedPerBreakMs?.takeIf { it > 0 }?.let { getString(R.string.lockdown_breaks_every, Formats.duration(it)) },
            summary.commonHours.takeIf { it.isNotEmpty() }?.joinToString(", ") { Formats.hour(it, is24) }?.let { getString(R.string.lockdown_breaks_mostly, it) },
        ).joinToString(" · ")
        card.describe = { key ->
            val h = key as Int
            Formats.hour(h, is24) + "–" + Formats.hour(h + 1, is24) + "\n" +
                getString(R.string.stat_label, getString(R.string.lockdown_breaks_label), summary.byHour[h].toString())
        }
        card.draw { s ->
            val gap = s.dp(8f)
            val width = (s.width - gap * 2) / 3
            tiles.forEachIndexed { i, (value, label) ->
                val x = i * (width + gap)
                s.rect(x, 0f, x + width, s.dp(64f), faint(18), s.dp(14f))
                s.text(value, x + width / 2, s.dp(30f), ink, s.sp(17f), bold = true)
                s.text(label, x + width / 2, s.dp(50f), faint(150), s.sp(12f))
            }
            var y = s.dp(64f)
            if (line.isNotEmpty()) {
                s.text(line, 0f, y + s.dp(26f), faint(190), s.sp(13f), Paint.Align.LEFT)
                y += s.dp(34f)
            }
            // When breaks start, by hour
            val top = y + s.dp(14f)
            val bottom = top + s.dp(56f)
            val most = (summary.byHour.maxOrNull() ?: 0).coerceAtLeast(1)
            val column = s.width / 24
            s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
            (0 until 24).forEach { h ->
                val n = summary.byHour[h]
                val x = h * column
                if (n > 0) s.rect(x + s.dp(1.5f), bottom - (bottom - top) * n / most, x + column - s.dp(1.5f), bottom, AMBER, s.dp(2f))
                s.target(h, RectF(x, top, x + column, bottom + s.dp(20f)))
            }
            listOf(0, 6, 12, 18).forEach { h -> s.text(Formats.hour(h, is24), h * column, bottom + s.dp(16f), faint(140), s.sp(11f), Paint.Align.LEFT) }
            s.height = bottom + s.dp(22f)
        }
    }
    draw()
}

/** Time locked on each device over a week, month, year or all */
private fun StatPageFragment.lockdownDevicesCard(days: Map<LocalDate, LockdownLog.Day>) {
    if (days.isEmpty()) return
    val context = requireContext()
    val card = Card(getString(R.string.lockdown_by_device))
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), days.keys.minOrNull(), redraw = ::draw)
        val inPeriod = days.filterKeys { it in shown }.values
        val ever = days.values
        val rows = listOfNotNull(
            Triple(getString(R.string.lockdown_device_phone), (inPeriod.sumOf { it.phoneMs } / 60_000L).toInt(), stat.themeColor),
            Triple(getString(R.string.lockdown_device_mac), (inPeriod.sumOf { it.macMs } / 60_000L).toInt(), Style.Palette.TEAL)
                .takeIf { Lockdown.macPaired(context) || ever.any { it.macMs > 0 } },
            Triple(getString(R.string.lockdown_device_tv), (inPeriod.sumOf { it.tvMs } / 60_000L).toInt(), Style.Palette.ORANGE)
                .takeIf { Lockdown.tvPaired(context) || ever.any { it.tvMs > 0 } },
        )
        card.describe = { key -> rows[key as Int].let { it.first + "\n" + Formats.duration(it.second * 60_000L) } }
        horizontalBars(card, rows) { Formats.duration(it * 60_000L) }
    }
    draw()
}

/** Whole days in lockdown on every device: the streak now, the longest, and how many */
private fun StatPageFragment.lockdownTotalCard(days: Map<LocalDate, LockdownLog.Day>, total: Set<LocalDate>) {
    if (days.isEmpty()) return
    val card = Card(getString(R.string.lockdown_total))
    if (total.isEmpty() && !Lockdown.macPaired(requireContext())) return card.needs(getString(R.string.lockdown_total_needs_mac)) { openLockdown() }
    val (streak, record) = LockdownStats.streaks(total, LocalDate.now())
    fun dayCount(n: Int) = resources.getQuantityString(R.plurals.day_count, n, n)
    tiles(card, null, listOf(
        dayCount(streak) to getString(R.string.lockdown_total_streak),
        dayCount(record) to getString(R.string.lockdown_total_record),
        total.size.toString() to getString(R.string.lockdown_total_days),
    ))
}

/** Apps and sites stopped each day */
private fun StatPageFragment.lockdownBlockedCard() {
    val days = Lockdown.blockedDays(Prefs(requireContext()))
    if (days.isEmpty()) return
    val card = Card(getString(R.string.lockdown_blocked_attempts))
    val today = LocalDate.now()
    val week = (1..7L).map { days[today.minusDays(it)] ?: 0 }
    card.headline((days[today] ?: 0).toString(), getString(R.string.lockdown_stat_caption, Math.round(week.average()).toInt()))
    dayBars(card, days.mapValues { it.value.toFloat() }, faint(170)) { _, value ->
        getString(R.string.lockdown_blocked_count, value.toInt())
    }
}
