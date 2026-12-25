package app.olauncher.helper

import app.olauncher.ui.Style
import android.Manifest
import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import app.olauncher.data.MoodStore
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Who you were in touch with each day: calls from the call log (answered or made, and how long), and
 * messages from chat apps' notifications (WhatsApp, Messages, Signal and the like), as the
 * notification listener sees them. Kept on the phone: how many messages each person sent, as the
 * notification names them, and how many people in all; never what was said. Fills in the People
 * stat by how many messages there were, from none to [MANY_MESSAGES] or more.
 */
object People {

    /**
     * [from]: messages received, by who sent them (only from when names began being kept);
     * [talkedWith]: time on calls, by who.
     */
    class Day(
        val calls: Int, val talkMs: Long, val missed: Int, val received: Int, val sent: Int, val people: Int,
        val from: Map<String, Int> = emptyMap(), val talkedWith: Map<String, Long> = emptyMap(),
        /** Calls answered or made, by who (as [talkedWith] names them) */
        val callsWith: Map<String, Int> = emptyMap(),
    ) {
        val messages get() = received + sent
    }

    fun hasCallLog(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    /** When counting began: days before it aren't counted, as messages from then weren't seen */
    fun since(context: Context): LocalDate? = prefs(context).getString(SINCE, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun begin(context: Context) {
        if (!prefs(context).contains(SINCE)) prefs(context).edit().putString(SINCE, LocalDate.now().toString()).apply()
    }

    // --- Messages, from notifications ---

    /** A notification from a chat app: each new message in it counted once, by who sent it */
    fun record(context: Context, sbn: StatusBarNotification) {
        if (sbn.packageName !in APPS) return
        synchronized(LOCK) { recordLocked(context, sbn) }
    }

    private fun recordLocked(context: Context, sbn: StatusBarNotification) {
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (n.category == Notification.CATEGORY_CALL || n.category == Notification.CATEGORY_MISSED_CALL) return
        val extras = n.extras
        val apps = appNames(context)
        val self = extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()
            ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) personName(extras.get(Notification.EXTRA_MESSAGING_PERSON)) else null
        // time, sender (null for you), the text's code
        val messages = mutableListOf<Triple<Long, String?, String>>()
        @Suppress("DEPRECATION")
        val bundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!bundles.isNullOrEmpty()) {
            bundles.forEach { b ->
                val bundle = b as? Bundle ?: return@forEach
                val sender = bundle.getCharSequence("sender")?.toString()
                    ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) personName(bundle.get("sender_person")) else null
                val mine = sender == null || sender == self
                messages += Triple(bundle.getLong("time"), if (mine) null else sender, code(bundle.getCharSequence("text")?.toString().orEmpty()))
            }
        } else {
            // Without a list of messages it's only a message if it says so, not the app's own notices
            if (n.category != null && n.category != Notification.CATEGORY_MESSAGE) return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
            messages += Triple(n.`when`.takeIf { it > 0 } ?: sbn.postTime, title, code(extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()))
        }
        // The app itself ("WhatsApp: 5 new messages"), missed calls and the like aren't anyone
        messages.removeAll { (_, sender, _) -> sender != null && !isPerson(sender, apps) }
        if (messages.isEmpty()) return
        begin(context)
        val prefs = prefs(context)
        val seen = prefs.getString(SEEN, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val counts = prefs.getString(MESSAGES, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val now = System.currentTimeMillis()
        var changed = false
        messages.forEach { (time, sender, text) ->
            if (now - time > SEEN_MS) return@forEach
            val key = code(sbn.packageName + "|" + sender + "|" + time + "|" + text)
            if (seen.has(key)) return@forEach
            seen.put(key, time)
            val date = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString()
            val day = counts.optJSONObject(date) ?: JSONObject().also { counts.put(date, it) }
            if (sender == null) day.put("out", day.optInt("out") + 1)
            else {
                day.put("in", day.optInt("in") + 1)
                val who = day.optJSONArray("who") ?: JSONArray().also { day.put("who", it) }
                val person = code(nameKey(sender))
                if ((0 until who.length()).none { who.optString(it) == person }) who.put(person)
                // By name, to show who sends the most
                val name = sender.trim().take(MAX_NAME)
                val from = day.optJSONObject("from") ?: JSONObject().also { day.put("from", it) }
                from.put(name, from.optInt(name) + 1)
            }
            changed = true
        }
        if (!changed) return
        // Forgets messages seen long enough ago that they won't show again
        seen.keys().asSequence().toList().filter { now - seen.optLong(it) > SEEN_MS }.forEach { seen.remove(it) }
        val cutoff = LocalDate.now().minusDays(KEEP_DAYS).toString()
        counts.keys().asSequence().toList().filter { it < cutoff }.forEach { counts.remove(it) }
        prefs.edit().putString(SEEN, seen.toString()).putString(MESSAGES, counts.toString()).apply()
    }

    /**
     * Whether [name] is someone, not the chat app itself ([apps], and the usual names) or one of its
     * notices, like "Missed voice call" or "3 new messages"
     */
    fun isPerson(name: String, apps: Set<String> = emptySet()): Boolean {
        val key = nameKey(name)
        if (key.isEmpty() || key in APP_NAMES || key in apps) return false
        return NOT_PEOPLE.none { it.matches(key) }
    }

    /** The same name however it's written: case and spaces aside, so Mum on WhatsApp and Mum by text count together */
    fun nameKey(name: String) = name.trim().replace(SPACES, " ").lowercase()

    /** Compiled once: [nameKey] runs for every name of every day when people are counted */
    private val SPACES = Regex("\\s+")

    /** Names to go by, adding up spellings of the same name under the one used most */
    fun mergeNames(counts: Map<String, Int>): Map<String, Int> =
        counts.entries.groupBy { nameKey(it.key) }.values.associate { same ->
            same.maxByOrNull { it.value }!!.key.trim() to same.sumOf { it.value }
        }

    private fun appNames(context: Context): Set<String> = APPS.mapNotNull { pkg ->
        runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrNull()?.let(::nameKey)
    }.toSet()

    /** Takes out what was counted as people before [isPerson] kept them out */
    private fun cleanUp(context: Context) {
        val prefs = prefs(context)
        if (prefs.getBoolean(CLEANED, false)) return
        synchronized(LOCK) {
            val counts = prefs.getString(MESSAGES, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (counts != null) {
                val apps = appNames(context)
                counts.keys().forEach { date ->
                    val day = counts.optJSONObject(date) ?: return@forEach
                    val from = day.optJSONObject("from") ?: return@forEach
                    val gone = from.keys().asSequence().toList().filter { !isPerson(it, apps) }
                    if (gone.isEmpty()) return@forEach
                    val codes = gone.map { code(it.trim().lowercase()) }.toSet()
                    day.put("in", (day.optInt("in") - gone.sumOf { from.optInt(it) }).coerceAtLeast(0))
                    gone.forEach { from.remove(it) }
                    day.optJSONArray("who")?.let { who ->
                        day.put("who", JSONArray((0 until who.length()).map { who.optString(it) }.filter { it !in codes }))
                    }
                }
                prefs.edit().putString(MESSAGES, counts.toString()).apply()
            }
            prefs.edit().putBoolean(CLEANED, true).apply()
        }
    }

    private fun personName(person: Any?): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) (person as? Person)?.name?.toString() else null

    /** A short code for [text], so names and messages aren't kept */
    private fun code(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(("jl:" + text).toByteArray())
        return digest.take(5).joinToString("") { "%02x".format(it) }
    }

    // --- Calls, from the call log ---

    private class Calls(val count: Int, val ms: Long, val missed: Int, val who: Set<String>, val byName: Map<String, Long>, val countByName: Map<String, Int>)

    private val callsChanged = java.util.concurrent.atomic.AtomicInteger()
    private val callsWatched = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun watchCalls(context: Context): Boolean {
        if (callsWatched.get()) return true
        return runCatching {
            context.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true,
                object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        callsChanged.incrementAndGet()
                    }
                })
            callsWatched.set(true)
        }.isSuccess
    }

    private data class CallsAt(val from: LocalDate, val changed: Int, val zone: ZoneId)

    @Volatile private var callsKept: Pair<CallsAt, Map<LocalDate, Calls>>? = null

    private fun calls(context: Context, from: LocalDate): Map<LocalDate, Calls> {
        ReadInputs.note("calls") { hasCallLog(context) to callsChanged.get() }
        if (!hasCallLog(context)) return emptyMap()
        val watched = watchCalls(context)
        val at = CallsAt(from, callsChanged.get(), ZoneId.systemDefault())
        callsKept?.let { if (watched && it.first == at) return it.second }
        return readCalls(context, from)?.also { callsKept = at to it }.orEmpty()
    }

    private fun readCalls(context: Context, from: LocalDate, until: LocalDate? = null): Map<LocalDate, Calls>? {
        val start = from.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val end = until?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE
        val rows = mutableListOf<Triple<LocalDate, Pair<Int, Long>, String>>()
        val names = mutableListOf<String>()
        val read = runCatching {
            context.contentResolver.query(CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER),
                "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.DATE} < ?", arrayOf(start.toString(), end.toString()), null)?.use { c ->
                while (c.moveToNext()) {
                    val date = Instant.ofEpochMilli(c.getLong(0)).atZone(ZoneId.systemDefault()).toLocalDate()
                    val shown = (c.getString(3)?.takeIf { it.isNotBlank() } ?: c.getString(4).orEmpty()).trim()
                    rows += Triple(date, c.getInt(2) to c.getLong(1) * 1000, code(nameKey(shown)))
                    names += shown.take(MAX_NAME)
                }
            }
        }.getOrNull()
        if (read == null) return null
        return rows.zip(names).groupBy { it.first.first }.mapValues { (_, list) ->
            val talked = list.filter { (row, _) -> row.second.second > 0 && row.second.first in setOf(CallLog.Calls.INCOMING_TYPE, CallLog.Calls.OUTGOING_TYPE) }
            Calls(talked.size, talked.sumOf { it.first.second.second }, list.count { it.first.second.first == CallLog.Calls.MISSED_TYPE },
                talked.map { it.first.third }.toSet(),
                talked.groupBy({ it.second }, { it.first.second.second }).mapValues { (_, ms) -> ms.sum() },
                talked.groupingBy { it.second }.eachCount())
        }
    }

    // --- Days ---

    fun days(context: Context): Map<LocalDate, Day> {
        val since = since(context) ?: return emptyMap()
        val text = prefs(context).getString(MESSAGES, null)
        val counts = text?.let { messagesCache.get(it) { saved -> runCatching { JSONObject(saved) }.getOrNull() } } ?: JSONObject()
        val calls = calls(context, since)
        val today = LocalDate.now()
        kept?.let { if (it.text === text && it.calls === calls && it.since == since && it.today == today) return it.days }
        return generateSequence(since) { it.plusDays(1) }.takeWhile { it <= today }.associateWith { date ->
            read(counts.optJSONObject(date.toString()), calls[date])
        }.also { kept = Kept(text, calls, since, today, it) }
    }

    private fun read(m: JSONObject?, c: Calls?): Day {
        val who = (m?.optJSONArray("who")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()) + c?.who.orEmpty()
        val from = m?.optJSONObject("from")?.let { f -> mergeNames(f.keys().asSequence().associateWith { f.optInt(it) }) }.orEmpty()
        return Day(c?.count ?: 0, c?.ms ?: 0L, c?.missed ?: 0, m?.optInt("in") ?: 0, m?.optInt("out") ?: 0, who.toSet().size,
            from, c?.byName.orEmpty(), c?.countByName.orEmpty())
    }

    fun day(context: Context, date: LocalDate): Day? {
        val since = since(context) ?: return null
        if (date < since || date > LocalDate.now()) return null
        val text = prefs(context).getString(MESSAGES, null)
        val messages = text?.let {
            val known = messagesCache.known(it)
            if (known != null) known.value?.optJSONObject(date.toString()) else DayJson.of(it, date)
        }
        return read(messages, callsOn(context, since, date))
    }

    private fun callsOn(context: Context, since: LocalDate, date: LocalDate): Calls? {
        ReadInputs.note("calls") { hasCallLog(context) to callsChanged.get() }
        if (!hasCallLog(context)) return null
        val at = CallsAt(since, callsChanged.get(), ZoneId.systemDefault())
        callsKept?.let { if (callsWatched.get() && it.first == at) return it.second[date] }
        return readCalls(context, date, date.plusDays(1))?.get(date)
    }

    private class Kept(val text: String?, val calls: Map<LocalDate, Calls>, val since: LocalDate, val today: LocalDate, val days: Map<LocalDate, Day>)

    @Volatile private var kept: Kept? = null

    private val messagesCache = ParsedCache<JSONObject?>()

    /** Adds the People stat once there's something to count, and fills in its days by the messages */
    fun refresh(context: Context, force: Boolean = false) {
        // The call log needn't be read every time home shows
        val now = System.currentTimeMillis()
        if (!force && !needsUpgrade(context) && now - prefs(context).getLong(REFRESHED, 0L) < REFRESH_MS) return
        prefs(context).edit().putLong(REFRESHED, now).apply()
        Workload.track(context, Workload.PEOPLE) { refreshNow(context) }
    }

    private fun refreshNow(context: Context) {
        cleanUp(context)
        if (hasCallLog(context)) begin(context)
        if (since(context) == null) return
        val id = AutoStats.ensure(context, AutoStats.PEOPLE, NAME) { store ->
            store.addStat(NAME, COLOR, daily = false, scale = 5, question = "", labels = LABELS, inverted = false,
                phrases = emptyList(), medicine = false, nextDay = false)
        } ?: return
        val store = MoodStore(context)
        // It went by how many people at first; its words go with the messages now, unless they were changed
        store.load().stat(id)?.takeIf { it.labels == OLD_LABELS }?.let {
            store.editStat(id, it.name, it.color, it.daily, it.question, LABELS, it.inverted, it.phrases, it.medicine, it.nextDay)
        }
        // Every day, so the days from when it went by people go by messages too
        store.setFaces(id, days(context).mapValues { faceFor(it.value.messages) })
        prefs(context).edit().putString(GRADED_BY, BY_MESSAGES).apply()
    }

    /** Whether the stat's days and words still go by how many people, from before it went by messages */
    fun needsUpgrade(context: Context) = since(context) != null && prefs(context).getString(GRADED_BY, null) != BY_MESSAGES

    /** No messages is the saddest face, then up to [FEW_MESSAGES], [SOME_MESSAGES], [MANY_MESSAGES] and more */
    fun faceFor(messages: Int) = when {
        messages <= 0 -> MoodStore.SAD
        messages < FEW_MESSAGES -> MoodStore.MILDLY_SAD
        messages < SOME_MESSAGES -> MoodStore.NEUTRAL
        messages < MANY_MESSAGES -> MoodStore.MILDLY_HAPPY
        else -> MoodStore.HAPPY
    }

    const val FEW_MESSAGES = 10
    const val SOME_MESSAGES = 30
    const val MANY_MESSAGES = 60

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    const val NAME = "People"
    private val COLOR = Style.Palette.CORAL
    private val LABELS = listOf("No messages", "1–9", "10–29", "30–59", "60+")
    private val OLD_LABELS = listOf("No one", "1 person", "2 people", "3–4 people", "5+ people")
    private const val MAX_NAME = 40
    private val APPS = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "com.google.android.apps.messaging", "com.samsung.android.messaging",
        "org.thoughtcrime.securesms", "com.facebook.orca", "org.telegram.messenger", "com.discord",
    )
    private val APP_NAMES = setOf("whatsapp", "whatsapp business", "messages", "google messages", "samsung messages",
        "signal", "messenger", "telegram", "discord")
    private val NOT_PEOPLE = listOf(
        Regex("(missed|incoming|ongoing) (voice |video |group )?calls?.*"),
        Regex("\\d+ (new )?messages?( from \\d+ chats?)?"),
        Regex("you"),
    )
    private const val CLEANED = "cleanedApps"
    private val LOCK = Any()
    private const val PREFS = "people"
    private const val SINCE = "since"
    private const val REFRESHED = "refreshed"
    private const val GRADED_BY = "gradedBy"
    private const val BY_MESSAGES = "messages"
    private const val REFRESH_MS = 10 * 60_000L
    private const val SEEN = "seen"
    private const val MESSAGES = "messages"
    private const val SEEN_MS = 3 * 24 * 3_600_000L
    private const val KEEP_DAYS = 400L
}
