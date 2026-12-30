package app.olauncher.workout

import android.content.Context
import android.content.SharedPreferences
import app.olauncher.data.BackupManager
import app.olauncher.data.MoodStore
import app.olauncher.helper.StatKind
import app.olauncher.helper.statKind
import app.olauncher.ui.DataLists
import org.json.JSONObject
import java.time.LocalDate

internal object WorkoutStore {

    const val PREFS = "workout"
    private const val BOOK = "book"
    private const val UNREADABLE = "unreadable"
    private const val EDITED = "edited"
    private const val SMALL = "smallStep"
    private const val LARGE = "largeStep"
    private const val FILL = "fillExercise"

    val SMALL_STEPS = listOf(0.25, 0.5, 1.0, 1.25, 2.0)
    val LARGE_STEPS = listOf(1.0, 2.0, 2.5, 5.0, 10.0)
    private const val SMALL_DEFAULT = 0.5
    private const val LARGE_DEFAULT = 2.5

    class Edit(val before: Book, val after: Book) {
        val changed get() = before != after
    }

    private var kept: Pair<String, Book>? = null

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun smallStep(context: Context) = prefs(context).getString(SMALL, null)?.toDoubleOrNull() ?: SMALL_DEFAULT

    fun largeStep(context: Context) = prefs(context).getString(LARGE, null)?.toDoubleOrNull() ?: LARGE_DEFAULT

    fun setSmallStep(context: Context, step: Double) = put(context) { putString(SMALL, WorkoutRules.number(step)) }

    fun setLargeStep(context: Context, step: Double) = put(context) { putString(LARGE, WorkoutRules.number(step)) }

    fun fills(context: Context) = prefs(context).getBoolean(FILL, true)

    fun setFills(context: Context, on: Boolean) = put(context) { putBoolean(FILL, on) }

    private fun put(context: Context, change: SharedPreferences.Editor.() -> Unit) {
        prefs(context).edit().apply(change).commit()
        BackupManager.requestSync(context)
    }

    @Synchronized
    fun book(context: Context): Book {
        val prefs = prefs(context)
        val saved = prefs.getString(BOOK, null)
        if (saved != null) {
            kept?.takeIf { it.first == saved }?.let { return it.second }
            runCatching { WorkoutRules.read(JSONObject(saved)) }.getOrNull()?.let {
                kept = saved to it
                return it
            }
            prefs.edit().putString(UNREADABLE, saved).commit()
        }
        val seeded = WorkoutRules.seed(LocalDate.now())
        write(context, seeded, edited = false)
        return seeded
    }

    private fun write(context: Context, book: Book, edited: Boolean) {
        val saved = WorkoutRules.write(book).toString()
        prefs(context).edit().putString(BOOK, saved).apply { if (edited) putBoolean(EDITED, true) }.commit()
        kept = saved to book
        BackupManager.requestSync(context)
    }

    fun change(context: Context, transform: (Book) -> Book): Edit {
        val edit = synchronized(this) {
            val before = book(context)
            val wanted = transform(before)
            if (wanted == before) return Edit(before, before)
            val after = answers(context.applicationContext, before, wanted)
            write(context, after, edited = true)
            Edit(before, after)
        }
        DataLists.changed()
        return edit
    }

    fun revert(context: Context, before: Book, after: Book): Boolean {
        var reverted = false
        change(context) { now ->
            val back = WorkoutRules.revert(now, before, after)
            reverted = back != null
            back ?: now
        }
        return reverted
    }

    private fun answers(context: Context, before: Book, after: Book): Book {
        if (before.sessions == after.sessions) return after
        val mood = MoodStore(context)
        val data = mood.load()
        if (mood.isUnreadable()) return after
        val stat = data.stats.firstOrNull { context.statKind(it.id, it.name, it.medicine, data) == StatKind.EXERCISE } ?: return after
        val faces = MoodStore.facesFor(stat.scale).let { if (stat.inverted) it.reversed() else it }
        val rest = { face: Int -> if (stat.medicine) face == faces.first() else MoodStore.score(face, stat.inverted) <= 1 }
        val yes = if (fills(context)) WorkoutRules.yes(faces, rest) { MoodStore.score(it, stat.inverted) } else null
        val answers = WorkoutRules.answers(before, after, { data.days[it.toString()]?.face(stat.id) }, rest, yes)
        answers.set.forEach { (date, face) -> mood.setFace(date, stat.id, face) }
        return answers.book
    }

    @Synchronized
    fun restore(context: Context, backup: JSONObject) {
        val prefs = prefs(context)
        val whole = !prefs.getBoolean(EDITED, false)
        val missing = if (whole) backup else BackupManager.onlyMissing(prefs, backup)
        BackupManager.restoreSettings(prefs, missing)
        kept = null
    }
}
