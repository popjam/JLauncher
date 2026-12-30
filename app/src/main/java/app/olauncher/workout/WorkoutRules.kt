package app.olauncher.workout

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class Measure(val id: String) {
    WEIGHT("weight"), REPS("reps"), TIME("time");

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

data class Exercise(
    val id: Int,
    val name: String,
    val muscles: String = "",
    val sets: Int = 3,
    val reps: Int = 10,
    val seconds: Int = 20,
    val measure: Measure = Measure.WEIGHT,
    val weight: Double? = null,
) {
    val key get() = WorkoutRules.key(name)
    val value: Double? get() = when (measure) {
        Measure.WEIGHT -> weight
        Measure.REPS -> reps.toDouble()
        Measure.TIME -> seconds.toDouble()
    }
}

data class Workout(val id: Int, val name: String, val exercises: List<Exercise> = emptyList())

data class Change(val id: Int, val workout: Int, val exercise: String, val date: LocalDate, val measure: Measure, val value: Double, val start: Boolean = false) {
    val key get() = WorkoutRules.key(exercise)
}

data class Session(val id: Int, val workout: Int, val name: String, val date: LocalDate)

data class Turn(val workout: Int, val session: Int)

data class Mark(val before: Int?, val set: Int)

data class Book(
    val workouts: List<Workout> = emptyList(),
    val changes: List<Change> = emptyList(),
    val sessions: List<Session> = emptyList(),
    val round: List<Turn> = emptyList(),
    val marks: Map<LocalDate, Mark> = emptyMap(),
    val next: Int = 1,
    val seeded: Boolean = false,
) {
    fun workout(id: Int) = workouts.firstOrNull { it.id == id }
    fun exercise(workout: Int, id: Int) = workout(workout)?.exercises?.firstOrNull { it.id == id }
}

data class Gain(val amount: Double, val base: Double, val measure: Measure) {
    val share: Double get() = if (base > 0) amount / base else if (amount > 0) 1.0 else 0.0
}

object WorkoutRules {

    const val NAME_MAX = 60
    const val MUSCLES_MAX = 80
    const val SETS_MAX = 50
    const val REPS_MAX = 999
    const val WEIGHT_MAX = 999.0

    fun key(name: String) = name.trim().lowercase()

    fun clean(text: String, max: Int) = text.replace(Regex("\\s+"), " ").trim().take(max).trim()

    fun round(value: Double) = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    fun number(value: Double): String = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    fun valueText(measure: Measure, value: Double) = when (measure) {
        Measure.WEIGHT -> "${number(value)} kg"
        Measure.REPS -> number(value)
        Measure.TIME -> "${number(value)} s"
    }

    private fun times(sets: Int, count: String) = if (sets > 0) "$sets×$count" else "×$count"

    fun rowText(e: Exercise): String = when (e.measure) {
        Measure.WEIGHT -> times(e.sets, e.reps.toString()) + e.weight?.let { " · " + valueText(Measure.WEIGHT, it) }.orEmpty()
        Measure.REPS -> times(e.sets, e.reps.toString()) + " · BW"
        Measure.TIME -> times(e.sets, "${e.seconds} s") + " · BW"
    }

    fun cardText(e: Exercise, value: Double?): String {
        if (value == null) return "–"
        val text = valueText(e.measure, value)
        return if (e.measure == Measure.WEIGHT || e.sets <= 0) text else "${e.sets} × $text"
    }

    fun stepped(measure: Measure, value: Double?, by: Double): Double? = when {
        measure != Measure.WEIGHT -> ((value ?: 1.0) + by).coerceIn(1.0, REPS_MAX.toDouble())
        value == null && by < 0 -> null
        else -> round(((value ?: 0.0) + by).coerceIn(0.0, WEIGHT_MAX))
    }

    fun current(book: Book): Workout? = book.workouts.firstOrNull { w -> book.round.none { it.workout == w.id } } ?: book.workouts.firstOrNull()

    fun doneIds(book: Book): Set<Int> {
        val plan = book.workouts.map { it.id }.toSet()
        return book.round.map { it.workout }.filter { it in plan }.toSet()
    }

    private fun closed(workouts: List<Workout>, round: List<Turn>) =
        if (workouts.isNotEmpty() && workouts.all { w -> round.any { it.workout == w.id } }) emptyList() else round

    fun done(book: Book, workout: Int, date: LocalDate): Book {
        val w = book.workout(workout) ?: return book
        val session = Session(book.next, w.id, w.name, date)
        return book.copy(sessions = book.sessions + session, round = closed(book.workouts, book.round + Turn(w.id, session.id)), next = book.next + 1)
    }

    fun deleteSession(book: Book, id: Int) = book.copy(sessions = book.sessions.filter { it.id != id }, round = book.round.filter { it.session != id })

    fun moveSession(book: Book, id: Int, date: LocalDate) = book.copy(sessions = book.sessions.map { if (it.id == id) it.copy(date = date) else it })

    fun newestSessions(book: Book): List<Session> = book.sessions.sortedWith(compareByDescending<Session> { it.date }.thenByDescending { it.id })

    fun sessionName(book: Book, s: Session) = book.workout(s.workout)?.name ?: s.name

    fun line(book: Book, workout: Int, key: String, measure: Measure): List<Change> =
        book.changes.filter { it.workout == workout && it.measure == measure && it.key == key }.sortedWith(compareBy<Change> { it.date }.thenBy { it.id })

    private fun record(book: Book, workout: Int, name: String, measure: Measure, value: Double, date: LocalDate, start: Boolean = false): Book {
        val line = line(book, workout, key(name), measure)
        val same = line.lastOrNull { it.date == date && !it.start }
        if (same != null) {
            val before = line.getOrNull(line.indexOf(same) - 1)
            return if (before != null && before.value == value) book.copy(changes = book.changes.filter { it.id != same.id })
            else book.copy(changes = book.changes.map { if (it.id == same.id) it.copy(value = value) else it })
        }
        if (line.lastOrNull { it.date <= date }?.value == value) return book
        return book.copy(changes = book.changes + Change(book.next, workout, name, date, measure, value, start), next = book.next + 1)
    }

    private fun replace(book: Book, workout: Int, change: (List<Exercise>) -> List<Exercise>) =
        book.copy(workouts = book.workouts.map { if (it.id == workout) it.copy(exercises = change(it.exercises)) else it })

    fun edit(book: Book, workout: Int, id: Int, today: LocalDate, change: (Exercise) -> Exercise): Book {
        val old = book.exercise(workout, id) ?: return book
        val changed = change(old)
        val new = changed.copy(
            id = old.id, name = old.name,
            sets = changed.sets.coerceIn(0, SETS_MAX), reps = changed.reps.coerceIn(1, REPS_MAX), seconds = changed.seconds.coerceIn(1, REPS_MAX),
            weight = changed.weight?.let { round(it.coerceIn(0.0, WEIGHT_MAX)) },
        )
        if (new == old) return book
        val replaced = replace(book, workout) { list -> list.map { if (it.id == id) new else it } }
        val value = new.value
        if (value == null || new.measure == old.measure && value == old.value) return replaced
        return record(replaced, workout, new.name, new.measure, value, today)
    }

    fun setValue(book: Book, workout: Int, id: Int, value: Double, today: LocalDate): Book = edit(book, workout, id, today) {
        when (it.measure) {
            Measure.WEIGHT -> it.copy(weight = value)
            Measure.REPS -> it.copy(reps = value.toInt())
            Measure.TIME -> it.copy(seconds = value.toInt())
        }
    }

    fun clash(book: Book, from: String, to: String): String? {
        val old = key(from)
        val new = key(to)
        if (old == new) return null
        return book.workouts.firstOrNull { w -> w.exercises.any { it.key == old } && w.exercises.any { it.key == new } }?.name
    }

    fun rename(book: Book, from: String, to: String): Book {
        val old = key(from)
        val name = clean(to, NAME_MAX)
        if (name.isEmpty() || clash(book, from, name) != null) return book
        val target = if (key(name) == old) null else book.workouts.flatMap { it.exercises }.firstOrNull { it.key == key(name) }
        val shown = target?.name ?: name
        return book.copy(
            workouts = book.workouts.map { w ->
                w.copy(exercises = w.exercises.map { e ->
                    if (e.key != old) e else e.copy(name = shown, muscles = target?.muscles?.ifEmpty { null } ?: e.muscles)
                })
            },
            changes = book.changes.map { if (it.key == old) it.copy(exercise = shown) else it },
        )
    }

    fun muscles(book: Book, name: String, muscles: String): Book {
        val key = key(name)
        val text = clean(muscles, MUSCLES_MAX)
        return book.copy(workouts = book.workouts.map { w -> w.copy(exercises = w.exercises.map { if (it.key == key) it.copy(muscles = text) else it }) })
    }

    fun add(book: Book, workout: Int, typed: String, today: LocalDate): Pair<Book, Int?> {
        val w = book.workout(workout) ?: return book to null
        val name = clean(typed, NAME_MAX)
        if (name.isEmpty()) return book to null
        val key = key(name)
        w.exercises.firstOrNull { it.key == key }?.let { return book to it.id }
        val other = book.workouts.flatMap { it.exercises }.firstOrNull { it.key == key }
        var exercise = other?.copy(id = book.next) ?: Exercise(book.next, name)
        val past = line(book, workout, key, exercise.measure).lastOrNull()?.value
        if (past != null) exercise = when (exercise.measure) {
            Measure.WEIGHT -> exercise.copy(weight = past)
            Measure.REPS -> exercise.copy(reps = past.toInt())
            Measure.TIME -> exercise.copy(seconds = past.toInt())
        }
        var after = replace(book.copy(next = book.next + 1), workout) { it + exercise }
        val value = exercise.value
        if (value != null && (other != null || past != null)) after = record(after, workout, exercise.name, exercise.measure, value, today)
        return after to exercise.id
    }

    fun remove(book: Book, workout: Int, id: Int) = replace(book, workout) { list -> list.filter { it.id != id } }

    fun order(book: Book, workout: Int, ids: List<Int>) = replace(book, workout) { list -> placed(list, ids) { it.id } }

    fun move(book: Book, workout: Int, id: Int, to: Int) = replace(book, workout) { list -> moved(list, list.indexOfFirst { it.id == id }, to) }

    private fun <T> moved(list: List<T>, from: Int, to: Int): List<T> {
        if (from < 0) return list
        return list.toMutableList().apply { add(to.coerceIn(0, list.size - 1), removeAt(from)) }
    }

    private fun <T> placed(list: List<T>, ids: List<Int>, id: (T) -> Int): List<T> {
        val byId = list.associateBy(id)
        val named = ids.mapNotNull { byId[it] }
        val rest = named.iterator()
        val chosen = named.map(id).toSet()
        return list.map { if (id(it) in chosen && rest.hasNext()) rest.next() else it }
    }

    fun addWorkout(book: Book, typed: String): Pair<Book, Int?> {
        val name = clean(typed, NAME_MAX)
        if (name.isEmpty()) return book to null
        return book.copy(workouts = book.workouts + Workout(book.next, name), next = book.next + 1) to book.next
    }

    fun renameWorkout(book: Book, id: Int, typed: String): Book {
        val name = clean(typed, NAME_MAX)
        if (name.isEmpty()) return book
        return book.copy(workouts = book.workouts.map { if (it.id == id) it.copy(name = name) else it })
    }

    fun removeWorkout(book: Book, id: Int): Book {
        val workouts = book.workouts.filter { it.id != id }
        return book.copy(workouts = workouts, round = closed(workouts, book.round.filter { it.workout != id }))
    }

    fun orderWorkouts(book: Book, ids: List<Int>) = book.copy(workouts = placed(book.workouts, ids) { it.id })

    fun moveWorkout(book: Book, id: Int, to: Int) = book.copy(workouts = moved(book.workouts, book.workouts.indexOfFirst { it.id == id }, to))

    fun deleteChange(book: Book, id: Int): Book {
        val gone = book.changes.firstOrNull { it.id == id } ?: return book
        val latest = line(book, gone.workout, gone.key, gone.measure).last().id == id
        val after = book.copy(changes = book.changes.filter { it.id != id })
        if (!latest) return after
        val now = line(after, gone.workout, gone.key, gone.measure).lastOrNull()?.value ?: return after
        return replace(after, gone.workout) { list ->
            list.map { e ->
                if (e.key != gone.key) e else when (gone.measure) {
                    Measure.WEIGHT -> e.copy(weight = now)
                    Measure.REPS -> e.copy(reps = now.toInt())
                    Measure.TIME -> e.copy(seconds = now.toInt())
                }
            }
        }
    }

    fun exercises(book: Book): List<Exercise> = book.workouts.flatMap { it.exercises }.distinctBy { it.key }

    fun holding(book: Book, key: String): List<Pair<Workout, Exercise>> =
        book.workouts.mapNotNull { w -> w.exercises.firstOrNull { it.key == key }?.let { w to it } }

    fun perDay(sessions: List<Session>): Map<LocalDate, Int> = sessions.groupingBy { it.date }.eachCount()

    fun weekOf(date: LocalDate, first: DayOfWeek): LocalDate = date.with(TemporalAdjusters.previousOrSame(first))

    fun between(book: Book, from: LocalDate, until: LocalDate) = newestSessions(book).filter { it.date >= from && it.date < until }

    fun gain(book: Book, workout: Int, exercise: Exercise, from: LocalDate, today: LocalDate): Gain? {
        val line = line(book, workout, exercise.key, exercise.measure).filter { it.date <= today }
        if (line.isEmpty()) return null
        val base = line.lastOrNull { it.date < from } ?: line.first { it.date >= from }
        return Gain(round(line.last().value - base.value), base.value, exercise.measure)
    }

    fun best(book: Book, key: String, from: LocalDate, today: LocalDate): Gain? =
        holding(book, key).mapNotNull { (w, e) -> gain(book, w.id, e, from, today) }.maxByOrNull { it.amount }

    fun progress(book: Book, from: LocalDate, today: LocalDate): List<Pair<Exercise, Gain?>> =
        exercises(book).map { it to best(book, it.key, from, today)?.takeIf { g -> g.amount != 0.0 } }
            .sortedByDescending { it.second?.share ?: 0.0 }

    fun gainText(gain: Gain): String? = when {
        gain.amount == 0.0 -> null
        else -> (if (gain.amount > 0) "+" else "−") + valueText(gain.measure, kotlin.math.abs(gain.amount))
    }

    fun fill(current: Int?, rest: (Int) -> Boolean, yes: Int?): Mark? =
        if (yes != null && (current == null || rest(current))) Mark(current, yes) else null

    fun yes(faces: List<Int>, rest: (Int) -> Boolean, score: (Int) -> Int): Int? = faces.filterNot(rest).minByOrNull(score)

    class Answers(val book: Book, val set: Map<LocalDate, Int?>)

    fun answers(before: Book, after: Book, face: (LocalDate) -> Int?, rest: (Int) -> Boolean, yes: Int?): Answers {
        val had = before.sessions.map { it.id to it.date }.toSet()
        val added = after.sessions.filter { (it.id to it.date) !in had }.map { it.date }.toSet()
        val gone = before.sessions.map { it.date }.toSet() - after.sessions.map { it.date }.toSet()
        val marks = after.marks.toMutableMap()
        val set = mutableMapOf<LocalDate, Int?>()
        gone.forEach { date ->
            val mark = marks.remove(date) ?: return@forEach
            if (face(date) == mark.set) set[date] = mark.before
        }
        added.forEach { date ->
            val mark = fill(if (date in set) set[date] else face(date), rest, yes) ?: return@forEach
            set[date] = mark.set
            marks[date] = mark
        }
        return Answers(after.copy(marks = marks), set)
    }

    fun trim(before: Book, after: Book): Pair<Book, Book> {
        val changes = before.changes.toSet() intersect after.changes.toSet()
        val sessions = before.sessions.toSet() intersect after.sessions.toSet()
        fun cut(book: Book) = book.copy(changes = book.changes.filter { it !in changes }, sessions = book.sessions.filter { it !in sessions }, marks = emptyMap())
        return cut(before) to cut(after)
    }

    private fun <T> merged(now: List<T>, before: List<T>, after: List<T>, id: (T) -> Int): List<T>? {
        val was = before.associateBy(id)
        val made = after.associateBy(id)
        val touched = (was.keys + made.keys).filter { was[it] != made[it] }.toSet()
        val current = now.associateBy(id)
        if (touched.any { current[it] != made[it] }) return null
        val kept = now.mapNotNull { if (id(it) in touched) was[id(it)] else it }
        return kept + touched.filter { it !in current }.mapNotNull { was[it] }
    }

    private fun <T> ordered(list: List<T>, before: List<Int>, after: List<Int>, id: (T) -> Int): List<T> {
        if (before == after) return list
        val place = before.withIndex().associate { (i, v) -> v to i }
        return list.sortedBy { place[id(it)] ?: Int.MAX_VALUE }
    }

    private data class Held(val workout: Int, val exercise: Exercise)

    private data class Named(val id: Int, val name: String)

    fun revert(now: Book, before: Book, after: Book): Book? {
        fun held(b: Book) = b.workouts.flatMap { w -> w.exercises.map { Held(w.id, it) } }
        fun named(b: Book) = b.workouts.map { Named(it.id, it.name) }
        val names = merged(named(now), named(before), named(after)) { it.id } ?: return null
        val exercises = merged(held(now), held(before), held(after)) { it.exercise.id } ?: return null
        val changes = merged(now.changes, before.changes, after.changes) { it.id } ?: return null
        val sessions = merged(now.sessions, before.sessions, after.sessions) { it.id } ?: return null
        val workouts = ordered(names, before.workouts.map { it.id }, after.workouts.map { it.id }) { it.id }.map { n ->
            val own = exercises.filter { it.workout == n.id }.map { it.exercise }
            fun ids(b: Book) = b.workout(n.id)?.exercises?.map { it.id }.orEmpty()
            Workout(n.id, n.name, ordered(own, ids(before), ids(after)) { it.id })
        }
        val round = if (now.round == after.round) before.round else now.round - (after.round - before.round.toSet()).toSet()
        return now.copy(workouts = workouts, changes = changes, sessions = sessions, round = round, next = maxOf(now.next, before.next, after.next))
    }

    fun write(book: Book): JSONObject = JSONObject()
        .put("workouts", JSONArray(book.workouts.map { w -> JSONObject().put("id", w.id).put("name", w.name).put("exercises", JSONArray(w.exercises.map(::write))) }))
        .put("changes", JSONArray(book.changes.map { c ->
            JSONObject().put("id", c.id).put("w", c.workout).put("e", c.exercise).put("d", c.date.toString()).put("m", c.measure.id).put("v", c.value)
                .apply { if (c.start) put("s", true) }
        }))
        .put("sessions", JSONArray(book.sessions.map { JSONObject().put("id", it.id).put("w", it.workout).put("n", it.name).put("d", it.date.toString()) }))
        .put("round", JSONArray(book.round.map { JSONArray(listOf(it.workout, it.session)) }))
        .put("marks", JSONObject().apply { book.marks.forEach { (date, m) -> put(date.toString(), JSONArray(listOf(m.before ?: -1, m.set))) } })
        .put("next", book.next)
        .put("seeded", book.seeded)

    private fun write(e: Exercise) = JSONObject().put("id", e.id).put("name", e.name).put("muscles", e.muscles).put("sets", e.sets).put("reps", e.reps)
        .put("seconds", e.seconds).put("measure", e.measure.id).apply { e.weight?.let { put("weight", it) } }

    private fun <T> JSONArray?.map(read: JSONArray.(Int) -> T): List<T> = if (this == null) emptyList() else (0 until length()).map { read(it) }

    fun read(o: JSONObject): Book {
        val marks = o.optJSONObject("marks")
        return Book(
            workouts = o.optJSONArray("workouts").map { i ->
                val w = getJSONObject(i)
                Workout(w.getInt("id"), w.getString("name"), w.optJSONArray("exercises").map { j ->
                    val e = getJSONObject(j)
                    Exercise(e.getInt("id"), e.getString("name"), e.optString("muscles"), e.getInt("sets"), e.getInt("reps"), e.getInt("seconds"),
                        Measure.of(e.getString("measure")) ?: Measure.WEIGHT, if (e.has("weight")) e.getDouble("weight") else null)
                })
            },
            changes = o.optJSONArray("changes").map { i ->
                val c = getJSONObject(i)
                Change(c.getInt("id"), c.getInt("w"), c.getString("e"), LocalDate.parse(c.getString("d")), Measure.of(c.getString("m")) ?: Measure.WEIGHT,
                    c.getDouble("v"), c.optBoolean("s"))
            },
            sessions = o.optJSONArray("sessions").map { i ->
                val s = getJSONObject(i)
                Session(s.getInt("id"), s.getInt("w"), s.getString("n"), LocalDate.parse(s.getString("d")))
            },
            round = o.optJSONArray("round").map { i -> getJSONArray(i).let { Turn(it.getInt(0), it.getInt(1)) } },
            marks = marks?.keys()?.asSequence()?.associate { date ->
                val m = marks.getJSONArray(date)
                LocalDate.parse(date) to Mark(m.getInt(0).takeIf { it >= 0 }, m.getInt(1))
            }.orEmpty(),
            next = o.optInt("next", 1),
            seeded = o.optBoolean("seeded"),
        )
    }

    private class Seed(val name: String, val sets: Int, val count: Int, val weight: Double? = null, val measure: Measure = Measure.WEIGHT)

    private val MUSCLES = mapOf(
        "DB Bench Press" to "Chest, triceps", "Both Arm DB Row" to "Back, biceps", "Seated DB Shoulder Press" to "Shoulders, triceps", "DB Curl" to "Biceps",
        "Dips" to "Chest, triceps", "Face Pulls" to "Rear shoulders, upper back", "Goblet Squat" to "Quads, glutes", "DB Reverse Lunge" to "Quads, glutes",
        "Standing Calf Raises" to "Calves", "Plank" to "Core", "Superman" to "Lower back, glutes", "Dumbbell Floor Press" to "Chest, triceps",
        "Dumbbell Reverse Fly" to "Rear shoulders, upper back", "Bent Over DB Row" to "Back, biceps", "Lateral Raise Sit" to "Side shoulders",
        "DB Hammer Curl" to "Biceps, forearms", "Triceps Rope Extension" to "Triceps", "Lying RB Hamstring Curl" to "Hamstrings",
        "Hanging Leg Raise" to "Abs, hip flexors", "Hip Abductions" to "Outer glutes", "Pull up" to "Back, biceps",
        "Incline DB Press" to "Upper chest, shoulders, triceps", "DB Lateral Raise" to "Side shoulders", "Resistance Band Lat Pulldowns" to "Back, biceps",
        "DB Skull Crushers" to "Triceps", "DB Shrugs" to "Traps", "DB Romanian Deadlifts" to "Hamstrings, glutes", "DB Step Ups" to "Quads, glutes",
    )

    private val PLAN = listOf(
        "Upper A" to listOf(Seed("DB Bench Press", 5, 5, 20.0), Seed("Both Arm DB Row", 4, 10, 20.0), Seed("Seated DB Shoulder Press", 3, 10, 10.0),
            Seed("DB Curl", 3, 10, 16.0), Seed("Dips", 3, 12, measure = Measure.REPS), Seed("Face Pulls", 3, 12)),
        "Lower A + Core" to listOf(Seed("Goblet Squat", 5, 5, 22.5), Seed("DB Reverse Lunge", 4, 10, 13.5), Seed("Standing Calf Raises", 3, 12, 11.0),
            Seed("Plank", 5, 20, measure = Measure.TIME), Seed("Superman", 5, 10, measure = Measure.REPS)),
        "Upper B" to listOf(Seed("Dumbbell Floor Press", 5, 5, 20.0), Seed("Dumbbell Reverse Fly", 3, 12, 10.0), Seed("Bent Over DB Row", 3, 8, 18.0),
            Seed("Lateral Raise Sit", 4, 10, 10.0), Seed("DB Hammer Curl", 3, 10, 16.0), Seed("Triceps Rope Extension", 3, 12)),
        "Lower B + Core" to listOf(Seed("Goblet Squat", 3, 10, 20.0), Seed("Lying RB Hamstring Curl", 4, 10, 8.0),
            Seed("Hanging Leg Raise", 3, 10, measure = Measure.REPS), Seed("Hip Abductions", 3, 12, 10.0), Seed("Pull up", 0, 6, measure = Measure.REPS)),
        "Upper C" to listOf(Seed("Incline DB Press", 4, 10, 20.0), Seed("DB Lateral Raise", 4, 10, 11.5), Seed("Resistance Band Lat Pulldowns", 4, 10, 3.5),
            Seed("DB Curl", 3, 10, 16.0), Seed("DB Skull Crushers", 3, 12, 11.0), Seed("DB Shrugs", 3, 12, 22.5)),
        "Lower C + Core" to listOf(Seed("DB Romanian Deadlifts", 5, 5, 18.0), Seed("DB Step Ups", 3, 10, 13.5), Seed("Hip Abductions", 3, 12),
            Seed("Superman", 3, 10, measure = Measure.REPS), Seed("Plank", 5, 20, measure = Measure.TIME)),
    )

    fun seed(today: LocalDate): Book {
        var book = Book(seeded = true)
        PLAN.forEach { (name, exercises) ->
            val (added, workout) = addWorkout(book, name)
            book = added
            exercises.forEach { s ->
                val e = Exercise(book.next, s.name, MUSCLES[s.name].orEmpty(), s.sets, if (s.measure == Measure.TIME) 10 else s.count,
                    if (s.measure == Measure.TIME) s.count else 20, s.measure, s.weight)
                book = replace(book.copy(next = book.next + 1), workout!!) { it + e }
                e.value?.let { book = record(book, workout, e.name, e.measure, it, today, start = true) }
            }
        }
        return book
    }
}
