package app.olauncher.ui

import android.graphics.Canvas
import android.graphics.Rect
import androidx.fragment.app.Fragment
import app.olauncher.helper.ProjectNames

/**
 * One project: its [id] and [name]; [aliases] (old names, sub-folders) and [vibeNames] (the names
 * vibecoding records it under) that all mean it; its pixel [icon] (an 11x11 [StatIcons] grid) in
 * [color]; [banner], which draws its header band (null: the plain band in [color]). Its pages are a
 * tree of folders ([ProjectFolders]).
 */
class Project(
    val id: String,
    val name: String,
    val aliases: Set<String> = emptySet(),
    val vibeNames: Set<String> = emptySet(),
    val icon: String = StatIcons.FOLDER,
    val color: Int = Style.Palette.GOLD,
    val banner: ((Canvas, Rect) -> Unit)? = null,
) {
    internal val names get() = ProjectNames.Names(id, aliases + vibeNames + name)
}

/**
 * The projects (the Projects list, their folders): the built-in ones below, each with its icon, colour
 * and banner, opened as folder pages ([ProjectFolders]).
 */
object ProjectRegistry {

    const val STATS = "stats"
    const val NEWSLETTER = "newsletter"
    const val GOOSEPIPE = "goosepipe"
    const val JLAUNCHER = "jlauncher"
    const val MEOWFIA = "meowfia"
    const val MASSAGE = "massage"
    const val TAMA = "tama"
    const val T3 = "t3"

    /** T3's amber (matches T3 Mod's project icon in T3) */
    const val T3_AMBER = 0xFFF59E0B.toInt()

    private fun aliases(name: String) = ProjectNames.ALIASES[name].orEmpty().toSet()

    /** The projects, in their natural order (the Projects list is hand-ordered from there) */
    val upgraded: List<Project> = listOf(
        Project(STATS, "Stats", icon = StatIcons.MOOD, color = Style.Palette.LAVENDER),
        Project(NEWSLETTER, "Newsletter", aliases = aliases("Newsletter"), vibeNames = setOf("Newsletter"),
            icon = StatIcons.NEWSPAPER, color = Style.Palette.CORAL, banner = ProjectArt.newsletter(Style.Palette.CORAL)),
        Project(GOOSEPIPE, "Goosepipe", aliases = aliases("Goosepipe"), vibeNames = setOf("Goosepipe"),
            icon = ProjectArt.GOOSEPIPE, color = Style.Palette.SKY, banner = ProjectArt.goosepipe(Style.Palette.SKY)),
        Project(JLAUNCHER, "JLauncher", aliases = aliases("JLauncher"), vibeNames = setOf("JLauncher"),
            icon = ProjectArt.LAUNCHER, color = Style.Palette.TEAL, banner = ProjectArt.jlauncher(Style.Palette.TEAL)),
        Project(MEOWFIA, "Meowfia", aliases = aliases("Meowfia"), vibeNames = setOf("Meowfia"),
            icon = ProjectArt.CAT, color = Style.Palette.MAGENTA, banner = ProjectArt.meowfia(Style.Palette.MAGENTA)),
        Project(MASSAGE, "Massage", aliases = aliases("Massage"), vibeNames = setOf("Massage"),
            icon = ProjectArt.STONES, color = ProjectArt.MASSAGE_BLUE, banner = ProjectArt.massage(ProjectArt.MASSAGE_BLUE)),
        Project(TAMA, "Tama", aliases = aliases("Tama"), vibeNames = setOf("Tama"),
            icon = ProjectArt.EGG, color = app.olauncher.tama.TamaColors.OLIVE, banner = ProjectArt.tama(app.olauncher.tama.TamaColors.OLIVE)),
        Project(T3, "T3", aliases = aliases("T3"), vibeNames = setOf("T3"),
            icon = ProjectArt.T3, color = T3_AMBER),
    )

    /** The project [name] (any of its names, or its id) means, or null */
    fun upgraded(name: String): Project? = ProjectNames.match(name, upgraded.map { it.names })?.let { id -> upgraded.first { it.id == id } }

    /** The way to [project]'s folder page from [from] */
    fun route(from: Fragment, project: Project): NavRoute = ProjectFolders.route(from.requireContext(), project.id)
}
