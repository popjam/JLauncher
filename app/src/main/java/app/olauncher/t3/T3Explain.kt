package app.olauncher.t3

object T3Explain {
    sealed class Part {
        abstract val text: String
        data class Plain(override val text: String) : Part()
        data class Term(override val text: String, val explanation: T3Explanation) : Part()
    }

    private fun isWordChar(text: String, i: Int): Boolean {
        if (i < 0 || i >= text.length) return false
        val c = text[i]
        return c.isLetter() || c.isDigit() || c == '_'
    }

    fun split(text: String, explanations: List<T3Explanation>): List<Part> {
        if (explanations.isEmpty() || text.isEmpty()) return listOf(Part.Plain(text)).filter { it.text.isNotEmpty() }
        val terms = explanations.filter { it.term.isNotEmpty() }.sortedByDescending { it.term.length }
        val parts = mutableListOf<Part>()
        var plainStart = 0
        var at = 0
        while (at < text.length) {
            val found = terms.firstOrNull { e ->
                val len = e.term.length
                text.regionMatches(at, e.term, 0, len, ignoreCase = true) &&
                    !isWordChar(text, at - 1) && !isWordChar(text, at + len)
            }
            if (found == null) {
                at++
                continue
            }
            if (at > plainStart) parts += Part.Plain(text.substring(plainStart, at))
            parts += Part.Term(text.substring(at, at + found.term.length), found)
            at += found.term.length
            plainStart = at
        }
        if (plainStart < text.length) parts += Part.Plain(text.substring(plainStart))
        return parts
    }
}
