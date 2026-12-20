package app.olauncher.helper

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import app.olauncher.data.Prefs
import org.json.JSONArray
import org.json.JSONObject

object AppLocks {

    data class Lock(val wall: Long, val elapsed: Long, val boot: Int)

    data class Now(val wall: Long, val elapsed: Long, val boot: Int)

    data class Remote(val until: Long, val bundle: String?, val sites: List<String>, val tv: String?)

    fun msLeft(lock: Lock, now: Now): Long =
        if (lock.boot >= 0 && lock.boot == now.boot) lock.elapsed - now.elapsed else lock.wall - now.wall

    fun lock(locks: Map<String, Lock>, pkg: String, addMs: Long, now: Now): Map<String, Lock> {
        val left = locks.filterKeys { Limits.sameFamily(it, pkg) }.values.maxOfOrNull { msLeft(it, now) }?.coerceAtLeast(0L) ?: 0L
        val total = left + addMs
        return locks + (pkg to Lock(now.wall + total, now.elapsed + total, now.boot))
    }

    fun lockAtLeast(locks: Map<String, Lock>, pkg: String, ms: Long, now: Now): Map<String, Lock> {
        val left = locks.filterKeys { Limits.sameFamily(it, pkg) }.values.maxOfOrNull { msLeft(it, now) }?.coerceAtLeast(0L) ?: 0L
        val total = maxOf(left, ms)
        return locks + (pkg to Lock(now.wall + total, now.elapsed + total, now.boot))
    }

    fun live(locks: Map<String, Lock>, now: Now): Map<String, Long> =
        locks.mapNotNull { (pkg, lock) -> msLeft(lock, now).takeIf { it > 0L }?.let { pkg to now.wall + it } }.toMap()

    fun familyUntil(live: Map<String, Long>, pkg: String): Long? =
        live.filterKeys { Limits.sameFamily(it, pkg) }.values.maxOrNull()

    fun prune(locks: Map<String, Lock>, now: Now, lockdownOn: Boolean, lockdownBlocked: Set<String>, lockdownUntil: Long? = null): Map<String, Lock> =
        locks.filter { (pkg, lock) ->
            val left = msLeft(lock, now)
            left > 0L && !(lockdownOn && Limits.anyOf(lockdownBlocked, pkg) && lockdownUntil != null && lockdownUntil >= now.wall + left)
        }

    fun siteUntil(live: Map<String, Long>, host: String, sitesOf: (String) -> Collection<String>, matches: (String, String) -> Boolean): Long? =
        live.filter { (pkg, _) -> sitesOf(pkg).any { matches(host, it) } }.values.maxOrNull()

    fun nextChange(live: Map<String, Long>, wallNow: Long, maxMs: Long = 30_000L): Long? {
        val earliest = live.values.minOrNull() ?: return null
        val left = earliest - wallNow
        val toMinute = (left - 1) % 60_000L + 1
        return minOf(maxMs, toMinute.coerceAtLeast(1_000L), left.coerceAtLeast(1_000L))
    }

    fun left(ms: Long): String {
        val minutes = ((ms + 59_999) / 60_000).coerceAtLeast(1)
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0L -> "${rest}m"
            rest == 0L -> "${hours}h"
            else -> "${hours}h ${rest}m"
        }
    }

    fun encode(locks: Map<String, Lock>): String = JSONObject().apply {
        locks.forEach { (pkg, l) -> put(pkg, JSONObject().put("w", l.wall).put("e", l.elapsed).put("b", l.boot)) }
    }.toString()

    fun decode(text: String?): Map<String, Lock> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        o.keys().asSequence().associateWith { pkg ->
            val l = o.getJSONObject(pkg)
            Lock(l.getLong("w"), l.getLong("e"), l.optInt("b", -1))
        }
    }.getOrDefault(emptyMap())

    fun remoteJson(remote: List<Remote>): JSONArray = JSONArray().apply {
        remote.sortedWith(compareBy({ it.until }, { it.bundle.orEmpty() }, { it.tv.orEmpty() })).forEach { r ->
            put(JSONObject().put("until", r.until).put("bundle", r.bundle ?: JSONObject.NULL)
                .put("sites", JSONArray(r.sites.sorted())).put("tv", r.tv ?: JSONObject.NULL))
        }
    }

    private const val FILE = "app_locks"
    private const val KEY = "locks"
    const val PHONE_SITES = "phoneSites"
    const val MAC = "mac"
    const val TV = "tv"

    private fun store(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Volatile private var cache: Pair<String, Map<String, Lock>>? = null

    private fun stored(context: Context): Map<String, Lock> {
        val text = store(context).getString(KEY, "") ?: ""
        cache?.takeIf { it.first == text }?.let { return it.second }
        return decode(text.ifEmpty { null }).also { cache = text to it }
    }

    private fun save(context: Context, locks: Map<String, Lock>) {
        store(context).edit().putString(KEY, encode(locks)).apply()
    }

    fun now(context: Context): Now = Now(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot(context))

    private fun boot(context: Context): Int = cachedBoot ?: runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
    }.getOrDefault(-1).also { if (it >= 0) cachedBoot = it }

    @Volatile private var cachedBoot: Int? = null

    fun switch(context: Context, key: String): Boolean = store(context).getBoolean(key, true)

    fun setSwitch(context: Context, key: String, on: Boolean) {
        store(context).edit().putBoolean(key, on).apply()
    }

    fun active(context: Context, prefs: Prefs = Prefs(context)): Map<String, Long> {
        val locks = stored(context)
        if (locks.isEmpty()) return emptyMap()
        val now = now(context)
        val on = Lockdown.isOn(context, prefs)
        val kept = prune(locks, now, on, prefs.lockdownBlockedApps, if (on) Lockdown.activeUntil(context, prefs) else null)
        if (kept.size != locks.size) save(context, kept)
        return live(kept, now)
    }

    fun until(context: Context, pkg: String, prefs: Prefs = Prefs(context)): Long? = familyUntil(active(context, prefs), pkg)

    fun takenByLockdown(context: Context, pkg: String, prefs: Prefs = Prefs(context)) =
        Lockdown.isOn(context, prefs) && Limits.anyOf(prefs.lockdownBlockedApps, pkg)

    fun add(context: Context, pkg: String, addMs: Long): Long {
        val now = now(context)
        val locks = lock(stored(context), pkg, addMs, now)
        save(context, locks)
        return now.wall + msLeft(locks.getValue(pkg), now)
    }

    fun addAtLeast(context: Context, pkgs: Collection<String>, ms: Long) {
        val now = now(context)
        var locks = stored(context)
        pkgs.forEach { locks = lockAtLeast(locks, it, ms, now) }
        save(context, locks)
    }

    fun canLock(context: Context, pkg: String) = pkg.isNotEmpty() && pkg != context.packageName && Lockdown.canBlock(context, pkg)

    fun siteBlock(context: Context, host: String, prefs: Prefs = Prefs(context)): Long? {
        if (!switch(context, PHONE_SITES)) return null
        val live = active(context, prefs)
        if (live.isEmpty()) return null
        return siteUntil(live, host, { Limits.appSites(it) }, Limits::matches)
    }

    fun remote(context: Context, prefs: Prefs = Prefs(context)): List<Remote> {
        val live = active(context, prefs)
        if (live.isEmpty()) return emptyList()
        val mac = switch(context, MAC) && LockdownSync.deviceOn(context, Lockdown.Device.MAC)
        val tv = switch(context, TV) && LockdownSync.deviceOn(context, Lockdown.Device.TV)
        if (!mac && !tv) return emptyList()
        val macInstalled = LockdownSync.macInstalled(context)
        val tvInstalled = LockdownSync.tvInstalled(context)
        val items = BlockItems.known(prefs.lockdownItems, macInstalled, tvInstalled).values.filter { it.kind == BlockItems.Kind.APP }
        val macByName = macInstalled.entries.associate { (bundle, name) -> BlockItems.key(name) to bundle }
        val tvByName = tvInstalled.associateBy { BlockItems.key(it) }
        return live.mapNotNull { (pkg, until) ->
            val item = items.firstOrNull { it.pkg == pkg }
            val label by lazy { runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull() }
            val key by lazy { (item?.name ?: label)?.let { BlockItems.key(it) } }
            val bundle = if (!mac) null else item?.bundle ?: key?.let { macByName[it] } ?: pkg.takeIf { it in macInstalled }
            val sites = if (!mac) emptyList() else Limits.appSites(pkg)
            val tvName = if (!tv) null else item?.tvName ?: key?.let { tvByName[it] } ?: Limits.tvName(pkg)?.let { tvByName[BlockItems.key(it)] ?: it }
            if (bundle == null && sites.isEmpty() && tvName == null) null else Remote(until, bundle, sites, tvName)
        }
    }
}
