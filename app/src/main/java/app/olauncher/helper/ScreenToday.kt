package app.olauncher.helper

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.data.MoodStore
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

object ScreenToday {

    private const val FILE = "screen_today"
    private const val DAY = "day"
    private const val MS = "ms"

    private val main = Handler(Looper.getMainLooper())
    private val reading = AtomicBoolean(false)
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners += l }

    fun removeListener(l: () -> Unit) { listeners -= l }

    fun changed() { main.post { listeners.forEach { it() } } }

    fun ms(context: Context): Long {
        val app = context.applicationContext
        val today = LocalDate.now()
        val prefs = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val kept = prefs.getString(DAY, null)?.let { it to prefs.getLong(MS, 0L) }
        val days = MoodStore(app).known()?.days
        val ms = pick(today, days != null, days?.get(today.toString())?.usageMs, kept)
        if (days == null) read(app, ms)
        else if (kept != today.toString() to ms) prefs.edit().putString(DAY, today.toString()).putLong(MS, ms).apply()
        return ms
    }

    internal fun pick(today: LocalDate, read: Boolean, usageMs: Long?, kept: Pair<String, Long>?): Long =
        if (read) usageMs ?: 0L else kept?.takeIf { it.first == today.toString() }?.second ?: 0L

    private fun read(app: Context, shown: Long) {
        if (!reading.compareAndSet(false, true)) return
        thread(name = "screen-today") {
            val ms = try {
                runCatching { MoodStore(app).load().days[LocalDate.now().toString()]?.usageMs ?: 0L }.getOrNull()
            } finally {
                reading.set(false)
            }
            if (ms != null && ms != shown) main.post { listeners.forEach { it() } }
        }
    }
}
