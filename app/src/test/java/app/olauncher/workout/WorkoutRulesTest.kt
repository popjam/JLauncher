package app.olauncher.workout

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class WorkoutRulesTest {

    private val day = LocalDate.of(2026, 3, 2)
    private val seed = WorkoutRules.seed(day)
    private val names = listOf("Upper A", "Lower A + Core", "Upper B", "Lower B + Core", "Upper C", "Lower C + Core")

    private fun id(book: Book, name: String) = book.workouts.first { it.name == name }.id

    private fun find(book: Book, workout: String, exercise: String) = book.workouts.first { it.name == workout }.exercises.first { it.name == exercise }

    private fun done(book: Book, workout: String, date: LocalDate = day) = WorkoutRules.done(book, id(book, workout), date)

    private fun weight(book: Book, workout: String, exercise: String, kg: Double, date: LocalDate) =
        WorkoutRules.setValue(book, id(book, workout), find(book, workout, exercise).id, kg, date)

    private fun line(book: Book, workout: String, exercise: String) =
        WorkoutRules.line(book, id(book, workout), WorkoutRules.key(exercise), find(book, workout, exercise).measure)

    @Test
    fun theSeedIsThePlanWithAStartEntryForEachValue() {
        assertEquals(names, seed.workouts.map { it.name })
        assertEquals(listOf(6, 5, 6, 5, 6, 5), seed.workouts.map { it.exercises.size })
        assertTrue(seed.seeded)
        assertEquals(listOf("5×5 · 20 kg", "4×10 · 20 kg", "3×10 · 10 kg", "3×10 · 16 kg", "3×12 · BW", "3×12"), seed.workouts[0].exercises.map(WorkoutRules::rowText))
        assertEquals("5×20 s · BW", WorkoutRules.rowText(find(seed, "Lower A + Core", "Plank")))
        assertEquals("×6 · BW", WorkoutRules.rowText(find(seed, "Lower B + Core", "Pull up")))
        assertTrue(seed.workouts.flatMap { it.exercises }.all { it.muscles.isNotEmpty() })
        val valued = seed.workouts.flatMap { it.exercises }.count { it.value != null }
        assertEquals(valued, seed.changes.size)
        assertTrue(seed.changes.all { it.start && it.date == day })
        val ids = seed.workouts.map { it.id } + seed.workouts.flatMap { it.exercises.map { e -> e.id } } + seed.changes.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.max() < seed.next)
    }

    @Test
    fun theCurrentWorkoutIsTheFirstNotDoneThisRound() {
        assertEquals("Upper A", WorkoutRules.current(seed)?.name)
        val outOfOrder = done(seed, "Upper B")
        assertEquals("Upper A", WorkoutRules.current(outOfOrder)?.name)
        val two = done(outOfOrder, "Upper A")
        assertEquals("Lower A + Core", WorkoutRules.current(two)?.name)
        val twice = done(two, "Upper A")
        assertEquals("Lower A + Core", WorkoutRules.current(twice)?.name)
        assertEquals(3, twice.sessions.size)
        assertEquals(2, WorkoutRules.doneIds(twice).size)
    }

    @Test
    fun aRoundEndsWhenEveryWorkoutWasDoneAndUndoBringsItBack() {
        val five = names.take(5).fold(seed) { book, name -> done(book, name) }
        val six = done(five, names[5])
        assertEquals(emptySet<Int>(), WorkoutRules.doneIds(six))
        assertEquals("Upper A", WorkoutRules.current(six)?.name)
        val back = WorkoutRules.revert(six, five, six)!!
        assertEquals(5, WorkoutRules.doneIds(back).size)
        assertEquals("Lower C + Core", WorkoutRules.current(back)?.name)
        assertEquals(5, back.sessions.size)
    }

    @Test
    fun deletingASessionTakesItOutOfTheRound() {
        val one = done(seed, "Upper A")
        val gone = WorkoutRules.deleteSession(one, one.sessions.single().id)
        assertEquals("Upper A", WorkoutRules.current(gone)?.name)
        assertTrue(gone.sessions.isEmpty())
    }

    @Test
    fun removingTheLastUndoneWorkoutStartsTheNextRound() {
        val five = names.take(5).fold(seed) { book, name -> done(book, name) }
        val removed = WorkoutRules.removeWorkout(five, id(five, names[5]))
        assertEquals(emptySet<Int>(), WorkoutRules.doneIds(removed))
        assertEquals(5, removed.sessions.size)
    }

    @Test
    fun aSessionKeepsItsNameOnceTheWorkoutIsGone() {
        val one = done(seed, "Upper A")
        val renamed = WorkoutRules.renameWorkout(one, id(one, "Upper A"), "Push")
        assertEquals("Push", WorkoutRules.sessionName(renamed, renamed.sessions.single()))
        val removed = WorkoutRules.removeWorkout(renamed, id(renamed, "Push"))
        assertEquals("Upper A", WorkoutRules.sessionName(removed, removed.sessions.single()))
    }

    @Test
    fun aChangeOnTheFirstDayIsItsOwnEntrySoTheGainCounts() {
        val up = weight(seed, "Upper A", "DB Curl", 17.0, day)
        assertEquals(listOf(16.0, 17.0), line(up, "Upper A", "DB Curl").map { it.value })
        val again = weight(up, "Upper A", "DB Curl", 18.5, day)
        assertEquals(listOf(16.0, 18.5), line(again, "Upper A", "DB Curl").map { it.value })
        val back = weight(again, "Upper A", "DB Curl", 16.0, day)
        assertEquals(listOf(16.0), line(back, "Upper A", "DB Curl").map { it.value })
        val gain = WorkoutRules.gain(again, id(again, "Upper A"), find(again, "Upper A", "DB Curl"), day, day)!!
        assertEquals("+2.5 kg", WorkoutRules.gainText(gain))
    }

    @Test
    fun onlyAChangedValueIsLogged() {
        val w = id(seed, "Upper A")
        val curl = find(seed, "Upper A", "DB Curl")
        val sets = WorkoutRules.edit(seed, w, curl.id, day.plusDays(1)) { it.copy(sets = 4) }
        assertEquals(seed.changes, sets.changes)
        assertEquals(4, sets.exercise(w, curl.id)?.sets)
        assertEquals(seed, weight(seed, "Upper A", "DB Curl", 16.0, day.plusDays(1)))
    }

    @Test
    fun theWeightStepsFromNothingButNotBelowIt() {
        assertNull(WorkoutRules.stepped(Measure.WEIGHT, null, -0.5))
        assertEquals(2.5, WorkoutRules.stepped(Measure.WEIGHT, null, 2.5))
        assertEquals(0.0, WorkoutRules.stepped(Measure.WEIGHT, 1.0, -2.5))
        assertEquals(1.0, WorkoutRules.stepped(Measure.REPS, 1.0, -1.0))
        assertEquals(1.0, WorkoutRules.stepped(Measure.TIME, 3.0, -5.0))
        assertEquals("–", WorkoutRules.cardText(find(seed, "Upper A", "Face Pulls"), null))
        assertEquals("22.5 kg", WorkoutRules.cardText(find(seed, "Upper A", "DB Curl"), 22.5))
        assertEquals("3 × 12", WorkoutRules.cardText(find(seed, "Upper A", "Dips"), 12.0))
        assertEquals("5 × 20 s", WorkoutRules.cardText(find(seed, "Lower A + Core", "Plank"), 20.0))
    }

    @Test
    fun gainsCountFromTheValueThatHeldWhenThePeriodBegan() {
        var book = weight(seed, "Upper A", "DB Curl", 18.0, day.plusDays(10))
        book = weight(book, "Upper A", "DB Curl", 20.0, day.plusDays(40))
        val w = id(book, "Upper A")
        val curl = find(book, "Upper A", "DB Curl")
        val today = day.plusDays(50)
        assertEquals(2.0, WorkoutRules.gain(book, w, curl, day.plusDays(20), today)!!.amount, 0.0)
        assertEquals(4.0, WorkoutRules.gain(book, w, curl, day.minusDays(20), today)!!.amount, 0.0)
        assertEquals(0.0, WorkoutRules.gain(book, w, curl, day.plusDays(45), today)!!.amount, 0.0)
        assertNull(WorkoutRules.gainText(Gain(0.0, 20.0, Measure.WEIGHT)))
        assertEquals("−1", WorkoutRules.gainText(Gain(-1.0, 12.0, Measure.REPS)))
        assertEquals("+5 s", WorkoutRules.gainText(Gain(5.0, 20.0, Measure.TIME)))
    }

    @Test
    fun progressPutsTheBiggestShareFirstAndTakesTheBestWorkout() {
        var book = weight(seed, "Upper A", "DB Bench Press", 25.0, day.plusDays(5))
        book = weight(book, "Upper C", "DB Curl", 24.0, day.plusDays(5))
        book = weight(book, "Upper A", "DB Curl", 17.0, day.plusDays(5))
        val progress = WorkoutRules.progress(book, day, day.plusDays(6))
        assertEquals(listOf("DB Curl", "DB Bench Press"), progress.take(2).map { it.first.name })
        assertEquals(8.0, progress[0].second!!.amount, 0.0)
        assertNull(progress[2].second)
        assertEquals(1, progress.count { it.first.name == "DB Curl" })
    }

    @Test
    fun weeksStartOnTheChosenDay() {
        val sunday = LocalDate.of(2026, 3, 8)
        assertEquals(LocalDate.of(2026, 3, 2), WorkoutRules.weekOf(sunday, DayOfWeek.MONDAY))
        assertEquals(sunday, WorkoutRules.weekOf(sunday, DayOfWeek.SUNDAY))
        val book = done(done(seed, "Upper A", day), "Upper B", sunday)
        assertEquals(mapOf(day to 1, sunday to 1), WorkoutRules.perDay(book.sessions))
        assertEquals(listOf("Upper A"), WorkoutRules.between(book, day, day.plusDays(6)).map { it.name })
        assertEquals(listOf("Upper B", "Upper A"), WorkoutRules.between(book, day, day.plusDays(7)).map { it.name })
    }

    @Test
    fun movingASessionAndDeletingTheLatestChange() {
        val one = done(seed, "Upper A")
        val moved = WorkoutRules.moveSession(one, one.sessions.single().id, day.minusDays(3))
        assertEquals(day.minusDays(3), moved.sessions.single().date)
        val up = weight(seed, "Upper A", "DB Curl", 18.0, day.plusDays(2))
        val gone = WorkoutRules.deleteChange(up, line(up, "Upper A", "DB Curl").last().id)
        assertEquals(16.0, find(gone, "Upper A", "DB Curl").weight)
        assertEquals(1, line(gone, "Upper A", "DB Curl").size)
    }

    @Test
    fun renamingKeepsTheHistoryAndJoinsAnExistingExercise() {
        val up = weight(seed, "Upper A", "DB Curl", 18.0, day.plusDays(2))
        val renamed = WorkoutRules.rename(up, "DB Curl", "Curl")
        assertEquals(2, line(renamed, "Upper A", "Curl").size)
        assertEquals(1, line(renamed, "Upper C", "Curl").size)
        val joined = WorkoutRules.rename(seed, "Goblet Squat", "db step ups")
        assertEquals(2, WorkoutRules.holding(joined, "db step ups").count { it.first.name != "Lower C + Core" })
        assertEquals("DB Step Ups", find(joined, "Upper A".let { "Lower A + Core" }, "DB Step Ups").name)
        assertEquals("Upper A", WorkoutRules.clash(seed, "DB Curl", "Dips"))
        assertEquals(seed, WorkoutRules.rename(seed, "DB Curl", "Dips"))
        assertNull(WorkoutRules.clash(seed, "DB Curl", "db curl"))
    }

    @Test
    fun addingAKnownExerciseCopiesItAndAnUnknownOneStartsEmpty() {
        val (copied, id) = WorkoutRules.add(seed, id(seed, "Lower A + Core"), "db curl", day.plusDays(1))
        val curl = copied.exercise(id(seed, "Lower A + Core"), id!!)!!
        assertEquals("DB Curl", curl.name)
        assertEquals(16.0, curl.weight)
        assertEquals(1, WorkoutRules.line(copied, id(seed, "Lower A + Core"), "db curl", Measure.WEIGHT).size)
        val (fresh, new) = WorkoutRules.add(seed, id(seed, "Upper A"), "  Chest   fly ", day)
        assertEquals("3×10", WorkoutRules.rowText(fresh.exercise(id(seed, "Upper A"), new!!)!!))
        assertEquals("Chest fly", fresh.exercise(id(seed, "Upper A"), new)!!.name)
        val (same, existing) = WorkoutRules.add(seed, id(seed, "Upper A"), "Dips", day)
        assertEquals(seed, same)
        assertEquals(find(seed, "Upper A", "Dips").id, existing)
    }

    @Test
    fun removingKeepsTheHistoryAndAddingItAgainBringsTheValueBack() {
        val up = weight(seed, "Upper A", "DB Bench Press", 24.0, day.plusDays(1))
        val w = id(up, "Upper A")
        val removed = WorkoutRules.remove(up, w, find(up, "Upper A", "DB Bench Press").id)
        assertEquals(up.changes, removed.changes)
        val (again, id) = WorkoutRules.add(removed, w, "DB Bench Press", day.plusDays(3))
        assertEquals(24.0, again.exercise(w, id!!)?.weight)
        assertEquals(removed.changes, again.changes)
    }

    @Test
    fun orderingAndMoving() {
        val w = id(seed, "Upper A")
        val ids = seed.workout(w)!!.exercises.map { it.id }
        assertEquals(ids.reversed(), WorkoutRules.order(seed, w, ids.reversed()).workout(w)!!.exercises.map { it.id })
        assertEquals(ids[5], WorkoutRules.move(seed, w, ids[5], 0).workout(w)!!.exercises.first().id)
        assertEquals("Upper C", WorkoutRules.moveWorkout(seed, id(seed, "Upper C"), 0).workouts.first().name)
    }

    @Test
    fun undoTakesBackOneThingAndKeepsWhatCameLater() {
        val w = id(seed, "Upper A")
        val curl = find(seed, "Upper A", "DB Curl")
        val removed = WorkoutRules.remove(seed, w, curl.id)
        val later = weight(removed, "Upper A", "Dips", 15.0, day.plusDays(1))
        val (was, now) = WorkoutRules.trim(seed, removed)
        val back = WorkoutRules.revert(later, was, now)!!
        assertEquals(seed.workout(w)!!.exercises.map { it.id }, back.workout(w)!!.exercises.map { it.id })
        assertEquals(15, find(back, "Upper A", "Dips").reps)
        assertEquals(later.changes, back.changes)
    }

    @Test
    fun undoRefusesWhatWasChangedSince() {
        val up = weight(seed, "Upper A", "DB Curl", 18.0, day.plusDays(1))
        val more = weight(up, "Upper A", "DB Curl", 20.0, day.plusDays(2))
        val (was, now) = WorkoutRules.trim(seed, up)
        assertNull(WorkoutRules.revert(more, was, now))
        assertNotNull(WorkoutRules.revert(up, was, now))
    }

    private val rest = { face: Int -> face >= 4 }

    @Test
    fun doneSetsYesOnlyOnAnEmptyOrRestDayAndUndoPutsItBack() {
        val after = done(seed, "Upper A")
        for (before in listOf(null, 4)) {
            val made = WorkoutRules.answers(seed, after, { before }, rest, 1)
            assertEquals(mapOf(day to 1), made.set)
            assertEquals(mapOf(day to Mark(before, 1)), made.book.marks)
            val gone = WorkoutRules.deleteSession(made.book, after.sessions.single().id)
            val back = WorkoutRules.answers(made.book, gone, { 1 }, rest, 1)
            assertEquals(mapOf(day to before), back.set)
            assertTrue(back.book.marks.isEmpty())
        }
        assertTrue(WorkoutRules.answers(seed, after, { 0 }, rest, 1).set.isEmpty())
        assertTrue(WorkoutRules.answers(seed, after, { null }, rest, null).set.isEmpty())
    }

    @Test
    fun theAnswerStaysWhenChangedSinceOrAnotherSessionThatDayCounts() {
        val one = WorkoutRules.answers(seed, done(seed, "Upper A"), { null }, rest, 1).book
        val two = WorkoutRules.answers(one, done(one, "Upper B"), { 1 }, rest, 1).book
        val first = WorkoutRules.deleteSession(two, two.sessions.first().id)
        val kept = WorkoutRules.answers(two, first, { 1 }, rest, 1)
        assertTrue(kept.set.isEmpty())
        assertEquals(one.marks, kept.book.marks)
        val none = WorkoutRules.deleteSession(one, one.sessions.single().id)
        assertTrue(WorkoutRules.answers(one, none, { 0 }, rest, 1).set.isEmpty())
        val moved = WorkoutRules.moveSession(one, one.sessions.single().id, day.minusDays(1))
        val across = WorkoutRules.answers(one, moved, { if (it == day) 1 else null }, rest, 1)
        assertEquals(mapOf(day to null, day.minusDays(1) to 1), across.set)
    }

    @Test
    fun yesIsTheLowestAnswerThatIsNotARestDay() {
        val score = { face: Int -> 5 - face }
        assertEquals(3, WorkoutRules.yes(listOf(0, 3, 4), rest, score))
        assertNull(WorkoutRules.yes(listOf(4), rest, score))
    }

    @Test
    fun everythingSurvivesBeingSavedAndAnEmptiedPlanStaysEmpty() {
        var book = weight(seed, "Upper A", "DB Curl", 18.25, day.plusDays(2))
        book = WorkoutRules.answers(book, done(book, "Upper B"), { null }, rest, 1).book
        assertEquals(book, WorkoutRules.read(JSONObject(WorkoutRules.write(book).toString())))
        val empty = book.workouts.fold(book) { b, w -> WorkoutRules.removeWorkout(b, w.id) }
        val read = WorkoutRules.read(JSONObject(WorkoutRules.write(empty).toString()))
        assertTrue(read.workouts.isEmpty())
        assertTrue(read.seeded)
        assertNull(WorkoutRules.current(read))
    }
}
