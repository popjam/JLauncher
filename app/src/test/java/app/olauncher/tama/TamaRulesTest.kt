package app.olauncher.tama

import org.junit.Assert.assertEquals
import org.junit.Test

class TamaRulesTest {

    private fun info(attention: Int = 0, neglect: List<Double> = listOf(0.0, 0.0, 0.0, 0.0), stage: Int = 2, ended: Boolean = false,
                     paused: Boolean = false): DoubleArray {
        val out = DoubleArray(13)
        out[TamaNative.INFO_ATTENTION] = attention.toDouble()
        neglect.forEachIndexed { i, v -> out[TamaNative.INFO_NEGLECT + i] = v }
        out[TamaNative.INFO_STAGE] = stage.toDouble()
        out[TamaNative.INFO_ENDED] = if (ended) 1.0 else 0.0
        out[TamaNative.INFO_PAUSED] = if (paused) 1.0 else 0.0
        return out
    }

    @Test
    fun hintsInOrder() {
        assertEquals(TamaRules.Hint.ENDED, TamaRules.hint(info(attention = TamaRules.SICK or TamaRules.HUNGRY, ended = true)))
        assertEquals(TamaRules.Hint.SICK, TamaRules.hint(info(attention = TamaRules.SICK or TamaRules.HUNGRY)))
        assertEquals(TamaRules.Hint.SLEEPING, TamaRules.hint(info(attention = TamaRules.SLEEPING, paused = true)))
        assertEquals(TamaRules.Hint.PAUSED, TamaRules.hint(info(paused = true, stage = 0)))
        assertEquals(TamaRules.Hint.EGG, TamaRules.hint(info(stage = 0)))
        assertEquals(TamaRules.Hint.STAGE, TamaRules.hint(info(stage = 3)))
        assertEquals("Baby", TamaRules.label("BABY"))
        assertEquals("Geriatric", TamaRules.label("GERIATRIC"))
    }

    @Test
    fun mostNeglectedNeedWins() {
        val all = TamaRules.HUNGRY or TamaRules.UNHAPPY or TamaRules.TIRED or TamaRules.DIRTY
        // Neglect timers are in Attention order: hungry, unhappy, tired, dirty
        assertEquals(TamaRules.Hint.TIRED, TamaRules.hint(info(attention = all, neglect = listOf(10.0, 20.0, 30.0, 5.0))))
        assertEquals(TamaRules.Hint.HUNGRY, TamaRules.hint(info(attention = TamaRules.HUNGRY or TamaRules.TIRED, neglect = listOf(10.0, 0.0, 99.0, 0.0)).also {
            it[TamaNative.INFO_NEGLECT + 2] = 0.0
        }))
        // A tie goes dirty, hungry, unhappy, tired
        assertEquals(TamaRules.Hint.DIRTY, TamaRules.hint(info(attention = all, neglect = listOf(7.0, 7.0, 7.0, 7.0))))
        assertEquals(TamaRules.Hint.HUNGRY, TamaRules.hint(info(attention = TamaRules.HUNGRY or TamaRules.UNHAPPY, neglect = listOf(0.0, 0.0, 0.0, 0.0))))
        // A need that isn't showing doesn't count, however long its timer
        assertEquals(TamaRules.Hint.UNHAPPY, TamaRules.hint(info(attention = TamaRules.UNHAPPY, neglect = listOf(50.0, 1.0, 0.0, 0.0))))
    }

    @Test
    fun newerPetByTimestampThenSequence() {
        val a = TamaRules.Stamp(1000, 5)
        val b = TamaRules.Stamp(2000, 1)
        val c = TamaRules.Stamp(2000, 3)
        assertEquals(b, TamaRules.newer(a, b))
        assertEquals(c, TamaRules.newer(c, b))
        assertEquals(a, TamaRules.newer(a, null))
        assertEquals(b, TamaRules.newer(null, b))
        assertEquals(a, TamaRules.newer(a, TamaRules.Stamp(1000, 5)))
    }

    @Test
    fun replacedPetOutranksEverySave() {
        // A fresh session (sequence 0) after a blocked load: the slot on disk still counts
        assertEquals(8, TamaRules.nextSequence(0, 7, null))
        // An import with a higher sequence than anything here
        assertEquals(21, TamaRules.nextSequence(5, 6, 20))
        // The live pet ahead of the disk (a save that failed to write)
        assertEquals(10, TamaRules.nextSequence(9, 4, 2))
        // Nothing on disk, nothing imported
        assertEquals(1, TamaRules.nextSequence(0, null, null))
    }

    @Test
    fun slotsAlternate() {
        assertEquals(0, TamaRules.slot(1))
        assertEquals(1, TamaRules.slot(2))
        assertEquals(0, TamaRules.slot(3))
    }
}
