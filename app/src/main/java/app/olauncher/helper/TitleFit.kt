package app.olauncher.helper

import kotlin.math.floor
import kotlin.math.max

object TitleFit {

    const val READABLE = 0.72f
    const val ROW_READABLE = 0.85f
    const val BESIDE_LINES = 3
    private const val WORD_FLOOR = 0.54f
    private val BREAKS = Regex("(?<=[ \\-/])")

    fun fit(text: String, width: Float, full: Float, least: Float = READABLE, widthAt: (String, Float) -> Float): Float {
        if (width <= 0f || full <= 0f || text.isEmpty()) return full
        if (widthAt(text, full) <= width) return full
        val readable = full * least
        val step = max(1f, full / 52f)
        oneLine(text, width, full, least, widthAt)?.let { return it }
        val words = text.split(BREAKS).filter { it.isNotEmpty() }
        var size = full
        while (size >= readable) {
            if (lines(words, width, size, widthAt) <= 2) return size
            size -= step
        }
        val longest = words.maxByOrNull { widthAt(it.trimEnd(), readable) }.orEmpty().trimEnd()
        size = readable
        while (size >= full * WORD_FLOOR) {
            if (widthAt(longest, size) <= width) return size
            size -= step
        }
        return readable
    }

    private fun oneLine(text: String, width: Float, full: Float, least: Float, widthAt: (String, Float) -> Float): Float? {
        val floor = full * least
        var size = max(floor, floor(full * width / widthAt(text, full)))
        while (size >= floor) {
            if (widthAt(text, size) <= width) return size
            size -= max(1f, full / 52f)
        }
        return null
    }

    fun beside(room: Float, name: Float): Float = max(room / 2f, room - name)

    fun value(text: String, width: Float, full: Float, widthAt: (String, Float) -> Float): Float {
        if (width <= 0f || full <= 0f || text.isEmpty() || widthAt(text, full) <= width) return full
        return oneLine(text, width, full, READABLE, widthAt) ?: (full * READABLE)
    }

    fun wrapped(text: String, width: Float, size: Float, widthAt: (String, Float) -> Float): Int =
        lines(text.split(BREAKS).filter { it.isNotEmpty() }, width, size, widthAt)

    fun lines(words: List<String>, width: Float, size: Float, widthAt: (String, Float) -> Float): Int {
        var count = 1
        var line = ""
        for (word in words) {
            if (widthAt(word.trimEnd(), size) > width) return Int.MAX_VALUE
            val next = line + word
            if (line.isNotEmpty() && widthAt(next.trimEnd(), size) > width) {
                count++
                line = word
            } else line = next
        }
        return count
    }
}
