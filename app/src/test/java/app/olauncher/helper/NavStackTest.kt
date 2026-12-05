package app.olauncher.helper

import app.olauncher.helper.NavStack.Page
import app.olauncher.helper.NavStack.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class NavStackTest {

    private val home = Page(1, "")
    private val lists = 2
    private val place = 3
    private val shop = 4
    private val stat = 5
    private val day = 6

    @Test
    fun pushesWhatIsNotOnTheStack() {
        val stack = listOf(home, Page(lists, "stats"))
        assertEquals(Step.Push, NavStack.step(stack, Page(stat, "mood")))
        assertEquals(stack + Page(stat, "mood"), NavStack.apply(stack, Page(stat, "mood")))
    }

    @Test
    fun loopGoesBackInsteadOfPilingUp() {
        // place A → shop → place A
        var stack = listOf(home, Page(place, "7"))
        stack = NavStack.apply(stack, Page(shop, "Cafe"))
        stack = NavStack.apply(stack, Page(place, "7"))
        assertEquals(listOf(home, Page(place, "7")), stack)
        // ... and round again, still no pile
        stack = NavStack.apply(stack, Page(shop, "Cafe"))
        stack = NavStack.apply(stack, Page(place, "7"))
        assertEquals(listOf(home, Page(place, "7")), stack)
    }

    @Test
    fun sameDestinationOtherKeyIsPushed() {
        val stack = listOf(home, Page(place, "7"), Page(shop, "Cafe"))
        assertEquals(Step.Push, NavStack.step(stack, Page(place, "8")))
    }

    @Test
    fun goesBackToTheTopmostCopy() {
        val stack = listOf(home, Page(place, "7"), Page(shop, "Cafe"), Page(place, "8"), Page(day, "2026-11-30"))
        assertEquals(Step.PopTo(3), NavStack.step(stack, Page(place, "8")))
        assertEquals(Step.PopTo(1), NavStack.step(stack, Page(place, "7")))
        assertEquals(stack.take(2), NavStack.apply(stack, Page(place, "7")))
    }

    @Test
    fun swipeUpToAParentListBelowIsBack() {
        // Stats list → Mood: swiping up to the Stats list is the same as Back
        val stack = listOf(home, Page(lists, "stats"), Page(stat, "mood"))
        assertEquals(Step.PopTo(1), NavStack.step(stack, Page(lists, "stats")))
    }

    @Test
    fun swipeUpToAParentListNotOnTheStackPushesIt() {
        // The beach house, held on a day page: swiping up pushes Places, and back from it returns to the beach house
        val stack = listOf(home, Page(lists, "stats"), Page(stat, "mood"), Page(day, "2026-11-30"), Page(place, "3"))
        val after = NavStack.apply(stack, Page(lists, "places"))
        assertEquals(stack + Page(lists, "places"), after)
        assertEquals(Page(place, "3"), after[after.size - 2])
    }

    @Test
    fun theTopItselfStaysPut() {
        val stack = listOf(home, Page(stat, "mood"))
        assertEquals(Step.PopTo(1), NavStack.step(stack, Page(stat, "mood")))
        assertEquals(stack, NavStack.apply(stack, Page(stat, "mood")))
    }

    @Test
    fun argsKeyIgnoresTransientArgumentsAndOrder() {
        val a = NavStack.argsKey(mapOf("page" to "stats", "highlight" to "x", "swipeBack" to 1), setOf("highlight", "swipeBack"))
        val b = NavStack.argsKey(linkedMapOf("swipeBack" to -1, "page" to "stats"), setOf("highlight", "swipeBack"))
        assertEquals(a, b)
        assertEquals("a=1,2&b=", NavStack.argsKey(linkedMapOf("b" to null, "a" to intArrayOf(1, 2)), emptySet()))
    }
}
