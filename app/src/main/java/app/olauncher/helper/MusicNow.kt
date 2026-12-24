package app.olauncher.helper

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.olauncher.t3.T3AssistantStore
import app.olauncher.ui.AvatarNow

class PlayingRule {

    var playing = false
        private set
    private var stoppedAt: Long? = null

    fun set(now: Long, on: Boolean): Boolean {
        if (on == playing) return false
        playing = on
        stoppedAt = if (on) null else now
        return true
    }

    fun on(now: Long, keepMs: Long): Boolean = playing || stoppedAt.let { it != null && now - it < keepMs }
}

object MusicNow {

    private val rule = PlayingRule()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    private var shown = false
    private var app: Context? = null
    private val look = Runnable { look() }

    fun on(context: Context): Boolean = synchronized(rule) { rule.on(SystemClock.elapsedRealtime(), keepMs(context)) }

    fun set(context: Context, playing: Boolean) {
        val changed = synchronized(rule) { rule.set(SystemClock.elapsedRealtime(), playing) }
        if (!changed) return
        main.post {
            app = context.applicationContext
            look()
        }
    }

    fun addListener(l: () -> Unit) { listeners += l }

    fun removeListener(l: () -> Unit) { listeners -= l }

    private fun keepMs(context: Context): Long = (T3AssistantStore.chat(context)?.moodMusicSeconds ?: 0) * 1000L

    private fun look() {
        val context = app ?: return
        main.removeCallbacks(look)
        val on = on(context)
        if (on && !synchronized(rule) { rule.playing }) main.postDelayed(look, keepMs(context) + 50)
        if (on == shown) return
        shown = on
        listeners.toList().forEach { it() }
        AvatarNow.report(context)
    }
}
