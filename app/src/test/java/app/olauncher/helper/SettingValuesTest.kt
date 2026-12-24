package app.olauncher.helper

import app.olauncher.helper.SettingValues.Picking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingValuesTest {

    @Test
    fun `four choices are tapped through, ten open under the row, more in the sheet`() {
        assertEquals(Picking.TAP, SettingValues.picking(2))
        assertEquals(Picking.TAP, SettingValues.picking(4))
        assertEquals(Picking.UNDER, SettingValues.picking(5))
        assertEquals(Picking.UNDER, SettingValues.picking(10))
        assertEquals(Picking.SHEET, SettingValues.picking(11))
    }

    @Test
    fun `the next choice goes round, also from none picked`() {
        assertEquals(1, SettingValues.next(0, 3))
        assertEquals(0, SettingValues.next(2, 3))
        assertEquals(0, SettingValues.next(-1, 3))
        assertEquals(0, SettingValues.next(5, 0))
    }

    @Test
    fun `a typed number is kept inside its limits`() {
        assertEquals(150.0, SettingValues.typed("$150", 0.0, 1000.0)!!, 0.0)
        assertEquals(1000.0, SettingValues.typed("5000", 0.0, 1000.0)!!, 0.0)
        assertEquals(5.0, SettingValues.typed("1", 5.0, 60.0)!!, 0.0)
        assertEquals(1500.0, SettingValues.typed("1,500", 0.0, 9000.0)!!, 0.0)
        assertEquals(2.5, SettingValues.typed("2,5", 0.0, 10.0, 1)!!, 0.0)
        assertEquals(2.3, SettingValues.typed("2.25", 0.0, 10.0, 1)!!, 0.001)
    }

    @Test
    fun `nothing typed or no number changes nothing`() {
        assertNull(SettingValues.typed("", 0.0, 10.0))
        assertNull(SettingValues.typed("abc", 0.0, 10.0))
        assertNull(SettingValues.typed("NaN", 0.0, 10.0))
        assertNull(SettingValues.typed("1.2.3", 0.0, 10.0, 1))
    }

    @Test
    fun `the box starts with the plain number`() {
        assertEquals("1500", SettingValues.raw(1500.0))
        assertEquals("2.5", SettingValues.raw(2.5, 2))
        assertEquals("3", SettingValues.raw(3.0, 2))
        assertEquals("100", SettingValues.raw(100.0, 1))
    }

    @Test
    fun `a slider moves by its steps and reaches both ends`() {
        assertEquals(0, SettingValues.at(-1f, 0, 100, 5))
        assertEquals(100, SettingValues.at(2f, 0, 100, 5))
        assertEquals(35, SettingValues.at(0.36f, 0, 100, 5))
        assertEquals(20, SettingValues.at(0f, 20, 80))
        assertEquals(0.5f, SettingValues.share(50, 20, 80), 0.001f)
        assertEquals(0f, SettingValues.share(5, 5, 5), 0f)
    }

    @Test
    fun `sixteen different colours`() {
        assertEquals(16, SettingValues.COLOURS.toSet().size)
    }
}
