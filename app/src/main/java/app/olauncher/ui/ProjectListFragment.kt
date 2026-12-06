package app.olauncher.ui

import app.olauncher.R

/**
 * The Projects list page: the project registry's projects ([ListSources.projects]: the upgraded ones
 * and vibecoding projects with enough time) with their icons in their colours and the last day worked
 * on, most recent first until rows are dragged. Tap opens the project's page; the hold menu has Hide.
 */
class ProjectListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.projects)
    override val titleIcon: String get() = StatIcons.FOLDER
    override val settingsRoute: NavRoute get() = Routes.settings(this, Routes.SETTINGS_PROJECTS)
    override val arrangeName: String get() = ListSources.arrangeName(ListPages.PROJECTS)

    private var keys = emptyList<String>()

    override val loadsOffMain = true

    /** Read off the main thread; compared by what the rows show, so an unchanged list isn't drawn twice */
    private class Rows(val list: List<ListSources.ProjectRow>) {
        private val shown = list.map { listOf(it.project.id, it.project.name, it.project.icon, it.project.color, it.last) }
        override fun equals(other: Any?) = other is Rows && other.shown == shown
        override fun hashCode() = shown.hashCode()
    }

    override fun load(context: android.content.Context): Any = Rows(ListSources.projects(context))

    private val projects = holdList<String>(
        onReorder = { shown -> saveOrder(shown, keys) },
        onRemove = { picked -> hideAll(ListPages.PROJECTS, picked) },
        removeLabel = R.string.hide,
    )

    override fun render() {
        val context = requireContext()
        val all = (loaded as? Rows)?.list ?: return
        keys = all.map { it.project.id }
        val byId = all.associateBy { it.project.id }
        projects.attach(rows, scroll)
        val shown = ordered(keys)
        if (shown.isEmpty()) rows.addView(emptyRow(getString(R.string.list_no_projects)))
        shown.forEach { key ->
            val item = byId[key] ?: return@forEach
            val project = item.project
            val row = row(project.name, project.icon, project.color, item.last?.let { ListSources.agoText(context, it) })
            rows.addView(row)
            projects.item(row, key, label = project.name, onTap = { Nav.open(this, ProjectRegistry.route(this, project)) }, actions = listOf(
                HoldList.Action(getString(R.string.hide)) { hideItem(key) },
            ))
        }
    }
}
