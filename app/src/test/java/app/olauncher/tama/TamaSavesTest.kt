package app.olauncher.tama

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TamaSavesTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun unreadableSlotsAreKeptAsCopies() {
        val dir = folder.newFolder("tama-exp")
        File(dir, "save-a.tama").writeText("a")
        TamaSaves.keepUnreadable(dir)
        assertEquals("a", File(dir, "save-a.tama.unreadable").readText())
        assertEquals("a", File(dir, "save-a.tama").readText())
        assertFalse(File(dir, "save-b.tama.unreadable").exists())
    }
}
