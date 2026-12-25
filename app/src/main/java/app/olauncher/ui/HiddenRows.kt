package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.assistant.ListOps
import app.olauncher.data.MoodStore
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Lists
import app.olauncher.helper.StatInfo
import app.olauncher.helper.allStats

internal data class HiddenRow(val list: String, val key: String, val name: String, val page: String, val icon: String?, val color: Int?) {
    val id get() = "$list\u0000$key"
}

internal object HiddenRows {

    fun kept(all: Map<String, Set<String>>): Map<String, Set<String>> =
        all.mapValues { (name, keys) -> if (name == Arrangement.HOME) keys.filter { it == Arrangement.SCREEN_TIME }.toSet() else keys }.filterValues { it.isNotEmpty() }

    fun pageName(trail: String) = trail.substringAfterLast(" › ")

    fun without(all: Map<String, Set<String>>, rows: Collection<HiddenRow>): Map<String, Set<String>> =
        rows.groupBy { it.list }.mapValues { (list, gone) -> all[list].orEmpty() - gone.map { it.key }.toSet() }

    fun load(context: Context, look: (String, List<StatInfo>) -> Triple<String, String?, Int?>): List<HiddenRow> {
        val stats = context.allStats(MoodStore(context).load())
        val defs = ListOps.defs(context, withPeople = true).associateBy { it.id }
        return kept(Arrangement.allHidden(context)).flatMap { (list, keys) ->
            when {
                list == Arrangement.HOME -> listOf(HiddenRow(list, Arrangement.SCREEN_TIME, context.getString(R.string.screen_time), context.getString(R.string.home_screen), StatIcons.SCREEN, null))
                list == Arrangement.LISTS_FOLDER -> keys.mapNotNull { key ->
                    ListPages.title(key)?.let { HiddenRow(list, key, context.getString(it), context.getString(R.string.settings_lists), StatIcons.FOLDER, null) }
                }
                defs[list] != null -> {
                    val def = defs.getValue(list)
                    def.rows().filter { it.first in keys }.map { (key, name) ->
                        val (icon, color) = rowLook(list, key, stats)
                        HiddenRow(list, key, RowLooks.name(context, RowLooks.inList(context, list, key), name), pageName(def.name), icon, color)
                    }
                }
                else -> look(list, stats).let { (page, icon, color) ->
                    keys.map { key ->
                        val name = if (list == Arrangement.STATS_HOME) context.getString(StatsHomeFragment.cardName(key)) else if (Lists.pages(context)) RowTitles.ofKey(context, key) else key.substringBefore('#')
                        HiddenRow(list, key, name, page, icon ?: SettingsIcons.CARDS, color)
                    }
                }
            }
        }.sortedWith(compareBy({ it.page.lowercase() }, { it.name.lowercase() }))
    }

    private fun rowLook(list: String, key: String, stats: List<StatInfo>): Pair<String?, Int?> = when (list) {
        ListOps.STATS -> if (key == MoodStore.SUPPLEMENTS) StatIcons.TABLET to MoodStore.SUPPLEMENTS_COLOR
            else stats.firstOrNull { it.id == key }.let { s -> (s?.let(StatIcons::forStat) ?: StatIcons.MOOD) to s?.color }
        ListOps.PLACES -> ListIcons.PIN to null
        ListOps.PEOPLE -> ListIcons.PERSON to ListSources.personColor(key)
        ListOps.PROJECTS -> ProjectRegistry.upgraded.firstOrNull { it.id == key }.let { (it?.icon ?: StatIcons.FOLDER) to ProjectFolders.color(key) }
        ListOps.SHOPS -> ListIcons.BAG to null
        ListOps.CATEGORIES -> ListIcons.TAG to null
        else -> list.removePrefix("folder.").let { path -> (ProjectFolders.find(path)?.children?.firstOrNull { it.name == key }?.icon ?: StatIcons.FOLDER) to ProjectFolders.color(path) }
    }
}
