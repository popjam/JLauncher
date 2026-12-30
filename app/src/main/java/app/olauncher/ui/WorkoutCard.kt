package app.olauncher.ui

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.workout.Measure
import app.olauncher.workout.WorkoutRules
import app.olauncher.workout.WorkoutStore
import java.time.LocalDate

internal object WorkoutCard {

    fun show(page: Fragment, workout: Int, id: Int) {
        val context = page.context ?: return
        val app = context.applicationContext
        val exercise = WorkoutStore.book(context).exercise(workout, id) ?: return
        if (WorkoutPages.refuses(context, workout, id)) return
        var value = exercise.value
        val color = WorkoutPages.color()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val big = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = 40f
            gravity = Gravity.CENTER
            setTextColor(ink)
            isSingleLine = true
            text = WorkoutRules.cardText(exercise, value)
        }
        val steps = when (exercise.measure) {
            Measure.WEIGHT -> {
                val small = WorkoutStore.smallStep(context)
                val large = WorkoutStore.largeStep(context)
                listOf(-large, -small, small, large)
            }
            Measure.REPS -> listOf(-1.0, 1.0)
            Measure.TIME -> listOf(-5.0, -1.0, 1.0, 5.0)
        }
        val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        steps.forEachIndexed { i, by ->
            val label = (if (by < 0) "−" else "+") + WorkoutRules.number(kotlin.math.abs(by)) + if (exercise.measure == Measure.TIME) " s" else ""
            buttons.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = label
                textSize = Style.TEXT_BODY
                gravity = Gravity.CENTER
                isSingleLine = true
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color)
                setPadding(0, 14.dpToPx(), 0, 14.dpToPx())
                background = GradientDrawable().apply {
                    cornerRadius = Style.radiusLarge
                    setStroke(1.dpToPx(), color)
                }
                contentDescription = label
                setOnClickListener {
                    value = WorkoutRules.stepped(exercise.measure, value, by)
                    big.text = WorkoutRules.cardText(exercise, value)
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (i == 0) 0 else 8.dpToPx() })
        }
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8.dpToPx(), 0, 4.dpToPx())
            addView(big, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14.dpToPx() })
            addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        Sheet(context).setTitle(exercise.name).setView(view).setPositiveButton(R.string.save) { _, _ ->
            val now = value
            if (now == null || now == exercise.value) return@setPositiveButton
            WorkoutStore.change(app) { WorkoutRules.setValue(it, workout, id, now, LocalDate.now()) }
            if (page is RowPageBody && page.view != null) page.rebuild()
        }.show()
    }
}
