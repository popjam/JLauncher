package app.olauncher.ui

import android.content.Context
import androidx.core.content.edit
import app.olauncher.R
import app.olauncher.helper.ListOrder

/**
 * The list pages swiped through side by side in the [ListCarouselFragment] (Stats, Days, Places, People,
 * Projects, Shops, Categories), in the order set in Settings (list order). To add one, write its
 * [ListPageFragment] and add an [Entry] to [entries] below — one line; the carousel, [Routes.list]
 * (swipe up from its card pages) and the list order setting pick it up.
 */
object ListPages {

    const val STATS = "stats"
    const val PLACES = "places"
    const val PEOPLE = "people"
    const val PROJECTS = "projects"
    const val SHOPS = "shops"
    const val CATEGORIES = "categories"

    /** The Days list ([DayListFragment]): the parent of the day pages ([Routes.days]) */
    const val DAYS = "days"

    /** The default order, and every list there will be */
    val DEFAULT_ORDER = listOf(STATS, DAYS, PLACES, PEOPLE, PROJECTS, SHOPS, CATEGORIES)

    /** One list page: its [id], [title] (string) and the [create] that makes its page */
    class Entry(val id: String, val title: Int, val create: () -> ListPageFragment)

    /** The lists built so far, by id. Lists groups: add yours here. */
    private val entries: Map<String, Entry> = listOf(
        Entry(STATS, R.string.stats_title) { StatListFragment() },
        Entry(DAYS, R.string.days) { DayListFragment() },
        Entry(PLACES, R.string.places_title_short) { PlaceListFragment() },
        Entry(PEOPLE, R.string.list_people) { PeopleListFragment() },
        Entry(PROJECTS, R.string.projects) { ProjectListFragment() },
        Entry(SHOPS, R.string.list_shops) { ShopListFragment() },
        Entry(CATEGORIES, R.string.list_categories) { CategoryListFragment() },
    ).associateBy { it.id }

    fun entry(id: String): Entry? = entries[id]

    /** The lists to swipe through, in their order, without those turned off (Stats can't be) */
    fun order(context: Context): List<String> {
        val p = prefs(context)
        val saved = p.getString(ORDER, null)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        val off = p.getString(OFF, null)?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty()
        return ListOrder.shown(saved, off, DEFAULT_ORDER, entries.keys, STATS)
    }

    /** Every list built, in the order set (on or off), and which are off: for the list order setting */
    fun arranged(context: Context): Pair<List<String>, Set<String>> {
        val p = prefs(context)
        val saved = p.getString(ORDER, null)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        val off = p.getString(OFF, null)?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty()
        return ListOrder.arranged(saved, DEFAULT_ORDER).filter { it in entries } to (off - STATS)
    }

    /** Saves the list order setting: [order] of the lists, [off] the ones not swiped through */
    fun save(context: Context, order: List<String>, off: Set<String>) = prefs(context).edit {
        putString(ORDER, order.joinToString(","))
        putString(OFF, (off - STATS).joinToString(","))
    }

    private const val ORDER = "order"
    private const val OFF = "off"
    private fun prefs(context: Context) = context.getSharedPreferences("list_pages", Context.MODE_PRIVATE)
}
