package app.olauncher.assistant

import android.content.Context
import app.olauncher.ui.WorkoutPages
import app.olauncher.workout.Book
import app.olauncher.workout.Exercise
import app.olauncher.workout.Measure
import app.olauncher.workout.Workout
import app.olauncher.workout.WorkoutRules
import app.olauncher.workout.WorkoutStore
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal object WorkoutOps : OpArea {

    const val AREA = "workout"
    private const val KIND = "workout"
    private val FIELDS = listOf("name", "muscles", "sets", "reps", "seconds", "weight", "measure")

    fun obj(e: Exercise): JSONObject = jsonOf("id" to e.id, "name" to e.name, "muscles" to e.muscles, "sets" to e.sets, "reps" to e.reps,
        "seconds" to e.seconds, "measure" to e.measure.id, "weight" to e.weight, "text" to WorkoutRules.rowText(e))

    private fun obj(w: Workout, done: Boolean) = jsonOf("id" to w.id, "name" to w.name, "done" to done, "exercises" to JSONArray(w.exercises.map { hashed(obj(it)) }))

    fun state(book: Book): JSONObject {
        val done = WorkoutRules.doneIds(book)
        return jsonOf(
            "current" to WorkoutRules.current(book)?.id,
            "workouts" to JSONArray(book.workouts.map { hashed(obj(it, it.id in done)) }),
            "sessions" to JSONArray(WorkoutRules.newestSessions(book).map {
                jsonOf("id" to it.id, "workout" to it.workout, "name" to WorkoutRules.sessionName(book, it), "date" to it.date.toString())
            }),
            "changes" to JSONArray(book.changes.sortedWith(compareBy({ it.date }, { it.id })).map {
                jsonOf("id" to it.id, "workout" to it.workout, "exercise" to it.exercise, "date" to it.date.toString(), "measure" to it.measure.id,
                    "value" to it.value, "start" to it.start)
            }),
        )
    }

    fun state(context: Context): JSONObject = state(WorkoutStore.book(context))

    private fun number(c: Ctx, name: String) = c.str(name).toIntOrNull() ?: AssistantRules.invalid("$name is an id number")

    private fun workout(c: Ctx, book: Book = WorkoutStore.book(c.context)): Workout =
        book.workout(number(c, "workout")) ?: AssistantRules.missing("That workout isn't on the phone any more.")

    private fun exercise(c: Ctx, w: Workout): Exercise {
        val id = number(c, "exercise")
        return w.exercises.firstOrNull { it.id == id } ?: AssistantRules.missing("That exercise isn't in ${w.name} any more.")
    }

    private fun date(text: String, today: LocalDate = LocalDate.now()): LocalDate {
        val date = runCatching { LocalDate.parse(text) }.getOrNull() ?: AssistantRules.invalid("date is YYYY-MM-DD")
        if (date > today) AssistantRules.invalid("A session can't be in the future.")
        return date
    }

    private fun workoutRef(w: Workout) = RowRef(WorkoutPages.LIST, "w${w.id}", w.name)

    private fun exerciseRef(e: Exercise) = RowRef(WorkoutPages.EXERCISE, e.key, e.name)

    private fun workoutRow(c: Ctx) = listOf(workoutRef(workout(c)))

    private fun exerciseRows(c: Ctx): List<RowRef> {
        val w = workout(c)
        return listOf(workoutRef(w), exerciseRef(exercise(c, w)))
    }

    private fun changeRows(c: Ctx): List<RowRef> {
        val book = WorkoutStore.book(c.context)
        val id = number(c, "change")
        val change = book.changes.firstOrNull { it.id == id } ?: AssistantRules.missing("That change isn't on the phone any more.")
        val w = book.workout(change.workout) ?: return emptyList()
        return listOfNotNull(workoutRef(w), w.exercises.firstOrNull { it.key == change.key }?.let(::exerciseRef))
    }

    private fun note(c: Ctx, before: Book, after: Book): String {
        val (was, now) = WorkoutRules.trim(before, after)
        return Tombstones.put(c.context, KIND, JSONObject().put("before", WorkoutRules.write(was)).put("after", WorkoutRules.write(now)))
    }

    private fun applied(c: Ctx, before: Any?, after: (Book) -> Any?, transform: (Book) -> Book): Applied {
        val edit = WorkoutStore.change(c.context, transform)
        return Applied(before, after(edit.after), if (edit.changed) note(c, edit.before, edit.after) else null)
    }

    fun edited(book: Book, workout: Int, id: Int, changes: JSONObject, today: LocalDate): Book {
        changes.keys().asSequence().firstOrNull { it !in FIELDS }?.let { AssistantRules.invalid("An exercise has no $it to change (${FIELDS.joinToString()}).") }
        val old = book.exercise(workout, id) ?: AssistantRules.missing("That exercise isn't in that workout any more.")
        fun whole(name: String, was: Int, range: IntRange): Int {
            if (!changes.has(name)) return was
            val n = changes.optString(name).toIntOrNull()
            if (n == null || n !in range) AssistantRules.invalid("$name must be ${range.first} to ${range.last}")
            return n
        }
        val measure = if (changes.has("measure")) Measure.of(changes.optString("measure").lowercase())
            ?: AssistantRules.invalid("measure is ${Measure.entries.joinToString { it.id }}") else old.measure
        val weight = if (!changes.has("weight")) old.weight else {
            val text = changes.text("weight").lowercase()
            if (text.isEmpty() || text == "none") null else {
                val kg = text.toDoubleOrNull()
                if (kg == null || kg !in 0.0..WorkoutRules.WEIGHT_MAX) AssistantRules.invalid("weight must be 0 to ${WorkoutRules.WEIGHT_MAX.toInt()} kg")
                if (measure != Measure.WEIGHT) AssistantRules.invalid("${old.name} is counted in ${if (measure == Measure.TIME) "seconds" else measure.id}, not weight.")
                kg
            }
        }
        val sets = whole("sets", old.sets, 0..WorkoutRules.SETS_MAX)
        val reps = whole("reps", old.reps, 1..WorkoutRules.REPS_MAX)
        val seconds = whole("seconds", old.seconds, 1..WorkoutRules.REPS_MAX)
        var after = WorkoutRules.edit(book, workout, id, today) { it.copy(measure = measure, weight = weight, sets = sets, reps = reps, seconds = seconds) }
        if (changes.has("muscles")) after = WorkoutRules.muscles(after, old.name, changes.text("muscles"))
        if (changes.has("name")) {
            val name = WorkoutRules.clean(changes.text("name"), WorkoutRules.NAME_MAX)
            if (name.isEmpty()) AssistantRules.invalid("name is missing")
            WorkoutRules.clash(after, old.name, name)?.let { AssistantRules.invalid("$it already has $name.") }
            after = WorkoutRules.rename(after, old.name, name)
        }
        return after
    }

    private fun named(c: Ctx): String = WorkoutRules.clean(c.str("name"), WorkoutRules.NAME_MAX).ifEmpty { AssistantRules.invalid("name is missing") }

    private fun position(c: Ctx) = c.int("position").takeIf { it >= 1 } ?: AssistantRules.invalid("position starts at 1")

    override val ops = listOf(
        Op("workout.edit", locks = Locks.both(::exerciseRows)) { c ->
            val w = workout(c)
            val e = exercise(c, w)
            applied(c, obj(e), { it.exercise(w.id, e.id)?.let(::obj) }) { edited(it, w.id, e.id, c.obj("changes"), LocalDate.now()) }
        },
        Op("workout.add", locks = Locks.both(::workoutRow)) { c ->
            val w = workout(c)
            val name = named(c)
            if (w.exercises.any { it.key == WorkoutRules.key(name) }) AssistantRules.invalid("${w.name} already has $name.")
            var made: Int? = null
            applied(c, null, { after -> made?.let { after.exercise(w.id, it) }?.let(::obj) }) { book ->
                val (added, id) = WorkoutRules.add(book, w.id, name, LocalDate.now())
                made = id
                val changes = c.args.optJSONObject("changes")
                if (changes == null || id == null) added else edited(added, w.id, id, changes, LocalDate.now())
            }
        },
        Op("workout.remove", locks = Locks.both(::exerciseRows)) { c ->
            val w = workout(c)
            val e = exercise(c, w)
            applied(c, obj(e), { null }) { WorkoutRules.remove(it, w.id, e.id) }
        },
        Op("workout.move", locks = Locks.both(::exerciseRows)) { c ->
            val w = workout(c)
            val e = exercise(c, w)
            val to = position(c)
            applied(c, w.exercises.indexOfFirst { it.id == e.id } + 1, { after -> after.workout(w.id)?.exercises?.indexOfFirst { it.id == e.id }?.plus(1) }) {
                WorkoutRules.move(it, w.id, e.id, to - 1)
            }
        },
        Op("workout.done", locks = Locks.both { c -> listOf(workoutRef(chosen(c))) }) { c ->
            val w = chosen(c)
            val day = c.optStr("date")?.let { date(it) } ?: LocalDate.now()
            var session: Int? = null
            applied(c, null, { after -> jsonOf("workout" to w.name, "date" to day.toString(), "session" to session, "next" to WorkoutRules.current(after)?.name) }) { book ->
                session = book.next
                WorkoutRules.done(book, w.id, day)
            }
        },
        Op("workout.sessionDelete", locks = Locks.none("sessions can't be locked")) { c ->
            val s = session(c)
            applied(c, s.date.toString(), { null }) { WorkoutRules.deleteSession(it, s.id) }
        },
        Op("workout.sessionDate", locks = Locks.none("sessions can't be locked")) { c ->
            val s = session(c)
            val day = date(c.str("date"))
            applied(c, s.date.toString(), { day.toString() }) { WorkoutRules.moveSession(it, s.id, day) }
        },
        Op("workout.logDelete", locks = Locks.both(::changeRows)) { c ->
            changeRows(c)
            val id = number(c, "change")
            applied(c, id, { null }) { WorkoutRules.deleteChange(it, id) }
        },
        Op("workout.workoutAdd", locks = Locks.undo { _, done -> made(done) }) { c ->
            val name = named(c)
            var made: Int? = null
            applied(c, null, { after -> made?.let { after.workout(it) }?.let { jsonOf("id" to it.id, "name" to it.name) } }) { book ->
                val (added, id) = WorkoutRules.addWorkout(book, name)
                made = id
                added
            }
        },
        Op("workout.workoutRename", locks = Locks.both(::workoutRow)) { c ->
            val w = workout(c)
            val name = named(c)
            applied(c, w.name, { it.workout(w.id)?.name }) { WorkoutRules.renameWorkout(it, w.id, name) }
        },
        Op("workout.workoutRemove", locks = Locks.both(::workoutRow)) { c ->
            val w = workout(c)
            applied(c, w.name, { null }) { WorkoutRules.removeWorkout(it, w.id) }
        },
        Op("workout.workoutMove", locks = Locks.both(::workoutRow)) { c ->
            val w = workout(c)
            val to = position(c)
            applied(c, WorkoutStore.book(c.context).workouts.indexOfFirst { it.id == w.id } + 1, { after -> after.workouts.indexOfFirst { it.id == w.id } + 1 }) {
                WorkoutRules.moveWorkout(it, w.id, to - 1)
            }
        },
    )

    private fun chosen(c: Ctx): Workout = if (c.has("workout")) workout(c)
        else WorkoutRules.current(WorkoutStore.book(c.context)) ?: AssistantRules.missing("There are no workouts on the phone.")

    private fun session(c: Ctx) = number(c, "session").let { id ->
        WorkoutStore.book(c.context).sessions.firstOrNull { it.id == id } ?: AssistantRules.missing("That session isn't on the phone any more.")
    }

    private fun made(done: Applied) = (done.after as? JSONObject)?.optInt("id")?.takeIf { it > 0 }?.let { listOf(RowRef(WorkoutPages.LIST, "w$it", "That workout")) }.orEmpty()

    override val restorers = listOf(Restorer(KIND) { c, data ->
        val before = WorkoutRules.read(data.getJSONObject("before"))
        val after = WorkoutRules.read(data.getJSONObject("after"))
        if (!WorkoutStore.revert(c.context, before, after)) AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
        null
    })
}
