package app.olauncher.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.t3.AssistantChange
import app.olauncher.t3.T3Backup
import app.olauncher.t3.T3AssistantChanges
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Settings
import app.olauncher.t3.T3Sync
import java.util.Date
import kotlin.concurrent.thread

internal object AssistantChangesList {

    private fun settingsRoute(f: Fragment): NavRoute = Routes.itemSettings(f, SettingsFragment.PROJECTS, T3SettingsLists.groupPath("assistant"))

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3a_changes) },
        icon = { _, _ -> FolderIcons.CLOCK },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> settingsRoute(f) },
        settings = { f, _ -> settingsRoute(f) },
        loadsWhenShown = { true },
        preloadFreshMs = 0L,
        load = { context, _ -> rows(context) },
    )

    private fun rows(context: Context): List<DataRow> {
        val offline = listOf(DataRow("offline", context.getString(R.string.t3_offline), section = true))
        app.olauncher.t3.T3Block.current(context)?.let {
            return listOf(DataRow("blocked", app.olauncher.t3.T3Block.words(context, it.until), section = true, wrap = true))
        }
        val changes = try {
            T3AssistantChanges.parse(T3Backup.call(context) { api, _ -> api.assistantChanges() }) ?: return offline
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(context.applicationContext)
            return offline
        }
        val out = ArrayList<DataRow>()
        var day = ""
        for (c in changes) {
            val name = DateFormat.format("EEE d MMM", Date(c.at)).toString()
            if (name != day) {
                day = name
                out += DataRow("day:$name", name, section = true)
            }
            out += row(context, c)
        }
        return out
    }

    private fun row(context: Context, c: AssistantChange): DataRow {
        val time = DateFormat.getTimeFormat(context).format(Date(c.at)).lowercase()
        return DataRow(c.id, listOf(c.what, c.line).filter { it.isNotEmpty() }.joinToString("\n"), FolderIcons.CLOCK, ProjectRegistry.T3_AMBER,
            if (c.undone) context.getString(R.string.t3a_undone) else time, wrap = true, dimHint = false,
            onTap = { f -> show(f, c) },
            actions = if (c.undone) emptyList() else listOf(DataAction(context.getString(R.string.undo)) { f ->
                undo(f, c)
                false
            }))
    }

    private fun show(f: Fragment, c: AssistantChange) {
        val context = f.requireContext()
        val time = DateFormat.getTimeFormat(context).format(Date(c.at)).lowercase()
        val day = DateFormat.format("EEE d MMM", Date(c.at)).toString()
        val words = listOf(c.line, "$day, $time", if (c.undone) context.getString(R.string.t3a_undone) else "").filter { it.isNotEmpty() }.joinToString("\n")
        val sheet = Sheet(context).setMascot(Mascot.SETTINGS).setTitle(c.what).setMessage(words)
        if (!c.undone) sheet.setPositiveButton(R.string.undo) { _, _ -> undo(f, c) }.setNegativeButton(R.string.cancel, null)
        sheet.show()
    }

    private fun undo(f: Fragment, c: AssistantChange) {
        val app = f.requireContext().applicationContext
        thread(name = "t3-assistant-undo") {
            val words = try {
                val note = org.json.JSONObject(T3Backup.call(app) { api, _ -> api.assistantUndo(c.id) }).optString("note")
                T3AssistantStore.refresh(app)
                T3Settings.refresh(app)
                note
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                e.message?.takeIf { e.status != 0 } ?: app.getString(R.string.t3_cant_reach)
            }
            f.activity?.runOnUiThread {
                if (words.isNotBlank()) app.showToast(words)
                if (f.isAdded) (f as? DataListPageFragment)?.reload()
            }
        }
    }
}
