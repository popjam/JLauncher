package app.olauncher.helper

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.abs

object Subscriptions {

    /** How often it charges: [min]–[max] days apart, seen [minCharges] times in a row before it's assumed */
    enum class Period(val min: Int, val max: Int, val minCharges: Int) {
        WEEKLY(6, 8, 4),
        FORTNIGHTLY(13, 15, 3),
        MONTHLY(27, 33, 2),
        YEARLY(355, 375, 2);

        /** What [cents] a charge comes to a month */
        fun monthlyCents(cents: Long) = when (this) {
            WEEKLY -> cents * 52 / 12
            FORTNIGHTLY -> cents * 26 / 12
            MONTHLY -> cents
            YEARLY -> cents / 12
        }

        fun next(date: LocalDate): LocalDate = when (this) {
            WEEKLY -> date.plusWeeks(1)
            FORTNIGHTLY -> date.plusWeeks(2)
            MONTHLY -> date.plusMonths(1)
            YEARLY -> date.plusYears(1)
        }

        /** Days late before it's taken as stopped */
        val grace: Long get() = maxOf(3, max / 3).toLong()
    }

    class Subscription(val merchant: String, val period: Period, val cents: Long, val last: LocalDate, val charges: Int, val byHand: Boolean) {
        val monthlyCents: Long get() = period.monthlyCents(cents)
        val next: LocalDate get() = period.next(last)
    }

    /** A shop marked by hand as a subscription, charging about [cents] each [period] */
    class Mark(val period: Period, val cents: Long)

    fun all(context: Context): List<Subscription> {
        val purchases = Spending.purchases(context)
        val marks = marks(context)
        val dismissed = dismissed(context)
        val today = LocalDate.now()
        last?.let { if (it.purchases === purchases && it.marks === marks && it.dismissed === dismissed && it.today == today) return it.found }
        return find(purchases, marks, dismissed, today).also { last = Last(purchases, marks, dismissed, today, it) }
    }

    fun among(context: Context, merchants: Set<String>): List<Subscription> {
        val purchases = Spending.purchases(context)
        val marks = marks(context)
        val dismissed = dismissed(context)
        val today = LocalDate.now()
        last?.let { if (it.purchases === purchases && it.marks === marks && it.dismissed === dismissed && it.today == today) return it.found }
        return find(purchases.filter { it.merchant in merchants }, marks, dismissed, today)
    }

    private class Last(val purchases: List<Spending.Purchase>, val marks: Map<String, Mark>, val dismissed: Set<String>, val today: LocalDate, val found: List<Subscription>)

    @Volatile private var last: Last? = null

    fun of(context: Context, purchase: Spending.Purchase): Subscription? = of(all(context), purchase)

    fun of(all: List<Subscription>, purchase: Spending.Purchase): Subscription? =
        all.firstOrNull { it.merchant == purchase.merchant && similar(it.cents, purchase.cents, HAND_TOLERANCE) }

    fun find(purchases: List<Spending.Purchase>, marks: Map<String, Mark>, dismissed: Set<String>, today: LocalDate): List<Subscription> {
        val found = mutableListOf<Subscription>()
        purchases.filter { !it.manual }.groupBy { it.merchant }.forEach { (merchant, list) ->
            val sorted = list.sortedBy { it.time }
            val mark = marks[merchant]
            if (mark != null) {
                // Marked by hand: from the charges near the amount marked, however few
                val same = sorted.filter { similar(it.cents, mark.cents, HAND_TOLERANCE) }
                val last = same.lastOrNull() ?: return@forEach
                found += Subscription(merchant, mark.period, last.cents, last.date, same.map { it.date }.distinct().size, true)
                return@forEach
            }
            if (merchant in dismissed) return@forEach
            val groups = clusters(sorted)
            val repeating = groups.mapNotNull { charges ->
                val dates = charges.map { it.date }.distinct()
                Period.values().firstOrNull { run(dates, it) >= it.minCharges }?.let { charges to it }
            }
            val loose = (groups - repeating.map { it.first }.toSet()).flatten().toMutableList()
            repeating.forEach { (charges, period) ->
                var last = charges.last()
                var count = run(charges.map { it.date }.distinct(), period)
                while (true) {
                    val next = repriced(last, period, sorted, loose) ?: break
                    loose -= next
                    last = next
                    count++
                }
                found += Subscription(merchant, period, last.cents, last.date, count, false)
            }
        }
        return found.filter { !today.isAfter(it.next.plusDays(it.period.grace)) }.sortedByDescending { it.monthlyCents }
    }

    private fun repriced(last: Spending.Purchase, period: Period, all: List<Spending.Purchase>, loose: List<Spending.Purchase>): Spending.Purchase? {
        val day = last.date.toEpochDay()
        return all.filter { it.date.toEpochDay() - day in period.min..period.max }.singleOrNull()
            ?.takeIf { it in loose && similar(it.cents, last.cents, HAND_TOLERANCE) }
    }

    /** How many charges in a row, back from the latest, are [period] apart */
    private fun run(dates: List<LocalDate>, period: Period): Int {
        var count = 1
        for (i in dates.lastIndex downTo 1) {
            val gap = dates[i].toEpochDay() - dates[i - 1].toEpochDay()
            if (gap < period.min || gap > period.max) break
            count++
        }
        return count
    }

    /** A shop's charges split by amount, so two subscriptions at one shop (or a subscription among other buys) stay apart */
    private fun clusters(sorted: List<Spending.Purchase>): List<List<Spending.Purchase>> {
        val groups = mutableListOf<MutableList<Spending.Purchase>>()
        sorted.forEach { p -> (groups.firstOrNull { similar(it.last().cents, p.cents, FOUND_TOLERANCE) } ?: mutableListOf<Spending.Purchase>().also { groups += it }) += p }
        return groups
    }

    /** Within [share] of each other, or 50c */
    private fun similar(a: Long, b: Long, share: Double) = abs(a - b) <= maxOf(50L, (maxOf(a, b) * share).toLong())

    // --- Marks ---

    fun marks(context: Context): Map<String, Mark> = marksCache.get(prefs(context).getString(MARKS, null) ?: "{}") { text ->
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return@get emptyMap()
        json.keys().asSequence().mapNotNull { merchant ->
            val o = json.optJSONObject(merchant) ?: return@mapNotNull null
            val period = runCatching { Period.valueOf(o.getString("period")) }.getOrNull() ?: return@mapNotNull null
            merchant to Mark(period, o.getLong("cents"))
        }.toMap()
    }

    fun dismissed(context: Context): Set<String> = dismissedCache.get(prefs(context).getString(DISMISSED, null) ?: "[]") { text ->
        runCatching { org.json.JSONArray(text) }.getOrNull()?.let { a -> List(a.length()) { a.getString(it) }.toSet() }.orEmpty()
    }

    /** Read once for each time they're saved */
    private val marksCache = ParsedCache<Map<String, Mark>>()
    private val dismissedCache = ParsedCache<Set<String>>()

    /** [merchant] charges about [cents] every [period] */
    fun mark(context: Context, merchant: String, cents: Long, period: Period) {
        val marks = JSONObject(prefs(context).getString(MARKS, null) ?: "{}")
        marks.put(merchant, JSONObject().put("period", period.name).put("cents", cents))
        prefs(context).edit().putString(MARKS, marks.toString())
            .putString(DISMISSED, org.json.JSONArray(dismissed(context) - merchant).toString()).apply()
        app.olauncher.data.BackupManager.requestSync(context)
    }

    /** [merchant] isn't a subscription: unmarked, and not found again */
    fun remove(context: Context, merchant: String) {
        val marks = JSONObject(prefs(context).getString(MARKS, null) ?: "{}")
        marks.remove(merchant)
        prefs(context).edit().putString(MARKS, marks.toString())
            .putString(DISMISSED, org.json.JSONArray(dismissed(context) + merchant).toString()).apply()
        app.olauncher.data.BackupManager.requestSync(context)
    }

    // In Spending's settings, so they're backed up with the purchases
    private fun prefs(context: Context) = context.getSharedPreferences("spending", Context.MODE_PRIVATE)

    internal const val MARKS = "subscription_marks"
    internal const val DISMISSED = "subscription_dismissed"
    private const val FOUND_TOLERANCE = 0.03
    private const val HAND_TOLERANCE = 0.25
}
