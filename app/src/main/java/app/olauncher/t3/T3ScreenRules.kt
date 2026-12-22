package app.olauncher.t3

object T3ScreenRules {

    const val KIND = "assistant-screen"
    const val LIFE_MS = 30_000L
    const val MAX_SIDE = 1600
    const val MAX_BYTES = 2_000_000
    const val MAX_USED = 50
    val QUALITIES = listOf(85, 70, 55, 40, 25)
    private val ID = Regex("[A-Za-z0-9._-]{1,128}")

    enum class Refusal(val wire: String) {
        OFF("off"), SCREEN_OFF("screen-off"), LOCKED("locked"), LOCKDOWN("lockdown"),
        PROTECTED("protected"), PRIVATE("private"), UNAVAILABLE("unavailable"),
    }

    data class State(
        val assistantOn: Boolean,
        val picturesOn: Boolean,
        val screenOn: Boolean,
        val keyguard: Boolean,
        val lockdown: Boolean,
        val service: Boolean,
        val frontKnown: Boolean,
        val ownPage: Boolean,
        val overlay: Boolean,
        val password: Boolean,
    )

    fun refusal(s: State): Refusal? = when {
        !s.assistantOn || !s.picturesOn -> Refusal.OFF
        !s.screenOn -> Refusal.SCREEN_OFF
        s.keyguard -> Refusal.LOCKED
        s.lockdown -> Refusal.LOCKDOWN
        !s.service -> Refusal.UNAVAILABLE
        s.ownPage || s.overlay || s.password -> Refusal.PRIVATE
        !s.frontKnown -> Refusal.UNAVAILABLE
        else -> null
    }

    fun validId(id: String) = ID.matches(id) && id != "." && id != ".."

    fun fresh(sentAt: Long, now: Long) = sentAt > 0L && now - sentAt in -LIFE_MS..LIFE_MS

    fun remember(used: List<String>, id: String): List<String> = (used - id + id).takeLast(MAX_USED)

    fun size(width: Int, height: Int): Pair<Int, Int> {
        val long = maxOf(width, height)
        if (long <= MAX_SIDE) return width to height
        val scale = MAX_SIDE.toDouble() / long
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }

    fun blank(pixels: IntArray, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return true
        val edge = height * 12 / 100
        for (i in edge * width until (height - edge) * width) if (pixels[i] and 0xFFFFFF != 0) return false
        return true
    }
}
