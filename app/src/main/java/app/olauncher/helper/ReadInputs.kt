package app.olauncher.helper

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import java.io.File

internal class ReadInputs {

    private class Input(val was: Any?, val now: () -> Any?)

    private val inputs = LinkedHashMap<String, Input>()
    private var live = false

    val known: Boolean get() = !live && inputs.isNotEmpty()

    fun changed(): Boolean = !known || inputs.values.any { it.now() != it.was }

    private fun add(name: String, now: () -> Any?) {
        if (name !in inputs) inputs[name] = Input(now(), now)
    }

    fun <T> read(block: () -> T): T {
        val before = current.get()
        current.set(this)
        try {
            return block()
        } finally {
            if (before == null) current.remove() else current.set(before)
        }
    }

    private class Watched(context: Context, app: Context? = null) : ContextWrapper(context) {
        private val app: Context = app ?: this

        override fun getApplicationContext(): Context = app
        override fun createConfigurationContext(changes: Configuration): Context = Watched(super.createConfigurationContext(changes), app)
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = WatchedPrefs(name, super.getSharedPreferences(name, mode))
    }

    internal class WatchedPrefs(private val name: String, private val prefs: SharedPreferences) : SharedPreferences by prefs {

        private fun <T> kept(key: String, read: () -> T) = note("$name/$key") { if (prefs.contains(key)) read() else null }

        override fun getAll(): Map<String, *> {
            note("$name/*") { prefs.all.hashCode() }
            return prefs.all
        }

        override fun contains(key: String): Boolean {
            note("$name?$key") { prefs.contains(key) }
            return prefs.contains(key)
        }

        override fun getString(key: String, other: String?): String? {
            kept(key) { prefs.getString(key, null)?.let { it.length to it.hashCode() } }
            return prefs.getString(key, other)
        }

        override fun getStringSet(key: String, other: Set<String>?): Set<String>? {
            kept(key) { prefs.getStringSet(key, null)?.toSet() }
            return prefs.getStringSet(key, other)
        }

        override fun getInt(key: String, other: Int): Int {
            kept(key) { prefs.getInt(key, 0) }
            return prefs.getInt(key, other)
        }

        override fun getLong(key: String, other: Long): Long {
            kept(key) { prefs.getLong(key, 0L) }
            return prefs.getLong(key, other)
        }

        override fun getFloat(key: String, other: Float): Float {
            kept(key) { prefs.getFloat(key, 0f) }
            return prefs.getFloat(key, other)
        }

        override fun getBoolean(key: String, other: Boolean): Boolean {
            kept(key) { prefs.getBoolean(key, false) }
            return prefs.getBoolean(key, other)
        }
    }

    companion object {
        private val current = ThreadLocal<ReadInputs>()

        val noting: Boolean get() = current.get() != null

        fun watching(context: Context): Context = Watched(context)

        fun file(file: File) = note("file:${file.path}") { file.lastModified() to file.length() }

        fun note(name: String, now: () -> Any?) {
            current.get()?.add(name, now)
        }

        fun live() {
            current.get()?.live = true
        }
    }
}
