package app.olauncher.ui

import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.MapMath
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast

// Making and changing places, from the Social page and a place's own page

/** Opens [id]'s page */
internal fun Fragment.openPlace(id: Int) = openPage(R.id.placePageFragment, PlacePageFragment.args(id))

/** The in-app map at [place], its bubble among the others (drawn alone when places aren't shown on maps); its page when where it is isn't known */
internal fun Fragment.showPlaceOnMap(place: PlaceMath.Place) {
    val (lat, lon) = Places.whereIs(requireContext(), place) ?: return openPlace(place.id)
    MapFragment.open(this, place.name, MapShapes(
        pins = listOf(MapShapes.Pin(lat, lon, place.color, place.name)),
        circles = if (place.hasLocation && !app.olauncher.helper.Routes.placesOnDayMap(requireContext())) listOf(MapShapes.Circle(lat, lon, place.range, place.color)) else emptyList(),
    ), place = place.id)
}

/** A bubble size (a diameter in metres) as text: "40 m", "1.25 km" */
internal fun Fragment.bubbleSizeText(diameter: Int): String = MapMath.sizeText(diameter).let { (metres, text) ->
    if (metres) getString(R.string.places_metres, text.toInt()) else getString(R.string.places_km, text)
}

/** [radius]'s bubble size as text (the nearest wheel stop) */
internal fun Fragment.bubbleSizeOf(radius: Double): String = bubbleSizeText(MapMath.SIZES[MapMath.nearestSize(MapMath.diameter(radius))])

/**
 * Picks a place's bubble size on a wheel, 10 m to 5 km across ([MapMath.SIZES]), starting at [radius]'s;
 * [onTurn] gets each radius the wheel stops on (to show it on a map as it turns), [onPicked] the one
 * picked (or the first again on Cancel, through [onTurn]).
 */
internal fun Fragment.pickBubbleSize(radius: Double, onTurn: ((Double) -> Unit)? = null, onPicked: (Double) -> Unit) {
    val context = requireContext()
    val start = MapMath.nearestSize(MapMath.diameter(radius))
    val wheel = WheelPicker(context, MapMath.SIZES.map { bubbleSizeText(it) }, start) { i ->
        onTurn?.invoke(MapMath.radius(MapMath.SIZES[i].toDouble()))
    }
    var picked = false
    Sheet(context)
        .setMascot(Mascot.SETTINGS)
        .setTitle(R.string.places_bubble_size)
        .setView(LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER
            addView(wheel, LinearLayout.LayoutParams(160.dpToPx(), android.view.ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.okay) { _, _ ->
            picked = true
            onPicked(MapMath.radius(MapMath.SIZES[wheel.selected].toDouble()))
        }
        .setOnDismissListener { if (!picked) onTurn?.invoke(radius) }
        .show()
}

/** Asks for a name, starting from [start]; [onSave] gets it when it isn't blank */
internal fun Fragment.askPlaceName(title: String, start: String, onSave: (String) -> Unit) {
    val context = requireContext()
    val input = EditText(context).apply {
        setText(start)
        setSingleLine()
        setSelection(text.length)
    }
    Sheet(context)
        .setTitle(title)
        .setView(input)
        .showKeyboard()
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save) { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onSave) }
        .show()
}

/** "Add place": on the map (a pin dropped and its range dragged) or by a Wi-Fi network */
internal fun Fragment.addPlace(onAdded: () -> Unit) {
    val context = requireContext()
    Sheet(context)
        .setTitle(R.string.places_add)
        .setItems(arrayOf(getString(R.string.places_add_map), getString(R.string.places_add_wifi))) { _, which ->
            if (which == 0) PlaceMapFragment.openNew(this)
            else pickNetwork(Places.all(context).flatMap { it.ssids }.toSet()) { ssid ->
                askPlaceName(getString(R.string.places_add), ssid) { name ->
                    Places.create(context, name, null, null, ssids = setOf(ssid))
                    onAdded()
                }
            }
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** The Wi-Fi connected to and those around, but [except]; [onPick] gets the one chosen */
internal fun Fragment.pickNetwork(except: Set<String>, onPick: (String) -> Unit) {
    val context = requireContext()
    val networks = Places.seenSsids(context).filter { it !in except }
    if (networks.isEmpty()) return context.showToast(getString(R.string.places_no_networks))
    Sheet(context)
        .setTitle(R.string.places_wifi)
        .setItems(networks.toTypedArray()) { _, which -> onPick(networks[which]) }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** A grid of every place icon in [place]'s colour; [onPick] gets the one tapped */
internal fun Fragment.pickPlaceIcon(place: PlaceMath.Place, onPick: (String) -> Unit) =
    pickIcon(getString(R.string.places_icon), place.icon, place.color, onPick)

/** Changing where a place lockdown turns on at (or removing it) loosens lockdown, so it needs the unlock while lockdown is on */
internal fun Fragment.placeChange(id: Int, change: () -> Unit) {
    if (id in Prefs(requireContext()).lockdownPlaces) LockdownGate(this).loosen(change) else change()
}

/** Removes [place] after asking; its time counts as out again */
internal fun Fragment.removePlace(place: PlaceMath.Place, onRemoved: () -> Unit) {
    val context = requireContext()
    Sheet.confirmDelete(context, getString(R.string.delete_what, place.name), getString(if (place.isHome) R.string.places_delete_home_detail else R.string.places_delete_detail)) {
        placeChange(place.id) {
            Places.remove(context, place.id)
            onRemoved()
        }
    }
}
