package app.olauncher.helper

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

object Defensive {

    enum class Habit(val id: String) {
        SCREEN("screen"), LATE("late"), MORNING("morning"), APP("app"), SPEND("spend");

        companion object {
            fun of(id: String?) = values().firstOrNull { it.id == id }
        }
    }

    sealed class Fix {
        data class Lockdown(val ms: Long) : Fix()
        data class Nightly(val start: LocalTime, val end: LocalTime, val nights: Int) : Fix()
        data class Lock(val pkgs: List<String>, val days: Int) : Fix()
    }

    data class Option(val label: String, val fix: Fix, val id: String = "")

    data class Suggestion(
        val id: String,
        val habit: Habit,
        val title: String,
        val body: String,
        val options: List<Option>,
        val expires: Long,
        val chatOnly: Boolean = false,
    )

    data class Night(val bedtime: LocalDateTime, val wake: LocalDateTime, val lateMs: Long, val morningMs: Long)

    data class Signals(
        val today: LocalDate,
        val totals: Map<LocalDate, Long> = emptyMap(),
        val apps: Map<LocalDate, Map<String, Long>> = emptyMap(),
        val lockable: Map<String, List<String>> = emptyMap(),
        val nights: Map<LocalDate, Night> = emptyMap(),
        val spend: Map<LocalDate, Long> = emptyMap(),
        val weekLimitCents: Long = 0L,
        val shopApps: Map<String, String> = emptyMap(),
    )

    const val HOUR = 60 * 60_000L
    const val DAY = 24 * HOUR

    const val DIGEST_DAYS = 14
    const val APP_FLOOR_MS = 10 * 60_000L
    const val LOCKABLE_MS = 30 * 60_000L
    const val MAX_OPTIONS = 3
    const val MAX_TITLE = 60
    const val MAX_BODY = 140
    const val MAX_LABEL = 12
    const val DEFAULT_LIFE = DAY
    const val MAX_LIFE = 2 * DAY
    const val MAX_ANSWERED = 30
    const val NOT_NOW = -1
    const val TOMORROW = -2
    const val OTHER = -3
    const val CARD = "card"
    const val CHAT = "chat"

    val NIGHT_START: LocalTime = LocalTime.of(22, 0)
    val NIGHT_END: LocalTime = LocalTime.of(9, 0)

    val NEVER_LOCKED = setOf("com.t3tools.t3code")

    fun neverLocked(pkg: String) = NEVER_LOCKED.any { Limits.sameFamily(it, pkg) }

    fun digest(signals: Signals, habits: Set<Habit>, zone: String, at: Long): JSONObject {
        val from = signals.today.minusDays(DIGEST_DAYS - 1L)
        val dates = (signals.totals.keys + signals.apps.keys + signals.nights.keys + signals.spend.keys)
            .filter { !it.isBefore(from) && !it.isAfter(signals.today) }.toSortedSet()
        val days = JSONObject()
        dates.forEach { d ->
            val day = JSONObject()
            if (Habit.SCREEN in habits) signals.totals[d]?.let { day.put("screen", minutes(it)) }
            if (Habit.APP in habits) signals.apps[d]?.filterValues { it >= APP_FLOOR_MS }?.takeIf { it.isNotEmpty() }?.let { apps ->
                day.put("apps", JSONObject().apply { apps.toList().sortedByDescending { it.second }.forEach { (n, ms) -> put(DbKey.of(n), minutes(ms)) } })
            }
            if (Habit.LATE in habits || Habit.MORNING in habits) signals.nights[d]?.let { n ->
                if (Habit.LATE in habits) day.put("late", minutes(n.lateMs)).put("bed", clock(n.bedtime.toLocalTime()))
                if (Habit.MORNING in habits) day.put("morning", minutes(n.morningMs)).put("wake", clock(n.wake.toLocalTime()))
            }
            if (Habit.SPEND in habits) signals.spend[d]?.let { day.put("spend", it) }
            if (day.length() > 0) days.put(d.toString(), day)
        }
        return JSONObject()
            .put("at", at)
            .put("tz", zone)
            .put("habits", JSONArray(Habit.values().filter { it in habits }.map { it.id }))
            .put("days", days)
            .put("lockable", JSONObject().apply {
                if (Habit.APP in habits) signals.lockable.toSortedMap().forEach { (n, pkgs) -> put(DbKey.of(n), JSONArray(pkgs)) }
            })
            .put("weekLimitCents", if (Habit.SPEND in habits) signals.weekLimitCents else 0L)
            .put("shopApps", JSONArray().apply {
                if (Habit.SPEND in habits) signals.shopApps.toSortedMap().forEach { (p, n) -> put(JSONObject().put("p", p).put("n", n)) }
            })
    }

    private fun minutes(ms: Long) = (ms + 30_000L) / 60_000L

    fun lockableNames(apps: Map<LocalDate, Map<String, Long>>): Set<String> =
        apps.values.flatMap { day -> day.filterValues { it >= LOCKABLE_MS }.keys }.toSet()

    fun parse(json: JSONObject?, now: Long, canLock: (String) -> Boolean): Suggestion? {
        if (json == null) return null
        val id = json.optString("id").trim().takeIf { it.isNotEmpty() && it.length <= 64 } ?: return null
        val habit = Habit.of(json.optString("habit")) ?: return null
        val title = json.optString("title").trim().takeIf { it.isNotEmpty() && it.length <= MAX_TITLE } ?: return null
        val body = json.optString("body").trim().takeIf { it.length <= MAX_BODY } ?: return null
        val at = json.optLong("at", now)
        val expires = json.optLong("expires", at + DEFAULT_LIFE).coerceAtMost(at + MAX_LIFE)
        if (now >= expires) return null
        val raw = json.optJSONArray("options") ?: return null
        val options = (0 until raw.length()).mapNotNull { i ->
            raw.optJSONObject(i)?.let { option(it, i, canLock) }?.takeIf { fits(habit, it.fix) }
        }
            .distinctBy { it.fix }.take(MAX_OPTIONS)
        if (options.isEmpty()) return null
        return Suggestion(id, habit, title, body, options, expires, json.optString("in") == CHAT)
    }

    private fun option(o: JSONObject, index: Int, canLock: (String) -> Boolean): Option? {
        val label = o.optString("label").trim().takeIf { it.isNotEmpty() && it.length <= MAX_LABEL } ?: return null
        val fix = fix(o.optJSONObject("fix") ?: return null, canLock) ?: return null
        return Option(label, fix, o.optString("id").trim().ifEmpty { (index + 1).toString() })
    }

    private fun whole(f: JSONObject, name: String): Long? = (f.opt(name) as? Number)?.takeIf { it.toDouble() == it.toLong().toDouble() }?.toLong()

    fun fix(f: JSONObject, canLock: (String) -> Boolean): Fix? {
        return when (f.optString("kind")) {
            "lock" -> {
                val days = whole(f, "days")?.takeIf { it in 1..7 }?.toInt() ?: return null
                val all = f.optJSONArray("pkgs") ?: return null
                val pkgs = (0 until all.length()).map { all.optString(it) }.filter { it.isNotEmpty() }.distinct()
                if (pkgs.isEmpty() || pkgs.any { neverLocked(it) || !canLock(it) }) return null
                Fix.Lock(pkgs, days)
            }
            "lockdown" -> Fix.Lockdown((whole(f, "minutes")?.takeIf { it in 30..240 } ?: return null) * 60_000L)
            "overnight" -> Fix.Nightly(NIGHT_START, NIGHT_END, whole(f, "days")?.takeIf { it in 1..14 }?.toInt() ?: return null)
            else -> null
        }
    }

    class Checked(val fix: Fix?, val why: String = "")

    fun otherFix(s: Suggestion, f: JSONObject, canLock: (String) -> Boolean, shopApps: Set<String>): Checked {
        val fix = fix(f, canLock) ?: return Checked(null, "It's outside the limits, or that app can't be locked.")
        if (!fits(s.habit, fix) || s.options.none { it.fix.javaClass == fix.javaClass })
            return Checked(null, "It has to be the same kind of change as the suggestion's options.")
        if (s.habit == Habit.SPEND && fix is Fix.Lock && !shopApps.containsAll(fix.pkgs))
            return Checked(null, "A spending lock can only lock the shopping apps.")
        return Checked(fix)
    }

    fun tightens(
        fix: Fix, now: LocalDateTime, nowMs: Long, lockdownUntil: Long?, lockedUntil: (String) -> Long,
        nightly: List<Lockdown.Window>, epoch: (LocalDateTime) -> Long,
    ): Boolean = when (fix) {
        is Fix.Lockdown -> lockdownUntil == null || lockdownUntil < nowMs + fix.ms
        is Fix.Lock -> fix.pkgs.any { lockedUntil(it) < endOf(fix, now, nowMs, epoch) }
        is Fix.Nightly -> windows(fix, now).any { w -> nightly.none { !it.start.isAfter(w.start) && !it.end.isBefore(w.end) } }
    }

    fun label(fix: Fix): String = when (fix) {
        is Fix.Lockdown -> (fix.ms / 60_000L).let { m -> if (m % 60 == 0L) "${m / 60}h" else "${m}m" }
        is Fix.Lock -> if (fix.days == 1) "1 day" else "${fix.days} days"
        is Fix.Nightly -> if (fix.nights == 1) "1 night" else "${fix.nights} nights"
    }

    fun fits(habit: Habit, fix: Fix) = when (fix) {
        is Fix.Lock -> habit == Habit.APP || habit == Habit.SPEND
        is Fix.Lockdown -> habit == Habit.SCREEN
        is Fix.Nightly -> habit == Habit.LATE || habit == Habit.MORNING
    }

    fun clock(t: LocalTime): String = "%02d:%02d".format(t.hour, t.minute)

    fun parseClock(text: String): LocalTime? = runCatching {
        val (h, m) = text.trim().split(':').map { it.toInt() }
        LocalTime.of(h, m)
    }.getOrNull()

    fun answer(s: Suggestion, pick: Int, at: Long, where: String = CARD, other: Fix? = null): JSONObject = JSONObject()
        .put("pick", pick)
        .put("label", s.options.getOrNull(pick)?.label ?: other?.let { label(it) } ?: if (pick == TOMORROW) "Tomorrow" else "Not now")
        .put("at", at)
        .put("where", where)

    fun remember(answered: List<String>, id: String): List<String> = (answered - id + id).takeLast(MAX_ANSWERED)

    fun windows(fix: Fix, now: LocalDateTime): List<Lockdown.Window> {
        val (start, end, count) = when (fix) {
            is Fix.Nightly -> Triple(fix.start, fix.end, fix.nights)
            else -> return emptyList()
        }
        val today = now.toLocalDate()
        return (-1L..count.toLong() + 1).asSequence().map { i ->
            val day = today.plusDays(i)
            val s = day.atTime(start)
            val e = if (end.isAfter(start)) day.atTime(end) else day.plusDays(1).atTime(end)
            Lockdown.Window(s, e)
        }.filter { it.end.isAfter(now) }.take(count).toList()
    }

    fun endOf(fix: Fix, now: LocalDateTime, nowMs: Long, epoch: (LocalDateTime) -> Long): Long = when (fix) {
        is Fix.Lockdown -> nowMs + fix.ms
        is Fix.Lock -> nowMs + fix.days * DAY
        else -> windows(fix, now).maxOfOrNull { epoch(it.end) } ?: nowMs
    }

    fun encodeHabits(habits: Set<Habit>) = habits.joinToString(",") { it.id }

    fun decodeHabits(text: String?): Set<Habit> = text.orEmpty().split(',').mapNotNull { Habit.of(it) }.toSet()
}
