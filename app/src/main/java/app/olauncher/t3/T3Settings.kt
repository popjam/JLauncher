package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

object T3Settings {

    private const val STALE_MS = 10 * 60_000L
    private const val RETRY_MS = 60_000L
    private const val LIST_FRESH_MS = 5_000L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val lock = Any()
    private val pending = CopyOnWriteArrayList<T3SettingEdit>()
    private var version = 0
    @Volatile private var triedAt = 0L

    @Volatile private var parsed: Pair<String?, T3ServerSettings?>? = null

    fun kept(context: Context): T3ServerSettings? {
        val json = T3Store(context.applicationContext).serverSettingsJson
        parsed?.let { (j, s) -> if (j == json) return s }
        return T3ServerSettingsRules.parse(json).also { parsed = json to it }
    }

    fun shown(context: Context): T3ServerSettings? = kept(context)?.let { T3SettingEdits.overlay(it, pending.toList()) }

    fun refresh(context: Context): T3ServerSettings? {
        val app = context.applicationContext
        val api = T3Api.from(app) ?: return null
        val before = synchronized(lock) { version }
        return try {
            val json = api.settingsJson()
            val fresh = T3ServerSettingsRules.parse(json) ?: return null
            synchronized(lock) {
                if (version != before) return kept(app)
                T3Store(app).serverSettingsJson = json
            }
            fresh
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            null
        }
    }

    fun stale(context: Context): Boolean {
        val now = System.currentTimeMillis()
        if (now - T3Store(context.applicationContext).serverSettingsAt in 0 until STALE_MS || now - triedAt in 0 until RETRY_MS) return false
        triedAt = now
        return true
    }

    fun edit(context: Context, edit: T3SettingEdit, done: (T3Failure?) -> Unit) {
        val app = context.applicationContext
        pending += edit
        worker.execute {
            val failure = send(app, edit)
            synchronized(pending) { pending.indexOfFirst { it === edit }.takeIf { it >= 0 }?.let { pending.removeAt(it) } }
            main.post { done(failure) }
        }
    }

    private fun send(app: Context, edit: T3SettingEdit): T3Failure? {
        val api = T3Api.from(app) ?: return T3Failure(0, "")
        val store = T3Store(app)
        if (edit.buildsOnLatest && System.currentTimeMillis() - store.serverSettingsAt !in 0 until LIST_FRESH_MS) {
            refresh(app) ?: return T3Failure(0, "")
        }
        synchronized(lock) { version++ }
        return try {
            val json = api.patchSettings(mapOf(edit.id to T3SettingEdits.apply(edit, kept(app)?.get(edit.id))))
            synchronized(lock) {
                version++
                if (T3ServerSettingsRules.parse(json) != null) store.serverSettingsJson = json
            }
            if (edit.id.startsWith("assistant.")) T3AssistantStore.refresh(app)
            null
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            e
        }
    }

    fun forget() {
        pending.clear()
        parsed = null
        synchronized(lock) { version++ }
    }
}
