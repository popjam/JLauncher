package app.olauncher.helper

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

object Glass {

    const val BACK_SIZE = 64
    private const val BACK_REACH = 1.05f
    private const val FRONT_FROM = 0.74f

    private fun smooth(a: Float, b: Float, v: Float): Float {
        val t = ((v - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private fun band(a: Float, b: Float, soft: Float, r: Float) = smooth(a - soft, a + soft, r) * (1 - smooth(b - soft, b + soft, r))

    private fun arc(center: Float, half: Float, soft: Float, angle: Float): Float {
        val d = abs((angle - center + 540f) % 360f - 180f)
        return 1 - smooth(half - soft, half, d)
    }

    fun back(u: Float, v: Float): Int {
        val dark = smooth(0.62f, 1.02f, hypot(u + 0.10f, v + 0.13f)) * 0.42f
        val light = (1 - smooth(0f, 1f, hypot((u + 0.12f) / 0.95f, (v + 0.62f) / 0.55f))) * 0.20f
        val alpha = 1 - (1 - dark) * (1 - light)
        if (alpha <= 0f) return 0
        val under = dark * (1 - light)
        fun mix(shade: Int) = ((shade * under + 255 * light) / alpha).roundToInt().coerceIn(0, 255)
        return ((alpha * 255).roundToInt() shl 24) or (mix(4) shl 16) or (mix(8) shl 8) or mix(20)
    }

    fun front(u: Float, v: Float): Float {
        val r = hypot(u, v)
        if (r < FRONT_FROM) return 0f
        val angle = (Math.toDegrees(atan2(-v, u).toDouble()).toFloat() + 360f) % 360f
        val rim = band(0.955f, 1f, 0.012f, r) * 0.45f * (0.35f + 0.65f * max(arc(135f, 80f, 50f, angle), arc(315f, 60f, 40f, angle) * 0.8f))
        val shine = band(0.845f, 0.905f, 0.012f, r)
        val long = shine * arc(143f, 26f, 6f, angle) * 0.85f
        val short = shine * arc(107f, 4f, 3f, angle) * 0.85f
        val glow = band(0.80f, 0.90f, 0.05f, r) * arc(328f, 34f, 26f, angle) * 0.34f
        return 1 - (1 - rim) * (1 - long) * (1 - short) * (1 - glow)
    }

    fun backCell(radius: Float) = 2 * radius * BACK_REACH / BACK_SIZE

    fun backPixels(): IntArray = IntArray(BACK_SIZE * BACK_SIZE) {
        back(((it % BACK_SIZE + 0.5f) / BACK_SIZE * 2 - 1) * BACK_REACH, ((it / BACK_SIZE + 0.5f) / BACK_SIZE * 2 - 1) * BACK_REACH)
    }

    fun frontPixels(size: Int, radius: Float): IntArray = IntArray(size * size) {
        val alpha = front((it % size + 0.5f - size / 2f) / radius, (it / size + 0.5f - size / 2f) / radius)
        ((alpha * 255).roundToInt() shl 24) or 0xFFFFFF
    }
}
