package app.olauncher.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.BuildConfig
import app.olauncher.data.Prefs
import app.olauncher.helper.DefensiveCheck
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.LockdownSystem
import app.olauncher.helper.NotificationHistory
import app.olauncher.helper.TextMessages
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object AssistantSync {

    private const val PREFS = "assistant_sync"
    private val READS = listOf("texts")

    private fun store(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val main by lazy { Handler(Looper.getMainLooper()) }

    var onApplied: (() -> Unit)? = null

    @Volatile var restylePending = false

    fun restyle() {
        restylePending = true
    }

    fun lockState(context: Context, prefs: Prefs = Prefs(context)): AssistantRules.LockState {
        val on = Lockdown.isOn(context, prefs)
        val timedEnd = if (on) Lockdown.timedEnd(context, prefs) else null
        val why = Lockdown.why(context, prefs)?.name
        val key = AssistantRules.lockKey(on, prefs.lockdownOnSince, why, timedEnd != null, prefs.lockdownBreakStart, prefs.lockdownChallenge,
            listOf(prefs.lockdownSchedules, prefs.lockdownTriggers, prefs.lockdownBreaks, prefs.lockdownPlaces.sorted().joinToString(",")))
        val s = store(context)
        val stamp = AssistantRules.nextStamp(key, s.getString("lockKey", null), s.getLong("lockStamp", 0L), System.currentTimeMillis())
        if (stamp != s.getLong("lockStamp", 0L)) s.edit().putString("lockKey", key).putLong("lockStamp", stamp).apply()
        return AssistantRules.LockState(
            on = on,
            open = Lockdown.isOpen(context, prefs),
            timedEnd = timedEnd,
            stamp = stamp.toString(),
            changingApps = Lockdown.isLocked(context, Lockdown.Lock.APP_CHANGES, prefs),
            hiddenApps = Lockdown.isLocked(context, Lockdown.Lock.HIDDEN_APPS, prefs),
            held = held(context, prefs),
        )
    }

    fun held(context: Context, prefs: Prefs = Prefs(context)): Boolean =
        Lockdown.isOn(context, prefs) || app.olauncher.helper.AppLocks.active(context, prefs).isNotEmpty() || app.olauncher.t3.T3Lock.current(context) != null

    fun lockStamp(context: Context, prefs: Prefs = Prefs(context)): Long = lockState(context, prefs).stamp.toLong()

    fun ignored(context: Context, id: String) = note(context, "ignored", id)

    fun refusedHeld(context: Context, id: String) = note(context, "refusedHeld", id)

    private fun note(context: Context, list: String, id: String) {
        val s = store(context)
        val pending = AssistantRules.ran(s.getString(list, null)) + (id to System.currentTimeMillis())
        s.edit().putString(list, AssistantRules.writeRan(pending)).apply()
    }

    internal fun runOne(context: Context, prefs: Prefs, command: AssistantRules.Command, on: Boolean, now: Long): JSONObject {
        if (!on) return AssistantRules.result(false, now, AssistantRules.Code.OFF, AssistantRules.Messages.OFF)
        if (AssistantRules.expired(command, now)) return AssistantRules.result(false, now, AssistantRules.Code.EXPIRED, AssistantRules.Messages.EXPIRED)
        val op = AssistantOps.all[command.op]
            ?: return AssistantRules.result(false, now, AssistantRules.Code.OLD_BUILD, AssistantRules.Messages.OLD_BUILD)
        return try {
            val c = Ctx(context, prefs, command.args, command.id)
            AssistantRules.check(lockState(context, prefs), op.guard(c))
            op.current?.let { current ->
                if (AssistantRules.conflicts(command, current(c))) AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
            }
            val applied = op.apply(c)
            AssistantRules.result(true, now, before = applied.before, after = applied.after, tombstone = applied.tombstone)
        } catch (r: AssistantRules.Refused) {
            AssistantRules.result(false, now, r.code, r.message, extra = r.extra)
        } catch (e: Exception) {
            android.util.Log.w("AssistantSync", command.op, e)
            AssistantRules.result(false, now, AssistantRules.Code.FAILED, AssistantRules.Messages.FAILED)
        }
    }

    private fun pending(s: android.content.SharedPreferences): Map<String, String> = runCatching {
        val o = JSONObject(s.getString("pending", null) ?: return emptyMap())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    private fun writePending(s: android.content.SharedPreferences, pending: Map<String, String>) =
        s.edit().putString("pending", JSONObject(pending as Map<*, *>).toString()).apply()

    private class Ran(val ran: Set<String>, val touched: Set<String>)

    private fun runAll(context: Context, commands: List<AssistantRules.Command>, changesApp: Boolean): Ran {
        val s = store(context)
        val now = System.currentTimeMillis()
        val ran = AssistantRules.prune(AssistantRules.ran(s.getString("ran", null)), now).toMutableMap()
        val waiting = pending(s).toMutableMap()
        val prefs = Prefs(context)
        val on = LockdownSync.assistantOn(context)
        val touched = mutableSetOf<String>()
        commands.forEach { command ->
            if (command.id in ran) return@forEach
            ran[command.id] = now
            s.edit().putString("ran", AssistantRules.writeRan(ran)).apply()
            if (AssistantRules.tooOld(command, now)) return@forEach
            val result = runOne(context, prefs, command, on, now)
            if (result.optBoolean("ok")) touched += AssistantState.touched(command.op, command.args)
            waiting[command.id] = result.toString()
            writePending(s, waiting)
        }
        if (changesApp && touched.isNotEmpty()) {
            runCatching { LockdownSystem.sync(context) }
            runCatching { LockdownSync.push(context) }
            runCatching { onApplied?.invoke() }
            runCatching { LockdownSync.onPulled?.invoke() }
        }
        return Ran(ran.keys, touched)
    }

    private val lock = Any()

    fun sync(context: Context, base: String) {
        synchronized(lock) { syncLocked(context, base) }
    }

    private fun syncLocked(context: Context, base: String) {
        val app = context.applicationContext
        if (!LockdownSync.linked(app)) return
        val s = store(app)
        val now = System.currentTimeMillis()
        val text = runCatching { LockdownSync.request(app, "GET", "$base/assistant/commands.json", null) }.getOrNull()
        val commands = AssistantRules.commands(text?.let { runCatching { JSONObject(it) }.getOrNull() })
        commands.filter { it.op == DefensiveOps.ANSWER }.forEach { DefensiveCheck.refresh(app, base, it.args.optString("id")) }
        var ran: Set<String> = emptySet()
        var touched: Set<String> = emptySet()
        val (direct, queued) = commands.partition { AssistantOps.all[it.op]?.offMain == true }
        if (direct.isNotEmpty()) {
            val out = runCatching { runAll(app, direct, false) }.getOrNull()
            ran = out?.ran ?: AssistantRules.ran(s.getString("ran", null)).keys
            touched = out?.touched.orEmpty()
        }
        if (queued.isNotEmpty()) {
            val latch = CountDownLatch(1)
            var out: Ran? = null
            main.post {
                try {
                    out = runCatching { runAll(app, queued, true) }.getOrNull()
                } finally {
                    latch.countDown()
                }
            }
            if (!latch.await(60, TimeUnit.SECONDS)) return
            ran = out?.ran ?: AssistantRules.ran(s.getString("ran", null)).keys
            touched = touched + out?.touched.orEmpty()
        }
        val waiting = pending(s)
        val results = JSONObject()
        waiting.forEach { (id, r) -> runCatching { results.put(id, JSONObject(r)) } }
        val ignored = AssistantRules.ran(s.getString("ignored", null))
        ignored.keys.forEach { id -> results.put(id, AssistantRules.result(false, now, AssistantRules.Code.OFF, AssistantRules.Messages.OFF)) }
        val refused = AssistantRules.ran(s.getString("refusedHeld", null))
        refused.keys.forEach { id -> results.put(id, AssistantRules.result(false, now, AssistantRules.Code.LOCKDOWN, AssistantRules.Messages.HELD)) }
        val written = AssistantRules.ran(s.getString("results", null))
        val old = AssistantRules.oldResults(written, now)
        old.forEach { results.put(it, JSONObject.NULL) }
        val sent = results.length() == 0 ||
            runCatching { LockdownSync.request(app, "PATCH", "$base/assistant/results.json", results.toString()) }.isSuccess
        if (sent && results.length() > 0) {
            val kept = written - old + results.keys().asSequence().filter { !results.isNull(it) }.associateWith { now }
            writePending(s, AssistantRules.unanswered(pending(s), true, waiting.keys))
            s.edit().putString("results", AssistantRules.writeRan(kept))
                .putString("refusedHeld", AssistantRules.writeRan(AssistantRules.ran(s.getString("refusedHeld", null)) - refused.keys))
                .putString("ignored", AssistantRules.writeRan(AssistantRules.ran(s.getString("ignored", null)) - ignored.keys)).apply()
        }
        val remove = AssistantRules.removable(commands, ran, sent)
        if (remove.isNotEmpty()) {
            val body = JSONObject().apply { remove.forEach { put(it, JSONObject.NULL) } }
            runCatching { LockdownSync.request(app, "PATCH", "$base/assistant/commands.json", body.toString()) }
        }
        Tombstones.prune(app, now)
        publish(app, base, now, touched)
        runCatching { NotificationHistory.share(app) }
        runCatching { TextMessages.sweep(app) }
    }

    fun schema(context: Context): JSONObject = JSONObject()
        .put("version", BuildConfig.VERSION_CODE)
        .put("versionName", BuildConfig.VERSION_NAME)
        .put("ops", JSONArray(AssistantOps.names))
        .put("reads", JSONArray(READS))
        .put("settings", AssistantSettings.export(context))

    private var builtAt: MutableMap<String, Long>? = null

    private fun schemaDigest(context: Context): String = AssistantRules.hash(
        listOf(BuildConfig.VERSION_CODE, READS, java.util.Locale.getDefault().toLanguageTag(), AssistantSettings.values(context).toString()).joinToString("|"))

    private fun publish(context: Context, base: String, now: Long, touched: Set<String>) {
        val s = store(context)
        runCatching {
            val digest = schemaDigest(context)
            if (s.getString("schemaDigest", null) != digest) {
                val schema = schema(context)
                val hash = AssistantRules.hashOf(schema)
                val ok = s.getString("schemaHash", null) == hash ||
                    runCatching { LockdownSync.request(context, "PUT", "$base/assistant/schema.json", schema.put("at", now).put("hash", hash).toString()) }.isSuccess
                if (ok) s.edit().putString("schemaHash", hash).putString("schemaDigest", digest).apply()
            }
        }
        val built = builtAt ?: AssistantRules.ran(s.getString("stateBuilt", null)).toMutableMap().also { builtAt = it }
        val hashes = s.getString("stateHashes", null).let { t -> runCatching { JSONObject(t ?: "{}") }.getOrDefault(JSONObject()) }
        val body = JSONObject()
        val newHashes = mutableMapOf<String, String?>()
        if (hashes.has(AssistantState.SETTINGS)) {
            body.put(AssistantState.SETTINGS, JSONObject.NULL)
            newHashes[AssistantState.SETTINGS] = null
        }
        AssistantState.areas.forEach { area ->
            if (!AssistantRules.due(built[area.name] ?: 0L, now, area.every, area.name in touched)) return@forEach
            val json = runCatching { area.build(context) }.getOrNull() ?: return@forEach
            built[area.name] = now
            val hash = AssistantRules.hashOf(json)
            if (hashes.optString(area.name) == hash) return@forEach
            body.put(area.name, json.put("at", now).put("hash", hash))
            newHashes[area.name] = hash
        }
        if (body.length() == 0) return
        if (runCatching { LockdownSync.request(context, "PATCH", "$base/assistant/state.json", body.toString()) }.isSuccess) {
            newHashes.forEach { (k, v) -> if (v == null) hashes.remove(k) else hashes.put(k, v) }
            s.edit().putString("stateHashes", hashes.toString()).putString("stateBuilt", AssistantRules.writeRan(built)).apply()
        }
    }
}
