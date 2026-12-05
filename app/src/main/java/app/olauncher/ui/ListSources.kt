package app.olauncher.ui

import android.content.Context
import android.os.SystemClock
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.ListRows
import app.olauncher.helper.People
import app.olauncher.helper.PeopleList
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.helper.VibeProjects
import app.olauncher.helper.Vibecoding
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/**
 * What each list page lists, shared by the list pages and the card pages opened from them (which are
 * swiped through in the list's order, [pagerOrder]): every key in its natural order (most recent first),
 * before any drag. The order dragged to and the hidden rows are kept in [Arrangement] under
 * [arrangeName] (`list.places`, …).
 */
internal object ListSources {

    /** Where list [list]'s order and hidden rows are kept in [Arrangement] */
    fun arrangeName(list: String) = "list.$list"

    /** [natural] in list [list]'s dragged order, hidden ones included */
    fun ordered(context: Context, list: String, natural: List<String>): List<String> =
        Arrangement.order(context, arrangeName(list), natural)

    /** The keys of list [list]'s hidden rows */
    fun hidden(context: Context, list: String): Set<String> = Arrangement.hidden(context, arrangeName(list))

    /** The pages swiped through when [opened] is opened: the list's order, without the hidden ones but [opened] */
    fun pagerOrder(context: Context, list: String, natural: List<String>, opened: String): List<String> =
        ListRows.pagerOrder(ordered(context, list, natural), hidden(context, list), opened)

    // --- Places ---

    /** When each place was last visited (the end of the last stay long enough to count) */
    fun placeLastVisits(context: Context): Map<Int, Long> {
        val last = HashMap<Int, Long>()
        Social.days(context).values.forEach { day ->
            day.stretches.forEach { s -> if (s.place >= 0 && s.ms >= PlaceMath.MIN_VISIT_MS) last[s.place] = maxOf(last[s.place] ?: 0L, s.end) }
        }
        return last
    }

    fun placeKeys(context: Context, last: Map<Int, Long> = placeLastVisits(context)): List<String> =
        ListRows.recentFirst(Places.all(context).associate { it.id.toString() to (last[it.id] ?: Long.MIN_VALUE) })

    // --- Shops and categories ---

    fun shopKeys(purchases: List<Spending.Purchase>): List<String> =
        ListRows.recentFirst(purchases.groupBy { it.brand }.mapValues { (_, list) -> list.maxOf { it.time } })

    fun categoryOf(context: Context, p: Spending.Purchase): String = p.category ?: context.getString(R.string.other)

    fun categoryKeys(context: Context, purchases: List<Spending.Purchase>): List<String> =
        ListRows.recentFirst(purchases.groupBy { categoryOf(context, it) }.mapValues { (_, list) -> list.maxOf { it.time } })

    /** Cents spent this month, by [key] */
    fun <K> thisMonth(purchases: List<Spending.Purchase>, key: (Spending.Purchase) -> K): Map<K, Long> {
        val month = YearMonth.now()
        return purchases.filter { YearMonth.from(it.date) == month }.groupBy(key).mapValues { (_, list) -> list.sumOf { it.cents } }
    }

    fun money(cents: Long): String =
        if (cents < 0) "−" + money(-cents) else String.format(Locale.getDefault(), "$%,d.%02d", cents / 100, cents % 100)

    // --- People ---

    private var peopleCache: Pair<Long, Map<LocalDate, People.Day>>? = null

    /** [People.days], read again at most every [PEOPLE_CACHE_MS] (it reads the call log) */
    fun peopleDays(context: Context): Map<LocalDate, People.Day> {
        val now = SystemClock.elapsedRealtime()
        peopleCache?.let { (at, days) -> if (now - at < PEOPLE_CACHE_MS) return days }
        return runCatching { People.days(context) }.getOrDefault(emptyMap()).also { peopleCache = now to it }
    }

    private const val PEOPLE_CACHE_MS = 60_000L

    fun people(context: Context): List<PeopleList.Person> = PeopleList.people(peopleDays(context), LocalDate.now())

    /** A person's colour, from the palette by their key: the same every time */
    fun personColor(key: String): Int {
        val palette = listOf(Style.Palette.CORAL, Style.Palette.TEAL, Style.Palette.SKY, Style.Palette.LAVENDER, Style.Palette.PINK,
            Style.Palette.GOLD, Style.Palette.LIME, Style.Palette.MINT, Style.Palette.INDIGO, Style.Palette.ORANGE)
        return palette[Math.floorMod(key.hashCode(), palette.size)]
    }

    // --- Projects ---

    /** A project on the Projects list, with the last day worked on it (null: none recorded) */
    class ProjectRow(val project: Project, val last: LocalDate?)

    /** The registry's upgraded projects and every vibecoding project with enough time, most recently worked on first */
    fun projects(context: Context): List<ProjectRow> {
        val days = runCatching { Vibecoding.days(context) }.getOrDefault(emptyMap())
        val totals = HashMap<String, Long>()
        val lastByName = HashMap<String, LocalDate>()
        days.forEach { (date, day) ->
            day.projects.forEach { (name, p) ->
                totals[name] = (totals[name] ?: 0L) + p.minutes * 60_000L
                if (VibeProjects.worked(p)) lastByName[name] = maxOf(lastByName[name] ?: date, date)
            }
        }
        val found = LinkedHashMap<String, Project>()
        ProjectRegistry.upgraded.forEach { found[it.id] = it }
        val last = HashMap<String, LocalDate>()
        totals.forEach { (name, ms) ->
            val project = ProjectRegistry.find(name, ms) ?: return@forEach
            found.putIfAbsent(project.id, project)
            lastByName[name]?.let { d -> last[project.id] = maxOf(last[project.id] ?: d, d) }
        }
        val epoch = { d: LocalDate? -> d?.toEpochDay() ?: Long.MIN_VALUE }
        val order = ListRows.recentFirst(found.keys.associateWith { epoch(last[it]) })
        return order.map { ProjectRow(found.getValue(it), last[it]) }
    }

    // --- Values ---

    /** "Today", "Yesterday", "3 days ago", "14 Nov" */
    fun agoText(context: Context, date: LocalDate): String = when (val ago = ListRows.ago(date, LocalDate.now())) {
        ListRows.Ago.Today -> context.getString(R.string.today)
        ListRows.Ago.Yesterday -> context.getString(R.string.yesterday)
        is ListRows.Ago.Days -> context.resources.getQuantityString(R.plurals.list_days_ago, ago.n, ago.n)
        is ListRows.Ago.Date -> ago.date.format(java.time.format.DateTimeFormatter.ofPattern(if (ago.withYear) "d MMM yyyy" else "d MMM", Locale.getDefault()))
    }

    fun dateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

    /** List [list]'s hidden rows as (key, name), for its settings page; rows that no longer exist are left out */
    fun hiddenRows(context: Context, list: String): List<Pair<String, String>> {
        val hidden = hidden(context, list)
        if (hidden.isEmpty()) return emptyList()
        return when (list) {
            ListPages.PLACES -> Places.all(context).filter { it.id.toString() in hidden }.map { it.id.toString() to it.name }
            ListPages.PEOPLE -> PeopleList.names(peopleDays(context)).filterKeys { it in hidden }.map { it.key to it.value }
            ListPages.PROJECTS -> projects(context).filter { it.project.id in hidden }.map { it.project.id to it.project.name }
            ListPages.SHOPS, ListPages.CATEGORIES -> hidden.sorted().map { it to it }
            else -> emptyList()
        }
    }

    /** Shows list [list]'s row [key] again */
    fun unhide(context: Context, list: String, key: String) =
        Arrangement.setHidden(context, arrangeName(list), hidden(context, list) - key)
}
