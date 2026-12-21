package app.olauncher.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.BuildConfig
import app.olauncher.data.Prefs
import app.olauncher.helper.Challenge
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.LockdownSystem
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object AssistantSync {

    private const val PREFS = "assistant_sync"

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
            never = Lockdown.challenge(prefs).type == Challenge.Type.NEVER,
            stamp = stamp.toString(),
            changingApps = Lockdown.isLocked(context, Lockdown.Lock.APP_CHANGES, prefs),
            hiddenApps = Lockdown.isLocked(context, Lockdown.Lock.HIDDEN_APPS, prefs),
        )
    }

    fun lockStamp(context: Context, prefs: Prefs = Prefs(context)): Long = lockState(context, prefs).stamp.toLong()

    fun ignored(context: Context, id: String) {
        val s = store(context)
        val pending = AssistantRules.ran(s.getString("ignored", null)) + (id to System.currentTimeMillis())
        s.edit().putString("ignored", AssistantRules.writeRan(pending)).apply()
    }

    internal fun runOne(context: Context, prefs: Prefs, command: AssistantRules.Command, on: Boolean, now: Long): JSONObject {
        if (!on) return AssistantRules.result(false, now, AssistantRules.Code.OFF, AssistantRules.Messages.OFF)
        val op = AssistantOps.all[command.op]
            ?: return AssistantRules.result(false, now, AssistantRules.Code.OLD_BUILD, AssistantRules.Messages.OLD_BUILD)
        return try {
            val c = Ctx(context, prefs, command.args, command.id)
            AssistantRules.check(lockState(context, prefs), op.guard(c), command.unlocked, now)
            op.current?.let { current ->
                if (AssistantRules.conflicts(command, current(c))) AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
            }
            val applied = op.apply(c)
            AssistantRules.result(true, now, before = applied.before, after = applied.after, tombstone = applied.tombstone)
        } catch (r: AssistantRules.Refused) {
            AssistantRules.result(false, now, r.code, r.message, extra = r.extra)
        } catch (e: Exception) {
            AssistantRules.result(false, now, AssistantRules.Code.FAILED, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun runAll(context: Context, commands: List<AssistantRules.Command>): Map<String, JSONObject> {
        val s = store(context)
        val now = System.currentTimeMillis()
        val ran = AssistantRules.prune(AssistantRules.ran(s.getString("ran", null)), now).toMutableMap()
        val prefs = Prefs(context)
        val on = LockdownSync.assistantOn(context)
        val results = linkedMapOf<String, JSONObject>()
        var changed = false
        commands.forEach { command ->
            if (command.id in ran) return@forEach
            ran[command.id] = now
            s.edit().putString("ran", AssistantRules.writeRan(ran)).apply()
            if (AssistantRules.tooOld(command, now)) return@forEach
            val result = runOne(context, prefs, command, on, now)
            if (result.optBoolean("ok")) changed = true
            results[command.id] = result
        }
        if (changed) {
            runCatching { LockdownSystem.sync(context) }
            runCatching { LockdownSync.push(context) }
            runCatching { onApplied?.invoke() }
            runCatching { LockdownSync.onPulled?.invoke() }
        }
        return results
    }

    fun sync(context: Context, base: String) {
        val app = context.applicationContext
        if (!LockdownSync.linked(app)) return
        val s = store(app)
        val now = System.currentTimeMillis()
        val text = runCatching { LockdownSync.request(app, "GET", "$base/assistant/commands.json", null) }.getOrNull()
        val commands = AssistantRules.commands(text?.let { runCatching { JSONObject(it) }.getOrNull() })
        val results = JSONObject()
        var applied = false
        if (commands.isNotEmpty()) {
            val latch = CountDownLatch(1)
            var out: Map<String, JSONObject> = emptyMap()
            main.post {
                out = runCatching { runAll(app, commands) }.getOrDefault(emptyMap())
                latch.countDown()
            }
            if (!latch.await(60, TimeUnit.SECONDS)) return
            out.forEach { (id, r) -> results.put(id, r) }
            applied = out.values.any { it.optBoolean("ok") }
        }
        val ignored = AssistantRules.ran(s.getString("ignored", null))
        ignored.keys.forEach { id -> results.put(id, AssistantRules.result(false, now, AssistantRules.Code.OFF, AssistantRules.Messages.OFF)) }
        val written = AssistantRules.ran(s.getString("results", null))
        val old = AssistantRules.oldResults(written, now)
        old.forEach { results.put(it, JSONObject.NULL) }
        if (results.length() > 0) {
            val ok = runCatching { LockdownSync.request(app, "PATCH", "$base/assistant/results.json", results.toString()) }.isSuccess
            if (ok) {
                val kept = written - old + results.keys().asSequence().filter { !results.isNull(it) }.associateWith { now }
                s.edit().putString("results", AssistantRules.writeRan(kept)).remove("ignored").apply()
            }
        }
        if (commands.isNotEmpty()) {
            val remove = JSONObject().apply { commands.forEach { put(it.pushId, JSONObject.NULL) } }
            runCatching { LockdownSync.request(app, "PATCH", "$base/assistant/commands.json", remove.toString()) }
        }
        Tombstones.prune(app, now)
        publish(app, base, now, applied)
    }

    fun schema(context: Context): JSONObject = JSONObject()
        .put("version", BuildConfig.VERSION_CODE)
        .put("versionName", BuildConfig.VERSION_NAME)
        .put("ops", JSONArray(AssistantOps.names))
        .put("settings", AssistantSettings.export(context))

    private fun publish(context: Context, base: String, now: Long, force: Boolean) {
        val s = store(context)
        runCatching {
            val schema = schema(context)
            val hash = AssistantRules.hashOf(schema)
            if (s.getString("schemaHash", null) != hash &&
                runCatching { LockdownSync.request(context, "PUT", "$base/assistant/schema.json", schema.put("at", now).put("hash", hash).toString()) }.isSuccess)
                s.edit().putString("schemaHash", hash).apply()
        }
        val built = AssistantRules.ran(s.getString("stateBuilt", null)).toMutableMap()
        val hashes = s.getString("stateHashes", null).let { t -> runCatching { JSONObject(t ?: "{}") }.getOrDefault(JSONObject()) }
        val body = JSONObject()
        val newHashes = mutableMapOf<String, String>()
        AssistantState.areas.forEach { area ->
            if (!AssistantRules.due(built[area.name] ?: 0L, now, area.every, force && area.name != AssistantState.TAMA)) return@forEach
            val json = runCatching { area.build(context) }.getOrNull() ?: return@forEach
            built[area.name] = now
            val hash = AssistantRules.hashOf(json)
            if (hashes.optString(area.name) == hash) return@forEach
            body.put(area.name, json.put("at", now).put("hash", hash))
            newHashes[area.name] = hash
        }
        s.edit().putString("stateBuilt", AssistantRules.writeRan(built)).apply()
        if (body.length() == 0) return
        if (runCatching { LockdownSync.request(context, "PATCH", "$base/assistant/state.json", body.toString()) }.isSuccess) {
            newHashes.forEach { (k, v) -> hashes.put(k, v) }
            s.edit().putString("stateHashes", hashes.toString()).apply()
        }
    }
}
