package app.olauncher.helper

import kotlin.math.ceil

object TimeColumn {
    fun width(widest: Float, least: Int, gap: Int): Int = maxOf(least, ceil(widest).toInt() + gap)
}
