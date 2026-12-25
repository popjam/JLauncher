package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.DayMapMath
import app.olauncher.helper.MapMath
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.dpToPx
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

// Suggested places (spots visited often that aren't places yet): their list page (Show more on Social's
// Places card) and a card page for each, with its map, Make a place and Clear.

internal object SuggestedPlaces {

    /** The data list ([DataLists]) of every suggestion */
    const val SOURCE = "places.suggested"

    /** The colour suggestions are drawn in (a new place's, before it has its own) */
    val COLOR get() = Style.Palette.SKY

    /** A suggestion's key: where it is, to 5 places (about a metre) */
    fun keyOf(s: Places.Suggestion) = String.format(Locale.ROOT, "%.5f,%.5f", s.lat, s.lon)

    /** The suggestion kept as [key], if it's still suggested */
    fun find(context: Context, key: String): Places.Suggestion? = all(context).firstOrNull { keyOf(it) == key }

    /** Every suggestion, best first; none while Places is off */
    fun all(context: Context): List<Places.Suggestion> = if (Places.enabled(context)) Places.suggestions(context) else emptyList()

    /** What [s] is called: the street it's near when known (looked up when [lookUp], which may use the network), else "Suggested place" */
    fun name(context: Context, s: Places.Suggestion, lookUp: Boolean = false): String {
        val near = Places.knownNearName(context, s.lat, s.lon) ?: if (lookUp && !app.olauncher.helper.OnPhone.now) runCatching { Places.nearName(context, s.lat, s.lon) }.getOrNull() else null
        return near?.let { context.getString(R.string.places_near, it) } ?: context.getString(R.string.places_suggested_single)
    }

    /** Opens [s]'s card page */
    fun route(s: Places.Suggestion) = NavRoute(R.id.suggestedPlaceFragment, SuggestedPlacePageFragment.args(keyOf(s)))

    /** Whether [entry] is the suggestions' list page or a suggestion's page: making a place goes back past them */
    fun isSuggestionPage(entry: androidx.navigation.NavBackStackEntry): Boolean =
        entry.destination.id == R.id.suggestedPlaceFragment ||
            (entry.destination.id == R.id.dataListFragment && entry.arguments?.getString(DataLists.SOURCE) == SOURCE)

    /** Makes [s] a place: the map, to set its bubble, then its name */
    fun make(from: androidx.fragment.app.Fragment, s: Places.Suggestion) =
        PlaceMapFragment.openNew(from, s.lat, s.lon, Places.knownNearName(from.requireContext(), s.lat, s.lon).orEmpty(), s.nets)

    /** The list page: "Add place" (the map for a new place) pinned at the top, then each suggestion (tap = its page, hold = Clear) */
    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.places_suggested) },
        icon = { _, _ -> ListIcons.PIN },
        iconColor = { _, _ -> COLOR },
        parent = { f, _ -> Routes.list(f, ListPages.PLACES) },
        settings = { f, _ -> Routes.settings(f, SettingsFragment.PLACES) },
        actions = { context, _ -> listOf(ListAction(context.getString(R.string.places_add)) { f -> PlaceMapFragment.openNew(f) }) },
        load = { context, _ ->
            all(context).map { s ->
                DataRow(keyOf(s), name(context, s, lookUp = true), "place", COLOR,
                    value = context.resources.getQuantityString(R.plurals.places_visits, s.visits, s.visits),
                    placeIcon = true, open = route(s),
                    actions = listOf(DataAction(context.getString(R.string.clear)) { f ->
                        Places.dismiss(f.requireContext(), s)
                        true
                    }))
            }
        },
    )
}

/**
 * One suggested place ([KEY], where it is): a map of the spot (its bubble at the size a new place starts
 * at) among the places, and how often you've been, with Make a place and Clear. Swiped between the
 * suggestions; swiping up goes to their list.
 */
class SuggestedPlacePageFragment : DetailPageFragment() {

    companion object {
        const val KEY = "suggestion"
        fun args(key: String) = bundleOf(KEY to key)
    }

    private val key get() = requireArguments().getString(KEY).orEmpty()
    private val suggestion: Places.Suggestion? get() = SuggestedPlaces.find(requireContext(), key)

    override val title: String get() = suggestion?.let { SuggestedPlaces.name(requireContext(), it) } ?: getString(R.string.places_suggested_single)
    override val headerColor: Int get() = SuggestedPlaces.COLOR
    override val itemIcon: String get() = "place"
    override val parentRoute get() = DataLists.route(requireContext(), SuggestedPlaces.SOURCE)
    override val settingsRoute get() = Routes.settings(this, SettingsFragment.PLACES)

    private var map: JMap? = null

    override fun render() {
        val s = suggestion ?: run {
            // Made a place or cleared meanwhile
            findNavController().popBackStack()
            return
        }
        mapCard(s)
        visitsCard(s)
        // The street, looked up once (off the main thread) when it isn't known yet
        if (Places.knownNearName(requireContext(), s.lat, s.lon) == null) {
            val context = requireContext().applicationContext
            Thread {
                runCatching { Places.nearName(context, s.lat, s.lon) }.getOrNull() ?: return@Thread
                view?.post { if (isAdded && view != null) refreshHeader() }
            }.start()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        map = null
    }

    /** The spot's bubble and pin among the places, fitted to it and the places it touches; tapped for the full map */
    private fun mapCard(s: Places.Suggestion) {
        val context = requireContext()
        val card = Card(getString(R.string.places_map))
        val map = JMap.create(context, s.lat, s.lon, 16.0, interactive = false).also { this.map = it }
        map.bind(viewLifecycleOwner)
        map.places(context)
        val spot = DayMapMath.Bubble(-1, s.lat, s.lon, PlaceMath.DEFAULT_RANGE_M)
        map.range(s.lat, s.lon, spot.metres, SuggestedPlaces.COLOR)
        map.pin(s.lat, s.lon, SuggestedPlaces.COLOR, title)
        map.fit(MapMath.fitPoints(MapMath.edges(spot), map.bubbles), 24)
        map.holdOpensPlaces(this)
        map.view.setOnClickListener {
            MapFragment.open(this, title, MapShapes(
                pins = listOf(MapShapes.Pin(s.lat, s.lon, SuggestedPlaces.COLOR, title)),
                circles = listOf(MapShapes.Circle(s.lat, s.lon, spot.metres, SuggestedPlaces.COLOR))))
        }
        card.addMap(map, 200)
    }

    /** Visits, the last one and the average stay, then Make a place and Clear */
    private fun visitsCard(s: Places.Suggestion) {
        val context = requireContext()
        val card = Card(getString(R.string.places_visits_title))
        val last = Instant.ofEpochMilli(s.last).atZone(ZoneId.systemDefault())
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        listOf(
            getString(R.string.places_visits_title) to s.visits.toString(),
            getString(R.string.places_last_visit) to dateText(last.toLocalDate()) + " · " + clock(last.toLocalTime()),
            getString(R.string.places_avg_stay) to duration(s.ms / maxOf(1, s.visits)),
        ).forEach { (name, value) ->
            rows.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                updatePadding(top = 6.dpToPx(), bottom = 6.dpToPx())
                addView(card.textView(Style.TEXT_BODY, 230).apply { text = name }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(card.textView(Style.TEXT_BODY, 160).apply { text = value })
            })
        }
        card.addBody(rows)
        card.buttons(
            card.button(getString(R.string.places_make)) { SuggestedPlaces.make(this, s) },
            card.secondaryButton(getString(R.string.clear)) {
                Places.dismiss(context, s)
                if (isAdded) findNavController().popBackStack()
            },
        )
    }
}

/** The suggestions' pages side by side, best first */
class SuggestedPlacePagerFragment : DetailPagerFragment() {
    override val listId = "suggested"
    override val listSource = SuggestedPlaceList.SOURCE
    override fun newPage() = SuggestedPlacePageFragment()
    override fun args(key: String): Bundle = SuggestedPlacePageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(SuggestedPlacePageFragment.KEY).orEmpty()
    override fun listKeys(context: Context): List<String> = SuggestedPlaces.all(context).map { SuggestedPlaces.keyOf(it) }
}
