package app.olauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RowIconsTest {

    private val call = Regex("""\b(?:switch|segment|cycle|row|addRow|SettingRow|TextRow)\(\s*"([^"$]+)""")

    private val leftOut = setOf("none", "noBlocked", "noApps", "columns", "group:", "hidden.", "found.", "section.", "suggest:")

    private fun keys(): Set<String> = File("src/main/java/app/olauncher/ui").listFiles().orEmpty()
        .filter { "Settings" in it.name && !it.name.contains("Fake") || it.name.startsWith("Lockdown") }
        .flatMap { f -> call.findAll(f.readText()).map { it.groupValues[1] } }.toSet() - leftOut

    @Test
    fun everySettingHasAnIcon() {
        val keys = keys()
        assertTrue(keys.size > 100)
        assertEquals(emptyList<String>(), keys.filter { RowIcons.of(it) == null }.sorted())
    }

    @Test
    fun everyLockdownSectionHasAnIcon() =
        assertEquals(emptyList<String>(), LockdownBaseFragment.SECTIONS.filter { RowIcons.of("section.$it") == null })

    @Test
    fun everyIconIsEvenlyDrawn() {
        val known = RowIcons.known
        assertTrue(known.isNotEmpty())
        known.forEach { (key, grid) -> assertTrue(key, grid.trim('\n').lines().let { l -> l.size in 9..24 && l.map { it.length }.distinct().size == 1 }) }
    }

    @Test
    fun theLongestPrefixWins() {
        assertEquals(RowIcons.of("t3.inbox.quiet.from"), RowIcons.of("t3.inbox.quiet.to"))
        assertEquals(null, RowIcons.of("nothing like it"))
    }
}
