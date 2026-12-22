package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveRulesTest {

    @Test fun softSpeechIsSoundEvenInSpeechHeavyRecordings() {
        val level = LiveRules.Level()
        repeat(200) { level.isSound(5000) }
        assertTrue(level.isSound(450))
        assertFalse(level.isSound(80))
    }

    @Test fun backgroundNoiseIsNotSound() {
        val level = LiveRules.Level()
        repeat(100) { level.isSound(140) }
        assertFalse(level.isSound(200))
        assertTrue(level.isSound(900))
    }

    @Test fun aStretchEndsOnlyAfterSoundAndALongPause() {
        val stretch = LiveRules.Stretch()
        repeat(50) { stretch.next(false) }
        assertFalse(stretch.over)
        stretch.next(true)
        repeat(LiveRules.PAUSE_CHUNKS - 1) { stretch.next(false) }
        assertFalse(stretch.over)
        stretch.next(true)
        repeat(LiveRules.PAUSE_CHUNKS) { stretch.next(false) }
        assertTrue(stretch.over)
        assertEquals(2, stretch.sound)
    }

    @Test fun halfHeardWordsShowAfterTheSettledOnes() {
        val words = LiveRules.Words()
        words.partial("hello th")
        assertEquals("hello th", words.shown)
        assertTrue(words.unsettled)
        words.segment("Hello there.")
        assertFalse(words.unsettled)
        words.partial("how are")
        assertEquals("Hello there. how are", words.shown)
        assertEquals(listOf("Hello there."), words.heardNow)
    }

    @Test fun aRepeatedOrRunningPartialIsNotDoubled() {
        val words = LiveRules.Words()
        words.segment("Hello there.")
        words.partial("hello there")
        assertFalse(words.unsettled)
        assertEquals("Hello there.", words.shown)
        words.partial("hello there how are")
        assertTrue(words.unsettled)
        assertEquals("hello there how are", words.shown)
    }

    @Test fun aFinalResultRepeatingTheLastSegmentIsNotDoubled() {
        val words = LiveRules.Words()
        words.segment("Hello there.")
        words.segment("How are you?")
        words.result("How are you?")
        assertEquals(listOf("Hello there.", "How are you?"), words.heardNow)
        words.keep()
        words.result("How are you?")
        words.keep()
        assertEquals(listOf("Hello there.", "How are you?", "How are you?"), words.segments)
    }

    @Test fun aRetriedStretchStartsClean() {
        val words = LiveRules.Words()
        words.segment("Kept.")
        words.keep()
        words.segment("Tried once")
        words.partial("and")
        words.drop()
        assertEquals("Kept.", words.shown)
        assertEquals(listOf("Kept."), words.segments)
    }

    @Test fun aColdRecogniserGetsAsLongAsTheRecordingWouldTake() {
        assertEquals(10_000L, LiveRules.finishMs(0, 180_000, answered = true))
        assertEquals(18_000L, LiveRules.finishMs(0, 8_000, answered = false))
        assertEquals(40_500L, LiveRules.finishMs(500, 180_000, answered = false))
        assertEquals(10_000L, LiveRules.finishMs(-5, 0, answered = false))
    }

    @Test fun missingWordsAreNotBelieved() {
        assertTrue(LiveRules.believable(0, 2))
        assertFalse(LiveRules.believable(0, 5))
        assertTrue(LiveRules.believable(1, 30))
        assertTrue(LiveRules.believable(20, 100))
        assertFalse(LiveRules.believable(3, 300))
    }
}
