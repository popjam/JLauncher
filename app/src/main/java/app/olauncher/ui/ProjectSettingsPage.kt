package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Arrangement

/**
 * A project's own settings page, Settings › Projects › the project ([Routes.ITEM] = its
 * [Project.id]): what's the project's own first ([own]), then whether it's in the Projects list and
 * its page's hidden cards. Holding a project page's header opens it, holding its header goes back to
 * the project page, and it swipes through the projects in the Projects list's order ([siblings]).
 *
 * A project with settings of its own adds them to [own], by its id:
 * ```
 * ProjectRegistry.NEWSLETTER to { page -> newsletterSettingsRows(page) },
 * ```
 * where the builder returns [SettingsBaseFragment.Rows] made with the page's row helpers
 * (`page.row(...)`, `page.switch(...)`, `SettingLabel(...)`); call `page.render()` after a change
 * to draw the page again. Those settings then come off the project's page (no Settings card there).
 */
internal class ProjectSettingsPage(private val page: SettingsFragment) {

    companion object {
        /**
         * Each project's own settings, by project id ([ProjectRegistry]); projects not here only have the
         * common ones (in the Projects list, hidden cards).
         */
        val own: Map<String, (SettingsFragment) -> SettingsBaseFragment.Rows> = mapOf(
            ProjectRegistry.MASSAGE to ::massageSettingsRows,
        )

        /** The projects in the Projects list's order (hidden ones too), for Settings › Projects */
        fun ids(context: Context): List<String> {
            val natural = ListSources.projects(context).map { it.project.id }
            return ListSources.ordered(context, ListPages.PROJECTS, natural)
        }

        /** The projects whose settings pages are swiped through: the project pages' order (without hidden ones but [opened]) */
        fun siblings(context: Context, opened: String): List<String> {
            val natural = ListSources.projects(context).map { it.project.id }
            return ListSources.pagerOrder(context, ListPages.PROJECTS, natural, opened)
        }

        /** The project page Settings › Projects › [id] is the settings of */
        fun pageRoute(from: Fragment, id: String): NavRoute = ProjectRegistry.route(from, ProjectRegistry.named(id))

        /** Where the cards of [project]'s page are arranged (its order and hidden cards) */
        fun arrangeName(project: Project): String =
            if (ProjectRegistry.upgraded(project.id) != null) "page.project.${project.id}" else "page.vibeProject"
    }

    private val context: Context get() = page.requireContext()

    fun project(id: String): Project = ProjectRegistry.named(id)

    fun title(id: String) = project(id).name
    fun icon(id: String) = project(id).icon
    fun color(id: String) = project(id).color

    fun rows(id: String): SettingsBaseFragment.Rows {
        val project = project(id)
        val ownRows = own[project.id]?.invoke(page) ?: SettingsBaseFragment.Rows()
        return ownRows + listRows(project) + hiddenCards(arrangeName(project))
    }

    /** Whether it's in the Projects list */
    private fun listRows(project: Project): SettingsBaseFragment.Rows {
        val name = ListSources.arrangeName(ListPages.PROJECTS)
        val hidden = Arrangement.hidden(context, name)
        return SettingsBaseFragment.Rows(
            SettingLabel(context.getString(R.string.projects)),
            page.switch("inList", context.getString(R.string.project_in_list), R.string.info_project_in_list, project.id !in hidden) { on ->
                Arrangement.setHidden(context, name, if (on) hidden - project.id else hidden + project.id)
                page.render()
            },
        )
    }

    /** The project page's hidden cards, each turned back on here */
    private fun hiddenCards(name: String): SettingsBaseFragment.Rows {
        val hidden = Arrangement.hidden(context, name).sorted()
        if (hidden.isEmpty()) return SettingsBaseFragment.Rows()
        return SettingsBaseFragment.Rows(listOf(SettingLabel(context.getString(R.string.stat_hidden_cards))) + hidden.map { key ->
            page.switch("card:$key", key.substringBefore('#'), R.string.info_project_hidden_card, false) {
                Arrangement.setHidden(context, name, Arrangement.hidden(context, name) - key)
                page.render()
            }
        })
    }

    /** Settings › Projects: a row per project opening its settings page */
    fun eachProjectRows(): SettingsBaseFragment.Rows {
        val rows = ids(context).map { id ->
            val project = project(id)
            page.row("project.$id", project.name, if (id == ProjectRegistry.NEWSLETTER) R.string.info_project_newsletter else R.string.info_project_settings,
                control = Control.Opens) { Nav.open(page, Routes.itemSettings(page, SettingsFragment.PROJECTS, id)) }
        }
        return SettingsBaseFragment.Rows(listOf(SettingLabel(context.getString(R.string.projects))) + rows)
    }
}
