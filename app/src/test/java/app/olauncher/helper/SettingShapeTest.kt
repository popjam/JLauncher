package app.olauncher.helper

import app.olauncher.helper.SettingShape.Item
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingShapeTest {

    private fun shape(vararg items: Item) = SettingShape.place(items.toList()).map { Triple(it.from, it.level, it.parent) }

    private val heading = Item(heading = true)

    @Test
    fun headingOverPlainRowsGoes() =
        assertEquals(listOf(Triple(1, 0, false), Triple(2, 0, false)), shape(heading, Item(), Item()))

    @Test
    fun headingOverNestedRowsBecomesTheirParent() =
        assertEquals(listOf(Triple(0, 0, true), Triple(1, 1, false), Triple(2, 1, false)), shape(heading, Item(level = 1), Item(level = 2)))

    @Test
    fun nestedRowsWithoutAParentMoveUp() =
        assertEquals(listOf(Triple(0, 0, false), Triple(1, 1, false)), shape(Item(level = 1), Item(level = 2)))

    @Test
    fun deeperRowsStopAtOneLevel() =
        assertEquals(listOf(0, 1, 1), shape(Item(), Item(level = 1), Item(level = 3)).map { it.second })

    @Test
    fun deletingGoesLast() =
        assertEquals(listOf(Triple(1, 0, false), Triple(0, 0, false)), shape(Item(level = 1, last = true), Item()))

    @Test
    fun ownViewsStay() =
        assertEquals(listOf(Triple(0, 0, false), Triple(1, 0, false)), shape(Item(level = null), Item()))

    @Test
    fun emptyHeadingGoes() = assertEquals(emptyList<Any>(), shape(heading, heading))
}
