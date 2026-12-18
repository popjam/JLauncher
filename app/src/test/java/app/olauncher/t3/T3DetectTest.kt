package app.olauncher.t3

import app.olauncher.t3.T3Detect.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class T3DetectTest {

    private fun found(text: String) = T3Detect.find(text).map { it.text(text) to it.type }

    @Test
    fun theMockupsSentence() {
        val text = "Kwik Fit Leeds, 123 Kirkstall Road, LS3 1JL. Call 0113 496 0000 to confirm. Booked for Tuesday 23 Dec, 9:00."
        assertEquals(listOf(
            "123 Kirkstall Road, LS3 1JL" to Type.ADDRESS,
            "0113 496 0000" to Type.PHONE,
            "Tuesday 23 Dec, 9:00" to Type.DATE,
        ), found(text))
    }

    @Test
    fun phoneShapes() {
        assertEquals(listOf("+44 113 496 0000" to Type.PHONE), found("Ring +44 113 496 0000 today"))
        assertEquals(listOf("(02) 9876 5432" to Type.PHONE), found("Office (02) 9876 5432."))
        assertEquals(listOf("555-123-4567" to Type.PHONE), found("call 555-123-4567"))
    }

    @Test
    fun numbersThatAreNotPhones() {
        assertTrue(found("Took 1234 5678 ms over 20 runs").isEmpty())
        assertTrue(found("Version 2026 1219 build").isEmpty())
        assertTrue(found("commit 0ac779a8 and 5a743254").isEmpty())
        assertTrue(found("Bumped to 1.2.3.4567").isEmpty())
        assertTrue(found("ids 0113-496-0000_old").isEmpty())
    }

    @Test
    fun notInPaths() {
        assertTrue(found("see src/2026-12-19/notes.md").isEmpty())
        assertTrue(found("wrote log-2026-12-19.txt").isEmpty())
        assertTrue(found("open T3Detect.kt:42 now").isEmpty())
        assertTrue(found("C:\\logs\\0113 496 0000").isEmpty())
        assertTrue(found("https://x.io/23 Dec 9:00").isEmpty())
        assertTrue(found("ticket #0113 496 0000").isEmpty())
    }

    @Test
    fun datesNeedADayAndMonthOrATime() {
        assertEquals(listOf("23 December 2026" to Type.DATE), found("on 23 December 2026 we go"))
        assertEquals(listOf("Dec 23rd" to Type.DATE), found("on Dec 23rd."))
        assertEquals(listOf("Friday at 2:30pm" to Type.DATE), found("Free Friday at 2:30pm?"))
        assertEquals(listOf("2026-12-23" to Type.DATE), found("Due 2026-12-23."))
        // A bare day name, a lone number after a date, a month word in a sentence
        assertTrue(found("See you Friday").isEmpty())
        assertEquals(listOf("23 Dec" to Type.DATE), found("23 Dec, 3 items left"))
        assertTrue(found("We may 3D print it").isEmpty())
    }

    @Test
    fun codeAndLinksAreLeftOut() {
        // MarkdownView passes the ranges of code, links and pictures; finds touching them are dropped
        val f = T3Detect.Found(5, 18, Type.PHONE)
        assertTrue(T3Detect.overlaps(f, listOf(0..6)))
        assertFalse(T3Detect.overlaps(f, listOf(20..30)))
    }

    private val sent = ZonedDateTime.of(2026, 12, 19, 10, 0, 0, 0, ZoneId.of("Europe/London"))

    @Test
    fun yearlessDatesAreNextOnes() {
        val w = T3Detect.dateOf("Tuesday 23 Dec, 9:00", sent)!!
        assertEquals(ZonedDateTime.of(2026, 12, 23, 9, 0, 0, 0, sent.zone), w.start)
        assertFalse(w.allDay)
        // January said in December is next January
        assertEquals(2027, T3Detect.dateOf("3 Jan", sent)!!.start.year)
        assertTrue(T3Detect.dateOf("3 Jan", sent)!!.allDay)
        // A date a week ago stays this year
        assertEquals(2026, T3Detect.dateOf("12 Dec", sent)!!.start.year)
        assertEquals(ZonedDateTime.of(2026, 12, 23, 21, 0, 0, 0, sent.zone), T3Detect.dateOf("Dec 23 at 9pm", sent)!!.start)
    }

    @Test
    fun dayNamesAreTheNextSuchDay() {
        // 19 Dec 2026 is a Saturday
        assertEquals(ZonedDateTime.of(2026, 12, 25, 14, 30, 0, 0, sent.zone), T3Detect.dateOf("Friday at 2:30pm", sent)!!.start)
        assertEquals(19, T3Detect.dateOf("Saturday 6pm", sent)!!.start.dayOfMonth)
    }

    @Test
    fun badDatesAreNull() {
        assertNull(T3Detect.dateOf("31 Feb", sent))
        assertNull(T3Detect.dateOf("sometime", sent))
        assertNull(T3Detect.dateOf("Friday 25:00", sent))
    }

    @Test
    fun dialsDigitsOnly() {
        assertEquals("+441134960000", T3Detect.dialable("+44 113 496 0000"))
        assertEquals("0298765432", T3Detect.dialable("(02) 9876 5432"))
    }
}
