package app.olauncher.ui

import app.olauncher.R
import app.olauncher.helper.Places
import app.olauncher.helper.getColorFromAttr

/**
 * The Places list page: every place with its icon in its colour and when it was last visited, most
 * recent first until rows are dragged. Tap opens its page; the hold menu has Hide and Delete.
 */
class PlaceListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.places_title_short)
    override val titleIcon: String get() = ListIcons.PIN
    override val settingsRoute: NavRoute get() = Routes.settings(this, SettingsFragment.PLACES)
    override val arrangeName: String get() = ListSources.arrangeName(ListPages.PLACES)

    private var keys = emptyList<String>()

    /** What the rows show, read off the main thread: the places, most recent first, and when each was last visited ("2 days ago") */
    private data class Data(val keys: List<String>, val places: Map<String, app.olauncher.helper.PlaceMath.Place>, val last: Map<Int, String>)

    override val loadsOffMain = true

    override fun load(context: android.content.Context): Any {
        val last = ListSources.placeLastVisits(context)
        return Data(ListSources.placeKeys(context, last), Places.all(context).associateBy { it.id.toString() },
            last.mapValues { ListSources.agoText(context, ListSources.dateOf(it.value)) })
    }

    private val places = holdList<String>(
        onReorder = { shown -> saveOrder(shown, keys) },
        onRemove = { picked -> hideAll(ListPages.PLACES, picked) },
        removeLabel = R.string.hide,
    )

    override fun render() {
        val context = requireContext()
        val data = loaded as? Data ?: return
        val last = data.last
        keys = data.keys
        val byId = data.places
        // Pinned at the top, outside the dragged rows
        rows.addView(row(getString(R.string.action_add_place), ADD_ICON, context.getColorFromAttr(R.attr.primaryColor), null, faded = true) {
            addPlace { if (view != null) rebuild() }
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
            places.item(row, key, label = place.name, onTap = { openPlace(place.id) }, actions = listOf(
                HoldList.Action(getString(R.string.hide)) { hideItem(key) },
                HoldList.Action(getString(R.string.action_delete)) { removePlace(place) { if (view != null) rebuild() } },
            ))
        }
    }
}
