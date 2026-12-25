package app.olauncher.helper

import java.time.LocalDate

class DayTexts<T : Any>(private val encode: (T) -> String) {

    private class Kept<T>(val day: T, val text: String)

    private var kept: Map<LocalDate, Kept<T>> = emptyMap()

    @Synchronized
    fun json(days: Map<LocalDate, T>): String {
        val before = kept
        val now = HashMap<LocalDate, Kept<T>>(days.size * 2)
        val out = StringBuilder("{")
        days.forEach { (date, day) ->
            val text = before[date]?.takeIf { it.day === day } ?: Kept(day, encode(day))
            now[date] = text
            if (out.length > 1) out.append(',')
            out.append('"').append(date).append("\":").append(text.text)
        }
        kept = now
        return out.append('}').toString()
    }
}
