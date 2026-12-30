package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class AssistantList(val wire: String) {
    MEMORIES("memories"), CHANGES("changes"), JOBS("jobs");

    companion object {
        fun of(wire: String?): AssistantList = entries.firstOrNull { it.wire == wire } ?: MEMORIES
    }
}

data class MemoryView(val id: String, val title: String, val heading: String, val words: String, val note: String?, val saved: String,
    val source: String? = null, val canForget: Boolean = true, val most: Int = AssistantListsRules.WORDS_MAX,
    val ends: String? = null, val ended: Boolean = false, val related: List<RelatedMemory> = emptyList()) {
    val isPage get() = id == AssistantListsRules.PAGE_ID

    fun over(now: LocalMoment): Boolean = ended || ends != null && AssistantListsRules.hasEnded(ends, now)
}

data class RelatedMemory(val id: String, val title: String)

data class PageSection(val heading: String, val text: String)

data class ChangeView(val id: String, val title: String, val before: String, val now: String, val at: String, val undo: Boolean, val undone: Boolean)

data class JobTimes(val times: List<String>?, val days: List<String>?, val date: String?)

data class JobView(
    val id: String,
    val title: String,
    val words: String,
    val note: String?,
    val section: String,
    val short: String,
    val whenText: String,
    val last: String?,
    val failed: String?,
    val next: String?,
    val paused: Boolean,
    val canPause: Boolean,
    val canRemove: Boolean,
    val edit: JobTimes,
)

data class AssistantListsData(val stamp: String, val memories: List<MemoryView>, val changes: List<ChangeView>, val jobs: List<JobView>)

sealed class AssistantListsAnswer {
    object Unchanged : AssistantListsAnswer()
    class Full(val data: AssistantListsData) : AssistantListsAnswer()
}

data class LocalMoment(val day: String, val time: String)

data class ListGroup<T>(val heading: String, val items: List<T>)

object AssistantListsRules {

    val PLAN_DAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    val SECTION_NAMES = mapOf("day" to "Every day", "week" to "Every week", "dates" to "On set days", "once" to "Once", "always" to "Always")
    const val TITLE_MAX = 60
    const val WORDS_MAX = 1_000
    const val PAGE_ID = "page"

    private const val ENDS = "\\d{4}-(?:0[1-9]|1[0-2])-(?:0[1-9]|[12]\\d|3[01])(?: (?:[01]\\d|2[0-3]):[0-5]\\d)?"
    private val LIST_ENDS = Regex(ENDS)
    private val PAGE_UNTIL = Regex("\\s*\\(until ($ENDS)\\)\\.?\\s*\\z")

    private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun listTime(time: String): String {
        val hour = time.take(2).toIntOrNull() ?: return time
        val minute = time.drop(3).take(2)
        val twelve = (hour % 12).let { if (it == 0) 12 else it }
        return "$twelve${if (minute == "00") "" else ":$minute"} ${if (hour < 12) "am" else "pm"}"
    }

    fun listTimes(times: List<String>): String {
        val written = times.sorted().map(::listTime)
        return written.mapIndexed { at, text ->
            if (written.getOrNull(at + 1)?.endsWith(text.takeLast(3)) == true) text.dropLast(3) else text
        }.joinToString(", ")
    }

    fun listDate(day: String, today: String): String {
        val date = date(day) ?: return day
        val year = if (day.take(4) == today.take(4)) "" else " ${day.take(4)}"
        return "${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}$year"
    }

    fun listDay(day: String, today: String): String {
        val date = date(day) ?: return day
        return "${DAY_NAMES[date.dayOfWeek.value - 1]} ${listDate(day, today)}"
    }

    fun listDayName(day: String, today: String): String {
        val from = date(today)
        val to = date(day)
        val away = if (from == null || to == null) null else ChronoUnit.DAYS.between(from, to)
        return when (away) {
            0L -> "Today"
            1L -> "Tomorrow"
            -1L -> "Yesterday"
            else -> listDay(day, today)
        }
    }

    fun hasEnded(ends: String, now: LocalMoment): Boolean =
        if (ends.length > 10) ends <= "${now.day} ${now.time}" else ends < now.day

    fun isRealEnd(ends: String): Boolean = LIST_ENDS.matches(ends) && date(ends.take(10)) != null

    fun lineEnds(line: String): String? = PAGE_UNTIL.find(line)?.groupValues?.get(1)?.takeIf(::isRealEnd)

    fun endsText(ends: String, today: String): String =
        if (ends.length > 10) "${listDay(ends.take(10), today)}, ${listTime(ends.drop(11))}" else listDay(ends, today)

    fun pageLineShown(line: String, now: LocalMoment): String {
        val ends = lineEnds(line) ?: return line
        return "${line.replace(PAGE_UNTIL, "")} (${if (hasEnded(ends, now)) "ended" else "until"} ${endsText(ends, now.day)})"
    }

    fun listMoment(at: LocalMoment, today: String): String = "${listDayName(at.day, today)}, ${listTime(at.time)}"

    fun listChanged(at: LocalMoment, today: String): String = "${listDay(at.day, today)}, ${listTime(at.time)}"

    fun changeHeading(day: String, today: String): String = if (day == today) "Today" else listDay(day, today)

    private fun date(day: String): LocalDate? = runCatching { LocalDate.parse(day) }.getOrNull()

    fun local(iso: String?, zone: ZoneId = ZoneId.systemDefault()): LocalMoment? {
        val at = runCatching { Instant.parse(iso).atZone(zone) }.getOrNull() ?: return null
        return LocalMoment(at.toLocalDate().toString(), "%02d:%02d".format(java.util.Locale.ROOT, at.hour, at.minute))
    }

    fun now(zone: ZoneId = ZoneId.systemDefault()): LocalMoment = local(Instant.now().toString(), zone)!!

    private val GLUED = Regex("(\\d) (?=(am|pm|${MONTHS.joinToString("|")})\\b)")

    fun unbroken(moment: String): String = moment.split(", ").joinToString(", ") { it.replace(' ', '\u00A0') }

    fun unbrokenTimes(words: String): String = words.replace(GLUED, "$1\u00A0")

    fun sections(words: String): List<PageSection> = words.split(Regex("^# ", RegexOption.MULTILINE)).mapNotNull { block ->
        val lines = block.split("\n")
        val heading = lines.first().trim()
        if (heading.isEmpty()) null else PageSection(heading, lines.drop(1).joinToString("\n").trim())
    }

    fun memoryGroups(memories: List<MemoryView>): List<ListGroup<MemoryView>> =
        memories.groupBy { it.heading }.map { ListGroup(it.key, it.value) }

    fun changeGroups(changes: List<ChangeView>, today: String, zone: ZoneId = ZoneId.systemDefault()): List<ListGroup<ChangeView>> =
        changes.groupBy { local(it.at, zone)?.let { at -> changeHeading(at.day, today) }.orEmpty() }.map { ListGroup(it.key, it.value) }

    fun jobGroups(jobs: List<JobView>): List<ListGroup<JobView>> =
        jobs.groupBy { it.section }.map { ListGroup(SECTION_NAMES[it.key] ?: it.key, it.value) }

    fun <T> matching(groups: List<ListGroup<T>>, query: String, text: (T) -> String): List<ListGroup<T>> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return groups
        return groups.mapNotNull { group ->
            val kept = group.items.filter { item -> text(item).lowercase().let { hay -> words.all { it in hay } } }
            if (kept.isEmpty()) null else ListGroup(group.heading, kept)
        }
    }

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    private fun JSONObject.strings(name: String): List<String>? = optJSONArray(name)?.let { a -> (0 until a.length()).map { a.optString(it) } }

    private fun <T> JSONArray.each(read: (JSONObject) -> T): List<T> = (0 until length()).mapNotNull { optJSONObject(it)?.let(read) }

    fun parse(body: String?): AssistantListsAnswer? {
        val o = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
        val stamp = o.text("stamp") ?: return null
        if (o.optBoolean("unchanged")) return AssistantListsAnswer.Unchanged
        val memories = o.optJSONArray("memories") ?: return null
        val changes = o.optJSONArray("changes") ?: return null
        val jobs = o.optJSONArray("jobs") ?: return null
        return AssistantListsAnswer.Full(AssistantListsData(
            stamp,
            memories.each { MemoryView(it.optString("id"), it.optString("title"), it.optString("heading"), it.optString("words"), it.text("note"), it.optString("saved"),
                it.text("source"), it.optJSONObject("can")?.optBoolean("forget", true) ?: true, it.optInt("most", WORDS_MAX),
                it.text("ends"), it.optBoolean("ended"),
                it.optJSONArray("related")?.each { other -> RelatedMemory(other.optString("id"), other.optString("title")) }.orEmpty()) },
            changes.each { ChangeView(it.optString("id"), it.optString("title"), it.optString("before"), it.optString("now"), it.optString("at"),
                it.optBoolean("undo"), it.optBoolean("undone")) },
            jobs.each {
                val edit = it.optJSONObject("edit") ?: JSONObject()
                JobView(it.optString("id"), it.optString("title"), it.optString("words"), it.text("note"), it.optString("section"), it.optString("short"),
                    it.optString("when"), it.text("last"), it.text("failed"), it.text("next"), it.optBoolean("paused"), it.optBoolean("canPause"),
                    it.optBoolean("canRemove"), JobTimes(edit.strings("times"), edit.strings("days"), edit.text("date")))
            },
        ))
    }

    fun stampOf(chat: JSONObject?): String? = (chat?.opt("lists") as? String)?.takeIf { it.isNotEmpty() }

    fun action(list: AssistantList, action: String, id: String): JSONObject =
        JSONObject().put("list", list.wire).put("action", action).put("id", id)

    fun memoryEdit(memory: MemoryView, title: String, words: String): JSONObject? {
        val body = action(AssistantList.MEMORIES, "edit", memory.id)
        var changed = false
        title.trim().takeIf { it.isNotEmpty() && it != memory.title }?.let { body.put("title", it); changed = true }
        words.trim().takeIf { it.isNotEmpty() && it != memory.words }?.let { body.put("words", it); changed = true }
        return body.takeIf { changed }
    }

    fun jobEdit(job: JobView, title: String, words: String, times: JobTimes): JSONObject? {
        val body = action(AssistantList.JOBS, "edit", job.id)
        var changed = false
        title.trim().takeIf { it.isNotEmpty() && it != job.title }?.let { body.put("title", it); changed = true }
        words.trim().takeIf { it.isNotEmpty() && it != job.words }?.let { body.put("words", it); changed = true }
        if (job.edit.times != null && times.times != null && times.times != job.edit.times) { body.put("times", JSONArray(times.times)); changed = true }
        if (job.edit.days != null && times.days != null && times.days.toSet() != job.edit.days.toSet()) { body.put("days", JSONArray(times.days)); changed = true }
        if (job.edit.date != null && times.date != null && times.date != job.edit.date) { body.put("date", times.date); changed = true }
        return body.takeIf { changed }
    }

    fun daysWords(days: List<String>): String =
        if (days.isEmpty() || days.toSet().containsAll(PLAN_DAYS)) "Every day"
        else PLAN_DAYS.filter { it in days }.joinToString(", ") { DAY_NAMES[PLAN_DAYS.indexOf(it)] }

    fun closed(locked: Boolean, blocked: Boolean, lockdownShut: Boolean, rowLocked: Boolean): Boolean =
        locked || blocked || lockdownShut || rowLocked
}
