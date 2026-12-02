package app.olauncher.helper

import android.content.Context
import org.json.JSONArray

/**
 * When the Mac was connected. The Mac app writes a heartbeat to the database every few minutes and
 * keeps its last days of them as spans (start to end, a new span after a gap over [MAX_GAP_MS]) at
 * /mac/alive; the phone takes them in whenever it reads the Mac's side ([LockdownSync.pull]) and keeps
 * them for [KEEP_MS], so a gap shows even when the phone wasn't looking at the time.
 */
object MacHeartbeat {

    /** A longer gap between heartbeats means the Mac wasn't connected */
    const val MAX_GAP_MS = 10 * 60_000L

    /** How long the spans are kept here */
    const val KEEP_MS = 400 * 24 * 60 * 60_000L

    private const val PREFS = "mac_heartbeat"
    private const val SPANS = "spans"

    /** The spans as start to end (wall clock ms), oldest first */
    fun spans(context: Context): List<Pair<Long, Long>> =
        decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SPANS, null))

    /** Takes in the Mac's spans as it last wrote them */
    fun take(context: Context, remote: JSONArray, now: Long = System.currentTimeMillis()) {
        val store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val kept = decode(store.getString(SPANS, null))
        val merged = merge(kept, decode(remote.toString())).filter { it.second > now - KEEP_MS }
        if (merged != kept) store.edit().putString(SPANS, encode(merged)).apply()
    }

    fun decode(text: String?): List<Pair<Long, Long>> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val pair = a.optJSONArray(i) ?: return@mapNotNull null
            val start = pair.optLong(0)
            val end = pair.optLong(1)
            (start to end).takeIf { start > 0L && end >= start }
        }.sortedBy { it.first }
    }.getOrDefault(emptyList())

    fun encode(spans: List<Pair<Long, Long>>): String = JSONArray().apply { spans.forEach { (s, e) -> put(JSONArray().put(s).put(e)) } }.toString()

    /** Both lists as one: spans that overlap or are at most [maxGap] apart become one */
    fun merge(a: List<Pair<Long, Long>>, b: List<Pair<Long, Long>>, maxGap: Long = MAX_GAP_MS): List<Pair<Long, Long>> =
        (a + b).sortedBy { it.first }.fold(mutableListOf()) { out, span ->
            val last = out.lastOrNull()
            if (last != null && span.first <= last.second + maxGap) out[out.lastIndex] = last.first to maxOf(last.second, span.second) else out += span
            out
        }

    /**
     * Whether the Mac was connected the whole of [start] to [end]: one span covers it, its ends at most
     * [maxGap] past the edges (a heartbeat only every few minutes)
     */
    fun connectedThroughout(spans: List<Pair<Long, Long>>, start: Long, end: Long, maxGap: Long = MAX_GAP_MS): Boolean =
        merge(spans, emptyList(), maxGap).any { it.first <= start + maxGap && it.second >= end - maxGap }

    /** The gaps over [maxGap] between [start] and [end], as start to end */
    fun gaps(spans: List<Pair<Long, Long>>, start: Long, end: Long, maxGap: Long = MAX_GAP_MS): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        var from = start
        merge(spans, emptyList(), maxGap).filter { it.second > start && it.first < end }.forEach { (s, e) ->
            if (s - from > maxGap) out += from to s
            from = maxOf(from, e)
        }
        if (end - from > maxGap) out += from to end
        return out
    }
}
