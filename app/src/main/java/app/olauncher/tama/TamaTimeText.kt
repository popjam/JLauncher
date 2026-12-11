package app.olauncher.tama

import java.util.Locale

/** How the Tools pages write and read lengths of time (Stage age, Next stage, a snapshot's age, a log event's pet time) */
object TamaTimeText {
    /** "2d 4h" (a day or more), "3h 15m" (an hour or more), else "12m 30s" */
    fun duration(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0)
        val d = total / 86_400
        val h = (total % 86_400) / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return when {
            d > 0 -> "${d}d ${h}h"
            h > 0 -> "${h}h ${m}m"
            else -> "${m}m ${s}s"
        }
    }

    private val PART = Regex("(\\d+(?:\\.\\d+)?)\\s*([dhms])")

    /** "2d 3h 10m", "45m 5s" or plain seconds, as seconds; null when it isn't one */
    fun parse(text: String): Double? {
        val t = text.trim().lowercase(Locale.ROOT)
        t.toDoubleOrNull()?.let { return it.takeIf { v -> v >= 0 } }
        if (t.isEmpty() || PART.replace(t, "").isNotBlank()) return null
        return PART.findAll(t).sumOf { m ->
            m.groupValues[1].toDouble() * when (m.groupValues[2]) { "d" -> 86_400.0; "h" -> 3600.0; "m" -> 60.0; else -> 1.0 }
        }
    }
}
