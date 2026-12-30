package app.olauncher.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.ProjectHints
import app.olauncher.helper.Reach
import app.olauncher.t3.T3Sync
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class ProjectListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.projects)
    override val titleIcon: String get() = StatIcons.FOLDER
    override val settingsRoute: NavRoute get() = Routes.settingsList(this)
    override val arrangeName: String get() = ListSources.arrangeName(ListPages.PROJECTS)

    private var keys = emptyList<String>()

    override val loadsOffMain = true

    private class Rows(val list: List<ListSources.ProjectRow>, val hints: Map<String, String>, val hintTaps: Map<String, (androidx.fragment.app.Fragment) -> Unit>) {
        val look = list.map { listOf(it.project.id, it.project.name, it.project.icon, it.project.color) }
    }

    private var drawnLook: List<Any?>? = null
    private val values = HashMap<String, Pair<View, TextView>>()

    override fun load(context: Context): Any {
        val list = ListSources.projects(context)
        val hints = list.mapNotNull { row -> hint(context, row)?.let { row.project.id to it } }.toMap()
        val taps = list.mapNotNull { row ->
            val root = ProjectFolders.find(row.project.id) ?: return@mapNotNull null
            ProjectFolders.hintTap(context, root, hints[row.project.id])?.let { row.project.id to it }
        }.toMap()
        return Rows(list, hints, taps)
    }

    /** A row's hint from what's kept: goosepipe's and the Newsletter's own, else its root folder's */
    private fun hint(context: Context, row: ListSources.ProjectRow): String? {
        val own = when (row.project.id) {
            ProjectRegistry.NEWSLETTER -> NewsletterSync.cached(context)?.let { ProjectHints.newsletter(it.status, it.issues) }
            else -> null
        }
        if (own != null) return hintText(context, own, LocalDate.now())
        return ProjectFolders.find(row.project.id)?.hint?.let { runCatching { it(context) }.getOrNull() }
    }

    private val projects = holdList<String>(
        onReorder = { shown -> saveOrder(shown, keys) },
        onRemove = { picked -> hideAll(ListPages.PROJECTS, picked) },
        removeLabel = R.string.hide,
    )

    override fun render() {
        values.clear()
        val data = loaded as? Rows ?: return
        val all = data.list
        keys = all.map { it.project.id }
        drawnLook = data.look
        val byId = all.associateBy { it.project.id }
        projects.attach(rows, scroll)
        val offline = T3FolderHints.offline(requireContext())
        val shown = ordered(keys)
        if (shown.isEmpty()) rows.addView(emptyRow(getString(R.string.list_no_projects)))
        shown.forEach { key ->
            val item = byId[key] ?: return@forEach
            val project = item.project
            val row = row(project.name, project.icon, project.color, valueOf(data, key, offline))
            ((row as? ViewGroup)?.getChildAt(2) as? TextView)?.let { values[key] = row to it }
            rows.addView(row)
            val open = { Nav.open(this, ProjectFolders.route(requireContext(), project.id)) }
            projects.item(row, key, label = project.name, open = ProjectFolders.route(requireContext(), project.id), onTap = open,
                onHintTap = { hintTap(key)?.invoke(this) ?: open() }, actions = listOfNotNull(
                settingsAction { Routes.itemSettings(this, SettingsFragment.PROJECTS, project.id) },
                HoldList.Action(getString(R.string.hide)) { hideItem(key) },
            ))
        }
    }

    private fun valueOf(data: Rows, key: String, offline: String?): String =
        (offline.takeIf { key == ProjectRegistry.T3 } ?: data.hints[key]).orEmpty()

    private fun hintTap(key: String): ((androidx.fragment.app.Fragment) -> Unit)? =
        (loaded as? Rows)?.hintTaps?.get(key)?.takeIf { key != ProjectRegistry.T3 || T3FolderHints.offline(requireContext()) == null }

    override fun showValues(): Boolean {
        val data = loaded as? Rows ?: return false
        if (values.isEmpty() || data.look != drawnLook) {
            if (!HoldRow.isOpen() && !projects.busy) return false
            main.removeCallbacks(redrawLater)
            main.postDelayed(redrawLater, HELD_MS)
            return true
        }
        val offline = T3FolderHints.offline(requireContext())
        values.forEach { (key, at) ->
            val (row, value) = at
            val text = valueOf(data, key, offline)
            if (row.getTag(R.id.lockedRow) == null && value.text.toString() != text) value.text = text
        }
        return true
    }

    /** "88%", "Today", "Yesterday", "3d ago", "14 Nov" */
    private fun hintText(context: Context, hint: ProjectHints.Hint, today: LocalDate): String = when (val text = ProjectHints.text(hint, today)) {
        is ProjectHints.Text.Percent -> context.getString(R.string.proj_hint_percent, text.percent)
        ProjectHints.Text.Today -> context.getString(R.string.today)
        ProjectHints.Text.Yesterday -> context.getString(R.string.yesterday)
        is ProjectHints.Text.DaysAgo -> context.getString(R.string.proj_hint_days_ago, text.days)
        is ProjectHints.Text.Date -> text.date.format(DateTimeFormatter.ofPattern(if (text.withYear) "d MMM yyyy" else "d MMM", Locale.getDefault()))
    }

    private val main = Handler(Looper.getMainLooper())

    private val redrawLater = Runnable { if (isResumed && view != null && !showValues()) rebuild() }

    private val onHints: () -> Unit = { hintsChanged() }

    private fun hintsChanged() {
        if (!isResumed || view == null) return
        showValues()
        reloadQuietly()
    }

    override fun onStart() {
        Reach.addServerListener(requireContext(), onHints)
        super.onStart()
    }

    override fun onResume() {
        super.onResume()
        T3Sync.addListener(onHints)
        val hidden = ListSources.hidden(requireContext(), ListPages.PROJECTS)
        ProjectsLive.shown(this, ProjectRegistry.upgraded.map { it.id }.filter { it !in hidden }.toSet(), onTick = onHints, changed = onHints)
    }

    override fun onPause() {
        T3Sync.removeListener(onHints)
        main.removeCallbacks(redrawLater)
        super.onPause()
    }

    override fun onStop() {
        Reach.removeServerListener(requireContext(), onHints)
        super.onStop()
    }

    override fun onDestroyView() {
        values.clear()
        drawnLook = null
        super.onDestroyView()
    }

    private companion object {
        const val HELD_MS = 1_000L
    }
}
