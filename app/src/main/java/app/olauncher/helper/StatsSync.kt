package app.olauncher.helper

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.R
import app.olauncher.assistant.AssistantRules
import app.olauncher.assistant.AssistantSync
import app.olauncher.data.MoodStore
import app.olauncher.data.Supplements
import app.olauncher.ui.StatIcons
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

/**
 * The stats on the Mac: its Days window and its daily check. Only while the Mac is switched on
 * (Lockdown › Devices › Mac), like [JournalSync]. The phone stays the owner of the data.
 *
 * - /lockdown/<key>/stats/defs is what the Mac needs to show and ask: "stats", the stats filled in by
 *   hand in the phone's order (mood first if it's first here), each {id, name, color "#RRGGBB", grid
 *   (its 11×11 pixel icon, rows joined by "\n"), faces (left to right), labels (left to right),
 *   daily, invert, medicine, q (the check's title for it, or empty)}; and "check", the daily check's
 *   rules {on, at (minutes past midnight), catchUp, catchUpUntil (minutes), today ("yyyy-MM-dd", the
 *   phone's date), zone, supNames (the supplements question's two answers)}.
 * - /lockdown/<key>/stats/days/<yyyy-MM-dd> is a day: {m: the mood's face or -1, v: {statId: face},
 *   c: the check is done, sq: the supplements question is asked that day, sc: its answer (changed)
 *   once given, at}. The last [DAYS] days on first link, then the days that change.
 * - /lockdown/<key>/mac/stats/<pushId> = {id, date, stat, face (-1 clears), at}: a face set on the Mac.
 * - /lockdown/<key>/mac/checks/<pushId> = {id, date, mood, values {statId: face}, note, sc, at}: the
 *   daily check done on the Mac. Its note is added to the end of the day's note; the phone then
 *   doesn't ask for that day.
 *
 * The Mac's writes are taken when the phone reads the Mac's side ([LockdownSync.pull]), each once by
 * its id (a retried write from the Mac is not applied twice), and removed.
 */
object StatsSync {

    private const val PREFS = "stats_sync"
    private const val SEND_DELAY_MS = 2_000L

    /** How many days are sent on first link */
    const val DAYS = 60L

    /** Faces set on the Mac for days further back than this are ignored */
    const val MAX_AGE_DAYS = 400L

    /** How long a check done on the Mac is remembered, so the phone doesn't ask for its day */
    private const val KEEP_CHECKED_DAYS = 14L

    private fun store(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(context: Context) = JournalSync.isOn(context)

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val work = Executors.newSingleThreadExecutor()

    private var pending: Context? = null
    private val sendSoon = Runnable { pending?.let { send(it) } }

    /** Called on the main thread after a check or faces from the Mac went in (Home hides its check-in) */
    var onTaken: (() -> Unit)? = null

    /** The stats were saved: what changed is sent shortly (several saves in a row, once) */
    fun changed(context: Context) {
        if (!isOn(context)) return
        pending = context.applicationContext
        main.removeCallbacks(sendSoon)
        main.postDelayed(sendSoon, SEND_DELAY_MS)
    }

    /** Sends the definitions and days that differ from what was last sent */
    fun send(context: Context) {
        val app = context.applicationContext
        if (!isOn(app)) return
        work.execute { runCatching { sendNow(app) } }
    }

    // --- What's sent ---

    /** One stat as the Mac shows it */
    internal class Def(
        val id: String, val name: String, val color: Int, val grid: String, val faces: List<Int>, val labels: List<String>,
        val daily: Boolean, val invert: Boolean, val medicine: Boolean, val question: String,
    ) {
        fun json(): JSONObject = JSONObject()
            .put("id", id).put("name", name).put("color", hex(color)).put("grid", grid)
            .put("faces", JSONArray(faces)).put("labels", JSONArray(labels))
            .put("daily", daily).put("invert", invert).put("medicine", medicine).put("q", question)
    }

    internal fun hex(color: Int) = String.format("#%06X", color and 0xFFFFFF)

    /** The check's rules, as the Mac follows them */
    internal fun checkJson(data: MoodStore.Data, today: LocalDate, zone: String, supNames: List<String>): JSONObject = JSONObject()
        .put("on", data.promptEnabled)
        .put("at", data.promptMinutes)
        .put("catchUp", data.catchUpEnabled)
        .put("catchUpUntil", data.catchUpMinutes)
        .put("today", today.toString())
        .put("zone", zone)
        .put("supNames", JSONArray(supNames))

    internal fun defsJson(defs: List<Def>, check: JSONObject): JSONObject =
        JSONObject().put("stats", JSONArray().apply { defs.forEach { put(it.json()) } }).put("check", check)

    /** The day as sent, without its time ("at" is added when it's sent, so it doesn't make every day look changed) */
    internal fun dayJson(data: MoodStore.Data, date: LocalDate, statIds: Set<String>): JSONObject {
        val day = data.days[date.toString()]
        val values = JSONObject()
        day?.values?.toSortedMap()?.forEach { (id, face) -> if (id in statIds) values.put(id, face) }
        return JSONObject()
            .put("m", day?.mood ?: -1)
            .put("v", values)
            .put("c", data.isComplete(date))
            .apply {
                if (Supplements.asked(data.supplements, date)) put("sq", true)
                day?.supplementsChanged?.let { put("sc", it) }
            }
    }

    /** The days sent: the last [DAYS] up to [today] */
    internal fun window(today: LocalDate): List<LocalDate> = (0 until DAYS).map { today.minusDays(it) }

    /** The write that brings the database from [sent] (date to fingerprint) to [now]: only the days that changed */
    internal fun changes(now: Map<String, JSONObject>, sent: Map<String, String>, at: Long): JSONObject = JSONObject().apply {
        now.forEach { (date, copy) -> if (sent[date] != fingerprint(copy)) put(date, JSONObject(copy.toString()).put("at", at)) }
    }

    internal fun fingerprint(copy: JSONObject) = copy.toString().hashCode().toString()

    /** The stats the Mac shows: the mood and those filled in by hand, in the phone's order */
    private fun defs(context: Context, data: MoodStore.Data): List<Def> = context.allStats(data)
        .filter { it.id == MoodStore.MOOD || (it.id != MoodStore.USAGE && handFilled(context, it)) }
        .map { stat ->
            Def(stat.id, stat.name, stat.themeColor, StatIcons.forStat(stat), stat.faces,
                stat.labels, stat.id == MoodStore.MOOD || data.stat(stat.id)?.daily == true, stat.inverted, stat.medicine, stat.question)
        }

    /** Filled in by hand: not one JLauncher fills in by itself (Sleep, Music, Money…) */
    private fun handFilled(context: Context, stat: StatInfo): Boolean {
        if (stat.kind == StatKind.MONEY) return false
        val key = AutoStats.keyOf(context, stat.id) ?: return true
        return key == AutoStats.BUSPIRONE
    }

    @Synchronized
    private fun sendNow(app: Context) {
        val s = store(app)
        val key = LockdownSync.key(app)
        val fresh = s.getString("key", null) != key
        val data = MoodStore(app).load()
        val today = LocalDate.now()
        val supNames = listOf(app.getString(R.string.supplement_checkin_same), app.getString(R.string.supplement_checkin_changed))
        val defs = defs(app, data)
        val defsBody = defsJson(defs, checkJson(data, today, ZoneId.systemDefault().id, supNames))
        val base = "${LockdownSync.url(app)}/lockdown/$key/stats"
        val defsPrint = fingerprint(defsBody)
        if (fresh || s.getString("defs", null) != defsPrint) {
            LockdownSync.request(app, "PUT", "$base/defs.json", defsBody.toString())
            s.edit().putString("key", key).putString("defs", defsPrint).apply()
            if (fresh) s.edit().remove("sent").apply()
        }
        val ids = defs.map { it.id }.toSet()
        val sent = if (fresh) emptyMap() else readMap(s.getString("sent", null))
        val now = window(today).associate { it.toString() to dayJson(data, it, ids) }
        val body = changes(now, sent, System.currentTimeMillis())
        if (body.length() > 0) LockdownSync.request(app, "PATCH", "$base/days.json", body.toString())
        // Days that fall out of the window are forgotten, so they're sent again if they change and come back (a restore)
        s.edit().putString("key", key).putString("sent", JSONObject(now.mapValues { fingerprint(it.value) } as Map<*, *>).toString()).apply()
    }

    // --- From the Mac ---

    /** A face set on the Mac; [face] null clears it */
    internal data class FaceEdit(val pushId: String, val id: String, val date: LocalDate, val stat: String, val face: Int?, val from: String = "")

    /** The daily check done on the Mac */
    internal data class Check(val pushId: String, val id: String, val date: LocalDate, val mood: Int?, val values: Map<String, Int>,
                              val note: String, val supplementsChanged: Boolean?, val from: String = "")

    private fun face(raw: Int): Int? = raw.takeIf { it in 0..4 }

    internal fun faceEdits(json: JSONObject?): List<FaceEdit> = json?.keys()?.asSequence()?.toList()?.sorted()?.mapNotNull { pushId ->
        val o = json.optJSONObject(pushId) ?: return@mapNotNull null
        val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: return@mapNotNull null
        val stat = o.optString("stat").ifEmpty { return@mapNotNull null }
        FaceEdit(pushId, o.optString("id").ifEmpty { pushId }, date, stat, face(o.optInt("face", -1)), o.optString("from"))
    }.orEmpty()

    internal fun checks(json: JSONObject?): List<Check> = json?.keys()?.asSequence()?.toList()?.sorted()?.mapNotNull { pushId ->
        val o = json.optJSONObject(pushId) ?: return@mapNotNull null
        val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: return@mapNotNull null
        val values = o.optJSONObject("values")?.let { v -> v.keys().asSequence().mapNotNull { k -> face(v.optInt(k, -1))?.let { k to it } }.toMap() }.orEmpty()
        Check(pushId, o.optString("id").ifEmpty { pushId }, date, face(o.optInt("mood", -1)), values, o.optString("note"),
            if (o.has("sc")) o.optBoolean("sc") else null, o.optString("from"))
    }.orEmpty()

    /** [current] with [added] at the end, a blank line between; the same text isn't added twice */
    internal fun appendNote(current: String?, added: String): String? {
        val a = MoodStore.sanitizeNote(added) ?: return current
        val c = MoodStore.sanitizeNote(current) ?: return a
        if (c == a || c.endsWith("\n\n$a")) return current
        return "$c\n\n$a"
    }

    /** The day after a check from the Mac: its faces over the day's, its note added to the day's */
    internal fun applyCheck(day: MoodStore.Day?, check: Check): MoodStore.Day {
        val d = day ?: MoodStore.Day(null, null)
        return d.copy(
            mood = check.mood ?: d.mood,
            values = d.values + check.values,
            note = appendNote(d.note, check.note),
            supplementsChanged = check.supplementsChanged ?: d.supplementsChanged,
        )
    }

    /** Whether a check or face for [date] from the Mac is taken: not in the future, not too old */
    internal fun inRange(date: LocalDate, today: LocalDate) = date <= today.plusDays(1) && date >= today.minusDays(MAX_AGE_DAYS)

    /** [list] with [ids] added, the last [keep] kept */
    internal fun remember(list: List<String>, ids: List<String>, keep: Int = 300): List<String> = (list + ids).distinct().takeLast(keep)

    /** The days a check was done on the Mac lately: the phone doesn't ask for them */
    fun checkedOnMac(context: Context): Set<LocalDate> =
        readList(store(context).getString("checked", null)).mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()

    /** Takes in the faces and checks from the Mac ([mac] is /mac), each once, and removes them. On the main thread. */
    fun take(context: Context, mac: JSONObject?) {
        val edits = faceEdits(mac?.optJSONObject("stats"))
        val done = checks(mac?.optJSONObject("checks"))
        if (edits.isEmpty() && done.isEmpty()) return
        val app = context.applicationContext
        val s = store(app)
        val taken = readList(s.getString("taken", null))
        val today = LocalDate.now()
        val macOn = LockdownSync.deviceOn(app, Lockdown.Device.MAC)
        val assistantOn = LockdownSync.assistantOn(app)
        val allowed = { from: String -> if (from == AssistantRules.FROM) assistantOn else macOn }
        (edits.filter { it.id !in taken && !allowed(it.from) && it.from == AssistantRules.FROM }.map { it.id } +
            done.filter { it.id !in taken && !allowed(it.from) && it.from == AssistantRules.FROM }.map { it.id }).forEach { AssistantSync.ignored(app, it) }
        val newEdits = edits.filter { it.id !in taken && inRange(it.date, today) && allowed(it.from) }
        val newChecks = done.filter { it.id !in taken && inRange(it.date, today) && allowed(it.from) }
        val checked = (checkedOnMac(app) + newChecks.map { it.date }).filter { it >= today.minusDays(KEEP_CHECKED_DAYS) }
        // Remembered before saving, so a crash in between can't apply one twice
        s.edit().putString("taken", JSONArray(remember(taken, edits.map { it.id } + done.map { it.id })).toString())
            .putString("checked", JSONArray(checked.map { it.toString() }.sorted()).toString()).apply()
        if (newEdits.isNotEmpty() || newChecks.isNotEmpty()) {
            val moods = MoodStore(app)
            moods.update { data ->
                newEdits.forEach { e ->
                    val key = e.date.toString()
                    val day = data.days[key] ?: MoodStore.Day(null, null)
                    val next = if (e.stat == MoodStore.MOOD) day.copy(mood = e.face)
                        else day.copy(values = if (e.face == null) day.values - e.stat else day.values + (e.stat to e.face))
                    if (next.isEmpty) data.days.remove(key) else data.days[key] = next
                }
                newChecks.forEach { c -> data.days[c.date.toString()] = applyCheck(data.days[c.date.toString()], c) }
            }
            newChecks.filter { it.note.isNotBlank() }.forEach { JournalSummaries.refreshLater(app, it.date) }
            runCatching { onTaken?.invoke() }
        }
        val toRemove = { list: List<String> -> JSONObject().apply { list.forEach { put(it, JSONObject.NULL) } } }
        val base = "${LockdownSync.url(app)}/lockdown/${LockdownSync.key(app)}/mac"
        work.execute {
            runCatching { if (edits.isNotEmpty()) LockdownSync.request(app, "PATCH", "$base/stats.json", toRemove(edits.map { it.pushId }).toString()) }
            runCatching { if (done.isNotEmpty()) LockdownSync.request(app, "PATCH", "$base/checks.json", toRemove(done.map { it.pushId }).toString()) }
        }
        send(app)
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
