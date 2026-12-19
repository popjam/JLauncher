package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class ArrangementTest {

    @Test
    fun nothingSavedKeepsTheNaturalOrder() {
        assertEquals(listOf("a", "b", "c"), Arrangement.merge(listOf("a", "b", "c"), emptyList()))
    }

    @Test
    fun savedOrderWins() {
        assertEquals(listOf("c", "a", "b"), Arrangement.merge(listOf("a", "b", "c"), listOf("c", "a", "b")))
    }

    @Test
    fun goneKeysAreDroppedAndRepeatsIgnored() {
        assertEquals(listOf("b", "a"), Arrangement.merge(listOf("a", "b"), listOf("x", "b", "b", "a")))
    }

    @Test
    fun aNewKeyGoesAfterTheOneItFollowsNaturally() {
        // "n" comes after "b" naturally, so it goes after "b" wherever "b" was moved
        assertEquals(listOf("c", "b", "n", "a"), Arrangement.merge(listOf("a", "b", "n", "c"), listOf("c", "b", "a")))
    }

    @Test
    fun aNewFirstKeyGoesFirst() {
        assertEquals(listOf("n", "c", "a"), Arrangement.merge(listOf("n", "a", "c"), listOf("c", "a")))
    }

    @Test
    fun movedPutsAKeyBeforeAnotherOrLast() {
        assertEquals(listOf("b", "a", "c"), Arrangement.moved(listOf("a", "b", "c"), "b", "a"))
        assertEquals(listOf("b", "c", "a"), Arrangement.moved(listOf("a", "b", "c"), "a", null))
        assertEquals(listOf("b", "c", "a"), Arrangement.moved(listOf("a", "b", "c"), "a", "gone"))
    }

    @Test
    fun aRenamedCardKeepsItsPlace() {
        assertEquals("Spent,30 days,Top shops", Arrangement.renamedKey("Spent,This month,Top shops", "This month", "30 days"))
        assertEquals("30 days", Arrangement.renamedKey("This month", "This month", "30 days"))
        // Nothing to change
        assertEquals(null, Arrangement.renamedKey("Spent,Top shops", "This month", "30 days"))
        assertEquals(null, Arrangement.renamedKey(null, "This month", "30 days"))
        assertEquals("Spent,30 days", Arrangement.renamedKey("Spent,This month,30 days", "This month", "30 days"))
    }

    @Test
    fun aDragKeepsTheOrderOfRowsNotShownNow() {
        val saved = listOf("cpu:mac", "mem:mac", "cpu:pc", "mem:pc")
        assertEquals(listOf("mem:pc", "cpu:pc", "cpu:mac", "mem:mac"), Arrangement.dragged(saved, listOf("mem:pc", "cpu:pc")))
        assertEquals(listOf("mem:mac", "cpu:mac", "mem:pc", "cpu:pc"),
            Arrangement.merge(listOf("mem:mac", "cpu:mac"), Arrangement.dragged(saved, listOf("mem:mac", "cpu:mac"))) +
                Arrangement.merge(listOf("cpu:pc", "mem:pc"), listOf("mem:pc", "cpu:pc")))
    }
}
