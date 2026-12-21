package app.olauncher.assistant

import app.olauncher.helper.Limits
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AssistantOpsTest {

    private fun roundTrip(before: Map<String, Any?>, after: Map<String, Any?>, now: Map<String, Any?> = after): Map<String, Any?> {
        val diff = JSONObject(PrefsDiff.diff(before, after).toString())
        val writes = PrefsDiff.restore(diff, now)
        val out = now.toMutableMap()
        writes.forEach { (k, v) -> if (v === PrefsDiff.REMOVE) out.remove(k) else out[k] = v }
        return out
    }

    @Test
    fun unchangedKeysAreLeftOut() {
        val d = PrefsDiff.diff(mapOf("a" to 1, "b" to "x"), mapOf("a" to 1, "b" to "y"))
        assertEquals(setOf("b"), d.keys().asSequence().toSet())
    }

    @Test
    fun valuesOfEveryTypeComeBack() {
        val before = mapOf<String, Any?>("s" to "one", "b" to true, "i" to 3, "l" to 4_000_000_000L, "f" to 1.5f)
        val after = mapOf<String, Any?>("s" to "two", "b" to false, "i" to 4, "l" to 5L, "f" to 2.5f)
        assertEquals(before, roundTrip(before, after))
    }

    @Test
    fun addedKeysAreRemovedAgainAndRemovedOnesReturn() {
        assertEquals(mapOf("old" to "x"), roundTrip(mapOf("old" to "x"), mapOf("new" to 2)))
    }

    @Test
    fun setsOnlyUndoTheirOwnChange() {
        val before = mapOf<String, Any?>("HIDDEN" to setOf("a"))
        val after = mapOf<String, Any?>("HIDDEN" to setOf("a", "b"))
        val laterElsewhere = mapOf<String, Any?>("HIDDEN" to setOf("a", "b", "c"))
        assertEquals(setOf("a", "c"), roundTrip(before, after, laterElsewhere)["HIDDEN"])
    }

    @Test
    fun aSetThatWasMissingGoesAwayAgain() {
        assertFalse("S" in roundTrip(emptyMap(), mapOf("S" to setOf("x"))))
    }

    @Test
    fun jsonMapsOnlyUndoTheirOwnKeys() {
        val before = mapOf<String, Any?>("manual" to """{"yt":"YouTube"}""")
        val after = mapOf<String, Any?>("manual" to """{"yt":"YouTube","smarttube":"YouTube"}""")
        val later = mapOf<String, Any?>("manual" to """{"yt":"YouTube","smarttube":"YouTube","x":"X"}""")
        val back = JSONObject(roundTrip(before, after, later)["manual"] as String)
        assertEquals(setOf("yt", "x"), back.keys().asSequence().toSet())
    }

    @Test
    fun aValueChangedSinceIsAConflict() {
        val diff = PrefsDiff.diff(mapOf("k" to "a"), mapOf("k" to "b"))
        try {
            PrefsDiff.restore(diff, mapOf("k" to "c"))
            fail("restored over a newer value")
        } catch (e: PrefsDiff.Conflict) {
        }
    }

    @Test
    fun aJsonKeyChangedSinceIsAConflict() {
        val diff = PrefsDiff.diff(mapOf("m" to """{"a":"1"}"""), mapOf("m" to """{"a":"2"}"""))
        try {
            PrefsDiff.restore(diff, mapOf("m" to """{"a":"3"}"""))
            fail("restored over a newer value")
        } catch (e: PrefsDiff.Conflict) {
        }
    }

    @Test
    fun homeSlotMovesShiftTheOthers() {
        assertEquals(listOf(2, 3, 1, 4), HomeSlots.moved(4, 1, 3))
        assertEquals(listOf(1, 4, 2, 3), HomeSlots.moved(4, 4, 2))
    }

    @Test
    fun limitDaysTakeOneOrSeven() {
        assertEquals(List(7) { 30 }, LimitOps.days(listOf("30"), "minutes"))
        assertEquals((1..7).toList(), LimitOps.days((1..7).map { "$it" }, "minutes"))
        assertEquals(null, LimitOps.days(null, "minutes"))
        for (bad in listOf(listOf("1", "2"), listOf("-1"), listOf("x"))) {
            try {
                LimitOps.days(bad, "minutes")
                fail("took $bad")
            } catch (r: AssistantRules.Refused) {
                assertEquals(AssistantRules.Code.INVALID, r.code)
            }
        }
    }

    @Test
    fun limitLoosening() {
        val strict = LimitOps.Limit(Limits.Rule.every(minutes = 30), paused = true, useFor = true)
        assertTrue(LimitOps.loosens(strict, strict.copy(rule = Limits.Rule.every(minutes = 60))))
        assertTrue(LimitOps.loosens(strict, strict.copy(rule = Limits.Rule())))
        assertTrue(LimitOps.loosens(strict, strict.copy(paused = false)))
        assertTrue(LimitOps.loosens(strict, strict.copy(useFor = false)))
        assertTrue(LimitOps.loosens(strict, strict.copy(rule = Limits.Rule.every(minutes = 30, gentle = true))))
        assertFalse(LimitOps.loosens(strict, strict.copy(rule = Limits.Rule.every(minutes = 15))))
        assertFalse(LimitOps.loosens(strict.copy(paused = false), strict))
    }

    @Test
    fun limitsRoundTripThroughJson() {
        val l = LimitOps.Limit(Limits.Rule((1..7).toList(), List(7) { 2 }, true), paused = true, useFor = false)
        assertEquals(l, LimitOps.Limit.of(JSONObject(l.json().toString())))
    }

    @Test
    fun slowAreasWaitUnlessForced() {
        val every = AssistantRules.SLOW_EVERY_MS
        assertTrue(AssistantRules.due(0L, 1_000L, every, false))
        assertFalse(AssistantRules.due(1_000L, 2_000L, every, false))
        assertTrue(AssistantRules.due(1_000L, 2_000L, every, true))
        assertTrue(AssistantRules.due(1_000L, 1_000L + every, every, false))
        assertTrue(AssistantRules.due(5_000L, 1_000L, every, false))
        assertTrue(AssistantRules.due(1_000L, 2_000L, 0L, false))
    }
}
