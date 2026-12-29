package app.olauncher.assistant

import app.olauncher.assistant.AssistantRules.Code
import app.olauncher.assistant.AssistantRules.Guard
import app.olauncher.assistant.AssistantRules.LockState
import app.olauncher.assistant.AssistantRules.Unlocked
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.ZoneOffset

class AssistantRulesTest {

    private val now = 1_800_000_000_000L
    private val off = LockState(on = false, open = true, timedEnd = null, stamp = "off", changingApps = false, hiddenApps = false)
    private val locked = LockState(on = true, open = false, timedEnd = null, stamp = "s1", changingApps = false, hiddenApps = false)

    private fun refused(block: () -> Unit): AssistantRules.Refused? = try {
        block(); null
    } catch (r: AssistantRules.Refused) {
        r
    }

    @Test
    fun parsesCommands() {
        val json = JSONObject().put("-b", JSONObject().put("id", "c2").put("at", now).put("op", "setting.set")
            .put("args", JSONObject().put("id", "home.clock").put("value", "off")).put("from", "assistant").put("expect", "on")
            .put("unlocked", JSONObject().put("plan", "p1").put("at", now).put("lockdownStamp", "s1")))
            .put("-a", JSONObject().put("at", now).put("op", "apps.hide"))
            .put("-c", JSONObject().put("at", now))
        val list = AssistantRules.commands(json)
        assertEquals(listOf("-a", "-b"), list.map { it.pushId })
        assertEquals("-a", list[0].id)
        assertFalse(list[0].hasExpect)
        val c = list[1]
        assertEquals("c2", c.id)
        assertEquals("home.clock", c.args.getString("id"))
        assertTrue(c.hasExpect)
        assertEquals("on", c.expect)
        assertEquals(Unlocked("p1", now, "s1"), c.unlocked)
    }

    @Test
    fun oldCommandsAreSkipped() {
        val c = AssistantRules.parse("x", JSONObject().put("op", "a").put("at", now - AssistantRules.MAX_AGE_MS - 1))!!
        assertTrue(AssistantRules.tooOld(c, now))
        assertFalse(AssistantRules.tooOld(c.copy(at = now - 1000), now))
        assertTrue(AssistantRules.tooOld(c.copy(at = 0), now))
    }

    @Test
    fun ranIdsAreKeptThirtyDays() {
        val ran = mapOf("a" to now - AssistantRules.KEEP_MS - 1, "b" to now - 1000)
        assertEquals(setOf("b"), AssistantRules.prune(ran, now).keys)
        assertEquals(ran, AssistantRules.ran(AssistantRules.writeRan(ran)))
        assertEquals(emptyMap<String, Long>(), AssistantRules.ran("not json"))
    }

    @Test
    fun guardNoneAndStricterAlwaysRun() {
        assertNull(refused { AssistantRules.check(locked.copy(timedEnd = now + 1000), Guard.NONE) })
    }

    @Test
    fun looseningIsRefusedWhileAnyLockIsOn() {
        assertNull(refused { AssistantRules.check(off, Guard.LOOSENS) })
        listOf(locked, locked.copy(open = true), off.copy(held = true)).forEach { state ->
            val r = refused { AssistantRules.check(state, Guard.LOOSENS) }!!
            assertEquals(Code.LOCKDOWN, r.code)
            assertEquals(AssistantRules.Messages.HELD, r.message)
        }
        assertNull(refused { AssistantRules.check(off.copy(held = true), Guard.CHANGING_APPS) })
    }

    @Test
    fun timedLockdownRefusesWithItsEnd() {
        val end = java.time.LocalDateTime.of(2027, 1, 15, 22, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val r = refused { AssistantRules.check(locked.copy(timedEnd = end), Guard.LOOSENS, ZoneOffset.UTC) }!!
        assertEquals(Code.LOCKDOWN, r.code)
        assertEquals("Can't change during a timed lockdown (until 22:30).", r.message)
        assertEquals("timed", r.extra["reason"])
        assertEquals(end, r.extra["until"])
        assertEquals("timed", AssistantRules.result(false, now, r.code, r.message, extra = r.extra).get("reason"))
    }

    @Test
    fun hardGuards() {
        assertEquals(Code.LOCKDOWN, refused { AssistantRules.check(locked.copy(changingApps = true), Guard.CHANGING_APPS) }!!.code)
        assertNull(refused { AssistantRules.check(locked, Guard.CHANGING_APPS) })
        assertEquals(Code.LOCKDOWN, refused { AssistantRules.check(locked.copy(hiddenApps = true), Guard.HIDDEN_APPS) }!!.code)
        assertEquals(Code.LOCKDOWN, refused { AssistantRules.check(locked.copy(changingApps = true), Guard.HIDDEN_APPS) }!!.code)
        val d = refused { AssistantRules.check(locked.copy(open = true), Guard.DEFENSIVE) }!!
        assertEquals(AssistantRules.Messages.DEFENSIVE, d.message)
        assertEquals("defensive", d.extra["reason"])
        assertNull(refused { AssistantRules.check(off, Guard.DEFENSIVE) })
    }

    @Test
    fun stampIsWhenLockdownLastChanged() {
        val a = AssistantRules.lockKey(true, 5, "MANUAL", false, 0, "x", listOf("s"))
        assertEquals(a, AssistantRules.lockKey(true, 5, "MANUAL", false, 0, "x", listOf("s")))
        assertTrue(a != AssistantRules.lockKey(true, 6, "MANUAL", false, 0, "x", listOf("s")))
        assertTrue(a != AssistantRules.lockKey(true, 5, "TIMER", true, 0, "x", listOf("s")))
        assertTrue(a != AssistantRules.lockKey(true, 5, "MANUAL", false, 9, "x", listOf("s")))
        assertTrue(a != AssistantRules.lockKey(true, 5, "MANUAL", false, 0, "y", listOf("s")))
        assertTrue(a != AssistantRules.lockKey(true, 5, "MANUAL", false, 0, "x", listOf("t")))
        assertEquals(AssistantRules.lockKey(false, 5, null, false, 0, "x", listOf("s")), AssistantRules.lockKey(false, 7, null, false, 0, "x", listOf("s")))
        assertEquals(100L, AssistantRules.nextStamp(a, a, 100L, now))
        assertEquals(now, AssistantRules.nextStamp(a, "other", 100L, now))
        assertEquals(now, AssistantRules.nextStamp(a, a, 0L, now))
    }

    @Test
    fun canonicalIgnoresKeyOrderAndNumberForm() {
        val a = JSONObject().put("b", 2).put("a", JSONArray().put(1.0).put("x"))
        val b = JSONObject().put("a", JSONArray().put(1).put("x")).put("b", 2L)
        assertEquals(AssistantRules.canonical(a), AssistantRules.canonical(b))
        assertEquals("{\"a\":[1,\"x\"],\"b\":2}", AssistantRules.canonical(a))
        assertEquals("null", AssistantRules.canonical(null))
        assertEquals(AssistantRules.hashOf(a), AssistantRules.hashOf(b))
    }

    @Test
    fun conflictsComparesValueOrHash() {
        fun cmd(expect: Any?) = AssistantRules.parse("p", JSONObject().put("op", "x").put("at", now).apply { if (expect != Unit) put("expect", expect ?: JSONObject.NULL) })!!
        assertFalse(AssistantRules.conflicts(cmd(Unit), "anything"))
        assertFalse(AssistantRules.conflicts(cmd("on"), "on"))
        assertTrue(AssistantRules.conflicts(cmd("on"), "off"))
        assertFalse(AssistantRules.conflicts(cmd(null), null))
        assertTrue(AssistantRules.conflicts(cmd(null), "x"))
        val place = JSONObject().put("name", "Home").put("id", 3)
        assertFalse(AssistantRules.conflicts(cmd(AssistantRules.hashOf(place)), JSONObject().put("id", 3).put("name", "Home")))
        assertTrue(AssistantRules.conflicts(cmd(AssistantRules.hashOf(place)), JSONObject().put("id", 3).put("name", "Work")))
        assertFalse(AssistantRules.conflicts(cmd(5), 5L))
    }

    @Test
    fun resultsCarryWhatChanged() {
        val ok = AssistantRules.result(true, now, before = "on", after = "off", tombstone = "t1")
        assertTrue(ok.getBoolean("ok"))
        assertEquals("on", ok.get("before"))
        assertEquals("t1", ok.get("tombstone"))
        assertFalse(ok.has("error"))
        val no = AssistantRules.result(false, now, Code.CONFLICT, AssistantRules.Messages.CONFLICT)
        assertEquals("conflict", no.get("error"))
        assertFalse(no.has("before"))
        assertEquals(JSONObject.NULL, AssistantRules.result(true, now).get("before"))
    }

    @Test
    fun onlyChangedAreasAreSent() {
        assertEquals(setOf("home", "money"), AssistantRules.changedAreas(mapOf("home" to "1", "money" to "2", "apps" to "3"), mapOf("home" to "0", "apps" to "3")))
    }

    @Test
    fun tamaAtMostEveryThirtyMinutes() {
        assertTrue(AssistantRules.tamaDue(0, now))
        assertFalse(AssistantRules.tamaDue(now - 60_000, now))
        assertTrue(AssistantRules.tamaDue(now - AssistantRules.TAMA_EVERY_MS, now))
    }

    @Test
    fun resultsOlderThanThirtyDaysArePruned() {
        assertEquals(setOf("a"), AssistantRules.oldResults(mapOf("a" to now - AssistantRules.KEEP_MS - 1, "b" to now), now))
    }

    @Test
    fun assistantWritesNeedTheSwitch() {
        assertTrue(AssistantRules.allowsAssistant("assistant", true))
        assertFalse(AssistantRules.allowsAssistant("assistant", false))
        assertTrue(AssistantRules.allowsAssistant("", false))
        assertTrue(AssistantRules.allowsAssistant("mac", false))
    }

    @Test
    fun tombstonesArePrunedAfterThirtyDays() {
        val all = JSONObject().put("old", JSONObject().put("at", now - AssistantRules.KEEP_MS - 1)).put("new", JSONObject().put("at", now - 1))
        val kept = TombstoneRules.prune(all, now)
        assertTrue(kept.has("new"))
        assertFalse(kept.has("old"))
    }

    @Test
    fun invalidAndMissingThrowRefusals() {
        try {
            AssistantRules.invalid("bad")
            fail()
        } catch (r: AssistantRules.Refused) {
            assertEquals(Code.INVALID, r.code)
        }
    }

    private fun cmd(push: String, id: String) = AssistantRules.Command(push, id, now, "x", JSONObject(), "assistant", false, null, null)

    @Test
    fun resultsThatFailToSendAreSentAgainAndTheirCommandsKept() {
        val commands = listOf(cmd("-a", "1"), cmd("-b", "2"))
        val pending = mapOf("1" to "{}", "2" to "{}")
        assertEquals(pending, AssistantRules.unanswered(pending, sent = false, sentIds = setOf("1", "2")))
        assertEquals(emptyList<String>(), AssistantRules.removable(commands, setOf("1", "2"), sent = false))
        assertEquals(mapOf("2" to "{}"), AssistantRules.unanswered(pending, sent = true, sentIds = setOf("1")))
        assertEquals(listOf("-a", "-b"), AssistantRules.removable(commands, setOf("1", "2"), sent = true))
        assertEquals(listOf("-a"), AssistantRules.removable(commands, setOf("1"), sent = true))
    }
}
