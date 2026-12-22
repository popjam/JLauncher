package app.olauncher.helper

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.olauncher.MainActivity
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.ui.LockdownGate
import org.json.JSONArray
import org.json.JSONObject

/**
 * Notices the Mac app stopping during lockdown (killed in Activity Monitor, say). The Mac writes a
 * heartbeat every minute while its lockdown is on ([MacHeartbeat]); it says when it goes to sleep or
 * shuts down (/mac/sleep {at, kind}), and after an unclean exit it reports it when it starts again
 * (/mac/events/<pushId> {id, type "unclean", since, at, locked}).
 *
 * Looked at only when the phone has just read the Mac's side ([LockdownSync.pull], while the phone is
 * in use): no alarms or polling of its own. When the Mac's lockdown is on and its last heartbeat is
 * over [MacHeartbeat.MAX_GAP_MS] old (and it isn't asleep), it shows a notification once, keeps the
 * stretch in its log, and the Lockdown page's Mac row says since when it's been offline.
 */
object MacWatch {

    private const val PREFS = "mac_watch"
    private const val CHANNEL = "mac_watch_w"
    private const val NOTIFICATION_ID = 7311

    /** How long the log keeps stretches */
    private const val KEEP_MS = 400L * 24 * 60 * 60_000L

    /** One stretch the Mac was stopped during lockdown; [end] 0 while it still is. [unclean]: the Mac said it was stopped. */
    data class Outage(val start: Long, val end: Long, val unclean: Boolean = false) {
        val open get() = end == 0L
        fun json(): JSONArray = JSONArray().put(start).put(end).put(if (unclean) 1 else 0)
    }

    fun decode(text: String?): List<Outage> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONArray(i) ?: return@mapNotNull null
            Outage(o.optLong(0), o.optLong(1), o.optInt(2) == 1).takeIf { it.start > 0L }
        }.sortedBy { it.start }
    }.getOrDefault(emptyList())

    fun encode(list: List<Outage>): String = JSONArray().apply { list.forEach { put(it.json()) } }.toString()

    /** What the Mac's side says now */
    data class Seen(val heartbeat: Long, val sleepAt: Long, val alive: List<Pair<Long, Long>>)

    /** Whether the Mac said it went to sleep or shut down after its last heartbeat */
    fun asleep(seen: Seen) = seen.sleepAt > 0L && seen.sleepAt >= seen.heartbeat

    /** Whether the Mac counts as stopped: its lockdown on, a heartbeat seen before but none for over [maxGap], and not asleep */
    fun stopped(seen: Seen, macLocked: Boolean, now: Long, maxGap: Long = MacHeartbeat.MAX_GAP_MS) =
        macLocked && seen.heartbeat > 0L && now - seen.heartbeat > maxGap && !asleep(seen)

    /**
     * The log after looking at [seen] [now]: a new stretch from the last heartbeat when the Mac is
     * stopped and none is open; the open one ended (when the Mac's heartbeats came back, or the last
     * one) when it isn't. Returns the log and whether a new stretch started.
     */
    fun step(log: List<Outage>, seen: Seen, macLocked: Boolean, now: Long): Pair<List<Outage>, Boolean> {
        val open = log.lastOrNull()?.takeIf { it.open }
        val isStopped = stopped(seen, macLocked, now)
        val out = log.toMutableList()
        if (open != null && (!isStopped || seen.heartbeat > open.start)) {
            // Back (or back and gone again): ended where its heartbeats started again
            // (or now, when lockdown ended with no heartbeat since)
            val back = seen.alive.map { it.first }.filter { it > open.start }.minOrNull()
                ?: seen.heartbeat.takeIf { it > open.start } ?: now
            out[out.lastIndex] = open.copy(end = maxOf(open.start, minOf(back, now)))
        }
        val started = isStopped && (open == null || seen.heartbeat > open.start)
        if (started) out += Outage(seen.heartbeat, 0L)
        return out.filter { it.open || it.end > now - KEEP_MS } to started
    }

    /** An unclean exit the Mac reported */
    data class Event(val pushId: String, val id: String, val since: Long, val at: Long, val locked: Boolean)

    fun events(json: JSONObject?): List<Event> = json?.keys()?.asSequence()?.toList()?.sorted()?.mapNotNull { pushId ->
        val o = json.optJSONObject(pushId) ?: return@mapNotNull null
        if (o.optString("type") != "unclean") return@mapNotNull null
        Event(pushId, o.optString("id").ifEmpty { pushId }, o.optLong("since"), o.optLong("at"), o.optBoolean("locked"))
    }.orEmpty()

    /**
     * The log with an unclean exit during lockdown in it: a stretch it falls in (the phone noticed) is
     * marked as one; otherwise it's added. Whether it was new to the log.
     */
    fun addUnclean(log: List<Outage>, event: Event): Pair<List<Outage>, Boolean> {
        if (!event.locked || event.since <= 0L || event.at < event.since) return log to false
        val i = log.indexOfFirst { it.start <= event.at && (it.open || it.end >= event.since) }
        if (i >= 0) return log.toMutableList().also { it[i] = it[i].copy(unclean = true) } to false
        return (log + Outage(event.since, event.at, unclean = true)).sortedBy { it.start } to true
    }

    private fun store(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun log(context: Context): List<Outage> = decode(store(context).getString("log", null))

    /** Since when the Mac has been stopped during lockdown, or null */
    fun offlineSince(context: Context): Long? = log(context).lastOrNull()?.takeIf { it.open }?.start

    /** Looks at the Mac's side just read ([mac] is /mac). On the main thread. */
    fun check(context: Context, mac: JSONObject?) {
        mac ?: return
        val app = context.applicationContext
        if (!Lockdown.macPaired(app)) return
        val now = System.currentTimeMillis()
        val seen = Seen(mac.optLong("heartbeat"), mac.optJSONObject("sleep")?.optLong("at") ?: 0L,
            MacHeartbeat.decode(mac.optJSONArray("alive")?.toString()))
        val macLocked = Lockdown.isOn(app, Prefs(app), Lockdown.Device.MAC)
        val s = store(app)
        var (log, started) = step(log(app), seen, macLocked, now)
        // Unclean exits the Mac reported, each once
        val events = events(mac.optJSONObject("events"))
        val taken = runCatching { JSONArray(s.getString("taken", "[]")) }.getOrDefault(JSONArray())
            .let { a -> (0 until a.length()).map { a.getString(it) } }
        var reported = false
        events.filter { it.id !in taken }.forEach { e ->
            val (next, added) = addUnclean(log, e)
            log = next
            reported = reported || added
        }
        s.edit().putString("log", encode(log))
            .putString("taken", JSONArray((taken + events.map { it.id }).distinct().takeLast(100)).toString()).apply()
        if (events.isNotEmpty()) {
            val body = JSONObject().apply { events.forEach { put(it.pushId, JSONObject.NULL) } }
            val url = "${LockdownSync.url(app)}/lockdown/${LockdownSync.key(app)}/mac/events.json"
            kotlin.concurrent.thread { runCatching { LockdownSync.request(app, "PATCH", url, body.toString()) } }
        }
        val open = log.lastOrNull()?.takeIf { it.open }
        when {
            started && open != null -> notify(app, app.getString(R.string.mac_stopped_title),
                app.getString(R.string.mac_offline_since, LockdownGate.time(app, open.start)))
            reported -> notify(app, app.getString(R.string.mac_stopped_title), app.getString(R.string.mac_was_stopped))
            open == null -> cancel(app)
        }
    }

    private fun notify(context: Context, title: String, text: String) {
        if (!LockdownSystem.canNotify(context)) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.deleteNotificationChannel("mac_watch")
        manager.createNotificationChannel(app.olauncher.t3.T3Push.lit(NotificationChannel(CHANNEL, context.getString(R.string.mac_watch_channel), NotificationManager.IMPORTANCE_DEFAULT)))
        val open = PendingIntent.getActivity(context, 3, OwnIntents.marked(context, Intent(context, MainActivity::class.java)).putExtra(LockdownSystem.EXTRA_OPEN, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_lock)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, n) }
    }

    private fun cancel(context: Context) {
        runCatching { (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID) }
    }
}
