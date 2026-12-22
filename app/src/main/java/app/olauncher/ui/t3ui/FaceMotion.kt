package app.olauncher.ui.t3ui

import android.provider.Settings
import android.view.View
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.AssistantLook
import app.olauncher.t3.T3AssistantLooks

fun animationsOn(view: View): Boolean =
    Settings.Global.getFloat(view.context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

class FaceMotion(private val view: View, private val surface: String) {

    var look: AssistantLook? = null
        set(value) {
            if (field == value) return
            field = value
            if (value == null) played.remove(surface)
            step = if (value != null && played[surface] == value) value.frames.size * value.loops else 0
            view.invalidate()
            schedule()
        }

    var running = false
        set(value) {
            field = value
            schedule()
        }

    private var step = 0

    private val tick = Runnable {
        val now = look ?: return@Runnable
        step++
        if (T3AssistantLooks.finished(step, now.frames.size, now.loops)) played[surface] = now
        view.invalidate()
        schedule()
    }

    fun frame(): AssistantFace? {
        val now = look ?: return null
        val at = if (animationsOn(view)) T3AssistantLooks.frameAt(step, now.frames.size, now.loops) else 0
        return now.frames[at]
    }

    fun schedule() {
        view.removeCallbacks(tick)
        val now = look ?: return
        if (!running || !view.isAttachedToWindow || T3AssistantLooks.finished(step, now.frames.size, now.loops) || !animationsOn(view)) return
        view.postDelayed(tick, now.ms)
    }

    fun stop() {
        view.removeCallbacks(tick)
    }

    private companion object {
        val played = HashMap<String, AssistantLook>()
    }
}
