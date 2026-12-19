package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationAudioTest {

    @Test fun quietLevelFollowsTheBackgroundNoise() {
        val room = IntArray(100) { if (it < 50) 100 else 5000 }
        assertEquals(200, DictationAudio.quietLevel(room))
        // Silent rooms and loud ones stay within bounds
        assertEquals(DictationAudio.QUIET_MIN, DictationAudio.quietLevel(IntArray(100) { 10 }))
        assertEquals(DictationAudio.QUIET_MAX, DictationAudio.quietLevel(IntArray(100) { 2000 }))
        assertEquals(DictationAudio.QUIET_MIN, DictationAudio.quietLevel(IntArray(0)))
    }

    @Test fun softSpeechIsKept() {
        // A voice at 400 used to count as silence (under 900); in a quiet room it's sound now
        val peaks = IntArray(60) { if (it in 20..40) 400 else 80 }
        val keep = DictationAudio.kept(peaks)
        assertTrue((20..40).all { keep[it] })
    }

    @Test fun longPausesAreShortenedWithALeadIn() {
        val peaks = IntArray(50) { if (it == 0 || it == 49) 5000 else 50 }
        val keep = DictationAudio.kept(peaks, quiet = 200, keptPause = 15, leadIn = 3)
        // Sound, the first 15 of the pause, then the 3 before sound again
        val expected = (0..15) + (46..49)
        assertEquals(expected, keep.indices.filter { keep[it] })
    }

    @Test fun shortPausesAreKeptWhole() {
        val peaks = IntArray(12) { if (it % 6 == 0) 5000 else 50 }
        assertTrue(DictationAudio.kept(peaks, quiet = 200).all { it })
    }

    @Test fun languageIsTheChoiceOrThePhones() {
        assertEquals("en-AU", DictationAudio.languageTag("en-AU", "en-US"))
        assertEquals("de-DE", DictationAudio.languageTag(null, "de-DE"))
        assertEquals("de-DE", DictationAudio.languageTag("xx", "de-DE"))
    }

    @Test fun expectedNamesAreCleanAndCapped() {
        val names = listOf(" Goosepipe ", "goosepipe", "JLauncher", "a", "123", "Home", "Very  long\nname")
        assertEquals(listOf("Goosepipe", "JLauncher", "Home", "Very long name"), DictationAudio.expectedNames(names))
        assertEquals(2, DictationAudio.expectedNames(List(10) { "Name $it" }, max = 2).size)
    }

    @Test fun onDeviceFirstThenThePhonesLanguageThenTheDefault() {
        val a = DictationAudio.attempts("en-AU", "en-US", onDevice = true, default = true)
        assertEquals(listOf(
            DictationAudio.Attempt(true, "en-AU", true), DictationAudio.Attempt(true, "en-AU", false),
            DictationAudio.Attempt(true, "en-US", true), DictationAudio.Attempt(true, "en-US", false),
            DictationAudio.Attempt(false, "en-AU", true), DictationAudio.Attempt(false, "en-AU", false),
        ), a)
        // The phone's language once, and only what's there
        assertEquals(2, DictationAudio.attempts(null, "en-US", onDevice = true, default = false).size)
        assertEquals(listOf(DictationAudio.Attempt(false, "en-GB", true), DictationAudio.Attempt(false, "en-GB", false)),
            DictationAudio.attempts("en-GB", "en-US", onDevice = false, default = true))
    }
}
