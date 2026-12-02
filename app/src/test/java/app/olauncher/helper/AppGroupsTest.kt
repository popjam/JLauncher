package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AppGroupsTest {

    private val times = mapOf(
        "T3 Code (Beta)" to 50L, "T3 Code" to 200L, "Discord" to 10L, "discord " to 5L,
        "SmartTube" to 300L, "YouTube" to 100L, "Firefox" to 80L, "Firefox Nightly" to 20L,
    )

    @Test
    fun namesThatMatchAfterKeyAreOneAppUnderTheMostUsedName() {
        val shown = AppGroups.resolve(times, emptyMap())
        assertEquals("T3 Code", shown["T3 Code (Beta)"])
        assertEquals("T3 Code", shown["T3 Code"])
        assertEquals("Discord", shown["discord "])
        assertEquals("Firefox", shown["Firefox Nightly"])
        // Different apps stay apart
        assertEquals("SmartTube", shown["SmartTube"])
        assertEquals("YouTube", shown["YouTube"])
    }

    @Test
    fun combineShowsTheChosenNameAndSplitUndoesIt() {
        val manual = AppGroups.combine(emptyMap(), listOf("YouTube", "SmartTube"), "YouTube")
        val shown = AppGroups.resolve(times, manual)
        assertEquals("YouTube", shown["SmartTube"])
        assertEquals("YouTube", shown["YouTube"])
        assertTrue(AppGroups.isCombined(manual, "YouTube"))
        assertEquals(listOf("SmartTube", "YouTube"), AppGroups.members(times, manual, "YouTube"))

        val split = AppGroups.split(manual, "YouTube")
        assertFalse(AppGroups.isCombined(split, "YouTube"))
        assertEquals("SmartTube", AppGroups.resolve(times, split)["SmartTube"])
    }

    @Test
    fun combiningAGroupAgainMovesItsMembersAlong() {
        var manual = AppGroups.combine(emptyMap(), listOf("YouTube", "SmartTube"), "YouTube")
        manual = AppGroups.combine(manual, listOf("Firefox", "YouTube"), "Videos and web")
        val shown = AppGroups.resolve(times, manual)
        assertEquals("Videos and web", shown["SmartTube"])
        assertEquals("Videos and web", shown["Firefox Nightly"])
        assertEquals("Videos and web", shown["YouTube"])
    }

    @Test
    fun byAppAddsEachDevicesTimeUnderTheShownName() {
        val d1 = LocalDate.of(2026, 11, 29)
        val d2 = LocalDate.of(2026, 11, 30)
        val usage = mapOf(
            "phone" to mapOf(d1 to mapOf("Firefox" to 1000L), d2 to mapOf("Firefox" to 500L)),
            "mac" to mapOf(d2 to mapOf("Firefox Nightly" to 2000L)),
        )
        val shown = AppGroups.resolve(AppGroups.totals(usage), emptyMap())
        assertEquals("Firefox Nightly", shown["Firefox"])
        val all = AppGroups.byApp(usage, shown)
        assertEquals(mapOf("phone" to 1500L, "mac" to 2000L), all["Firefox Nightly"])
        val one = AppGroups.byApp(usage, shown) { it == d2 }
        assertEquals(mapOf("phone" to 500L, "mac" to 2000L), one["Firefox Nightly"])
    }
}
