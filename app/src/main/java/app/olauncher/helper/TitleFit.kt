package app.olauncher.helper

import kotlin.math.floor
import kotlin.math.max

object TitleFit {

    private const val READABLE = 0.72f
    private const val WORD_FLOOR = 0.54f
    private val BREAKS = Regex("(?<=[ \\-/])")

    fun fit(text: String, width: Float, full: Float, widthAt: (String, Float) -> Float): Float {
        if (width <= 0f || full <= 0f || text.isEmpty()) return full
        if (widthAt(text, full) <= width) return full
        val readable = full * READABLE
        val step = max(1f, full / 52f)
        var size = max(readable, floor(full * width / widthAt(text, full)))
        while (size >= readable) {
            if (widthAt(text, size) <= width) return size
            size -= step
        }
        val words = text.split(BREAKS).filter { it.isNotEmpty() }
        size = full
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
