package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.Arrangement

object ListPages {

    const val STATS = "stats"
    const val PROJECTS = "projects"
    const val DAYS = "days"
    const val PLACES = "places"
    const val PEOPLE = "people"
    const val SHOPS = "shops"
    const val CATEGORIES = "categories"

    const val FOLDER = "stats/lists"

    fun path(id: String): String? = when (id) {
        STATS -> STATS
        in Arrangement.LISTS -> "$FOLDER/$id"
        else -> null
    }

    fun title(id: String): Int? = when (id) {
        DAYS -> R.string.days
        PLACES -> R.string.places_title_short
        PEOPLE -> R.string.list_people
        SHOPS -> R.string.list_shops
        CATEGORIES -> R.string.list_categories
        else -> null
    }

    fun order(context: Context): List<String> = Arrangement.shown(context, Arrangement.LISTS_FOLDER, Arrangement.LISTS)

    fun arranged(context: Context): Pair<List<String>, Set<String>> =
        Arrangement.order(context, Arrangement.LISTS_FOLDER, Arrangement.LISTS) to Arrangement.hidden(context, Arrangement.LISTS_FOLDER)

    fun save(context: Context, order: List<String>, off: Set<String>) = Arrangement.save(context, Arrangement.LISTS_FOLDER, order, off)
}
