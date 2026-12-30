package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.text.InputType
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.workout.Book
import app.olauncher.workout.Exercise
import app.olauncher.workout.Measure
import app.olauncher.workout.WorkoutRules
import app.olauncher.workout.WorkoutStore
import java.time.LocalDate

private const val LIST_ID = "workout.edit"

class WorkoutExercisePagerFragment : DetailPagerFragment() {
    override val listId = LIST_ID
    override fun newPage(): Fragment = WorkoutExerciseFragment()
    override fun args(key: String) = bundleOf(WorkoutExerciseFragment.ID to key)
    override fun keyOf(args: Bundle) = args.getString(WorkoutExerciseFragment.ID).orEmpty()
    override fun listKeys(context: Context): List<String> {
        val workout = WorkoutExerciseFragment.ids(arguments?.getString(WorkoutExerciseFragment.ID)).first
        return WorkoutStore.book(context).workout(workout)?.exercises?.map { WorkoutExerciseFragment.key(workout, it.id) }.orEmpty()
    }
}

class WorkoutExerciseFragment : SettingsBaseFragment() {

    private val ids get() = ids(arguments?.getString(ID))
    private val workout get() = ids.first
    private val exercise get() = ids.second

    private fun now(context: Context) = WorkoutStore.book(context).exercise(workout, exercise)

    override fun title(): String = context?.let { now(it)?.name } ?: getString(R.string.workout_title)
    override fun icon(): String = StatIcons.DUMBBELL
    override val parentRoute: NavRoute?
        get() = context?.let { c -> now(c)?.let { WorkoutPages.exerciseRoute(WorkoutStore.book(c), workout.toString(), it) } }
    override val settingsRoute: NavRoute get() = WorkoutPages.settings(this)

    override fun build() {
        val context = requireContext()
        val e = now(context) ?: run {
            view?.post { if (isAdded && isResumed) findNavController().popBackStack() }
            return
        }
        val app = context.applicationContext
        val w = workout
        val id = exercise

        fun change(transform: (Book) -> Book) {
            WorkoutStore.change(app, transform)
            render()
        }

        fun edit(by: (Exercise) -> Exercise) = change { WorkoutRules.edit(it, w, id, LocalDate.now(), by) }

        fun number(key: String, title: Int, about: Int, value: Int, min: Int, max: Int, set: (Exercise, Int) -> Exercise) =
            numbered(row(key, getString(title), about, value.toString()), value, min, max) { n -> edit { set(it, n) } }

        val items = mutableListOf<SettingItem?>()
        items += textRow(TextRow("workout.name", getString(R.string.alarm_name), e.name, icon = SettingsIcons.NOTES, hint = getString(R.string.alarm_name),
            maxLength = WorkoutRules.NAME_MAX, type = InputType.TYPE_TEXT_FLAG_CAP_WORDS, whenDone = true) { rename(app, w, id, it) })
        items += textRow(TextRow("workout.muscles", getString(R.string.workout_muscles), e.muscles, icon = StatIcons.DUMBBELL, hint = getString(R.string.workout_muscles),
            maxLength = WorkoutRules.MUSCLES_MAX) { typed ->
            WorkoutStore.change(app) { book -> book.exercise(w, id)?.let { WorkoutRules.muscles(book, it.name, typed) } ?: book }
        })
        items += cycle("workout.measure", getString(R.string.workout_measure), R.string.info_workout_measure,
            listOf(getString(R.string.workout_weight), getString(R.string.workout_reps), getString(R.string.workout_time)), e.measure.ordinal) { i ->
            edit { it.copy(measure = Measure.entries[i]) }
        }
        items += number("workout.sets", R.string.workout_sets, R.string.info_workout_sets, e.sets, 0, WorkoutRules.SETS_MAX) { it, n -> it.copy(sets = n) }
        items += if (e.measure == Measure.TIME) number("workout.seconds", R.string.workout_seconds, R.string.info_workout_seconds, e.seconds, 1, WorkoutRules.REPS_MAX) { it, n -> it.copy(seconds = n) }
            else number("workout.reps", R.string.workout_reps, R.string.info_workout_reps, e.reps, 1, WorkoutRules.REPS_MAX) { it, n -> it.copy(reps = n) }
        if (e.measure == Measure.WEIGHT) items += row("workout.weight", getString(R.string.workout_weight), R.string.info_workout_weight,
            e.weight?.let { WorkoutRules.valueText(Measure.WEIGHT, it) } ?: "–",
            control = Control.Number(e.weight, 0.0, WorkoutRules.WEIGHT_MAX, 2, { edit { it.copy(weight = null) } }) { v -> edit { it.copy(weight = v) } })
        present(Rows(items))
    }

    private fun rename(app: Context, workout: Int, id: Int, typed: String) {
        val book = WorkoutStore.book(app)
        val from = book.exercise(workout, id)?.name ?: return
        val to = WorkoutRules.clean(typed, WorkoutRules.NAME_MAX)
        val clash = if (to.isEmpty()) null else WorkoutRules.clash(book, from, to)
        if (clash != null) app.showToast(app.getString(R.string.workout_already, clash))
        else WorkoutStore.change(app) { WorkoutRules.rename(it, from, to) }
        if (isResumed) render()
    }

    companion object {
        const val ID = "workoutExercise"

        fun key(workout: Int, exercise: Int) = "$workout:$exercise"

        fun ids(key: String?): Pair<Int, Int> {
            val parts = key.orEmpty().split(':')
            return (parts.getOrNull(0)?.toIntOrNull() ?: -1) to (parts.getOrNull(1)?.toIntOrNull() ?: -1)
        }

        fun route(context: Context, workout: Int, exercise: Int) = NavRoute(R.id.workoutExerciseFragment, bundleOf(ID to key(workout, exercise)),
            WorkoutStore.book(context).exercise(workout, exercise)?.name.orEmpty())
    }
}
