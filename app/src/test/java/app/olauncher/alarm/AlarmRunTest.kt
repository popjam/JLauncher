package app.olauncher.alarm

import app.olauncher.alarm.AlarmRun.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmRunTest {

    private val min = 60_000L
    private fun run(check: AlarmCheck = AlarmCheck.TAP, tasks: List<AlarmTask> = listOf(AlarmTask.STEPS), snoozes: Int = 1) =
        AlarmRun.start(Alarm("a", 420, tasks = tasks, snoozes = snoozes, check = check), AlarmRules(), 1, tasks, 0)

    @Test
    fun snoozesRunOut() {
        val s = run().snooze(min)
        assertEquals(Phase.SNOOZED, s.phase)
        assertEquals(Phase.SNOOZED, s.tick(5 * min).phase)
        val again = s.tick(6 * min)
        assertEquals(Phase.RINGING, again.phase)
        assertEquals(0, again.snoozesLeft)
        assertEquals(again, again.snooze(7 * min))
    }

    @Test
    fun gettingUpEndsSnoozing() {
        val up = run(snoozes = 3).getUp(0)
        assertTrue(up.rings)
        assertEquals(0, up.snoozesLeft)
        assertEquals(up, up.snooze(1))
        assertTrue(run().snooze(0).getUp(1).rings)
    }

    @Test
    fun itRingsUntilEveryTaskIsDone() {
        val one = run(AlarmCheck.OFF, listOf(AlarmTask.STEPS, AlarmTask.SUMS)).taskDone(min)
        assertTrue(one.rings)
        assertEquals(AlarmTask.SUMS, one.task)
        assertEquals(Phase.OVER, one.taskDone(2 * min).phase)
    }

    @Test
    fun tapCheckAsksTwice() {
        val waiting = run().taskDone(0)
        assertEquals(Phase.WAITING, waiting.phase)
        assertEquals(5 * min, waiting.nextAt())
        val second = waiting.tick(5 * min).answered(5 * min + 10)
        assertEquals(Phase.WAITING, second.phase)
        assertEquals(15 * min, second.nextAt())
        assertEquals(Phase.OVER, second.tick(15 * min).answered(15 * min + 1).phase)
    }

    @Test
    fun noAnswerRingsAgainWithEveryTaskAndNoSnooze() {
        val asked = run(tasks = listOf(AlarmTask.SUMS, AlarmTask.STEPS)).taskDone(0).taskDone(0).tick(5 * min)
        val again = asked.tick(6 * min)
        assertEquals(Phase.RINGING, again.phase)
        assertEquals(AlarmTask.SUMS, again.task)
        assertEquals(0, again.snoozesLeft)
    }

    @Test
    fun stepsCheck() {
        val walk = run(AlarmCheck.STEPS).taskDone(0)
        assertEquals(20, walk.walked(20, min).progress)
        assertEquals(Phase.OVER, walk.walked(50, min).phase)
        assertEquals(Phase.RINGING, walk.walked(20, min).tick(15 * min).phase)
    }

    @Test
    fun lyingStillRingsAgain() {
        val watch = run(AlarmCheck.STILL).taskDone(0)
        assertEquals(Phase.RINGING, watch.tick(5 * min).phase)
        val moving = watch.moved(4 * min).moved(8 * min).moved(12 * min)
        assertEquals(Phase.WATCHING, moving.tick(14 * min).phase)
        assertEquals(Phase.OVER, moving.tick(15 * min).phase)
    }

    @Test
    fun nobodyComes() = assertEquals(Phase.MISSED, run().tick(60 * min).phase)

    @Test
    fun aSecondAlarmJoinsTheFirst() {
        val started = run().getUp(0).progressed(12)
        val both = started.joined(Alarm("b", 421, tasks = listOf(AlarmTask.STEPS, AlarmTask.SUMS), steps = 80, snoozes = 0), listOf(AlarmTask.STEPS, AlarmTask.SUMS), min)
        assertEquals(listOf(AlarmTask.STEPS, AlarmTask.SUMS), both.tasks)
        assertEquals(80, both.alarm.steps)
        assertEquals(12, both.progress)
        assertEquals("a", both.alarm.id)
        val woken = run().taskDone(0).joined(Alarm("b", 421), listOf(AlarmTask.SUMS), min)
        assertTrue(woken.rings)
    }

    @Test
    fun anImpossiblePhotoBecomesSteps() {
        val swapped = run(tasks = listOf(AlarmTask.PHOTO)).replaced(AlarmTask.PHOTO, AlarmTask.STEPS)
        assertEquals(AlarmTask.STEPS, swapped.task)
        assertTrue(swapped.fallback)
        assertFalse(swapped.taskDone(0).fallback)
    }

    @Test
    fun itSurvivesBeingWrittenButNotARestart() {
        val r = run(AlarmCheck.STILL, listOf(AlarmTask.SUMS, AlarmTask.TAG)).taskDone(3).progressed(2)
        assertEquals(r, AlarmRun.read(r.json().toString(), 1))
        assertNull(AlarmRun.read(r.json().toString(), 2))
        assertNull(AlarmRun.read("x", 1))
    }
}
