package app.olauncher.helper

import app.olauncher.helper.BlockItems.Kind
import app.olauncher.helper.BlockItems.State
import app.olauncher.helper.Lockdown.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each device's switch is off, blocked or hardcore (blocked even on breaks), and new apps start blocked */
class HardcoreTest {

    private fun reddit(state: State, device: Device = Device.PHONE, now: Long = 10, from: Map<String, BlockItems.Item> = emptyMap()) =
        BlockItems.setState(from, Kind.SITE, "reddit.com", device, state, now)

    @Test
    fun eachDeviceHasItsOwnState() {
        var items = reddit(State.HARD, Device.PHONE)
        items = reddit(State.ON, Device.MAC, from = items)
        val item = items.values.single()
        assertEquals(State.HARD, BlockItems.state(item, Device.PHONE))
        assertEquals(State.ON, BlockItems.state(item, Device.MAC))
        assertEquals(State.OFF, BlockItems.state(item, Device.TV))
        assertEquals(setOf("reddit.com"), BlockItems.phoneHardSites(items))
        assertEquals(setOf("reddit.com"), BlockItems.phoneSites(items))
    }

    @Test
    fun turningADeviceOffTakesHardcoreWithIt() {
        val items = reddit(State.OFF, from = reddit(State.HARD))
        val item = items.values.single()
        assertFalse(item.phone)
        assertFalse(item.hard(Device.PHONE))
        // Blocked again by a plain tap, it isn't hardcore
        assertEquals(State.ON, BlockItems.state(reddit(State.ON, from = items).values.single(), Device.PHONE))
        // The old way of switching off does the same
        val viaSet = BlockItems.set(reddit(State.HARD), Kind.SITE, "reddit.com", phone = false, mac = null, now = 20)
        assertFalse(viaSet.values.single().phoneHard)
    }

    @Test
    fun hardcoreTravelsWithItsSwitchWhenCopiesMeet() {
        val start = reddit(State.ON)
        val madeHard = reddit(State.HARD, now = 20, from = start)
        val turnedOff = reddit(State.OFF, now = 15, from = start)
        val merged = BlockItems.mergeAll(madeHard, turnedOff)
        assertEquals(State.HARD, BlockItems.state(merged.values.single(), Device.PHONE))
        assertEquals(merged, BlockItems.mergeAll(turnedOff, madeHard))
    }

    @Test
    fun hardcoreSurvivesTheSharedList() {
        val items = reddit(State.HARD, Device.MAC)
        val back = BlockItems.decode(BlockItems.encode(items))
        assertEquals(State.HARD, BlockItems.state(back.values.single(), Device.MAC))
        // An item from before hardcore reads as only blocked
        val old = BlockItems.fromJson(org.json.JSONObject("""{"k":"site","n":"x.com","ph":true,"tph":1}"""))
        assertEquals(State.ON, BlockItems.state(old, Device.PHONE))
    }

    @Test
    fun onlyLessStrictLoosens() {
        assertTrue(BlockItems.loosens(State.HARD, State.ON))
        assertTrue(BlockItems.loosens(State.ON, State.OFF))
        assertTrue(BlockItems.loosens(State.HARD, State.OFF))
        assertFalse(BlockItems.loosens(State.OFF, State.HARD))
        assertFalse(BlockItems.loosens(State.ON, State.HARD))
        assertFalse(BlockItems.loosens(State.OFF, State.ON))
    }

    @Test
    fun hardcoreOnATvAppIsSentByItsTvName() {
        val items = BlockItems.setState(emptyMap(), Kind.APP, "YouTube", Device.TV, State.HARD, 5, tvName = "YouTube")
        assertEquals(setOf("YouTube"), BlockItems.tvHardApps(BlockItems.matched(items)))
        assertEquals(setOf("YouTube"), BlockItems.tvApps(BlockItems.matched(items)))
        // A hardcore switch for a device the app isn't on doesn't count
        val nowhere = BlockItems.setState(emptyMap(), Kind.APP, "Steam", Device.TV, State.HARD, 5)
        assertEquals(emptySet<String>(), BlockItems.tvHardApps(BlockItems.matched(nowhere)))
    }

    @Test
    fun appsInstalledAfterTheSwitchAreNewOnce() {
        assertTrue(NewApps.isNew(installed = 200, since = 100, pkg = "a", seen = emptySet()))
        assertFalse(NewApps.isNew(installed = 50, since = 100, pkg = "a", seen = emptySet()))
        // Blocked this way before: unblocking it sticks, even after reinstalling
        assertFalse(NewApps.isNew(installed = 300, since = 100, pkg = "a", seen = setOf("a")))
        // Never switched on
        assertFalse(NewApps.isNew(installed = 300, since = 0, pkg = "a", seen = emptySet()))
    }
}
