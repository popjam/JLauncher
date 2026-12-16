package app.olauncher.tama

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TamaExperimentsTest {

    private val json = """
        {"version": 1, "retired": [3], "experiments": [
            {"id": 0, "key": "double_points", "name": "Double points", "about": "Games give twice the shop points."},
            {"id": 5, "key": "no_name", "name": "", "about": ""},
            {"key": "no_id", "name": "Skipped"}
        ]}
    """

    @Test
    fun processNameChoosesTheCore() {
        assertSame(TamaCore.EXP, TamaCore.forProcess("app.olauncher:tamaexp"))
        assertSame(TamaCore.MAIN, TamaCore.forProcess("app.olauncher"))
        assertSame(TamaCore.MAIN, TamaCore.forProcess(null))
        assertSame(TamaCore.MAIN, TamaCore.forProcess(""))
    }

    @Test
    fun theTwoCoresShareNothing() {
        assertTrue(TamaCore.MAIN.isMain)
        assertFalse(TamaCore.EXP.isMain)
        assertEquals("tama", TamaCore.MAIN.library)
        assertEquals("tama_exp", TamaCore.EXP.library)
        assertFalse(TamaCore.MAIN.dir == TamaCore.EXP.dir)
        assertFalse(TamaCore.MAIN.prefsFile == TamaCore.EXP.prefsFile)
        assertFalse(TamaCore.MAIN.arrangementFile == TamaCore.EXP.arrangementFile)
        assertEquals("tama/play", TamaCore.MAIN.playPath)
        assertEquals("tama/experimental", TamaCore.EXP.playPath)
    }

    @Test
    fun parsesTheJsonById() {
        val catalog = TamaExperiments.parse(json)
        assertEquals(setOf(0, 5), catalog.keys)
        assertEquals("Double points", catalog.getValue(0).name)
        assertEquals("double_points", catalog.getValue(0).key)
        assertEquals("Games give twice the shop points.", catalog.getValue(0).about)
    }

    @Test
    fun missingOrBrokenJsonIsEmpty() {
        assertTrue(TamaExperiments.parse(null).isEmpty())
        assertTrue(TamaExperiments.parse("").isEmpty())
        assertTrue(TamaExperiments.parse("not json").isEmpty())
        assertTrue(TamaExperiments.parse("""{"version": 1}""").isEmpty())
    }

    @Test
    fun mergeFollowsTheCoreAndNamesWhatTheJsonLacks() {
        val catalog = TamaExperiments.parse(json)
        val entries = TamaExperiments.merge(listOf(5, 0, 9), { it == 0 }, catalog)
        // The core's order; a blank name shows the key; an id the json doesn't have shows as its id
        assertEquals(listOf(5, 0, 9), entries.map { it.id })
        assertEquals(listOf("no_name", "Double points", "#9"), entries.map { it.name })
        assertEquals(listOf(false, true, false), entries.map { it.on })
        assertEquals("Games give twice the shop points.", entries[1].about)
        assertEquals("", entries[2].about)
    }

    @Test
    fun idsOnlyTheJsonHasAreNotShown() {
        val entries = TamaExperiments.merge(listOf(0), { false }, TamaExperiments.parse(json))
        assertEquals(listOf(0), entries.map { it.id })
        assertTrue(TamaExperiments.merge(emptyList(), { false }, TamaExperiments.parse(json)).isEmpty())
    }

    @Test
    fun repeatedCoreIdsShowOnce() {
        assertEquals(listOf(0), TamaExperiments.merge(listOf(0, 0), { false }, emptyMap()).map { it.id }.map { 0 }.distinct())
        assertEquals(1, TamaExperiments.merge(listOf(0, 0), { false }, emptyMap()).size)
    }
}
