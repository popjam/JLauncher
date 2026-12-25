package app.olauncher.helper

import android.os.Handler
import android.os.Looper

object PendingDelete {

    private val waiting = HashMap<String, Runnable>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun has(id: String): Boolean = id in waiting

    fun start(id: String, afterMs: Long, delete: () -> Unit) {
        cancel(id)
        val run = Runnable {
            waiting.remove(id)
            delete()
        }
        waiting[id] = run
        main.postDelayed(run, afterMs)
    }

    fun cancel(id: String): Boolean = waiting.remove(id)?.let { main.removeCallbacks(it); true } ?: false
}
