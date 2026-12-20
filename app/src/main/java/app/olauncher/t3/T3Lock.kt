package app.olauncher.t3

import android.content.Context
import android.os.SystemClock
import app.olauncher.data.Prefs
import app.olauncher.helper.AppLocks
import app.olauncher.helper.Limits
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSystem
import org.json.JSONArray
import org.json.JSONObject

object T3Lock {

    const val FAMILY = "com.t3tools.t3code"
    const val MAC_BUNDLE = "com.t3tools.t3mod"
    const val GRACE_MS = 60_000L

    enum class Notify(val wire: String) {
        NORMAL("normal"), SILENT("silent"), HOLD("hold"), URGENT("urgent"), BY_TYPE("byType");
        companion object { fun of(w: String?) = entries.firstOrNull { it.wire == w } ?: URGENT }
    }

    enum class KindRule(val wire: String) {
        NORMAL("normal"), SILENT("silent"), HOLD("hold");
        companion object { fun of(w: String?, fallback: KindRule) = entries.firstOrNull { it.wire == w } ?: fallback }
    }

    data class Settings(
        val quickSheet: Boolean = true,
        val paReplies: Boolean = true,
        val browser: Boolean = true,
        val raycast: Boolean = true,
        val notifications: Notify = Notify.URGENT,
        val finished: KindRule = KindRule.HOLD,
        val questions: KindRule = KindRule.HOLD,
        val approvals: KindRule = KindRule.NORMAL,
    ) {
        fun json(): JSONObject = JSONObject()
            .put("quickSheet", quickSheet).put("paReplies", paReplies).put("browser", browser).put("raycast", raycast)
            .put("notifications", notifications.wire)
            .put("byType", JSONObject().put("finished", finished.wire).put("questions", questions.wire).put("approvals", approvals.wire))

        companion object {
            fun of(o: JSONObject?): Settings {
                if (o == null) return Settings()
                val by = o.optJSONObject("byType")
                return Settings(
                    o.optBoolean("quickSheet", true), o.optBoolean("paReplies", true), o.optBoolean("browser", true), o.optBoolean("raycast", true),
                    Notify.of(o.optString("notifications").ifBlank { null }),
                    KindRule.of(by?.optString("finished"), KindRule.HOLD),
                    KindRule.of(by?.optString("questions"), KindRule.HOLD),
                    KindRule.of(by?.optString("approvals"), KindRule.NORMAL),
                )
            }
        }
    }

    data class State(val until: Long?, val byLockdown: Boolean, val settings: Settings, val startedAt: Long)

    data class Snap(val startedAt: Long, val settings: Settings, val end: Long?) {
        fun json(): JSONObject = JSONObject().put("startedAt", startedAt).put("settings", settings.json()).put("end", end ?: JSONObject.NULL)

        companion object {
            fun of(text: String?): Snap? = runCatching {
                val o = JSONObject(text ?: return null)
                Snap(o.getLong("startedAt"), Settings.of(o.optJSONObject("settings")), if (o.isNull("end")) null else o.getLong("end"))
            }.getOrNull()
        }
    }

    fun resolve(appUntil: Long?, lockdown: Boolean, lockdownUntil: Long?, current: Settings, prev: Snap?, now: Long): Pair<State?, Snap?> {
        val app = appUntil?.takeIf { it > now }
        if (app == null && !lockdown) return null to null
        val until = when {
            !lockdown -> app
            app == null -> lockdownUntil
            lockdownUntil == null -> app
            else -> maxOf(app, lockdownUntil)
        }
        val end = if (lockdown && lockdownUntil == null) null else until
        val goesOn = prev != null && (prev.end == null || prev.end > now)
        val snap = if (goesOn) prev!!.copy(end = end) else Snap(now, current, end)
        return State(until, lockdown, snap.settings, snap.startedAt) to snap
    }

    enum class Surface { INBOX, OLD_MAIL, NEW_UPDATE, QUIZ, REPLY, APPROVAL, QUEUE, ADDED, QUICK_SHEET, UPDATES, STATS, SETTINGS }

    fun locks(state: State?, surface: Surface, pa: Boolean = false): Boolean {
        if (state == null) return false
        return when (surface) {
            Surface.UPDATES, Surface.STATS, Surface.SETTINGS -> false
            Surface.QUICK_SHEET -> state.settings.quickSheet
            Surface.QUIZ, Surface.REPLY, Surface.APPROVAL -> !pa || state.settings.paReplies
            else -> true
        }
    }

    fun graceEnd(seenAt: Long): Long = seenAt + GRACE_MS

    fun agentsWorking(runningTotal: Int?, offline: Boolean): Int? = runningTotal?.takeIf { it > 0 && !offline }

    fun hostPort(address: String?): String? {
        var text = address?.trim()?.lowercase() ?: return null
        if (text.isEmpty() || ' ' in text) return null
        text = text.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@')
        val colon = text.lastIndexOf(':')
        if (colon <= 0 || text.endsWith(']')) return null
        val port = text.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val host = text.substring(0, colon).trimEnd('.')
        if (host.isEmpty()) return null
        return "$host:$port"
    }

    fun blocksAddress(address: String?, hosts: Collection<String>): Boolean {
        val hp = hostPort(address) ?: return false
        return hosts.any { hostPort(it) == hp }
    }

    fun applyLockCommand(locks: Map<String, AppLocks.Lock>, at: Long, ms: Long, now: AppLocks.Now): Map<String, AppLocks.Lock> {
        val current = AppLocks.familyUntil(AppLocks.live(locks, now), FAMILY) ?: 0L
        val target = maxOf(current, at) + ms
        val total = target - now.wall
        if (ms <= 0L || total <= 0L) return locks
        return locks + (FAMILY to AppLocks.Lock(now.wall + total, now.elapsed + total, now.boot))
    }

    fun mergedSettings(server: JSONObject?, local: Settings?): Settings = when {
        server != null -> Settings.of(server)
        local != null -> local
        else -> Settings()
    }

    private const val PREFS = "t3_lock"
    private const val SNAP = "snap"
    private const val LOCAL = "settings"
    private const val DIRTY = "dirty"
    private const val HOSTS = "hosts"
    private const val TTL_MS = 2_000L

    private fun store(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile private var cache: Pair<Long, State?>? = null

    fun invalidate() {
        cache = null
    }

    fun current(context: Context): State? {
        val now = System.currentTimeMillis()
        cache?.let { (at, state) ->
            val fresh = SystemClock.elapsedRealtime() - at < TTL_MS
            if (fresh && (state?.until == null || state.until > now)) return state
        }
        val state = runCatching { compute(context, now) }.getOrNull()
        cache = SystemClock.elapsedRealtime() to state
        return state
    }

    private fun compute(context: Context, now: Long): State? {
        val prefs = Prefs(context)
        val appUntil = AppLocks.until(context, FAMILY, prefs)
        val active = Lockdown.isActive(context, prefs)
        val lockdown = (active && Limits.anyOf(prefs.lockdownBlockedApps, FAMILY)) ||
            (!active && Lockdown.hardActive(context, prefs) && Limits.anyOf(prefs.lockdownHardApps, FAMILY))
        val lockdownUntil = if (lockdown) Lockdown.activeUntil(context, prefs) else null
        val s = store(context)
        val prevText = s.getString(SNAP, null)
        val (state, snap) = resolve(appUntil, lockdown, lockdownUntil, settings(context), Snap.of(prevText), now)
        val nextText = snap?.json()?.toString()
        if (nextText != prevText) s.edit().putString(SNAP, nextText).apply()
        if ((prevText == null) != (nextText == null)) runCatching { app.olauncher.ui.DataLists.changed() }
        return state
    }

    fun settings(context: Context): Settings {
        val server = runCatching {
            JSONObject(T3Store(context).inboxSettingsJson ?: return@runCatching null).optJSONObject("settings")?.optJSONObject("t3Lock")
        }.getOrNull()
        val s = store(context)
        val local = s.getString(LOCAL, null)?.let { runCatching { Settings.of(JSONObject(it)) }.getOrNull() }
        return if (s.getBoolean(DIRTY, false)) local ?: Settings() else mergedSettings(server, local)
    }

    fun setSettings(context: Context, settings: Settings, dirty: Boolean) {
        store(context).edit().putString(LOCAL, settings.json().toString()).putBoolean(DIRTY, dirty).apply()
        invalidate()
    }

    fun settingsDirty(context: Context) = store(context).getBoolean(DIRTY, false)

    fun hosts(context: Context): List<String> = runCatching {
        val a = JSONArray(store(context).getString(HOSTS, "[]"))
        (0 until a.length()).mapNotNull { a.optString(it).takeIf { h -> h.isNotBlank() } }
    }.getOrDefault(emptyList())

    fun setHosts(context: Context, hosts: JSONArray?) {
        store(context).edit().putString(HOSTS, (hosts ?: JSONArray()).toString()).apply()
    }

    fun siteBlock(context: Context, address: String?): State? {
        val state = current(context) ?: return null
        if (!state.settings.browser) return null
        return state.takeIf { blocksAddress(address, hosts(context)) }
    }

    fun lockedFor(context: Context, surface: Surface, pa: Boolean = false): State? =
        current(context)?.takeIf { locks(it, surface, pa) }

    fun publishJson(state: State?): Any = state?.let {
        JSONObject().put("until", it.until ?: JSONObject.NULL).put("byLockdown", it.byLockdown).put("startedAt", it.startedAt)
            .put("settings", it.settings.json())
    } ?: JSONObject.NULL
}

object T3LockSync {

    fun change(context: Context, settings: T3Lock.Settings) {
        val app = context.applicationContext
        T3Lock.setSettings(app, settings, dirty = true)
        val store = T3Store(app)
        store.inboxSettingsJson?.let { kept ->
            runCatching { store.inboxSettingsJson = T3InboxPatch.applied(JSONObject(kept), T3InboxPatch.t3Lock(settings.json())).toString() }
        }
        LockdownSystem.syncLater(app)
        kotlin.concurrent.thread(name = "t3-lock-settings") { push(app) }
    }

    fun push(context: Context) {
        val app = context.applicationContext
        if (!T3Lock.settingsDirty(app)) return
        val api = T3Api.from(app) ?: return
        val settings = T3Lock.settings(app)
        try {
            val reply = api.patchInboxSettings(T3InboxPatch.t3Lock(settings.json()))
            T3Store(app).inboxSettingsJson = reply
            val kept = runCatching { JSONObject(reply).optJSONObject("settings")?.has("t3Lock") }.getOrNull() == true
            if (kept && T3Lock.settings(app) == settings) T3Lock.setSettings(app, settings, dirty = false)
        } catch (_: T3Failure) {
        }
    }
}
