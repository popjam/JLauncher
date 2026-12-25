package app.olauncher.t3

import org.json.JSONObject
import java.time.Instant
import kotlin.math.roundToInt

data class T3HistoryPoint(val at: Long, val value: Float, val highest: Float, val program: String?, val hot: Boolean)

data class T3History(
    val measure: String,
    val unit: String,
    val recording: Boolean,
    val hotAt: Float?,
    val from: Long,
    val to: Long,
    val stepMs: Long,
    val points: List<T3HistoryPoint>,
    val diskName: String?,
    val diskTotal: Double?,
    val unavailable: String?,
    val reason: String?,
) {
    val free: Boolean get() = measure == DISK && diskTotal != null

    fun shown(percent: Float): Float = if (free) (diskTotal!! * (1 - percent / 100.0)).toFloat() else percent

    fun now(): Float? = points.lastOrNull()?.let { shown(it.value) }

    fun usual(): Float? = if (points.isEmpty()) null else points.map { shown(it.value) }.average().toFloat()

    fun extreme(): T3HistoryPoint? = points.maxByOrNull { it.highest }

    fun least(): Float? = extreme()?.let { shown(it.highest) }

    fun hotNow(): Boolean = points.lastOrNull()?.hot == true

    companion object {
        const val CPU = "cpu"
        const val HEAT = "heat"
        const val MEMORY = "memory"
        const val BATTERY = "battery"
        const val DISK = "disk"
        const val AGENTS = "agents"
        val RANGES = listOf("day", "week", "month", "year", "all")

        fun measureOf(rowKey: String): String? = when (rowKey.substringBefore(':')) {
            "cpu" -> CPU
            "mem" -> MEMORY
            "heat" -> HEAT
            "bat" -> BATTERY
            "disk" -> DISK
            "agents" -> AGENTS
            else -> null
        }

        private fun time(text: String): Long = runCatching { Instant.parse(text).toEpochMilli() }.getOrDefault(0L)

        private fun JSONObject.textOrNull(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

        fun parse(body: String): T3History {
            val o = JSONObject(body)
            val array = o.optJSONArray("points")
            val points = (0 until (array?.length() ?: 0)).mapNotNull { i ->
                val p = array?.optJSONObject(i) ?: return@mapNotNull null
                val average = p.optDouble("average")
                val at = time(p.optString("at"))
                if (average.isNaN() || at == 0L) return@mapNotNull null
                val highest = p.optDouble("highest", average)
                T3HistoryPoint(at, average.toFloat(), highest.toFloat(), p.textOrNull("program"), p.optBoolean("hot"))
            }.sortedBy { it.at }
            val disk = o.optJSONObject("disk")
            return T3History(
                measure = o.optString("measure"),
                unit = o.optString("unit"),
                recording = o.optBoolean("recording", true),
                hotAt = o.optDouble("hotAt").takeIf { !it.isNaN() }?.toFloat(),
                from = time(o.optString("from")),
                to = time(o.optString("to")),
                stepMs = o.optLong("stepSeconds") * 1000,
                points = points,
                diskName = disk?.textOrNull("name"),
                diskTotal = disk?.optDouble("totalBytes")?.takeIf { !it.isNaN() && it > 0 },
                unavailable = o.textOrNull("unavailable"),
                reason = o.textOrNull("reason"),
            )
        }

        fun segments(points: List<T3HistoryPoint>, stepMs: Long): List<List<T3HistoryPoint>> {
            val out = mutableListOf<MutableList<T3HistoryPoint>>()
            var last: Long? = null
            points.forEach { p ->
                if (last == null || stepMs > 0 && p.at - last!! > stepMs) out.add(mutableListOf())
                out.last().add(p)
                last = p.at
            }
            return out
        }

        fun top(history: T3History): Float {
            fun tens(value: Float) = kotlin.math.ceil(value / 10f).toInt() * 10
            val most = history.points.maxOfOrNull { history.shown(it.value) } ?: 0f
            return when {
                history.free -> history.diskTotal!!.toFloat()
                history.unit == "percent" -> 100f
                history.unit == "celsius" -> maxOf(tens(most), tens(history.hotAt ?: 0f), 10).toFloat()
                else -> maxOf(most.roundToInt() + 1, 4).toFloat()
            }
        }
    }
}
