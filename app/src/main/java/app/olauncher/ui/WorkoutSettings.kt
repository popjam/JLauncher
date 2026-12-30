package app.olauncher.ui

import app.olauncher.R
import app.olauncher.workout.WorkoutRules
import app.olauncher.workout.WorkoutStore

internal fun workoutSettingsRows(page: SettingsFragment): SettingsBaseFragment.Rows {
    val context = page.requireContext()

    fun step(id: String, title: Int, about: Int, choices: List<Double>, now: Double, set: (Double) -> Unit): SettingRow {
        val all = (choices + now).distinct().sorted()
        val words = all.map { "${WorkoutRules.number(it)} kg" }
        return page.picked(page.row(id, context.getString(title), about, "${WorkoutRules.number(now)} kg"), words, all.indexOf(now)) {
            set(all[it])
            page.render()
        }
    }

    return SettingsBaseFragment.Rows(listOf(
        step("workout.smallStep", R.string.workout_small_step, R.string.info_workout_small_step, WorkoutStore.SMALL_STEPS, WorkoutStore.smallStep(context)) {
            WorkoutStore.setSmallStep(context, it)
        },
        step("workout.largeStep", R.string.workout_large_step, R.string.info_workout_large_step, WorkoutStore.LARGE_STEPS, WorkoutStore.largeStep(context)) {
            WorkoutStore.setLargeStep(context, it)
        },
        page.switch("workout.fillExercise", context.getString(R.string.workout_fill), R.string.info_workout_fill, WorkoutStore.fills(context)) {
            WorkoutStore.setFills(context, it)
            page.render()
        },
    ))
}
