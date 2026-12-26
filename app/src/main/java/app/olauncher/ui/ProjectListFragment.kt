package app.olauncher.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.R
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.OneAtATime
import app.olauncher.helper.ProjectHints
import app.olauncher.helper.Reach
import app.olauncher.helper.WebCache
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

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
        val offline = T3FolderHints.offline(requireContext())
        val shown = ordered(keys)
        if (shown.isEmpty()) rows.addView(emptyRow(getString(R.string.list_no_projects)))
        shown.forEach { key ->
            val item = byId[key] ?: return@forEach
            val project = item.project
            val row = row(project.name, project.icon, project.color, offline.takeIf { key == ProjectRegistry.T3 } ?: data.hints[key])
            rows.addView(row)
            projects.item(row, key, label = project.name, open = ProjectFolders.route(requireContext(), project.id),
                onTap = { Nav.open(this, ProjectFolders.route(requireContext(), project.id)) },
                onHintTap = data.hintTaps[key]?.takeIf { offline == null || key != ProjectRegistry.T3 }?.let { tap -> { tap(this) } }, actions = listOfNotNull(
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

    private val main = Handler(Looper.getMainLooper())

    private val hintsChanged = Runnable { hintsChanged() }

    private val onHints: () -> Unit = { hintsChanged() }

    private fun hintsChanged() {
        main.removeCallbacks(hintsChanged)
        if (!isResumed || view == null) return
        if (HoldRow.isOpen() || projects.busy) {
            main.postDelayed(hintsChanged, HELD_MS)
            return
        }
        rebuild()
    }

    override fun onStart() {
        Reach.addServerListener(requireContext(), onHints)
        super.onStart()
    }

    override fun onResume() {
        super.onResume()
        T3Sync.addListener(onHints)
        checked = onHints
        refreshHints()
    }

    override fun onPause() {
        T3Sync.removeListener(onHints)
        if (checked === onHints) checked = null
        main.removeCallbacks(hintsChanged)
        super.onPause()
    }

    override fun onStop() {
        Reach.removeServerListener(requireContext(), onHints)
        super.onStop()
    }

    private fun refreshHints() {
        val now = System.currentTimeMillis()
        val goosepipe = T3Store(requireContext()).signedIn && WebCache.due(GoosepipeUpdates.cached(requireContext()).fetchedAt, now, HINT_MS)
        val newsletter = NewsletterSync.paired(requireContext()) && WebCache.due(newsletterAt, now, HINT_MS)
        val t3 = T3Store(requireContext()).signedIn
        if (!goosepipe && !newsletter && !t3) return
        val app = requireContext().applicationContext
        val post = main
        checks.run("project-hints", done = { post.post { checked?.invoke() } }) {
            if (newsletter) newsletterAt = now
            if (t3) runCatching { T3Sync.refresh(app) }
            if (goosepipe) runCatching { GoosepipeUpdates.fetch(app, minMs = HINT_MS) }
            if (newsletter) runCatching { NewsletterSync.fetch(app) }
        }
    }

    companion object {
        /** goosepipe's updates and the Newsletter's status are fetched for the list no more often than this */
        private const val HINT_MS = 5 * 60_000L

        private const val HELD_MS = 1_000L

        @Volatile private var newsletterAt = 0L
        private val checks = OneAtATime()
        private var checked: (() -> Unit)? = null
    }
}
