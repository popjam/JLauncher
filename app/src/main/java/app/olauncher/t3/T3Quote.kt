package app.olauncher.t3

object T3Quote {

    private const val MAX = 200
    private const val MARK = "> "

    fun of(message: String): String {
        val own = split(message).let { (_, text) -> text.ifBlank { message } }
        val line = T3Markdown.oneLine(own)
        if (line.length <= MAX) return line
        val end = if (line[MAX - 1].isHighSurrogate()) MAX - 1 else MAX
        return line.substring(0, end).trimEnd() + "…"
    }

    fun sent(quote: String, text: String): String = when {
        quote.isBlank() -> text.trim()
        text.isBlank() -> MARK + quote
        else -> MARK + quote + "\n\n" + text.trim()
    }

    fun split(sent: String): Pair<String, String> {
        val text = sent.trim()
        val line = text.substringBefore('\n')
        val rest = text.substring(line.length)
        if (!line.startsWith(MARK) || rest.isNotEmpty() && !rest.startsWith("\n\n")) return "" to sent
        return line.removePrefix(MARK).trim() to rest.trim()
    }

    fun again(draft: T3Draft, sent: String): T3Draft {
        val (quote, text) = split(sent)
        return if (quote.isEmpty() || draft.quote.isNotEmpty() && draft.quote != quote) draft.copy(text = T3VoiceSend.join(draft.text, sent))
        else draft.copy(quote = quote, text = T3VoiceSend.join(draft.text, text))
    }
}
