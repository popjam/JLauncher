package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeColumnTest {

    @Test
    fun shortTimesKeepTheUsualWidth() = assertEquals(60, TimeColumn.width(40f, 60, 8))

    @Test
    fun largeTextMakesItWider() = assertEquals(91, TimeColumn.width(82.4f, 60, 8))
}
