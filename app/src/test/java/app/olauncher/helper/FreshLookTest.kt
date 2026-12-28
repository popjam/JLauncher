package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshLookTest {

    private var clock = 0L
    private var refreshes = mutableListOf<Long>()
    private var lists = 0

    private fun look(answer: () -> FreshLook.Listing<String>?) = FreshLook(
        now = { clock },
        list = { lists++; answer() },
        refresh = { refreshes += clock },
        pause = { ms -> assertTrue(ms > 0); clock += ms },
    )

    private val complete = FreshLook.Listing<String>(null, false)
    private val loading = FreshLook.Listing<String>(null, true)
    private val there = FreshLook.Listing("issue", false)

    @Test
    fun `a file in the first list is used at once`() {
        assertEquals("issue", look { there }.find(30_000, true).found)
        assertEquals(1, lists)
        assertEquals(0L, clock)
        assertTrue(refreshes.isEmpty())
    }

    @Test
    fun `an old list that says it is complete is asked for again`() {
        val result = look { if (refreshes.isNotEmpty() && clock >= 6_000) there else complete }.find(30_000, true)
        assertEquals("issue", result.found)
        assertEquals(0L, refreshes.first())
        assertTrue(clock in 6_000..10_000)
    }

    @Test
    fun `a list still loading is waited for without asking again`() {
        val result = look { if (clock >= 3_000) there else loading }.find(30_000, true)
        assertEquals("issue", result.found)
        assertTrue(refreshes.isEmpty())
    }

    @Test
    fun `a file that never shows up ends at the limit`() {
        val result = look { complete }.find(30_000, true)
        assertNull(result.found)
        assertTrue(result.sure)
        assertEquals(30_000L, clock)
        assertEquals(3, refreshes.size)
    }

    @Test
    fun `no list or one still loading at the limit is not sure`() {
        assertFalse(look { loading }.find(10_000, true).sure)
        assertFalse(look { null }.find(10_000, true).sure)
        assertTrue(refreshes.isEmpty())
    }

    @Test
    fun `without asking again a complete list is the answer`() {
        assertTrue(look { complete }.find(15_000, false).sure)
        assertFalse(look { null }.find(15_000, false).sure)
        assertEquals(0L, clock)
        assertTrue(refreshes.isEmpty())
    }
}
