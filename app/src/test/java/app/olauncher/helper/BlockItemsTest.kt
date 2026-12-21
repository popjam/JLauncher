package app.olauncher.helper

import app.olauncher.helper.BlockItems.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockItemsTest {

    @Test
    fun theLaterChangeToEachSwitchWins() {
        val start = BlockItems.set(emptyMap(), Kind.SITE, "reddit.com", phone = true, mac = true, now = 10)
        // The phone turns the Mac off at 20; the Mac turns the phone off at 15
        val phoneCopy = BlockItems.set(start, Kind.SITE, "reddit.com", phone = null, mac = false, now = 20)
        val macCopy = BlockItems.set(start, Kind.SITE, "reddit.com", phone = false, mac = null, now = 15)
        val merged = BlockItems.mergeAll(phoneCopy, macCopy)
        val item = merged.values.single()
        assertFalse(item.phone)
        assertFalse(item.mac)
        assertEquals(merged, BlockItems.mergeAll(macCopy, phoneCopy))
    }

    @Test
    fun theSameAppOnBothIsOneItem() {
        val phone = BlockItems.set(emptyMap(), Kind.APP, "Discord", phone = true, mac = null, now = 5, pkg = "com.discord")
        val mac = BlockItems.set(emptyMap(), Kind.APP, "discord", phone = null, mac = true, now = 6, bundle = "com.hnc.Discord")
        val item = BlockItems.mergeAll(phone, mac).values.single()
        assertEquals("com.discord", item.pkg)
        assertEquals("com.hnc.Discord", item.bundle)
        assertTrue(item.phone && item.mac)
        assertEquals(setOf("com.discord"), BlockItems.phoneApps(mapOf(item.id to item)))
        assertEquals(setOf("com.hnc.Discord"), BlockItems.macApps(mapOf(item.id to item)))
    }

    @Test
    fun theTvHasItsOwnSwitch() {
        val phone = BlockItems.set(emptyMap(), Kind.APP, "YouTube", phone = true, mac = null, now = 5, pkg = "com.google.android.youtube")
        val tv = BlockItems.set(phone, Kind.APP, "YouTube", phone = null, mac = null, now = 9, tv = true, tvName = "YouTube")
        // A copy from before the TV was blocked doesn't undo it
        val item = BlockItems.mergeAll(tv, phone).values.single()
        assertTrue(item.tv && item.phone)
        assertEquals(setOf("YouTube"), BlockItems.tvApps(mapOf(item.id to item)))
        assertEquals(tv, BlockItems.decode(BlockItems.encode(tv)))
        // Switched on for the phone only, it isn't blocked on the TV
        val phoneOnly = BlockItems.matched(BlockItems.set(emptyMap(), Kind.APP, "Netflix", phone = true, mac = null, now = 1, tvName = "Netflix"))
        assertEquals(emptySet<String>(), BlockItems.tvApps(phoneOnly))
    }

    @Test
    fun eachDeviceBlocksWhatsSwitchedOnForItWhereItCan() {
        var items = BlockItems.set(emptyMap(), Kind.SITE, "youtube.com", phone = false, mac = true, now = 1)
        items = BlockItems.set(items, Kind.APP, "Instagram", phone = true, mac = null, now = 1, pkg = "com.instagram.android")
        items = BlockItems.set(items, Kind.APP, "Slack", phone = null, mac = true, now = 1, bundle = "com.tinyspeck.slackmacgap", tv = true)
        val matched = BlockItems.matched(items)
        assertEquals(emptySet<String>(), BlockItems.phoneSites(matched))
        assertEquals(setOf("youtube.com"), BlockItems.macSites(matched))
        assertEquals(setOf("com.instagram.android"), BlockItems.phoneApps(matched))
        assertEquals(setOf("com.tinyspeck.slackmacgap"), BlockItems.macApps(matched))
        // Slack isn't on the TV, so its TV switch blocks nothing
        assertEquals(emptySet<String>(), BlockItems.tvApps(matched))
        assertTrue(items.values.all { it.shown })
    }

    @Test
    fun aListFromBeforeBlocksAsItDidThen() {
        // Before, an item was blocked on every device as its latest change left it
        var old = BlockItems.set(emptyMap(), Kind.SITE, "reddit.com", phone = false, mac = true, now = 1)
        old = BlockItems.set(old, Kind.APP, "YouTube", phone = true, mac = null, now = 1, pkg = "com.google.android.youtube", tvName = "YouTube")
        old = BlockItems.block(old, Kind.APP, "Discord", true, now = 5, pkg = "com.discord")
        old = BlockItems.set(old, Kind.APP, "Discord", phone = null, mac = false, now = 6)
        val each = BlockItems.perDevice(old, now = 100)
        val reddit = each.getValue(BlockItems.idFor(Kind.SITE, "reddit.com"))
        assertTrue(reddit.phone && reddit.mac && reddit.tv)
        assertEquals(100L, reddit.phoneAt)
        assertEquals(1L, reddit.macAt)
        val youtube = each.getValue(BlockItems.idFor(Kind.APP, "YouTube"))
        assertTrue(youtube.phone && youtube.mac && youtube.tv)
        // The Mac's later change turned Discord off
        assertFalse(each.getValue(BlockItems.idFor(Kind.APP, "Discord")).shown)
        assertEquals(each, BlockItems.perDevice(each, now = 200))
    }

    @Test
    fun blockingSwitchesEveryDeviceTogether() {
        val on = BlockItems.block(emptyMap(), Kind.APP, "Discord", true, now = 5, pkg = "com.discord")
        val item = on.values.single()
        assertTrue(item.phone && item.mac && item.tv)
        // Unblocking takes it off everywhere, even where the Mac had switched it on
        val macOn = BlockItems.set(on, Kind.APP, "Discord", phone = null, mac = true, now = 6)
        val off = BlockItems.block(macOn, Kind.APP, "Discord", false, now = 7)
        assertFalse(BlockItems.blocked(off.values.single()))
        assertTrue(BlockItems.matched(off).values.none { it.shown })
    }

    @Test
    fun appsAreFoundOnTheMacAndTheTvByName() {
        val items = BlockItems.block(emptyMap(), Kind.APP, "Netflix", true, now = 1, pkg = "com.netflix.mediaclient")
        val effective = BlockItems.effective(items, mapOf("com.netflix.Netflix" to "Netflix"), listOf("netflix", "Plex"))
        assertEquals(setOf("com.netflix.Netflix"), BlockItems.macApps(effective))
        assertEquals(setOf("netflix"), BlockItems.tvApps(effective))
        // Without them, only the phone
        val alone = BlockItems.effective(items, emptyMap(), emptyList())
        assertEquals(emptySet<String>(), BlockItems.macApps(alone) + BlockItems.tvApps(alone))
    }

    @Test
    fun idsAreSafeForTheDatabase() {
        assertEquals("s_reddit,com", BlockItems.idFor(Kind.SITE, "reddit.com"))
        assertEquals("a_googlechrome", BlockItems.idFor(Kind.APP, "Google Chrome"))
        assertTrue(BlockItems.idFor(Kind.APP, "!!").startsWith("a_x"))
    }

    @Test
    fun itemsSurviveBeingWrittenAndReadBack() {
        var items = BlockItems.set(emptyMap(), Kind.SITE, "x.com", phone = true, mac = false, now = 3)
        items = BlockItems.set(items, Kind.APP, "Slack", phone = null, mac = true, now = 4, bundle = "com.tinyspeck.slackmacgap")
        assertEquals(items, BlockItems.decode(BlockItems.encode(items)))
        assertEquals(items, BlockItems.changed(items, emptyMap()))
        assertEquals(emptyMap<String, BlockItems.Item>(), BlockItems.changed(items, items))
    }

    @Test
    fun oneDeviceCanBeUnblockedAlone() {
        val added = BlockItems.block(emptyMap(), Kind.APP, "YouTube", true, now = 10, pkg = "com.google.android.youtube", tvName = "YouTube")
        val tvOff = BlockItems.set(added, Kind.APP, "YouTube", phone = null, mac = null, now = 20, tv = false)
        val merged = BlockItems.mergeAll(added, tvOff)
        val matched = BlockItems.matched(merged)
        assertEquals(setOf("com.google.android.youtube"), BlockItems.phoneApps(matched))
        assertEquals(emptySet<String>(), BlockItems.tvApps(matched))
        assertTrue(merged.values.single().shown)
    }

    @Test
    fun aReleaseChannelIsTheSameApp() {
        assertEquals(BlockItems.idFor(Kind.APP, "T3 Code"), BlockItems.idFor(Kind.APP, "T3 Code (Beta)"))
        assertEquals(BlockItems.idFor(Kind.APP, "Chrome"), BlockItems.idFor(Kind.APP, "Chrome Beta"))
        assertEquals("betaseries", BlockItems.key("BetaSeries"))
        assertEquals("beta", BlockItems.key("Beta"))
        assertEquals("x", BlockItems.key("(X)"))
    }

    /** The shared list as it was: the phone's T3 Code and the Mac's T3 Code (Beta) as two items, each only blockable on its own device */
    private val twoCopies = """{
        "a_t3code": {"k":"app","n":"T3 Code","p":"com.t3tools.t3code","m":"","ph":true,"tph":300,"mc":false,"tmc":0,"t":"","tv":false,"ttv":0},
        "a_t3codebeta": {"k":"app","n":"T3 Code (Beta)","p":"","m":"com.t3tools.t3code","ph":true,"tph":100,"mc":true,"tmc":200,"t":"","tv":true,"ttv":100}
    }"""

    @Test
    fun copiesUnderOldKeysBecomeOneItem() {
        val items = BlockItems.decode(twoCopies)
        val item = items.values.single()
        assertEquals("a_t3code", item.id)
        assertEquals("T3 Code", item.name)
        assertEquals("com.t3tools.t3code", item.pkg)
        assertEquals("com.t3tools.t3code", item.bundle)
        assertTrue(item.phone && item.mac)
        assertEquals(300L, item.phoneAt)
        assertEquals(setOf("com.t3tools.t3code"), BlockItems.phoneApps(items))
        assertEquals(setOf("com.t3tools.t3code"), BlockItems.macApps(items))
        // Only the old key is to go; what's really under the item's own key is the phone's copy
        assertEquals(setOf("a_t3codebeta"), BlockItems.staleKeys(twoCopies))
        assertEquals(setOf("a_t3code"), BlockItems.decodeExact(twoCopies).keys)
        assertTrue(BlockItems.changed(items, BlockItems.decodeExact(twoCopies)).containsKey("a_t3code"))
    }

    @Test
    fun theMergedNameIsTheSameEitherWay() {
        val phone = BlockItems.Item(Kind.APP, "T3 Code", pkg = "p")
        val mac = BlockItems.Item(Kind.APP, "T3 Code (Beta)", bundle = "b")
        assertEquals("T3 Code", BlockItems.merge(phone, mac).name)
        assertEquals("T3 Code", BlockItems.merge(mac, phone).name)
        val a = BlockItems.Item(Kind.APP, "Chrome Beta", bundle = "b")
        val b = BlockItems.Item(Kind.APP, "Chrome", bundle = "c")
        assertEquals(BlockItems.merge(a, b).name, BlockItems.merge(b, a).name)
    }

    @Test
    fun aMacAppWithThePhonesIdIsKnown() {
        val items = BlockItems.set(emptyMap(), Kind.APP, "Thing", phone = true, mac = true, now = 1, pkg = "com.same.id")
        val known = BlockItems.known(items, mapOf("com.same.id" to "Something Else"), emptyList())
        assertEquals("com.same.id", known.values.single().bundle)
    }

    @Test
    fun youtubeReVancedIsYouTubeOnTheTv() {
        val items = BlockItems.set(emptyMap(), Kind.APP, "YouTube ReVanced", phone = true, mac = true, now = 1, pkg = "app.revanced.android.youtube")
        val known = BlockItems.known(items, emptyMap(), listOf("YouTube", "SmartTube"))
        assertEquals("YouTube", known.values.single().tvName)
        val smartTube = BlockItems.set(emptyMap(), Kind.APP, "SmartTube", phone = true, mac = null, now = 1, pkg = "org.smarttube.stable")
        assertEquals("SmartTube", BlockItems.known(smartTube, emptyMap(), listOf("YouTube", "SmartTube")).values.single().tvName)
        assertEquals("YouTube", BlockItems.known(smartTube, emptyMap(), listOf("YouTube")).values.single().tvName)
    }

    @Test fun t3CodeAndT3ModAreOneItem() {
        assertEquals(BlockItems.idFor(Kind.APP, "T3 Code"), BlockItems.idFor(Kind.APP, "T3 Mod"))
        val items = BlockItems.set(emptyMap(), Kind.APP, "T3 Code", phone = true, mac = true, now = 1, pkg = "com.t3tools.t3code")
        assertEquals("com.t3tools.t3mod", BlockItems.known(items, emptyMap(), emptyList()).values.single().bundle)
        assertEquals("com.t3tools.t3mod", BlockItems.known(items, mapOf("com.t3tools.t3mod" to "T3 Mod"), emptyList()).values.single().bundle)
        assertEquals(setOf("com.t3tools.t3mod"), BlockItems.macApps(BlockItems.effective(items, emptyMap(), emptyList())))
        val other = BlockItems.set(emptyMap(), Kind.APP, "Discord", phone = true, mac = true, now = 1, pkg = "com.discord")
        assertEquals(null, BlockItems.known(other, emptyMap(), emptyList()).values.single().bundle)
    }

    @Test
    fun assistantBlockItemMergesFields() {
        val items = BlockItems.set(emptyMap(), Kind.APP, "Discord", phone = true, mac = false, now = 1, pkg = "com.discord")
        val key = items.keys.single()
        val off = BlockItems.withFields(items, key, org.json.JSONObject().put("ph", false).put("tph", 5).put("mc", true).put("tmc", 5))
        assertEquals(false, off.getValue(key).phone)
        assertEquals(true, off.getValue(key).mac)
        assertEquals("com.discord", off.getValue(key).pkg)
        val added = BlockItems.withFields(items, "s_reddit,com", org.json.JSONObject().put("k", "site").put("n", "reddit.com").put("ph", true).put("tph", 9))
        assertEquals(2, added.size)
        assertEquals(true, added.getValue("s_reddit,com").phone)
        assertEquals(items, BlockItems.withFields(items, "a_x", org.json.JSONObject().put("ph", true)))
    }
}
