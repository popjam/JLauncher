package app.olauncher.helper

import app.olauncher.helper.HomeLayout.Item
import app.olauncher.helper.HomeLook.Layout
import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLook.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {

    private class Screen(val name: String, val width: Float, val height: Float)

    private val screens = listOf(Screen("small", 320f, 570f), Screen("normal", 411f, 914f), Screen("landscape", 914f, 411f))

    private fun natural(part: Part, zone: Zone, text: Float): Pair<Float, Float> = when (part) {
        Part.CLOCK -> if (zone.top) 125f * text to 48f * text else 60f * text to 26f * text
        Part.DATE -> 105f * text to 16f * text
        Part.BATTERY -> 28f * text to 14f * text
        Part.FACE -> if (zone.top) 114.7f to 114.7f else 42.7f to 42.7f
        Part.NAME -> 78f * text to 22f * text
        else -> if (zone.top) 34f * text to 34f * text else 55f * text to 18f * text
    }

    private fun items(look: HomeLook.Look, text: Float) = look.order.map { part ->
        val p = look.part(part)
        val (w, h) = natural(part, p.zone, text)
        Item(part, p.zone, w * p.size / 100f, h * p.size / 100f)
    }

    private fun page(s: Screen, rows: Int) = HomeLayout.Page(s.width, s.height, 0f, 28f, 24f, 1f, s.width / 320f, rows, 60f)

    private fun check(name: String, items: List<Item>, page: HomeLayout.Page) {
        val plan = HomeLayout.plan(items, page)
        assertEquals(name, items.size, plan.parts.size)
        val slack = 0.6f
        plan.parts.forEach { (part, b) ->
            assertTrue("$name $part leaves the side: ${b.left}..${b.right}", b.left >= -slack && b.right <= page.width + slack)
            assertTrue("$name $part leaves the page: ${b.top}..${b.bottom}", b.top >= -slack && b.bottom <= page.height + slack)
        }
        val zoneOf = items.associate { it.part to it.zone }
        val boxes = plan.parts.toList()
        boxes.forEachIndexed { i, (a, x) ->
            boxes.drop(i + 1).forEach { (b, y) ->
                val pair = setOf(a, b) == setOf(Part.FACE, Part.NAME) && zoneOf[a] == zoneOf[b]
                val over = minOf(x.right, y.right) - maxOf(x.left, y.left) > slack && minOf(x.bottom, y.bottom) - maxOf(x.top, y.top) > slack
                assertTrue("$name: $a over $b", pair || !over)
            }
        }
        items.forEach {
            val b = plan.parts.getValue(it.part)
            assertTrue("$name ${it.part} over the rows", if (it.zone == Zone.BELOW) b.top >= plan.rowsBottom - slack else b.bottom <= plan.rowsTop + slack)
        }
        assertTrue("$name rows run out: ${plan.rowHeight}", plan.rowsTop + page.rows * plan.rowHeight <= plan.rowsBottom + slack)
        assertTrue("$name rows too low: ${plan.rowHeight}", page.rows == 0 || plan.rowHeight >= HomeLayout.ROW_LEAST - slack)
    }

    @Test
    fun startsFitEveryScreenAndTextSize() {
        for (s in screens) for (layout in listOf(Layout.FACE_RIGHT, Layout.FACE_MIDDLE)) for (text in listOf(1f, 1.15f, 1.3f)) for (rows in listOf(0, 1, 5, 8)) {
            check("${s.name} ${layout.id} text $text rows $rows", items(HomeLook.start(layout), text), page(s, rows))
        }
    }

    @Test
    fun everythingInOneZoneStillFits() {
        for (s in screens) for (zone in Zone.entries) for (size in listOf(50, 100, 200)) {
            var look = HomeLook.start(Layout.FACE_RIGHT)
            Part.entries.forEach { look = HomeLook.set(HomeLook.set(look, HomeLook.key(it, HomeLook.PLACE), zone.id)!!, HomeLook.key(it, HomeLook.SIZE), "$size")!! }
            check("${s.name} all in ${zone.id} at $size", items(look, 1f), page(s, 8))
        }
    }

    @Test
    fun eightRowsKeepTheirHeightOnTheSmallScreen() {
        for (layout in listOf(Layout.FACE_RIGHT, Layout.FACE_MIDDLE)) {
            val plan = HomeLayout.plan(items(HomeLook.start(layout), 1f), page(screens[0], 8))
            assertTrue("${layout.id} ${plan.rowHeight}", plan.rowHeight >= HomeLayout.ROW_MIN - 0.6f)
        }
    }

    @Test
    fun aWindowTooSmallToDrawInNeverGivesNegativeSizes() {
        for (s in listOf(Screen("nothing", 0f, 0f), Screen("sliver", 30f, 570f), Screen("strip", 320f, 20f))) for (zone in Zone.entries) for (wide in listOf(0f, 60f)) {
            val plan = HomeLayout.plan(Part.entries.map { Item(it, zone, wide, 20f) }, HomeLayout.Page(s.width, s.height, 0f, 28f, 24f, 1f, 1f, 8, 60f))
            plan.parts.forEach { (part, b) ->
                assertTrue("${s.name} ${zone.id} $part ${b.width}x${b.height}", b.width >= 0f && b.height >= 0f && b.scale > 0f && b.left.isFinite() && b.top.isFinite())
            }
            assertTrue(plan.rowHeight >= 0f)
        }
    }

    @Test
    fun emptyZonesTakeNoRoom() {
        val plan = HomeLayout.plan(emptyList(), page(screens[0], 8))
        assertTrue(plan.zones.isEmpty())
        assertEquals(HomeLayout.TOP, plan.rowsTop, 0.1f)
    }
}
