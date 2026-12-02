package app.olauncher.helper

/**
 * Spoken words written out by speech recognition, and the checks on what Claude sends back. A spoken
 * note goes in as it was heard ([raw]); it's only rewritten when Clean up is asked for ([AiTidy]).
 */
object Transcript {

    private val SPACES = Regex("[ \\t]+")

    /**
     * [segments], each a stretch of speech between pauses as the recogniser wrote it, joined into one
     * paragraph with the words as they were; empty if nothing was heard
     */
    fun raw(segments: List<String>): String =
        segments.map { it.replace('\n', ' ').replace(SPACES, " ").trim() }
            .filter { segment -> segment.any { it.isLetterOrDigit() } }
            .joinToString(" ")

    private val WORD = Regex("[\\p{L}\\p{N}']+")

    fun wordCount(text: String) = WORD.findAll(text).count()

    /** Whether [summary] is short enough to be one */
    fun acceptSummary(summary: String): Boolean = wordCount(summary) in 1..SUMMARY_WORDS

    /** The longest summary kept: about three lines of the Journal list */
    const val SUMMARY_WORDS = 30

    /**
     * Whether [cleaned], Claude's clean-up of [note], can stand in for it: shorter by the rambling and
     * filler that went (which in a mumbled note can be a lot), but not summarised away to a fraction of
     * it, nor padded out with things that weren't said
     */
    fun acceptCleanUp(note: String, cleaned: String?): Boolean {
        if (cleaned.isNullOrBlank()) return false
        val before = wordCount(note)
        val after = wordCount(cleaned)
        if (before == 0 || after == 0) return false
        return after >= before * 0.45 && after <= before * 1.2 + 10
    }
}
