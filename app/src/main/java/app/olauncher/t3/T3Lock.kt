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

    data class State(val until: Long?, val byLockdown: Boolean, val settings: Settings, val startedAt: Long, val held: Boolean = false, val graceMs: Long = 60_000L)

    data class Snap(val startedAt: Long, val settings: Settings, val end: Long?, val endElapsed: Long = -1L, val boot: Int = -1, val graceMs: Long? = null) {
        fun json(): JSONObject = JSONObject().put("startedAt", startedAt).put("settings", settings.json()).put("end", end ?: JSONObject.NULL)
            .put("endElapsed", endElapsed).put("boot", boot).put("graceMs", graceMs ?: JSONObject.NULL)

        fun live(now: AppLocks.Now): Boolean = end == null || AppLocks.msLeft(AppLocks.Lock(end, endElapsed, boot), now) > 0L

        companion object {
            fun of(text: String?): Snap? = runCatching {
                val o = JSONObject(text ?: return null)
                Snap(o.getLong("startedAt"), Settings.of(o.optJSONObject("settings")), if (o.isNull("end")) null else o.getLong("end"),
                    o.optLong("endElapsed", -1L), o.optInt("boot", -1),
                    if (o.isNull("graceMs")) null else o.getLong("graceMs"))
            }.getOrNull()
        }
    }

    fun resolve(appUntil: Long?, lockdown: Boolean, lockdownUntil: Long?, current: () -> Settings, prev: Snap?, now: AppLocks.Now,
                grace: () -> Long = { 60_000L }): Pair<State?, Snap?> {
        val app = appUntil?.takeIf { it > now.wall }
        if (app == null && !lockdown) return null to null
        val until = when {
            !lockdown -> app
            lockdownUntil == null -> null
            app == null -> lockdownUntil
            else -> maxOf(app, lockdownUntil)
        }
        val endElapsed = until?.let { now.elapsed + (it - now.wall) } ?: -1L
        val kept = prev?.takeIf { it.live(now) }
        val graceMs = kept?.graceMs ?: grace()
        val snap = kept?.copy(end = until, endElapsed = endElapsed, boot = now.boot, graceMs = graceMs)
            ?: Snap(now.wall, current().copy(paReplies = false), until, endElapsed, now.boot, graceMs)
        return State(until, lockdown, snap.settings, snap.startedAt, graceMs = graceMs) to snap
    }

    enum class Surface { INBOX, OLD_MAIL, NEW_UPDATE, QUIZ, REPLY, APPROVAL, QUEUE, ADDED, QUICK_SHEET, UPDATES, STATS, SETTINGS, REQUEST }

    fun locks(state: State?, surface: Surface, pa: Boolean = false): Boolean {
        if (state == null) return false
        return when (surface) {
            Surface.UPDATES, Surface.STATS, Surface.SETTINGS -> false
            else -> if (pa) state.settings.paReplies || state.held && heldAssistant(state, surface) else when (surface) {
                Surface.REQUEST -> false
                Surface.QUICK_SHEET -> state.settings.quickSheet
                else -> true
            }
        }
    }

    private fun heldAssistant(state: State, surface: Surface) = when (surface) {
        Surface.QUIZ, Surface.REPLY, Surface.REQUEST -> false
        Surface.QUICK_SHEET -> state.settings.quickSheet
        else -> true
    }

    fun hold(prev: Boolean?, running: Boolean): Boolean = running && (prev ?: true)

    fun assistantLocked(state: State?): Boolean = locks(state, Surface.REPLY, pa = true)

    enum class Sheet { OPEN, ASSISTANT_ONLY, NO_ASSISTANT, LOCKED }

    fun sheet(state: State?, assistantUsable: Boolean): Sheet {
        val others = locks(state, Surface.QUICK_SHEET)
        val assistant = locks(state, Surface.QUICK_SHEET, pa = true)
        return when {
            !others -> if (assistant) Sheet.NO_ASSISTANT else Sheet.OPEN
            !assistant && assistantUsable -> Sheet.ASSISTANT_ONLY
            else -> Sheet.LOCKED
        }
    }

    data class Grace(val startedAt: Long, val endsAt: Long)

    fun grace(prev: Grace?, state: State, wallNow: Long, elapsedNow: Long, graceMs: Long = 60_000L): Grace =
        if (prev != null && prev.startedAt == state.startedAt) prev
        else Grace(state.startedAt, elapsedNow + graceMs - (wallNow - state.startedAt).coerceIn(0L, graceMs))

    fun graceLeft(grace: Grace, elapsedNow: Long): Long = (grace.endsAt - elapsedNow).coerceAtLeast(0L)

    @Volatile var graceWindow: Grace? = null

    fun keptReply(draft: String, text: String): String = if (draft.isBlank()) text else draft.trimEnd() + "\n" + text

    fun agentsWorking(runningTotal: Int?, offline: Boolean): Int? = runningTotal?.takeIf { it > 0 && !offline }

    fun hostPort(address: String?): String? {
        var text = address?.trim()?.lowercase() ?: return null
        text = text.substringBefore(' ')
        var scheme: String? = null
        val sep = text.indexOf("://")
        if (sep >= 0) {
            scheme = text.substring(0, sep)
            text = text.substring(sep + 3)
        }
        val cut = text.indexOfFirst { it in "/?#" }
        if (cut >= 0) text = text.substring(0, cut)
        text = text.substringAfterLast('@')
        val host: String
        val port: String?
        if (text.startsWith("[")) {
            val close = text.indexOf(']')
            if (close < 0) return null
            host = text.substring(0, close + 1)
            val rest = text.substring(close + 1)
            port = when {
                rest.startsWith(":") -> rest.substring(1)
                rest.isEmpty() -> null
                else -> return null
            }
        } else {
            val parts = text.split(':')
            if (parts.size > 2) return null
            host = parts[0].trimEnd('.')
            port = parts.getOrNull(1)
            if (host.isEmpty() || !host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        }
        if (port != null) {
            val n = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            return "$host:$n"
        }
        return when (scheme) {
            "https" -> "$host:443"
            "http", null -> "$host:80"
            else -> null
        }
    }

    fun blocksAddress(address: String?, hosts: Collection<String>): Boolean {
        if (hosts.isEmpty()) return false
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
    private const val SERVER = "server"
    private const val SERVER_READ = "serverRead"
    private const val HELD = "held"
    private const val TTL_MS = 2_000L

    private fun store(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile private var cache: Pair<Long, State?>? = null
    @Volatile private var settingsCache: Settings? = null
    @Volatile private var hostsCache: List<String>? = null

    fun invalidate() {
        cache = null
    }

    fun current(context: Context): State? {
        val now = System.currentTimeMillis()
        cache?.let { (at, state) ->
            val fresh = SystemClock.elapsedRealtime() - at < TTL_MS
            if (fresh && (state?.until == null || state.until > now)) return state
        }
        val state = runCatching { compute(context) }.getOrNull()
        cache = SystemClock.elapsedRealtime() to state
        return state
    }

    private fun compute(context: Context): State? {
        val prefs = Prefs(context)
        val now = AppLocks.now(context)
        val appUntil = AppLocks.until(context, FAMILY, prefs)
        val active = Lockdown.isActive(context, prefs)
        val lockdown = (active && Limits.anyOf(prefs.lockdownBlockedApps, FAMILY)) ||
            (!active && Lockdown.hardActive(context, prefs) && Limits.anyOf(prefs.lockdownHardApps, FAMILY))
        val lockdownUntil = if (lockdown) Lockdown.activeUntil(context, prefs) else null
        val s = store(context)
        val prevText = s.getString(SNAP, null)
        val (state, snap) = resolve(appUntil, lockdown, lockdownUntil, { settings(context) }, Snap.of(prevText), now) { T3PhoneSettings.graceMs(context) }
        val nextText = snap?.json()?.toString()
        if (nextText != prevText) s.edit().putString(SNAP, nextText).apply()
        if ((prevText == null) != (nextText == null)) runCatching { app.olauncher.ui.DataLists.changed() }
        val prevHeld = if (s.contains(HELD)) s.getBoolean(HELD, false) else null
        val held = hold(prevHeld, state != null || Lockdown.isOn(context, prefs))
        if (held != prevHeld) s.edit().putBoolean(HELD, held).apply()
        return state?.copy(held = held)
    }

    fun serverSettings(inboxSettingsJson: String?): JSONObject? = runCatching {
        JSONObject(inboxSettingsJson ?: return@runCatching null).optJSONObject("settings")?.optJSONObject("t3Lock")
    }.getOrNull()

    fun inboxSettingsChanged(context: Context, inboxSettingsJson: String?) {
        val server = serverSettings(inboxSettingsJson)
        store(context).edit().putString(SERVER, server?.toString()).putBoolean(SERVER_READ, true).apply()
        settingsCache = null
        invalidate()
    }

    fun settings(context: Context): Settings {
        settingsCache?.let { return it }
        val s = store(context)
        if (!s.getBoolean(SERVER_READ, false)) inboxSettingsChanged(context, T3Store(context).inboxSettingsJson)
        val server = s.getString(SERVER, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val local = s.getString(LOCAL, null)?.let { runCatching { Settings.of(JSONObject(it)) }.getOrNull() }
        return (if (s.getBoolean(DIRTY, false)) local ?: Settings() else mergedSettings(server, local)).also { settingsCache = it }
    }

    fun setSettings(context: Context, settings: Settings, dirty: Boolean) {
        store(context).edit().putString(LOCAL, settings.json().toString()).putBoolean(DIRTY, dirty).apply()
        settingsCache = null
        invalidate()
    }

    fun settingsDirty(context: Context) = store(context).getBoolean(DIRTY, false)

    fun hosts(context: Context): List<String> = hostsCache ?: runCatching {
        val a = JSONArray(store(context).getString(HOSTS, "[]"))
        (0 until a.length()).mapNotNull { a.optString(it).takeIf { h -> h.isNotBlank() } }
    }.getOrDefault(emptyList()).also { hostsCache = it }

    fun setHosts(context: Context, hosts: JSONArray?) {
        val text = (hosts ?: JSONArray()).toString()
        val s = store(context)
        if (s.getString(HOSTS, "[]") == text && hostsCache != null) return
        s.edit().putString(HOSTS, text).apply()
        hostsCache = null
    }

    fun siteBlock(context: Context, address: String?): State? {
        val hosts = hosts(context)
        if (hosts.isEmpty()) return null
        val state = current(context) ?: return null
        if (!state.settings.browser) return null
        return state.takeIf { blocksAddress(address, hosts) }
    }

    fun lockedFor(context: Context, surface: Surface, pa: Boolean = false): State? =
        current(context)?.takeIf { locks(it, surface, pa) && !(surface == Surface.INBOX && inboxOpen(context)) }

    fun inboxOpen(context: Context): Boolean = T3Inbox.duringLock(T3Sync.cached(context), assistantLocked(current(context)), current(context)?.held == true).isNotEmpty()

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

    private const val STALE_MS = 10 * 60_000L
    private const val RETRY_MS = 60_000L
    private val network = Any()
    @Volatile private var triedAt = 0L

    fun due(readAt: Long, triedAt: Long, now: Long): Boolean = now - readAt !in 0 until STALE_MS && now - triedAt !in 0 until RETRY_MS

    fun pullIfStale(context: Context) {
        val app = context.applicationContext
        val store = T3Store(app)
        val now = System.currentTimeMillis()
        if (!store.signedIn || !due(store.inboxSettingsAt, triedAt, now)) return
        triedAt = now
        kotlin.concurrent.thread(name = "t3-lock-settings") { pull(app) }
    }

    fun pull(context: Context): Boolean = synchronized(network) {
        val app = context.applicationContext
        push(app)
        if (T3Lock.settingsDirty(app)) return false
        val json = runCatching { T3Api.from(app)?.inboxSettingsJson() }.getOrNull() ?: return false
        T3Store(app).inboxSettingsJson = json
        T3OrderSync.adopt(app, json)
        LockdownSystem.syncLater(app)
        true
    }

    fun push(context: Context): Unit = synchronized(network) {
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
