package app.olauncher.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.ChartPeriods
import app.olauncher.helper.TimeColumn
import app.olauncher.helper.Week
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

internal class PartState(val hold: HoldList<String>) {
    var span = -1
    var back = 0
    var picked: Any? = null
    val moments = LinkedHashMap<String, DrawnRow>()
}

private const val BAR_DARK = 0xFF18191C.toInt()
private const val CHART_DP = 190f

internal fun ListPageFragment.partView(key: String, part: RowPart): View {
    val into = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
    drawPart(into, key, part)
    return into
}

private fun ListPageFragment.drawPart(into: LinearLayout, key: String, part: RowPart) {
    val state = partState(key)
    into.removeAllViews()
    state.hold.attach(into, scroll)
    val redraw = { if (view != null) drawPart(into, key, part) }
    when (part) {
        is RowPart.Rows -> {
            if (part.rows.isEmpty()) into.addView(emptyRow(part.empty ?: getString(R.string.list_empty)))
            part.rows.forEach { into.addView(partRow(state, it)) }
        }
        is RowPart.Bars -> bars(into, key, part, state, redraw)
        is RowPart.Groups -> {
            into.addView(groupsView(part))
            part.rows.forEach { into.addView(partRow(state, it)) }
        }
        is RowPart.Line -> line(into, key, part, state, redraw)
        is RowPart.Calendar -> calendar(into, part, state, redraw)
        is RowPart.Timeline -> timeline(into, part, state)
        is RowPart.Custom -> into.addView(part.view(this))
    }
}

private fun ListPageFragment.partRow(state: PartState, r: DataRow): View {
    if (r.section && !r.wrap) return heading(r.name, r.filled)
    val row = dataRowView(r)
    hold(state, row, r)
    return row
}

private fun ListPageFragment.hold(state: PartState, row: View, r: DataRow) {
    val route = r.open ?: r.lock?.let { l -> runCatching { l(this) }.getOrNull() }
    val tap: (() -> Unit)? = when {
        r.open != null -> ({ Nav.open(this, r.open) })
        r.onTap != null -> ({ r.onTap.invoke(this) })
        else -> null
    }
    val thing = if (route == null && app.olauncher.helper.Lists.on(requireContext())) r.thing ?: RowLooks.plain(this, r.key) else r.thing
    if (tap == null && r.actions.isEmpty() && r.onHold == null && thing == null) {
        row.isClickable = false
        return
    }
    state.hold.named(row, r.key, label = r.name, selectable = false, onTap = tap, open = route, movable = false, thing = thing,
        onHold = r.onHold?.let { h -> { h(this) } }, onHintTap = r.hintTap?.let { h -> { h(this) } },
        actions = r.actions.map { a -> HoldList.Action(a.label) { if (a.run(this)) rebuild() } })
}

private fun ListPageFragment.inkFaint(alpha: Int) = ColorUtils.setAlphaComponent(requireContext().getColorFromAttr(R.attr.primaryColor), alpha)

private fun ListPageFragment.words() = ChartPeriods.Words(getString(R.string.lists_this_week), getString(R.string.lists_this_month),
    getString(R.string.lists_this_year), getString(R.string.lists_all))

private fun ListPageFragment.stepper(title: String, back: (() -> Unit)?, forward: (() -> Unit)?): View = LinearLayout(requireContext()).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER
    fun arrow(text: String, what: Int, tap: (() -> Unit)?) = TextView(context, null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_TITLE
        gravity = Gravity.CENTER
        setTextColor(inkFaint(if (tap == null) 60 else 220))
        contentDescription = getString(what)
        if (tap != null) setOnClickListener { tap() }
    }
    val side = { LinearLayout.LayoutParams(56.dpToPx(), 44.dpToPx()) }
    addView(arrow("‹", R.string.lists_earlier, back), side())
    addView(TextView(context, null, 0, R.style.TextSmall).apply {
        text = title
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(inkFaint(230))
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    addView(arrow("›", R.string.lists_later, forward), side())
    setPadding(12.dpToPx(), 0, 12.dpToPx(), 0)
}

private fun ListPageFragment.pill(names: List<String>, selected: Int, color: Int, onPick: (Int) -> Unit): View = LinearLayout(requireContext()).apply {
    orientation = LinearLayout.HORIZONTAL
    val dark = ColorUtils.calculateLuminance(context.getColorFromAttr(R.attr.primaryColor)) > 0.5
    background = GradientDrawable().apply {
        cornerRadius = 22.dpToPx().toFloat()
        setColor(if (dark) BAR_DARK else Style.PANEL_LIGHT)
    }
    setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 4.dpToPx())
    names.forEachIndexed { i, name ->
        val on = i == selected
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = name
            textSize = 14.5f
            gravity = Gravity.CENTER
            isSingleLine = true
            setPadding(0, 9.dpToPx(), 0, 9.dpToPx())
            setTextColor(if (on) Style.inkOn(ColorUtils.calculateLuminance(color) > 0.4) else inkFaint(170))
            if (on) {
                setTypeface(typeface, Typeface.BOLD)
                background = GradientDrawable().apply {
                    cornerRadius = 18.dpToPx().toFloat()
                    setColor(color)
                }
            }
            contentDescription = name + if (on) ", " + getString(R.string.on) else ""
            setOnClickListener { if (!on) onPick(i) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
}

private fun ListPageFragment.placePill(into: LinearLayout, key: String, view: View) {
    val slot = periodSlot(key)
    if (slot != null) {
        slot.removeAllViews()
        slot.addView(view)
    } else into.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        setMargins(20.dpToPx(), 8.dpToPx(), 20.dpToPx(), 12.dpToPx())
    })
}

private fun ListPageFragment.chart(onPicked: ((Any?) -> Unit)? = null, onHeld: ((Any) -> Unit)? = null, build: (StatSceneView.Scene) -> Unit): View = StatSceneView(requireContext()).apply {
    setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 12.dpToPx())
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    this.onPicked = onPicked
    this.onHeld = onHeld
    setScene(build = build)
}

private fun ListPageFragment.drawBars(s: StatSceneView.Scene, heights: List<Float?>, max: Float, colors: (Int) -> Int, labels: List<String>, axis: String?,
                                      picked: Int?, keyOf: (Int) -> Any, goal: Float? = null) {
    val top = s.dp(18f)
    val bottom = top + s.dp(CHART_DP - 18f)
    val column = s.width / heights.size.coerceAtLeast(1)
    val gap = if (heights.size <= 12) minOf(s.dp(7f), column * 0.18f) else minOf(s.dp(1.5f), column * 0.15f)
    fun y(value: Float) = bottom - (value / max).coerceIn(0f, 1f) * (bottom - top)
    s.line(0f, top, s.width, top, inkFaint(30), s.dp(1f))
    if (axis != null) s.text(axis, 0f, top - s.dp(5f), inkFaint(140), s.sp(12f), Paint.Align.LEFT)
    goal?.takeIf { it <= max }?.let { s.line(0f, y(it), s.width, y(it), inkFaint(110), s.dp(1.5f)) }
    heights.forEachIndexed { i, value ->
        val x = i * column
        if (value == null || value <= 0f) s.rect(x + gap, bottom - s.dp(2f), x + column - gap, bottom, inkFaint(45), s.dp(1f))
        else {
            val color = colors(i).let { if (picked != null && picked != i) ColorUtils.setAlphaComponent(it, 89) else it }
            s.rect(x + gap, minOf(y(value), bottom - s.dp(3f)), x + column - gap, bottom, color, minOf(s.dp(6f), column / 4))
        }
        labels.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { label ->
            s.text(label, x + column / 2, bottom + s.dp(18f), inkFaint(if (picked == i) 255 else 140), s.sp(12.5f))
        }
        s.target(keyOf(i), RectF(x, 0f, x + column, bottom + s.dp(24f)))
    }
    s.height = bottom + s.dp(24f)
}

private fun ListPageFragment.spanBars(into: LinearLayout, key: String, part: RowPart.Bars, state: PartState, redraw: () -> Unit) {
    val at = state.span.coerceIn(part.spans.indices)
    val span = part.spans[at]
    val heights = span.bars.map { ChartPeriods.value(it, part.values, part.total) }
    val picked = span.bars.indexOfFirst { it.from == state.picked }.takeIf { it >= 0 }
    into.addView(stepper(picked?.let { span.barTitle(span.bars[it]) } ?: span.title, null, null))
    val max = part.top ?: ChartPeriods.top(heights.filterNotNull().maxOrNull())
    into.addView(chart(onPicked = { hit ->
        val from = hit as? LocalDate ?: return@chart
        state.picked = from.takeIf { it != state.picked }
        redraw()
    }, onHeld = { hit ->
        state.picked = hit as? LocalDate
        redraw()
    }) { s ->
        val colors = { i: Int -> if (i == span.bars.lastIndex || i == picked) part.color else ColorUtils.setAlphaComponent(part.color, 170) }
        drawBars(s, heights, max, colors, span.bars.map { it.label }, part.axis(max), picked, { span.bars[it].from })
    })
    placePill(into, key, pill(part.spans.map { it.label }, at, part.color) { i ->
        state.span = i
        state.picked = null
        redraw()
    })
    val rows = if (picked == null) span.rows
    else listOf(DataRow("picked", part.name, part.icon, part.color, part.text(heights[picked] ?: 0f))) + span.picked(span.bars[picked])
    rows.forEach { into.addView(partRow(state, it)) }
}

private fun ListPageFragment.bars(into: LinearLayout, key: String, part: RowPart.Bars, state: PartState, redraw: () -> Unit) {
    if (part.spans.isNotEmpty()) return spanBars(into, key, part, state, redraw)
    val today = LocalDate.now()
    val first = part.values.keys.minOrNull()
    val span = ChartPeriods.Span.entries[state.span.coerceIn(0, 3)]
    val furthest = ChartPeriods.furthest(span, today, Week.first, first)
    state.back = state.back.coerceIn(0, furthest)
    val bars = ChartPeriods.bars(span, state.back, today, Week.first, first)
    val heights = bars.map { ChartPeriods.value(it, part.values, part.total) }
    val picked = bars.indexOfFirst { it.from == state.picked }.takeIf { it >= 0 }
    fun step(by: Int): () -> Unit = {
        state.back += by
        state.picked = null
        redraw()
    }
    val title = picked?.let { ChartPeriods.title(bars[it], today) } ?: ChartPeriods.title(span, state.back, today, Week.first, words())
    into.addView(stepper(title, step(1).takeIf { state.back < furthest }, step(-1).takeIf { state.back > 0 }))
    val highest = heights.filterNotNull().maxOrNull()
    val goal = part.goal?.takeIf { bars.first().day != null }
    val max = part.top ?: ChartPeriods.top(maxOf(highest ?: 0f, goal ?: 0f))
    into.addView(chart(onPicked = { hit ->
        val from = (hit as? LocalDate)?.takeIf { it <= today } ?: return@chart
        state.picked = from.takeIf { it != state.picked }
        redraw()
    }, onHeld = if (part.opensDay && bars.first().day != null) ({ openHeld(it, today) }) else null) { s ->
        drawBars(s, heights, max, { i -> heights[i]?.let { part.barColor?.invoke(it) } ?: part.color }, bars.map { it.label }, part.axis(max), picked, { bars[it].from }, goal)
    })
    placePill(into, key, pill(listOf(R.string.lists_week, R.string.lists_month, R.string.lists_year, R.string.lists_all).map { getString(it) }, span.ordinal, part.color) { i ->
        state.span = i
        state.back = 0
        state.picked = null
        redraw()
    })
    val rows = if (picked == null) part.rows(bars.first().from.let { from -> app.olauncher.helper.PeriodMath.days(from to minOf(bars.last().until, today.plusDays(1))) })
    else {
        val bar = bars[picked]
        val day = bar.day
        val value = heights[picked]
        listOf(DataRow("picked", part.name, part.icon, part.color, value?.let(part.text) ?: "–")) +
            if (day == null) part.rows(bar.days.filter { it <= today })
            else part.dayRows(day) + listOfNotNull(openDay(day).takeIf { part.opensDay })
    }
    rows.forEach { into.addView(partRow(state, it)) }
}

private fun ListPageFragment.openHeld(held: Any, today: LocalDate) {
    (held as? LocalDate)?.takeIf { it <= today }?.let { Nav.open(this, openDay(it).open) }
}

internal fun ListPageFragment.openDay(date: LocalDate): DataRow =
    DataRow("openDay", getString(R.string.lists_open_day), DayIcons.CALENDAR, open = NavRoute(R.id.dayFragment, DayFragment.args(date), getString(R.string.lists_open_day)))

private fun ListPageFragment.groupsView(part: RowPart.Groups): View {
    val values = part.groups.map { it.value }
    val max = part.top ?: ChartPeriods.top(values.filterNotNull().maxOrNull())
    return chart { s ->
        drawBars(s, values, max, { part.groups[it].color ?: part.color }, part.groups.map { it.label }, part.axis, null, { it })
        val column = s.width / part.groups.size.coerceAtLeast(1)
        val top = s.dp(18f)
        val bottom = top + s.dp(CHART_DP - 18f)
        part.groups.forEachIndexed { i, g ->
            val value = g.value ?: return@forEachIndexed
            val text = g.text ?: return@forEachIndexed
            val y = bottom - (value / max).coerceIn(0f, 1f) * (bottom - top)
            s.text(text, i * column + column / 2, maxOf(y - s.dp(5f), s.sp(11f)), inkFaint(210), s.sp(11.5f))
        }
        s.targets.clear()
    }
}

private fun ListPageFragment.line(into: LinearLayout, key: String, part: RowPart.Line, state: PartState, redraw: () -> Unit) {
    if (part.spans.isEmpty()) return
    val at = (state.span.takeIf { it >= 0 } ?: part.start).coerceIn(part.spans.indices)
    val span = part.spans[at]
    into.addView(stepper(span.title, null, null))
    val color = part.color ?: inkFaint(255)
    val max = part.top ?: ChartPeriods.top(maxOf(span.points.maxOfOrNull { it.value } ?: 0f, (part.hot ?: 0f) * 1.1f))
    into.addView(chart { s ->
        val top = s.dp(18f)
        val bottom = top + s.dp(CHART_DP - 18f)
        val length = (span.until - span.from).coerceAtLeast(1)
        fun x(ms: Long) = (ms - span.from).toFloat() / length * s.width
        fun y(value: Float) = bottom - ((value - part.low) / (max - part.low).coerceAtLeast(0.001f)).coerceIn(0f, 1f) * (bottom - top)
        part.hot?.let { hot ->
            s.rect(0f, top, s.width, y(hot), ColorUtils.setAlphaComponent(Style.DANGER, 46))
            s.text(getString(R.string.lists_hot, part.text(hot)), s.dp(6f), y(hot) - s.dp(6f), Style.DANGER, s.sp(12f), Paint.Align.LEFT)
        } ?: s.line(0f, top, s.width, top, inkFaint(30), s.dp(1f))
        s.text(part.text(max), 0f, top - s.dp(5f), inkFaint(140), s.sp(12f), Paint.Align.LEFT)
        s.line(0f, bottom, s.width, bottom, inkFaint(30), s.dp(1f))
        if (part.step) {
            if (part.low > 0f) s.text(part.text(part.low), 0f, bottom - s.dp(5f), inkFaint(140), s.sp(12f), Paint.Align.LEFT)
            val series = listOf(RowPart.Series(span.points, color)) + span.more
            series.forEach { line ->
                val steps = mutableListOf<PointF?>()
                line.points.sortedBy { it.at }.forEach { p ->
                    steps.lastOrNull()?.let { steps.add(PointF(x(p.at), it.y)) }
                    steps.add(PointF(x(p.at), y(p.value)))
                }
                s.polyline(steps, line.color, s.dp(2.5f))
            }
            val taken = mutableListOf<Float>()
            series.forEach { line ->
                val end = line.points.maxByOrNull { it.at } ?: return@forEach
                s.circle(x(end.at), y(end.value), s.dp(4f), line.color)
                var height = y(end.value) - s.dp(8f)
                while (taken.any { kotlin.math.abs(it - height) < s.sp(13f) }) height -= s.sp(13f)
                taken.add(height)
                s.text(part.text(end.value), minOf(x(end.at), s.width), maxOf(height, s.sp(11f)), line.color, s.sp(12.5f), Paint.Align.RIGHT)
            }
        }
        val points = mutableListOf<PointF?>()
        var last: Long? = null
        if (!part.step) span.points.sortedBy { it.at }.forEach { p ->
            if (last != null && p.at - last!! > span.gapMs) points.add(null)
            points.add(PointF(x(p.at), y(p.value)))
            last = p.at
        }
        if (!part.step) s.polyline(points, color, s.dp(2.5f))
        val ordered = span.points.sortedBy { it.at }
        ordered.zipWithNext().filter { (a, b) -> a.color != null && b.at - a.at <= span.gapMs }.forEach { (a, b) ->
            s.line(x(a.at), y(a.value), x(b.at), y(b.value), a.color!!, s.dp(2.5f))
        }
        if (!part.step) ordered.lastOrNull()?.let { s.circle(x(it.at), y(it.value), s.dp(4f), it.color ?: color) }
        span.ticks.forEach { (ms, label) ->
            val align = if (x(ms) < s.dp(20f)) Paint.Align.LEFT else if (x(ms) > s.width - s.dp(20f)) Paint.Align.RIGHT else Paint.Align.CENTER
            s.text(label, x(ms), bottom + s.dp(18f), inkFaint(140), s.sp(12.5f), align)
        }
        s.height = bottom + s.dp(24f)
    })
    if (part.spans.size > 1) placePill(into, key, pill(part.spans.map { it.label }, at, color) { i ->
        state.span = i
        redraw()
    })
    span.rows.forEach { into.addView(partRow(state, it)) }
}

private fun ListPageFragment.calendar(into: LinearLayout, part: RowPart.Calendar, state: PartState, redraw: () -> Unit) {
    val today = LocalDate.now()
    val now = YearMonth.from(today)
    val first = part.days.keys.minOrNull()?.let { YearMonth.from(it) } ?: now
    val furthest = java.time.temporal.ChronoUnit.MONTHS.between(first, now).toInt().coerceAtLeast(0)
    state.back = state.back.coerceIn(0, furthest)
    val month = now.minusMonths(state.back.toLong())
    fun step(by: Int): () -> Unit = {
        state.back += by
        state.picked = null
        redraw()
    }
    into.addView(stepper(ChartPeriods.month(month, today), step(1).takeIf { state.back < furthest }, step(-1).takeIf { state.back > 0 }))
    val weeks = ChartPeriods.weeks(month, Week.first)
    into.addView(chart(onPicked = { hit ->
        val date = hit as? LocalDate ?: return@chart
        state.picked = date.takeIf { it != state.picked }
        redraw()
    }, onHeld = { openHeld(it, today) }) { s ->
        val cell = s.width / 7
        val height = minOf(cell, s.dp(46f))
        val head = s.dp(22f)
        val size = minOf(height - s.dp(8f), s.dp(34f))
        (0 until 7).forEach { i ->
            s.text(Week.first.plus(i.toLong()).getDisplayName(TextStyle.NARROW, Locale.getDefault()), i * cell + cell / 2, s.sp(12f), inkFaint(140), s.sp(12.5f))
        }
        weeks.forEachIndexed { row, week ->
            week.forEachIndexed { column, date ->
                if (date == null) return@forEachIndexed
                val x = column * cell + cell / 2
                val y = head + row * height
                val day = part.days[date]
                val face = day?.face
                val number = date.dayOfMonth.toString()
                if (face != null) {
                    val dot = s.dp(22f)
                    s.icon(DayIcons.face(face), x - dot / 2, y, dot, day.color)
                    s.text(number, x, y + dot + s.dp(12f), inkFaint(if (date == today) 255 else 140), s.sp(10.5f))
                } else {
                    val box = RectF(x - size / 2, y, x + size / 2, y + size)
                    when {
                        day == null -> {}
                        day.hollow -> s.outline(box.left, box.top, box.right, box.bottom, inkFaint(70), s.dp(8f), s.dp(1.5f))
                        else -> s.rect(box.left, box.top, box.right, box.bottom, day.color, s.dp(8f))
                    }
                    val ink = if (day != null && !day.hollow) Style.inkOn(ColorUtils.calculateLuminance(day.color) > 0.4) else inkFaint(if (date > today) 50 else 130)
                    s.text(number, x, y + size / 2 + s.sp(4.5f), ink, s.sp(13f), bold = date == today)
                }
                if (date == state.picked) s.outline(x - cell / 2 + s.dp(1f), y - s.dp(3f), x + cell / 2 - s.dp(1f), y + height - s.dp(4f), inkFaint(255), s.dp(8f), s.dp(1.5f))
                if (date <= today) s.target(date, RectF(x - cell / 2, y - s.dp(3f), x + cell / 2, y + height - s.dp(3f)))
            }
        }
        s.height = head + weeks.size * height
    })
    val picked = state.picked as? LocalDate
    val rows = if (picked == null) part.totals(month) else {
        val title = ChartPeriods.title(ChartPeriods.Bar(picked, picked.plusDays(1), ""), today)
        listOf(DataRow("picked", title, part.icon, part.days[picked]?.color, part.dayText(picked) ?: "–"), openDay(picked))
    }
    rows.forEach { into.addView(partRow(state, it)) }
}

internal class TimelineMark(context: android.content.Context, private var icon: String, private var color: Int, private var own: Drawable?, private val page: Int, private val above: Boolean, private val below: Boolean) : View(context), LockIcon {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun showLock(ink: Int) {
        color = ink
        show(StatIcons.LOCK)
    }

    fun show(grid: String) {
        icon = grid
        own = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val middle = width / 2f
        val half = height / 2f
        val dark = ColorUtils.calculateLuminance(page) < 0.5
        paint.color = if (dark) 0xFF2A2A2D.toInt() else 0xFFD5D5D8.toInt()
        paint.strokeWidth = 1.5f * resources.displayMetrics.density
        if (above) canvas.drawLine(middle, 0f, middle, half, paint)
        if (below) canvas.drawLine(middle, half, middle, height.toFloat(), paint)
        val size = StatListFragment.ROW_ICON_DP.dpToPx().toFloat()
        paint.color = page
        canvas.drawRect(middle - size / 2 - 3.dpToPx(), half - size / 2 - 3.dpToPx(), middle + size / 2 + 3.dpToPx(), half + size / 2 + 3.dpToPx(), paint)
        val drawn = own ?: return StatIcons.draw(canvas, icon, middle - size / 2, half - size / 2, size, color, paint)
        drawn.setBounds((middle - size / 2).toInt(), (half - size / 2).toInt(), (middle + size / 2).toInt(), (half + size / 2).toInt())
        drawn.draw(canvas)
    }
}

private fun timeText(context: android.content.Context, time: String) = TextView(context, null, 0, R.style.TextSmall).apply {
    text = time
    textSize = 13f
    isSingleLine = true
}

private fun ListPageFragment.timeline(into: LinearLayout, part: RowPart.Timeline, state: PartState) {
    state.moments.clear()
    if (part.moments.isEmpty()) {
        into.addView(emptyRow(part.empty ?: getString(R.string.list_empty)))
        return
    }
    val times = timesWidth(part)
    fun build(i: Int) {
        val row = momentRow(part, i, times, state)
        state.moments[part.moments[i].row.key] = row
        into.addView(row.view)
    }
    part.moments.indices.forEach { i -> if (steps.running) steps.add { build(i) } else build(i) }
}

internal fun ListPageFragment.changeTimeline(into: View, key: String, part: RowPart.Timeline): Boolean {
    val state = partState(key)
    if (into !is LinearLayout || part.moments.isEmpty() || state.moments.isEmpty() || into.childCount != state.moments.size) return false
    val times = timesWidth(part)
    val stay = RowPlan.stay(state.moments.mapValues { it.value.look }, part.moments.indices.map { i -> part.moments[i].row.key to momentLook(part, i, times) }) ?: return false
    val was = LinkedHashMap(state.moments)
    state.moments.clear()
    part.moments.forEachIndexed { i, moment ->
        val own = moment.row.key
        state.moments[own] = was[own]?.takeIf { own in stay }?.also { rowSpots[own] = it.view } ?: momentRow(part, i, times, state)
    }
    RowPlan.place(into, state.moments.values.map { it.view })
    return true
}

private fun ListPageFragment.timesWidth(part: RowPart.Timeline): Int {
    val measure = timeText(requireContext(), "").paint
    return TimeColumn.width(part.times.maxOfOrNull { measure.measureText(it) } ?: 0f, 58.dpToPx(), 6.dpToPx())
}

private fun momentLook(part: RowPart.Timeline, i: Int, times: Int): Any? =
    RowSame.look(listOf(part.moments[i].row))?.let { listOf(it, part.moments[i].time, i > 0, i < part.moments.lastIndex, times) }

private fun ListPageFragment.momentRow(part: RowPart.Timeline, i: Int, times: Int, state: PartState): DrawnRow {
    val context = requireContext()
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val page = ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryShadeDarkColor), 255)
    val moment = part.moments[i]
    val r = moment.row
    val tint = r.color ?: ink
    val row = FlatRow(context).apply {
        stacks = true
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 50.dpToPx()
        setPadding(24.dpToPx(), 0, 24.dpToPx(), 0)
        setBackgroundResource(android.R.drawable.list_selector_background)
        addView(TimelineMark(context, r.icon, tint, r.iconDrawable?.invoke(context) ?: if (r.placeIcon) PlaceIcons.drawable(r.icon, tint, StatListFragment.ROW_ICON_DP.dpToPx()) else null, page, i > 0, i < part.moments.lastIndex),
            LinearLayout.LayoutParams(38.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
        addView(rowName(context, R.style.TextSmall).apply {
            text = r.name
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            if (r.wrap) wrapped()
            setPadding(8.dpToPx(), StatListFragment.ROW_PAD_DP.dpToPx(), 0, StatListFragment.ROW_PAD_DP.dpToPx())
            fit(this)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(FlatTextView(context, R.style.TextSmall).apply {
            text = r.value.orEmpty()
            textSize = Style.TEXT_BODY
            setTextColor(r.valueColor ?: ink)
            alpha = if (r.valueColor != null) 1f else 0.55f
            isSingleLine = true
            setPadding(10.dpToPx(), 0, 0, 0)
        })
    }
    val timed = TimedRow(context, row, moment.time.orEmpty(), ink, times)
    rowSpots[r.key] = timed
    hold(state, row, r)
    return DrawnRow(timed, momentLook(part, i, times))
}

internal class TimedRow(context: android.content.Context, row: View, time: String, ink: Int, times: Int) : FrameLayout(context) {
    init {
        addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        (row as LinearLayout).setPadding(24.dpToPx() + times, 0, 24.dpToPx(), 0)
        addView(timeText(context, time).apply {
            setTextColor(ink)
            alpha = 0.5f
        }, LayoutParams(times, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL).apply { marginStart = 24.dpToPx() })
    }
}
