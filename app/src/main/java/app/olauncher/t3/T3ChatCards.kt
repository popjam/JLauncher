package app.olauncher.t3

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

enum class AssistantJobState(val wire: String) {
    STARTED("started"), WORKING("working"), WAITING("waiting"), DONE("done"), FAILED("failed"), STOPPED("stopped");

    companion object {
        fun of(wire: String?): AssistantJobState? = entries.firstOrNull { it.wire == wire }
    }
}

data class AssistantJob(
    val id: String,
    val environmentId: String,
    val threadId: String,
    val title: String,
    val kind: String,
    val at: String,
    val state: AssistantJobState,
    val percent: Int? = null,
    val note: String? = null,
    val endedAt: String? = null,
)

data class AssistantRemind(val minutes: Int, val tonight: String, val tomorrow: String)

data class CardDrawing(val colors: List<String>, val rows: List<String>)

data class CardFold(val folded: Boolean, val until: String? = null)

data class WaitingCard(val key: String, val at: String, val snoozedUntil: String? = null)

enum class RemindChoice { SOON, TONIGHT, TOMORROW }

data class RemindTime(val choice: RemindChoice, val atMs: Long)

object T3Jobs {

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

    fun parse(array: JSONArray?): List<AssistantJob> = if (array == null) emptyList() else (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        AssistantJob(
            o.str("id") ?: return@mapNotNull null,
            o.str("environmentId").orEmpty(),
            o.str("threadId").orEmpty(),
            o.str("title").orEmpty(),
            o.str("object") ?: T3ChatCards.OBJECT,
            o.str("at").orEmpty(),
            AssistantJobState.of(o.str("state")) ?: return@mapNotNull null,
            if (o.isNull("percent") || !o.has("percent")) null else o.optInt("percent").coerceIn(0, 100),
            o.str("note"),
            o.str("endedAt"),
        )
    }

    fun json(jobs: List<AssistantJob>) = JSONArray(jobs.map { j ->
        JSONObject().put("id", j.id).put("environmentId", j.environmentId).put("threadId", j.threadId).put("title", j.title)
            .put("object", j.kind).put("at", j.at).put("state", j.state.wire).apply {
                j.percent?.let { put("percent", it) }
                j.note?.let { put("note", it) }
                j.endedAt?.let { put("endedAt", it) }
            }
    })

    fun remind(o: JSONObject?): AssistantRemind? {
        o ?: return null
        val minutes = o.optInt("minutes", 0).takeIf { it > 0 } ?: return null
        val tonight = o.str("tonight")?.takeIf { time(it) != null } ?: return null
        val tomorrow = o.str("tomorrow")?.takeIf { time(it) != null } ?: return null
        return AssistantRemind(minutes, tonight, tomorrow)
    }

    fun remindJson(r: AssistantRemind) = JSONObject().put("minutes", r.minutes).put("tonight", r.tonight).put("tomorrow", r.tomorrow)

    internal fun time(text: String): LocalTime? = runCatching {
        val parts = text.split(':')
        LocalTime.of(parts[0].toInt(), parts[1].toInt())
    }.getOrNull()
}

object T3ChatCards {

    const val OBJECT = "box"

    val DEFAULT_REMIND = AssistantRemind(60, "19:00", "09:00")

    private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"

    fun isSnoozedAt(until: String?, nowMs: Long): Boolean = T3Inbox.millis(until)?.let { it > nowMs } ?: false

    fun isCardFolded(fold: CardFold?, snoozedUntil: String?, nowMs: Long): Boolean =
        if (isSnoozedAt(snoozedUntil, nowMs)) !(fold?.folded == false && fold.until == snoozedUntil)
        else fold?.folded == true && fold.until == null

    fun cardFold(folded: Boolean, snoozedUntil: String?, nowMs: Long): CardFold =
        if (snoozedUntil != null && isSnoozedAt(snoozedUntil, nowMs)) CardFold(folded, snoozedUntil) else CardFold(folded)

    fun keptFold(fold: CardFold?, snoozedUntil: String?, nowMs: Long): CardFold? =
        if (fold?.folded == true && fold.until != snoozedUntil && isSnoozedAt(snoozedUntil, nowMs)) cardFold(true, snoozedUntil, nowMs) else fold

    fun waitingOrder(cards: List<WaitingCard>, nowMs: Long): List<WaitingCard> =
        cards.sortedWith(compareBy<WaitingCard> { if (isSnoozedAt(it.snoozedUntil, nowMs)) 1 else 0 }.thenBy { it.at })

    fun nextCard(cards: List<WaitingCard>, lastKey: String?): WaitingCard? {
        if (cards.isEmpty()) return null
        val last = cards.indexOfFirst { it.key == lastKey }
        return cards[(last + 1) % cards.size]
    }

    private fun atTime(nowMs: Long, days: Long, time: String, zone: ZoneId): Long {
        val at = T3Jobs.time(time) ?: LocalTime.MIDNIGHT
        return Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().plusDays(days).atTime(at).atZone(zone).toInstant().toEpochMilli()
    }

    fun remindTimes(remind: AssistantRemind, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<RemindTime> {
        val tonight = atTime(nowMs, 0, remind.tonight, zone)
        return listOfNotNull(
            RemindTime(RemindChoice.SOON, nowMs + remind.minutes * 60_000L),
            if (tonight - nowMs < 60_000) null else RemindTime(RemindChoice.TONIGHT, tonight),
            RemindTime(RemindChoice.TOMORROW, atTime(nowMs, 1, remind.tomorrow, zone)),
        )
    }

    fun snoozeMinutes(atMs: Long, nowMs: Long): Int = maxOf(1L, -Math.floorDiv(nowMs - atMs, 60_000L)).toInt()

    private fun greyOf(color: String): String {
        val value = color.removePrefix("#").toInt(16)
        val light = (value shr 16) * 0.3 + ((value shr 8) and 255) * 0.59 + (value and 255) * 0.11
        val part = (60 + light * 0.28).roundToInt().toString(16).padStart(2, '0')
        return "#$part$part$part"
    }

    fun partlyDone(drawing: CardDrawing, percent: Int): CardDrawing {
        if (percent >= 100) return drawing
        val grey = drawing.rows.size - (drawing.rows.size * maxOf(0, percent) / 100.0).roundToInt()
        val count = drawing.colors.size
        return CardDrawing(
            drawing.colors + drawing.colors.map(::greyOf),
            drawing.rows.mapIndexed { y, row ->
                if (y >= grey) row
                else row.map { if (it == '.') it else LETTERS.getOrNull(LETTERS.indexOf(it) + count) ?: it }.joinToString("")
            },
        )
    }

    fun jobObject(art: CardArt, job: AssistantJob): CardDrawing = partlyDone(
        art.thing(job.kind),
        when (job.state) {
            AssistantJobState.DONE -> 100
            AssistantJobState.STARTED -> 0
            else -> job.percent ?: 50
        },
    )
}

class CardArt(
    private val icons: Map<String, List<String>>,
    private val signs: Map<String, CardDrawing>,
    private val objects: Map<String, CardDrawing>,
    val hammer: CardDrawing,
) {
    fun icon(name: String): List<String> = icons[name].orEmpty()

    fun sign(name: String): CardDrawing = signs[name] ?: signs.getValue("question")

    fun thing(name: String): CardDrawing = objects[name] ?: objects.getValue(T3ChatCards.OBJECT)

    companion object {
        private const val ASSET = "t3/card_art.json"

        private var kept: CardArt? = null

        @Synchronized
        fun get(context: Context): CardArt = kept
            ?: parse(context.applicationContext.assets.open(ASSET).bufferedReader().use { it.readText() }).also { kept = it }

        fun parse(body: String): CardArt {
            val root = JSONObject(body)
            fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
            fun drawing(o: JSONObject) = CardDrawing(strings(o.getJSONArray("colors")), strings(o.getJSONArray("rows")))
            fun <T> map(o: JSONObject, read: (String) -> T): Map<String, T> = o.keys().asSequence().associateWith(read)
            val icons = root.getJSONObject("icons")
            val signs = root.getJSONObject("signs")
            val objects = root.getJSONObject("objects")
            return CardArt(map(icons) { strings(icons.getJSONArray(it)) }, map(signs) { drawing(signs.getJSONObject(it)) },
                map(objects) { drawing(objects.getJSONObject(it)) }, drawing(root.getJSONObject("hammer")))
        }
    }
}

object T3CardFolds {

    private const val FILE = "t3cardfolds"
    private const val FOLDS = "folds"
    private const val LAST = "last"

    fun kept(saved: Map<String, CardFold>, cards: List<WaitingCard>, nowMs: Long): Map<String, CardFold> =
        cards.mapNotNull { c -> T3ChatCards.keptFold(saved[c.key], c.snoozedUntil, nowMs)?.let { c.key to it } }.toMap()

    fun folded(folds: Map<String, CardFold>, card: WaitingCard, nowMs: Long): Boolean =
        T3ChatCards.isCardFolded(folds[card.key], card.snoozedUntil, nowMs)

    fun all(cards: List<WaitingCard>, nowMs: Long): Map<String, CardFold> =
        cards.associate { it.key to T3ChatCards.cardFold(true, it.snoozedUntil, nowMs) }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(context: Context): Map<String, CardFold> = runCatching {
        val o = JSONObject(prefs(context).getString(FOLDS, null) ?: return emptyMap())
        o.keys().asSequence().associateWith { key ->
            val f = o.getJSONObject(key)
            CardFold(f.optBoolean("folded"), f.optString("until").ifEmpty { null })
        }
    }.getOrDefault(emptyMap())

    fun save(context: Context, folds: Map<String, CardFold>) {
        val o = JSONObject()
        folds.forEach { (key, f) -> o.put(key, JSONObject().put("folded", f.folded).apply { f.until?.let { put("until", it) } }) }
        val text = o.toString()
        if (text != prefs(context).getString(FOLDS, "{}")) prefs(context).edit().putString(FOLDS, text).apply()
    }

    fun last(context: Context): String? = prefs(context).getString(LAST, null)

    fun opened(context: Context, key: String) = prefs(context).edit().putString(LAST, key).apply()
}
