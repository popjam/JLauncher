package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecretStoreTest {

    private var now = 1_000L
    private val store = SecretStore { now }
    private val page = Any()
    private val rebuilt = Any()

    private fun fill() {
        store.arrive("k", page)
        store.write("k", "user", "sam")
        store.write("k", "pass", "made-up")
    }

    @Test
    fun survivesSeveralTripsAway() {
        fill()
        repeat(4) {
            store.leave("k", page, 5_000)
            now += 4_999
            store.arrive("k", page)
            assertEquals("sam", store.read("k", "user"))
            assertEquals("made-up", store.read("k", "pass"))
        }
    }

    @Test
    fun goneAfterTheLimit() {
        fill()
        store.leave("k", page, 5_000)
        assertEquals(5_000L, store.sweep())
        now += 5_000
        assertEquals("", store.read("k", "user"))
        assertEquals(0, store.size)
        assertNull(store.sweep())
    }

    @Test
    fun noLimitWhileShown() {
        fill()
        now += 10_000_000
        assertEquals("sam", store.read("k", "user"))
    }

    @Test
    fun aRebuiltPageKeepsTheValuesInEitherOrder() {
        fill()
        store.arrive("k", rebuilt)
        store.leave("k", page, 5_000)
        now += 60_000
        assertEquals("sam", store.read("k", "user"))
        store.leave("k", rebuilt, 5_000)
        store.arrive("k", page)
        assertEquals("sam", store.read("k", "user"))
    }

    @Test
    fun droppedOnceSentAndLateTypingIsIgnored() {
        fill()
        store.drop("k")
        store.write("k", "user", "late")
        store.leave("k", page, 5_000)
        assertEquals("", store.read("k", "user"))
        assertEquals(0, store.size)
    }

    @Test
    fun clearingABoxForgetsIt() {
        fill()
        store.write("k", "user", "")
        store.leave("k", page, 5_000)
        store.arrive("k", page)
        assertEquals("", store.read("k", "user"))
        assertEquals("made-up", store.read("k", "pass"))
    }

    @Test
    fun onlyRequestsStillWaitingAreKept() {
        for (k in listOf("request|a", "request|b", "sheet|c")) {
            store.arrive(k, page)
            store.write(k, "", k)
        }
        store.retain("request|", setOf("request|b"))
        assertEquals("", store.read("request|a", ""))
        assertEquals("request|b", store.read("request|b", ""))
        assertEquals("sheet|c", store.read("sheet|c", ""))
    }

    @Test
    fun requestsDoNotMix() {
        fill()
        store.arrive("other", page)
        assertEquals("", store.read("other", "user"))
    }

    @Test
    fun nothingTypedLeavesNothing() {
        store.arrive("k", page)
        store.leave("k", page, 5_000)
        assertEquals(0, store.size)
    }
}
