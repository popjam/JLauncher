package app.olauncher.ui

import android.Manifest
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.View
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.AppGroups
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.ScreenHeat
import app.olauncher.helper.PhoneApps
import app.olauncher.helper.PhoneHabits
import app.olauncher.helper.ScreenSpans
import app.olauncher.helper.Steps
import app.olauncher.ui.CardPageFragment.Card
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.ui.StatPageFragment.Companion.HABIT_DAYS
import app.olauncher.ui.StatPageFragment.Companion.NOT_APPS
import app.olauncher.ui.StatPageFragment.Companion.PHONE
import app.olauncher.ui.StatPageFragment.Companion.PORN_GRID_WEEKS
import app.olauncher.ui.StatPageFragment.Companion.PORN_MIN_MINUTES
import app.olauncher.ui.StatPageFragment.Companion.PORN_WEEKS
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

// Screen time across the phone, the Mac and the TV, pickups and Steps, and Libido's VLC time, as cards on [StatPageFragment]

// --- Screen time's pickups and doomscrolling, and Steps ---

/**
 * A bar a day, [HABIT_DAYS] at a time with today's on the right and ‹ › in the header stepping back
 * through earlier days, in [color] (the stat's own by default), with a [goal] line if given. [label]
 * is a bar's figure in words, for tapping.
 */
internal fun StatPageFragment.dayBars(card: Card, values: Map<LocalDate, Float>, color: Int = stat.themeColor, goal: Float? = null, label: (LocalDate, Float) -> String) {
    val today = LocalDate.now()
    val first = values.filterValues { it > 0f }.keys.minOrNull()
    card.describe = { key -> (key as LocalDate).let { d -> listOf(dateText(d), values[d]?.let { label(d, it) } ?: "–").joinToString(" · ") } }
    fun draw() {
    val days = stepDates(card, HABIT_DAYS, first, ::draw)
    val max = maxOf(values.filterKeys { it in days }.values.maxOrNull() ?: 0f, goal ?: 0f, 1f)
    card.draw { s ->
        val top = s.dp(6f)
        val bottom = top + s.dp(110f)
        val column = s.width / days.size
        fun y(value: Float) = bottom - value / max * (bottom - top)
        s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
        goal?.let { g -> s.line(0f, y(g), s.width, y(g), faint(110), s.dp(1.5f)) }
        val gap = minOf(s.dp(2f), column * 0.15f)
        days.forEachIndexed { i, date ->
            val x = i * column
            val value = values[date]
            if (value == null || value <= 0f) s.rect(x + gap, bottom - s.dp(2f), x + column - gap, bottom, faint(45), s.dp(1f))
            else s.rect(x + gap, y(value), x + column - gap, bottom, if (date == today) color else ColorUtils.setAlphaComponent(color, 190), minOf(s.dp(4f), column / 4))
            s.target(date, RectF(x, 0f, x + column, bottom + s.dp(24f)), RectF(x, top - s.dp(2f), x + column, bottom + s.dp(2f)))
        }
        labelIndices(days.size, 2).forEach { i ->
            s.text(days[i].dayOfMonth.toString(), i * column + column / 2, bottom + s.dp(18f), faint(140), s.sp(12f))
        }
        s.height = bottom + s.dp(24f)
    }
    }
    draw()
}

/** Unlocks each day, today's vs the usual. Without usage access, a way to turn it on. */
internal fun StatPageFragment.pickupsCard(days: Map<LocalDate, PhoneHabits.Day>) {
    val context = requireContext()
    if (!context.appUsagePermissionGranted()) {
        return Card(getString(R.string.phone_pickups), icon = StatIcons.PHONE, iconColor = faint(200))
            .needs(getString(R.string.needs_usage_access)) {
                runCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            }
    }
    if (days.isEmpty()) return
    val card = Card(getString(R.string.phone_pickups), icon = StatIcons.PHONE, iconColor = faint(200))
    val today = LocalDate.now()
    val usual = days.filterKeys { it < today && it >= today.minusDays(HABIT_DAYS.toLong()) }.values.map { it.pickups }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
    card.headline((days[today]?.pickups ?: 0).toString(),
        listOfNotNull(getString(R.string.pickups_today), usual?.let { getString(R.string.usually_n, it) }).joinToString(" · "))
    dayBars(card, days.mapValues { it.value.pickups.toFloat() }) { _, value ->
        resources.getQuantityString(R.plurals.pickup_count, value.toInt(), value.toInt())
    }
}

/** Today's steps against the usual, a bar a day with the 10,000 line, and the last [HABIT_DAYS] days' figures. */
internal fun StatPageFragment.stepsCard() {
    val context = requireContext()
    if (!Steps.hasPermission(context)) {
        return Card(getString(R.string.steps_title), icon = StatIcons.STEPS, iconColor = stat.themeColor).needs(getString(R.string.steps_need_permission)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) askActivity.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
    }
    val days = Steps.days(context)
    // No steps yet: no card
    if (days.isEmpty()) return
    val card = Card(getString(R.string.steps_title), icon = StatIcons.STEPS, iconColor = stat.themeColor)
    val today = LocalDate.now()
    val past = days.filterKeys { it < today && it >= today.minusDays(HABIT_DAYS.toLong()) }.values
    val format = java.text.NumberFormat.getIntegerInstance(Locale.getDefault())
    card.headline(format.format(days[today] ?: 0), listOfNotNull(getString(R.string.steps_so_far),
        past.takeIf { it.isNotEmpty() }?.average()?.roundToInt()?.let { getString(R.string.usually_text, format.format(it)) }).joinToString(" · "))
    card.keyItem(faint(110), getString(R.string.steps_goal, format.format(Steps.goal(requireContext()))))
    dayBars(card, days.mapValues { it.value.toFloat() }, goal = Steps.goal(requireContext()).toFloat()) { _, value ->
        getString(R.string.steps_count, format.format(value.toInt()))
    }
    if (past.size >= 2) {
        val tilesCard = Card(getString(R.string.steps_usual_heading))
        tiles(tilesCard, getString(R.string.social_usual, past.size), listOf(
            format.format(past.average().roundToInt()) to getString(R.string.steps_tile_average),
            format.format(past.max()) to getString(R.string.steps_tile_best),
            past.count { it >= Steps.goal(requireContext()) }.toString() to getString(R.string.steps_tile_goal),
        ))
    }
}

/** Reads the Mac's and TV's latest files once on opening Screen time, and redraws if anything came in. */
internal fun StatPageFragment.readDevicesOnce() {
    if (devicesRead) return
    devicesRead = true
    val context = requireContext().applicationContext
    Thread {
        val before = DeviceTime.Device.values().map { DeviceTime.updated(context, it) }
        DeviceTime.refresh(context, force = true)
        val after = DeviceTime.Device.values().map { DeviceTime.updated(context, it) }
        if (before != after) _binding?.root?.post { if (_binding != null) render() }
    }.start()
}

internal fun StatPageFragment.sourceMs(date: LocalDate, key: String): Long =
    dayOf(date)?.let { if (key == PHONE) it.usageMs ?: 0L else it.deviceMs[key] ?: 0L } ?: 0L

internal fun StatPageFragment.screenDayText(date: LocalDate) = (listOf(dateText(date), getString(R.string.stat_label, getString(R.string.total), duration(sources.sumOf { sourceMs(date, it.key) })))
    + sources.filter { sourceMs(date, it.key) > 0 }.map { getString(R.string.stat_label, it.name, duration(sourceMs(date, it.key))) }).joinToString("\n")

/** When each screen was in use on [date], by source key, as far as it's known */
internal fun StatPageFragment.screenSpans(date: LocalDate, phone: Map<LocalDate, PhoneHabits.Day>, others: Map<DeviceTime.Device, Map<LocalDate, DeviceTime.Day>>): Map<String, List<IntRange>> =
    (listOf(PHONE to phone[date]?.spans.orEmpty()) + others.map { (device, days) -> device.key to days[date]?.spans.orEmpty() })
        .filter { it.second.isNotEmpty() }.toMap()

/**
 * The last [HABIT_DAYS] days (‹ › stepping back [HABIT_DAYS] at a time) as a row each through the day:
 * one purple, brighter where more screen time was packed around that time across every device. Tapping
 * a day gives its totals.
 */
internal fun StatPageFragment.screenDailyCard() {
    val context = requireContext()
    val phone = PhoneHabits.days(context)
    val others = DeviceTime.Device.values().associateWith { DeviceTime.days(context, it) }
    // Nothing yet: no card
    val first = (phone.filterValues { it.spans.isNotEmpty() }.keys + others.values.flatMap { days -> days.filterValues { it.spans.isNotEmpty() }.keys })
        .minOrNull() ?: return
    val card = Card(getString(R.string.screen_when_on))
    card.describe = { key -> screenDayText(key as LocalDate) }
    card.statOf = { null }
    val color = stat.color
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.days(HABIT_DAYS)), first, redraw = ::draw)
        val days = shown.days.sortedDescending()
        val heat = days.associateWith { ScreenHeat.heat(screenSpans(it, phone, others).values) }
        card.draw { s ->
            val labelSize = s.sp(12f)
            val left = s.textWidth("Wed 30", labelSize) + s.dp(10f)
            val row = s.dp(22f)
            val bar = s.dp(16f)
            var top = s.dp(16f)
            fun x(minute: Int) = left + minute / ScreenSpans.DAY.toFloat() * (s.width - left)
            listOf(0, 6, 12, 18, 24).forEach { h ->
                s.text(if (h == 24) "" else offsetClock(h * 60).replace(":00", ""), x(h * 60), s.sp(11f), faint(130), s.sp(11f),
                    if (h == 0) Paint.Align.LEFT else Paint.Align.CENTER)
            }
            days.forEach { date ->
                val mid = top + row / 2
                s.text(date.format(DateTimeFormatter.ofPattern("EEE d", Locale.getDefault())), 0f, mid + labelSize * 0.35f, faint(170), labelSize, Paint.Align.LEFT)
                s.rect(left, mid - bar / 2, s.width, mid + bar / 2, faint(14), s.dp(3f))
                val cells = heat.getValue(date)
                val width = (s.width - left) / cells.size
                cells.forEachIndexed { i, h ->
                    if (h <= 0f) return@forEachIndexed
                    // Dim to full: brightness is how busy it was. Edges on whole pixels, so cells meet without overlapping
                    s.rect(kotlin.math.floor(left + i * width), mid - bar / 2, kotlin.math.floor(left + (i + 1) * width), mid + bar / 2,
                        ColorUtils.setAlphaComponent(color, (35 + 220 * h).roundToInt().coerceIn(0, 255)))
                }
                s.target(date, RectF(0f, top, s.width, top + row), RectF(left - s.dp(2f), mid - bar / 2 - s.dp(2f), s.width, mid + bar / 2 + s.dp(2f)))
                top += row
            }
            s.height = top
        }
    }
    draw()
}

/** Each day's screen time, a bar a day split by device; ‹ › step back [HABIT_DAYS] days at a time. */
internal fun StatPageFragment.screenDaysCard() {
    val first = dates.firstOrNull { d -> sources.any { sourceMs(d, it.key) > 0 } } ?: return
    val card = Card(getString(R.string.screen_last_14))
    val used = sources.filter { s -> dates.any { sourceMs(it, s.key) > 0 } }
    if (used.size > 1) used.forEach { card.keyItem(it.color, it.name, icon = it.icon) }
    card.describe = { key -> screenDayText(key as LocalDate) }
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.days(HABIT_DAYS)), first, redraw = ::draw)
        // The title says it's the last 14 days, so the arrows say which
        if (shown.isPresent) card.relabel(rangeText(shown.start, shown.end.minusDays(1)))
        stackedColumns(card, shown.days, used.map { s -> shown.days.map { sourceMs(it, s.key) } }, used.map { it.color }, labelStep = 2) { i ->
            shown.days[i].dayOfMonth.toString()
        }
    }
    draw()
}

private fun rangeText(start: LocalDate, last: LocalDate): String =
    app.olauncher.helper.PeriodMath.rangeText(start, last, LocalDate.now())

/** A day's screen time in big text, ‹ › stepping through the days, and a ring split between the devices, each with its icon. */
internal fun StatPageFragment.devicePieCard() {
    val title = getString(R.string.today)
    val card = Card(title)
    val first = dates.firstOrNull { d -> sources.any { sourceMs(d, it.key) > 0 } }
    var headline: View? = null
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.DAY), first, key = title, redraw = ::draw)
        val day = shown.start
        // "Today ‹ Mon 30 Nov ›", or "Day ‹ Sun 29 Nov ›" back in time
        card.cardTitle = if (shown.isPresent) title else getString(R.string.period_day)
        card.relabel(day.format(DateTimeFormatter.ofPattern(if (day.year == LocalDate.now().year) "EEE d MMM" else "EEE d MMM yy", Locale.getDefault())))
        val split = sources.map { it to sourceMs(day, it.key) }
        val total = split.sumOf { it.second }
        val used = split.filter { it.second > 0 }
        headline = card.replaceHeadline(headline, duration(total), if (used.any { it.first.key != PHONE }) getString(R.string.across_devices) else "")
        card.describe = { key ->
            val (source, ms) = used[key as Int]
            listOf(source.name, getString(R.string.stat_label, getString(R.string.time), duration(ms)),
                getString(R.string.stat_label, getString(R.string.share_of), "${(ms * 100f / total).roundToInt()}%")).joinToString("\n")
        }
        if (used.isEmpty()) return card.draw { s -> s.height = 0f }
        card.draw { s ->
            val size = minOf(s.width * 0.42f, s.dp(132f))
            val radius = size / 2
            val cx = radius
            val cy = radius
            val thickness = s.dp(20f)
            var angle = -90f
            used.forEach { (source, ms) ->
                val sweep = ms * 360f / total
                // A hair's gap between pieces
                s.arc(cx, cy, radius - thickness / 2, angle + 1f, maxOf(sweep - 2f, 1f), source.color, thickness)
                angle += sweep
            }
            s.icon(StatIcons.SCREEN, cx - s.dp(12f), cy - s.dp(12f), s.dp(24f), faint(120))
            // The key on the right: icon, name, time and share
            val left = size + s.dp(22f)
            val rowHeight = s.dp(38f)
            val top = cy - rowHeight * used.size / 2
            used.forEachIndexed { i, (source, ms) ->
                val y = top + i * rowHeight
                s.icon(source.icon, left, y + s.dp(5f), s.dp(18f), source.color)
                s.text(source.name, left + s.dp(28f), y + s.dp(14f), faint(220), s.sp(13.5f), Paint.Align.LEFT)
                s.text(duration(ms) + " · " + (ms * 100f / total).roundToInt() + "%", left + s.dp(28f), y + s.dp(30f), faint(150), s.sp(12f), Paint.Align.LEFT)
                s.target(i, RectF(left - s.dp(6f), y, s.width, y + rowHeight))
            }
            s.height = maxOf(size, top + used.size * rowHeight)
        }
    }
    draw()
}

/**
 * The most used apps on every device together, for a day, week, month, year or all, names that are the
 * same app combined ([AppGroups]); each bar split by device. Hold one for its page.
 */
internal fun StatPageFragment.appsCard() {
    val context = requireContext()
    val usage = AppGroups.usage(context, NOT_APPS)
    // No app time yet: no card
    val first = usage.values.flatMap { days -> days.filterValues { it.isNotEmpty() }.keys }.minOrNull() ?: return
    val names = AppGroups.resolve(AppGroups.totals(usage), AppGroups.manual(context))
    val card = Card(getString(R.string.apps))
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.DAY, PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first, redraw = ::draw)
        val all = AppGroups.byApp(usage, names) { it in shown }.map { (app, byDevice) ->
            Triple(app, sources.map { it.color to (byDevice[it.key] ?: 0L) }, byDevice.values.sum())
        }.filter { it.third >= 60_000L }.sortedByDescending { it.third }
        if (all.isEmpty()) return card.showNote(getString(R.string.apps_none))
        card.topList(all.size, more = card.moreList("${shown.mode}/${shown.back}", StatIcons.PHONE) {
            all.map { (app, parts, ms) ->
                DataRow(app, app, sources[parts.indices.maxBy { parts[it].second }].icon, null, duration(ms),
                    open = NavRoute(R.id.appPageFragment, AppPageFragment.args(app)))
            }
        }) { n ->
            val top = all.take(n)
            card.describe = { key ->
                val (app, parts, ms) = top[key as Int]
                (listOf(app, getString(R.string.stat_label, getString(R.string.total), duration(ms)))
                    + sources.indices.filter { parts[it].second > 0 }.map { getString(R.string.stat_label, sources[it].name, duration(parts[it].second)) }).joinToString("\n")
            }
            card.scene.onHeld = { key -> (key as? Int)?.let { top.getOrNull(it) }?.let { openPage(R.id.appPageFragment, AppPageFragment.args(it.first)) } }
            // Each app with the icon of the device it's used on most
            stackedBars(card, top.map { it.first to it.second }, top.map { row -> sources[row.second.indices.maxBy { row.second[it].second }].icon }) { duration(it) }
        }
    }
    draw()
}

// --- Libido: porn, from the Mac's VLC time ---

/**
 * The Mac's time in VLC each week (the last [PORN_WEEKS]), and the last [PORN_DAYS] days as dots,
 * filled on days with [PORN_MIN_MINUTES] or more.
 */
internal fun StatPageFragment.pornCard() {
    val days = DeviceTime.days(requireContext(), DeviceTime.Device.MAC)
    val minutes = days.mapValues { (_, day) -> day.apps.entries.filter { it.key.contains("VLC", ignoreCase = true) }.sumOf { it.value } }
    // Until the Drive folder the Mac writes to is chosen, a way to choose it; then, until the Mac's time comes in, no card
    if (DeviceTime.folder(requireContext()).isEmpty()) return Card(getString(R.string.porn_usage)).needs(getString(R.string.needs_drive_folder)) { chooseDeviceFolder() }
    if (days.isEmpty()) return
    val card = Card(getString(R.string.porn_usage))
    val today = LocalDate.now()
    val watched = { date: LocalDate -> (minutes[date] ?: 0) >= PORN_MIN_MINUTES }
    val tracked = { date: LocalDate -> date >= (days.keys.minOrNull() ?: today) }
    val week = (0..6).map { app.olauncher.helper.Week.start(today).plusDays(it.toLong()) }.filter { it <= today }
    val color = stat.themeColor
    val monday = app.olauncher.helper.Week.start(today)
    val weeks = (PORN_WEEKS - 1 downTo 0).map { monday.minusWeeks(it.toLong()) }
    val weekMinutes = weeks.map { start -> (0..6).sumOf { minutes[start.plusDays(it.toLong())] ?: 0 } }
    card.headline(duration(week.sumOf { minutes[it] ?: 0 } * 60_000L), getString(R.string.porn_time_this_week))
    val weekDays = weeks.map { start -> (0..6).count { watched(start.plusDays(it.toLong())) } }
    card.keyItem(color, getString(R.string.porn_watched))
    card.keyItem(faint(170), getString(R.string.porn_not), ring = true)
    card.describe = { key ->
        when (key) {
            is LocalDate -> listOf(dateText(key), if (!tracked(key)) getString(R.string.no_data)
                else getString(R.string.stat_label, getString(R.string.time), duration((minutes[key] ?: 0) * 60_000L))).joinToString("\n")
            else -> {
                val i = key as Int
                listOf(getString(R.string.week_of, weeks[i].format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))),
                    getString(R.string.stat_label, getString(R.string.time), duration(weekMinutes[i] * 60_000L)),
                    getString(R.string.stat_label, getString(R.string.days), getString(R.string.n_of_days, weekDays[i], 7))).joinToString("\n")
            }
        }
    }
    val most = maxOf(weekMinutes.maxOrNull() ?: 0, 30).toFloat()
    card.draw { s ->
        // A bar a week
        val top = s.dp(4f)
        val bottom = top + s.dp(80f)
        val column = s.width / weeks.size
        s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
        weeks.forEachIndexed { i, start ->
            val x = i * column
            val h = weekMinutes[i] / most * (bottom - top)
            if (weekMinutes[i] == 0) s.rect(x + s.dp(3f), bottom - s.dp(2f), x + column - s.dp(3f), bottom, faint(45), s.dp(1f))
            else s.rect(x + s.dp(3f), bottom - h, x + column - s.dp(3f), bottom, if (i == weeks.lastIndex) color else ColorUtils.setAlphaComponent(color, 170), s.dp(4f))
            s.target(i, RectF(x, 0f, x + column, bottom + s.dp(20f)), RectF(x + s.dp(1f), top - s.dp(2f), x + column - s.dp(1f), bottom + s.dp(2f)))
        }
        labelIndices(weeks.size, 3).forEach { i ->
            s.text(weeks[i].format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())), i * column + column / 2, bottom + s.dp(16f), faint(140), s.sp(11f))
        }
        // The days, a row a week, Monday first
        val gridTop = bottom + s.dp(46f)
        val cell = minOf(s.width / 7, s.dp(30f))
        val left = (s.width - cell * 7) / 2
        val radius = cell * 0.28f
        var day = app.olauncher.helper.Week.first
        repeat(7) { i ->
            s.text(day.getDisplayName(TextStyle.NARROW, Locale.getDefault()), left + i * cell + cell / 2, gridTop, faint(140), s.sp(11f))
            day = day.plus(1)
        }
        val first = monday.minusWeeks(PORN_GRID_WEEKS - 1L)
        (0 until PORN_GRID_WEEKS * 7).forEach { n ->
            val date = first.plusDays(n.toLong())
            val cx = left + n % 7 * cell + cell / 2
            val cy = gridTop + s.dp(12f) + n / 7 * cell + cell / 2
            when {
                date > today || !tracked(date) -> s.circle(cx, cy, s.dp(2f), faint(60))
                watched(date) -> s.circle(cx, cy, radius, color)
                else -> s.ring(cx, cy, radius, faint(150), s.dp(1.5f))
            }
            if (date <= today) s.target(date, RectF(cx - cell / 2, cy - cell / 2, cx + cell / 2, cy + cell / 2),
                RectF(cx - radius - s.dp(3f), cy - radius - s.dp(3f), cx + radius + s.dp(3f), cy + radius + s.dp(3f)), radius + s.dp(3f))
        }
        s.height = gridTop + s.dp(12f) + PORN_GRID_WEEKS * cell
    }
}

/** On Screen time, until the Drive folder the Mac and TV write to is chosen: a way to choose it. */
internal fun StatPageFragment.macSetupCard() {
    if (DeviceTime.folder(requireContext()).isNotEmpty()) return
    Card(getString(R.string.mac_screen_time)).needs(getString(R.string.needs_drive_folder)) { chooseDeviceFolder() }
}

/** Asks for the Drive folder the Mac, the TV and vibecoding write their files to */
internal fun StatPageFragment.chooseDeviceFolder() {
    androidx.lifecycle.ViewModelProvider(requireActivity())[app.olauncher.MainViewModel::class.java].isPickingFile = true
    pickDeviceFolder.launch(null)
}
