package app.olauncher.ui

import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast

// Making and changing places, from the Social page and a place's own page

/** Opens [id]'s page */
internal fun Fragment.openPlace(id: Int) = openPage(R.id.placePageFragment, PlacePageFragment.args(id))

/** The in-app map at [place] with its range; its page when where it is isn't known */
internal fun Fragment.showPlaceOnMap(place: PlaceMath.Place) {
    val (lat, lon) = Places.whereIs(requireContext(), place) ?: return openPlace(place.id)
    MapFragment.open(this, place.name, MapShapes(
        pins = listOf(MapShapes.Pin(lat, lon, place.color, place.name)),
        circles = if (place.hasLocation) listOf(MapShapes.Circle(lat, lon, place.range, place.color)) else emptyList(),
    ))
}

/** Asks for a name, starting from [start]; [onSave] gets it when it isn't blank */
internal fun Fragment.askPlaceName(title: String, start: String, onSave: (String) -> Unit) {
    val context = requireContext()
    val input = EditText(context).apply {
        setText(start)
        setSingleLine()
        setSelection(text.length)
    }
    AppDialog(context)
        .setTitle(title)
        .setView(FrameLayout(context).apply {
            setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 0)
            addView(input)
        })
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save) { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onSave) }
        .show()
}

/** "Add place": on the map (a pin dropped and its range dragged) or by a Wi-Fi network */
internal fun Fragment.addPlace(onAdded: () -> Unit) {
    val context = requireContext()
    AppDialog(context)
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
    AppDialog(context)
        .setTitle(R.string.places_wifi)
        .setItems(networks.toTypedArray()) { _, which -> onPick(networks[which]) }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** A grid of every place icon in [place]'s colour; [onPick] gets the one tapped */
internal fun Fragment.pickPlaceIcon(place: PlaceMath.Place, onPick: (String) -> Unit) {
    val context = requireContext()
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val columns = 6
    val cell = 48.dpToPx()
    var dialog: androidx.appcompat.app.AlertDialog? = null
    val grid = GridLayout(context).apply {
        columnCount = columns
        PlaceIcons.KEYS.forEach { key ->
            addView(FrameLayout(context).apply {
                contentDescription = key
                if (key == place.icon) background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = Style.radiusSmall
                    setStroke(1.dpToPx(), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 120))
                }
                addView(View(context).apply { background = PlaceIcons.drawable(key, place.color, 26.dpToPx()) },
                    FrameLayout.LayoutParams(26.dpToPx(), 26.dpToPx(), Gravity.CENTER))
                setOnClickListener {
                    onPick(key)
                    dialog?.dismiss()
                }
            }, GridLayout.LayoutParams().apply {
                width = cell
                height = cell
            })
        }
    }
    dialog = AppDialog(context)
        .setTitle(R.string.places_icon)
        .setView(FrameLayout(context).apply {
            setPadding(16.dpToPx(), 8.dpToPx(), 16.dpToPx(), 0)
            addView(grid, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        })
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** Changing where a place lockdown turns on at (or removing it) loosens lockdown, so it needs the unlock while lockdown is on */
internal fun Fragment.placeChange(id: Int, change: () -> Unit) {
    if (id in Prefs(requireContext()).lockdownPlaces) LockdownGate(this).loosen(change) else change()
}

/** Removes [place] after asking; its time counts as out again */
internal fun Fragment.removePlace(place: PlaceMath.Place, onRemoved: () -> Unit) {
    val context = requireContext()
    AppDialog.confirmDelete(context, getString(R.string.delete_what, place.name), getString(if (place.isHome) R.string.places_delete_home_detail else R.string.places_delete_detail)) {
        placeChange(place.id) {
            Places.remove(context, place.id)
            onRemoved()
        }
    }
}
