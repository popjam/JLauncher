package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random

class LargeDataTest {

    private val today = LocalDate.of(2026, 3, 1)
    private val zone = ZoneId.systemDefault()
    private val dates = (0L until 1_095L).map { today.minusDays(it) }.reversed()

    private fun at(date: LocalDate, minutes: Int) = date.atStartOfDay(zone).plusMinutes(minutes.toLong()).toInstant().toEpochMilli()

    private val shops = listOf("Amber", "Birch", "Copper", "The Delta", "Ember", "Fern", "N8", "Harbour & Co", "Indigo", "Juniper", "Cafe", "St", "7", "PEPPER", "Quill")
        .flatMap { a -> listOf("Bakery", "Books", "Cafe", "Chemist", "Deli", "Fuel", "Garden", "Market", "Noodles", "").map { b -> "$a $b".trim() } }
    private val branches = listOf("", "", "", " Newtown", " Bella Vista", " Surry Hills", " 1042", " Pty Ltd", " NSW", "  Sydney", " Top Ryde")
    private val categories = listOf("Dining out", "Groceries", "Shopping", "Health", "Transport")

    private val purchases: List<Spending.Purchase> = Random(3).let { r ->
        List(2_950) { i ->
            val cents = 300L + r.nextInt(9_000)
            val time = at(dates[r.nextInt(dates.size)], r.nextInt(1_440))
            val shop = shops[r.nextInt(shops.size)] + branches[r.nextInt(branches.size)]
            Spending.Purchase(time, cents, "com.commbank.netbank", "CommBank · \$${cents / 100}.${"%02d".format(cents % 100)} spent at $shop on ${categories[r.nextInt(5)]}.", "p$i")
        } + (0L until 36L).map { Spending.Purchase(at(today.minusMonths(it).minusDays(4), 360), 1_699, "com.commbank.netbank", "CommBank · \$16.99 spent at Streamflix on Entertainment.", "s$it") } +
            (0L until 14L).map { Spending.Purchase(at(today.minusWeeks(2 * it).minusDays(3), 300), 3_290, "com.commbank.netbank", "CommBank · \$32.90 spent at Liftworks on Health.", "g$it") }
    }.sortedByDescending { it.time }

    private val days: Map<LocalDate, Social.Day> = Random(4).let { r ->
        dates.associateWith { date ->
            var minute = 0
            val stretches = mutableListOf<Social.Stretch>()
            while (minute < 1_440) {
                val end = minOf(1_440, minute + 5 + r.nextInt(400))
                stretches += Social.Stretch(at(date, minute), at(date, end), r.nextInt(303) - 2)
                minute = end
            }
            Social.Day(stretches)
        }
    }

    private fun normalWords(name: String) = ShopGroups.normalise(name).split(' ').filter { it.isNotEmpty() }

    private fun startsBefore(names: List<String>): Map<String, List<String>?> {
        val words = names.associateWith { normalWords(it) }.filterValues { it.isNotEmpty() }
        return words.mapValues { (name, own) ->
            val others = words.filterKeys { it != name }.values
            (1..own.size).map { own.take(it) }.firstOrNull { start ->
                others.any { it.take(start.size) == start } && ShopGroups.tellsShop(start, words.values.any { it == start })
            }
        }
    }

    @Test fun shopsAreGroupedAsWhenEachNameWasComparedWithEveryOther() {
        val names = purchases.map { it.merchant }.distinct()
        assertTrue(names.size > 700)
        val before = startsBefore(names).filterValues { it != null }
        val now = ShopGroups.autoGroups(names)
        assertTrue(before.size > 300)
        assertEquals(before.keys, now.keys)
        assertEquals(before.entries.groupBy({ it.value }, { it.key }).values.toSet(), now.entries.groupBy({ it.value }, { it.key }).values.toSet())
    }

    @Test fun aSubscriptionIsTheSameFromOneListAsFromAListPerRow() {
        val found = Subscriptions.find(purchases, emptyMap(), emptySet(), today)
        assertTrue(found.map { it.merchant }.containsAll(listOf("Streamflix", "Liftworks")))
        purchases.filterIndexed { i, p -> i % 40 == 0 || p.merchant == "Streamflix" || p.merchant == "Liftworks" }.forEach { p ->
            val before = Subscriptions.of(Subscriptions.find(purchases, emptyMap(), emptySet(), today), p)
            val now = Subscriptions.of(found, p)
            assertEquals(listOf(before?.merchant, before?.cents, before?.period, before?.last), listOf(now?.merchant, now?.cents, now?.period, now?.last))
        }
    }

    @Test fun aCopiedPurchaseReadsAsItsTextDoes() = purchases.forEach { p ->
        val copy = p.copy(groupRule = true).copy(brandName = "Made up")
        val (shop, category) = Spending.parseShop(p.text)
        assertEquals(listOf(shop, category, category ?: shop, p.date, p.usuallyEssential), listOf(copy.merchant, copy.category, copy.group, copy.date, copy.usuallyEssential))
        assertEquals("Made up", copy.brand)
        assertTrue(copy.essential)
    }

    @Test fun appsByDayAreTheSameAsEachDayOnItsOwn() {
        val r = Random(5)
        val apps = (1..60).map { "App $it" }
        val usage = listOf("phone", "mac", "tv").associateWith { dates.filter { r.nextInt(5) > 0 }.associateWith { List(r.nextInt(12)) { apps[r.nextInt(60)] to 1_000L * r.nextInt(9_000) }.toMap() } }
        val shown = apps.associateWith { if (it.endsWith("3")) "App 3" else it }
        val byDay = AppGroups.byDay(usage, shown)
        dates.forEach { date ->
            val before = AppGroups.byApp(usage, shown) { it == date }
            assertEquals(before, byDay[date].orEmpty())
            assertEquals(before.keys.toList(), byDay[date].orEmpty().keys.toList())
        }
    }

    @Test fun lastVisitsAreTheSameAsEachPlaceOnItsOwn() {
        val last = PlaceList.lastVisits(days.values)
        assertTrue(last.size > 290)
        (0 until 310).forEach { id ->
            assertEquals(PlaceList.lastVisit(days.values.flatMap { d -> d.stretches.filter { it.place == id }.map { it.start to it.end } }), last[id])
        }
    }

    @Test fun daysAtAPlaceAreTheSameAsEachPlaceOnItsOwn() {
        val went = PlaceList.wentOn(days)
        (0 until 310).forEach { id ->
            assertEquals(days.filter { (_, day) -> PlaceMath.wentTo(day.stretches.filter { it.place == id }.sumOf { it.ms }) }.keys, went[id].orEmpty())
        }
    }
}
