package app.olauncher.ui

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.dpToPx
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker

/**
 * Where a place is, on a full-screen map among the other places' bubbles: its pin (tap the map to move
 * it, or hold and drag it) and its bubble (drag the circle's edge, or tap Bubble size for the wheel:
 * 10 m to 5 km across), and Save. For a place that exists ([ID]) Save keeps them; for a new one it asks
 * for a name first. Holding another place's bubble opens its page; swiping down from the top bar goes
 * back, up to the place's page (or the Places list).
 */
class PlaceMapFragment : Fragment() {

    companion object {
        const val ID = "id"
        const val LAT = "lat"
        const val LON = "lon"
        const val RANGE = "range"
        const val NAME = "name"
        const val NETS = "nets"

        /** A new place, starting where the phone last was (or [lat], [lon], with [name] and [nets] from a suggestion) */
        fun openNew(from: Fragment, lat: Double? = null, lon: Double? = null, name: String = "", nets: Set<String> = emptySet()) {
            val context = from.requireContext()
            val start = if (lat != null && lon != null) lat to lon
            else Places.lastKnown(context) ?: Places.all(context).firstNotNullOfOrNull { Places.whereIs(context, it) } ?: (-33.87 to 151.21)
            from.openPage(R.id.placeMapFragment, bundleOf(ID to -1, LAT to start.first, LON to start.second,
                RANGE to PlaceMath.DEFAULT_RANGE_M, NAME to name, NETS to nets.toTypedArray()))
        }

        /** Moves [place] or sets its bubble size; starts where it was learned to be when it had no location */
        fun openFor(from: Fragment, place: PlaceMath.Place) {
            val context = from.requireContext()
            val (lat, lon) = Places.whereIs(context, place) ?: Places.lastKnown(context) ?: (-33.87 to 151.21)
            from.openPage(R.id.placeMapFragment, bundleOf(ID to place.id, LAT to lat, LON to lon, RANGE to place.range, NAME to place.name))
        }
    }

    private var map: JMap? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        map?.bind(viewLifecycleOwner)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        map = null
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val args = requireArguments()
        val id = args.getInt(ID, -1)
        val existing = if (id >= 0) Places.place(context, id) else null
        val color = existing?.color ?: Style.Palette.SKY
        var lat = args.getDouble(LAT)
        var lon = args.getDouble(LON)
        var metres = args.getDouble(RANGE, PlaceMath.DEFAULT_RANGE_M)
        val map = JMap.create(context, lat, lon, 16.0).also { this.map = it }
        map.places(context, except = existing?.id)

        val sizeText = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(android.graphics.Color.WHITE)
        }
        fun showSize() {
            sizeText.text = bubbleSizeOf(metres)
        }
        showSize()
        val range = map.range(lat, lon, metres, color, PlaceMath.MIN_RANGE_M, PlaceMath.MAX_RANGE_M) { m, _ ->
            metres = m
            showSize()
        }
        val pin = map.pin(lat, lon, color, args.getString(NAME).orEmpty())
        fun moveTo(point: GeoPoint) {
            lat = point.latitude
            lon = point.longitude
            pin.position = GeoPoint(lat, lon)
            range.center.setCoords(lat, lon)
            map.view.invalidate()
        }
        pin.isDraggable = true
        pin.setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
            override fun onMarkerDrag(marker: Marker) = moveTo(marker.position)
            override fun onMarkerDragEnd(marker: Marker) = moveTo(marker.position)
            override fun onMarkerDragStart(marker: Marker) {}
        })
        // Under the range and pin, so dragging those comes first; a hold on another place opens it
        map.view.overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                moveTo(p)
                return true
            }

            override fun longPressHelper(p: GeoPoint) = false
        }))
        map.holdOpensPlaces(this)
        // Its own bubble (the others are there but don't zoom it out)
        map.fit(app.olauncher.helper.MapMath.edges(app.olauncher.helper.DayMapMath.Bubble(-1, lat, lon, metres)))

        fun save() {
            if (existing != null) {
                placeChange(existing.id) {
                    Places.update(context, existing.copy(lat = lat, lon = lon, range = metres))
                    findNavController().popBackStack()
                }
            } else {
                val nets = args.getStringArray(NETS).orEmpty().toSet()
                askPlaceName(getString(R.string.places_add), args.getString(NAME).orEmpty()) { name ->
                    Places.create(context, name, lat, lon, metres, nets = nets)
                    if (isAdded) {
                        // Back past the suggestions it was made from, to where adding started (the Places list, say)
                        val nav = findNavController()
                        nav.popBackStack()
                        while (nav.currentBackStackEntry?.let(SuggestedPlaces::isSuggestionPage) == true && nav.popBackStack()) Unit
                    }
                }
            }
        }

        fun barText(text: String, size: Float) = TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = text
            textSize = size
            setTextColor(android.graphics.Color.WHITE)
        }
        val top = mapTopBar(this, existing?.name ?: getString(R.string.places_add))
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xCC000000.toInt())
            setPadding(20.dpToPx(), 12.dpToPx(), 16.dpToPx(), 12.dpToPx())
            isClickable = true
            // Bubble size and its value: tapped for the wheel, the bubble following it as it turns
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = 44.dpToPx()
                addView(barText(getString(R.string.places_bubble_size), Style.TEXT_SMALL).apply { alpha = 0.6f; setPadding(0, 0, 10.dpToPx(), 0) })
                addView(sizeText)
                setOnClickListener {
                    pickBubbleSize(metres, onTurn = { m ->
                        range.metres = m
                        metres = range.metres
                        showSize()
                    }) { m ->
                        range.metres = m
                        metres = range.metres
                        showSize()
                    }
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(barText(getString(R.string.save), Style.TEXT_BODY).apply {
                setBackgroundResource(R.drawable.bg_stat_chip)
                setPadding(20.dpToPx(), 8.dpToPx(), 20.dpToPx(), 8.dpToPx())
                setOnClickListener { save() }
            })
        }
        ViewCompat.setOnApplyWindowInsetsListener(bottom) { v, insets ->
            v.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom + 12.dpToPx())
            insets
        }
        val page = FrameLayout(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            isClickable = true
            addView(map.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
            addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        }
        return mapPage(this, page) {
            if (existing != null) NavRoute(R.id.placePageFragment, PlacePageFragment.args(existing.id)) else Routes.list(this, ListPages.PLACES)
        }
    }
}
