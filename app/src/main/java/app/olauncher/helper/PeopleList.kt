package app.olauncher.helper

import java.time.LocalDate

/**
 * The people of the People list and their pages, from [People]'s days: each person is a name as
 * [People.nameKey] reads it (so "Mum" on WhatsApp and "mum" in the call log are one person), with the
 * messages they sent and the calls with them each day. Pure, for tests.
 */
object PeopleList {

    /** One day's contact with someone: messages from them, calls answered or made, and time talking */
    class Contact(val messages: Int, val calls: Int, val talkMs: Long) {
        val total get() = messages + calls
        operator fun plus(o: Contact) = Contact(messages + o.messages, calls + o.calls, talkMs + o.talkMs)
    }

    /**
     * A person on the list: their [key], [name] as written most, the [last] day in touch, how many
     * contacts (messages and calls) in the last [RECENT_DAYS] days ([recent]), and whether they're a
     * [saved] contact (named in the call log rather than a number)
     */
    class Person(val key: String, val name: String, val last: LocalDate, val recent: Int, val saved: Boolean)

    /** Each person's contact by day, by their key */
    fun byPerson(days: Map<LocalDate, People.Day>): Map<String, Map<LocalDate, Contact>> {
        val out = HashMap<String, HashMap<LocalDate, Contact>>()
        fun add(name: String, date: LocalDate, c: Contact) {
            val key = People.nameKey(name)
            if (key.isEmpty()) return
            val person = out.getOrPut(key) { HashMap() }
            person[date] = person[date]?.plus(c) ?: c
        }
        days.forEach { (date, day) ->
            day.from.forEach { (name, n) -> if (n > 0) add(name, date, Contact(n, 0, 0L)) }
            val callNames = day.callsWith.keys + day.talkedWith.keys
            callNames.forEach { name -> add(name, date, Contact(0, day.callsWith[name] ?: 1, day.talkedWith[name] ?: 0L)) }
        }
        return out
    }

    /** Each person's name, by key: the spelling seen most (messages and calls) */
    fun names(days: Map<LocalDate, People.Day>): Map<String, String> {
        val counts = HashMap<String, HashMap<String, Int>>()
        days.values.forEach { day ->
            day.from.forEach { (name, n) -> counts.getOrPut(People.nameKey(name)) { HashMap() }.merge(name.trim(), n, Int::plus) }
            (day.callsWith.keys + day.talkedWith.keys).forEach { name ->
                counts.getOrPut(People.nameKey(name)) { HashMap() }.merge(name.trim(), day.callsWith[name] ?: 1, Int::plus)
            }
        }
        return counts.filterKeys { it.isNotEmpty() }.mapValues { (_, spellings) ->
            spellings.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first().key
        }
    }

    /** Whether [name] is a phone number (an unsaved caller) rather than a name */
    fun isNumber(name: String) = name.none { it.isLetter() }

    /**
     * The people listed: anyone with at least [MIN_RECENT] contacts in the last [RECENT_DAYS] days
     * before [today], or a saved contact (named in the call log); one-off senders are left out. Most
     * recently in touch first, then most contacts, then by name.
     */
    fun people(days: Map<LocalDate, People.Day>, today: LocalDate): List<Person> {
        val names = names(days)
        val saved = days.values.flatMap { it.callsWith.keys + it.talkedWith.keys }.filter { !isNumber(it) }.map(People::nameKey).toSet()
        val since = today.minusDays(RECENT_DAYS.toLong() - 1)
        return byPerson(days).mapNotNull { (key, byDay) ->
            val active = byDay.filterValues { it.total > 0 }
            val last = active.keys.maxOrNull() ?: return@mapNotNull null
            val recent = active.filterKeys { it in since..today }.values.sumOf { it.total }
            val isSaved = key in saved
            if (recent < MIN_RECENT && !isSaved) return@mapNotNull null
            Person(key, names[key] ?: key, last, recent, isSaved)
        }.sortedWith(compareByDescending<Person> { it.last }.thenByDescending { it.recent }.thenBy { it.name.lowercase() })
    }

    const val RECENT_DAYS = 90
    const val MIN_RECENT = 3
}
