package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.MotionEvent
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.olauncher.BuildConfig
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import java.io.File
import kotlin.math.hypot

/**
 * An OpenStreetMap map (osmdroid) styled for the black UI: the standard tiles inverted, greyed and
 * dimmed. Make one with [JMap.create], add [pin]s, [range]s and [line]s, then [fit] it to what's on it.
 * Bind it to a lifecycle ([bind]) so its tile loading pauses and stops with the page.
 *
 * In a card, make it with `interactive = false` and set a click listener on [view] to open the full
 * map ([MapFragment.open]).
 */
class JMap private constructor(val view: MapView) {

    companion object {
        /** Closest and furthest zoom: a street to the whole world */
        const val MIN_ZOOM = 3.0
        const val MAX_ZOOM = 19.0

        private var configured = false

        /** osmdroid's settings: who's asking for tiles (OSM's policy wants a real user agent) and an app-private cache */
        fun configure(context: Context) {
            if (configured) return
            val app = context.applicationContext
            Configuration.getInstance().apply {
                load(app, app.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
                userAgentValue = "JLauncher/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID}; Android)"
                val base = File(app.cacheDir, "osmdroid")
                osmdroidBasePath = base
                osmdroidTileCache = File(base, "tiles")
            }
            configured = true
        }

        /** The standard tiles made dark: inverted, nearly grey, and dimmed so pins stand out */
        val darkFilter: ColorMatrixColorFilter by lazy {
            val invert = ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ))
            val grey = ColorMatrix().apply { setSaturation(0.12f) }
            val dim = ColorMatrix().apply { setScale(0.72f, 0.74f, 0.8f, 1f) }
            invert.postConcat(grey)
            invert.postConcat(dim)
            ColorMatrixColorFilter(invert)
        }

        /**
         * A map at [lat], [lon] (Sydney when not given). Without [interactive] it can't be moved or
         * zoomed and a tap on it is a click on [view].
         */
        @SuppressLint("ClickableViewAccessibility")
        fun create(context: Context, lat: Double = -33.87, lon: Double = 151.21, zoom: Double = 15.0, interactive: Boolean = true): JMap {
            configure(context)
            val view = if (interactive) MapView(context) else StillMapView(context)
            val map = view.apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setBackgroundColor(Color.BLACK)
                overlayManager.tilesOverlay.setColorFilter(darkFilter)
                // Tiles still loading show the map's black (the filter would turn a dark grid light)
                overlayManager.tilesOverlay.loadingBackgroundColor = Color.TRANSPARENT
                overlayManager.tilesOverlay.loadingLineColor = Color.TRANSPARENT
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                minZoomLevel = MIN_ZOOM
                maxZoomLevel = MAX_ZOOM
                isTilesScaledToDpi = true
                setMultiTouchControls(interactive)
                isHorizontalMapRepetitionEnabled = false
                isVerticalMapRepetitionEnabled = false
                controller.setZoom(zoom)
                controller.setCenter(GeoPoint(lat, lon))
                if (interactive) {
                    // A page scrolling or swiping around it doesn't take the map's drags
                    setOnTouchListener { v, e ->
                        if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                        false
                    }
                }
            }
            return JMap(map)
        }

        /** Shows [lat], [lon] in Google Maps (or whatever maps app takes geo links), labelled [label] */
        fun openInGoogleMaps(context: Context, lat: Double, lon: Double, label: String) {
            val uri = Uri.parse("geo:0,0?q=$lat,$lon(${Uri.encode(label)})")
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                .onFailure { context.showToast(R.string.places_no_map) }
        }
    }

    /**
     * On a map made without `interactive`: what holding a point on it does, given where on the map that is;
     * true when it took the hold (then letting go isn't a tap). Holding never reaches the page under it.
     */
    var onHold: ((GeoPoint) -> Boolean)?
        get() = (view as? StillMapView)?.onHold
        set(value) { (view as? StillMapView)?.onHold = value }

    /**
     * Pauses and stops tile loading with [owner] (a fragment's viewLifecycleOwner), and is only torn down
     * with it: taken off the screen and put back (its card moved, say) it keeps its tiles and drawings
     */
    fun bind(owner: LifecycleOwner): JMap {
        view.setDestroyMode(false)
        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) = view.onResume()
            override fun onPause(owner: LifecycleOwner) = view.onPause()
            override fun onDestroy(owner: LifecycleOwner) = view.onDetach()
        })
        return this
    }

    /** A dot in [color] with a dark ring at [lat], [lon]; [onTap] when it's tapped */
    fun pin(lat: Double, lon: Double, color: Int, label: String = "", onTap: (() -> Unit)? = null): Marker {
        val size = 16.dpToPx()
        val marker = Marker(view).apply {
            position = GeoPoint(lat, lon)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke(3.dpToPx(), Color.BLACK)
                setSize(size, size)
            }
            title = label
            infoWindow = null
            setOnMarkerClickListener { _, _ -> onTap?.invoke(); true }
        }
        view.overlays.add(marker)
        view.invalidate()
        return marker
    }

    /**
     * A circle [metres] across from its centre at [lat], [lon], in [color]. With [onChange] it has a
     * handle on its right edge to drag it between [min] and [max] metres; [onChange] gets the new
     * radius as it moves, and once more with `done` when let go.
     */
    fun range(lat: Double, lon: Double, metres: Double, color: Int, min: Double = 50.0, max: Double = 2000.0,
              onChange: ((metres: Double, done: Boolean) -> Unit)? = null): Range {
        val range = Range(GeoPoint(lat, lon), metres, color, min, max, onChange)
        view.overlays.add(range)
        view.invalidate()
        return range
    }

    /** The places drawn by [places], for [placeAt] */
    var bubbles: List<app.olauncher.helper.DayMapMath.Bubble> = emptyList()
        private set
    private val bubbleRanges = mutableListOf<Range>()

    /**
     * Every place with a location as its translucent bubble (its range, in its colour), under everything
     * else on the map; [except] is left out (a place being moved). Nothing while Places on maps is off.
     * Calling it again draws them afresh.
     */
    fun places(context: Context, except: Int? = null): JMap {
        bubbleRanges.forEach { view.overlays.remove(it) }
        bubbleRanges.clear()
        val places = if (app.olauncher.helper.Routes.placesOnDayMap(context)) app.olauncher.helper.Places.all(context) else emptyList()
        val drawn = places.filter { it.id != except }.mapNotNull { p ->
            val lat = p.lat ?: return@mapNotNull null
            val lon = p.lon ?: return@mapNotNull null
            app.olauncher.helper.DayMapMath.Bubble(p.id, lat, lon, p.range) to p.color
        }
        bubbles = drawn.map { it.first }
        drawn.forEachIndexed { i, (b, color) ->
            val range = Range(GeoPoint(b.lat, b.lon), b.metres, color, 0.0, Double.MAX_VALUE, null)
            bubbleRanges += range
            view.overlays.add(i, range)
        }
        view.invalidate()
        return this
    }

    /** The place bubble at [at] (the smallest where they overlap); a finger's width around each centre counts, however small it's drawn */
    fun placeAt(at: GeoPoint): app.olauncher.helper.DayMapMath.Bubble? {
        val perMetre = view.projection.metersToPixels(1f, at.latitude, view.zoomLevelDouble).toDouble()
        val touch = if (perMetre > 0) 24.dpToPx() / perMetre else 0.0
        return app.olauncher.helper.DayMapMath.bubbleAt(bubbles, at.latitude, at.longitude, touch)
    }

    /**
     * Holding a place's bubble opens its page from [from]. On a map that can be moved, a hold that isn't
     * on a bubble goes to [otherwise] (a map that moves a pin, say).
     */
    fun holdOpensPlaces(from: androidx.fragment.app.Fragment, otherwise: ((GeoPoint) -> Boolean)? = null): JMap {
        fun open(at: GeoPoint): Boolean {
            val bubble = placeAt(at) ?: return otherwise?.invoke(at) ?: false
            if (from.isAdded) Nav.open(from, R.id.placePageFragment, PlacePageFragment.args(bubble.id))
            return true
        }
        if (view is StillMapView) onHold = ::open
        else view.overlays.add(0, org.osmdroid.views.overlay.MapEventsOverlay(object : org.osmdroid.events.MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint) = false
            override fun longPressHelper(p: GeoPoint): Boolean = open(p).also { if (it) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
        }))
        return this
    }

    /** A line through [points] (lat to lon) in [color], [width] dp wide, over the place bubbles */
    fun line(points: List<Pair<Double, Double>>, color: Int, width: Float = 4f): Polyline {
        val line = Polyline(view).apply {
            setPoints(points.map { GeoPoint(it.first, it.second) })
            outlinePaint.color = color
            outlinePaint.strokeWidth = width * view.resources.displayMetrics.density
            outlinePaint.strokeCap = Paint.Cap.ROUND
            outlinePaint.strokeJoin = Paint.Join.ROUND
            outlinePaint.isAntiAlias = true
            infoWindow = null
        }
        view.overlays.add(view.overlays.indexOfFirst { it is Range && it in bubbleRanges }.let { if (it < 0) 0 else view.overlays.indexOfLast { o -> o in bubbleRanges } + 1 }, line)
        view.invalidate()
        return line
    }

    /**
     * Moves and zooms to show every one of [points] (lat to lon) with [padding] dp around them; one point is
     * shown at [singleZoom]. Works before the map is laid out too.
     */
    fun fit(points: List<Pair<Double, Double>>, padding: Int = 48, singleZoom: Double = 16.0) {
        if (points.isEmpty()) return
        val geo = points.map { GeoPoint(it.first, it.second) }
        fun go() {
            val box = BoundingBox.fromGeoPointsSafe(geo)
            if (points.size == 1 || (box.latitudeSpan < 1e-5 && box.longitudeSpanWithDateLine < 1e-5)) {
                view.controller.setZoom(singleZoom)
                view.controller.setCenter(geo.first())
            } else view.zoomToBoundingBox(box, false, padding.dpToPx())
        }
        if (view.width > 0 && view.height > 0) go() else view.addOnFirstLayoutListener { _, _, _, _, _ -> go() }
    }

    /** Every point drawn on the map so far: pins, ranges' edges and lines, for [fit] */
    fun everything(): List<Pair<Double, Double>> = view.overlays.flatMap { o ->
        when (o) {
            is Marker -> listOf(o.position.latitude to o.position.longitude)
            is Range -> listOf(270.0, 90.0, 0.0, 180.0).map { b -> o.center.destinationPoint(o.metres, b).let { it.latitude to it.longitude } }
            is Polyline -> o.actualPoints.map { it.latitude to it.longitude }
            else -> emptyList()
        }
    }

    /** A circle of [metres] around [center], drawn by the map, with an edge handle while it can change */
    inner class Range internal constructor(
        val center: GeoPoint, metres: Double, private val color: Int, private val min: Double, private val max: Double,
        private val onChange: ((Double, Boolean) -> Unit)?,
    ) : Overlay() {

        var metres: Double = metres.coerceIn(min, max)
            set(value) {
                field = value.coerceIn(min, max)
                view.invalidate()
            }

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = ColorUtils.setAlphaComponent(this@Range.color, 50) }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = this@Range.color
            style = Paint.Style.STROKE
            strokeWidth = 2f * view.resources.displayMetrics.density
        }
        private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@Range.color }
        private val knobRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 3f * view.resources.displayMetrics.density
        }
        private val point = Point()
        private var dragging = false

        private fun radiusPx(projection: Projection) =
            projection.metersToPixels(metres.toFloat(), center.latitude, projection.zoomLevel)

        override fun draw(canvas: Canvas, projection: Projection) {
            projection.toPixels(center, point)
            val r = radiusPx(projection)
            canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), r, fill)
            canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), r, edge)
            if (onChange != null) {
                val k = 9f * view.resources.displayMetrics.density
                canvas.drawCircle(point.x + r, point.y.toFloat(), k, knob)
                canvas.drawCircle(point.x + r, point.y.toFloat(), k, knobRing)
            }
        }

        override fun onTouchEvent(event: MotionEvent, mapView: MapView): Boolean {
            if (onChange == null) return false
            val projection = mapView.projection
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    projection.toPixels(center, point)
                    val r = radiusPx(projection)
                    val reach = 28f * view.resources.displayMetrics.density
                    dragging = hypot(event.x - (point.x + r), event.y - point.y.toFloat()) < reach
                    if (dragging) mapView.parent?.requestDisallowInterceptTouchEvent(true)
                    return dragging
                }
                MotionEvent.ACTION_MOVE -> if (dragging) {
                    val at = projection.fromPixels(event.x.toInt(), event.y.toInt()) as GeoPoint
                    metres = center.distanceToAsDouble(at)
                    onChange.invoke(metres, false)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                    dragging = false
                    onChange.invoke(metres, true)
                    return true
                }
            }
            return false
        }
    }
}

/**
 * A map that can't be moved: touches never reach the map, so a page swiping or scrolling over it takes them
 * as it would over anything else. A tap is a click; a hold still in one spot is [onHold].
 */
private class StillMapView(context: Context) : MapView(context) {
    var onHold: ((GeoPoint) -> Boolean)? = null
    private var downX = 0f
    private var downY = 0f
    private var held = false
    private var moved = false
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private val hold = Runnable {
        val then = onHold ?: return@Runnable
        if (!isAttachedToWindow) return@Runnable
        val at = projection.fromPixels(downX.toInt(), downY.toInt()) as GeoPoint
        if (then(at)) {
            held = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                held = false
                moved = false
                if (onHold != null) postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (!moved && hypot(event.x - downX, event.y - downY) > slop) {
                moved = true
                removeCallbacks(hold)
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                if (!held && !moved) performClick()
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return true
    }
}

/** Puts [map] in the card in place of its drawing, [height] dp tall, with rounded corners */
internal fun CardPageFragment.Card.addMap(map: JMap, height: Int = 200) {
    scene.visibility = android.view.View.GONE
    map.view.clipToOutline = true
    map.view.outlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(view: android.view.View, outline: android.graphics.Outline) =
            outline.setRoundRect(0, 0, view.width, view.height, 12f * view.resources.displayMetrics.density)
    }
    root.addView(map.view, root.indexOfChild(scene), android.widget.LinearLayout.LayoutParams(
        android.view.ViewGroup.LayoutParams.MATCH_PARENT, height.dpToPx()).apply { topMargin = 4.dpToPx() })
    // A map stretches into the room a taller toggle state leaves
    fill = CardFill.STRETCH
    grow = map.view
}
