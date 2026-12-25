package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class InOrderTest {

    private val waiting = ArrayDeque<Runnable>()
    private val seen = mutableListOf<String>()
    private val worker = InOrder { waiting.addLast(it) }

    @Test fun nothingRunsOnTheCallersThread() {
        worker.each(listOf("a")) { seen += it }
        worker.run({ seen += "b" })
        assertEquals(emptyList<String>(), seen)
    }

    @Test fun whatWasShowingComesBeforeWhatArrivesNextAndABadOneLosesNoOther() {
        worker.each(listOf("showing 1", "bad", "showing 2")) {
            check(it != "bad")
            seen += it
        }
        worker.run({ error("history") }, { seen += "history 2" })
        worker.run({ seen += "arrived" })
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
        assertEquals(listOf("showing 1", "showing 2", "history 2", "arrived"), seen)
    }
}
