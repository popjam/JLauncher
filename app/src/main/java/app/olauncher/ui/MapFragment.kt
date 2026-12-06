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
import app.olauncher.helper.DayMapMath
import app.olauncher.helper.MapMath
import app.olauncher.helper.Places
import app.olauncher.helper.dpToPx

/**
 * What a [MapFragment] shows: pins, ranges (circles in metres) and lines, each in its colour. Goes to the
 * page as plain arrays in its arguments ([toBundle]).
 */
data class MapShapes(
    val pins: List<Pin> = emptyList(),
    val circles: List<Circle> = emptyList(),
    val lines: List<Line> = emptyList(),
) {
    data class Pin(val lat: Double, val lon: Double, val color: Int, val label: String = "")
    data class Circle(val lat: Double, val lon: Double, val metres: Double, val color: Int)
    data class Line(val points: List<Pair<Double, Double>>, val color: Int)

    fun toBundle() = bundleOf(
        "pinLat" to pins.map { it.lat }.toDoubleArray(),
        "pinLon" to pins.map { it.lon }.toDoubleArray(),
        "pinColor" to pins.map { it.color }.toIntArray(),
        "pinLabel" to pins.map { it.label }.toTypedArray(),
        "circleLat" to circles.map { it.lat }.toDoubleArray(),
        "circleLon" to circles.map { it.lon }.toDoubleArray(),
        "circleMetres" to circles.map { it.metres }.toDoubleArray(),
        "circleColor" to circles.map { it.color }.toIntArray(),
        "lineColor" to lines.map { it.color }.toIntArray(),
        "lineSize" to lines.map { it.points.size }.toIntArray(),
        "linePoints" to lines.flatMap { l -> l.points.flatMap { listOf(it.first, it.second) } }.toDoubleArray(),
    )

    companion object {
        fun fromBundle(b: Bundle): MapShapes {
            val pinLat = b.getDoubleArray("pinLat") ?: DoubleArray(0)
            val pinLon = b.getDoubleArray("pinLon")!!
            val pinColor = b.getIntArray("pinColor")!!
            val pinLabel = b.getStringArray("pinLabel")!!
            val cLat = b.getDoubleArray("circleLat") ?: DoubleArray(0)
            val cLon = b.getDoubleArray("circleLon")!!
            val cMetres = b.getDoubleArray("circleMetres")!!
            val cColor = b.getIntArray("circleColor")!!
            val lColor = b.getIntArray("lineColor") ?: IntArray(0)
            val lSize = b.getIntArray("lineSize")!!
            val lPoints = b.getDoubleArray("linePoints")!!
            var at = 0
            val lines = lColor.indices.map { i ->
                val points = (0 until lSize[i]).map { j -> lPoints[(at + j) * 2] to lPoints[(at + j) * 2 + 1] }
                at += lSize[i]
                Line(points, lColor[i])
            }
            return MapShapes(
                pinLat.indices.map { Pin(pinLat[it], pinLon[it], pinColor[it], pinLabel[it]) },
                cLat.indices.map { Circle(cLat[it], cLon[it], cMetres[it], cColor[it]) },
                lines,
            )
        }
    }
}

/**
 * A full-screen map of [MapShapes] over the places' bubbles, fitted to the shapes and the places they
 * touch ([MapMath.fitPoints]), with a back arrow, the [TITLE] and "Open in Google Maps" (for the first pin,
 * or the first circle's centre). Holding a place's bubble opens its page. Swiping down from the top bar
 * goes back, up from it to the parent (the place's page, else the Places list); the rest of the screen
 * is the map's to pan. Open it with [open].
 */
class MapFragment : Fragment() {

    private var map: JMap? = null

    companion object {
        const val TITLE = "title"

        /** The place the map is about, if any: its page is what swiping up goes to */
        const val PLACE = "place"

        /** Opens the map page from [from], showing [shapes] under [title] (about [place], if it's one place's) */
        fun open(from: Fragment, title: String, shapes: MapShapes, place: Int? = null) =
            from.openPage(R.id.mapFragment, shapes.toBundle().apply {
                putString(TITLE, title)
                if (place != null) putInt(PLACE, place)
            })
    }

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
        val shapes = MapShapes.fromBundle(args)
        val title = args.getString(TITLE).orEmpty()
        val place = if (args.containsKey(PLACE)) args.getInt(PLACE) else null
        val map = JMap.create(context).also { this.map = it }
        map.places(context)
        shapes.lines.forEach { map.line(it.points, it.color) }
        shapes.circles.forEach { map.range(it.lat, it.lon, it.metres, it.color) }
        shapes.pins.forEach { map.pin(it.lat, it.lon, it.color, it.label) }
        map.holdOpensPlaces(this)
        // What it's about, and the places that touches; the others are there but don't zoom it out
        val about = shapes.lines.flatMap { it.points } + shapes.pins.map { it.lat to it.lon } +
            shapes.circles.flatMap { MapMath.edges(DayMapMath.Bubble(-1, it.lat, it.lon, it.metres)) }
        map.fit(MapMath.fitPoints(about, map.bubbles))

        val target = shapes.pins.firstOrNull()?.let { Triple(it.lat, it.lon, it.label.ifEmpty { title }) }
            ?: shapes.circles.firstOrNull()?.let { Triple(it.lat, it.lon, title) }
        val bar = mapTopBar(this, title)
        if (target != null) bar.addView(TextView(context, null, 0, R.style.TextSmall).apply {
            setText(R.string.open_in_google_maps)
            textSize = Style.TEXT_SMALL
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundResource(R.drawable.bg_stat_chip)
            setPadding(12.dpToPx(), 6.dpToPx(), 12.dpToPx(), 6.dpToPx())
            setOnClickListener { JMap.openInGoogleMaps(context, target.first, target.second, target.third) }
        })
        val page = FrameLayout(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            isClickable = true
            addView(map.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        }
        return mapPage(this, page) {
            if (place != null && Places.place(context, place) != null) NavRoute(R.id.placePageFragment, PlacePageFragment.args(place))
            else Routes.list(this, ListPages.PLACES)
        }
    }
}

/** The height of a full-screen map's top bar under the status bar: more than a finger's, to grab and swipe down */
private const val BAR_DP = 64

/**
 * A full-screen map's top bar: a back arrow ([BAR_DP] square) and [title], over the map's top edge and
 * the status bar. More can be added to its end.
 */
internal fun mapTopBar(fragment: Fragment, title: String): LinearLayout {
    val context = fragment.requireContext()
    val bar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(0xCC000000.toInt())
        // Takes its touches, so they never reach the map under it: a drag here is the page's pull, not a pan
        isClickable = true
        minimumHeight = BAR_DP.dpToPx()
        setPadding(0, 0, 12.dpToPx(), 0)
        addView(TextView(context, null, 0, R.style.TextLarge).apply {
            text = "‹"
            textSize = Style.TEXT_TITLE
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            contentDescription = fragment.getString(R.string.back)
            setOnClickListener { if (fragment.isAdded) fragment.findNavController().popBackStack() }
        }, LinearLayout.LayoutParams(BAR_DP.dpToPx(), BAR_DP.dpToPx()))
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = title
            textSize = Style.TEXT_BODY
            setTextColor(android.graphics.Color.WHITE)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8.dpToPx() })
    }
    ViewCompat.setOnApplyWindowInsetsListener(bar) { v, insets ->
        v.updatePadding(top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top)
        insets
    }
    return bar
}

/**
 * [page] (a full-screen map with its bars) in the pulls every page has: down = back, up = [parent].
 * The map keeps its own drags, so the pulls start from the bars.
 */
internal fun mapPage(fragment: Fragment, page: View, parent: () -> NavRoute?): View =
    PullDismissLayout(fragment.requireContext()).apply {
        addView(page)
        onDismiss = { if (fragment.isAdded) fragment.findNavController().popBackStack() }
        pullUpTo(fragment, parent)
    }
