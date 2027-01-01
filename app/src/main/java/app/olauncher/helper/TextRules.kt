package app.olauncher.helper

object TextRules {

    const val LIST_DAYS = 14
    const val LIST_LIMIT = 20
    const val THREAD_LIMIT = 50
    const val MAX_LIMIT = 500
    const val ASK_LIFE_MS = 2 * 60_000L
    const val ANSWER_LIFE_MS = 3 * 60_000L

    class Ask(val id: String, val expiresAt: Long, val since: Long, val with: String, val limit: Int)

    class Msg(
        val thread: Long,
        val at: Long,
        val mine: Boolean,
        val from: String,
        val text: String,
        val picture: Boolean = false,
        val read: Boolean = true,
    )

    class Shown(val text: String, val hidden: Boolean)

    private val ID = Regex("[A-Za-z0-9-]{1,64}")
    private val NUMBER = Regex("""\+?[\d ()./-]+""")

    fun ask(id: String, expiresAt: Long, since: Long, with: String, limit: Int): Ask? {
        if (!ID.matches(id) || expiresAt <= 0) return null
        val name = with.trim().take(100)
        val most = if (limit > 0) limit.coerceAtMost(MAX_LIMIT) else if (name.isEmpty()) LIST_LIMIT else THREAD_LIMIT
        return Ask(id, expiresAt, since.coerceAtLeast(0), name, most)
    }

    fun expired(ask: Ask, now: Long) = now > ask.expiresAt + ASK_LIFE_MS

    fun since(ask: Ask, now: Long): Long = when {
        ask.since > 0 -> ask.since
        ask.with.isEmpty() -> now - LIST_DAYS * NotificationRules.DAY_MS
        else -> 0L
    }

    fun numberKey(address: String): String {
        val trimmed = address.trim()
        if (!NUMBER.matches(trimmed)) return trimmed.lowercase()
        val digits = trimmed.filter { it.isDigit() }
        return if (digits.length >= 9) digits.takeLast(9) else digits
    }

    fun matches(query: String, people: Collection<String>, names: Map<String, String>): Boolean {
        val q = query.trim()
        if (q.isEmpty() || people.isEmpty()) return false
        if (NUMBER.matches(q) && q.count { it.isDigit() } >= 3) return people.any { numberKey(it) == numberKey(q) }
        return people.any { p -> p.contains(q, true) || names[numberKey(p)]?.contains(q, true) == true }
    }

    fun pick(query: String, threads: Map<Long, List<String>>, names: Map<String, String>): List<Long> {
        val found = threads.filterValues { matches(query, it, names) }
        val alone = found.filterValues { it.size == 1 }
        return (if (alone.size == 1) alone else found).keys.toList()
    }

    fun show(messages: List<Msg>): List<Shown> = NotificationRules.texts(messages.map { it.thread to (it.at to it.text) })
        .map { if (it == null) Shown("", true) else Shown(it, false) }
}
