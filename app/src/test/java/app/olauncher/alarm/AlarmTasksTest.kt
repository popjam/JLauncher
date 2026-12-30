package app.olauncher.alarm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class AlarmTasksTest {

    @Test
    fun whatCantBeDoneBecomesWalking() {
        val a = Alarm("a", 1, tasks = listOf(AlarmTask.SCAN, AlarmTask.SUMS))
        assertEquals(listOf(AlarmTask.STEPS, AlarmTask.SUMS), AlarmTasks.today(a, { true }))
        assertEquals(listOf(AlarmTask.SCAN, AlarmTask.SUMS), AlarmTasks.today(a.copy(code = "9"), { true }))
        assertEquals(listOf(AlarmTask.STEPS, AlarmTask.SUMS), AlarmTasks.today(a.copy(code = "9"), { it != AlarmTask.SCAN }))
        repeat(20) { assertEquals(1, AlarmTasks.today(a.copy(surprise = true), { true }, Random(it)).size) }
    }

    @Test
    fun sumsAreRight() = repeat(300) { i ->
        val s = AlarmTasks.sum(i % 3, Random(i))
        val n = s.text.split(" ")
        val first = if (n[1] == "×") n[0].toInt() * n[2].toInt() else n[0].toInt() + n[2].toInt()
        assertEquals(when (n.getOrNull(3)) { "+" -> first + n[4].toInt(); "−" -> first - n[4].toInt(); else -> first }, s.answer)
        assertTrue(s.answer > 0)
    }

    @Test
    fun typingForgivesCaseAndMarks() {
        assertTrue(AlarmTasks.typed("I’m up, and it is late", "im up and it is  late "))
        assertFalse(AlarmTasks.typed("I am up", "I am"))
        assertTrue(AlarmTasks.pasted("", "x".repeat(30)))
        assertFalse(AlarmTasks.pasted("the ket", "the kettle "))
    }

    @Test
    fun tagsWithAChangingNumberAreRefused() {
        assertFalse(AlarmTasks.realTag(byteArrayOf(8, 1, 2, 3)))
        assertFalse(AlarmTasks.realTag(byteArrayOf()))
        assertTrue(AlarmTasks.realTag(byteArrayOf(4, 1, 2, 3, 4, 5, 6)))
    }

    @Test
    fun walkingCountsAndLyingDoesNot() {
        val walk = StepCounter()
        for (i in 0 until 1000) walk.add(0f, 0f, 9.81f + 3f * sin(2 * PI * i / 50).toFloat(), i * 10L)
        assertTrue("${walk.count}", walk.count in 17..21)
        val still = StepCounter()
        for (i in 0 until 1000) still.add(0f, 0f, 9.81f + 0.2f * sin(i / 3.0).toFloat(), i * 10L)
        assertEquals(0, still.count)
    }

    @Test
    fun shakingNeedsForce() {
        val hard = ShakeCounter()
        for (i in 0 until 200) hard.add(28f * sin(2 * PI * i / 25).toFloat(), 0f, 9.81f, i * 20L)
        assertTrue("${hard.count}", hard.count in 6..20)
        val soft = ShakeCounter()
        for (i in 0 until 200) soft.add(8f * sin(2 * PI * i / 25).toFloat(), 0f, 9.81f, i * 20L)
        assertEquals(0, soft.count)
    }

    @Test
    fun stillness() {
        val w = StillWatch()
        assertTrue(w.moved(0f, 0f, 9.8f))
        assertFalse(w.moved(0.2f, 0.1f, 9.7f))
        assertTrue(w.moved(3f, 0f, 9f))
    }

    private fun room(seed: Int): IntArray {
        val r = Random(seed)
        val out = IntArray(64 * 64) { 120 }
        repeat(14) {
            val x = r.nextInt(56); val y = r.nextInt(56); val w = r.nextInt(6, 30); val h = r.nextInt(6, 30); val shade = r.nextInt(256)
            for (yy in y until minOf(64, y + h)) for (xx in x until minOf(64, x + w)) out[yy * 64 + xx] = shade
        }
        return out
    }

    @Test
    fun theSamePlaceMatches() {
        for (seed in 1..12) {
            val saved = room(seed)
            val moved = IntArray(64 * 64) { i -> (saved[(i / 64 + 3).coerceAtMost(63) * 64 + (i % 64 + 4).coerceAtMost(63)] * 0.8f + 15).toInt() }
            assertTrue("$seed ${PhotoMatch.likeness(saved, moved)}", PhotoMatch.same(saved, moved))
        }
        val wrong = (1..12).count { PhotoMatch.same(room(it), room(it + 100)) }
        assertTrue("$wrong", wrong <= 3)
    }

    @Test
    fun darkPicturesArePlain() {
        assertTrue(PhotoMatch.plain(IntArray(64 * 64) { 8 + it % 3 }))
        assertFalse(PhotoMatch.plain(room(3)))
    }

    @Test
    fun picturesPack() {
        val r = room(5)
        assertArrayEquals(r, PhotoMatch.unpack(PhotoMatch.pack(r)))
        assertNull(PhotoMatch.unpack("zz"))
        assertNull(PhotoMatch.unpack(null))
    }
}
