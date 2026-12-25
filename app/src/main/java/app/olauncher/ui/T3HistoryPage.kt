package app.olauncher.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3History
import app.olauncher.t3.T3HistoryPoint
import app.olauncher.t3.T3Stats
import app.olauncher.t3.T3Store
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

internal object T3HistoryPage {
    const val SOURCE = "t3.stats.history"
    private const val CHART_DP = 190f

    private val ranges = ConcurrentHashMap<String, String>()
    private val read = ConcurrentHashMap<String, T3History>()
    private val points = ConcurrentHashMap<String, Long>()

    fun key(env: String, measure: String) = "$env|$measure"

    fun route(context: Context, env: String, measure: String): NavRoute = DataLists.route(context, SOURCE, key(env, measure))

    private fun measureOf(key: String) = key.substringAfterLast('|')

    private fun envOf(key: String) = key.substringBeforeLast('|')

    private fun title(context: Context, measure: String) = context.getString(when (measure) {
        T3History.CPU -> R.string.t3_stats_processor
        T3History.HEAT -> R.string.t3_stats_heat
        T3History.MEMORY -> R.string.t3_stats_memory
        T3History.BATTERY -> R.string.t3_stats_battery
        T3History.DISK -> R.string.t3_stats_disk
        else -> R.string.lists_agents
    })

    private fun icon(measure: String) = when (measure) {
        T3History.CPU -> T3Icons.GAUGE
        T3History.HEAT -> T3Icons.THERMOMETER
        T3History.MEMORY -> T3Icons.CHIP
        T3History.BATTERY -> StatIcons.BATTERY
        T3History.DISK -> T3Icons.DISK
        else -> StatIcons.BOLT
    }

    fun source() = DataLists.Source(
        title = { c, key -> title(c, measureOf(key)) },
        icon = { _, key -> icon(measureOf(key)) },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, key -> f.context?.let { DataLists.route(it, T3StatsLists.COMPUTER, envOf(key)) } },
        settings = { f, _ -> Routes.itemSettings(f, SettingsFragment.PROJECTS, ProjectRegistry.T3) },
        searchable = { false },
        loadsWhenShown = { true },
        preloads = false,
        load = ::load,
    )

    private fun load(context: Context, key: String): List<DataRow> {
        val api = T3Api.from(context) ?: return listOf(status(context, context.getString(R.string.t3_offline)))
        val measure = measureOf(key)
        val range = ranges[key] ?: T3History.RANGES.first()
        val history = try {
            T3History.parse(api.statsHistoryJson(envOf(key), measure, range))
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Store(context).signOut()
            read.remove(key)
            return listOf(chartRow(context, key), status(context,
                context.getString(if (e.status == 404) R.string.lists_needs_t3_update else R.string.t3_offline)))
        }
        read[key] = history
        if (history.unavailable != null) {
            val words = history.reason ?: context.getString(if (history.unavailable == "outdated") R.string.lists_needs_t3_update else R.string.t3_offline)
            return listOf(chartRow(context, key), status(context, words))
        }
        if (history.points.isEmpty()) {
            return listOf(chartRow(context, key), status(context, context.getString(if (history.recording) R.string.lists_nothing_recorded else R.string.lists_not_recording)))
        }
        val color = ProjectRegistry.T3_AMBER
        val extreme = history.extreme()
        return listOfNotNull(
            chartRow(context, key),
            history.now()?.let { DataRow("now", context.getString(R.string.lists_now), icon(measure), color, text(context, history, it),
                valueColor = if (history.hotNow()) Style.Palette.RED else null) },
            history.usual()?.let { DataRow("usual", context.getString(R.string.lists_average), FolderIcons.CHART, color, text(context, history, it)) },
            extreme?.let { p ->
                val value = if (history.free) history.points.minOf { history.shown(it.value) } else p.highest
                DataRow("highest", context.getString(if (history.free) R.string.lists_least else R.string.lists_highest), FolderIcons.PROGRESS, color,
                    if (history.free) text(context, history, value) else text(context, history, value) + ", " + moment(context, p.at, range))
            },
        )
    }

    private fun status(context: Context, words: String) = ListRows.status(words, StatIcons.WARNING, null)

    private fun chartRow(context: Context, key: String) =
        DataRow("chart", title(context, measureOf(key)), icon(measureOf(key)), ProjectRegistry.T3_AMBER,
            part = RowPart.Custom { page -> view(page, key) })

    private fun text(context: Context, history: T3History, value: Float): String = when {
        history.free -> if (T3Stats.overTb(value.toDouble())) context.getString(R.string.t3_stats_tb_free, T3Stats.tb(value.toDouble()))
            else context.getString(R.string.t3_stats_gb_free, T3Stats.gb(value.toDouble()))
        history.unit == "percent" -> context.getString(R.string.t3_stats_percent, value.roundToInt())
        history.unit == "celsius" -> context.getString(R.string.t3_stats_celsius, value.roundToInt())
        else -> value.roundToInt().toString()
    }

    private fun moment(context: Context, at: Long, range: String): String {
        val local = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        return when (range) {
            "day" -> app.olauncher.helper.Formats.time(context, local.toLocalTime())
            "week" -> local.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) + " " + app.olauncher.helper.Formats.time(context, local.toLocalTime())
            "month" -> local.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
            else -> local.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
        }
    }

    private fun view(page: ListPageFragment, key: String): View {
        val context = page.requireContext()
        val range = ranges[key] ?: T3History.RANGES.first()
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val history = read[key]?.takeIf { it.unavailable == null && it.points.isNotEmpty() }
        if (history != null) {
            val chosen = history.points.firstOrNull { it.at == points[key] }
            column.addView(chart(page, history, range, chosen, key))
            if (chosen != null) {
                column.addView(line(context, icon(history.measure), moment(context, chosen.at, range), text(context, history, history.shown(chosen.value)),
                    if (chosen.hot) Style.Palette.RED else null))
                chosen.program?.let { column.addView(line(context, StatIcons.SCREEN, it, null, null)) }
            }
        }
        column.addView(pill(context, range) { next ->
            ranges[key] = next
            points.remove(key)
            (page as? DataListPageFragment)?.reload()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(20.dpToPx(), 8.dpToPx(), 20.dpToPx(), 12.dpToPx())
        })
        return column
    }

    private fun line(context: Context, icon: String, name: String, value: String?, color: Int?): View =
        StatListFragment.statRow(context, name, icon, ProjectRegistry.T3_AMBER, value, onTap = {}).also { row ->
            row.isClickable = false
            color?.let { ((row as ViewGroup).getChildAt(2) as? TextView)?.apply { setTextColor(it); alpha = 1f } }
        }

    private fun chart(page: ListPageFragment, history: T3History, range: String, chosen: T3HistoryPoint?, key: String): View {
        val context = page.requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        fun faint(alpha: Int) = ColorUtils.setAlphaComponent(ink, alpha)
        val color = ProjectRegistry.T3_AMBER
        return StatSceneView(context).apply {
            setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 12.dpToPx())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            onPicked = { hit ->
                val at = hit as? Long
                if (at == null || at == chosen?.at) points.remove(key) else points[key] = at
                page.rebuild()
            }
            setScene { s ->
                val top = s.dp(18f)
                val bottom = top + s.dp(CHART_DP - 18f)
                val max = T3History.top(history)
                val from = history.from.takeIf { it > 0 } ?: history.points.first().at
                val until = history.to.takeIf { it > from } ?: history.points.last().at
                val length = (until - from).coerceAtLeast(1)
                fun x(ms: Long) = ((ms - from).toFloat() / length).coerceIn(0f, 1f) * s.width
                fun y(value: Float) = bottom - (value / max).coerceIn(0f, 1f) * (bottom - top)
                val hot = history.hotAt?.takeIf { history.measure == T3History.HEAT }
                if (hot != null) {
                    s.rect(0f, top, s.width, y(hot), ColorUtils.setAlphaComponent(Style.DANGER, 46))
                    s.text(context.getString(R.string.lists_hot, text(context, history, hot)), s.dp(6f), y(hot) - s.dp(6f), Style.DANGER, s.sp(12f), Paint.Align.LEFT)
                } else s.line(0f, top, s.width, top, faint(30), s.dp(1f))
                s.text(text(context, history, max), 0f, top - s.dp(5f), faint(140), s.sp(12f), Paint.Align.LEFT)
                s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
                T3History.segments(history.points, history.stepMs).forEach { segment ->
                    if (segment.size == 1) s.circle(x(segment[0].at), y(history.shown(segment[0].value)), s.dp(2f), color)
                    else s.polyline(segment.map { PointF(x(it.at), y(history.shown(it.value))) }, color, s.dp(2.5f))
                }
                chosen?.let {
                    s.line(x(it.at), top, x(it.at), bottom, faint(90), s.dp(1f))
                    s.circle(x(it.at), y(history.shown(it.value)), s.dp(4f), ink)
                }
                val half = if (history.points.size > 1) s.width / history.points.size else s.dp(12f)
                history.points.forEach { p ->
                    val area = RectF(x(p.at) - half / 2, top, x(p.at) + half / 2, bottom)
                    s.target(p.at, area, RectF())
                }
                s.text(moment(context, from, range), 0f, bottom + s.dp(18f), faint(140), s.sp(12.5f), Paint.Align.LEFT)
                s.text(moment(context, until, range), s.width, bottom + s.dp(18f), faint(140), s.sp(12.5f), Paint.Align.RIGHT)
                s.height = bottom + s.dp(24f)
            }
        }
    }

    private fun pill(context: Context, range: String, onPick: (String) -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val dark = ColorUtils.calculateLuminance(ink) > 0.5
        val color = ProjectRegistry.T3_AMBER
        background = GradientDrawable().apply {
            cornerRadius = 22.dpToPx().toFloat()
            setColor(if (dark) 0xFF18191C.toInt() else Style.PANEL_LIGHT)
        }
        setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 4.dpToPx())
        val names = listOf(R.string.lists_day, R.string.lists_week, R.string.lists_month, R.string.lists_year, R.string.lists_all)
        T3History.RANGES.forEachIndexed { i, value ->
            val on = value == range
            val name = context.getString(names[i])
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = name
                textSize = 14f
                gravity = Gravity.CENTER
                isSingleLine = true
                setPadding(0, 9.dpToPx(), 0, 9.dpToPx())
                setTextColor(if (on) Style.inkOn(ColorUtils.calculateLuminance(color) > 0.4) else ColorUtils.setAlphaComponent(ink, 170))
                if (on) {
                    setTypeface(typeface, Typeface.BOLD)
                    background = GradientDrawable().apply {
                        cornerRadius = 18.dpToPx().toFloat()
                        setColor(color)
                    }
                }
                contentDescription = name + if (on) ", " + context.getString(R.string.on) else ""
                setOnClickListener { if (!on) onPick(value) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }
}
