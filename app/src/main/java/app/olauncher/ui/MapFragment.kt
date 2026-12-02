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
 * A full-screen map of [MapShapes], fitted to them, with a back arrow, the [TITLE] and "Open in Google
 * Maps" (for the first pin, or the first circle's centre). Open it with [open].
 */
class MapFragment : Fragment() {

    private var map: JMap? = null

    companion object {
        const val TITLE = "title"

        /** Opens the map page from [from], showing [shapes] under [title] */
        fun open(from: Fragment, title: String, shapes: MapShapes) =
            from.openPage(R.id.mapFragment, shapes.toBundle().apply { putString(TITLE, title) })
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
        val map = JMap.create(context).also { this.map = it }
        shapes.lines.forEach { map.line(it.points, it.color) }
        shapes.circles.forEach { map.range(it.lat, it.lon, it.metres, it.color) }
        shapes.pins.forEach { map.pin(it.lat, it.lon, it.color, it.label) }
        map.fit(map.everything())

        val target = shapes.pins.firstOrNull()?.let { Triple(it.lat, it.lon, it.label.ifEmpty { title }) }
            ?: shapes.circles.firstOrNull()?.let { Triple(it.lat, it.lon, title) }
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xCC000000.toInt())
            setPadding(4.dpToPx(), 8.dpToPx(), 12.dpToPx(), 8.dpToPx())
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = "‹"
                textSize = Style.TEXT_TITLE
                setTextColor(android.graphics.Color.WHITE)
                contentDescription = getString(R.string.back)
                setPadding(12.dpToPx(), 0, 12.dpToPx(), 0)
                setOnClickListener { findNavController().popBackStack() }
            })
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = title
                textSize = Style.TEXT_BODY
                setTextColor(android.graphics.Color.WHITE)
                isSingleLine = true
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (target != null) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                setText(R.string.open_in_google_maps)
                textSize = Style.TEXT_SMALL
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundResource(R.drawable.bg_stat_chip)
                setPadding(12.dpToPx(), 6.dpToPx(), 12.dpToPx(), 6.dpToPx())
                setOnClickListener { JMap.openInGoogleMaps(context, target.first, target.second, target.third) }
            })
        }
        ViewCompat.setOnApplyWindowInsetsListener(bar) { v, insets ->
            v.updatePadding(top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top + 8.dpToPx())
            insets
        }
        return FrameLayout(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            isClickable = true
            addView(map.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        }
    }
}
