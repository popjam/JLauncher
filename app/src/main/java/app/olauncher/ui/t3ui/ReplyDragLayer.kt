package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import app.olauncher.t3.ReplyBubbleRules
import app.olauncher.t3.ReplyDragRules

@SuppressLint("ViewConstructor")
class ReplyDragLayer(
    context: Context,
    screen: ReplyBubbleRules.Screen,
    private val size: Int,
    zoneSize: Int,
    private val face: ReplyFaceView,
    private val turned: () -> Unit,
) : FrameLayout(context) {

    private val rules = ReplyDragRules(screen, size)
    private val zones = ReplyBubbleRules.Zone.entries.map { zone ->
        val view = ReplyZoneView(context, zone == ReplyBubbleRules.Zone.LOCK)
        val (x, y) = ReplyBubbleRules.zoneCentre(screen, zone, size)
        view.translationX = (x - zoneSize / 2).toFloat()
        view.translationY = (y - zoneSize / 2).toFloat()
        view.visibility = View.INVISIBLE
        addView(view, LayoutParams(zoneSize, zoneSize))
        view
    }
    private val born = resources.configuration.orientation

    var zone: ReplyBubbleRules.Zone? = null
        private set
    var atX = 0
        private set
    var atY = 0
        private set

    init {
        face.visibility = View.INVISIBLE
        face.blank = false
        face.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        addView(face, LayoutParams(size, size))
    }

    fun pickUp(x: Int, y: Int) {
        place(x, y)
        face.visibility = View.VISIBLE
        zones.forEach { it.visibility = View.VISIBLE }
    }

    fun place(x: Int, y: Int) {
        atX = x
        atY = y
        face.translationX = x.toFloat()
        face.translationY = y.toFloat()
    }

    fun moveTo(x: Int, y: Int) {
        place(rules.x(x), rules.y(y))
        val now = rules.zone(atX, atY)
        if (now == zone) return
        if (now != null) face.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        zone = now
        for (i in zones.indices) zones[i].reached = ReplyBubbleRules.Zone.entries[i] == now
    }

    fun buzz() {
        face.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun dropZones() {
        for (i in zones.indices) zones[i].visibility = View.INVISIBLE
    }

    fun empty() {
        face.visibility = View.INVISIBLE
        dropZones()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.orientation != born) post(turned)
    }
}
