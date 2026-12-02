package app.olauncher.helper

import kotlin.math.max
import kotlin.math.min

/**
 * The maths behind Screen time's Timeline and an app's usual hours (no Android in here, so it's
 * unit-tested).
 */
object ScreenHeat {

    /**
     * How busy each of [cells] stretches of a day was, from 0 to 1: the screen minutes across every
     * device in [byDevice] (spans as in [ScreenSpans]) averaged over a window of [window] minutes around
     * it, where [full] screens in use the whole window is 1. So a few quick checks barely show, an hour
     * on one screen is about half way, and hours on two or more at once are full.
     */
    fun heat(byDevice: Collection<List<IntRange>>, cells: Int = CELLS, window: Int = WINDOW, full: Float = FULL): FloatArray {
        val day = ScreenSpans.DAY
        // Screens in use each minute
        val used = IntArray(day)
        byDevice.forEach { spans -> spans.forEach { span -> for (m in span) if (m in 0 until day) used[m]++ } }
        // Running sums so each window is one subtraction
        val sums = LongArray(day + 1)
        for (m in 0 until day) sums[m + 1] = sums[m] + used[m]
        val cellMinutes = day.toFloat() / cells
        return FloatArray(cells) { i ->
            val middle = ((i + 0.5f) * cellMinutes).toInt()
            val from = max(0, middle - window / 2)
            val to = min(day, middle + window / 2)
            // Nothing in this cell itself stays empty, so the day keeps its gaps
            val own = sums[min(day, ((i + 1) * cellMinutes).toInt())] - sums[(i * cellMinutes).toInt()]
            if (own == 0L) 0f
            else ((sums[to] - sums[from]).toFloat() / (window * full)).coerceIn(0.04f, 1f)
        }
    }

    /**
     * [minutes] spread over the hours of the day in proportion to how much of [spans] falls in each:
     * an app's share of a device's day, when only the device's times are known. Without spans, nothing.
     */
    fun spread(spans: List<IntRange>, minutes: Double): DoubleArray {
        val hours = DoubleArray(24)
        val total = spans.sumOf { it.count() }
        if (total == 0 || minutes <= 0) return hours
        spans.forEach { span -> for (m in span) if (m in 0 until ScreenSpans.DAY) hours[m / 60] += minutes / total }
        return hours
    }

    const val CELLS = 96
    const val WINDOW = 90
    const val FULL = 2f
}
