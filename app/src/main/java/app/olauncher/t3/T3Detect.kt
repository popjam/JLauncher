package app.olauncher.t3

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Phone numbers, addresses and dates in a reply's prose (pa9): underlined like links; tap = dial, Maps, add to calendar.
 * Only in prose: never inside code, links or pictures, and never in path-like tokens (`src/a.kt:42`, `#L42`, `log-2026-12-19.txt`).
 * The phone's TextClassifier finds them on API 28+; these careful patterns find them too (and alone on 26–27), and [allowed]
 * checks both. Pure, so it can be tested.
 */
object T3Detect {

    enum class Type { PHONE, ADDRESS, DATE }

    data class Found(val start: Int, val end: Int, val type: Type) {
        fun text(of: String) = of.substring(start, end)
    }

    private const val MONTHS = "January|February|March|April|May|June|July|August|September|October|November|December|" +
        "Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sept|Sep|Oct|Nov|Dec"
    private const val DAYS = "Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday|Mon|Tues|Tue|Wed|Thurs|Thu|Fri|Sat|Sun"
    /** A time needs its minutes or am/pm: "23 Dec, 3 items" has none */
    private const val TIME = "(?:,?\\s+(?:at\\s+)?(\\d{1,2})(?=[:.]\\d{2}|\\s*(?:am|pm|AM|PM)\\b)(?:[:.](\\d{2}))?\\s*(am|pm|AM|PM)?)?"

    /** 23 Dec / Tuesday 23 December 2026, 9:00 */
    private val DAY_MONTH = Regex("\\b(?:($DAYS),?\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+($MONTHS)\\b\\.?(?:,?\\s+(\\d{4}))?$TIME")

    /** Dec 23 / Tuesday, December 23rd 2026 at 9am */
    private val MONTH_DAY = Regex("\\b(?:($DAYS),?\\s+)?($MONTHS)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b(?:,?\\s+(\\d{4}))?$TIME")

    /** Tuesday at 9am / Friday 14:30 (a time is needed: a bare day name is too loose) */
    private val DAY_TIME = Regex("\\b($DAYS)\\s+(?:at\\s+)?(\\d{1,2})(?=[:.]\\d{2}|\\s*(?:am|pm|AM|PM)\\b)(?:[:.](\\d{2}))?\\s*(am|pm|AM|PM)?\\b")

    /** 2026-12-23 */
    private val ISO = Regex("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b")

    /** +44 113 496 0000, 0113 496 0000, (02) 9876 5432, 555-123-4567 */
    private val PHONE = Regex("(?<![\\w+])(\\+\\d{1,3}[ -]?)?(\\(\\d{1,5}\\)[ -]?)?\\d{2,5}(?:[ -]\\d{2,5}){1,4}\\b")

    private const val STREETS = "Road|Rd|Street|St|Avenue|Ave|Lane|Ln|Drive|Dr|Way|Place|Pl|Close|Court|Ct|Crescent|Cres|" +
        "Terrace|Tce|Boulevard|Blvd|Parade|Pde|Highway|Hwy|Square|Sq|Grove|Gardens|Row|Walk|Hill|Mews"

    /** 123 Kirkstall Road, Leeds LS3 1JL / 12 King St, Newtown NSW 2042 */
    private val ADDRESS = Regex(
        "\\b\\d{1,5}[A-Za-z]?\\s+(?:[A-Z][a-z'’]+\\s+){1,4}(?:$STREETS)\\b\\.?" +
            "(?:,?\\s+(?:[A-Z][a-z]+)(?:\\s+[A-Z][a-z]+){0,2})?" +
            "(?:,?\\s+(?:[A-Z]{1,2}\\d[A-Z\\d]?\\s?\\d[A-Z]{2}|(?:[A-Z]{2,3}\\s+)?\\d{4,5}))?"
    )

    /** What the patterns find in [text], left to right, without overlaps (an address beats a number inside it) */
    fun find(text: String): List<Found> {
        val all = ArrayList<Found>()
        ADDRESS.findAll(text).forEach { all += Found(it.range.first, it.range.last + 1, Type.ADDRESS) }
        for (r in listOf(DAY_MONTH, MONTH_DAY, ISO, DAY_TIME)) r.findAll(text).forEach { m ->
            val end = trimEnd(text, m.range.first, m.range.last + 1)
            all += Found(m.range.first, end, Type.DATE)
        }
        PHONE.findAll(text).forEach { m ->
            if (isPhone(m.value)) all += Found(m.range.first, m.range.last + 1, Type.PHONE)
        }
        return merge(all.filter { allowed(text, it) })
    }

    private fun trimEnd(text: String, start: Int, end: Int): Int {
        var e = end
        while (e > start && (text[e - 1].isWhitespace() || text[e - 1] == ',')) e--
        return e
    }

    /** Longest first, then left to right; overlaps dropped */
    fun merge(found: List<Found>): List<Found> {
        val out = ArrayList<Found>()
        for (f in found.sortedWith(compareBy({ -(it.end - it.start) }, { it.start }))) {
            if (out.none { it.start < f.end && f.start < it.end }) out += f
        }
        return out.sortedBy { it.start }
    }

    private fun isPhone(s: String): Boolean {
        val digits = s.count { it.isDigit() }
        if (digits !in 8..15) return false
        val t = s.trim()
        // An international number, a trunk prefix or an area code in brackets; else the North American 3-3-4 shape
        if (t.startsWith("+") || t.startsWith("0") || t.startsWith("(")) return true
        return Regex("^\\d{3}[ -]\\d{3}[ -]\\d{4}$").matches(t)
    }

    /**
     * Whether a find at [f] in [text] is in prose: not in a path-like token (a slash, backslash, underscore, `=`, `#`, `@` or a
     * file extension touching it, a `:42` line number after it) and not glued to letters or digits
     */
    fun allowed(text: String, f: Found): Boolean {
        if (f.start < 0 || f.end > text.length || f.end <= f.start) return false
        val before = text.getOrNull(f.start - 1)
        val after = text.getOrNull(f.end)
        val glue = setOf('/', '\\', '_', '=', '#', '@', '-', '.', ':', '`', '$', '~')
        if (before != null && (before.isLetterOrDigit() || before in glue)) return false
        if (after != null && (after.isLetterOrDigit() || after == '/' || after == '\\' || after == '_' || after == '=' || after == '`')) return false
        // "…19.txt", "…:42" and "-v2" carry on the token
        if (after == '.' && text.getOrNull(f.end + 1)?.isLetterOrDigit() == true) return false
        if (after == ':' && text.getOrNull(f.end + 1)?.isDigit() == true) return false
        if (after == '-' && text.getOrNull(f.end + 1)?.isLetterOrDigit() == true) return false
        // The whole whitespace-separated token mustn't look like a path or an address on the web
        val tokenStart = text.lastIndexOfAny(charArrayOf(' ', '\n', '\t'), f.start - 1).let { if (it < 0) 0 else it + 1 }
        val tokenEnd = text.indexOfAny(charArrayOf(' ', '\n', '\t'), f.end).let { if (it < 0) text.length else it }
        val token = text.substring(tokenStart, maxOf(tokenStart, minOf(tokenEnd, text.length)))
        if (f.type != Type.ADDRESS && (token.contains('/') || token.contains('\\') || token.contains("://"))) return false
        return true
    }

    /** Whether [f] overlaps any of [ranges] (code, links, pictures: their text is never detected) */
    fun overlaps(f: Found, ranges: List<IntRange>): Boolean = ranges.any { f.start <= it.last && it.first < f.end }

    // --- Dates for the calendar ---

    /** When a date find means: its start (with the time, else the whole day) */
    data class When(val start: ZonedDateTime, val allDay: Boolean)

    /**
     * What date [text] means, said in a reply sent at [sent]: a date without a year is this year's, or next year's when this
     * year's was over a month before [sent] ("3 Jan" said on 19 Dec is next January); a day name with a time is the next such
     * day from [sent] (that day itself counts). Null when it can't be read.
     */
    fun dateOf(text: String, sent: ZonedDateTime): When? {
        val t = text.trim()
        val zone = sent.zone
        fun at(date: LocalDate, hour: String?, minute: String?, ampm: String?): When? {
            val h = hour?.toIntOrNull()
            if (h == null) return When(date.atStartOfDay(zone), true)
            var hh = h
            val pm = ampm?.lowercase(Locale.ROOT)
            if (pm == "pm" && hh < 12) hh += 12
            if (pm == "am" && hh == 12) hh = 0
            val mm = minute?.toIntOrNull() ?: 0
            if (hh !in 0..23 || mm !in 0..59) return null
            return When(ZonedDateTime.of(LocalDateTime.of(date, LocalTime.of(hh, mm)), zone), false)
        }
        fun yearless(month: Int, day: Int, year: String?): LocalDate? = runCatching {
            year?.toIntOrNull()?.let { return@runCatching LocalDate.of(it, month, day) }
            val base = sent.toLocalDate()
            val thisYear = LocalDate.of(base.year, month, day)
            if (thisYear.isBefore(base.minusDays(31))) LocalDate.of(base.year + 1, month, day) else thisYear
        }.getOrNull()

        DAY_MONTH.matchEntire(t)?.let { m ->
            val g = m.groupValues
            val month = monthOf(g[3]) ?: return null
            val date = yearless(month, g[2].toInt(), g[4].ifEmpty { null }) ?: return null
            return at(date, g[5].ifEmpty { null }, g[6].ifEmpty { null }, g[7].ifEmpty { null })
        }
        MONTH_DAY.matchEntire(t)?.let { m ->
            val g = m.groupValues
            val month = monthOf(g[2]) ?: return null
            val date = yearless(month, g[3].toInt(), g[4].ifEmpty { null }) ?: return null
            return at(date, g[5].ifEmpty { null }, g[6].ifEmpty { null }, g[7].ifEmpty { null })
        }
        ISO.matchEntire(t)?.let { m ->
            val date = runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull() ?: return null
            return When(date.atStartOfDay(zone), true)
        }
        DAY_TIME.matchEntire(t)?.let { m ->
            val g = m.groupValues
            val day = dayOf(g[1]) ?: return null
            var date = sent.toLocalDate()
            while (date.dayOfWeek != day) date = date.plusDays(1)
            return at(date, g[2], g[3].ifEmpty { null }, g[4].ifEmpty { null })
        }
        return null
    }

    fun monthOf(name: String): Int? {
        val n = name.lowercase(Locale.ROOT).take(3)
        return listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").indexOf(n).takeIf { it >= 0 }?.plus(1)
    }

    fun dayOf(name: String): DayOfWeek? {
        val n = name.lowercase(Locale.ROOT).take(3)
        return DayOfWeek.values().firstOrNull { it.name.lowercase(Locale.ROOT).startsWith(n) }
    }

    /** The reply's time from the inbox's ISO `at`, else now */
    fun sentAt(iso: String?, zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime =
        runCatching { java.time.Instant.parse(iso).atZone(zone) }.getOrNull() ?: ZonedDateTime.now(zone)

    /** The digits to dial: a leading + and the digits */
    fun dialable(text: String): String = text.trim().let { t -> (if (t.startsWith("+")) "+" else "") + t.filter { it.isDigit() } }
}
