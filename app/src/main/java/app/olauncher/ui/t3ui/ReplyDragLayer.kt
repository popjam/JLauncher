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
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        addView(view, LayoutParams(zoneSize, zoneSize))
        view
    }
    private val born = resources.configuration.orientation
    private val dense = resources.configuration.densityDpi

    var zone: ReplyBubbleRules.Zone? = null
        private set
    var drawn = false
    var atX = 0
        private set
    var atY = 0
        private set

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        face.blank = false
        face.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        addView(face, LayoutParams(size, size))
    }

    fun wear(from: ReplyFaceView) {
        if (face.drawing === from.drawing && face.fallback === from.fallback && face.unread == from.unread && face.locked == from.locked && face.faded == from.faded) return
        face.drawing = from.drawing
        face.fallback = from.fallback
        face.unread = from.unread
        face.locked = from.locked
        face.faded = from.faded
        face.invalidate()
    }

    fun pickUp() {
        face.alpha = 1f
        for (i in zones.indices) zones[i].alpha = 1f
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
        if (now != null) buzz()
        zone = now
        for (i in zones.indices) zones[i].reached = ReplyBubbleRules.Zone.entries[i] == now
    }

    fun buzz() {
        post { face.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    }

    fun dropZones() {
        for (i in zones.indices) zones[i].alpha = 0f
    }

    fun empty() {
        zone = null
        for (view in zones) view.reached = false
        face.alpha = 0f
        dropZones()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.orientation != born || newConfig.densityDpi != dense) post(turned)
    }
}
