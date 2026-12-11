package app.olauncher.tama

/**
 * Tama's host rules that need no phone or native code (tested in `TamaRulesTest`): which hint the Play
 * row shows, which saved pet is newer, and where the next save goes.
 */
object TamaRules {

    /** The Play row's hint, the first that applies; [STAGE]: nothing needed, the life stage's name */
    enum class Hint { ENDED, SICK, DIRTY, HUNGRY, UNHAPPY, TIRED, SLEEPING, PAUSED, EGG, STAGE }

    // The core's Attention bits (core/care.h); the four needs' neglect timers are in this order too
    const val HUNGRY = 1
    const val UNHAPPY = 2
    const val TIRED = 4
    const val DIRTY = 8
    const val SICK = 16
    const val SLEEPING = 32

    /** The needs in the order a tie between their neglect timers is broken */
    private val NEEDS = listOf(DIRTY to Hint.DIRTY, HUNGRY to Hint.HUNGRY, UNHAPPY to Hint.UNHAPPY, TIRED to Hint.TIRED)

    /**
     * The hint for a pet's [info] (TamaNative's INFO_ fields): life ended, sick, the most neglected of
     * dirty / hungry / unhappy / tired, sleeping, paused, egg, else the life stage
     */
    fun hint(info: DoubleArray): Hint {
        val attention = info[TamaNative.INFO_ATTENTION].toInt()
        if (info[TamaNative.INFO_ENDED] != 0.0) return Hint.ENDED
        if (attention and SICK != 0) return Hint.SICK
        var best: Hint? = null
        var most = -1.0
        for ((bit, hint) in NEEDS) {
            if (attention and bit == 0) continue
            val neglect = info[TamaNative.INFO_NEGLECT + Integer.numberOfTrailingZeros(bit)]
            if (neglect > most) {
                most = neglect
                best = hint
            }
        }
        if (best != null) return best
        if (attention and SLEEPING != 0) return Hint.SLEEPING
        if (info[TamaNative.INFO_PAUSED] != 0.0) return Hint.PAUSED
        if (info[TamaNative.INFO_STAGE] == 0.0) return Hint.EGG
        return Hint.STAGE
    }

    /** A core name ("BABY", "ENERGY") as the app writes its labels ("Baby", "Energy") */
    fun label(name: String): String =
        name.lowercase(java.util.Locale.ROOT).replaceFirstChar { it.titlecase(java.util.Locale.ROOT) }

    /** A save's place in time: its timestamp (ms) and its sequence number */
    data class Stamp(val timestampMs: Long, val sequence: Long) : Comparable<Stamp> {
        override fun compareTo(other: Stamp) = compareValuesBy(this, other, { it.timestampMs }, { it.sequence })
    }

    /** The newer of two pets (a restore keeps it): the later save, by timestamp then sequence; [a] on a tie */
    fun newer(a: Stamp?, b: Stamp?): Stamp? = when {
        a == null -> b
        b == null -> a
        b > a -> b
        else -> a
    }

    /** The slot a save with [sequence] goes in, as the desktop does: odd sequences in A, even in B */
    fun slot(sequence: Long): Int = if (sequence % 2 == 1L) 0 else 1

    /**
     * The sequence for a pet that replaces the live one (reset, import): above the live pet's [current], the
     * newest readable save on disk ([onDisk]) and an [imported] save's, so no older slot wins on the next load
     */
    fun nextSequence(current: Long, onDisk: Long?, imported: Long?): Long =
        maxOf(current, onDisk ?: 0L, imported ?: 0L) + 1

}
