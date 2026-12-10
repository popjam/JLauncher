package app.olauncher.helper

import app.olauncher.data.BackupManager
import app.olauncher.helper.BlockItems.Kind
import app.olauncher.ui.StatIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The caches and shortcuts added to cut lag: each gives what the slow way gave, and is dropped when its source changes */
class SpeedCachesTest {

    // --- BlockItems: one pass, kept by the string read ---

    /** The old way: a new map for every item */
    private fun decodeOld(text: String): Map<String, BlockItems.Item> {
        val o = org.json.JSONObject(text)
        return o.keys().asSequence().sorted().mapNotNull { id -> o.optJSONObject(id)?.let(BlockItems::fromJson) }
            .fold(emptyMap()) { out, item -> out + (item.id to (out[item.id]?.let { BlockItems.merge(it, item) } ?: item)) }
    }

    private fun sample(): String {
        var items = BlockItems.set(emptyMap(), Kind.APP, "Discord", phone = true, mac = null, now = 5, pkg = "com.discord")
        items = BlockItems.set(items, Kind.SITE, "reddit.com", phone = true, mac = true, now = 6)
        items = BlockItems.set(items, Kind.APP, "YouTube", phone = false, mac = null, now = 7, pkg = "com.google.android.youtube")
        val json = org.json.JSONObject(BlockItems.encode(items))
        // A copy of Discord kept under an old key, from before names were matched: merged into one
        json.put("a_old_discord", BlockItems.Item(Kind.APP, "discord ", bundle = "com.hnc.Discord", mac = true, macAt = 9).json())
        return json.toString()
    }

    @Test
    fun decodingInOnePassGivesTheSameListInTheSameOrder() {
        val text = sample()
        val fresh = BlockItems.decodeFresh(text)
        val old = decodeOld(text)
        assertEquals(old, fresh)
        assertEquals(old.keys.toList(), fresh.keys.toList())
        val discord = fresh.getValue(BlockItems.idFor(Kind.APP, "Discord"))
        assertEquals("com.discord", discord.pkg)
        assertEquals("com.hnc.Discord", discord.bundle)
    }

    @Test
    fun theSameStringIsReadOnceAndANewOneAfresh() {
        val text = sample()
        val first = BlockItems.view(text)
        assertSame(first, BlockItems.view(text))
        // Equal but not the same string: what SharedPreferences hands back after a write
        val written = String(text.toCharArray())
        val second = BlockItems.view(written)
        assertNotSame(first, second)
        assertEquals(first.items, second.items)
        assertEquals(setOf("com.discord"), second.phoneApps)
        assertEquals(setOf("reddit.com"), second.phoneSites)
        assertEquals(BlockItems.phoneApps(BlockItems.matched(second.items)), second.phoneApps)
    }

    @Test
    fun aBadListIsEmpty() {
        assertTrue(BlockItems.decode("not json").isEmpty())
        assertTrue(BlockItems.decode(null).isEmpty())
    }

    // --- Limits: rules kept by the string read ---

    @Test
    fun rulesAreKeptForTheSameStringOnly() {
        val text = "com.a:30:0;com.b:0:3:g"
        val rules = Limits.cachedRules(text)
        assertSame(rules, Limits.cachedRules(text))
        assertEquals(Limits.parseRules(text), rules)
        val changed = "com.a:45:0"
        val next = Limits.cachedRules(changed)
        assertEquals(setOf("com.a"), next.keys)
        assertEquals(45, next.getValue("com.a").minutes[0])
    }

    // --- ParsedCache ---

    @Test
    fun parsedCacheGoesByTheStringItself() {
        val cache = ParsedCache<Int>()
        var parses = 0
        val text = "12345"
        assertEquals(5, cache.get(text) { parses++; it.length })
        assertEquals(5, cache.get(text) { parses++; it.length })
        assertEquals(1, parses)
        cache.get(String(text.toCharArray())) { parses++; it.length }
        assertEquals(2, parses)
        // A value noted on saving is what the next read of that string gives
        val saved = "abc"
        cache.put(saved, 99)
        assertEquals(99, cache.get(saved) { error("parsed again") })
    }

    // --- The break pool: saved on change, time alone at most once a minute ---

    private val on = Breaks.Config(minutes = 5)

    @Test
    fun aPoolThatOnlyMovedOnInTimeIsntSavedEachTick() {
        val before = Breaks.Pool(banked = 60_000, progress = 1_000, at = 1_000_000, earning = true)
        val after = before.copy(progress = 31_000, at = 1_030_000)
        assertNull(Breaks.toSave(on, before, after))
        // A minute on, it is
        val later = before.copy(progress = 61_000, at = 1_060_000)
        assertEquals(later, Breaks.toSave(on, before, later))
    }

    @Test
    fun aChangeToTheBankOrEarningIsSavedAtOnce() {
        val before = Breaks.Pool(banked = 60_000, progress = 1_000, at = 1_000_000, earning = true)
        val banked = before.copy(banked = 120_000, progress = 0, at = 1_005_000)
        assertEquals(banked, Breaks.toSave(on, before, banked))
        val stopped = before.copy(at = 1_001_000, earning = false)
        assertEquals(stopped, Breaks.toSave(on, before, stopped))
        val first = Breaks.Pool(at = 0)
        assertEquals(first.copy(at = 5), Breaks.toSave(on, first, first.copy(at = 5)))
    }

    @Test
    fun skippingSavesLosesNoCredit() {
        // Ticking every 30s for 10 minutes, saving only what toSave says, ends where saving every tick does
        var everyTick = Breaks.Pool(at = 1_000_000, earning = true)
        var throttled = everyTick
        var now = 1_000_000L
        repeat(20) {
            now += 30_000
            everyTick = Breaks.accrue(on, everyTick, now, earningNow = true, zone = java.time.ZoneOffset.UTC)
            val accrued = Breaks.accrue(on, throttled, now, earningNow = true, zone = java.time.ZoneOffset.UTC)
            throttled = Breaks.toSave(on, throttled, accrued) ?: throttled
            assertEquals(everyTick.banked, accrued.banked)
            assertEquals(everyTick.progress, accrued.progress)
        }
    }

    @Test
    fun withBreaksOffThePoolIsSavedOnceWithNoTime() {
        val off = Breaks.Config()
        val before = Breaks.Pool(banked = 0, progress = 0, at = 1_000_000, earning = true)
        val after = before.copy(at = 1_030_000)
        val saved = Breaks.toSave(off, before, after)
        assertEquals(after.copy(at = 0), saved)
        // Then nothing more to save
        assertNull(Breaks.toSave(off, saved!!, saved.copy(at = 1_060_000)))
    }

    // --- Backups: lockdown's ticking keys don't write the backup ---

    @Test
    fun tickingKeysAreBackedUpButQuiet() {
        listOf("LOCKDOWN_BREAK_POOL", "LOCKDOWN_ON_SINCE", "LOCKDOWN_LOG", "LOCKDOWN_BLOCKED_DAYS").forEach {
            assertFalse(it, BackupManager.syncsOnChange(it))
            assertTrue(it in BackupManager.QUIET_KEYS)
        }
        assertTrue(BackupManager.syncsOnChange("APP_NAME_1"))
        assertFalse(BackupManager.syncsOnChange("HOME_PAGE"))
    }

    // --- Pulls: the views under the finger are only asked about when it matters ---

    @Test
    fun scrollChecksOnlyRunPastTheSlopAndSteepEnough() {
        var asked = 0
        val ask = { asked++; false }
        // Under the slop, sideways, or moving the other way: never asked
        assertEquals(PullGesture.NONE, PullGesture.start(0f, 5f, 5f, 10f, ask, ask, downOn = true, upOn = true))
        assertEquals(PullGesture.NONE, PullGesture.start(40f, 20f, 5f, 10f, ask, ask, downOn = true, upOn = true))
        assertEquals(PullGesture.NONE, PullGesture.start(0f, 30f, -2f, 10f, ask, ask, downOn = true, upOn = true))
        assertEquals(0, asked)
        // A steep pull down asks once, about scrolling up only
        assertEquals(PullGesture.DOWN, PullGesture.start(0f, 30f, 4f, 10f, ask, { error("not asked") }, downOn = true, upOn = true))
        assertEquals(1, asked)
        // Something under the finger that can still scroll keeps it
        assertEquals(PullGesture.NONE, PullGesture.start(0f, 30f, 4f, 10f, { true }, ask, downOn = true, upOn = true))
        // The same answers as the old form
        assertEquals(PullGesture.start(0f, -30f, -4f, 10f, false, false, true, true),
            PullGesture.start(0f, -30f, -4f, 10f, { false }, { false }, true, true))
    }

    // --- Pixel icons: merged runs cover exactly the squares ---

    @Test
    fun iconRunsCoverEachSquareOnce() {
        listOf(StatIcons.LOCK, StatIcons.UNLOCK).forEach { icon ->
            val squares = icon.lines().flatMapIndexed { y, row -> row.mapIndexedNotNull { x, c -> if (c == 'X') y to x else null } }.toSet()
            val runs = StatIcons.runs(icon)
            val covered = runs.flatMap { (y, from, to) -> (from until to).map { y to it } }
            assertEquals(squares.size, covered.size)
            assertEquals(squares, covered.toSet())
            // Far fewer shapes than squares
            assertTrue(runs.size < squares.size)
        }
        assertEquals(listOf(Triple(0, 3, 8)), StatIcons.runs("...XXXXX..."))
        assertEquals(listOf(Triple(0, 0, 1), Triple(0, 2, 4)), StatIcons.runs("X.XX"))
    }
}
