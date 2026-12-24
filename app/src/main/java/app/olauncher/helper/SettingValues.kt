package app.olauncher.helper

import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

object SettingValues {

    enum class Picking { TAP, UNDER, SHEET }

    private const val MOST_TAPPED = 4
    private const val MOST_UNDER = 10

    val COLOURS: List<Int> = listOf(
        0xFFEF5350, 0xFFFF8A65, 0xFFFFB74D, 0xFFFFD54F,
        0xFFAED581, 0xFF66BB6A, 0xFF26A69A, 0xFF4DD0E1,
        0xFF4FC3F7, 0xFF64B5F6, 0xFF7986CB, 0xFFB388FF,
        0xFFE05FA8, 0xFFF06292, 0xFFBC8F6F, 0xFFCFD8DC,
    ).map { it.toInt() }

    fun picking(choices: Int): Picking = when {
        choices <= MOST_TAPPED -> Picking.TAP
        choices <= MOST_UNDER -> Picking.UNDER
        else -> Picking.SHEET
    }

    fun next(selected: Int, choices: Int): Int = if (choices <= 0) 0 else (selected + 1).mod(choices)

    fun typed(text: String, min: Double, max: Double, decimals: Int = 0): Double? {
        val clean = text.trim().trimStart('$').replace(" ", "")
        val plain = if (decimals == 0) clean.replace(",", "") else commaAsPoint(clean)
        val value = plain.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val tens = 10.0.pow(decimals)
        return ((value.coerceIn(min, max) * tens).roundToLong() / tens).coerceIn(min, max)
    }

    private fun commaAsPoint(text: String): String = when {
        '.' in text -> text.replace(",", "")
        text.count { it == ',' } == 1 -> text.replace(',', '.')
        else -> text.replace(",", "")
    }

    fun raw(value: Double, decimals: Int = 0): String {
        if (decimals == 0) return value.roundToLong().toString()
        val text = String.format(Locale.ROOT, "%.${decimals}f", value)
        return text.trimEnd('0').trimEnd('.')
    }

    fun share(value: Int, min: Int, max: Int): Float =
        if (max <= min) 0f else ((value - min).toFloat() / (max - min)).coerceIn(0f, 1f)

    fun at(share: Float, min: Int, max: Int, step: Int = 1): Int {
        if (max <= min) return min
        val by = step.coerceAtLeast(1)
        val steps = (share.coerceIn(0f, 1f) * (max - min) / by).roundToInt()
        return (min + steps * by).coerceIn(min, max)
    }
}
