package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.FolderPaths
import app.olauncher.helper.Lists

/**
 * Settings › Projects › a project or one of its folders ([Routes.ITEM] = the folder's path:
 * `massage`, `massage/clients`, [ProjectFolders]).
 *
 * - A project: what's the project's own first ([own]), then whether it's in the Projects list, then
 *   its hidden folders (each turned back on here).
 * - A folder: its own rows ([Folder.settings]: Clients' Sort), the Search row for a list of data,
 *   and its hidden children.
 *
 * Holding a folder page's title opens it ([ProjectFolders.settingsRoute]), holding its header goes back
 * to the folder ([pageRoute]), and it swipes through its sibling folders that have settings pages of
 * their own ([siblings]); projects swipe through the Projects list's order.
 *
 * A project with settings of its own adds them to [own], by its id:
 * ```
 * ProjectRegistry.NEWSLETTER to { page -> newsletterSettingsRows(page) },
 * ```
 * where the builder returns [SettingsBaseFragment.Rows] made with the page's row helpers
 * (`page.row(...)`, `page.switch(...)`, `SettingLabel(...)`); call `page.render()` after a change
 * to draw the page again. A folder's own rows go in its [Folder.settings] instead.
 */
internal class ProjectSettingsPage(private val page: SettingsFragment) {

    companion object {
        val own: Map<String, (SettingsFragment) -> SettingsBaseFragment.Rows> = mapOf(
            ProjectRegistry.STATS to ::statsSettingsRows,
            ProjectRegistry.MASSAGE to ::massageSettingsRows,
            ProjectRegistry.TAMA to ::tamaSettingsRows,
            ProjectRegistry.T3 to ::t3SettingsRows,
        )

        /** The projects in the Projects list's order (hidden ones too), for Settings › Projects */
        fun ids(context: Context): List<String> {
            val natural = ListSources.projects(context).map { it.project.id }
            return ListSources.ordered(context, ListPages.PROJECTS, natural)
        }

        /**
         * The pages swiped through from [opened]: the projects in the Projects list's order (without hidden
         * ones but [opened]); for a folder, its sibling folders with settings pages of their own
         */
        fun siblings(context: Context, opened: String): List<String> {
            if (T3SettingsLists.isGroupPath(opened)) {
                if (T3SettingsLists.settingOf(opened) != null) return listOf(opened)
                return T3SettingsPage.siblings(context).ifEmpty { listOf(opened) }
            }
            if (FolderPaths.isProject(opened)) {
                val natural = ListSources.projects(context).map { it.project.id }
                return ListSources.pagerOrder(context, ListPages.PROJECTS, natural, opened)
            }
            return ProjectFolders.siblings(context, opened).filter { it == opened || ProjectFolders.hasOwnSettings(context, it) }
        }

        /** The folder page Settings › Projects › [path] is the settings of */
        fun pageRoute(from: Fragment, path: String): NavRoute? {
            // Personal Assistant's settings: their page is the quick sheet (another activity)
            if (path == QuickSheetSettings.PATH) {
                from.context?.let { app.olauncher.QuickSheetActivity.open(it) }
                return null
            }
            if (T3SettingsLists.isGroupPath(path)) {
                T3SettingsLists.settingOf(path)?.let { return T3SettingsLists.route(from, T3SettingsLists.groupOf(path)) }
                if (T3SettingsLists.groupOf(path) == "assistant") return AssistantPageFragment.route()
                return from.context?.let { DataLists.route(it, T3SettingsLists.SETTINGS) }
            }
            return from.context?.let { ProjectFolders.route(it, path) }
        }
    }

    private val context: Context get() = page.requireContext()

    private fun project(path: String): Project? = ProjectFolders.project(path)

    fun title(path: String): String = if (path == QuickSheetSettings.PATH) QuickSheetSettings.title(context)
        else if (T3SettingsLists.isGroupPath(path)) T3SettingsPage.title(context, path)
        else ProjectFolders.find(path)?.title?.invoke(context) ?: project(path)?.name ?: path
    fun icon(path: String): String = if (path == QuickSheetSettings.PATH) QuickSheetSettings.icon
        else if (T3SettingsLists.isGroupPath(path)) T3SettingsLists.icon(T3SettingsLists.groupOf(path))
        else ProjectFolders.find(path)?.icon ?: project(path)?.icon ?: StatIcons.FOLDER
    fun color(path: String): Int = if (T3SettingsLists.isGroupPath(path)) ProjectRegistry.T3_AMBER else ProjectFolders.color(path)

    fun rows(path: String): SettingsBaseFragment.Rows {
        if (path == QuickSheetSettings.PATH) return QuickSheetSettings.rows(page)
        if (T3SettingsLists.isAvatar(path) && T3SettingsLists.settingOf(path) == null) return HomeSettingsPage(page).avatarRows()
        if (T3SettingsLists.isGroupPath(path)) return T3SettingsPage.rows(page, path)
        val folder = ProjectFolders.find(path)
        if (FolderPaths.isProject(path)) {
            val ownRows = own[path]?.invoke(page) ?: SettingsBaseFragment.Rows()
            val folderRows = folder?.settings?.invoke(page) ?: SettingsBaseFragment.Rows()
            return ownRows + folderRows + listRows(path) + hiddenFolders(folder)
        }
        folder ?: return SettingsBaseFragment.Rows()
        val ownRows = folder.settings?.invoke(page) ?: SettingsBaseFragment.Rows()
        val search = ProjectFolders.searchId(path)?.takeIf { DataLists.source(DataLists.FOLDER)?.searchable?.invoke(path) == true }
            ?.let { SettingsBaseFragment.Rows(ProjectFolders.searchRow(page, it)) }
            ?: SettingsBaseFragment.Rows()
        return ownRows + search + hiddenFolders(folder)
    }

    /** Whether it's in the Projects list */
    private fun listRows(id: String): SettingsBaseFragment.Rows {
        val name = ListSources.arrangeName(ListPages.PROJECTS)
        val hidden = Arrangement.hidden(context, name)
        return SettingsBaseFragment.Rows(
            SettingLabel(context.getString(R.string.projects)),
            page.switch("inList", context.getString(R.string.project_in_list), R.string.info_project_in_list, id !in hidden) { on ->
                Arrangement.setHidden(context, name, if (on) hidden - id else hidden + id)
                page.render()
            },
        )
    }

    /** The folder's hidden children, each turned back on here */
    private fun hiddenFolders(folder: Folder?): SettingsBaseFragment.Rows {
        folder ?: return SettingsBaseFragment.Rows()
        val hidden = ProjectFolders.hidden(context, folder)
        if (hidden.isEmpty()) return SettingsBaseFragment.Rows()
        val name = ProjectFolders.arrangeName(folder.path)
        val shown = ProjectFolders.ordered(context, folder).filter { it.name in hidden }
        if (Lists.on(context)) return SettingsBaseFragment.Rows(listOf(SettingLabel(context.getString(R.string.folder_hidden))) + page.grouped(shown.map { child ->
            SettingRow("folder:${child.path}", child.title(context), context.getString(R.string.info_folder_hidden), icon = child.icon,
                control = Control.Switch(false, inPlace = true) { on ->
                    val now = Arrangement.hidden(context, name)
                    Arrangement.setHidden(context, name, if (on) now - child.name else now + child.name)
                })
        }))
        return SettingsBaseFragment.Rows(listOf(SettingLabel(context.getString(R.string.folder_hidden))) + shown.map { child ->
            page.switch("folder:${child.path}", child.title(context), R.string.info_folder_hidden, false) {
                Arrangement.setHidden(context, name, Arrangement.hidden(context, name) - child.name)
                page.render()
            }
        })
    }

    /** Settings › Projects: a row per project opening its settings page */
    fun eachProjectRows(): SettingsBaseFragment.Rows {
        val rows = ids(context).mapNotNull { id ->
            val project = project(id) ?: return@mapNotNull null
            page.row("project.$id", project.name, when (id) {
                ProjectRegistry.NEWSLETTER -> R.string.info_project_newsletter
                ProjectRegistry.TAMA -> R.string.info_project_tama
                else -> R.string.info_project_settings
            },
                control = Control.Opens) { Nav.open(page, Routes.itemSettings(page, SettingsFragment.PROJECTS, id)) }
                .copy(icon = icon(id), color = color(id))
        }
        return SettingsBaseFragment.Rows(listOf(SettingLabel(context.getString(R.string.projects))) + rows)
    }
}

private fun statsSettingsRows(page: SettingsFragment) = SettingsBaseFragment.Rows(
    page.row("stats", page.getString(R.string.stats_title), R.string.info_page_stats, control = Control.Opens) {
        Nav.open(page, Routes.settings(page, SettingsFragment.STATS))
    },
    page.row("lists", page.getString(R.string.settings_lists), R.string.info_page_lists, control = Control.Opens) {
        Nav.open(page, Routes.settings(page, SettingsFragment.LISTS))
    },
)
