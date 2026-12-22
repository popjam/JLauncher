package app.olauncher.helper

object DrawingPlace {

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun overlaps(o: Box) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
    }

    data class Spot(val left: Int, val top: Int, val size: Int) {
        val box get() = Box(left, top, left + size, top + size)
    }

    data class Home(
        val width: Int,
        val height: Int,
        val widgets: Box?,
        val keepClear: List<Box>,
        val widgetsRight: Boolean,
        val besideWidgets: Boolean,
        val restCentre: Int,
        val cornerTop: Int,
    )

    data class Room(val min: Int, val edge: Int, val gap: Int)

    fun sizeDp(name: String): Int = when (name) {
        "small" -> 32
        "medium" -> 44
        "xlarge" -> 80
        else -> 64
    }

    fun default(home: Home, wanted: Int, room: Room): Spot = beside(home, wanted, room) ?: elsewhere(home, wanted, room)

    fun moved(x: Float, y: Float, width: Int, height: Int, size: Int): Spot =
        Spot((x * width).toInt().coerceIn(0, maxOf(0, width - size)), (y * height).toInt().coerceIn(0, maxOf(0, height - size)), size)

    private fun beside(home: Home, wanted: Int, room: Room): Spot? {
        if (!home.besideWidgets) return null
        val widgets = home.widgets
        for (size in wanted downTo minOf(room.min, wanted)) {
            val spot = when {
                widgets == null -> Spot(corner(home, home.widgetsRight, size, room), maxOf(0, home.restCentre - size / 2), size)
                home.widgetsRight -> Spot(widgets.left - size, widgets.top, size)
                else -> Spot(widgets.right, widgets.top, size)
            }
            if (free(home, spot, room, widgets == null)) return spot
        }
        return null
    }

    private fun elsewhere(home: Home, wanted: Int, room: Room): Spot {
        val widgets = home.widgets
        val right = if (widgets == null) home.widgetsRight else widgets.left + widgets.right > home.width
        val corners = if (widgets == null) listOf(right, !right) else listOf(!right)
        corners.map { Spot(corner(home, it, wanted, room), home.cornerTop, wanted) }.firstOrNull { free(home, it, room, true) }?.let { return it }
        if (widgets == null) return inside(home, Spot(corner(home, right, wanted, room), home.cornerTop, wanted))
        val left = if (right) widgets.right - wanted else widgets.left
        val under = Spot(left, widgets.bottom, wanted)
        val over = Spot(left, widgets.top - wanted, wanted)
        return listOf(under, over).firstOrNull { inside(home, it) == it && free(home, it, room, false) } ?: inside(home, under)
    }

    private fun corner(home: Home, right: Boolean, size: Int, room: Room) = if (right) home.width - room.edge - size else room.edge

    private fun inside(home: Home, spot: Spot) =
        spot.copy(left = spot.left.coerceIn(0, maxOf(0, home.width - spot.size)), top = spot.top.coerceIn(0, maxOf(0, home.height - spot.size)))

    private fun free(home: Home, spot: Spot, room: Room, clearOfWidgets: Boolean): Boolean {
        if (spot.left < 0 || spot.top < 0 || spot.left + spot.size > home.width || spot.top + spot.size > home.height) return false
        if (clearOfWidgets && home.widgets?.overlaps(spot.box) == true) return false
        return home.keepClear.none { Box(it.left - room.gap, it.top - room.gap, it.right + room.gap, it.bottom + room.gap).overlaps(spot.box) }
    }
}
