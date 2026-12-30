package app.olauncher.helper

import app.olauncher.helper.AssistantLockdown.Shut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantLockdownTest {

    private val on = setOf(AssistantLockdown.PKG, "com.reddit")

    @Test
    fun blockedInLockdownAndOpenInABreak() {
        assertEquals(Shut.ON_BREAKS_OPEN, AssistantLockdown.shut(true, false, true, on, emptySet()))
        assertNull(AssistantLockdown.shut(true, true, true, on, emptySet()))
        assertNull(AssistantLockdown.shut(false, false, true, on, on))
    }

    @Test
    fun hardOrWithoutBreaksItNeverOpens() {
        assertEquals(Shut.ALWAYS, AssistantLockdown.shut(true, true, true, on, on))
        assertEquals(Shut.ALWAYS, AssistantLockdown.shut(true, false, false, on, emptySet()))
    }

    @Test
    fun openUnlessTicked() {
        assertNull(AssistantLockdown.shut(true, false, true, setOf("com.reddit"), emptySet()))
    }

    private fun list(phone: Boolean = false, mac: Boolean = false) = AssistantLockdown.switched(
        AssistantLockdown.switched(emptyMap(), Lockdown.Device.PHONE, phone, 1L), Lockdown.Device.MAC, mac, 1L)

    private fun held(state: BlockItems.State, device: Lockdown.Device = Lockdown.Device.PHONE) =
        BlockItems.setState(emptyMap(), BlockItems.Kind.APP, AssistantLockdown.NAME, device, state, 1L, pkg = AssistantLockdown.PKG)

    @Test
    fun switchedPerDevice() {
        val items = list(phone = true)
        assertTrue(AssistantLockdown.ticked(items, Lockdown.Device.PHONE))
        assertFalse(AssistantLockdown.ticked(items, Lockdown.Device.MAC))
        assertFalse(AssistantLockdown.ticked(items, Lockdown.Device.TV))
        val both = AssistantLockdown.switched(items, Lockdown.Device.MAC, true, 2L)
        assertTrue(AssistantLockdown.ticked(both, Lockdown.Device.PHONE))
        assertTrue(AssistantLockdown.ticked(both, Lockdown.Device.MAC))
    }

    @Test
    fun turningOnAHeldEntryKeepsItHeld() {
        val items = held(BlockItems.State.HARD)
        assertEquals(items, AssistantLockdown.switched(items, Lockdown.Device.PHONE, true, 5L))
    }

    @Test
    fun noLooseningWhileALockIsOn() {
        listOf(BlockItems.State.ON to BlockItems.State.OFF, BlockItems.State.HARD to BlockItems.State.ON,
            BlockItems.State.HARD to BlockItems.State.OFF).forEach { (old, new) ->
            assertTrue(AssistantLockdown.refusesChange(AssistantLockdown.ID, old, new, true))
            assertFalse(AssistantLockdown.refusesChange(AssistantLockdown.ID, old, new, false))
        }
        assertFalse(AssistantLockdown.refusesChange(AssistantLockdown.ID, BlockItems.State.OFF, BlockItems.State.ON, true))
        assertFalse(AssistantLockdown.refusesChange(AssistantLockdown.ID, BlockItems.State.ON, BlockItems.State.HARD, true))
        assertFalse(AssistantLockdown.refusesChange("a_reddit", BlockItems.State.ON, BlockItems.State.OFF, true))
    }

    @Test
    fun theMacCannotUntickItWhileALockIsOn() {
        val local = list(phone = true, mac = true)
        val off = AssistantLockdown.switched(AssistantLockdown.switched(local, Lockdown.Device.PHONE, false, 9L), Lockdown.Device.MAC, false, 9L)
        assertTrue(RemoteRules.assistantLoosens(local, off))
        val kept = RemoteRules.keepAssistant(local, off, 10L)
        assertTrue(AssistantLockdown.ticked(kept, Lockdown.Device.PHONE))
        assertTrue(AssistantLockdown.ticked(kept, Lockdown.Device.MAC))
        assertFalse(RemoteRules.assistantLoosens(off, local))
        assertFalse(RemoteRules.assistantLoosens(emptyMap(), off))
    }

    @Test
    fun matchingKeepsTheMacSwitchAndAddsNoTv() {
        val items = BlockItems.matched(list(phone = true, mac = true).mapValues { (_, it) -> it.copy(tv = true, tvName = "x") })
        val item = items.getValue(AssistantLockdown.ID)
        assertTrue(item.phone)
        assertTrue(item.mac)
        assertFalse(item.tv)
        assertEquals(emptySet<String>(), BlockItems.macApps(items))
        assertEquals(1, BlockItems.macCount(items))
        assertEquals(item, BlockItems.perDevice(items, 20L).getValue(AssistantLockdown.ID))
    }

    @Test
    fun itsKeyIsTheToolsKey() {
        assertEquals("a_assistantchat", BlockItems.idFor(BlockItems.Kind.APP, AssistantLockdown.NAME))
    }

    @Test
    fun theWebPagesPath() {
        assertTrue(AssistantLockdown.blocksPath("http://100.64.0.3:3773/assistant"))
        assertTrue(AssistantLockdown.blocksPath("100.64.0.3:3773/assistant?x=1"))
        assertFalse(AssistantLockdown.blocksPath("100.64.0.3:3773/"))
        assertFalse(AssistantLockdown.blocksPath("100.64.0.3:3773/assistants"))
        assertFalse(AssistantLockdown.blocksPath(null))
    }
}
