package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneAtATimeTest {

    private val waiting = mutableListOf<() -> Unit>()
    private val checks = OneAtATime { _, work -> waiting += work }

    @Test
    fun aSecondCheckWaitsForTheFirst() {
        assertTrue(checks.run("a") {})
        assertFalse(checks.run("b") {})
        waiting.removeAt(0)()
        assertTrue(checks.run("c") {})
    }

    @Test
    fun aPageThatHasGoneDoesntHoldTheNextCheck() {
        var page: (() -> Unit)? = {}
        var told = 0
        checks.run("a", done = { page?.invoke() }) {}
        page = null
        waiting.removeAt(0)()
        page = { told++ }
        assertTrue(checks.run("b", done = { page?.invoke() }) {})
        waiting.removeAt(0)()
        assertEquals(1, told)
    }

    @Test
    fun aCheckThatBreaksLetsTheNextOneRunAndStillReports() {
        var done = 0
        checks.run("a", done = { done++ }) { error("broken") }
        assertTrue(runCatching { waiting.removeAt(0)() }.isFailure)
        assertEquals(1, done)
        assertTrue(checks.run("b") {})
    }

    @Test
    fun aThreadThatCantStartLetsTheNextOneRun() {
        var refuse = true
        val some = OneAtATime { _, work -> if (refuse) throw OutOfMemoryError() else work() }
        assertTrue(runCatching { some.run("a") {} }.isFailure)
        refuse = false
        assertTrue(some.run("b") {})
        assertTrue(some.run("c") {})
    }
}
