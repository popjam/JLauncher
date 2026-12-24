package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

enum class T3UsageFailure { OFFLINE, FAILED }

sealed class T3ResetResult {
    data class Done(val outcome: String, val warning: Boolean) : T3ResetResult()
    data class Failed(val failure: T3Failure) : T3ResetResult()
}

object T3Usage {
    const val FILE = "t3-usage.json"
    private const val STALE_MS = 60_000L
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())

    private val checking = HashSet<String>()
    private val failures = HashMap<String, T3UsageFailure>()
    private var lastAttempt = 0L
    private var memory: T3UsageData? = null
    private var loaded = false

    fun checking(provider: String? = null): Boolean = synchronized(lock) {
        if (provider == null) checking.isNotEmpty() else provider in checking
    }

    fun failure(provider: String? = null): T3UsageFailure? = synchronized(lock) {
        if (provider != null) failures[provider]
        else failures.values.firstOrNull { it == T3UsageFailure.OFFLINE } ?: failures.values.firstOrNull()
    }

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    fun kept(context: Context): T3UsageData? = synchronized(lock) {
        if (!loaded) {
            memory = file(context).takeIf { it.exists() }?.let { f -> runCatching { T3UsageRules.parse(f.readText()) }.getOrNull() }
            loaded = true
        }
        memory
    }

    private fun store(context: Context, data: T3UsageData?) = synchronized(lock) {
        memory = data
        loaded = true
        val f = file(context)
        if (data == null) {
            f.delete()
            return@synchronized
        }
        val tmp = File(f.parentFile, "$FILE.tmp")
        runCatching {
            tmp.writeText(T3UsageRules.toJson(data))
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }

    fun clear(context: Context) = synchronized(lock) {
        store(context, null)
        failures.clear()
        lastAttempt = 0L
    }

    fun refresh(context: Context, force: Boolean, changed: () -> Unit): Boolean {
        val app = context.applicationContext
        val api = T3Api.from(app) ?: return false
        val wanted = synchronized(lock) {
            val now = SystemClock.elapsedRealtime()
            if (checking.isNotEmpty()) return false
            if (!force && lastAttempt != 0L && now - lastAttempt < STALE_MS) return false
            lastAttempt = now
            checking.addAll(T3UsageRules.PROVIDERS)
            T3UsageRules.PROVIDERS
        }
        main.post(changed)
        wanted.forEach { id ->
            thread(name = "t3-usage-$id") {
                val failure = try {
                    val fresh = T3UsageRules.parse(api.usageJson(id, refresh = true))
                    if (fresh != null) synchronized(lock) {
                        val kept = kept(app)
                        val one = fresh.provider(id)
                        val base = kept ?: fresh
                        val next = (if (one == null) base else T3UsageRules.replace(base, one) ?: base).copy(main = fresh.main)
                        store(app, next)
                    }
                    if (fresh == null) T3UsageFailure.FAILED else null
                } catch (e: T3Failure) {
                    if (e.unauthorized) {
                        T3Store(app).signOut()
                        null
                    } else if (e.status == 0 || e.status == 503) T3UsageFailure.OFFLINE else T3UsageFailure.FAILED
                }
                synchronized(lock) {
                    checking.remove(id)
                    if (failure == null) failures.remove(id) else failures[id] = failure
                }
                main.post(changed)
            }
        }
        return true
    }

    fun take(context: Context, json: String): Boolean {
        val fresh = T3UsageRules.parse(json) ?: return false
        return synchronized(lock) {
            val before = kept(context)
            val next = T3UsageRules.mergeNewer(before, fresh)
            if (next != before) store(context, next)
            next != before
        }
    }

    fun reset(context: Context, provider: String, creditId: String?): T3ResetResult {
        val app = context.applicationContext
        val api = T3Api.from(app) ?: return T3ResetResult.Failed(T3Failure(401, "Not signed in"))
        return try {
            val root = JSONObject(api.usageReset(provider, creditId))
            root.optJSONObject("provider")?.let(T3UsageRules::provider)?.let { fresh ->
                synchronized(lock) { T3UsageRules.replace(kept(app), fresh)?.let { store(app, it) } }
            }
            T3ResetResult.Done(root.optString("outcome"), root.has("warning") && !root.isNull("warning"))
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Store(app).signOut()
            T3ResetResult.Failed(e)
        } catch (e: Exception) {
            T3ResetResult.Failed(T3Failure(0, e.message ?: "Reset failed"))
        }
    }
}
