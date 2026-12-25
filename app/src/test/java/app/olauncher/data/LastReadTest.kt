package app.olauncher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class LastReadTest {

    private val lock = Any()

    private fun whileHeld(work: () -> Unit) {
        val held = CountDownLatch(1)
        val done = CountDownLatch(1)
        val writer = thread { synchronized(lock) { held.countDown(); done.await(10, TimeUnit.SECONDS) } }
        assertTrue(held.await(10, TimeUnit.SECONDS))
        try { work() } finally { done.countDown(); writer.join() }
    }

    private fun finishes(work: () -> Unit): Boolean {
        val t = thread(isDaemon = true, block = work)
        t.join(1_000)
        return !t.isAlive
    }

    @Test
    fun whatIsInMemoryIsReadWhileAWriteHoldsTheLock() {
        val last = LastRead<Int, String>()
        last.keep(1, "kept")
        var got: String? = null
        whileHeld { assertTrue(finishes { got = last.get(lock, { 1 }) { error("read") } }) }
        assertEquals("kept", got)
    }

    @Test
    fun askingWhatIsKnownNeverWaitsOrReads() {
        val last = LastRead<Int, String>()
        whileHeld { assertTrue(finishes { assertNull(last.known { true }) }) }
        last.keep(1, "kept")
        whileHeld { assertTrue(finishes { assertEquals("kept", last.known { true }) }) }
        assertNull(last.known { it == 2 })
    }

    @Test
    fun aFirstReadWaitsForTheWrite() {
        val last = LastRead<Int, String>()
        whileHeld { assertFalse(finishes { last.get(lock, { 1 }) { "read" } }) }
    }

    @Test
    fun aChangedFileIsReadOnceMore() {
        val last = LastRead<Int, String>()
        var stamp = 1
        var reads = 0
        val get = { last.get(lock, { stamp }) { "read ${++reads}" } }
        assertEquals("read 1", get())
        assertEquals("read 1", get())
        stamp = 2
        assertEquals("read 2", get())
    }
}
