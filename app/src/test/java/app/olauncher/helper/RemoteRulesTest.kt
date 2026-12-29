package app.olauncher.helper

import app.olauncher.helper.RemoteRules.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteRulesTest {

    private val off = State(on = false, never = true, timed = false, held = false)
    private val never = State(on = true, never = true, timed = false, held = true)
    private val timed = State(on = true, never = false, timed = true, held = true)
    private val plain = State(on = true, never = false, timed = false, held = true)

    @Test
    fun endsAreRefusedUnderNeverAndAlwaysFromTheAssistant() {
        assertTrue(RemoteRules.refusesEnd(never, false))
        assertFalse(RemoteRules.refusesEnd(plain, false))
        assertFalse(RemoteRules.refusesEnd(off, false))
        listOf(never, timed, plain, off.copy(held = true)).forEach { assertTrue(RemoteRules.refusesEnd(it, true)) }
        assertFalse(RemoteRules.refusesEnd(off, true))
    }

    @Test
    fun looseningIsRefusedUnderNeverOrATimer() {
        assertTrue(RemoteRules.refusesLoosening(never, false))
        assertTrue(RemoteRules.refusesLoosening(timed, false))
        assertFalse(RemoteRules.refusesLoosening(plain, false))
        assertTrue(RemoteRules.refusesLoosening(plain, true))
        assertFalse(RemoteRules.refusesLoosening(off, false))
    }

    private fun loosens(key: String, old: String, new: String) = RemoteRules.loosens(key, old, new, 40)

    @Test
    fun whatLoosens() {
        assertTrue(loosens(RemoteSettings.SCHEDULES, "127:1320:420", ""))
        assertFalse(loosens(RemoteSettings.SCHEDULES, "127:1320:420", "127:1260:420"))
        assertTrue(loosens(RemoteSettings.TRIGGERS, "TOTAL:180:420:7", "TOTAL:240:420:7"))
        assertTrue(loosens(RemoteSettings.TRIGGERS, "TOTAL:180:420:7", ""))
        assertFalse(loosens(RemoteSettings.TRIGGERS, "TOTAL:180:420:7", "TOTAL:120:420:7"))
        assertFalse(loosens(RemoteSettings.TRIGGERS, "", "TOTAL:120:420:7"))
        assertTrue(loosens(RemoteSettings.CHALLENGE, "NEVER:0", "WAIT:1440"))
        assertFalse(loosens(RemoteSettings.CHALLENGE, "TAPS:10000", "NEVER:0"))
        assertTrue(loosens(RemoteSettings.PHRASE, "a long phrase", "short"))
        assertTrue(loosens(RemoteSettings.BREAKS, Breaks.Config(minutes = 5).encode(), Breaks.Config(minutes = 10).encode()))
        assertFalse(loosens(RemoteSettings.BREAKS, Breaks.Config(minutes = 10).encode(), Breaks.Config(minutes = 5).encode()))
    }

    @Test
    fun theStricterItemStaysAndTheNewStricterOneComes() {
        val local = BlockItems.block(emptyMap(), BlockItems.Kind.SITE, "a.com", true, 10)
        val remote = BlockItems.block(BlockItems.block(local, BlockItems.Kind.SITE, "a.com", false, 20), BlockItems.Kind.SITE, "b.com", true, 20)
        val joined = BlockItems.mergeAll(local, remote)
        assertTrue(RemoteRules.itemsLoosen(local, joined))
        val kept = RemoteRules.strictest(local, joined, 30)
        assertFalse(RemoteRules.itemsLoosen(local, kept))
        assertTrue(kept.getValue("s_a,com").mac)
        assertEquals(30, kept.getValue("s_a,com").macAt)
        assertTrue(kept.getValue("s_b,com").phone)
        assertEquals(kept, BlockItems.mergeAll(remote, kept))
    }
}
