package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Test

class T3LinesTest {

    @Test
    fun `half a line scrolls to the nearer whole one`() {
        assertEquals(30, T3Lines.snap(y = 40, top = 30, bottom = 60, end = 210))
        assertEquals(60, T3Lines.snap(y = 45, top = 30, bottom = 60, end = 210))
        assertEquals(30, T3Lines.snap(y = 30, top = 30, bottom = 60, end = 210))
    }

    @Test
    fun `the end stays the end`() {
        assertEquals(210, T3Lines.snap(y = 210, top = 210, bottom = 240, end = 210))
        assertEquals(55, T3Lines.snap(y = 50, top = 30, bottom = 60, end = 55))
        assertEquals(0, T3Lines.snap(y = 30, top = 30, bottom = 60, end = -30))
    }

    @Test
    fun `the line being typed is never cut`() {
        assertEquals(60, T3Lines.showing(y = 30, bottom = 60, room = 80, cursorTop = 90, cursorBottom = 120))
        assertEquals(30, T3Lines.showing(y = 30, bottom = 60, room = 90, cursorTop = 90, cursorBottom = 120))
    }
}
