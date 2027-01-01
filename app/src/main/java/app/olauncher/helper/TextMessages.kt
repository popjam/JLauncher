package app.olauncher.helper

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CallLog
import androidx.core.content.ContextCompat
import app.olauncher.helper.TextRules.Msg
import org.json.JSONArray
import org.json.JSONObject

object TextMessages {

    private const val PREFS = "text_messages"
    private const val PATH = "assistant/texts"
    private const val MAX_ROWS = 5000
    private const val MAX_MMS = 300

    private const val INBOX = 1
    private const val SENT = 2
    private const val MMS_FROM = 137
    private const val MMS_TO = 151
    private const val MMS_SENT_TYPE = 128
    private const val MMS_RECEIVED_TYPE = 132
    private const val OWN_ADDRESS = "insert-address-token"

    private val SERVING = Any()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun on(context: Context) = prefs(context).getBoolean("on", false)

    fun allowed(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun setOn(context: Context, on: Boolean) {
        val app = context.applicationContext
        prefs(app).edit().putBoolean("on", on).commit()
        if (!on) Thread { runCatching { base(app)?.let { LockdownSync.request(app, "DELETE", "$it/$PATH.json", null) } } }.start()
    }

    private fun base(context: Context): String? =
        if (LockdownSync.linked(context)) "${LockdownSync.url(context)}/lockdown/${LockdownSync.key(context)}" else null

    fun serve(context: Context) {
        val app = context.applicationContext
        val base = base(app) ?: return
        synchronized(SERVING) {
            sweep(app)
            val text = LockdownSync.request(app, "GET", "$base/$PATH/ask.json", null)
            val asks = runCatching { JSONObject(text) }.getOrNull() ?: return
            asks.keys().asSequence().toList().forEach { id ->
                val o = asks.optJSONObject(id)
                val ask = o?.let { TextRules.ask(id, it.optLong("expiresAt"), it.optLong("since"), it.optString("with"), it.optInt("limit")) }
                val now = System.currentTimeMillis()
                val change = JSONObject().put("ask/$id", JSONObject.NULL)
                if (ask != null && !TextRules.expired(ask, now)) {
                    change.put("answer/$id", answer(app, ask, now))
                    keep(app, id, now)
                }
                LockdownSync.request(app, "PATCH", "$base/$PATH.json", change.toString())
            }
        }
    }

    private fun refused(now: Long, why: String) = JSONObject().put("at", now).put("ok", false).put("error", why)

    private fun answer(context: Context, ask: TextRules.Ask, now: Long): JSONObject = when {
        !LockdownSync.assistantOn(context) -> refused(now, "assistant-off")
        !on(context) -> refused(now, "off")
        !allowed(context) -> refused(now, "permission")
        else -> runCatching { read(context, ask, now) }.getOrElse { refused(now, "failed") }
    }

    private fun keep(context: Context, id: String, now: Long) {
        val p = prefs(context)
        p.edit().putStringSet("answered", p.getStringSet("answered", emptySet()).orEmpty() + "$id $now").commit()
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, now + TextRules.ANSWER_LIFE_MS, alarm(context)) }
    }

    private fun alarm(context: Context) = PendingIntent.getBroadcast(context, 0x7f3c0022, Intent(context, TextAnswerReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun sweep(context: Context, all: Boolean = false) {
        val app = context.applicationContext
        val p = prefs(app)
        val kept = p.getStringSet("answered", emptySet()).orEmpty()
        if (kept.isEmpty()) return
        val before = System.currentTimeMillis() - TextRules.ANSWER_LIFE_MS
        val old = kept.filter { all || (it.substringAfter(' ').toLongOrNull() ?: 0L) <= before }
        if (old.isEmpty()) return
        val base = base(app) ?: return
        val change = JSONObject()
        old.forEach { change.put("answer/${it.substringBefore(' ')}", JSONObject.NULL) }
        if (runCatching { LockdownSync.request(app, "PATCH", "$base/$PATH.json", change.toString()) }.isSuccess) {
            p.edit().putStringSet("answered", p.getStringSet("answered", emptySet()).orEmpty() - old.toSet()).commit()
        } else {
            val alarms = app.getSystemService(AlarmManager::class.java) ?: return
            runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + TextRules.ANSWER_LIFE_MS, alarm(app)) }
        }
    }

    private class Row(val sms: Boolean, val id: Long, val thread: Long, val at: Long, val mine: Boolean, val address: String, val body: String, val read: Boolean)

    private fun <T> query(context: Context, uri: String, columns: Array<String>, where: String?, order: String?, block: (Cursor) -> T): T {
        val cursor = context.contentResolver.query(Uri.parse(uri), columns, where, null, order) ?: error("no $uri")
        return cursor.use(block)
    }

    private fun sms(context: Context, where: String, most: Int): List<Row> =
        query(context, "content://sms", arrayOf("_id", "thread_id", "address", "date", "type", "body", "read"), where, "date DESC") { c ->
            ArrayList<Row>().apply {
                while (size < most && c.moveToNext()) add(Row(true, c.getLong(0), c.getLong(1), c.getLong(3), c.getInt(4) == SENT,
                    c.getString(2).orEmpty(), c.getString(5).orEmpty(), c.getInt(6) == 1))
            }
        }

    private fun mms(context: Context, where: String, most: Int): List<Row> =
        query(context, "content://mms", arrayOf("_id", "thread_id", "date", "msg_box", "read"), where, "date DESC") { c ->
            ArrayList<Row>().apply {
                while (size < most && c.moveToNext()) add(Row(false, c.getLong(0), c.getLong(1), c.getLong(2) * 1000, c.getInt(3) == SENT, "", "", c.getInt(4) == 1))
            }
        }

    private const val SMS_KINDS = "type IN ($INBOX, $SENT)"
    private const val MMS_KINDS = "msg_box IN ($INBOX, $SENT) AND m_type IN ($MMS_SENT_TYPE, $MMS_RECEIVED_TYPE)"

    private fun mmsPeople(context: Context, id: Long, mine: Boolean): List<String> =
        query(context, "content://mms/$id/addr", arrayOf("address", "type"), null, null) { c ->
            ArrayList<String>().apply {
                while (c.moveToNext()) {
                    val address = c.getString(0).orEmpty()
                    if (address.isNotEmpty() && address != OWN_ADDRESS && c.getInt(1) == if (mine) MMS_TO else MMS_FROM) add(address)
                }
            }
        }

    private fun mmsText(context: Context, id: Long): Pair<String, Boolean> =
        query(context, "content://mms/part", arrayOf("_id", "ct", "text", "_data"), "mid = $id", "seq") { c ->
            val text = StringBuilder()
            var picture = false
            while (c.moveToNext()) {
                val type = c.getString(1).orEmpty()
                if (type == "text/plain") {
                    val words = c.getString(2) ?: if (c.getString(3) == null) "" else runCatching {
                        context.contentResolver.openInputStream(Uri.parse("content://mms/part/${c.getLong(0)}"))
                            ?.use { it.readBytes().toString(Charsets.UTF_8) }
                    }.getOrNull().orEmpty()
                    if (words.isNotEmpty()) text.append(if (text.isEmpty()) "" else "\n").append(words)
                } else if (type != "application/smil") picture = true
            }
            text.toString() to picture
        }

    private fun threads(context: Context): Map<Long, List<String>> {
        val out = LinkedHashMap<Long, List<String>>()
        query(context, "content://sms", arrayOf("thread_id", "address"), SMS_KINDS, "date DESC") { c ->
            while (c.moveToNext()) {
                val address = c.getString(1).orEmpty()
                if (address.isNotEmpty() && c.getLong(0) !in out) out[c.getLong(0)] = listOf(address)
            }
        }
        val group = LinkedHashMap<Long, ArrayList<Row>>()
        mms(context, MMS_KINDS, MAX_ROWS).forEach { r -> group.getOrPut(r.thread) { ArrayList() }.let { if (it.size < 10) it.add(r) } }
        group.forEach { (thread, rows) ->
            val people = (out[thread].orEmpty() + rows.flatMap { mmsPeople(context, it.id, it.mine) }).distinctBy { TextRules.numberKey(it) }
            if (people.isNotEmpty()) out[thread] = people
        }
        return out
    }

    private fun names(context: Context): Map<String, String> {
        if (!People.hasCallLog(context)) return emptyMap()
        val out = HashMap<String, String>()
        runCatching {
            context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME), null, null,
                "${CallLog.Calls.DATE} DESC")?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1)
                    if (!name.isNullOrBlank()) out.putIfAbsent(TextRules.numberKey(c.getString(0).orEmpty()), name)
                }
            }
        }
        return out
    }

    private fun messages(context: Context, rows: List<Row>): List<Msg> = rows.map { r ->
        if (r.sms) Msg(r.thread, r.at, r.mine, r.address, r.body, read = r.read)
        else {
            val (text, picture) = mmsText(context, r.id)
            Msg(r.thread, r.at, r.mine, if (r.mine) "" else mmsPeople(context, r.id, false).firstOrNull().orEmpty(), text, picture, r.read)
        }
    }

    private fun json(m: Msg, shown: TextRules.Shown) = JSONObject().put("at", m.at).put("mine", m.mine).apply {
        if (shown.hidden) put("hidden", true) else put("text", shown.text)
        if (m.picture) put("picture", true)
        if (!m.mine && !m.read) put("unread", true)
    }

    private fun conversation(people: List<String>, names: Map<String, String>) = JSONObject()
        .put("people", JSONArray(people.map { p -> JSONObject().put("number", p).apply { names[TextRules.numberKey(p)]?.let { put("name", it) } } }))

    private fun read(context: Context, ask: TextRules.Ask, now: Long): JSONObject {
        val since = TextRules.since(ask, now)
        val names = names(context)
        val out = JSONObject().put("at", now).put("ok", true).put("since", since).put("names", People.hasCallLog(context))
        val threads = threads(context)
        if (ask.with.isNotEmpty()) {
            val found = TextRules.pick(ask.with, threads, names)
            if (found.size != 1) {
                return out.put("mode", if (found.isEmpty()) "none" else "several")
                    .put("conversations", JSONArray(found.take(TextRules.LIST_LIMIT).map { conversation(threads.getValue(it), names) }))
            }
            val thread = found.first()
            val rows = (sms(context, "$SMS_KINDS AND thread_id = $thread AND date >= $since", ask.limit + 1) +
                mms(context, "$MMS_KINDS AND thread_id = $thread AND date >= ${since / 1000}", ask.limit + 1)).sortedByDescending { it.at }
            val some = messages(context, rows.take(ask.limit)).reversed()
            val shown = TextRules.show(some)
            val people = threads.getValue(thread)
            return out.put("mode", "thread").put("more", rows.size > ask.limit).put("conversation", conversation(people, names))
                .put("messages", JSONArray(some.mapIndexed { i, m ->
                    json(m, shown[i]).apply { if (!m.mine && people.size > 1) put("from", names[TextRules.numberKey(m.from)] ?: m.from) }
                }))
        }
        val rows = (sms(context, "$SMS_KINDS AND date >= $since", MAX_ROWS) + mms(context, "$MMS_KINDS AND date >= ${since / 1000}", MAX_MMS))
            .sortedByDescending { it.at }
        val grouped = rows.groupBy { it.thread }.entries.toList()
        val some = grouped.take(ask.limit)
        val latest = some.map { (_, all) -> messages(context, all.take(5)) }
        val list = some.mapIndexed { i, (thread, all) ->
            val recent = latest[i].reversed()
            conversation(threads[thread] ?: listOfNotNull(all.firstOrNull { it.address.isNotEmpty() }?.address), names)
                .put("count", all.size)
                .put("unread", all.count { !it.mine && !it.read })
                .put("last", json(recent.last(), TextRules.show(recent).last()))
        }
        return out.put("mode", "list").put("more", grouped.size > ask.limit).put("conversations", JSONArray(list))
    }
}

class TextAnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                runCatching { TextMessages.sweep(app, true) }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
