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

    /** The upgraded projects. Placeholders until their pages are built: the generic page, a plain band */
    val upgraded: List<Project> = listOf(
        Project(NEWSLETTER, "Newsletter", aliases = setOf("Reddit-Newsletter"), vibeNames = setOf("Reddit-Newsletter"),
            icon = NewsletterArt.ICON, color = NewsletterArt.COLOR, banner = NewsletterArt.banner(NewsletterArt.COLOR),
            page = { from -> NavRoute(R.id.newsletterFragment, NewsletterProjectPageFragment.args(), from.getString(R.string.newsletter)) }),
        Project(GOOSEPIPE, "Goosepipe", vibeNames = setOf("goosepipe"), color = Style.Palette.ORANGE),
        Project(JLAUNCHER, "JLauncher", aliases = setOf("olauncher"), vibeNames = setOf("JLauncher"), icon = StatIcons.PHONE, color = Style.Palette.BLUE),
        Project(MEOWFIA, "Meowfia", aliases = setOf("Mafia"), vibeNames = setOf("Meowfia", "Mafia"), color = Style.Palette.PURPLE),
    )

    /** The upgraded project [name] (any of its names) means, or null */
    fun upgraded(name: String): Project? = ProjectNames.match(name, upgraded.map { it.names })?.let { id -> upgraded.first { it.id == id } }

    /** A project without a page of its own: the folder icon in a colour of the palette picked by its name */
    fun generic(name: String): Project {
        val palette = listOf(Style.Palette.TEAL, Style.Palette.SKY, Style.Palette.INDIGO, Style.Palette.LAVENDER, Style.Palette.PINK,
            Style.Palette.CORAL, Style.Palette.GOLD, Style.Palette.LIME, Style.Palette.MINT, Style.Palette.BROWN)
        return Project(name, name, vibeNames = setOf(name), color = palette[Math.floorMod(name.lowercase().hashCode(), palette.size)])
    }

    /** The project [name] means: an upgraded one, else a generic one if it has [totalMs] enough time, else null (it leads nowhere) */
    fun find(name: String, totalMs: Long): Project? = upgraded(name) ?: name.takeIf { ProjectNames.generic(it, totalMs) }?.let { generic(it) }

    /** The way to [project]'s page from [from]: its own, else the generic page for its first vibecoding name */
    fun route(from: Fragment, project: Project): NavRoute =
        project.page?.invoke(from) ?: NavRoute(R.id.vibeProjectPageFragment, VibeProjectPageFragment.args(project.vibeNames.firstOrNull() ?: project.name), project.name)
}
