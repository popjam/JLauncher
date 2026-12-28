package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarSoundsTest {

    private val open = SoundRoom(ringerOn = true, mayDisturb = true, calling = false, volume = 3)

    @Test
    fun aMoodWithoutASoundUsesTheNormalOne() {
        val avatar = Avatar.parse("""{"name":"x","changedAt":"1","moods":{},"sounds":{"normal":{"id":"n","ms":300},"hot":{"id":"h","ms":200}}}""")!!
        assertEquals("h", SoundRules.soundOf(avatar.sounds, "hot"))
        assertEquals("n", SoundRules.soundOf(avatar.sounds, "level-4"))
        assertEquals("n", SoundRules.soundOf(avatar.sounds, null))
        assertNull(SoundRules.soundOf(avatar.sounds - "normal", "level-4"))
        assertTrue(Avatar.parse("""{"name":"x","changedAt":"1","moods":{}}""")!!.sounds.isEmpty())
    }

    @Test
    fun silentVibrateDoNotDisturbCallsAndNoVolumeKeepItQuiet() {
        assertTrue(SoundRules.canPlay(open))
        listOf(open.copy(ringerOn = false), open.copy(mayDisturb = false), open.copy(calling = true), open.copy(volume = 0))
            .forEach { assertFalse(SoundRules.canPlay(it)) }
    }

    @Test
    fun oneMessageSoundsOnce() {
        assertFalse(SoundRules.repeats(null, "a", 1_000))
        assertTrue(SoundRules.repeats("a" to 1_000L, "a", 2_000))
        assertFalse(SoundRules.repeats("a" to 1_000L, "b", 2_000))
        assertFalse(SoundRules.repeats("a" to 1_000L, "a", 1_000 + SoundRules.REPEAT_MS))
    }
}
