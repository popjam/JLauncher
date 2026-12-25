package app.olauncher.helper

import app.olauncher.ui.Style
import android.content.Context
import android.net.Uri
import app.olauncher.data.MoodStore
import org.json.JSONObject
import java.time.LocalDate

/**
 * Your time prompting coding agents, written to Google Drive by tools/vibecoding on the PC and the Mac
 * (one file each), read from the same folder as Mac screen time and added together. Kept on the
 * phone and filled into the Vibecoding stat, which runs from good (a little) to bad (a lot).
 */
object Vibecoding {

    /**
     * A project's day (or days added together): your time and prompts, and from newer files the
     * tokens, cost, time by hour (minutes in each of 24) and your commits with lines added and removed.
     */
    class Project(
        val minutes: Int, val prompts: Int, val tokens: Long = 0, val cost: Double = 0.0,
        val hours: IntArray = IntArray(24), val commits: Int = 0, val added: Int = 0, val removed: Int = 0,
        /** Each commit's short hash with its lines added and removed, from newer files */
        val commitList: Map<String, Pair<Int, Int>>? = null,
    ) {
        /** Two days (or more) added together */
        operator fun plus(o: Project) = Project(
            minutes + o.minutes, prompts + o.prompts, tokens + o.tokens, cost + o.cost,
            IntArray(24) { hours[it] + o.hours[it] }, commits + o.commits, added + o.added, removed + o.removed,
        )

        /**
         * The same day on two machines: time added together, but a commit both saw (pushed from one,
         * pulled on the other) counted once; without the hashes, the larger of the two counts.
         */
        fun sameDay(o: Project): Project {
            val mine = commitList
            val theirs = o.commitList
            val both = if (mine != null && theirs != null) mine + theirs else null
            return Project(
                minutes + o.minutes, prompts + o.prompts, tokens + o.tokens, cost + o.cost, IntArray(24) { hours[it] + o.hours[it] },
                both?.size ?: maxOf(commits, o.commits), both?.values?.sumOf { it.first } ?: maxOf(added, o.added),
                both?.values?.sumOf { it.second } ?: maxOf(removed, o.removed), both,
            )
        }
    }

    /**
     * Two folders' days that are one project's (an old sub-folder name and the repo's, say): time added
     * together; their commits joined, a commit both list counted once (without both lists, added up).
     */
    internal fun merge(a: Project, b: Project): Project {
        // No commits at all is an empty list, so the other folder's hashes are kept
        val mine = a.commitList ?: emptyMap<String, Pair<Int, Int>>().takeIf { a.commits == 0 }
        val theirs = b.commitList ?: emptyMap<String, Pair<Int, Int>>().takeIf { b.commits == 0 }
        if (mine == null || theirs == null) return a + b
        val both = mine + theirs
        return Project(a.minutes + b.minutes, a.prompts + b.prompts, a.tokens + b.tokens, a.cost + b.cost,
            IntArray(24) { a.hours[it] + b.hours[it] }, both.size, both.values.sumOf { it.first }, both.values.sumOf { it.second },
            both.takeIf { a.commitList != null || b.commitList != null })
    }

    /** [projects] by the name each is recorded under now ([ProjectNames.canonical]), aliases put together */
    internal fun canonical(projects: Map<String, Project>): Map<String, Project> =
        projects.entries.groupBy({ ProjectNames.canonical(it.key) }, { it.value }).mapValues { (_, list) -> list.reduce(::merge) }

    class Day(
        val minutes: Int, val prompts: Int, val tokens: Long, val cost: Double,
        val first: String?, val last: String?, val hours: IntArray, val projects: Map<String, Project>,
    ) {
        /** Not a day with only commits */
        val hasTime get() = minutes > 0 || prompts > 0
    }

    /** The days with time prompting, for the stat (days with only commits are for projects' pages) */
    fun timeDays(context: Context): Map<LocalDate, Day> = days(context).filterValues { it.hasTime }

    /** Each machine's days, read once for each time they're saved */
    private val caches by lazy { DEVICES.associateWith { ParsedCache<Map<LocalDate, Day>?>() } }

    /** Both machines' days, added together */
    fun days(context: Context): Map<LocalDate, Day> {
        val prefs = prefs(context)
        val perDevice = DEVICES.map { device ->
            prefs.getString(device, null)?.let { text -> caches.getValue(device).get(text) { runCatching { parse(JSONObject(it)) }.getOrNull() } }.orEmpty()
        }
        val dates = perDevice.flatMap { it.keys }.toSet()
        return dates.associateWith { date -> perDevice.mapNotNull { it[date] }.reduce(::add) }
    }

    fun updated(context: Context) = prefs(context).getLong(UPDATED_KEY, 0)

    /** Reads both machines' files, at most every [REFRESH_MS] unless [force]; on a background thread. */
    fun refresh(context: Context, force: Boolean = false) {
        if (OnPhone.now) return
        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(LAST_KEY, 0) < REFRESH_MS) return
        prefs.edit().putLong(LAST_KEY, now).apply()
        val folder = DeviceTime.folder(context).takeIf { it.isNotEmpty() } ?: return
        var found = false
        DEVICES.forEach { device ->
            val text = DeviceTime.readFile(context, Uri.parse(folder), "JLauncher Vibecoding $device.json") ?: return@forEach
            val json = runCatching { JSONObject(text) }.getOrNull() ?: return@forEach
            val read = json.optJSONObject("days") ?: return@forEach
            found = true
            // Each machine keeps 60 days; older days stay as last read
            val kept = prefs.getString(device, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
            read.keys().forEach { kept.put(it, read.get(it)) }
            val cutoff = LocalDate.now().minusDays(KEEP_DAYS).toString()
            kept.keys().asSequence().toList().filter { it < cutoff }.forEach { kept.remove(it) }
            prefs.edit().putString(device, kept.toString())
                .putLong(UPDATED_KEY, maxOf(prefs.getLong(UPDATED_KEY, 0), json.optLong("updated"))).apply()
        }
        if (!found) return
        val id = AutoStats.ensure(context, AutoStats.VIBECODING, NAME) { store ->
            store.addStat(NAME, COLOR, daily = false, scale = 5, question = "", labels = LABELS, inverted = true,
                phrases = emptyList(), medicine = false, nextDay = false)
        } ?: return
        val store = MoodStore(context)
        val today = LocalDate.now()
        // A day with only commits (no prompts) has no time to show
        days(context).filterKeys { it > today.minusDays(DAYS_BACK) }.filterValues { it.hasTime }
            .forEach { (date, day) -> store.setFace(date, id, faceFor(day.minutes)) }
    }

    /** Under an hour is the happiest face, then 1–2, 2–3, 3–5, and 5 hours or more the saddest. */
    fun faceFor(minutes: Int) = when {
        minutes < 60 -> MoodStore.HAPPY
        minutes < 120 -> MoodStore.MILDLY_HAPPY
        minutes < 180 -> MoodStore.NEUTRAL
        minutes < 300 -> MoodStore.MILDLY_SAD
        else -> MoodStore.SAD
    }

    internal fun add(a: Day, b: Day) = Day(
        a.minutes + b.minutes, a.prompts + b.prompts, a.tokens + b.tokens, a.cost + b.cost,
        listOfNotNull(a.first, b.first).minOrNull(), listOfNotNull(a.last, b.last).maxOrNull(),
        IntArray(24) { a.hours[it] + b.hours[it] },
        (a.projects.keys + b.projects.keys).associateWith { name ->
            listOfNotNull(a.projects[name], b.projects[name]).reduce(Project::sameDay)
        },
    )

    internal fun parse(days: JSONObject): Map<LocalDate, Day> = days.keys().asSequence().mapNotNull { key ->
        val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
        date to read(days.getJSONObject(key))
    }.toMap()

    private fun read(day: JSONObject): Day {
        val hours = day.optJSONArray("hours")
        val projects = day.optJSONObject("projects")?.let { p ->
            p.keys().asSequence().associateWith { name ->
                p.getJSONObject(name).let {
                    val h = it.optJSONArray("hours")
                    val list = it.optJSONArray("commitList")?.let { a ->
                        (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { c -> c.optString(0) to (c.optInt(1) to c.optInt(2)) } }.toMap()
                    }
                    Project(it.optInt("minutes"), it.optInt("prompts"), it.optLong("tokens"), it.optDouble("cost", 0.0),
                        IntArray(24) { i -> h?.optInt(i) ?: 0 }, it.optInt("commits"), it.optInt("added"), it.optInt("removed"), list)
                }
            }
        }.orEmpty().let(::canonical)
        return Day(
            day.optInt("minutes"), day.optInt("prompts"), day.optLong("tokens"), day.optDouble("cost", 0.0),
            day.optString("first").ifEmpty { null }, day.optString("last").ifEmpty { null },
            IntArray(24) { hours?.optInt(it) ?: 0 }, projects,
        )
    }

    fun day(context: Context, date: LocalDate): Day? = DEVICES.mapNotNull { device ->
        prefs(context).getString(device, null)?.let { text ->
            val known = caches.getValue(device).known(text)
            if (known != null) known.value?.get(date) else DayJson.of(text, date)?.let { runCatching { read(it) }.getOrNull() }
        }
    }.reduceOrNull(::add)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    const val NAME = "Vibecoding"
    private val DEVICES = listOf("PC", "Mac")
    private val COLOR = Style.Palette.PURPLE

    /** Left to right on the inverted row, happy to sad */
    private val LABELS = listOf("Under 1h", "1–2h", "2–3h", "3–5h", "5h+")

    private const val PREFS = "vibecoding"
    private const val LAST_KEY = "refreshed"
    private const val UPDATED_KEY = "updated"
    private const val REFRESH_MS = 15 * 60 * 1000L
    private const val KEEP_DAYS = 400L
    private const val DAYS_BACK = 60L
}
