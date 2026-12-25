package app.olauncher.t3

object T3Quote {

    private const val MAX = 200

    fun into(box: String, message: String): String {
        val line = message.trim().replace(Regex("\\s+"), " ")
        if (line.isEmpty()) return box
        val cut = if (line.length <= MAX) line else {
            val end = if (line[MAX - 1].isHighSurrogate()) MAX - 1 else MAX
            line.substring(0, end).trimEnd() + "…"
        }
        val before = box.trimEnd()
        return (if (before.isEmpty()) "" else before + "\n\n") + "> " + cut + "\n\n"
    }
}
