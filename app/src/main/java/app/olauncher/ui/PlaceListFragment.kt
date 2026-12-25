package app.olauncher.ui

import app.olauncher.R
import app.olauncher.helper.Places
import app.olauncher.helper.getColorFromAttr

/**
 * The Places list page: every place with its icon in its colour and when it was last visited, most
 * recent first until rows are dragged. Tap opens its page; the hold menu has Hide and Delete. Add place
 * opens the suggested places (which have their own Add place), or the map when nothing is suggested.
 */
class PlaceListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.places_title_short)
    override val titleIcon: String get() = ListIcons.PIN
    override val settingsRoute: NavRoute get() = Routes.settings(this, SettingsFragment.PLACES)
    override val arrangeName: String get() = ListSources.arrangeName(ListPages.PLACES)

    private var keys = emptyList<String>()

    /**
     * What the rows show, read off the main thread: the places, most recent first, when each was last visited
     * ("2 days ago"), and whether anything is [suggested] (Add place then opens the suggestions)
     */
    private data class Data(val keys: List<String>, val places: Map<String, app.olauncher.helper.PlaceMath.Place>, val last: Map<Int, String>, val suggested: Boolean)

    override val loadsOffMain = true

    override fun load(context: android.content.Context): Any {
        val last = ListSources.placeLastVisits(context)
        return Data(ListSources.placeKeys(context, last), Places.all(context).associateBy { it.id.toString() },
            last.mapValues { ListSources.agoText(context, ListSources.dateOf(it.value)) }, SuggestedPlaces.all(context).isNotEmpty())
    }

    private val places = holdList<String>(
        onReorder = { shown -> saveOrder(shown, keys) },
        onRemove = { picked -> hideAll(ListPages.PLACES, picked) },
        removeLabel = R.string.hide,
    )

    private fun delete(place: app.olauncher.helper.PlaceMath.Place, visited: Boolean) {
        val redraw = { if (view != null) rebuild() }
        if (visited || place.isHome || !app.olauncher.helper.Lists.on(requireContext())) return removePlace(place, redraw)
        placeChange(place.id) {
            deleteWithUndo(getString(R.string.same_deleted, place.name), listOf(UndoDelete.step("places.delete", "place" to place.id)), redraw = redraw)
        }
    }

    override fun render() {
        val context = requireContext()
        val data = loaded as? Data ?: return
        val last = data.last
        keys = data.keys
        val byId = data.places
        // Pinned at the top, outside the dragged rows
        rows.addView(row(getString(R.string.action_add_place), ADD_ICON, context.getColorFromAttr(R.attr.primaryColor), null, faded = true) {
            // The suggestions (with their own Add place), or the map for a new place when there are none
            if (data.suggested) Nav.open(this, DataLists.route(context, SuggestedPlaces.SOURCE)) else PlaceMapFragment.openNew(this)
        })
        val list = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL }
        rows.addView(list)
        places.attach(list, scroll)
        val shown = ordered(keys)
        if (shown.isEmpty()) list.addView(emptyRow(getString(R.string.list_no_places)))
        shown.forEach { key ->
            val place = byId[key] ?: return@forEach
            val row = placeIconRow(place.name, place.icon, place.color, last[place.id])
            list.addView(row)
            places.item(row, key, label = place.name, open = NavRoute(R.id.placePageFragment, PlacePageFragment.args(place.id)), onTap = { openPlace(place.id) }, actions = listOfNotNull(
                settingsAction { Routes.itemSettings(this, SettingsFragment.PLACES, key) },
                HoldList.Action(getString(R.string.hide)) { hideItem(key) },
                HoldList.Action(getString(R.string.action_delete)) { delete(place, visited = place.id in last) },
            ))
        }
    }
}
