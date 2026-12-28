package app.olauncher.scene

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.t3.Avatar
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

object SceneStore {

    private const val PREFS = "scene"
    private const val JOBS = "jobs"
    private const val GONE = "gone"
    private const val SEEN = "firstSeen"
    private const val VISIT = "visit"
    private const val VISIT_DAY = "visitDay"
    private const val PARTY = "party"

    private val main = Handler(Looper.getMainLooper())
    val worker = Executors.newSingleThreadExecutor { Thread(it, "scene").apply { isDaemon = true } }
    val reader = Executors.newSingleThreadExecutor { Thread(it, "scene-read").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }

    private var key: String? = null
    private var room: SceneData? = null
    private var reading: String? = null
    private val listeners = LinkedHashSet<() -> Unit>()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun file(context: Context) = File(context.applicationContext.filesDir, "scene-last.json")

    fun addListener(on: () -> Unit) {
        listeners += on
    }

    fun removeListener(on: () -> Unit) {
        listeners -= on
    }

    @Volatile private var loading = false

    fun read(work: () -> Unit) {
        if (loading) return
        loading = true
        reader.execute {
            runCatching(work)
            loading = false
            changed()
        }
    }

    private fun changed() = main.post { listeners.toList().forEach { it() } }

    fun room(context: Context, avatar: Avatar?): SceneData? {
        val wanted = avatar?.let { "${it.name}@${it.changedAt}@${it.scene?.length ?: 0}" } ?: "none"
        if (key == wanted) return room
        if (reading == wanted) return room
        reading = wanted
        val app = context.applicationContext
        worker.execute {
            val own = SceneData.parse(avatar?.scene)
            val kept = file(app)
            if (own != null) runCatching {
                val temp = File(kept.path + ".tmp")
                temp.writeText(avatar!!.scene!!)
                temp.renameTo(kept)
            }
            val found = own ?: runCatching { kept.takeIf { it.isFile }?.readText() }.getOrNull()?.let { SceneData.parse(it) }
            main.post {
                if (reading != wanted) return@post
                reading = null
                key = wanted
                room = found
                listeners.toList().forEach { it() }
            }
        }
        return room
    }

    fun pending(context: Context) = reading != null && file(context).isFile

    private var jobs: List<SceneJob>? = null

    fun jobs(context: Context): List<SceneJob> =
        jobs ?: SceneJob.parse(runCatching { JSONArray(prefs(context).getString(JOBS, "[]")) }.getOrNull()).orEmpty().also { jobs = it }

    fun take(context: Context, found: JSONArray?) {
        val next = SceneJob.parse(found) ?: return
        if (next == jobs(context)) return
        jobs = next
        prefs(context).edit().putString(JOBS, SceneJob.json(next).toString()).apply()
        changed()
    }

    private var gone: List<String>? = null

    private fun goneList(context: Context) = gone ?: prefs(context).getString(GONE, "").orEmpty().split('\n').filter { it.isNotEmpty() }.also { gone = it }

    fun gone(context: Context): Set<String> = goneList(context).toSet()

    fun away(context: Context, job: SceneJob) {
        val next = SceneCast.gone(goneList(context), job.key)
        gone = next
        prefs(context).edit().putString(GONE, next.joinToString("\n")).apply()
        changed()
    }

    fun celebrates(context: Context, gifts: List<SceneJob>, now: Long): Boolean {
        val newest = gifts.maxOfOrNull { it.at } ?: return false
        val last = prefs(context).getLong(PARTY, 0L)
        if (newest <= last) return false
        prefs(context).edit().putLong(PARTY, newest).apply()
        return now - newest < 12 * 60 * 60_000L
    }

    fun firstSeen(context: Context, avatar: String, now: Long): Long {
        val seen = runCatching { JSONObject(prefs(context).getString(SEEN, "{}")!!) }.getOrDefault(JSONObject())
        val known = seen.optLong(avatar, 0L)
        if (known > 0) return known
        val since = if (seen.length() == 0) now - SceneRules.BOXES_MS else now
        val old = seen.keys().asSequence().toList().sortedByDescending { seen.optLong(it) }.drop(400)
        old.forEach { seen.remove(it) }
        seen.put(avatar, since)
        prefs(context).edit().putString(SEEN, seen.toString()).apply()
        return since
    }

    fun visit(context: Context, others: () -> List<String>, everyDays: Int, now: Long, today: Long, hour: Int): SceneVisits.Visit? {
        val p = prefs(context)
        val kept = p.getString(VISIT, null)?.let { text ->
            runCatching { JSONObject(text).let { SceneVisits.Visit(it.getString("who"), VisitKind.valueOf(it.getString("kind")), it.getLong("until")) } }.getOrNull()
        }
        if (kept != null && now < kept.until && kept.until - now <= SceneVisits.STAY_MS) return kept
        if (!SceneVisits.due(p.getLong(VISIT_DAY, 0L), today, everyDays, hour)) return null
        val next = SceneVisits.next(others(), kept?.who, now, today) ?: return null
        p.edit().putString(VISIT, JSONObject().put("who", next.who).put("kind", next.kind.name).put("until", next.until).toString()).putLong(VISIT_DAY, today).apply()
        return next
    }

    @Volatile
    var wokeAt = 0L
}
