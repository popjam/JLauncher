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
    private val SHARED_INBOX = listOf("rules.", "quiet.", "quiz.", "snooze", "summary", "watchdog.", "desktop", "machineNames.", "t3Lock.")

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

    fun ready(context: Context): Boolean = parsed?.first == T3Store(context.applicationContext).serverSettingsJson && parsed != null

    fun warm(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        worker.execute {
            kept(app)
            main.post(done)
        }
    }

    fun own(computers: List<T3OwnComputer>): List<T3OwnComputer> {
        val puts = pending.filterIsInstance<T3SettingEdit.Put>().filter { '@' in it.id }
        if (puts.isEmpty()) return computers
        return computers.map { c ->
            val mine = puts.filter { it.id.substringAfter('@') == c.environmentId }.associate { it.id.substringBefore('@') to it.value }
            if (mine.isEmpty()) c else c.copy(values = c.values + mine)
        }
    }

    fun refresh(context: Context): T3ServerSettings? {
        val app = context.applicationContext
        val api = T3Api.from(app) ?: return null
        val before = synchronized(lock) { version }
        return try {
            val json = api.settingsJson()
            val fresh = T3ServerSettingsRules.parse(json) ?: return null
            synchronized(lock) {
                if (version != before) return kept(app)
                val store = T3Store(app)
                store.serverSettingsJson = json
                parsed = store.serverSettingsJson to fresh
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

    fun edit(context: Context, edit: T3SettingEdit, done: (T3Failure?) -> Unit) = edit(context, listOf(edit), done)

    fun edit(context: Context, edits: List<T3SettingEdit>, done: (T3Failure?) -> Unit) {
        val app = context.applicationContext
        pending.addAll(edits)
        worker.execute {
            val failure = send(app, edits)
            synchronized(pending) { edits.forEach { edit -> pending.indexOfFirst { it === edit }.takeIf { it >= 0 }?.let { pending.removeAt(it) } } }
            main.post { done(failure) }
        }
    }

    private fun send(app: Context, edits: List<T3SettingEdit>): T3Failure? {
        val api = T3Api.from(app) ?: return T3Failure(0, "")
        val store = T3Store(app)
        if (edits.any { it.buildsOnLatest } && System.currentTimeMillis() - store.serverSettingsAt !in 0 until LIST_FRESH_MS) {
            refresh(app) ?: return T3Failure(0, "")
        }
        synchronized(lock) { version++ }
        return try {
            val json = api.patchSettings(edits.associate { it.id to T3SettingEdits.apply(it, kept(app)?.get(it.id)) })
            synchronized(lock) {
                version++
                T3ServerSettingsRules.parse(json)?.let {
                    store.serverSettingsJson = json
                    parsed = store.serverSettingsJson to it
                }
            }
            if (edits.any { it.id.startsWith("assistant.") }) T3AssistantStore.refresh(app)
            if (edits.any { edit -> SHARED_INBOX.any { edit.id.startsWith(it) } }) runCatching { store.inboxSettingsJson = api.inboxSettingsJson() }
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
