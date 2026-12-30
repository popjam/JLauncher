package app.olauncher.t3

import kotlin.math.abs
import kotlin.math.hypot

class ReplyDragRules(private val screen: ReplyBubbleRules.Screen, private val size: Int) {

    private val zones = ReplyBubbleRules.Zone.entries.toTypedArray()
    private val centres = IntArray(zones.size * 2).also { at ->
        zones.forEachIndexed { i, zone ->
            val (x, y) = ReplyBubbleRules.zoneCentre(screen, zone, size)
            at[i * 2] = x
            at[i * 2 + 1] = y
        }
    }
    private val reach = (size * 1.1) * (size * 1.1)

    fun x(wanted: Int): Int = wanted.coerceIn(0, (screen.width - size).coerceAtLeast(0))

    fun y(wanted: Int): Int = wanted.coerceIn(screen.top, (screen.height - screen.bottom - size).coerceAtLeast(screen.top))

    fun zone(x: Int, y: Int): ReplyBubbleRules.Zone? {
        for (i in zones.indices) {
            val dx = (x + size / 2 - centres[i * 2]).toDouble()
            val dy = (y + size / 2 - centres[i * 2 + 1]).toDouble()
            if (dx * dx + dy * dy <= reach) return zones[i]
        }
        return null
    }

    companion object {
        const val FLICK_MS = 300L
        private const val FLICK_SIZES = 0.6f
        private const val FLICK_SPEED = 6f
        private const val CATCH_UP_SIZES = 1.5f

        fun starts(dx: Float, dy: Float, slop: Int): Boolean = hypot(dx, dy) > slop

        fun flicked(dx: Float, dy: Float, tookMs: Long, speedX: Float, size: Int): Boolean =
            tookMs <= FLICK_MS && abs(dx) > size * FLICK_SIZES && abs(dx) > abs(dy) * 1.5f && (if (dx < 0) -speedX else speedX) > size * FLICK_SPEED

        fun gapLeft(travel: Float, size: Int): Float = (1f - travel / (size * CATCH_UP_SIZES)).coerceIn(0f, 1f)

        fun ends(on: Boolean, locked: Boolean, blocked: Boolean, screenUsable: Boolean): Boolean = !on || locked || blocked || !screenUsable
    }
}
