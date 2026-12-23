package app.olauncher.helper

import app.olauncher.assistant.LookArgs
import app.olauncher.helper.HomeLook.Layout
import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLook.Zone
import app.olauncher.ui.AppIcons
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HomeLookTest {

    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun layoutsStartAsInTheMockUp() {
        val a = HomeLook.start(Layout.FACE_RIGHT)
        assertEquals(Zone.RIGHT, a.part(Part.FACE).zone)
        assertEquals(Zone.LINE, a.part(Part.MONEY).zone)
        assertEquals(HomeLook.BATTERY_DATE, a.battery)
        val b = HomeLook.start(Layout.FACE_MIDDLE)
        assertEquals(Zone.MIDDLE, b.part(Part.NAME).zone)
        assertEquals(Zone.RIGHT, b.part(Part.WEATHER).zone)
        assertEquals(HomeLook.BATTERY_OWN, b.battery)
        assertEquals(HomeLook.TAP_PAGE, a.apps.rowTap)
    }

    @Test
    fun onlyWhatDiffersIsKept() {
        val start = HomeLook.start(Layout.FACE_RIGHT)
        assertEquals("{}", HomeLook.write(start))
        val next = HomeLook.set(HomeLook.set(start, "clock.place", "below")!!, "face.size", "150")!!
        val saved = JSONObject(HomeLook.write(next))
        assertEquals(setOf("clock.place", "face.size"), saved.keys().asSequence().toSet())
        assertEquals(next, HomeLook.read(Layout.FACE_RIGHT, saved.toString()))
    }

    @Test
    fun everyKeyReadsBackWhatItWrites() {
        val look = HomeLook.start(Layout.FACE_MIDDLE)
        HomeLook.keys().forEach { key -> assertEquals(key, look, HomeLook.set(look, key, HomeLook.get(look, key)!!)) }
    }

    @Test
    fun unknownPartsAndValuesAreIgnored() {
        val look = HomeLook.read(Layout.FACE_RIGHT, """{"moon.place":"left","clock.place":"space","clock.size":"900","date.size":"120","icons":"maybe","junk":1}""")
        assertEquals(listOf("date.size"), HomeLook.changed(look))
        assertEquals(HomeLook.start(Layout.FACE_RIGHT), HomeLook.read(Layout.FACE_RIGHT, "not json"))
    }

    @Test
    fun orderKeepsThePartsNotNamed() {
        assertEquals(listOf(Part.MONEY, Part.CLOCK) + Part.entries.filter { it != Part.MONEY && it != Part.CLOCK }, HomeLook.order(listOf("money", "clock", "money")))
        assertNull(HomeLook.order(listOf("moon")))
        assertNull(HomeLook.order(emptyList()))
    }

    @Test
    fun resetTakesBackOnePartOrAll() {
        val look = HomeLook.set(HomeLook.set(HomeLook.start(Layout.FACE_RIGHT), "clock.size", "80")!!, "face.size", "80")!!
        assertEquals(listOf("face.size"), HomeLook.changed(HomeLook.reset(look, Part.CLOCK)))
        assertTrue(HomeLook.changed(HomeLook.reset(look, null)).isEmpty())
    }

    @Test
    fun coloursAreNamesOrHex() {
        assertEquals("#F0625A", HomeColors.clean("Red"))
        assertEquals("#B71C1C", HomeColors.clean("dark-red"))
        assertEquals("#A1B2C3", HomeColors.clean("a1b2c3"))
        assertEquals(HomeColors.AUTO, HomeColors.clean("AUTO"))
        assertNull(HomeColors.clean("#12"))
        assertNull(HomeColors.clean("sparkly"))
        assertEquals("red", HomeColors.nameOf("#F0625A"))
    }

    @Test
    fun faintColoursAreRefusedAndDrawnAsAuto() {
        assertFalse(HomeColors.readable("#101010", black))
        assertTrue(HomeColors.readable("#101010", white))
        assertTrue(HomeColors.readable(HomeColors.AUTO, black))
        assertEquals(7, HomeColors.drawn("#FFFF00", white, 7))
        assertEquals(0xFFFFFF00.toInt(), HomeColors.drawn("#FFFF00", black, 7))
        assertEquals(21.0, HomeColors.contrast(black, white), 0.01)
    }

    @Test
    fun everyIconIsElevenByEleven() {
        AppIcons.allGrids().forEach { assertNotNull(it, HomeLook.cleanGrid(it)) }
        assertEquals(AppIcons.EVERY.size, AppIcons.EVERY.map { it.name }.toSet().size)
    }

    @Test
    fun everyAppHasAnIconOfItsOwn() {
        val packages = AppIcons.EVERY.flatMap { it.packages }
        assertEquals(packages.size, packages.toSet().size)
        assertTrue(AppIcons.EVERY.all { it.packages.size <= 1 })
        val icons = AppIcons.EVERY
        for (i in icons.indices) for (j in 0 until i) {
            val apart = icons[i].grid.indices.count { icons[i].grid[it] != icons[j].grid[it] }
            assertTrue("${icons[i].name} and ${icons[j].name} are $apart apart", apart >= 12)
        }
    }

    @Test
    fun anAppsIconIsFoundByItsPackage() {
        assertEquals("cart", AppIcons.builtIn("com.coles.android.shopmate", "Anything")?.name)
        assertNull(AppIcons.builtIn("com.example.other", "Coles"))
        assertEquals("cart", AppIcons.builtIn("", "Coles")?.name)
        assertEquals("newsletter", AppIcons.builtIn(app.olauncher.BuildConfig.APPLICATION_ID, "Newsletter")?.name)
    }

    @Test
    fun drawnGridsAreChecked() {
        val row = "X.........X"
        assertNotNull(HomeLook.cleanGrid(List(11) { row }.joinToString("\n")))
        assertNull(HomeLook.cleanGrid(List(10) { row }.joinToString("\n")))
        assertNull(HomeLook.cleanGrid(List(11) { "..........." }.joinToString("\n")))
        assertNull(HomeLook.cleanGrid(List(11) { "X....?....X" }.joinToString("\n")))
    }

    @Test
    fun appIconsKeepOnlyWhatIsSet() {
        val apps = mapOf("a" to HomeLook.AppIcon(icon = "music", color = "#F0625A"), "b" to HomeLook.AppIcon(count = false), "c" to HomeLook.AppIcon())
        assertEquals(apps - "c", HomeLook.readApps(HomeLook.writeApps(apps)))
        assertEquals("a", HomeLook.appKey("a", "U0", "U0"))
        assertEquals("a|U10", HomeLook.appKey("a", "U10", "U0"))
    }

    @Test
    fun countsLeaveOutSummariesAndOngoing() {
        fun note(pkg: String, clear: Boolean = true, ongoing: Boolean = false, summary: Boolean = false) = NotificationCounts.Note(pkg, "u", clear, ongoing, summary)
        val counts = NotificationCounts.count(listOf(note("a"), note("a"), note("a", summary = true), note("b", clear = false), note("c", ongoing = true)))
        assertEquals(mapOf(("a" to "u") to 2), counts)
        assertNull(NotificationCounts.text(0))
        assertEquals("9", NotificationCounts.text(9))
        assertEquals("9+", NotificationCounts.text(10))
    }

    @Test
    fun severalChangesAtOnceAreAllOrNothing() {
        val look = HomeLook.start(Layout.FACE_RIGHT)
        assertEquals("screen time colour", LookArgs.words("screenTime.color"))
        assertEquals("icon colours", LookArgs.words("iconColors"))
        assertEquals("tap beside a name", LookArgs.words("rowTap"))
        val changes = LookArgs.changes(JSONObject("""{"order":["money"],"parts":{"clock":{"place":"middle","size":120,"color":"teal"}},"apps":{"icons":false,"rowTap":"open"}}"""))
        val next = LookArgs.apply(look, changes, black, "faint")
        assertEquals(Part.MONEY, next.order.first())
        assertEquals(HomeLook.PartLook(Zone.MIDDLE, 120, "#4DB6AC"), next.part(Part.CLOCK))
        assertFalse(next.apps.icons)
        listOf("""{"parts":{"clock":{"place":"middle","color":"#101010"}}}""", """{"parts":{"moon":{"size":100}}}""", """{"parts":{"clock":{"angle":3}}}""",
            """{"apps":{"textSize":20}}""", """{"apps":{"shape":"round"}}""").forEach { bad ->
            try {
                LookArgs.apply(look, LookArgs.changes(JSONObject(bad)), black, "faint")
                fail(bad)
            } catch (e: LookArgs.Bad) {
            }
        }
    }
}
