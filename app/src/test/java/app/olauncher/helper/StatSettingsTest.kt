package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatSettingsTest {

    @Test
    fun stepGoalIsOnExercisesPageWhenStepsAreShown() {
        assertEquals(listOf(StatSettings.STEP_GOAL), StatSettings.ownKeys(StatKind.EXERCISE, steps = true, mac = true))
        assertEquals(emptyList<String>(), StatSettings.ownKeys(StatKind.EXERCISE, steps = false, mac = true))
    }

    @Test
    fun macVlcIsOnLibidosPageOnlyWithTheMac() {
        assertEquals(listOf(StatSettings.PORN_FROM_MAC), StatSettings.ownKeys(StatKind.LIBIDO, steps = true, mac = true))
        assertEquals(emptyList<String>(), StatSettings.ownKeys(StatKind.LIBIDO, steps = true, mac = false))
    }

    @Test
    fun otherStatsHaveNoneOfThem() {
        StatKind.values().filter { it != StatKind.EXERCISE && it != StatKind.LIBIDO }.forEach {
            assertEquals(it.name, emptyList<String>(), StatSettings.ownKeys(it, steps = true, mac = true))
        }
    }

    @Test
    fun lockdownsStatIsLeftOutOfTheSwipe() {
        val ids = listOf("mood", "s_sleep", "s_lockdown", "supplements")
        assertEquals(listOf("mood", "s_sleep", "supplements"), StatSettings.swiped(ids, "s_lockdown"))
        assertEquals(ids, StatSettings.swiped(ids, null))
        assertTrue(StatSettings.isLockdown("s_lockdown", "s_lockdown"))
        assertFalse(StatSettings.isLockdown("s_sleep", "s_lockdown"))
        assertFalse(StatSettings.isLockdown(null, null))
        assertFalse(StatSettings.isLockdown("x", null))
    }
}
