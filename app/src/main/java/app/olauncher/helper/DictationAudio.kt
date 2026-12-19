package app.olauncher.helper

/**
 * Pure rules for writing a recording out ([VoiceNotes]): which stretches of sound are fed to the
 * recogniser (long pauses shortened, quiet speech kept), which language it listens for, and the
 * names it's told to expect.
 */
object DictationAudio {

    /** Pauses are cut down to this many chunks (a tenth of a second each): enough to still end a sentence there */
    const val KEPT_PAUSE_CHUNKS = 15

    /** Quiet kept before sound starts again, so soft starts of words aren't cut */
    const val LEAD_IN_CHUNKS = 3

    /** The quiet level is never set below or above these (of 32768) */
    const val QUIET_MIN = 120
    const val QUIET_MAX = 600

    /**
     * The level under which a chunk counts as quiet in this recording: twice its background noise (the
     * level 15% of chunks are under), so a soft voice in a quiet room still counts as sound
     */
    fun quietLevel(peaks: IntArray): Int {
        if (peaks.isEmpty()) return QUIET_MIN
        val sorted = peaks.sorted()
        val floor = sorted[(sorted.size * 15 / 100).coerceAtMost(sorted.size - 1)]
        return (floor * 2).coerceIn(QUIET_MIN, QUIET_MAX)
    }

    /**
     * Which chunks, by their [peaks], are fed in: every one with sound, the first [keptPause] of each
     * quiet stretch, and the last [leadIn] quiet chunks before sound starts again
     */
    fun kept(peaks: IntArray, quiet: Int = quietLevel(peaks), keptPause: Int = KEPT_PAUSE_CHUNKS, leadIn: Int = LEAD_IN_CHUNKS): BooleanArray {
        val keep = BooleanArray(peaks.size)
        var quietRun = 0
        for (i in peaks.indices) {
            if (peaks[i] >= quiet) {
                quietRun = 0
                keep[i] = true
                for (j in maxOf(0, i - leadIn) until i) keep[j] = true
            } else {
                quietRun++
                keep[i] = quietRun <= keptPause
            }
        }
        return keep
    }

    /** Dictation language choices: the phone's own (null), then these */
    val LANGUAGES = listOf("en-AU", "en-GB", "en-US")

    /** The language tag to listen for: [choice] if it's one of [LANGUAGES], else the phone's [deviceTag] */
    fun languageTag(choice: String?, deviceTag: String): String = choice?.takeIf { it in LANGUAGES } ?: deviceTag

    /** One way of writing a recording out: which recogniser, the language it listens for, and whether it punctuates */
    data class Attempt(val onDevice: Boolean, val language: String, val formatted: Boolean)

    /**
     * The ways to try, best first. The on-device recogniser comes first (Google's punctuates and gets every
     * word; the default service mixes in the online one, which drops formatting and can lose a phrase). When
     * a [chosen] language is set, the on-device one tries it, then the [phone]'s language (in case the chosen
     * language's offline pack isn't on the phone yet), before the default service tries the chosen one. Each is
     * asked to punctuate, then not, since a recogniser that can't may fail outright.
     */
    fun attempts(chosen: String?, phone: String, onDevice: Boolean, default: Boolean): List<Attempt> {
        val language = languageTag(chosen, phone)
        val onDeviceLanguages = listOf(language, phone).distinct()
        return buildList {
            if (onDevice) onDeviceLanguages.forEach { add(Attempt(true, it, true)); add(Attempt(true, it, false)) }
            if (default) { add(Attempt(false, language, true)); add(Attempt(false, language, false)) }
        }
    }

    /** Most names passed to the recogniser */
    const val MAX_NAMES = 100

    /**
     * Names the recogniser should expect, in [names]' order (most wanted first): trimmed, only those with a
     * letter and of a sayable length, each once (ignoring case), at most [max]
     */
    fun expectedNames(names: List<String>, max: Int = MAX_NAMES): List<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for (raw in names) {
            val name = raw.replace(Regex("\\s+"), " ").trim()
            if (name.length !in 2..40 || name.none { it.isLetter() }) continue
            if (!seen.add(name.lowercase())) continue
            out += name
            if (out.size == max) break
        }
        return out
    }
}
