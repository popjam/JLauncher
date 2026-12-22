package app.olauncher.helper

object LiveRules {

    const val PAUSE_CHUNKS = 20
    const val SPEEDUP_PERCENT = 125
    const val TRIES = 2
    const val BUSY_TRIES = 10
    private const val FINISH_MS = 10_000L
    private const val MOST_MS = 30_000L
    private const val RECENT_CHUNKS = 600
    private const val QUIET_MOST = 400
    private const val SILENT_CHUNKS = 5
    private const val JUDGED_CHUNKS = 40
    private const val CHUNKS_PER_WORD_AT_MOST = 20

    class Level {
        private val recent = ArrayDeque<Int>()

        fun isSound(peak: Int): Boolean {
            recent.addLast(peak)
            if (recent.size > RECENT_CHUNKS) recent.removeFirst()
            val floor = recent.sorted()[recent.size * 5 / 100]
            return peak >= (floor * 5 / 2).coerceIn(DictationAudio.QUIET_MIN, QUIET_MOST)
        }
    }

    class Stretch {
        private var quietRun = 0

        var sound = 0
            private set

        val over get() = sound > 0 && quietRun >= PAUSE_CHUNKS

        fun next(isSound: Boolean) {
            if (isSound) {
                quietRun = 0
                sound++
            } else quietRun++
        }
    }

    class Words {
        private val kept = mutableListOf<String>()
        private val now = mutableListOf<String>()
        private var half = ""

        val segments: List<String> get() = kept.toList()

        val heardNow: List<String> get() = now.toList()

        fun segment(text: String?) {
            text?.takeIf { it.isNotBlank() }?.let { now += it }
            half = ""
        }

        fun result(text: String?) {
            val said = plain(text.orEmpty())
            if (said.isEmpty()) return
            if (now.isEmpty() || !plain(now.joinToString(" ")).endsWith(said)) segment(text) else half = ""
        }

        fun partial(text: String?) { if (!text.isNullOrBlank()) half = text }

        val unsettled: Boolean get() {
            val left = plain(half)
            return left.isNotEmpty() && !plain(now.joinToString(" ")).endsWith(left)
        }

        val shown: String get() {
            val done = Transcript.raw(kept)
            val settled = Transcript.raw(now)
            val hearing = Transcript.raw(listOf(half))
            val current = when {
                !unsettled -> settled
                settled.isEmpty() || plain(hearing).startsWith(plain(settled)) -> hearing
                else -> "$settled $hearing"
            }
            return listOf(done, current).filter { it.isNotEmpty() }.joinToString(" ")
        }

        fun keep() {
            kept += now
            drop()
        }

        fun drop() {
            now.clear()
            half = ""
        }

        private fun plain(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
    }

    fun finishMs(backlogMs: Long, recordedMs: Long, answered: Boolean): Long =
        FINISH_MS + backlogMs.coerceIn(0L, MOST_MS) + if (answered) 0L else recordedMs.coerceIn(0L, MOST_MS)

    fun believable(words: Int, soundChunks: Int): Boolean = when {
        words == 0 -> soundChunks < SILENT_CHUNKS
        soundChunks < JUDGED_CHUNKS -> true
        else -> words * CHUNKS_PER_WORD_AT_MOST >= soundChunks
    }
}
