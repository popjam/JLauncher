package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WalksTest {

    @get:Rule val folder = TemporaryFolder()

    private val minute = 60_000L
    private val start = 40L * 24 * 3600_000

    @Test
    fun oneCountAMinuteInTheOrderTheyCame() {
        val file = folder.newFile()
        Walks.counted(file, start, 100L)
        Walks.counted(file, start + 1_000L, 104L)
        Walks.counted(file, start + minute, 150L)
        Walks.counted(file, start + 2 * minute, 190L)
        assertEquals(listOf(start to 100L, start + minute to 150L, start + 2 * minute to 190L), Walks.samples(file, start, start + hour))
        assertEquals(listOf(start + minute to 150L), Walks.samples(file, start + minute, start + 2 * minute))
    }

    @Test
    fun aLongFileLosesOnlyItsOldCounts() {
        val file = folder.newFile()
        val old = "${start - 36L * 24 * 3600_000} 1\n"
        file.writeText(old.repeat(1_500_000 / old.length + 1) + "${start - minute} 7\n")
        Walks.counted(file, start + 5 * minute, 9L)
        assertEquals(listOf(start - minute to 7L, start + 5 * minute to 9L), Walks.samples(file, 0L, start + hour))
        assertTrue(file.length() < 100)
    }

    @Test
    fun aMissingFileHasNoCounts() = assertTrue(Walks.samples(java.io.File(folder.root, "none"), 0L, start).isEmpty())

    private val hour = 60 * minute
}
