package app.olauncher.helper

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import app.olauncher.BuildConfig
import app.olauncher.helper.NotificationRules.Entry
import app.olauncher.helper.NotificationRules.State
import app.olauncher.t3.BubbleHabits
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.Executors

object NotificationHistory {

    const val PREFS = "notification_history"
    private const val SHARE_PREFS = "notification_share"
    private const val PATH = "assistant/notifications"

    private val LOCK = Any()
    private val SHARING = Any()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "notification-share").apply { isDaemon = true } }
    private var store: Store? = null
    private val labels = HashMap<String, String>()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun sharing(context: Context) = context.applicationContext.getSharedPreferences(SHARE_PREFS, Context.MODE_PRIVATE)

    fun on(context: Context) = prefs(context).getBoolean("on", false)

    fun days(context: Context) = prefs(context).getInt("days", NotificationRules.KEEP_DAYS).coerceIn(NotificationRules.MIN_DAYS, NotificationRules.MAX_DAYS)

    fun leftOut(context: Context): Set<String> = prefs(context).getStringSet("leaveOut", emptySet()).orEmpty().toSet()

    fun setOn(context: Context, on: Boolean) {
        if (on == on(context)) return
        if (!on) sharing(context).edit().putBoolean("wipe", true).remove("since").commit()
        prefs(context).edit().putBoolean("on", on).commit()
        changed(context)
    }

    fun setDays(context: Context, days: Int) {
        prefs(context).edit().putInt("days", days).commit()
        changed(context)
    }

    fun setLeftOut(context: Context, apps: Collection<String>) {
        prefs(context).edit().putStringSet("leaveOut", apps.mapNotNull { packageOf(context, it) }.toSet()).commit()
        changed(context)
    }

    private fun changed(context: Context) {
        val app = context.applicationContext
        worker.execute { runCatching { share(app, true) } }
    }

    fun packageOf(context: Context, name: String): String? {
        val text = name.trim()
        if (text in leftOut(context)) return text
        if (text.contains('.') && runCatching { context.packageManager.getApplicationInfo(text, 0) }.isSuccess) return text
        return DefensiveCheck.launchable(context).entries.firstOrNull { it.key.equals(text, true) }?.value
            ?: runCatching { synchronized(LOCK) { db(context).packageNamed(text) } }.getOrNull()
    }

    fun noise(context: Context, days: Int): List<BubbleHabits.Noise> {
        if (!on(context)) return emptyList()
        return synchronized(LOCK) { db(context).noise(System.currentTimeMillis() - days * 24 * 60 * 60_000L) }
    }

    private fun active(context: Context) = on(context) && LockdownSync.linked(context)

    private fun db(context: Context): Store = store ?: Store(context.applicationContext).also { store = it }

    private fun salt(context: Context): ByteArray = synchronized(LOCK) {
        val s = sharing(context)
        val kept = s.getString("salt", null) ?: ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            .also { s.edit().putString("salt", it).commit() }
        kept.toByteArray()
    }

    fun posted(context: Context, sbn: StatusBarNotification, ranking: NotificationListenerService.RankingMap?) {
        if (sbn.isOngoing || !sbn.isClearable || sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (!active(context) || NotificationRules.skipsApp(sbn.packageName, leftOut(context))) return
        record(context, read(context, sbn, ranking))
    }

    internal fun record(context: Context, raw: NotificationRules.Raw) {
        if (NotificationRules.skips(raw)) return
        val now = System.currentTimeMillis()
        val added = synchronized(LOCK) {
            if (!active(context) || NotificationRules.skipsApp(raw.pkg, leftOut(context))) return
            sharing(context).let { if (!it.contains("since")) it.edit().putLong("since", now).apply() }
            val salt = salt(context)
            val known = db(context).withKey(NotificationRules.mark(salt, raw.key))
            val ids = known.map { it.id }.toSet()
            val changed = NotificationRules.merge(known, raw, salt).filterNot { NotificationRules.expired(it.at, now, days(context)) }
            db(context).save(changed)
            changed.any { it.id !in ids }
        }
        if (added) shareLater(context, NotificationRules.SHARE_AFTER_MS)
    }

    fun removed(context: Context, key: String, reason: Int) {
        if (!active(context)) return
        val state = when (reason) {
            NotificationListenerService.REASON_CLICK -> State.OPENED
            NotificationListenerService.REASON_CANCEL, NotificationListenerService.REASON_CANCEL_ALL -> State.DISMISSED
            NotificationListenerService.REASON_SNOOZED -> State.SNOOZED
            else -> State.GONE
        }
        synchronized(LOCK) {
            val known = db(context).withKey(NotificationRules.mark(salt(context), key))
            db(context).save(known.mapNotNull { NotificationRules.gone(it, state, System.currentTimeMillis()) })
        }
    }

    fun connected(context: Context, showing: List<StatusBarNotification>, ranking: NotificationListenerService.RankingMap?) {
        if (!active(context)) return
        showing.forEach { runCatching { posted(context, it, ranking) } }
        val now = System.currentTimeMillis()
        val waiting = synchronized(LOCK) {
            val salt = salt(context)
            val keys = showing.map { NotificationRules.mark(salt, it.key) }.toSet()
            db(context).save(db(context).showing().filter { it.key !in keys }.mapNotNull { NotificationRules.gone(it, State.GONE, now) })
            db(context).unsent().isNotEmpty()
        }
        sharing(context).edit().remove("alarm").commit()
        if (waiting) shareLater(context, NotificationRules.SHARE_AFTER_MS)
    }

    private fun read(context: Context, sbn: StatusBarNotification, map: NotificationListenerService.RankingMap?): NotificationRules.Raw {
        val n = sbn.notification
        val e = n.extras
        fun text(name: String) = e.getCharSequence(name)?.toString().orEmpty()
        val chat = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val me = chat?.user?.name?.toString()
        val messages = chat?.messages.orEmpty().mapNotNull { m ->
            val sender = m.person?.name?.toString()
            if (sender == null || sender == me) null else NotificationRules.Message(m.timestamp, sender, m.text?.toString() ?: "(attachment)")
        }
        val lines = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.mapNotNull { it?.toString() }.orEmpty()
        val short = text(Notification.EXTRA_TEXT)
        val big = text(Notification.EXTRA_BIG_TEXT)
        val body = listOf(big, lines.joinToString("\n"), short).maxByOrNull { it.length }.orEmpty()
        val title = text(Notification.EXTRA_TITLE).ifEmpty { text(Notification.EXTRA_TITLE_BIG) }
        val extra = listOf(text(Notification.EXTRA_SUB_TEXT), text(Notification.EXTRA_SUMMARY_TEXT), text(Notification.EXTRA_INFO_TEXT)) +
            n.actions.orEmpty().mapNotNull { it?.title?.toString() }
        val whole = extra + listOf(short, big, text(Notification.EXTRA_TITLE_BIG), n.tickerText?.toString().orEmpty()) + lines
        val onlyMine = messages.isEmpty() && !chat?.messages.isNullOrEmpty()
        return NotificationRules.Raw(
            pkg = sbn.packageName,
            app = label(context, sbn.packageName),
            key = sbn.key,
            at = sbn.postTime,
            title = title,
            text = body,
            others = if (messages.isEmpty()) whole else extra,
            conversation = chat?.conversationTitle?.toString(),
            messages = messages,
            ongoing = sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            clearable = sbn.isClearable,
            summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            moving = onlyMine || e.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 || e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) ||
                e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) || e.containsKey(Notification.EXTRA_MEDIA_SESSION),
            category = n.category,
            sensitive = sensitive(sbn, map, listOf(title, body, short)),
        )
    }

    private fun sensitive(sbn: StatusBarNotification, map: NotificationListenerService.RankingMap?, texts: List<String>): Boolean {
        if (sbn.notification.visibility == Notification.VISIBILITY_SECRET) return true
        val redacted = REDACTED
        if (redacted != null && texts.any { it == redacted }) return true
        val ranking = NotificationListenerService.Ranking()
        if (map?.getRanking(sbn.key, ranking) != true) return false
        if (ranking.lockscreenVisibilityOverride == Notification.VISIBILITY_SECRET) return true
        if (ranking.channel?.lockscreenVisibility == Notification.VISIBILITY_SECRET) return true
        return Build.VERSION.SDK_INT >= 35 && SENSITIVE?.let { runCatching { it.invoke(ranking) as? Boolean }.getOrNull() } == true
    }

    private val SENSITIVE by lazy {
        runCatching { NotificationListenerService.Ranking::class.java.getMethod("hasSensitiveContent") }.getOrNull()
    }

    private val REDACTED: String? by lazy {
        val system = android.content.res.Resources.getSystem()
        runCatching { system.getString(system.getIdentifier("redacted_notification_message", "string", "android")) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun label(context: Context, pkg: String): String = synchronized(labels) {
        labels.getOrPut(pkg) {
            runCatching { context.packageManager.let { pm -> pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg)
        }
    }

    private fun shareLater(context: Context, after: Long) {
        val s = sharing(context)
        val now = System.currentTimeMillis()
        if (s.getLong("alarm", 0L) in now..now + 5 * 60 * 60_000L) return
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, now + after, alarm(context)) }
            .onSuccess { s.edit().putLong("alarm", now + after).apply() }
    }

    private fun alarm(context: Context) = PendingIntent.getBroadcast(context, 0x7f3c0021, Intent(context, NotificationShareReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun alarmRang(context: Context) {
        sharing(context).edit().remove("alarm").commit()
        share(context, true)
    }

    fun share(context: Context, now: Boolean = false) {
        synchronized(SHARING) { shareLocked(context.applicationContext, now) }
    }

    private fun shareLocked(context: Context, force: Boolean) {
        val s = sharing(context)
        val now = System.currentTimeMillis()
        val on = on(context)
        val wipe = s.getBoolean("wipe", false)
        if (!on && !wipe) return
        if (!force && now - s.getLong("tried", 0L) in 0 until NotificationRules.SHARE_EVERY_MS) return
        if (!LockdownSync.linked(context)) {
            if (wipe) synchronized(LOCK) { db(context).clear() }
            return
        }
        val base = "${LockdownSync.url(context)}/lockdown/${LockdownSync.key(context)}"
        val target = NotificationRules.mark(salt(context), base)
        val whole = wipe || s.getString("target", null) != target
        if (on && !s.contains("since")) s.edit().putLong("since", now).commit()
        val rows = synchronized(LOCK) {
            if (wipe) db(context).clear()
            db(context).sweep(now, days(context), leftOut(context))
            if (whole) db(context).all() else db(context).unsent()
        }
        val meta = JSONObject().put("on", on).put("access", Spending.isEnabled(context)).put("days", days(context))
            .put("leftOut", JSONArray(leftOut(context).sorted())).put("since", if (on) s.getLong("since", now) else 0L)
        val same = s.getString("meta", null) == meta.toString()
        if (rows.isEmpty() && same && !whole && now - s.getLong("sent", 0L) in 0 until NotificationRules.STILL_HERE_MS) return
        val sent = runCatching {
            val known = JSONObject(meta.toString()).put("at", now)
            if (whole) {
                val items = JSONObject()
                rows.filter { !it.dead }.forEach { items.put(it.entry.id, json(it.entry)) }
                LockdownSync.request(context, "PUT", "$base/$PATH.json", JSONObject().put("meta", known).put("items", items).toString())
            } else {
                val body = JSONObject().put("meta", known)
                rows.forEach { body.put("items/${it.entry.id}", if (it.dead) JSONObject.NULL else json(it.entry)) }
                LockdownSync.request(context, "PATCH", "$base/$PATH.json", body.toString())
            }
        }.isSuccess
        val failures = if (sent) 0 else s.getInt("failures", 0) + 1
        val e = s.edit().putLong("tried", now).putInt("failures", failures)
        if (sent) {
            e.putLong("sent", now).putString("meta", meta.toString()).putString("target", target).remove("alarm")
            if (wipe) e.remove("wipe")
            runCatching { context.getSystemService(AlarmManager::class.java)?.cancel(alarm(context)) }
        }
        e.commit()
        val left = synchronized(LOCK) {
            if (sent && rows.isNotEmpty()) db(context).sent(rows)
            db(context).hasNew()
        }
        if (!sent) shareLater(context, NotificationRules.retryAfter(failures))
        else if (left) shareLater(context, NotificationRules.SHARE_AFTER_MS)
    }

    private fun json(e: Entry) = JSONObject().put("pkg", e.pkg).put("app", e.app).put("at", e.at).put("state", e.state.wire).apply {
        if (e.hidden) put("hidden", true) else put("title", e.title).put("text", e.text)
        if (e.updated > e.at) put("updated", e.updated)
        if (e.goneAt > 0) put("goneAt", e.goneAt)
    }

    private class Row(val entry: Entry, val dirty: Int, val dead: Boolean)

    private class Store(context: Context) : SQLiteOpenHelper(context, File(context.noBackupFilesDir, "notifications.db").path, null, 1) {

        override fun onConfigure(db: SQLiteDatabase) {
            db.rawQuery("PRAGMA secure_delete=ON", null).use { it.moveToFirst() }
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE n (id TEXT PRIMARY KEY, k TEXT, chat INTEGER, pkg TEXT, app TEXT, title TEXT, body TEXT, at INTEGER, upd INTEGER, " +
                "state TEXT, gone INTEGER, hidden INTEGER, dirty INTEGER, dead INTEGER, fresh INTEGER)")
            db.execSQL("CREATE INDEX n_k ON n (k)")
        }

        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
            db.execSQL("DROP TABLE IF EXISTS n")
            onCreate(db)
        }

        private fun rows(where: String, vararg args: String): List<Row> =
            readableDatabase.rawQuery("SELECT id, k, chat, pkg, app, title, body, at, upd, state, gone, hidden, dirty, dead FROM n WHERE $where", args)
                .use { c -> ArrayList<Row>().apply { while (c.moveToNext()) add(row(c)) } }

        private fun row(c: Cursor) = Row(
            Entry(c.getString(0), c.getString(1), c.getInt(2) == 1, c.getString(3), c.getString(4), c.getString(5), c.getString(6), c.getLong(7), c.getLong(8),
                State.entries.firstOrNull { it.wire == c.getString(9) } ?: State.GONE, c.getLong(10), c.getInt(11) == 1),
            c.getInt(12), c.getInt(13) == 1)

        fun withKey(key: String) = rows("k = ? AND dead = 0", key).map { it.entry }

        fun showing() = rows("state = 'showing' AND dead = 0").map { it.entry }

        fun unsent() = rows("dirty > 0")

        fun all() = rows("1")

        fun hasNew() = readableDatabase.rawQuery("SELECT 1 FROM n WHERE fresh = 1 LIMIT 1", null).use { it.moveToFirst() }

        fun packageNamed(name: String) = readableDatabase.rawQuery("SELECT pkg FROM n WHERE app = ? COLLATE NOCASE LIMIT 1", arrayOf(name))
            .use { if (it.moveToFirst()) it.getString(0) else null }

        fun noise(since: Long): List<BubbleHabits.Noise> =
            readableDatabase.rawQuery("SELECT app, COUNT(*), SUM(state = 'opened'), SUM(state = 'dismissed') FROM n WHERE dead = 0 AND hidden = 0 AND at >= ? GROUP BY pkg", arrayOf(since.toString()))
                .use { c -> ArrayList<BubbleHabits.Noise>().apply { while (c.moveToNext()) add(BubbleHabits.Noise(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3))) } }

        private fun together(block: (SQLiteDatabase) -> Unit) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                block(db)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

        fun save(entries: List<Entry>) {
            if (entries.isEmpty()) return
            together { db ->
                entries.forEach { e ->
                    val values = ContentValues().apply {
                        put("k", e.key); put("chat", if (e.chat) 1 else 0); put("pkg", e.pkg); put("app", e.app); put("title", e.title); put("body", e.text)
                        put("at", e.at); put("upd", e.updated); put("state", e.state.wire); put("gone", e.goneAt); put("hidden", if (e.hidden) 1 else 0)
                    }
                    if (db.update("n", values, "id = ?", arrayOf(e.id)) > 0) db.execSQL("UPDATE n SET dirty = dirty + 1, dead = 0 WHERE id = ?", arrayOf(e.id))
                    else db.insert("n", null, values.apply { put("id", e.id); put("dirty", 1); put("dead", 0); put("fresh", 1) })
                }
            }
        }

        fun sweep(now: Long, days: Int, leftOut: Set<String>) {
            val live = readableDatabase.rawQuery("SELECT id, pkg, at FROM n WHERE dead = 0 ORDER BY at DESC", null)
                .use { c -> ArrayList<Triple<String, String, Long>>().apply { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getLong(2))) } }
            val drop = live.filterIndexed { i, (_, pkg, at) ->
                i >= NotificationRules.MAX_ENTRIES || pkg in leftOut || NotificationRules.expired(at, now, days)
            }
            if (drop.isEmpty()) return
            together { db ->
                drop.forEach { (id) -> db.execSQL("UPDATE n SET title = '', body = '', app = '', dead = 1, fresh = 0, dirty = dirty + 1 WHERE id = ?", arrayOf(id)) }
            }
        }

        fun sent(rows: List<Row>) = together { db ->
            rows.forEach { r ->
                val args = arrayOf<Any>(r.entry.id, r.dirty)
                if (r.dead) db.execSQL("DELETE FROM n WHERE id = ? AND dirty = ?", args)
                else db.execSQL("UPDATE n SET dirty = 0, fresh = 0 WHERE id = ? AND dirty = ?", args)
            }
        }

        fun clear() = writableDatabase.execSQL("DELETE FROM n")
    }
}

class NotificationShareReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                Workload.track(app, Workload.NOTIFICATIONS) { runCatching { NotificationHistory.alarmRang(app) } }
            } finally {
                pending.finish()
            }
        }.start()
    }
}

class NotificationTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val app = context.applicationContext
        val pkg = intent.getStringExtra("pkg") ?: "com.example.made.up"
        val key = intent.getStringExtra("key") ?: "test|$pkg|${System.nanoTime()}"
        val pending = goAsync()
        Thread {
            try {
                if (intent.getBooleanExtra("share", false)) NotificationHistory.alarmRang(app)
                else if (intent.hasExtra("remove")) NotificationHistory.removed(app, key, intent.getIntExtra("remove", 0))
                else NotificationHistory.record(app, NotificationRules.Raw(
                    pkg = pkg, app = intent.getStringExtra("app") ?: pkg, key = key,
                    at = System.currentTimeMillis() - intent.getIntExtra("agoMinutes", 0) * 60_000L,
                    title = intent.getStringExtra("title").orEmpty(), text = intent.getStringExtra("text").orEmpty(),
                    sensitive = intent.getBooleanExtra("sensitive", false), ongoing = intent.getBooleanExtra("ongoing", false),
                ))
            } finally {
                pending.finish()
            }
        }.start()
    }
}
