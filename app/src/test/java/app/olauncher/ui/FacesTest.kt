package app.olauncher.ui

import app.olauncher.t3.Avatar
import app.olauncher.t3.AvatarDrawing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FacesTest {

    private fun drawing(n: Int) = AvatarDrawing(listOf(0xFF000000.toInt() + n), List(24) { "a".repeat(24) })

    @Test
    fun thePopupsSubjectPicksTheDrawing() {
        assertEquals("locked", Mascot.RESTRICTIVE.mood(false))
        assertEquals("needs-you", Mascot.WARNING.mood(false))
        assertEquals("needs-you", Mascot.QUESTION.mood(true))
        assertEquals("normal", Mascot.QUESTION.mood(false))
        assertEquals("normal", Mascot.SETTINGS.mood(true))
        assertEquals("landed", Mascot.SUCCESS.mood(true))
        assertNull(Mascot.CHECK_IN.mood(true))
    }

    @Test
    fun aMissingDrawingIsTheNormalOne() {
        val avatar = Avatar("x", "1", mapOf("normal" to drawing(1), "locked" to drawing(2)))
        assertEquals(drawing(2), avatar.drawing("locked"))
        assertEquals(drawing(1), avatar.drawing("landed"))
        assertNull(Avatar("x", "1", mapOf("locked" to drawing(2))).drawing("landed"))
    }

    @Test
    fun sizesAreWholePixelsPerCell() {
        assertEquals(72, Faces.fit(62))
        assertEquals(48, Faces.fit(43))
        assertEquals(144, Faces.fit(136))
        assertEquals(24, Faces.fit(5))
    }
}
