package app.olauncher.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SafeFileTest {

    private val dir = Files.createTempDirectory("safe").toFile()
    private val file = File(dir, "a.json")
    private val previous = File(dir, "a.json.bak")

    @Test fun `the old file goes aside whole`() {
        SafeFile.replace(file, previous, "one", keepOld = true)
        assertFalse(previous.exists())
        SafeFile.replace(file, previous, "two", keepOld = true)
        SafeFile.replace(file, previous, "three", keepOld = true)
        assertEquals("three", file.readText())
        assertEquals("two", previous.readText())
        assertEquals(setOf("a.json", "a.json.bak"), dir.list()!!.toSet())
    }

    @Test fun `a file that can't be read never replaces the good copy`() {
        SafeFile.replace(file, previous, "good", keepOld = true)
        SafeFile.replace(file, previous, "bad", keepOld = true)
        SafeFile.replace(file, previous, "new", keepOld = false)
        assertEquals("new", file.readText())
        assertEquals("good", previous.readText())
    }
}
