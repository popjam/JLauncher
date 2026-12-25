package app.olauncher.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.assistant.AssistantOps
import app.olauncher.assistant.AssistantRules
import app.olauncher.assistant.Ctx
import app.olauncher.assistant.Tombstones
import app.olauncher.assistant.jsonOf
import app.olauncher.data.Prefs
import app.olauncher.helper.showToast
import org.json.JSONObject

internal object UndoDelete {

    class Step(val op: String, val args: JSONObject)

    fun step(op: String, vararg args: Pair<String, Any?>) = Step(op, jsonOf(*args))

    private const val FORGET_MS = UNDO_MS + 1_000L
    private val main = Handler(Looper.getMainLooper())

    fun run(context: Context, steps: List<Step>): List<String> {
        val app = context.applicationContext
        val made = ArrayList<String>()
        try {
            steps.forEach { s ->
                val op = AssistantOps.all.getValue(s.op)
                op.apply(Ctx(app, Prefs(app), s.args, "")).tombstone?.let { made += it }
            }
        } catch (e: Exception) {
            restore(app, made)
            throw e
        }
        return made
    }

    fun restore(context: Context, tombstones: List<String>): Boolean {
        val app = context.applicationContext
        return tombstones.reversed().map { id ->
            runCatching { AssistantOps.all.getValue("restore").apply(Ctx(app, Prefs(app), jsonOf("tombstone" to id), "")) }.isSuccess
        }.all { it }
    }

    fun forgetLater(context: Context, tombstones: List<String>, gone: () -> Unit) {
        val app = context.applicationContext
        main.postDelayed({
            if (tombstones.count { Tombstones.take(app, it) != null } > 0) gone()
        }, FORGET_MS)
    }
}

internal fun Fragment.deleteWithUndo(text: String, steps: List<UndoDelete.Step>, gone: () -> Unit = {}, redraw: () -> Unit) {
    val app = requireContext().applicationContext
    val made = try {
        UndoDelete.run(app, steps)
    } catch (e: AssistantRules.Refused) {
        return app.showToast(e.message)
    } catch (e: Exception) {
        android.util.Log.w("UndoDelete", "Couldn't delete", e)
        return app.showToast(app.getString(R.string.same_not_deleted))
    }
    redraw()
    UndoDelete.forgetLater(app, made, gone)
    undoBar(text) {
        if (!UndoDelete.restore(app, made)) app.showToast(app.getString(R.string.same_not_undone))
        if (isAdded && view != null) redraw()
    }
}
