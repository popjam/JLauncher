package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class RowStepsTest {

    private val posted = ArrayDeque<() -> Unit>()
    private var time = 0L
    private val built = mutableListOf<String>()
    private val steps = RowSteps({ posted.addLast(it) }, { time })

    private fun row(name: String) = steps.add { built += name; time += 4_000_000 }
    private fun frame() = posted.removeFirst()()

    @Test fun whatIsOnScreenComesFirstAndTheRestInFrames() {
        listOf("a", "b", "c", "d", "e").forEach(::row)
        steps.upTo(2)
        assertEquals(listOf("a", "b"), built)
        frame()
        assertEquals(listOf("a", "b", "c", "d"), built)
        frame()
        assertEquals(listOf("a", "b", "c", "d", "e"), built)
        assertEquals(0, posted.size)
    }

    @Test fun rowsInsideAPartComeBeforeTheRowsAfterIt() {
        steps.add { listOf("1", "2").forEach(::row) }
        row("after")
        steps.finish()
        assertEquals(listOf("1", "2", "after"), built)
    }

    @Test fun slowRowsStopAtTheTimeLimit() {
        listOf("a", "b", "c", "d").forEach(::row)
        steps.upTo(4, withinMs = 5)
        assertEquals(listOf("a", "b"), built)
    }

    @Test fun aNewDrawingDropsTheOldRows() {
        listOf("a", "b", "c").forEach(::row)
        steps.upTo(1)
        steps.clear()
        row("new")
        steps.upTo(0)
        while (posted.isNotEmpty()) frame()
        assertEquals(listOf("a", "new"), built)
    }
}
