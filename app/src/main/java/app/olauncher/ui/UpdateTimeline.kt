package app.olauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.dpToPx
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal class UpdateTimeline(
    private val context: Context,
    private val color: Int,
    private val grey: Int,
    private val line: Int,
    private val ink: Int,
    private val text: (Float, Int) -> TextView,
) {
    private enum class Mark { DONE, WORKING, BUILT, FAILED, OPEN }

    fun machine(a: GoosepipeUpdates.Activity): View {
        val green = a.working && !a.offline
        val name = text(Style.TEXT_SMALL, 150).apply { text = a.machine }
        val value = when {
            a.offline -> context.getString(R.string.gp_offline)
            else -> millis(a.at)?.let { context.getString(R.string.gp_active, ago(it)) }
        }
        val dot = object : View(context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (green) Style.Palette.GREEN else line }
            override fun onDraw(canvas: Canvas) {
                canvas.drawCircle(width / 2f, 6.dpToPx() + name.lineHeight / 2f, 4.dpToPx().toFloat(), paint)
            }
        }
        return row(dot, name, value, 255)
    }

    fun steps(into: LinearLayout, steps: List<GoosepipeUpdates.Step>, earlier: Int, shown: Boolean, onShow: (Boolean) -> Unit) {
        val folded = mutableListOf<View>()
        var open = shown
        var toggle: TextView? = null
        if (earlier > 0) {
            val title = text(Style.TEXT_SMALL, 150).apply { text = context.resources.getQuantityString(R.plurals.gp_earlier, earlier, earlier) }
            val mark = MarkView(Mark.DONE, false, steps.size > earlier || open, title)
            val row = row(mark, title, context.getString(if (open) R.string.gp_hide else R.string.gp_show), 150)
            toggle = row.getChildAt(2) as TextView
            row.setOnClickListener {
                open = !open
                folded.forEach { it.isVisible = open }
                toggle?.text = context.getString(if (open) R.string.gp_hide else R.string.gp_show)
                mark.below = steps.size > earlier || open
                mark.invalidate()
                onShow(open)
            }
            into.addView(row)
        }
        steps.forEachIndexed { i, step ->
            val view = step(step, earlier > 0 || i > 0, i < steps.lastIndex)
            if (i < earlier) {
                view.isVisible = open
                folded += view
            }
            into.addView(view)
        }
    }

    private fun step(step: GoosepipeUpdates.Step, above: Boolean, below: Boolean): LinearLayout {
        val failed = step.state == GoosepipeUpdates.StepState.FAILED
        val title = text(Style.TEXT_SMALL, 255).apply {
            text = step.title
            breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
            if (failed) setTextColor(Style.Palette.RED)
        }
        val mark = when (step.state) {
            GoosepipeUpdates.StepState.DONE -> Mark.DONE
            GoosepipeUpdates.StepState.WORKING -> Mark.WORKING
            GoosepipeUpdates.StepState.BUILT -> Mark.BUILT
            GoosepipeUpdates.StepState.FAILED -> Mark.FAILED
            GoosepipeUpdates.StepState.OPEN -> Mark.OPEN
        }
        val at = millis(step.at)
        val value = when (step.state) {
            GoosepipeUpdates.StepState.DONE, GoosepipeUpdates.StepState.FAILED -> at?.let { stamp(it) }
            GoosepipeUpdates.StepState.WORKING -> at?.let { ago(it) }
            GoosepipeUpdates.StepState.BUILT -> context.getString(R.string.gp_reported)
            GoosepipeUpdates.StepState.OPEN -> null
        }
        val note = step.note?.takeIf { failed }?.let { note -> text(Style.TEXT_SMALL, 150).apply { text = note } }
        return row(MarkView(mark, above, below, title), title, value, 150, note).apply {
            contentDescription = listOfNotNull(step.title, stateWords(step.state), value, note?.text).joinToString(", ")
        }
    }

    private fun stateWords(state: GoosepipeUpdates.StepState) = context.getString(when (state) {
        GoosepipeUpdates.StepState.DONE -> R.string.gp_state_done
        GoosepipeUpdates.StepState.WORKING -> R.string.gp_working
        GoosepipeUpdates.StepState.BUILT -> R.string.gp_reported
        GoosepipeUpdates.StepState.FAILED -> R.string.gp_failed
        GoosepipeUpdates.StepState.OPEN -> R.string.gp_state_open
    })

    private fun row(mark: View, title: TextView, value: String?, valueAlpha: Int, under: TextView? = null) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(mark, LinearLayout.LayoutParams(16.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT).apply { marginEnd = 10.dpToPx() })
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = 6.dpToPx(), bottom = 6.dpToPx())
            addView(title)
            under?.let { addView(it) }
        }
        addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (value != null) addView(text(Style.TEXT_SMALL, valueAlpha).apply {
            text = value
            maxLines = 1
            updatePadding(left = 10.dpToPx(), top = 6.dpToPx())
        })
    }

    private inner class MarkView(private val mark: Mark, private val above: Boolean, var below: Boolean, private val beside: TextView) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            val r = 7.5f * resources.displayMetrics.density
            val stroke = 1.5f * resources.displayMetrics.density
            val x = width / 2f
            val y = 6.dpToPx() + beside.lineHeight / 2f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = line
            if (above) canvas.drawLine(x, 0f, x, y - r, paint)
            if (below) canvas.drawLine(x, y + r, x, height.toFloat(), paint)
            box.set(x - r + stroke / 2, y - r + stroke / 2, x + r - stroke / 2, y + r - stroke / 2)
            when (mark) {
                Mark.DONE, Mark.FAILED -> {
                    paint.style = Paint.Style.FILL
                    paint.color = if (mark == Mark.DONE) color else Style.Palette.RED
                    canvas.drawCircle(x, y, r, paint)
                }
                Mark.WORKING -> {
                    paint.style = Paint.Style.FILL
                    paint.color = color
                    canvas.drawArc(box, 90f, 180f, true, paint)
                    paint.style = Paint.Style.STROKE
                    canvas.drawOval(box, paint)
                }
                Mark.BUILT, Mark.OPEN -> {
                    paint.color = if (mark == Mark.BUILT) color else grey
                    canvas.drawOval(box, paint)
                }
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke * 1.2f
            paint.strokeJoin = Paint.Join.ROUND
            when (mark) {
                Mark.DONE, Mark.BUILT -> {
                    paint.color = if (mark == Mark.BUILT) color else if (androidx.core.graphics.ColorUtils.calculateLuminance(color) > 0.3) Style.INK_ON_LIGHT else ink
                    path.reset()
                    path.moveTo(x - r * 0.45f, y)
                    path.lineTo(x - r * 0.1f, y + r * 0.35f)
                    path.lineTo(x + r * 0.48f, y - r * 0.33f)
                    canvas.drawPath(path, paint)
                }
                Mark.FAILED -> {
                    paint.color = android.graphics.Color.WHITE
                    canvas.drawLine(x - r * 0.36f, y - r * 0.36f, x + r * 0.36f, y + r * 0.36f, paint)
                    canvas.drawLine(x - r * 0.36f, y + r * 0.36f, x + r * 0.36f, y - r * 0.36f, paint)
                }
                else -> Unit
            }
        }
    }

    private fun millis(iso: String?): Long? = iso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

    private fun ago(at: Long): String {
        val minutes = ((System.currentTimeMillis() - at) / 60_000L).coerceAtLeast(0)
        return when {
            minutes < 1 -> context.getString(R.string.gp_now)
            minutes < 60 -> context.getString(R.string.gp_min, minutes.toInt())
            minutes < 24 * 60 -> context.getString(R.string.gp_hr, (minutes / 60).toInt())
            else -> context.getString(R.string.gp_day, (minutes / (24 * 60)).toInt())
        }
    }

    private fun stamp(at: Long): String {
        val time = DateFormat.getTimeFormat(context).format(java.util.Date(at)).lowercase()
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(day, java.time.LocalDate.now(zone))
        if (days == 0L) return time
        val pattern = if (days in 1..6) "EEE" else "d MMM"
        return day.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault())) + " " + time
    }
}
