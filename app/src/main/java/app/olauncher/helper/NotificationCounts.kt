package app.olauncher.helper

import android.app.Notification
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification

object NotificationCounts {

    class Note(val pkg: String, val user: String, val clearable: Boolean, val ongoing: Boolean, val summary: Boolean)

    fun count(notes: List<Note>): Map<Pair<String, String>, Int> =
        notes.filter { it.clearable && !it.ongoing && !it.summary }.groupingBy { it.pkg to it.user }.eachCount()

    fun text(count: Int): String? = when {
        count <= 0 -> null
        count > 9 -> "9+"
        else -> count.toString()
    }

    @Volatile private var counts: Map<Pair<String, String>, Int> = emptyMap()
    @Volatile var source: (() -> Array<StatusBarNotification>?)? = null
        set(value) {
            field = value
            if (listener != null) changed()
        }
    @Volatile private var listener: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private val read = Runnable { read() }

    val listening get() = listener != null

    fun of(pkg: String, user: String): Int = counts[pkg to user] ?: 0

    fun listen(onChange: (() -> Unit)?) {
        listener = onChange
        main.removeCallbacks(read)
        if (onChange == null) counts = emptyMap() else read()
    }

    fun changed() {
        if (listener == null) return
        main.removeCallbacks(read)
        main.postDelayed(read, 150)
    }

    private fun read() {
        val told = listener ?: return
        val from = source
        worker.execute {
            val now = count(runCatching { from?.invoke() }.getOrNull().orEmpty().map {
                Note(it.packageName, it.user.toString(), it.isClearable, it.isOngoing, it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0)
            })
            main.post {
                if (listener !== told || now == counts) return@post
                counts = now
                told()
            }
        }
    }

    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "home-counts").apply { isDaemon = true } }
}
