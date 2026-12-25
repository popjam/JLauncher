package app.olauncher.helper

import org.json.JSONObject
import java.time.LocalDate

internal object DayJson {

    fun of(text: String, date: LocalDate): JSONObject? =
        span(text, date.toString())?.let { runCatching { JSONObject(text.substring(it.first, it.last + 1)) }.getOrNull() }

    private fun span(text: String, key: String): IntRange? {
        val quoted = "\"$key\""
        var at = text.indexOf(quoted)
        while (at >= 0) {
            var next = skipSpace(text, at + quoted.length)
            if ((at == 0 || text[at - 1] != '\\') && text.getOrNull(next) == ':') {
                next = skipSpace(text, next + 1)
                if (text.getOrNull(next) == '{') return end(text, next)?.let { next..it }
            }
            at = text.indexOf(quoted, at + quoted.length)
        }
        return null
    }

    private fun skipSpace(text: String, from: Int): Int {
        var at = from
        while (at < text.length && text[at].isWhitespace()) at++
        return at
    }

    private fun end(text: String, open: Int): Int? {
        var depth = 0
        var quoted = false
        var at = open
        while (at < text.length) {
            when (text[at]) {
                '\\' -> if (quoted) at++
                '"' -> quoted = !quoted
                '{' -> if (!quoted) depth++
                '}' -> if (!quoted && --depth == 0) return at
            }
            at++
        }
        return null
    }
}
