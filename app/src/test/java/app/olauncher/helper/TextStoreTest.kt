package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextStoreTest {

    private val store = TextStore(most = 3)

    @Test
    fun givesTextBackOnce() {
        assertTrue(store.remember("a", "typed", "", lasting = true))
        assertEquals("typed", store.take("a"))
        assertNull(store.take("a"))
    }

    @Test
    fun unchangedTextIsNotKept() {
        assertFalse(store.remember("a", "Gmail", "Gmail", lasting = true))
        assertNull(store.take("a"))
    }

    @Test
    fun aBoxEmptiedByHandComesBackEmpty() {
        store.remember("a", "", "Gmail", lasting = true)
        assertEquals("", store.take("a"))
    }

    @Test
    fun puttingTheOriginalBackForgets() {
        store.remember("a", "typed", "", lasting = true)
        assertTrue(store.remember("a", "", "", lasting = true))
        assertNull(store.take("a"))
    }

    @Test
    fun oldestGoesFirst() {
        for (k in listOf("a", "b", "c", "d")) store.remember(k, k, "", lasting = true)
        assertNull(store.take("a"))
        assertEquals("d", store.take("d"))
    }

    @Test
    fun onlyLastingTextIsWrittenDown() {
        store.remember("form", "typed", "", lasting = true)
        store.remember("search", "words", "", lasting = false)
        val again = TextStore()
        again.load(store.json())
        assertEquals("typed", again.take("form"))
        assertNull(again.take("search"))
    }

    @Test
    fun aBrokenFileIsIgnored() {
        store.load("not json")
        assertNull(store.take("a"))
    }
}
