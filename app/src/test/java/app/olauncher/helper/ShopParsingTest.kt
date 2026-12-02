package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

class ShopParsingTest {

    private fun shop(text: String) = Spending.parseShop(text)

    @Test
    fun commBankShopStopsAtItsSentence() {
        assertEquals("eBay" to "Shopping", shop("\$12.45 spent at eBay on Shopping. So far this month you've spent \$312.40 on Shopping."))
        assertEquals("eBay" to "Shopping", shop("CommBank · \$12.45 spent at eBay on Shopping. So far this month you've spent \$312.40."))
        assertEquals("Coles Online" to null, shop("\$84.10 spent at Coles Online. So far this month you've spent \$500.00 on groceries."))
        assertEquals("Google Australia" to "Entertainment", shop("\$0.29 spent at Google Australia on Entertainment."))
        // Without a full stop, and with a shop whose name has "on" in it
        assertEquals("Bread on Bay" to "Dining out", shop("\$9.50 spent at Bread on Bay on Dining out"))
        // Dots inside a name aren't the end of the sentence
        assertEquals("Amazon.com.au" to "Shopping", shop("\$45.00 spent at Amazon.com.au on Shopping. So far this month…"))
    }

    @Test
    fun walletShopIsTheTitle() {
        assertEquals("Milkrun Bella Vista" to null, shop("Milkrun Bella Vista · \$12.34"))
        assertEquals("Gong Cha" to null, shop("\$5 · Gong Cha"))
        assertEquals("Milkrun" to null, shop("Google Wallet · Milkrun · \$12.34 with Visa ••1234"))
        assertEquals("Milkrun" to null, shop("Paid \$12.34 at Milkrun."))
    }

    @Test
    fun purchasesUseTheFixedNames() {
        val p = Spending.Purchase(0L, 1245, Spending.COMMBANK, "CommBank · \$12.45 spent at eBay on Shopping. So far this month you've spent \$300.", "k")
        assertEquals("eBay", p.merchant)
        assertEquals("Shopping", p.category)
        assertEquals("Shopping", p.group)
        assertEquals("eBay", p.brand)
        assertEquals("Milkrun", p.copy(brandName = "Milkrun").brand)
    }

    @Test
    fun manualEntriesUseTheirTitleAndCategory() {
        val refund = Spending.Purchase(0L, -4000, Spending.MANUAL, "Kmart", "manual:1", manualCategory = "Shopping")
        assertTrue(refund.manual)
        assertEquals("Kmart", refund.merchant)
        assertEquals("Shopping", refund.category)
        assertFalse(refund.essential)
        val groceries = Spending.Purchase(0L, 2000, Spending.MANUAL, "Market", "manual:2", manualCategory = "Groceries")
        assertTrue(groceries.essential)
        assertNull(Spending.Purchase(0L, 2000, Spending.MANUAL, "Cash", "manual:3").category)
    }

    @Test
    fun refundsLowerTheWeek() {
        val monday = LocalDate.of(2026, 11, 30)
        // $50 spent and a $40 refund the same week
        assertEquals(1000L, Spending.weekSpentCents(mapOf(monday to 5000L, monday.plusDays(1) to -4000L), monday))
    }

    @Test
    fun oldLeakedNamesMoveToFixedOnes() {
        val (groups, shops) = Spending.renames(listOf(
            "CommBank · \$12.45 spent at eBay on Shopping. So far this month you've spent \$300.",
            "CommBank · \$84.10 spent at Coles Online. So far this month you've spent \$500.",
            "CommBank · \$5.20 spent at Single O on Dining out.",
        ))
        assertEquals("Shopping", groups["Shopping. So far this month you've spent \$300"])
        assertEquals("Coles Online", shops["Coles Online. So far this month you've spent \$500"])
        assertEquals("Coles Online", groups["Coles Online. So far this month you've spent \$500"])
        // Read the same both ways: nothing to move
        assertFalse(groups.containsKey("Dining out"))
        assertFalse(shops.containsKey("Single O"))
        // A rule already under the new name is kept
        val moved = Spending.renamed(mapOf("Shopping. So far" to true, "Shopping" to false, "Health" to true), mapOf("Shopping. So far" to "Shopping"))
        assertEquals(mapOf("Shopping" to false, "Health" to true), moved)
    }

    @Test
    fun deletedPurchasesDontComeBack() {
        val deleted = listOf(Triple("0|com.commbank.netbank|7", 1_000_000L, 1245L))
        // The same notification again
        assertTrue(Spending.wasDeleted(deleted, "0|com.commbank.netbank|7", 1_000_500L, 1245L))
        // Google Wallet's for the same purchase, a few minutes on
        assertTrue(Spending.wasDeleted(deleted, "0|wallet|3", 1_000_000L + 4 * 60_000L, 1245L))
        // Another purchase of another amount, or the same amount a day later
        assertFalse(Spending.wasDeleted(deleted, "0|com.commbank.netbank|8", 1_000_000L, 999L))
        assertFalse(Spending.wasDeleted(deleted, "0|com.commbank.netbank|9", 1_000_000L + 86_400_000L, 1245L))
    }
}

class ShopGroupsTest {

    @Test
    fun namesThatStartTheSameGroup() {
        val groups = ShopGroups.resolve(listOf("Milkrun Bella Vista", "Milkrun Newtown", "Woolworths Marrickville", "Woolworths Metro Newtown", "Kmart"))
        assertEquals("Milkrun", groups["Milkrun Bella Vista"])
        assertEquals("Milkrun", groups["Milkrun Newtown"])
        assertEquals("Woolworths", groups["Woolworths Metro Newtown"])
        assertEquals("Kmart", groups["Kmart"])
    }

    @Test
    fun aShopOnItsOwnLosesItsSuburb() {
        val groups = ShopGroups.resolve(listOf("Milkrun Bella Vista", "Kmart", "Aldi Marrickville", "Single O Surry Hills", "Hotel Sydney", "Bourke Street Bakery"))
        assertEquals("Milkrun", groups["Milkrun Bella Vista"])
        assertEquals("Aldi", groups["Aldi Marrickville"])
        assertEquals("Single O", groups["Single O Surry Hills"])
        assertEquals("Kmart", groups["Kmart"])
        // Not when what's left is a common word, or the place is part of the name
        assertEquals("Hotel Sydney", groups["Hotel Sydney"])
        assertEquals("Bourke Street Bakery", groups["Bourke Street Bakery"])
    }

    @Test
    fun caseAndPunctuationAndBranchNumbersDontMatter() {
        val groups = ShopGroups.resolve(listOf("WOOLWORTHS 1234", "Woolworths", "Dan Murphy's", "DAN MURPHYS 4471 NSW"))
        assertEquals("Woolworths", groups["WOOLWORTHS 1234"])
        assertEquals("Dan Murphy's", groups["DAN MURPHYS 4471 NSW"])
        assertEquals("milkrun", ShopGroups.normalise("MILKRUN  Bella-Vista Pty Ltd"))
    }

    @Test
    fun commonFirstWordsDontGroup() {
        val groups = ShopGroups.resolve(listOf("The Henson", "The Rocks Cafe", "Cafe Ish", "Cafe Sydney", "Two Chaps", "Two Good"))
        groups.forEach { (name, group) -> assertEquals(name, group) }
        // Two words in common do
        assertEquals("The Henson", ShopGroups.resolve(listOf("The Henson", "The Henson Newtown"))["The Henson Newtown"])
    }

    @Test
    fun mergedByHandAndSplitApart() {
        val names = listOf("Milkrun Bella Vista", "Milkrun Newtown", "Milk Run Cafe", "Kmart")
        // Merged into a name of the Milkrun group: counts as Milkrun
        val merged = ShopGroups.resolve(names, merges = mapOf("Milk Run Cafe" to "Milkrun Newtown"))
        assertEquals("Milkrun", merged["Milk Run Cafe"])
        // Split: each on its own, and the merge gone with it
        val split = ShopGroups.resolve(names, apart = setOf("Milkrun Bella Vista", "Milkrun Newtown"))
        assertEquals("Milkrun Bella Vista", split["Milkrun Bella Vista"])
        assertEquals("Milkrun Newtown", split["Milkrun Newtown"])
        // A loop of merges doesn't hang
        val loop = ShopGroups.resolve(listOf("A shop", "B shop"), merges = mapOf("A shop" to "B shop", "B shop" to "A shop"))
        assertEquals(2, loop.size)
    }
}

class MoneyMathTest {

    @Test
    fun bucketsByPeriod() {
        val week = MoneyMath.buckets(PeriodMode.Span.WEEK, LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 7))
        assertEquals(7, week.size)
        val month = MoneyMath.buckets(PeriodMode.Span.MONTH, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))
        assertEquals(30, month.size)
        val year = MoneyMath.buckets(PeriodMode.Span.YEAR, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1))
        assertEquals(12, year.size)
        assertEquals(LocalDate.of(2026, 3, 1) to LocalDate.of(2026, 4, 1), year[2])
        // Everything: months, or years once it's long
        assertEquals(7, MoneyMath.buckets(PeriodMode.Span.ALL, LocalDate.of(2026, 6, 15), LocalDate.of(2026, 12, 3)).size)
        assertEquals(4, MoneyMath.buckets(PeriodMode.Span.ALL, LocalDate.of(2023, 6, 15), LocalDate.of(2026, 12, 3)).size)
    }

    @Test
    fun sumsPerBucket() {
        val buckets = MoneyMath.buckets(PeriodMode.Span.YEAR, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1))
        val sums = MoneyMath.sums(buckets, listOf(LocalDate.of(2026, 1, 5) to 500L, LocalDate.of(2026, 1, 31) to 250L, LocalDate.of(2026, 2, 1) to -100L))
        assertEquals(750L, sums[0])
        assertEquals(-100L, sums[1])
        assertEquals(0L, sums[11])
    }

    @Test
    fun habits() {
        val saturday = LocalDateTime.of(2026, 11, 28, 13, 20)
        val h = MoneyMath.habits(listOf(saturday to 1000L, saturday.plusWeeks(1) to 2000L, saturday.plusDays(2).withHour(9) to 3000L, saturday to -500L))
        assertEquals(3, h.visits)
        assertEquals(2000L, h.averageCents)
        assertEquals(DayOfWeek.SATURDAY, h.usualDay)
        assertEquals(13, h.usualHour)
        assertEquals(0, MoneyMath.habits(emptyList()).visits)
    }

    @Test
    fun jars() {
        // $300 a week is $42.85 a day
        assertEquals(4285L, MoneyMath.dayShare(30000))
        assertEquals(0.5f, MoneyMath.jar(2000, 4000).first, 0.001f)
        assertEquals(1f to true, MoneyMath.jar(5000, 4000))
        assertEquals(1f to false, MoneyMath.jar(4000, 4000))
        assertEquals(0f to false, MoneyMath.jar(-400, 4000))
    }
}
