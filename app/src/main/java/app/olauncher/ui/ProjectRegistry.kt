package app.olauncher.ui

import android.graphics.Canvas
import android.graphics.Rect
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.ProjectNames

/**
 * One project: its [id] and [name]; [aliases] (old names, sub-folders) and [vibeNames] (the names
 * vibecoding records it under) that all mean it; its pixel [icon] (an 11x11 [StatIcons] grid) in
 * [color]; [banner], which draws its header band (null: the plain band in [color]); and [page], the
 * route to its own page (null: the generic project page, [VibeProjectPageFragment]).
 */
class Project(
    val id: String,
    val name: String,
    val aliases: Set<String> = emptySet(),
    val vibeNames: Set<String> = emptySet(),
    val icon: String = StatIcons.FOLDER,
    val color: Int = Style.Palette.GOLD,
    val banner: ((Canvas, Rect) -> Unit)? = null,
    val page: ((Fragment) -> NavRoute)? = null,
) {
    /** Whether it has a page of its own rather than the generic one */
    val hasCustomPage: Boolean get() = page != null

    internal val names get() = ProjectNames.Names(id, aliases + vibeNames + name)
}

/**
 * The projects (Projects list, project pages, Vibecoding's project rows): the upgraded ones below, with
 * pages, icons and banners of their own, and any other vibecoding project with at least
 * [ProjectNames.MIN_GENERIC_MS] of time ([generic]), on the generic page. Projects groups: fill in the
 * upgraded entries (icon, colour, banner, page) here.
 */
object ProjectRegistry {

    const val NEWSLETTER = "newsletter"
    const val GOOSEPIPE = "goosepipe"
    const val JLAUNCHER = "jlauncher"
    const val MEOWFIA = "meowfia"
    const val MASSAGE = "massage"

    /** The project pages, one destination for every project; the pager makes each project's own kind ([newPage]) */
    private fun ownPage(name: String): (Fragment) -> NavRoute = { NavRoute(R.id.vibeProjectPageFragment, VibeProjectPageFragment.args(name), name) }

    private fun aliases(name: String) = ProjectNames.ALIASES[name].orEmpty().toSet()

    /** The upgraded projects, each with its own page, icon and banner */
    val upgraded: List<Project> = listOf(
        Project(NEWSLETTER, "Newsletter", aliases = aliases("Newsletter"), vibeNames = setOf("Newsletter"),
            icon = StatIcons.NEWSPAPER, color = Style.Palette.CORAL, banner = ProjectArt.newsletter(Style.Palette.CORAL), page = ownPage("Newsletter")),
        Project(GOOSEPIPE, "Goosepipe", aliases = aliases("Goosepipe"), vibeNames = setOf("Goosepipe"),
            icon = ProjectArt.GOOSEPIPE, color = Style.Palette.SKY, banner = ProjectArt.goosepipe(Style.Palette.SKY), page = ownPage("Goosepipe")),
        Project(JLAUNCHER, "JLauncher", aliases = aliases("JLauncher"), vibeNames = setOf("JLauncher"),
            icon = ProjectArt.LAUNCHER, color = Style.Palette.TEAL, banner = ProjectArt.jlauncher(Style.Palette.TEAL), page = ownPage("JLauncher")),
        Project(MEOWFIA, "Meowfia", aliases = aliases("Meowfia"), vibeNames = setOf("Meowfia"),
            icon = ProjectArt.CAT, color = Style.Palette.MAGENTA, banner = ProjectArt.meowfia(Style.Palette.MAGENTA), page = ownPage("Meowfia")),
        Project(MASSAGE, "Massage", aliases = aliases("Massage"), vibeNames = setOf("Massage"),
            icon = ProjectArt.STONES, color = ProjectArt.MASSAGE_BLUE, banner = ProjectArt.massage(ProjectArt.MASSAGE_BLUE), page = ownPage("Massage")),
    )

    /** The upgraded project [name] (any of its names) means, or null */
    fun upgraded(name: String): Project? = ProjectNames.match(name, upgraded.map { it.names })?.let { id -> upgraded.first { it.id == id } }

    /** A project without a page of its own: the folder icon in a colour of the palette picked by its name */
    fun generic(name: String): Project {
        val palette = listOf(Style.Palette.TEAL, Style.Palette.SKY, Style.Palette.INDIGO, Style.Palette.LAVENDER, Style.Palette.PINK,
            Style.Palette.CORAL, Style.Palette.GOLD, Style.Palette.LIME, Style.Palette.MINT, Style.Palette.BROWN)
        return Project(name, name, vibeNames = setOf(name), color = palette[Math.floorMod(name.lowercase().hashCode(), palette.size)])
    }

    /** The project [name] stands for on a project page: an upgraded one, else a generic one */
    fun named(name: String): Project = upgraded(name) ?: generic(name)

    /** The project [name] means: an upgraded one, else a generic one if it has [totalMs] enough time, else null (it leads nowhere) */
    fun find(name: String, totalMs: Long): Project? = upgraded(name) ?: name.takeIf { ProjectNames.generic(it, totalMs) }?.let { generic(it) }

    /** The way to [project]'s page from [from]: its own, else the generic page for its name */
    fun route(from: Fragment, project: Project): NavRoute =
        project.page?.invoke(from) ?: NavRoute(R.id.vibeProjectPageFragment, VibeProjectPageFragment.args(project.name), project.name)

    /** A page for the project [name]: the upgraded ones' own kinds, else the generic page */
    fun newPage(name: String): VibeProjectPageFragment = when (upgraded(name)?.id) {
        GOOSEPIPE -> GoosepipePageFragment()
        JLAUNCHER -> JLauncherPageFragment()
        MEOWFIA -> MeowfiaPageFragment()
        NEWSLETTER -> NewsletterProjectPageFragment()
        MASSAGE -> MassagePageFragment()
        else -> VibeProjectPageFragment()
    }

    /** A project on the Projects list: its vibecoding time in all and the last day it was worked on (null: never) */
    class Listed(val project: Project, val totalMs: Long, val lastWorked: java.time.LocalDate?)

    /**
     * Every project with a page: the upgraded ones (always) and each other vibecoding project with
     * enough time, most recently worked on first (never worked on last, in the registry's order).
     */
    fun all(context: android.content.Context): List<Listed> {
        val days = app.olauncher.helper.Vibecoding.days(context)
        val minutes = HashMap<String, Long>()
        val last = HashMap<String, java.time.LocalDate>()
        days.forEach { (date, day) ->
            day.projects.forEach { (name, p) ->
                if (!app.olauncher.helper.VibeProjects.worked(p)) return@forEach
                minutes[name] = (minutes[name] ?: 0L) + p.minutes
                if (last[name]?.let { it < date } != false) last[name] = date
            }
        }
        val listed = upgraded.map { p -> Listed(p, (minutes[p.name] ?: 0L) * 60_000L, last[p.name]) } +
            minutes.keys.filter { upgraded(it) == null }.mapNotNull { name ->
                find(name, minutes.getValue(name) * 60_000L)?.let { Listed(it, minutes.getValue(name) * 60_000L, last[name]) }
            }
        return listed.sortedWith(compareByDescending<Listed> { it.lastWorked ?: java.time.LocalDate.MIN })
    }
}
