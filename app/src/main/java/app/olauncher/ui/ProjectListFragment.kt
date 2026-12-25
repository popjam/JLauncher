package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.ProjectHints
import app.olauncher.helper.WebCache
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The Projects list page: the built-in projects ([ListSources.projects]) with their icons in their
 * colours, hand-ordered (hold-drag). Tap opens the project's folder page ([ProjectFolders]); the hold
 * menu has Hide.
 *
 * Tapping a row's hint (its right part) jumps straight to what the hint is about ([Folder.hintTarget]
 * of the project's root, [ProjectFolders.openHint]); Back returns here.
 *
 * Each row's value: goosepipe's running update closest to done ("88%") or when the last one
 * finished; the Newsletter's run being made or when its last issue was made ([ProjectHints]); any other
 * project, its root folder's hint (Massage's next appointment, JLauncher's last change). goosepipe's
 * and the Newsletter's come from what's kept from the web, fetched again only while this list is on
 * screen ([onResume]) and no more than every few minutes.
 */
class ProjectListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.projects)
    override val titleIcon: String get() = StatIcons.FOLDER
    override val settingsRoute: NavRoute get() = Routes.settingsList(this)
    override val arrangeName: String get() = ListSources.arrangeName(ListPages.PROJECTS)

    private var keys = emptyList<String>()

    override val loadsOffMain = true

    /** Read off the main thread; compared by what the rows show, so an unchanged list isn't drawn twice */
    private class Rows(val list: List<ListSources.ProjectRow>, val hints: Map<String, String>, val hintTaps: Map<String, (androidx.fragment.app.Fragment) -> Unit>) {
        private val shown = list.map { listOf(it.project.id, it.project.name, it.project.icon, it.project.color, hints[it.project.id]) }
        override fun equals(other: Any?) = other is Rows && other.shown == shown
        override fun hashCode() = shown.hashCode()
    }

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
        val data = loaded as? Rows ?: return
        val all = data.list
        keys = all.map { it.project.id }
        val byId = all.associateBy { it.project.id }
        projects.attach(rows, scroll)
        val shown = ordered(keys)
        if (shown.isEmpty()) rows.addView(emptyRow(getString(R.string.list_no_projects)))
        shown.forEach { key ->
            val item = byId[key] ?: return@forEach
            val project = item.project
            val row = row(project.name, project.icon, project.color, data.hints[key])
            rows.addView(row)
            projects.item(row, key, label = project.name, open = ProjectFolders.route(requireContext(), project.id),
                onTap = { Nav.open(this, ProjectFolders.route(requireContext(), project.id)) },
                onHintTap = data.hintTaps[key]?.let { tap -> { tap(this) } }, actions = listOfNotNull(
                settingsAction { Routes.itemSettings(this, SettingsFragment.PROJECTS, project.id) },
                HoldList.Action(getString(R.string.hide)) { hideItem(key) },
            ))
        }
    }

    /** "88%", "Today", "Yesterday", "3d ago", "14 Nov" */
    private fun hintText(context: Context, hint: ProjectHints.Hint, today: LocalDate): String = when (val text = ProjectHints.text(hint, today)) {
        is ProjectHints.Text.Percent -> context.getString(R.string.proj_hint_percent, text.percent)
        ProjectHints.Text.Today -> context.getString(R.string.today)
        ProjectHints.Text.Yesterday -> context.getString(R.string.yesterday)
        is ProjectHints.Text.DaysAgo -> context.getString(R.string.proj_hint_days_ago, text.days)
        is ProjectHints.Text.Date -> text.date.format(DateTimeFormatter.ofPattern(if (text.withYear) "d MMM yyyy" else "d MMM", Locale.getDefault()))
    }

    override fun onResume() {
        super.onResume()
        refreshHints()
    }

    private fun refreshHints() {
        val now = System.currentTimeMillis()
        val goosepipe = T3Store(requireContext()).signedIn && WebCache.due(GoosepipeUpdates.cached(requireContext()).fetchedAt, now, HINT_MS)
        val newsletter = NewsletterSync.paired(requireContext()) && WebCache.due(newsletterAt, now, HINT_MS)
        val t3 = T3Store(requireContext()).signedIn
        if (!goosepipe && !newsletter && !t3 || fetching) return
        fetching = true
        if (newsletter) newsletterAt = now
        val app = requireContext().applicationContext
        val view = view ?: return run { fetching = false }
        thread(name = "project-hints") {
            val before = load(app)
            if (goosepipe) runCatching { GoosepipeUpdates.fetch(app, minMs = HINT_MS) }
            if (newsletter) runCatching { NewsletterSync.fetch(app) }
            if (t3) T3Sync.refresh(app)
            val changed = load(app) != before
            view.post {
                fetching = false
                if (changed && isResumed && this.view != null) rebuild()
            }
        }
    }

    companion object {
        /** goosepipe's updates and the Newsletter's status are fetched for the list no more often than this */
        private const val HINT_MS = 5 * 60_000L

        /** When the Newsletter's status was last fetched for the list */
        private var newsletterAt = 0L
        private var fetching = false
    }
}
