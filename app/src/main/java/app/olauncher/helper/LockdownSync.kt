package app.olauncher.helper

import android.content.Context
import android.os.SystemClock
import app.olauncher.assistant.AssistantSync
import app.olauncher.data.Prefs
import app.olauncher.t3.T3Lock
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lockdown shared with the Mac and the TV, each switched on or off on its own; the connection stays
 * while either is on. Off by default. Every switched-on device takes the one lockdown; a switched-off
 * one is sent a lockdown that's off.
 *
 * Both sides use a Firebase Realtime Database through its plain web API, under a long random key
 * that only this phone and the paired Mac know:
 * - /lockdown/<key>/phone is what this phone says: the Mac's lockdown worked out here (on until
 *   turned off, a timer, and its windows from schedules and screen time, absolute), the phone's own
 *   for showing, breaks, what ending early needs, and what the Mac blocks.
 * - /lockdown/<key>/items is the shared list of blocked apps and sites ([BlockItems]), which both sides
 *   change, each switch keeping the time it changed.
 * - /lockdown/<key>/tv is the TV's apps, sent by the PC that watches the TV (tools/tv-time), which
 *   follows the TV's own lockdown from /phone's "tv": worked out here like the Mac's (on until turned
 *   off, a timer, its windows, its break), and the blocked apps.
 * - /lockdown/<key>/mac/commands is what the Mac asks for (start, add time, end, a break, a changed
 *   setting: see [RemoteSettings]), each once; the phone removes them as it does them. /mac/installed is the Mac's apps, to choose from here.
 *   /mac/alive is the Mac's heartbeats as spans, and /mac/heartbeat the latest ([MacHeartbeat]).
 * - /lockdown/<key>/journal and /mac/journal are the journal on the Mac ([JournalSync]).
 *
 * Kept light on the battery: nothing stays connected. The phone sends its state only when it has
 * changed, and reads the Mac's side only when the phone is being used (unlocked, the home screen), at
 * most once a minute; never while the screen is off. Every request is counted, so the cost can be seen.
 */
object LockdownSync {

    const val PREFS = "lockdown_sync"

    /** What [pull] reads of /lockdown/<key> */
    private val PULLED = listOf("mac", "items", "tv")

    private fun store(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(context: Context) = deviceOn(context, Lockdown.Device.MAC) || deviceOn(context, Lockdown.Device.TV) || assistantOn(context)

    fun assistantOn(context: Context) = linked(context) && store(context).getBoolean("assistantOn", true)

    fun setAssistantOn(context: Context, on: Boolean) {
        store(context).edit().putBoolean("assistantOn", on).apply()
        push(context, final = true)
        pull(context, force = true)
    }

    fun screenPictures(context: Context) = store(context).getBoolean("screenPictures", true)

    fun setScreenPictures(context: Context, on: Boolean) = store(context).edit().putBoolean("screenPictures", on).apply()

    fun link(context: Context, url: String) {
        val clean = url.trim().trimEnd('/')
        val key = key(context).ifEmpty { newKey() }
        store(context).edit().putString("url", clean).putString("key", key).putBoolean("assistantOn", true).remove("sent").remove("sentApps").apply()
        push(context)
        pull(context, force = true)
    }

    /** Whether the database and pairing key are set */
    fun linked(context: Context) = url(context).isNotEmpty() && key(context).isNotEmpty()

    fun url(context: Context) = store(context).getString("url", "").orEmpty()

    fun key(context: Context) = store(context).getString("key", "").orEmpty()

    private fun deviceKey(device: Lockdown.Device) = if (device == Lockdown.Device.TV) "tvOn" else "macOn"

    /**
     * Whether [device] (the Mac or the TV; the phone always is) is switched on. Before each had its own
     * switch, one switch was the whole connection: the Mac followed it, and the TV did once its PC had
     * sent its apps.
     */
    fun deviceOn(context: Context, device: Lockdown.Device): Boolean {
        if (device == Lockdown.Device.PHONE) return true
        if (!linked(context)) return false
        val s = store(context)
        val old = s.getBoolean("on", false)
        return s.getBoolean(deviceKey(device), if (device == Lockdown.Device.TV) old && tvInstalled(context).isNotEmpty() else old)
    }

    /**
     * Switches [device] on or off. The connection stays while either is on; a device switched off is
     * sent a lockdown that's off. Switching off loosens, so callers go through the unlock first.
     */
    fun setDeviceOn(context: Context, device: Lockdown.Device, on: Boolean) {
        if (device == Lockdown.Device.PHONE) return
        val s = store(context)
        // Both written, so the other device keeps what it had before each had its own switch
        val mac = deviceOn(context, Lockdown.Device.MAC)
        val tv = deviceOn(context, Lockdown.Device.TV)
        s.edit().putBoolean("macOn", mac).putBoolean("tvOn", tv).putBoolean(deviceKey(device), on)
            .putBoolean("on", if (device == Lockdown.Device.MAC) on || tv else on || mac).remove("sent").apply()
        // The last send says the switched-off device is off, even when that ends the connection
        push(context, final = true)
        if (on) pull(context, force = true)
    }

    /** Sets the database at [url], making a new pairing key the first time, and switches [device] on */
    fun turnOn(context: Context, url: String, device: Lockdown.Device = Lockdown.Device.MAC) {
        val clean = url.trim().trimEnd('/')
        val key = key(context).ifEmpty { newKey() }
        store(context).edit().putString("url", clean).putString("key", key).remove("sent").remove("sentApps").apply()
        setDeviceOn(context, device, true)
    }

    /** Switches the Mac and the TV off */
    fun turnOff(context: Context) {
        setDeviceOn(context, Lockdown.Device.MAC, false)
        setDeviceOn(context, Lockdown.Device.TV, false)
    }

    private fun newKey(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyz23456789"
        val random = SecureRandom()
        return (1..40).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
    }

    /** The Mac's apps, as it last said: bundle id to name */
    fun macInstalled(context: Context): Map<String, String> = runCatching {
        val o = JSONObject(store(context).getString("macInstalled", "{}")!!)
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    /** The TV's apps, by name, as the PC last sent them; empty without a TV */
    fun tvInstalled(context: Context): List<String> = runCatching {
        val a = JSONArray(store(context).getString("tvInstalled", "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    /** When the Mac was last heard from (its commands or apps), or 0 */
    fun macSeen(context: Context) = store(context).getLong("macSeen", 0L)

    /** When the TV's PC last sent its apps, or 0 */
    fun tvSeen(context: Context) = store(context).getLong("tvSeen", 0L)

    /**
     * When [device] last checked in (wall clock): through the database, or its screen time file, the
     * later; null when neither has been seen
     */
    fun lastSeen(context: Context, device: Lockdown.Device): Long? = when (device) {
        Lockdown.Device.PHONE -> System.currentTimeMillis()
        Lockdown.Device.MAC -> maxOf(macSeen(context), DeviceTime.updated(context, DeviceTime.Device.MAC))
        Lockdown.Device.TV -> maxOf(tvSeen(context), DeviceTime.updated(context, DeviceTime.Device.TV))
    }.takeIf { it > 0L }

    // --- What it costs ---

    /** Requests made today, and when the last one was (wall clock), for the Mac row */
    fun requestsToday(context: Context): Int {
        val s = store(context)
        return if (s.getString("day", null) == LocalDate.now().toString()) s.getInt("count", 0) else 0
    }

    fun lastRequest(context: Context): Long = store(context).getLong("last", 0L)

    private fun counted(context: Context) {
        val s = store(context)
        val today = LocalDate.now().toString()
        val count = if (s.getString("day", null) == today) s.getInt("count", 0) else 0
        s.edit().putString("day", today).putInt("count", count + 1).putLong("last", System.currentTimeMillis()).apply()
    }

    // --- Phone to Mac ---

    /**
     * How many days on lockdown with no end that turning off doesn't end (at a place) is sent as a window:
     * sent as on until turned off, the Mac would let End end it. The phone sends again when it changes.
     */
    const val OPEN_DAYS = 7L

    /** The window an open-ended lockdown is sent as: from the start of [today] to [OPEN_DAYS] on */
    fun openWindow(zone: ZoneId, today: LocalDate) =
        Lockdown.epoch(today.atStartOfDay(), zone) to Lockdown.epoch(today.plusDays(OPEN_DAYS).atStartOfDay(), zone)

    /**
     * A plan's windows of lockdown from [today] to a week on, as start to end on the wall clock, the ones
     * ended over a day before [now] left out; being at a place ([Lockdown.Plan.open]) is one of them
     */
    fun windowList(plan: Lockdown.Plan, zone: ZoneId, today: LocalDate, now: Long): List<Pair<Long, Long>> {
        val windows = plan.schedules.flatMap { it.windows(today, today.plusDays(7)) } + plan.windows
        return (windows.map { Lockdown.epoch(it.start, zone) to Lockdown.epoch(it.end, zone) } + listOfNotNull(openWindow(zone, today).takeIf { plan.open }))
            .distinct().sortedBy { it.first }.filter { it.second > now - 24 * 60 * 60_000L }
    }

    private fun json(windows: List<Pair<Long, Long>>) = JSONArray().apply { windows.forEach { (s, e) -> put(JSONArray().put(s).put(e)) } }

    fun windowsJson(plan: Lockdown.Plan, zone: ZoneId, today: LocalDate, now: Long): JSONArray = json(windowList(plan, zone, today, now))

    /**
     * The lockdown a device ([plan], [breakUntil]) is sent, in the form the Mac app and the TV's PC read:
     * on until turned off, a timer, its windows and its break. A switched-off device's plan is empty, so
     * this says it's off. Being at a place is sent as a window, which the Mac's End can't end.
     */
    fun deviceJson(plan: Lockdown.Plan, breakUntil: Long, zone: ZoneId, today: LocalDate, now: Long): JSONObject = JSONObject()
        .put("manual", plan.manual)
        .put("timedUntil", plan.timedEnd?.let { Lockdown.epoch(it, zone) } ?: 0L)
        .put("windows", windowsJson(plan, zone, today, now))
        .put("breakUntil", breakUntil)

    /** [windows] (start to end) made into runs: ones that overlap or follow on become one */
    fun runs(windows: List<Pair<Long, Long>>): List<Pair<Long, Long>> = windows.sortedBy { it.first }.fold(mutableListOf()) { acc, w ->
        val last = acc.lastOrNull()
        if (last != null && w.first <= last.second) acc[acc.size - 1] = last.first to maxOf(last.second, w.second) else acc += w
        acc
    }

    /** [windows] with [gaps] taken out */
    fun carve(windows: List<Pair<Long, Long>>, gaps: List<Pair<Long, Long>>): List<Pair<Long, Long>> = windows.flatMap { w ->
        gaps.sortedBy { it.first }.fold(listOf(w)) { pieces, (gs, ge) ->
            pieces.flatMap { (s, e) -> if (ge <= s || gs >= e) listOf(s to e) else listOfNotNull((s to gs).takeIf { gs > s }, (ge to e).takeIf { ge < e }) }
        }
    }

    /**
     * The lockdown sent to the TV when there are automatic breaks: everything as windows, with the
     * automatic breaks up to the end of tomorrow taken out, so they lift on the TV by themselves even
     * when the phone doesn't send during them (asleep). The run on now started at [runStart] (0 when
     * it's off); later runs count from their own start. An automatic break ended early (its end at or
     * before [skipUntil]) isn't taken out. On until turned off and being at a place are sent as one
     * [OPEN_DAYS] window, the timer as a window from the start of [today]: the TV has nothing that ends them.
     */
    fun carvedDeviceJson(plan: Lockdown.Plan, breakUntil: Long, zone: ZoneId, today: LocalDate, now: Long,
                         config: Breaks.Config, runStart: Long, skipUntil: Long): JSONObject {
        val dayStart = Lockdown.epoch(today.atStartOfDay(), zone)
        val windows = windowList(plan, zone, today, now) +
            listOfNotNull(openWindow(zone, today).takeIf { plan.manual },
                plan.timedEnd?.let { Lockdown.epoch(it, zone) }?.takeIf { it > now }?.let { dayStart to it })
        val horizon = Lockdown.epoch(today.plusDays(2).atStartOfDay(), zone)
        val pieces = runs(windows).flatMap { run ->
            val start = if (run.first <= now && now < run.second && runStart > 0L) runStart else run.first
            val gaps = Breaks.autoWindows(config, start, maxOf(run.first, now), minOf(run.second, horizon), zone).filter { it.second > skipUntil }
            carve(listOf(run), gaps)
        }
        return JSONObject()
            .put("manual", false)
            .put("timedUntil", 0L)
            .put("windows", json(pieces))
            .put("breakUntil", breakUntil)
    }

    /** What this phone says now. The send is skipped when it's the same as last time. */
    fun phoneState(context: Context, prefs: Prefs = Prefs(context)): JSONObject {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = LocalDate.now()
        val time = java.time.LocalDateTime.now()
        // Keeps when the lockdown on now started (or clears it), for automatic breaks
        Lockdown.trackRun(context, prefs)
        val macOn = deviceOn(context, Lockdown.Device.MAC)
        val tvOn = deviceOn(context, Lockdown.Device.TV)
        // Each device blocks the items switched on for it that it can
        val stored = prefs.lockdownItems
        val items = BlockItems.effective(stored, macInstalled(context), tvInstalled(context))
        val shared = Lockdown.sharedPlan(context, prefs)
        val macPlan = Lockdown.planFor(shared, macOn)
        val tvPlan = Lockdown.planFor(shared, tvOn)
        // Phone apps switched on for the Mac take their sites there (Instagram's instagram.com)
        val appSites = Lockdown.sitesOf(stored.values.filter { it.kind == BlockItems.Kind.APP && it.mac }.mapNotNull { it.pkg })
        val sites = (BlockItems.macSites(items) + appSites).sorted()
        val phoneOn = shared.on(time)
        val challenge = Lockdown.challenge(prefs)
        val breakUntil = Lockdown.breakUntil(prefs)
        val macActive = macPlan.on(time)
        val macUntil = macPlan.until(time)?.let { Lockdown.epoch(it, zone) }
        val tvActive = tvPlan.on(time)
        val breaks = Lockdown.breaks(prefs)
        val tvBreakUntil = if (tvOn) breakUntil else 0L
        // With automatic breaks, the TV is sent its lockdown with them taken out (see carvedDeviceJson)
        val tvJson = if (tvOn && breaks.autoOn) carvedDeviceJson(tvPlan, tvBreakUntil, zone, today, now, breaks, prefs.lockdownOnSince, prefs.lockdownAutoBreakSkip)
            else deviceJson(tvPlan, tvBreakUntil, zone, today, now)
        return JSONObject()
            .put("v", 2)
            // The Mac's lockdown, worked out here: the one lockdown, or off while it's switched off
            .put("mac", deviceJson(macPlan, if (macOn) breakUntil else 0L, zone, today, now))
            // The phone's, to show on the Mac
            .put("phone", JSONObject()
                .put("on", phoneOn)
                .put("manual", shared.manual)
                .put("windows", windowsJson(shared, zone, today, now))
                .put("until", if (phoneOn) Lockdown.activeUntil(context, prefs) ?: 0L else 0L)
                // When the timed lockdown ends, or 0: while it runs, nothing is unblocked one at a time
                .put("timedUntil", Lockdown.timedEnd(context, prefs) ?: 0L)
                .put("breakUntil", breakUntil))
            // Always, for a Mac app from before: the list's items are read from "items"
            .put("matched", true)
            // The allow list is gone: the phone's switches on apps always apply
            .put("allowOnly", false)
            // The TV's lockdown, worked out here like the Mac's; "blocking" is now, for a TV tool from before
            .put("tv", tvJson
                .put("blocking", tvActive && breakUntil <= now)
                .put("until", if (tvActive) tvPlan.until(time)?.let { Lockdown.epoch(it, zone) } ?: 0L else 0L)
                .put("apps", JSONArray(if (tvOn) BlockItems.tvApps(items).sorted() else emptyList()))
                // Hardcore apps: still blocked during a break
                .put("hardApps", JSONArray(if (tvOn) BlockItems.tvHardApps(items).sorted() else emptyList())))
            .put("sites", JSONArray(sites))
            .put("macApps", JSONArray(BlockItems.macApps(items).sorted()))
            .put("appLocks", AppLocks.remoteJson(AppLocks.remote(context, prefs)))
            .put("phoneLocks", phoneLocks(context, prefs))
            .put("macOn", macOn)
            .put("tvOn", tvOn)
            .put("assistantOn", assistantOn(context))
            .put("lockStamp", runCatching { AssistantSync.lockStamp(context, prefs) }.getOrDefault(0L))
            .put("earlyEnds", EarlyEnds.json(EarlyEnds.list(context)))
            .put("t3Lock", T3Lock.publishJson(T3Lock.current(context)))
            .put("t3Settings", T3Lock.settings(context).json())
            .put("lockMinutes", prefs.lockdownWidgetMinutes)
            .put("challenge", challenge.encode())
            .put("phrase", prefs.lockdownPhrase)
            .put("passwordHash", prefs.lockdownPasswordHash)
            // The settings the Mac can change, as they're kept here (breaks, the challenge and the phrase are above)
            .put("rules", JSONObject()
                .put(RemoteSettings.SCHEDULES, Lockdown.formatSchedules(Lockdown.schedules(prefs)))
                .put(RemoteSettings.TRIGGERS, Lockdown.formatTriggers(Lockdown.triggers(prefs)))
                .put("passwordSet", prefs.isLockdownPasswordSet))
            // Written again, so breaks always say they're shared
            .put("breaks", Lockdown.breaks(prefs).encode())
            .put("breakLog", Breaks.sentLog(Lockdown.breakLog(prefs), now))
            // The break time saved up (ms), and when it next gets more while it's earning, or 0. Counted
            // from the last look, so it stays the same between looks and doesn't make a new send each time
            .put("breakPool", Lockdown.pool(prefs).banked)
            .put("breakPoolNext", Lockdown.pool(prefs).let { pool -> if (pool.earning) Breaks.nextEarn(breaks, pool, pool.at) ?: 0L else 0L })
            // The Mac requests done here, so the Mac knows when to stop acting on its own
            .put("applied", JSONArray(applied(context)))
            // For a Mac app from before: its own lockdown as one on-or-timed state
            .put("manualOn", macPlan.manual || macPlan.open)
            .put("timedUntil", if (macActive && !macPlan.manual && !macPlan.open) macUntil ?: 0L else 0L)
            .put("schedules", "")
            .put("phoneOnly", false)
            .put("unlock", when (challenge.type) {
                Challenge.Type.PASSWORD -> "password"
                Challenge.Type.WAIT -> "wait"
                else -> "nothing"
            })
            .put("waitMinutes", if (challenge.type == Challenge.Type.WAIT) challenge.amount else 15)
            .put("appliedCommand", store(context).getString("command", "").orEmpty())
    }

    private fun phoneLocks(context: Context, prefs: Prefs): JSONArray = JSONArray().apply {
        val pm = context.packageManager
        AppLocks.active(context, prefs).toSortedMap().forEach { (pkg, until) ->
            val name = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            put(JSONObject().put("pkg", pkg).put("name", name).put("until", until))
        }
    }

    const val HISTORY_EVERY_MS = 30 * 60_000L
    const val HISTORY_DAYS = 31L

    fun historyJson(days: Map<LocalDate, LockdownLog.Day>, today: LocalDate): JSONObject = JSONObject().put("days", JSONObject().apply {
        days.filterKeys { it > today.minusDays(HISTORY_DAYS) && it <= today }.toSortedMap().forEach { (date, d) ->
            put(date.toString(), JSONObject().put("p", d.phoneMs).put("m", d.macMs).put("t", d.tvMs).put("b", d.breakMs))
        }
    })

    private fun pushHistory(context: Context, prefs: Prefs, base: String) {
        val s = store(context)
        val now = System.currentTimeMillis()
        if (now - s.getLong("sentHistoryAt", 0L) in 0 until HISTORY_EVERY_MS) return
        val text = runCatching { historyJson(LockdownLog.days(prefs), LocalDate.now()).toString() }.getOrNull() ?: return
        s.edit().putLong("sentHistoryAt", now).apply()
        if (s.getString("sentHistory", null) == text) return
        thread {
            if (runCatching { request(context, "PUT", "$base/history.json", text) }.isSuccess) s.edit().putString("sentHistory", text).apply()
        }
    }

    /** The phone's apps, for choosing what to block from the Mac */
    private fun phoneApps(context: Context): JSONArray {
        val pm = context.packageManager
        val launcher = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val apps = runCatching { pm.queryIntentActivities(launcher, 0) }.getOrDefault(emptyList())
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { Lockdown.canBlock(context, it.first) }
            .distinctBy { it.first }.sortedBy { it.second.lowercase() }
        return JSONArray().apply { apps.forEach { (p, n) -> put(JSONObject().put("p", p).put("n", n)) } }
    }

    /**
     * Sends this phone's state if it's changed since the last send, and any changes to the shared list.
     * [final]: sent even when the connection has just been switched off, so the devices hear it's off.
     */
    fun push(context: Context, final: Boolean = false) {
        if (!isOn(context) && !(final && linked(context))) return
        val prefs = Prefs(context)
        noteLocalChanges(context, prefs)
        val state = runCatching { phoneState(context, prefs) }.getOrNull() ?: return
        val text = state.toString()
        val s = store(context)
        val base = "${url(context)}/lockdown/${key(context)}"
        if (s.getString("sent", null) != text) {
            s.edit().putString("sent", text).apply()
            val body = JSONObject(text).put("updatedAt", System.currentTimeMillis()).toString()
            thread {
                val ok = runCatching { request(context, "PUT", "$base/phone.json", body) }.isSuccess
                // Tried again on the next change or check
                if (!ok) s.edit().remove("sent").apply()
            }
        }
        pushItems(context, prefs)
        pushHistory(context, prefs, base)
        if (DefensiveStore.on(context)) DefensiveCheck.pushDigest(context, base) else DefensiveCheck.forgetDigest(context, base)
        DefensiveCheck.pushAnswers(context, base)
        // The phone's apps, now and then
        val day = LocalDate.now().toString()
        if (s.getString("sentAppsDay", null) != day) {
            val apps = runCatching { phoneApps(context).toString() }.getOrNull() ?: return
            s.edit().putString("sentAppsDay", day).apply()
            if (s.getString("sentApps", null) != apps) thread {
                if (runCatching { request(context, "PUT", "$base/phoneApps.json", apps) }.isSuccess) s.edit().putString("sentApps", apps).apply()
            }
        }
    }

    private val remoteRead = ParsedCache<Map<String, BlockItems.Item>>()

    private fun remoteItems(context: Context): Map<String, BlockItems.Item> =
        store(context).getString("remoteItems", null)?.let { remoteRead.get(it, BlockItems::decodeFresh) }.orEmpty()

    private data class ItemsLeft(val server: String, val local: String, val remote: String?, val stale: Set<String>?)

    @Volatile private var itemsLeft: ItemsLeft? = null

    private fun itemsNow(context: Context, prefs: Prefs, server: String?): ItemsLeft? {
        val local = prefs.lockdownItemsText ?: return null
        val s = store(context)
        return ItemsLeft(server ?: return null, local, s.getString("remoteItems", null), s.getStringSet("staleItems", null)?.toSet())
    }

    /** Sends the items that differ from the database's copy, each switch on its own so the Mac's changes to others aren't undone */
    private fun pushItems(context: Context, prefs: Prefs) {
        val local = prefs.lockdownItems
        val remote = remoteItems(context)
        val changed = BlockItems.changed(local, remote)
        val s = store(context)
        // Old keys of items now kept under their own, deleted in the same write that saves them there
        val stale = s.getStringSet("staleItems", null).orEmpty().filter { it !in local }.toSet()
        if (changed.isEmpty() && stale.isEmpty()) return
        val body = JSONObject()
        changed.forEach { (id, item) -> item.json().let { j -> j.keys().forEach { body.put("$id/$it", j.get(it)) } } }
        stale.forEach { body.put(it, JSONObject.NULL) }
        s.edit().putString("remoteItems", BlockItems.encode(remote + changed)).remove("staleItems").apply()
        thread {
            val ok = runCatching { request(context, "PATCH", "${url(context)}/lockdown/${key(context)}/items.json", body.toString()) }.isSuccess
            if (!ok) s.edit().putString("remoteItems", BlockItems.encode(remote)).putStringSet("staleItems", stale).apply()
        }
    }

    // --- Mac to phone ---

    private var lastPull = 0L

    /** Called on the main thread after the Mac's side has been taken in, for a page that shows it */
    var onPulled: (() -> Unit)? = null

    /** The ids of the Mac requests done here lately */
    private fun applied(context: Context): List<String> = runCatching {
        val a = JSONArray(store(context).getString("applied", "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    fun pull(context: Context, force: Boolean = false) {
        if (!linked(context)) return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastPull != 0L && now - lastPull < PowerRules.PULL_MS) return
        if (!force && lastPull != 0L && Prefs(context).newsMinutes > 1 &&
            now - lastPull < PowerRules.pullEveryMs(Prefs(context).newsMinutes, Lockdown.mayBlock(context))) return
        lastPull = now
        val app = context.applicationContext
        val base = "${url(context)}/lockdown/${key(context)}"
        if (!isOn(app)) {
            thread {
                runCatching { answerAssistantOff(app, base) }
                runCatching { AssistantSync.sync(app, base) }
            }
            return
        }
        DefensiveCheck.pull(app, base)
        thread {
            // Only the parts read here: the rest (the journal, the newsletter) can be large
            val root = JSONObject()
            for (part in PULLED) {
                val text = runCatching { request(app, "GET", "$base/$part.json", null) }.getOrNull() ?: return@thread
                runCatching { JSONObject(text) }.getOrNull()?.let { root.put(part, it) }
            }
            val taken = java.util.concurrent.CountDownLatch(1)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                try {
                    runCatching { apply(app, root) }
                    runCatching { JournalSync.take(app, root.optJSONObject("mac")) }
                    runCatching { StatsSync.take(app, root.optJSONObject("mac")) }
                    runCatching { MacWatch.check(app, root.optJSONObject("mac")) }
                    runCatching { onPulled?.invoke() }
                } finally {
                    taken.countDown()
                }
            }
            if (!taken.await(60, java.util.concurrent.TimeUnit.SECONDS)) return@thread
            // Notes changed while the Mac was switched off, or before it was paired
            JournalSync.send(app)
            StatsSync.send(app)
            runCatching { AssistantSync.sync(app, base) }
        }
    }

    fun syncAssistant(context: Context) {
        if (!linked(context)) return
        val app = context.applicationContext
        runCatching { TextMessages.serve(app) }
        if (Prefs(app).newsMinutes > 1) android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { pull(app, force = true) } }
        runCatching { AssistantSync.sync(app, "${url(context)}/lockdown/${key(context)}") }
        runCatching { NotificationHistory.share(app, true) }
    }

    private fun answerAssistantOff(context: Context, base: String) {
        val text = request(context, "GET", "$base/mac/commands.json", null)
        val commands = runCatching { JSONObject(text) }.getOrNull() ?: return
        val remove = JSONObject()
        commands.keys().asSequence().toList().forEach { pushId ->
            val command = commands.optJSONObject(pushId) ?: return@forEach
            if (command.optString("from") != AppLocks.ASSISTANT) return@forEach
            AssistantSync.ignored(context, command.optString("id").ifEmpty { pushId })
            remove.put(pushId, JSONObject.NULL)
        }
        if (remove.length() > 0) request(context, "PATCH", "$base/mac/commands.json", remove.toString())
    }

    private fun takeItems(context: Context, prefs: Prefs, mac: JSONObject?, itemsJson: String?) {
        val remote = BlockItems.decode(itemsJson)
        var local = prefs.lockdownItems
        if (remote.isEmpty()) mac?.optJSONArray("apps")?.let { apps ->
            val names = macInstalled(context)
            for (i in 0 until apps.length()) {
                val bundle = apps.optString(i).ifEmpty { null } ?: continue
                if (local.values.none { it.bundle == bundle }) local = BlockItems.set(local, BlockItems.Kind.APP, names[bundle] ?: bundle, phone = null, mac = true, now = 1, bundle = bundle)
            }
        }
        val joined = BlockItems.mergeAll(local, remote)
        val state = remoteState(context, prefs)
        val kept = if (RemoteRules.refusesLoosening(state, fromAssistant = false)) RemoteRules.strictest(local, joined, System.currentTimeMillis()) else joined
        val merged = if (state.held) RemoteRules.keepAssistant(local, kept, System.currentTimeMillis()) else kept
        if (merged != prefs.lockdownItems) prefs.lockdownItems = merged
        store(context).edit().putString("remoteItems", BlockItems.encode(BlockItems.decodeExact(itemsJson)))
            .putStringSet("staleItems", BlockItems.staleKeys(itemsJson)).apply()
        itemsLeft = itemsNow(context, prefs, itemsJson)
    }

    /** Takes in the Mac's side: its requests, its changes to the shared list, its apps */
    private fun apply(context: Context, root: JSONObject) {
        val prefs = Prefs(context)
        val s = store(context)
        val mac = root.optJSONObject("mac")
        if (mac != null) s.edit().putLong("macSeen", System.currentTimeMillis()).apply()
        // When it was connected, from its heartbeats, for whole days in lockdown
        mac?.optJSONArray("alive")?.let { MacHeartbeat.take(context, it) }
        if (mac != null) T3Lock.setHosts(context, mac.optJSONArray("t3Hosts"))
        // Its apps
        mac?.optJSONArray("installed")?.let { list ->
            val o = JSONObject()
            for (i in 0 until list.length()) list.optJSONObject(i)?.let { o.put(it.optString("b"), it.optString("n")) }
            s.edit().putString("macInstalled", o.toString()).apply()
        }
        // The TV's apps, and when its PC sent them
        root.optJSONObject("tv")?.let { tv ->
            tv.optJSONArray("installed")?.let { s.edit().putString("tvInstalled", it.toString()).apply() }
            tv.optLong("seen").takeIf { it > 0L }?.let { s.edit().putLong("tvSeen", it).apply() }
        }
        val itemsJson = root.optJSONObject("items")?.toString()
        val left = itemsNow(context, prefs, itemsJson)
        if (left == null || left != itemsLeft) takeItems(context, prefs, mac, itemsJson)
        val macOn = deviceOn(context, Lockdown.Device.MAC)
        val assistantOn = assistantOn(context)
        val commands = mac?.optJSONObject("commands")
        val done = applied(context).toMutableList()
        val toRemove = JSONObject()
        commands?.keys()?.asSequence()?.toList()?.sorted()?.forEach { pushId ->
            val command = commands.optJSONObject(pushId) ?: return@forEach
            val id = command.optString("id").ifEmpty { pushId }
            if (id !in done) {
                if (AppLocks.runsFromMac(macOn, command.optString("type"), command.optString("from"), assistantOn)) runCommand(context, prefs, command)
                else if (command.optString("from") == AppLocks.ASSISTANT) AssistantSync.ignored(context, id)
                done += id
            }
            toRemove.put(pushId, JSONObject.NULL)
        }
        mac?.optJSONObject("command")?.let { command ->
            val id = command.optString("id")
            if (id.isNotEmpty() && id != s.getString("command", null)) {
                s.edit().putString("command", id).apply()
                if (AppLocks.runsFromMac(macOn, command.optString("type"), command.optString("from"), assistantOn)) runCommand(context, prefs, command)
            }
        }
        s.edit().putString("applied", JSONArray(done.takeLast(50)).toString()).apply()
        if (toRemove.length() > 0) {
            val url = "${url(context)}/lockdown/${key(context)}/mac/commands.json"
            thread { runCatching { request(context, "PATCH", url, toRemove.toString()) } }
        }
        LockdownSystem.sync(context)
    }

    /**
     * Does one thing the Mac asked, on the one lockdown: whatever devices it names, it acts on every
     * switched-on device. Old requests (the phone was away a day) aren't acted on.
     */
    private fun runCommand(context: Context, prefs: Prefs, command: JSONObject) {
        val at = command.optLong("at")
        if (System.currentTimeMillis() - at > 24 * 60 * 60_000L) return
        val assistant = command.optString("from") == AppLocks.ASSISTANT
        val state = remoteState(context, prefs)
        fun refused() {
            if (assistant) AssistantSync.refusedHeld(context, command.optString("id").ifEmpty { return })
        }
        when (command.optString("type")) {
            "start" -> {
                val until = command.optLong("until")
                if (until <= 0L) Lockdown.turnOn(context, prefs)
                else Lockdown.lockForTotal(context, until - System.currentTimeMillis(), prefs)
            }
            "add" -> Lockdown.addTime(context, command.optLong("ms"), prefs)
            "end" -> {
                if (RemoteRules.refusesEnd(state, assistant)) return refused()
                EarlyEnds.record(context, prefs, if (assistant) EarlyEnds.ASSISTANT else EarlyEnds.MAC)
                Lockdown.turnOff(prefs)
                Lockdown.endTimed(prefs)
            }
            "break" -> if (Lockdown.breakLog(prefs).none { it.id == command.optString("id") })
                Lockdown.startBreak(context, prefs, Lockdown.Device.MAC, command.optString("id"),
                    if (command.optString("from") == AppLocks.ASSISTANT) System.currentTimeMillis() else at)
            // Not one asked before the break running now started (taken on the phone after the Mac asked)
            "endBreak" -> if (at <= 0L || at >= prefs.lockdownBreakStart) Lockdown.endBreak(context, prefs, at)
            "set" -> if (!setFromMac(context, prefs, command.optString("key"), command.optString("value"), at, RemoteRules.refusesLoosening(state, assistant))) refused()
            "blockItem" -> {
                val key = command.optString("key").ifEmpty { return }
                val fields = command.optJSONObject("item") ?: return
                val next = BlockItems.withFields(prefs.lockdownItems, key, fields)
                if (RemoteRules.refusesLoosening(state, assistant) && RemoteRules.itemsLoosen(prefs.lockdownItems, next)) return refused()
                if (state.held && RemoteRules.assistantLoosens(prefs.lockdownItems, next)) return refused()
                if (next != prefs.lockdownItems) prefs.lockdownItems = next
            }
            "lockApp" -> {
                val pkg = command.optString("pkg").ifEmpty { T3Lock.FAMILY }
                if (Limits.sameFamily(pkg, T3Lock.FAMILY)) AppLocks.addT3From(context, at, command.optLong("ms"))
                else AppLocks.lockFrom(context, pkg, at, command.optLong("ms"), command.optLong("until"))
            }
        }
    }

    // --- Settings changed on the Mac (see RemoteSettings) ---

    /** The settings the Mac can change, as kept here */
    private fun settingValues(prefs: Prefs): Map<String, String> = mapOf(
        RemoteSettings.SCHEDULES to prefs.lockdownSchedules,
        RemoteSettings.TRIGGERS to prefs.lockdownTriggers,
        RemoteSettings.BREAKS to prefs.lockdownBreaks,
        RemoteSettings.CHALLENGE to prefs.lockdownChallenge,
        RemoteSettings.PHRASE to prefs.lockdownPhrase,
    )

    private fun readMap(context: Context, name: String): JSONObject =
        runCatching { JSONObject(store(context).getString(name, "{}")!!) }.getOrDefault(JSONObject())

    /** When each setting last changed, here or from the Mac */
    private fun changedAt(context: Context): Map<String, Long> = readMap(context, "settingsChanged").let { o -> o.keys().asSequence().associateWith { o.optLong(it) } }

    private fun saveSeen(context: Context, seen: Map<String, String>, changed: Map<String, Long>) {
        store(context).edit()
            .putString("settingsSeen", JSONObject(seen).toString())
            .putString("settingsChanged", JSONObject(changed).toString())
            .apply()
    }

    /** Gives the settings changed here since the last look the time now */
    private fun noteLocalChanges(context: Context, prefs: Prefs) {
        val seenJson = readMap(context, "settingsSeen")
        val seen = seenJson.keys().asSequence().associateWith { seenJson.optString(it) }
        val current = settingValues(prefs)
        val changed = RemoteSettings.stamp(current, seen, changedAt(context), System.currentTimeMillis())
        if (seen != current || changed != changedAt(context)) saveSeen(context, current, changed)
    }

    /** Takes a setting changed on the Mac at [at], unless it was changed here after that */
    private fun setFromMac(context: Context, prefs: Prefs, key: String, raw: String, at: Long, strictOnly: Boolean): Boolean {
        val value = RemoteSettings.normalize(key, raw, prefs.isLockdownPasswordSet) ?: return true
        noteLocalChanges(context, prefs)
        if (!RemoteSettings.wins(at, changedAt(context)[key] ?: 0L)) return true
        val old = settingValues(prefs)[key].orEmpty()
        if (strictOnly && value != old && RemoteRules.loosens(key, old, value, prefs.lockdownPhrase.length)) {
            saveSeen(context, settingValues(prefs), changedAt(context) + (key to maxOf(at + 1, System.currentTimeMillis())))
            return false
        }
        when (key) {
            RemoteSettings.SCHEDULES -> prefs.lockdownSchedules = value
            RemoteSettings.TRIGGERS -> {
                prefs.lockdownTriggers = value
                Lockdown.checkTriggers(context, prefs)
            }
            RemoteSettings.BREAKS -> prefs.lockdownBreaks = value
            RemoteSettings.CHALLENGE -> {
                if (value != prefs.lockdownChallenge) Lockdown.cancelWait(prefs)
                prefs.lockdownChallenge = value
            }
            RemoteSettings.PHRASE -> prefs.lockdownPhrase = value
            else -> return true
        }
        saveSeen(context, settingValues(prefs), changedAt(context) + (key to at))
        return true
    }

    private fun remoteState(context: Context, prefs: Prefs): RemoteRules.State {
        val on = Lockdown.isOn(context, prefs)
        return RemoteRules.State(on, Lockdown.challenge(prefs).type == Challenge.Type.NEVER, on && Lockdown.timedActive(context, prefs), AssistantSync.held(context, prefs))
    }

    internal fun request(context: Context, method: String, url: String, body: String?): String {
        counted(context)
        val connection = URL(if (method == "PATCH") "$url?x-http-method-override=PATCH" else url).openConnection() as HttpURLConnection
        try {
            // HttpURLConnection has no PATCH; Firebase takes it this way
            if (method == "PATCH") {
                connection.requestMethod = "POST"
                connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            } else connection.requestMethod = method
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
