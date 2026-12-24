package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToLong

data class T3StatAmount(val used: Double, val total: Double)
data class T3StatDisk(val name: String, val free: Double)
data class T3StatProgram(val name: String, val bytes: Double)

enum class T3HeatLevel { NORMAL, WARM, HOT, CRITICAL }
data class T3StatHeat(val celsius: Int?, val level: T3HeatLevel)
data class T3StatBattery(val percent: Int, val charging: Boolean, val onBattery: Boolean)

data class T3MachineStats(
    val cpuPercent: Int?,
    val memory: T3StatAmount?,
    val wsl: T3StatAmount?,
    val heat: T3StatHeat?,
    val battery: T3StatBattery?,
    val disks: List<T3StatDisk>,
    val programs: List<T3StatProgram>,
)

data class T3StatsMachine(
    val environmentId: String,
    val name: String,
    val stats: T3MachineStats?,
    val computer: T3Computer = T3Computer(environmentId, name),
    val ageMs: Long = 0,
)

object T3Stats {
    private const val GB = 1024.0 * 1024.0 * 1024.0

    fun parse(json: String): List<T3StatsMachine> {
        val machines = JSONObject(json).optJSONArray("machines") ?: return emptyList()
        return (0 until machines.length()).mapNotNull { i ->
            val m = machines.optJSONObject(i) ?: return@mapNotNull null
            val stats = if (m.optBoolean("online", false)) m.optJSONObject("stats")?.let(::machine) else null
            val id = m.optString("environmentId")
            val name = m.optString("name").ifBlank { "Machine" }
            T3StatsMachine(id, name, stats, T3Computer(id, name, m.optBoolean("local"), m.optBoolean("alwaysOn"), T3ComputerState.of(m.optString("state")),
                m.optInt("rank", -1)), m.optLong("ageMs", 0).coerceAtLeast(0))
        }
    }

    private fun amount(o: JSONObject?): T3StatAmount? {
        if (o == null) return null
        val used = o.optDouble("used", Double.NaN)
        val total = o.optDouble("total", Double.NaN)
        return if (used.isNaN() || total.isNaN() || total <= 0) null else T3StatAmount(used, total)
    }

    private fun heat(o: JSONObject?): T3StatHeat? {
        if (o == null) return null
        val celsius = if (o.isNull("celsius") || !o.has("celsius")) null else o.optDouble("celsius", Double.NaN).takeIf { !it.isNaN() }?.roundToLong()?.toInt()
        val level = when (o.optString("level")) {
            "warm" -> T3HeatLevel.WARM
            "hot" -> T3HeatLevel.HOT
            "critical" -> T3HeatLevel.CRITICAL
            "normal" -> T3HeatLevel.NORMAL
            else -> if (celsius == null) return null else T3HeatLevel.NORMAL
        }
        return T3StatHeat(celsius, level)
    }

    private fun battery(o: JSONObject?): T3StatBattery? {
        if (o == null) return null
        val percent = o.optDouble("percent", Double.NaN)
        if (percent.isNaN()) return null
        val onBattery = o.optBoolean("onBattery", false)
        return T3StatBattery(percent.roundToLong().toInt().coerceIn(0, 100), !onBattery && o.optBoolean("charging", false), onBattery)
    }

    private fun objects(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }

    private fun machine(o: JSONObject) = T3MachineStats(
        cpuPercent = if (o.isNull("cpuPercent") || !o.has("cpuPercent")) null else o.optInt("cpuPercent"),
        memory = amount(o.optJSONObject("memory")),
        wsl = amount(o.optJSONObject("wsl")),
        heat = heat(o.optJSONObject("heat")),
        battery = battery(o.optJSONObject("battery")),
        disks = objects(o.optJSONArray("disks")).mapNotNull { d ->
            val free = d.optDouble("free", Double.NaN)
            val name = d.optString("name")
            if (free.isNaN()) null else T3StatDisk(name, free)
        },
        programs = objects(o.optJSONArray("programs")).mapNotNull { p ->
            val bytes = p.optDouble("bytes", Double.NaN)
            val name = p.optString("name")
            if (bytes.isNaN() || name.isBlank()) null else T3StatProgram(name, bytes)
        },
    )

    fun gb(bytes: Double): String {
        val g = bytes / GB
        return if (g >= 100) g.roundToLong().toString() else String.format(Locale.US, "%.1f", g)
    }

    fun wholeGb(bytes: Double): Long = (bytes / GB).roundToLong()

    fun underGb(bytes: Double): Boolean = bytes < GB

    fun overTb(bytes: Double): Boolean = bytes >= GB * 1024

    fun tb(bytes: Double): String = String.format(Locale.US, "%.1f", bytes / (GB * 1024))

    fun mb(bytes: Double): Long = (bytes / (1024.0 * 1024.0)).roundToLong()

    fun driveLetter(name: String): String? = Regex("^([A-Za-z]):?$").find(name.trim())?.groupValues?.get(1)?.uppercase()
}
