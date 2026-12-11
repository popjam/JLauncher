package app.olauncher.tama

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Tools › Saves' snapshots: copies of the live pet taken by hand ("Save now") or before a load, import, reset or
 * new egg, each a `.tama` save, its screen as it was (packed frame bits, the row's thumbnail) and an entry in
 * `filesDir/tama/snapshots/index.json` (name, when, the pet's age then).
 */
object TamaSnapshots {
    data class Snapshot(val id: String, val name: String, val created: Long, val ageSeconds: Double)

    private const val DIR = "snapshots"
    private const val INDEX = "index.json"
    private val STAMP = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.UK)

    private fun dir(context: Context) = File(TamaSaves.dir(context), DIR)

    /** "Adult · 11 Dec 14:02" */
    fun defaultName(stage: String, at: Long): String = "$stage · " + STAMP.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

    /** Every snapshot, newest first */
    // Tools pages ask 4x a second; re-read only when the index file changes
    private var cached: List<Snapshot>? = null
    private var cachedStamp = 0L to 0L

    @Synchronized
    fun list(context: Context): List<Snapshot> {
        val file = File(dir(context), INDEX)
        val stamp = file.lastModified() to file.length()
        cached?.takeIf { stamp == cachedStamp }?.let { return it }
        return read(file).also { cached = it; cachedStamp = stamp }
    }

    private fun read(file: File): List<Snapshot> = runCatching {
        val array = JSONArray(file.readText())
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Snapshot(o.getString("id"), o.getString("name"), o.getLong("created"), o.optDouble("age", 0.0))
        }.sortedByDescending { it.created }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun write(context: Context, all: List<Snapshot>): Boolean = runCatching {
        val array = JSONArray()
        all.forEach { s -> array.put(JSONObject().put("id", s.id).put("name", s.name).put("created", s.created).put("age", s.ageSeconds)) }
        dir(context).mkdirs()
        val tmp = File(dir(context), "$INDEX.tmp")
        tmp.writeText(array.toString())
        tmp.renameTo(File(dir(context), INDEX)).also { cached = null }
    }.getOrDefault(false)

    /**
     * A snapshot of the live pet now, called [name] (null: its stage and the time); null when there's no live pet
     * or it couldn't be written. Call with the pet loaded (a Tools page showing).
     */
    @Synchronized
    fun take(context: Context, name: String? = null): Snapshot? {
        val bytes = TamaSession.export() ?: return null
        val now = System.currentTimeMillis()
        val frame = ByteArray(TamaNative.frameBytes())
        TamaNative.invalidateFrame()
        TamaNative.render(TamaOptions.detailed(context), 0.0, frame)
        val snapshot = Snapshot(
            id = "s$now",
            name = name ?: defaultName(TamaRules.label(TamaNative.stage()), now),
            created = now,
            ageSeconds = TamaNative.ageSeconds(),
        )
        val ok = runCatching {
            dir(context).mkdirs()
            File(dir(context), "${snapshot.id}.tama").writeBytes(bytes)
            File(dir(context), "${snapshot.id}.frame").writeBytes(frame)
            true
        }.getOrDefault(false)
        if (!ok || !write(context, list(context) + snapshot)) return null
        return snapshot
    }

    fun bytes(context: Context, id: String): ByteArray? = runCatching { File(dir(context), "$id.tama").readBytes() }.getOrNull()

    /** The pet's screen when it was taken (packed bits, [TamaNative.render]'s) */
    fun frame(context: Context, id: String): ByteArray? = runCatching { File(dir(context), "$id.frame").readBytes() }.getOrNull()

    @Synchronized
    fun rename(context: Context, id: String, name: String): Boolean =
        write(context, list(context).map { if (it.id == id) it.copy(name = name) else it })

    @Synchronized
    fun delete(context: Context, id: String): Boolean {
        val ok = write(context, list(context).filter { it.id != id })
        if (ok) {
            File(dir(context), "$id.tama").delete()
            File(dir(context), "$id.frame").delete()
        }
        return ok
    }
}
