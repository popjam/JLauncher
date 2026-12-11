package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Changelog
import app.olauncher.helper.MeowfiaData
import app.olauncher.helper.WebCache
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// The data lists ([DataLists]) of the Meowfia and JLauncher folders

/** Meowfia's roles (key `roles`) and flowers (`flowers`), swiped between; tapping one shows its whole text */
internal fun projectRolesSource() = DataLists.Source(
    title = { context, key -> context.getString(if (key == "flowers") R.string.project_flowers else R.string.project_roles) },
    icon = { _, _ -> ProjectArt.CAT },
    siblings = { _, _ -> listOf("roles", "flowers") },
    parent = { f, key -> f.context?.let { ProjectFolders.route(it, "meowfia/$key") } },
    load = { context, key ->
        val flowers = key == "flowers"
        MeowfiaWeb.cards(context, fetch = true).filter { it.flower == flowers }.map { c ->
            val color = when {
                c.flower -> Style.Palette.LAVENDER
                c.meowfia -> Style.Palette.RED
                else -> Style.Palette.GREEN
            }
            DataRow(c.name, c.name, StatIcons.DIAMOND, color, value = if (c.flower) c.group else c.team, onTap = { f ->
                val kind = if (c.flower) listOfNotNull(f.getString(R.string.project_flower), c.group) else listOfNotNull(c.team)
                Sheet(f.requireContext()).setMascot(Mascot.SETTINGS).setTitle(c.name)
                    .setMessage((kind.joinToString(" · ").takeIf { it.isNotEmpty() }?.let { "$it\n\n" } ?: "") + c.text)
                    .setPositiveButton(android.R.string.ok, null).show()
            })
        }
    },
)

/**
 * Meowfia's lab: every measure, in range (a tick, green) or not, with its value; tapping one shows what
 * it measures and its target
 */
internal fun labSource() = DataLists.Source(
    title = { context, _ -> context.getString(R.string.project_lab) },
    icon = { _, _ -> ProjectArt.CAT },
    parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "meowfia/lab") } },
    load = { context, _ ->
        MeowfiaWeb.health(context, fetch = true)?.measures.orEmpty().mapIndexed { i, m ->
            val target = MeowfiaData.target(m)
            DataRow("$i:${m.label}", m.label, if (m.met) StatIcons.CHECK else StatIcons.CROSS, if (m.met) Style.Palette.GREEN else Style.Palette.GREY,
                value = m.value?.let { MeowfiaData.format(it, m.unit) } ?: "–", onTap = { f ->
                    Sheet(f.requireContext()).setMascot(Mascot.SETTINGS).setTitle(m.label)
                        .setMessage(listOfNotNull(m.definition.takeIf { it.isNotBlank() },
                            target.takeIf { it.isNotEmpty() }?.let { f.getString(R.string.project_lab_target, it) }).joinToString("\n\n"))
                        .setPositiveButton(android.R.string.ok, null).show()
                })
        }
    },
)

/** JLauncher's changes: a heading per day, then its commits; tapping one shows it whole */
internal fun changesSource() = DataLists.Source(
    title = { context, _ -> context.getString(R.string.project_changes) },
    icon = { _, _ -> ProjectArt.LAUNCHER },
    parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "jlauncher/changes") } },
    load = { context, _ -> changeRows(context) },
)

private fun changeRows(context: Context): List<DataRow> {
    val thisYear = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
    val otherYear = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault())
    return Changelog.read(context).flatMap { (date, subjects) ->
        val day = date.format(if (date.year == LocalDate.now().year) thisYear else otherYear)
        listOf(DataRow("day:$date", day, section = true)) + subjects.mapIndexed { i, s ->
            DataRow("$date#$i", s, StatIcons.CHECK, wrap = true, onTap = { f: Fragment -> changeSheet(f.requireContext(), day, s) })
        }
    }
}

/** A change's sheet: its day ([changeDay]) and what changed */
internal fun changeSheet(context: Context, day: String, subject: String) {
    Sheet(context).setMascot(Mascot.SETTINGS).setTitle(day).setMessage(subject).setPositiveButton(android.R.string.ok, null).show()
}

/** "Thu 11 Dec" (with the year when it isn't this year): a change's day as Changes shows it */
internal fun changeDay(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern(if (date.year == LocalDate.now().year) "EEE d MMM" else "EEE d MMM yyyy", Locale.getDefault()))
