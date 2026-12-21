package app.olauncher.helper

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.assistant.AssistantRules
import app.olauncher.assistant.AssistantSync
import app.olauncher.data.MoodStore
import java.time.LocalDate
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * The journal on the Mac: every note, its mood and its summary copied to lockdown's database, and
 * notes written on the Mac taken in. Only while the Mac is switched on (Lockdown › Devices › Mac).
 *
 * - /lockdown/<key>/journal/notes/<date> is this phone's copy of a note: "t" its text, "m" the day's
 *   mood (0 happy to 4 sad), "s" its summary ([JournalSummaries]), "e" the last Mac edit taken into it.
 *   Sent when a note changes, only the notes that changed.
 * - /lockdown/<key>/mac/journal/<pushId> is a note written on the Mac: "id", "date", "t" the whole new
 *   text, "b" the text it was written over. Taken in when the phone reads the Mac's side
 *   ([LockdownSync.pull]) and then removed. If the note changed here meanwhile, both are kept: the
 *   phone's, then the Mac's.
 *
 * The notes are kept apart from the rest of /lockdown/<key>, which the phone reads whole every minute.
 */
object JournalSync {

    private const val PREFS = "journal_sync"
    private const val SEND_DELAY_MS = 2_000L

    private fun store(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(context: Context) = LockdownSync.linked(context) && (LockdownSync.deviceOn(context, Lockdown.Device.MAC) || LockdownSync.assistantOn(context))

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** One at a time, off the main thread */
    private val work = Executors.newSingleThreadExecutor()

    private var pending: Context? = null
    private val sendSoon = Runnable { pending?.let { send(it) } }

    /** The stats were saved: the notes that changed are sent shortly (several saves in a row, once) */
    fun changed(context: Context) {
        if (!isOn(context)) return
        pending = context.applicationContext
        main.removeCallbacks(sendSoon)
        main.postDelayed(sendSoon, SEND_DELAY_MS)
    }

    /** Sends the notes that differ from what was last sent */
    fun send(context: Context) {
        val app = context.applicationContext
        if (!isOn(app)) return
        work.execute { runCatching { sendNow(app) } }
    }

    /** What's sent for each day with a note: the date to its copy */
    internal fun copies(days: Map<String, MoodStore.Day>, summary: (LocalDate, String) -> String?, edits: Map<String, String>): Map<String, JSONObject> =
        days.mapNotNull { (key, day) ->
            val note = day.note
            if (note.isNullOrBlank()) return@mapNotNull null
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
            key to JSONObject().apply {
                put("t", note)
                day.mood?.let { put("m", it) }
                summary(date, note)?.let { put("s", it) }
                edits[key]?.let { put("e", it) }
            }
        }.toMap()

    /** The write that brings the database's copy from [sent] (date to fingerprint) to [now]: changed notes, and nulls for removed ones */
    internal fun changes(now: Map<String, JSONObject>, sent: Map<String, String>): JSONObject = JSONObject().apply {
        now.forEach { (date, copy) -> if (sent[date] != fingerprint(copy)) put(date, copy) }
        sent.keys.filter { it !in now }.forEach { put(it, JSONObject.NULL) }
    }

    internal fun fingerprint(copy: JSONObject) = copy.toString().hashCode().toString()

    @Synchronized
    private fun sendNow(app: Context) {
        val s = store(app)
        val key = LockdownSync.key(app)
        // A new pairing has none of the notes yet
        val sent = if (s.getString("key", null) == key) readMap(s.getString("sent", null)) else emptyMap()
        val now = copies(MoodStore(app).load().days, { date, note -> JournalSummaries.get(app, date, note) }, readMap(s.getString("edits", null)))
        val body = changes(now, sent)
        if (body.length() == 0) return
        LockdownSync.request(app, "PATCH", "${LockdownSync.url(app)}/lockdown/$key/journal/notes.json", body.toString())
        s.edit().putString("key", key).putString("sent", JSONObject(now.mapValues { fingerprint(it.value) }).toString()).apply()
    }

    // --- Notes written on the Mac ---

    /** A note written on the Mac */
    internal class Edit(val pushId: String, val id: String, val date: LocalDate, val text: String, val base: String, val from: String = "")

    internal fun edits(json: JSONObject?): List<Edit> = json?.keys()?.asSequence()?.toList()?.sorted()?.mapNotNull { pushId ->
        val o = json.optJSONObject(pushId) ?: return@mapNotNull null
        val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: return@mapNotNull null
        Edit(pushId, o.optString("id").ifEmpty { pushId }, date, o.optString("t"), o.optString("b"), o.optString("from"))
    }.orEmpty()

    /**
     * The note after the Mac's [text], written over [base], goes into [current]. The Mac's when the note
     * is as the Mac saw it; when the phone only added to the end (or start) of that since, the Mac's with
     * the phone's addition; otherwise both (the phone's, then the Mac's). Compared as [MoodStore] keeps
     * notes ([MoodStore.sanitizeNote]). Null removes the note.
     */
    internal fun merge(current: String, base: String, text: String): String? {
        val c = clean(current)
        val b = clean(base)
        val t = clean(text)
        return when {
            c == t -> current
            c == b -> t.ifEmpty { null }
            t.isEmpty() -> current
            c.isEmpty() -> t
            b.isNotEmpty() && c.startsWith(b) -> t + c.substring(b.length)
            // Also a later Mac edit of its part, after one kept beside the phone's
            b.isNotEmpty() && c.endsWith(b) -> c.substring(0, c.length - b.length).trimEnd() + "\n\n" + t
            else -> c + "\n\n" + t
        }
    }

    private fun clean(note: String) = MoodStore.sanitizeNote(note).orEmpty()

    private val beforeListeners = mutableListOf<() -> Unit>()
    private val takenListeners = mutableListOf<(Set<LocalDate>) -> Unit>()

    /** [before] just before notes from the Mac go in (to save what's being typed), [taken] after, with the days changed; on the main thread */
    fun addListener(before: () -> Unit, taken: (Set<LocalDate>) -> Unit) {
        beforeListeners += before
        takenListeners += taken
    }

    fun removeListener(before: () -> Unit, taken: (Set<LocalDate>) -> Unit) {
        beforeListeners -= before
        takenListeners -= taken
    }

    /** Takes in the notes written on the Mac ([mac] is /mac), each once, and removes them from the database. On the main thread. */
    fun take(context: Context, mac: JSONObject?) {
        val list = edits(mac?.optJSONObject("journal"))
        if (list.isEmpty()) return
        val app = context.applicationContext
        val s = store(app)
        val done = readList(s.getString("taken", null)).toMutableList()
        val lastEdit = readMap(s.getString("edits", null)).toMutableMap()
        val moods = MoodStore(app)
        val toRemove = JSONObject()
        val changedDays = mutableSetOf<LocalDate>()
        // A note page open here saves what's typed first, so it goes in with the Mac's
        beforeListeners.toList().forEach { runCatching { it() } }
        val macOn = LockdownSync.deviceOn(app, Lockdown.Device.MAC)
        val assistantOn = LockdownSync.assistantOn(app)
        list.forEach { edit ->
            toRemove.put(edit.pushId, JSONObject.NULL)
            if (edit.id in done) return@forEach
            done += edit.id
            if (!AssistantRules.allowsAssistant(edit.from, assistantOn)) {
                AssistantSync.ignored(app, edit.id)
                return@forEach
            }
            if (edit.from != AssistantRules.FROM && !macOn) return@forEach
            val current = moods.getDay(edit.date)?.note.orEmpty()
            val merged = merge(current, edit.base, edit.text)
            if (merged != current) {
                moods.setNote(edit.date, merged)
                changedDays += edit.date
            }
            lastEdit[edit.date.toString()] = edit.id
        }
        s.edit().putString("taken", JSONArray(done.takeLast(200)).toString()).putString("edits", JSONObject(lastEdit as Map<*, *>).toString()).apply()
        changedDays.forEach { JournalSummaries.refreshLater(app, it) }
        if (changedDays.isNotEmpty()) takenListeners.toList().forEach { runCatching { it(changedDays) } }
        // The copies carry which edit they took, so the Mac sees its notes went in
        send(app)
        val url = "${LockdownSync.url(app)}/lockdown/${LockdownSync.key(app)}/mac/journal.json"
        work.execute { runCatching { LockdownSync.request(app, "PATCH", url, toRemove.toString()) } }
    }

    private fun readMap(text: String?): Map<String, String> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    private fun readList(text: String?): List<String> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())
}
