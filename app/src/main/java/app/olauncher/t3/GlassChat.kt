package app.olauncher.t3

import kotlin.math.roundToInt

enum class GlassLook(val wire: String, val blur: Int, val scrim: Float, val bare: Float, val least: Float, val sheer: Boolean) {
    CLEAR("clear", 0, 0.35f, 0.35f, 1f, false),
    LIGHT("light", 1, 0.30f, 0.60f, 0.40f, true),
    HEAVY("heavy", 4, 0.50f, 0.68f, 0.35f, true),
    MESSAGES("messages", 2, 0f, 0.45f, 0.55f, true),
    PANEL("panel", 3, 0.38f, 0.65f, 0.35f, true),
    FADE("fade", 0, 0f, 0f, 1f, false);

    val frosted get() = blur > 0

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: MESSAGES
    }
}

object GlassRules {

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun over(top: Int, alpha: Float, under: Int): Int {
        fun mix(shift: Int) = (((top shr shift) and 0xFF) * alpha + ((under shr shift) and 0xFF) * (1f - alpha)).roundToInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    fun alpha(color: Int, alpha: Float): Int = (color and 0xFFFFFF) or ((alpha * 255f).roundToInt().coerceIn(0, 255) shl 24)

    fun worst(text: Int, fill: Int, alpha: Float, scrim: Int, scrimAlpha: Float): Double =
        listOf(T3AssistantStyles.WHITE, T3AssistantStyles.BLACK)
            .minOf { T3AssistantStyles.contrast(text, over(fill, alpha, over(scrim, scrimAlpha, it))) }

    fun needed(text: Int, fill: Int, scrim: Int, scrimAlpha: Float, least: Float): Float {
        var a = (least * 100).roundToInt()
        while (a < 100 && worst(text, fill, a / 100f, scrim, scrimAlpha) < 4.5) a++
        return a / 100f
    }

    fun fill(text: Int, fill: Int, scrim: Int, scrimAlpha: Float, least: Float): Int = alpha(fill, needed(text, fill, scrim, scrimAlpha, least))

    fun empty(x: Float, y: Float, drawn: List<Box>, around: Int): Boolean =
        drawn.none { x >= it.left - around && x < it.right + around && y >= it.top - around && y < it.bottom + around }

    fun blur(pixels: IntArray, width: Int, height: Int, radius: Int) {
        if (radius <= 0 || width <= 0 || height <= 0) return
        val line = IntArray(maxOf(width, height))
        repeat(2) {
            for (row in 0 until height) blurLine(pixels, line, row * width, 1, width, radius)
            for (col in 0 until width) blurLine(pixels, line, col, width, height, radius)
        }
    }
    private fun blurLine(pixels: IntArray, line: IntArray, from: Int, step: Int, length: Int, radius: Int) {
        for (j in 0 until length) line[j] = pixels[from + j * step]
        val last = length - 1
        val n = 2 * radius + 1
        var r = 0
        var g = 0
        var b = 0
        for (k in -radius..radius) {
            val p = line[if (k < 0) 0 else if (k > last) last else k]
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
        }
        for (j in 0 until length) {
            pixels[from + j * step] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            val out = line[if (j - radius < 0) 0 else j - radius]
            val into = line[if (j + radius + 1 > last) last else j + radius + 1]
            r += ((into shr 16) and 0xFF) - ((out shr 16) and 0xFF)
            g += ((into shr 8) and 0xFF) - ((out shr 8) and 0xFF)
            b += (into and 0xFF) - (out and 0xFF)
        }
    }
}
