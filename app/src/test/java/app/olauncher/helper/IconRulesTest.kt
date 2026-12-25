package app.olauncher.helper

import app.olauncher.helper.IconRules.Ask
import app.olauncher.helper.IconRules.Drawing
import app.olauncher.helper.IconRules.State
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconRulesTest {

    private fun grid(fill: Char) = List(11) { "$fill.........X" }.joinToString("\n")
    private val x = grid('X')
    private val dot = grid('.')
    private fun ask(id: String, pkg: String = "a", sent: Boolean = true) = Ask(id, pkg, "", "App", "", null, IconRules.signature(null), 1L, sent)
    private fun result(vararg pairs: Pair<String, Any>) = JSONObject().apply { pairs.forEach { put(it.first, it.second) } }

    @Test
    fun askingAgainReplacesTheFirst() {
        val asks = IconRules.add(IconRules.add(listOf(ask("1")), ask("2", sent = false)), ask("3"))
        assertEquals(listOf("1", "3"), asks.map { it.id })
        assertTrue(asks.first().cancelled)
        assertEquals("3", IconRules.of(asks, "a")?.id)
        assertNull(IconRules.of(IconRules.cancel(asks, "a"), "a"))
    }

    @Test
    fun statesFollowTheRequest() {
        val now = 1_000_000L
        assertEquals(State.SENDING, IconRules.state(ask("1", sent = false), now))
        assertEquals(State.WAITING, IconRules.state(ask("1"), now))
        assertEquals(State.DRAWING, IconRules.state(ask("1").copy(takenAt = 5, takenSeen = now - 1000), now))
        assertEquals(State.WAITING, IconRules.state(ask("1").copy(takenAt = 5, takenSeen = now - IconRules.LEASE_MS), now))
        assertEquals(State.FAILED, IconRules.state(ask("1").copy(error = "No"), now))
    }

    @Test
    fun resultsAreTakenOnce() {
        val step = IconRules.step(listOf(ask("1"), ask("2", "b"), ask("3", "c"), ask("4", "d")), result("3" to result("takenAt" to 7)),
            result("1" to result("ok" to true, "grid" to x, "color" to "#F0625A"), "2" to result("ok" to false, "error" to "Too plain")), 50L, "None")
        assertEquals(listOf("1"), step.done.map { it.ask.id })
        assertEquals(Drawing(x, "#F0625A"), step.done.first().drawing)
        assertEquals(listOf("1", "2"), step.drop)
        assertEquals(listOf("2", "3", "4"), step.asks.map { it.id })
        assertEquals("Too plain", step.asks[0].error)
        assertEquals(50L, step.asks[1].takenSeen)
        assertFalse(step.asks[2].sent)
    }

    @Test
    fun aBrokenDrawingIsAFailure() {
        val step = IconRules.step(listOf(ask("1")), null, result("1" to result("ok" to true, "grid" to "X")), 1L, "None")
        assertTrue(step.done.isEmpty())
        assertEquals("None", step.asks.single().error)
    }

    @Test
    fun anIconChosenMeanwhileStays() {
        assertTrue(IconRules.fits(ask("1"), null))
        assertTrue(IconRules.fits(ask("1"), HomeLook.AppIcon(count = false)))
        assertFalse(IconRules.fits(ask("1"), HomeLook.AppIcon(icon = "cart")))
    }

    @Test
    fun goingBackStepsThroughTheDrawings() {
        val kept = IconRules.remember(IconRules.remember(emptyList(), Drawing(x, null)), Drawing(dot, "#F0625A"))
        val newest = IconRules.drawn(HomeLook.AppIcon(count = false), kept.first())
        val older = IconRules.back(newest, kept)!!
        assertEquals(x, older.grid)
        assertFalse(older.count)
        assertNull(IconRules.back(older, kept)!!.grid)
        assertNull(IconRules.back(HomeLook.AppIcon(), emptyList()))
        assertEquals(kept, IconRules.readDrawings(IconRules.writeDrawings(mapOf("a" to kept)))["a"])
    }

    @Test
    fun asksReadBackAsWritten() {
        val asks = listOf(ask("1").copy(words = "a \"cat\"", was = x, takenAt = 3, takenSeen = 4), ask("2", "b").copy(user = "U10", error = "No", cancelled = true))
        assertEquals(asks, IconRules.read(IconRules.write(asks)))
        assertEquals("b|U10", asks[1].key)
        assertTrue(IconRules.read("junk").isEmpty())
    }

    @Test
    fun onlyAppsInstalledSinceAreDrawnByThemselves() {
        assertTrue(IconRules.wantsAuto("a", 20, 10, false, emptyList()))
        assertFalse(IconRules.wantsAuto("a", 5, 10, false, emptyList()))
        assertFalse(IconRules.wantsAuto("a", 20, 0, false, emptyList()))
        assertFalse(IconRules.wantsAuto("a", 20, 10, true, emptyList()))
        assertFalse(IconRules.wantsAuto("a", 20, 10, false, listOf("a")))
    }

    @Test
    fun aRowsRequestSaysNothingAboutTheRow() {
        val pkg = IconRules.rowPackage("salt", "placePageFragment|4")
        val ask = IconRules.rowAsk("1", pkg, "placePageFragment|4", " a red house ", null, 9L)
        val sent = IconRules.payload(ask)
        assertEquals("row", sent.getString("kind"))
        assertEquals("a red house", sent.getString("label"))
        assertEquals(pkg, sent.getString("package"))
        assertFalse(sent.toString().contains("placePage"))
        assertEquals(ask, IconRules.read(IconRules.write(listOf(ask))).single())
    }

    @Test
    fun anAppsRequestIsAsBefore() {
        assertFalse(IconRules.payload(ask("1")).has("kind"))
        assertEquals("", IconRules.read(IconRules.write(listOf(ask("1")))).single().thing)
    }

    @Test
    fun aRowsPackageIsSteadyAndSalted() {
        val pkg = IconRules.rowPackage("salt", "a")
        assertEquals(pkg, IconRules.rowPackage("salt", "a"))
        assertTrue(Regex("row\\.[0-9a-f]{16}").matches(pkg))
        assertFalse(pkg == IconRules.rowPackage("other", "a"))
        assertFalse(pkg == IconRules.rowPackage("salt", "b"))
    }
}
