package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.ChartPeriods
import app.olauncher.helper.Formats
import app.olauncher.helper.Week
import app.olauncher.helper.showToast
import app.olauncher.workout.Book
import app.olauncher.workout.Exercise
import app.olauncher.workout.Workout
import app.olauncher.workout.WorkoutRules
import app.olauncher.workout.WorkoutStore
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

internal object WorkoutPages {

    const val PATH = "jlauncher/workout"
    const val SOURCE = "workout"
    const val LIST = "workout.all"
    const val SESSIONS = "workout.sessions"
    const val PROGRESS = "workout.progress"
    const val EXERCISE = "workout.exercise"
    const val EVERY = "all"
    private const val PROGRESS_ROW = "progress"

    fun color(): Int = ProjectFolders.color(PATH)

    fun home(context: Context): NavRoute = ProjectFolders.route(context, PATH)

    fun settings(from: Fragment): NavRoute = Routes.itemSettings(from, SettingsFragment.PROJECTS, PATH)

    fun next(context: Context): String? = WorkoutRules.current(WorkoutStore.book(context))?.name

    private fun progressRoute(context: Context) = NavRoute(R.id.rowPageFragment, Bundle().apply {
        putString(DataLists.SOURCE, PROGRESS)
        putString(DataLists.KEY, "")
        putString(RowPageFragment.ROW, PROGRESS_ROW)
    }, context.getString(R.string.workout_progress))

    private fun shared(book: Book, exercise: Exercise): Int = WorkoutRules.holding(book, exercise.key).minOfOrNull { it.second.id } ?: exercise.id

    fun exerciseRoute(book: Book, key: String, exercise: Exercise) = NavRoute(R.id.rowPageFragment, Bundle().apply {
        putString(DataLists.SOURCE, EXERCISE)
        putString(DataLists.KEY, key)
        putString(RowPageFragment.ROW, shared(book, exercise).toString())
    }, exercise.name)

    fun lockName(context: Context, row: String): String? {
        val id = row.toIntOrNull() ?: return null
        return WorkoutStore.book(context).workouts.flatMap { it.exercises }.firstOrNull { it.id == id }?.key
    }

    private fun workoutRoute(context: Context, workout: Int) = DataLists.route(context, SOURCE, workout.toString())

    fun lockedUntil(context: Context, workout: Int, exercise: Int? = null): Long? {
        val book = WorkoutStore.book(context)
        val row = exercise?.let { book.exercise(workout, it) }?.let { exerciseRoute(book, workout.toString(), it) }
        return listOfNotNull(RowGate.until(context, workoutRoute(context, workout)), RowGate.until(context, row)).maxOrNull()
    }

    fun refuses(context: Context, workout: Int, exercise: Int? = null): Boolean =
        lockedUntil(context, workout, exercise)?.also { RowGate.showBlock(context, it) } != null

    private fun page(context: Context, book: Book, key: String): Workout? =
        if (key.isEmpty()) WorkoutRules.current(book) else key.toIntOrNull()?.let { book.workout(it) }

    private fun note(key: String, text: String) = DataRow(key, text, "", faint = true, status = false, fixed = true)

    private fun add(key: String, text: String, onTap: (Fragment) -> Unit) = DataRow(key, text, ADD_ICON, color(), fixed = true, onTap = onTap)

    fun sources(): Map<String, DataLists.Source> = mapOf(
        SOURCE to workoutSource(), LIST to listSource(), SESSIONS to sessionSource(), PROGRESS to progressSource(), EXERCISE to exerciseSource(),
    )

    private fun workoutSource() = DataLists.Source(
        title = { c, key -> page(c, WorkoutStore.book(c), key)?.takeIf { key.isNotEmpty() }?.name ?: c.getString(R.string.workout_title) },
        icon = { _, _ -> StatIcons.DUMBBELL },
        iconColor = { _, _ -> color() },
        siblings = { c, key -> if (key.isEmpty()) listOf(key) else WorkoutStore.book(c).workouts.map { it.id.toString() }.let { if (key in it) it else listOf(key) } },
        parent = { f, key -> if (key.isEmpty()) null else f.context?.let { DataLists.route(it, LIST) } },
        settings = { f, _ -> settings(f) },
        searchable = { false },
        actions = { c, key ->
            val workout = page(c, WorkoutStore.book(c), key)
            if (workout == null) emptyList()
            else listOf(ListAction(c.getString(R.string.workout_done), StatIcons.CHECK, locked = lockedUntil(c, workout.id) != null) { f -> done(f, key) })
        },
        reorder = { c, _, keys ->
            val ids = keys.filter { it.startsWith("e") }.mapNotNull { it.drop(1).toIntOrNull() }
            WorkoutStore.change(c) { book ->
                val workout = book.workouts.firstOrNull { w -> w.exercises.any { it.id in ids } } ?: return@change book
                WorkoutRules.order(book, workout.id, ids)
            }
        },
        gone = { c, key -> key.isNotEmpty() && WorkoutStore.book(c).workout(key.toIntOrNull() ?: -1) == null },
        load = ::workoutRows,
    )

    private fun workoutRows(context: Context, key: String): List<DataRow> {
        val book = WorkoutStore.book(context)
        val color = color()
        val rows = mutableListOf<DataRow>()
        val workout = page(context, book, key)
        if (workout == null) rows += note("none", context.getString(R.string.workout_none))
        else {
            if (key.isEmpty()) rows += DataRow("heading", workout.name, color = color, section = true)
            workout.exercises.forEach { e ->
                rows += DataRow("e${e.id}", e.name, StatIcons.DUMBBELL, color, WorkoutRules.rowText(e), open = exerciseRoute(book, workout.id.toString(), e),
                    hintTap = { f -> WorkoutCard.show(f, workout.id, e.id) }, under = e.muscles.ifEmpty { null },
                    actions = listOf(
                        DataAction(context.getString(R.string.edit)) { f -> Nav.open(f, WorkoutExerciseFragment.route(f.requireContext(), workout.id, e.id)); false },
                        DataAction(context.getString(R.string.remove)) { f -> removeExercise(f, workout.id, e); false },
                    ))
            }
            if (workout.exercises.isEmpty()) rows += note("none", context.getString(R.string.workout_no_exercises))
            rows += add("add", context.getString(R.string.workout_add_exercise)) { f -> addExercise(f, workout.id) }
        }
        if (key.isEmpty()) {
            val done = WorkoutRules.doneIds(book).size
            val week = WorkoutRules.weekOf(LocalDate.now(), Week.first)
            val count = book.sessions.count { it.date >= week && it.date < week.plusWeeks(1) }
            rows += DataRow("workouts", context.getString(R.string.workouts), FolderIcons.LIST, color,
                context.getString(R.string.workout_of, done, book.workouts.size).takeIf { book.workouts.isNotEmpty() },
                open = DataLists.route(context, LIST), fixed = true)
            rows += DataRow(PROGRESS_ROW, context.getString(R.string.workout_progress), FolderIcons.PROGRESS, color, Formats.folderCount(count),
                open = progressRoute(context), fixed = true)
        }
        return rows
    }

    private fun done(page: Fragment, key: String) {
        val context = page.context ?: return
        val app = context.applicationContext
        page(app, WorkoutStore.book(app), key)?.let { if (refuses(context, it.id)) return }
        var name = ""
        val edit = WorkoutStore.change(app) { book ->
            val workout = page(app, book, key) ?: return@change book
            name = workout.name
            WorkoutRules.done(book, workout.id, LocalDate.now())
        }
        if (!edit.changed) return
        page.undoBar(app.getString(R.string.workout_done_bar, name)) { WorkoutStore.revert(app, edit.before, edit.after) }
        if (key.isNotEmpty()) Nav.open(page, home(app))
    }

    private fun removeExercise(page: Fragment, workout: Int, exercise: Exercise) {
        val context = page.context ?: return
        if (refuses(context, workout, exercise.id)) return
        val app = context.applicationContext
        val edit = WorkoutStore.change(app) { WorkoutRules.remove(it, workout, exercise.id) }
        if (!edit.changed) return
        page.undoBar(app.getString(R.string.workout_removed, exercise.name)) { WorkoutStore.revert(app, edit.before, edit.after) }
    }

    private fun addExercise(page: Fragment, workout: Int) {
        val context = page.context ?: return
        if (refuses(context, workout)) return
        ask(page, context.getString(R.string.workout_add_exercise), "", R.string.add) { name ->
            val app = context.applicationContext
            var id: Int? = null
            WorkoutStore.change(app) { book -> WorkoutRules.add(book, workout, name, LocalDate.now()).also { id = it.second }.first }
            id?.let { Nav.open(page, WorkoutExerciseFragment.route(app, workout, it)) }
        }
    }

    private fun ask(page: Fragment, title: String, text: String, button: Int, then: (String) -> Unit) {
        val context = page.context ?: return
        val box = EditText(context).apply {
            setText(text)
            setSelection(this.text.length)
            hint = context.getString(R.string.alarm_name)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            filters = arrayOf(InputFilter.LengthFilter(WorkoutRules.NAME_MAX))
        }
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        Sheet(context).setTitle(title).setView(view).showKeyboard().setNegativeButton(R.string.cancel, null)
            .setPositiveButton(button) { _, _ ->
                val typed = WorkoutRules.clean(box.text.toString(), WorkoutRules.NAME_MAX)
                if (typed.isNotEmpty() && page.isAdded) then(typed)
            }.show()
    }

    private fun listSource() = DataLists.Source(
        title = { c, _ -> c.getString(R.string.workouts) },
        icon = { _, _ -> FolderIcons.LIST },
        iconColor = { _, _ -> color() },
        parent = { f, _ -> f.context?.let { home(it) } },
        settings = { f, _ -> settings(f) },
        searchable = { false },
        reorder = { c, _, keys ->
            val ids = keys.filter { it.startsWith("w") }.mapNotNull { it.drop(1).toIntOrNull() }
            WorkoutStore.change(c) { WorkoutRules.orderWorkouts(it, ids) }
        },
        load = { c, _ ->
            val book = WorkoutStore.book(c)
            val done = WorkoutRules.doneIds(book)
            val rows = book.workouts.map { w ->
                DataRow("w${w.id}", w.name, if (w.id in done) StatIcons.CHECK else StatIcons.DUMBBELL, color(), open = DataLists.route(c, SOURCE, w.id.toString()),
                    actions = listOf(
                        DataAction(c.getString(R.string.rename)) { f -> renameWorkout(f, w); false },
                        DataAction(c.getString(R.string.remove)) { f -> removeWorkout(f, w); false },
                    ))
            }.toMutableList()
            if (rows.isEmpty()) rows += note("none", c.getString(R.string.workout_none))
            rows += add("add", c.getString(R.string.workout_add)) { f ->
                val context = f.context ?: return@add
                ask(f, context.getString(R.string.workout_add), "", R.string.add) { name ->
                    val app = context.applicationContext
                    var id: Int? = null
                    WorkoutStore.change(app) { book -> WorkoutRules.addWorkout(book, name).also { id = it.second }.first }
                    id?.let { Nav.open(f, DataLists.route(app, SOURCE, it.toString())) }
                }
            }
            rows
        },
    )

    private fun renameWorkout(page: Fragment, workout: Workout) {
        val context = page.context ?: return
        ask(page, context.getString(R.string.rename), workout.name, R.string.save) { name ->
            WorkoutStore.change(context.applicationContext) { WorkoutRules.renameWorkout(it, workout.id, name) }
        }
    }

    private fun removeWorkout(page: Fragment, workout: Workout) {
        val app = page.context?.applicationContext ?: return
        val edit = WorkoutStore.change(app) { WorkoutRules.removeWorkout(it, workout.id) }
        if (!edit.changed) return
        page.undoBar(app.getString(R.string.workout_removed, workout.name)) { WorkoutStore.revert(app, edit.before, edit.after) }
    }

    private fun sessionSource() = DataLists.Source(
        title = { c, _ -> c.getString(R.string.workout_sessions) },
        icon = { _, _ -> FolderIcons.CALENDAR },
        iconColor = { _, _ -> color() },
        parent = { f, _ -> f.context?.let { progressRoute(it) } },
        settings = { f, _ -> settings(f) },
        searchable = { false },
        empty = { R.string.workout_no_sessions },
        deletes = { f, keys -> deleteSessions(f, keys.mapNotNull { it.removePrefix("s").toIntOrNull() }.toSet()) },
        load = { c, _ ->
            val book = WorkoutStore.book(c)
            val today = LocalDate.now()
            WorkoutRules.newestSessions(book).map { s ->
                DataRow("s${s.id}", WorkoutRules.sessionName(book, s), StatIcons.DUMBBELL, color(), Formats.date(s.date, today),
                    actions = listOf(
                        DataAction(c.getString(R.string.workout_change_date)) { f -> changeDate(f, s.id, s.date); false },
                        DataAction(c.getString(R.string.action_delete)) { f -> deleteSessions(f, setOf(s.id)); false },
                    ))
            }
        },
    )

    private fun changeDate(page: Fragment, id: Int, date: LocalDate) {
        val context = page.context ?: return
        val today = LocalDate.now()
        Sheet.pickDate(context, context.getString(R.string.workout_change_date), date, min = today.minusYears(10), max = today) { picked ->
            WorkoutStore.change(context.applicationContext) { WorkoutRules.moveSession(it, id, picked) }
        }.show()
    }

    private fun deleteSessions(page: Fragment, ids: Set<Int>) {
        val app = page.context?.applicationContext ?: return
        val edit = WorkoutStore.change(app) { book -> ids.fold(book) { b, id -> WorkoutRules.deleteSession(b, id) } }
        if (!edit.changed) return
        page.undoBar(app.getString(R.string.workout_session_deleted)) { WorkoutStore.revert(app, edit.before, edit.after) }
    }

    private fun progressSource() = DataLists.Source(
        title = { c, _ -> c.getString(R.string.workout_progress) },
        icon = { _, _ -> FolderIcons.PROGRESS },
        iconColor = { _, _ -> color() },
        parent = { f, _ -> f.context?.let { home(it) } },
        settings = { f, _ -> settings(f) },
        host = { c, _ -> home(c) },
        searchable = { false },
        load = { c, _ ->
            val name = c.getString(R.string.workout_progress)
            listOf(DataRow(PROGRESS_ROW, name, FolderIcons.PROGRESS, color(), page = RowPage(settings = { f -> settings(f) }) { context -> progress(context) }))
        },
    )

    private fun exerciseRows(context: Context, book: Book, list: List<Exercise>): List<DataRow> = list.map { e ->
        val id = shared(book, e)
        DataRow(id.toString(), e.name, StatIcons.DUMBBELL, color(), WorkoutRules.rowText(e),
            page = RowPage(settings = { f ->
                val now = WorkoutStore.book(f.requireContext())
                WorkoutRules.holding(now, e.key).firstOrNull()?.let { (w, own) -> WorkoutExerciseFragment.route(f.requireContext(), w.id, own.id) }
            }) { c -> exercise(c, id) })
    }

    private fun exerciseSource() = DataLists.Source(
        title = { c, _ -> c.getString(R.string.workout_title) },
        icon = { _, _ -> StatIcons.DUMBBELL },
        iconColor = { _, _ -> color() },
        parent = { f, key -> f.context?.let { back(it, key) } },
        host = ::back,
        searchable = { false },
        load = { c, key ->
            val book = WorkoutStore.book(c)
            val list = if (key == EVERY) WorkoutRules.exercises(book) else book.workout(key.toIntOrNull() ?: -1)?.exercises.orEmpty()
            exerciseRows(c, book, list)
        },
    )

    private fun back(context: Context, key: String): NavRoute {
        if (key == EVERY) return progressRoute(context)
        val current = WorkoutRules.current(WorkoutStore.book(context))?.id?.toString()
        return if (key == current) home(context) else DataLists.route(context, SOURCE, key)
    }

    private fun day(date: LocalDate) = date.toEpochDay()

    private fun shortDate(date: LocalDate) = date.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))

    private fun month(date: LocalDate) = date.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())

    private fun ticks(from: LocalDate, until: LocalDate, span: ChartPeriods.Span): List<Pair<Long, String>> {
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { it < until }
        val months = generateSequence(from.withDayOfMonth(1)) { it.plusMonths(1) }.takeWhile { it < until }.filter { it >= from }.toList()
        return when (span) {
            ChartPeriods.Span.WEEK -> days.map { day(it) to it.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()) }.toList()
            ChartPeriods.Span.MONTH -> days.filter { it.dayOfMonth % 7 == 1 }.map { day(it) to it.dayOfMonth.toString() }.toList()
            else -> if (months.size < 2) listOf(day(from) to shortDate(from))
            else {
                val every = (months.size + 3) / 4
                months.filterIndexed { i, _ -> i % every == 0 }.map { day(it) to month(it) }
            }
        }
    }

    private val LINES = listOf(Style.Palette.TEAL, Style.Palette.AMBER, Style.Palette.LAVENDER, Style.Palette.SKY, Style.Palette.PINK)

    private fun exercise(context: Context, id: Int): RowContent {
        val book = WorkoutStore.book(context)
        val key = book.workouts.flatMap { it.exercises }.firstOrNull { it.id == id }?.key
        val held = key?.let { WorkoutRules.holding(book, it) }.orEmpty()
        if (held.isEmpty()) return RowContent(listOf(RowPart.Rows(emptyList(), context.getString(R.string.no_data))), book)
        val today = LocalDate.now()
        val measure = held.first().second.measure
        val lines = held.filter { it.second.measure == measure }.mapIndexed { i, (w, e) ->
            Triple(w, e, LINES[i % LINES.size]) to WorkoutRules.line(book, w.id, e.key, e.measure).filter { it.date <= today }
        }
        val colors = held.map { (w, _) -> lines.firstOrNull { it.first.first.id == w.id }?.first?.third ?: color() }

        val rows = held.mapIndexed { i, (w, e) ->
            DataRow("line${w.id}", w.name, StatIcons.DUMBBELL, colors[i], e.value?.let { WorkoutRules.valueText(e.measure, it) } ?: "–",
                onTap = { f -> WorkoutCard.show(f, w.id, e.id) })
        }.toMutableList()
        rows += DataRow("heading", context.getString(R.string.workout_changes), color = color(), section = true)
        val changes = held.flatMap { (w, e) -> WorkoutRules.line(book, w.id, e.key, e.measure).map { it to w } }
            .sortedWith(compareByDescending<Pair<app.olauncher.workout.Change, Workout>> { it.first.date }.thenByDescending { it.first.id })
        changes.forEach { (change, w) ->
            rows += DataRow("c${change.id}", Formats.date(change.date, today), FolderIcons.CALENDAR, colors[held.indexOfFirst { it.first.id == w.id }],
                WorkoutRules.valueText(change.measure, change.value), under = w.name.takeIf { held.size > 1 },
                actions = listOf(DataAction(context.getString(R.string.action_delete)) { f -> deleteChange(f, change.id); false }))
        }
        if (changes.isEmpty()) rows += note("none", context.getString(R.string.workout_no_changes))

        val all = lines.flatMap { it.second }
        if (all.isEmpty()) return RowContent(listOf(RowPart.Rows(rows)), book)
        val first = all.minOf { it.date }
        val spans = listOf(ChartPeriods.Span.WEEK to R.string.lists_week, ChartPeriods.Span.MONTH to R.string.lists_month,
            ChartPeriods.Span.YEAR to R.string.lists_year, ChartPeriods.Span.ALL to R.string.lists_all).map { (span, label) ->
            val (from, until) = if (span == ChartPeriods.Span.ALL) first to maxOf(today.plusDays(1), first.plusDays(7))
                else ChartPeriods.range(span, 0, today, Week.first, first)
            val end = minOf(today, until.minusDays(1))
            val series = lines.map { (line, changed) ->
                val held0 = changed.lastOrNull { it.date < from }
                val points = mutableListOf<RowPart.Point>()
                held0?.let { points.add(RowPart.Point(day(from), it.value.toFloat())) }
                changed.filter { it.date >= from && it.date <= end }.forEach { points.add(RowPart.Point(day(it.date), it.value.toFloat())) }
                points.lastOrNull()?.let { if (it.at < day(end)) points.add(RowPart.Point(day(end), it.value)) }
                RowPart.Series(points, line.third)
            }
            val name = context.getString(label)
            RowPart.LineSpan(name, name, day(from), maxOf(day(until.minusDays(1)), day(from) + 1), series.first().points, ticks(from, until, span),
                rows = rows, more = series.drop(1))
        }
        val values = all.map { it.value.toFloat() }
        val pad = maxOf((values.max() - values.min()) * 0.2f, 1f)
        val part = RowPart.Line(spans, lines.first().first.third, { WorkoutRules.number(it.toDouble()) }, top = ceil(values.max() + pad),
            low = maxOf(0f, floor(values.min() - pad)), step = true, start = 3)
        return RowContent(listOf(part), book)
    }

    private fun deleteChange(page: Fragment, id: Int): Boolean {
        val context = page.context ?: return false
        val app = context.applicationContext
        val book = WorkoutStore.book(app)
        book.changes.firstOrNull { it.id == id }?.let { change ->
            val held = book.workout(change.workout)?.exercises?.firstOrNull { it.key == change.key }
            if (refuses(context, change.workout, held?.id)) return false
        }
        val edit = WorkoutStore.change(app) { WorkoutRules.deleteChange(it, id) }
        if (!edit.changed) return false
        (page as? RowPageBody)?.rebuild()
        page.undoBar(app.getString(R.string.workout_change_deleted)) {
            WorkoutStore.revert(app, edit.before, edit.after)
            if (page.isAdded && page.view != null) (page as? RowPageBody)?.rebuild()
        }
        return false
    }

    private fun progress(context: Context): RowContent {
        val book = WorkoutStore.book(context)
        val today = LocalDate.now()
        val week = WorkoutRules.weekOf(today, Week.first)
        val values = WorkoutRules.perDay(book.sessions.filter { it.date <= today }).mapValues { it.value.toFloat() }

        fun weekly(from: LocalDate, label: (LocalDate) -> String) =
            generateSequence(from) { it.plusWeeks(1) }.takeWhile { it <= week }.map { ChartPeriods.Bar(it, it.plusWeeks(1), label(it)) }.toList()

        fun monthStart(start: LocalDate) = start.plusDays(6).takeIf { it.dayOfMonth <= 7 }?.month?.getDisplayName(TextStyle.NARROW, Locale.getDefault()).orEmpty()

        val eight = weekly(week.minusWeeks(7)) { start ->
            book.sessions.count { it.date >= start && it.date < start.plusWeeks(1) && it.date <= today }.toString()
        }
        val year = weekly(week.minusWeeks(51), ::monthStart)
        val first = book.sessions.minOfOrNull { it.date }?.let { WorkoutRules.weekOf(it, Week.first) } ?: week
        val start = minOf(first, week.minusWeeks(7))
        val all = weekly(start, ::monthStart).let { weeks ->
            if (weeks.size <= 104) weeks
            else generateSequence(start.withDayOfMonth(1)) { it.plusMonths(1) }.takeWhile { it <= today }
                .map { ChartPeriods.Bar(it, it.plusMonths(1), if (it.monthValue == 1) it.year.toString() else "") }.toList()
        }

        fun rows(from: LocalDate): List<DataRow> {
            val count = book.sessions.count { it.date >= from && it.date <= today }
            val exercises = WorkoutRules.progress(book, from, today).map { (e, gain) ->
                DataRow("x${e.id}", e.name, StatIcons.DUMBBELL, color(), gain?.let { WorkoutRules.gainText(it) }, open = exerciseRoute(book, EVERY, e))
            }
            return listOf(DataRow("sessions", context.getString(R.string.workout_sessions), FolderIcons.CALENDAR, color(), Formats.count(count),
                open = DataLists.route(context, SESSIONS))) + exercises.ifEmpty { listOf(note("none", context.getString(R.string.workout_no_exercises))) }
        }

        fun picked(bar: ChartPeriods.Bar): List<DataRow> = WorkoutRules.between(book, bar.from, bar.until).map { s ->
            DataRow("s${s.id}", WorkoutRules.sessionName(book, s), StatIcons.DUMBBELL, color(), Formats.date(s.date, today),
                open = DataLists.route(context, SESSIONS))
        }

        fun title(bar: ChartPeriods.Bar) = shortDate(bar.from) + " – " + shortDate(bar.until.minusDays(1))

        fun span(label: String, bars: List<ChartPeriods.Bar>) = RowPart.BarsSpan(label, label, bars, ::title, rows(bars.first().from), ::picked)

        val spans = listOf(
            span(context.getString(R.string.workout_eight_weeks), eight),
            span(context.getString(R.string.lists_year), year),
            span(context.getString(R.string.lists_all), all),
        )
        return RowContent(listOf(RowPart.Bars(values, color(), context.getString(R.string.workout_sessions), StatIcons.DUMBBELL,
            text = { Formats.count(it.toInt()) }, total = true, opensDay = false, spans = spans)), Triple(book, today, week))
    }
}
