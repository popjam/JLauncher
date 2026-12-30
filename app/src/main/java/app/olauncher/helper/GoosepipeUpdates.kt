package app.olauncher.helper

import android.content.Context
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Store
import org.json.JSONObject
import java.time.LocalTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

object GoosepipeUpdates {

    const val SITE = "https://goosepipe.com"

    const val CACHE_KEY = "t3_updates"

    fun cached(context: Context): WebCache.Entry =
        if (T3Store(context).signedIn) WebCache.cached(context, CACHE_KEY) else WebCache.Entry(null, 0)

    fun fetch(context: Context, force: Boolean = false, minMs: Long = WebCache.MIN_MS): WebCache.Entry {
        val api = T3Api.from(context) ?: return WebCache.Entry(null, 0)
        val sent = sentOrder
        val settled = marks.filterValues { it.sent }
        var fresh = false
        val entry = WebCache.fetchWith(context, CACHE_KEY, force, minMs) {
            val turn = asked.incrementAndGet()
            fromRaw(api.updatesJson())?.takeIf { newest(turn) }.also { fresh = it != null }
        }
        if (fresh) settled.forEach { (key, mark) -> marks.remove(key, mark) }
        if (fresh && sent != null && sent === pendingOrder) {
            pendingOrder = emptyList()
            sentOrder = null
        }
        return entry
    }

    private val asked = AtomicLong()
    private val answered = AtomicLong()

    private fun newest(turn: Long): Boolean = answered.updateAndGet { maxOf(it, turn) } == turn

    class Mark(val urgent: Boolean) {
        @Volatile var sent = false
    }

    private val marks = ConcurrentHashMap<String, Mark>()

    fun mark(u: Update, urgent: Boolean): Mark? = u.threadId?.let { id ->
        if (urgent) marks.clear()
        Mark(urgent).also { marks[markKey(id, u.environmentId)] = it }
    }

    fun unmark(mark: Mark) {
        marks.entries.removeIf { it.value === mark }
    }

    fun markKey(threadId: String, environmentId: String?) = "${environmentId.orEmpty()}/$threadId"

    @Volatile var pendingOrder: List<String> = emptyList()

    @Volatile var sentOrder: List<String>? = null

    private class Parsed(val text: String?, val order: List<String>, val urgent: Map<String, Boolean>, val updates: List<Update>, val controls: Controls?)

    @Volatile private var parsed: Parsed? = null

    fun kept(context: Context): List<Update> = read(context).updates

    fun controls(context: Context): Controls? = read(context).controls

    private fun read(context: Context): Parsed {
        val text = cached(context).text
        val order = pendingOrder
        val urgent = marks.mapValues { it.value.urgent }
        parsed?.let { if (it.text == text && it.order == order && it.urgent == urgent) return it }
        return Parsed(text, order, urgent, parse(text, order, urgent), controls(text)).also { parsed = it }
    }

    class Controls(val urgent: Boolean, val laterMinutes: Int, val tonight: LocalTime, val tomorrow: LocalTime)

    class Update(
        val name: String, val done: Int, val total: Int, val percent: Int,
        val phase: String?, val step: String?, val updated: String?,
        val built: Int = 0,
        val lanes: List<Lane> = emptyList(),
        val healthText: String? = null,
        val summary: String? = null,
        val waiting: String? = null,
        val machine: String? = null,
        val environmentId: String? = null,
        val threadId: String? = null,
        private val finishedFlag: Boolean? = null,
        val wait: app.olauncher.t3.T3Wait? = null,
        val build: app.olauncher.t3.T3BuildRow? = null,
        val steps: List<Step> = emptyList(),
        val earlier: Int = 0,
        val before: Int? = null,
        val activity: List<Activity> = emptyList(),
        val tracked: Boolean = true,
        val shortName: String? = null,
        val ownName: Boolean = false,
        val pictures: app.olauncher.t3.T3ReplyPictures? = null,
        private val pausedFlag: Boolean = false,
        val section: Section? = null,
        val waitingFor: String? = null,
        private val forYou: Boolean = false,
        val picture: Picture? = null,
        val id: String? = null,
        val rank: Int? = null,
        val queueText: String? = null,
        val resumeAt: String? = null,
        val urgent: Boolean = false,
        val behindUrgent: Boolean = false,
        val planning: Boolean = false,
    ) {
        val finished get() = finishedFlag ?: (percent >= 100)
        val paused get() = pausedFlag && !finished && waiting == null && wait == null && build == null
        val yourTurn get() = !finished && (waiting != null || forYou)
        val timeline get() = tracked && steps.isNotEmpty()
        val addedOpen get() = steps.filter { it.added && it.state != StepState.DONE }
    }

    enum class Section { WORKING, PLANNING, WAITING, PAUSED, DONE }

    class Picture(val shown: app.olauncher.t3.T3ReplyPictures, val mockup: Boolean)

    enum class StepState { OPEN, WORKING, BUILT, FAILED, DONE }

    class Step(val id: String, val title: String, val state: StepState, val at: String?, val note: String?, val added: Boolean)

    class Activity(val machine: String, val at: String?, val working: Boolean, val offline: Boolean)

    class Lane(val name: String, val step: String?, val state: String?, val at: String?, val machine: String? = null)

    fun fromRaw(body: String): String? = body.takeIf { runCatching { JSONObject(it).getJSONArray("updates") }.isSuccess }

    fun controls(text: String?): Controls? {
        val o = text?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { it.optBoolean("controls") } ?: return null
        val later = o.optJSONObject("later")
        fun at(name: String, or: LocalTime) = later?.str(name)?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: or
        return Controls(o.optBoolean("urgent"), later?.optInt("minutes")?.takeIf { it > 0 } ?: 60, at("tonight", LocalTime.of(20, 0)), at("tomorrow", LocalTime.of(9, 0)))
    }

    fun parse(text: String?, order: List<String> = emptyList(), urgent: Map<String, Boolean> = emptyMap()): List<Update> {
        val list = text?.let { runCatching { JSONObject(it).optJSONArray("updates") }.getOrNull() } ?: return emptyList()
        val ranks = ranks((0 until list.length()).mapNotNull { list.optJSONObject(it) }, order, urgent)
        return (0 until list.length()).mapNotNull { i ->
            val u = list.optJSONObject(i) ?: return@mapNotNull null
            val name = u.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val done = u.optInt("done")
            val total = u.optInt("total")
            val percent = if (u.has("percent") && !u.isNull("percent")) u.optInt("percent") else percent(done, total)
            val lanes = u.objects("lanes").mapNotNull { l -> l.str("name")?.let { Lane(it, l.str("step"), l.str("state"), l.str("at"), l.str("machine")) } }
            val steps = u.objects("steps").mapNotNull { step(it) }
            val activity = u.objects("activity").mapNotNull { a ->
                a.str("machine")?.let { Activity(it, a.str("at"), a.optBoolean("working"), a.optBoolean("offline")) }
            }
            Update(name, done, total, percent.coerceIn(0, 100), u.str("phase"), u.str("step"), u.str("updated"), u.optInt("built"), lanes, u.str("healthText"), u.str("summary"), u.str("waiting"), u.str("machine"),
                u.str("environmentId"), u.str("threadId"), if (u.has("finished") && !u.isNull("finished")) u.optBoolean("finished") else null,
                app.olauncher.t3.T3Waits.parseWait(u.optJSONObject("wait")), app.olauncher.t3.T3Waits.parseBuild(u.optJSONObject("build")),
                steps, u.optInt("earlier").coerceIn(0, steps.size),
                if (u.has("before") && !u.isNull("before")) u.optInt("before", -1).takeIf { it >= 0 }?.coerceAtMost(100) else null,
                activity, u.optBoolean("tracked", true), u.str("shortName")?.trim(), u.optBoolean("ownName"),
                app.olauncher.t3.T3ReplyMedia.pictures(u.optJSONObject("pictures")), u.optBoolean("paused"),
                Section.entries.firstOrNull { it.name.equals(u.str("section"), ignoreCase = true) }, u.str("waitingFor"), u.optBoolean("forYou"),
                u.optJSONObject("picture")?.let { p -> app.olauncher.t3.T3ReplyMedia.pictures(p)?.let { Picture(it, p.optBoolean("mockup", true)) } },
                u.str("id"), ranks[u.str("id")] ?: u.optInt("rank").takeIf { it > 0 },
                u.str("queueText"), u.str("resumeAt"), urgent(u, urgent), u.optBoolean("behindUrgent"), u.optBoolean("planning"))
        }
    }

    private fun urgent(u: JSONObject, marked: Map<String, Boolean>): Boolean {
        val own = u.str("threadId")?.let { marked[markKey(it, u.str("environmentId"))] }
        return own ?: (u.str("urgentAt") != null && marked.none { it.value })
    }

    private fun ranks(updates: List<JSONObject>, order: List<String>, urgent: Map<String, Boolean>): Map<String, Int> {
        if (order.isEmpty() && urgent.isEmpty()) return emptyMap()
        return updates.filter { it.str("id") != null && it.optInt("rank") > 0 }
            .sortedWith(compareBy({ !urgent(it, urgent) }, { u -> order.indexOf(u.str("id")).takeIf { it >= 0 } ?: Int.MAX_VALUE }, { it.optInt("rank") }))
            .mapIndexed { i, u -> u.str("id")!! to i + 1 }.toMap()
    }

    private fun step(o: JSONObject): Step? {
        val title = o.str("title") ?: return null
        val state = StepState.entries.firstOrNull { it.name.equals(o.str("state"), ignoreCase = true) } ?: StepState.OPEN
        return Step(o.str("id") ?: title, title, state, o.str("at"), o.str("note"), o.optBoolean("added"))
    }

    private fun JSONObject.objects(name: String): List<JSONObject> =
        optJSONArray(name)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    fun split(name: String): Pair<String, String>? {
        val i = name.indexOf(" · ")
        if (i <= 0) return null
        val project = name.substring(0, i).trim()
        val rest = name.substring(i + 3).trim()
        return if (project.isEmpty() || rest.isEmpty()) null else project to rest
    }

    fun percent(done: Int, total: Int) = if (total <= 0) 0 else (100f * done / total).roundToInt()

    private fun JSONObject.str(name: String) = if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }
}
