package app.olauncher.helper

import android.content.Context
import android.location.Location
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The route log: while "Record routes" is on, every location fix Places already gets is kept (time,
 * latitude, longitude, accuracy) for [RouteMath.KEEP_DAYS] days, one line each in a file, for Social's
 * Routes card. It takes no fixes of its own.
 */
object Routes {
    private const val PREFS = "routes"
    private const val RECORD = "record"
    private const val LAST = "last"
    private const val TRIMMED = "trimmed"
    private const val DAY_PLACES = "dayPlaces"
    private const val FILE = "routes/fixes.csv"
    private val LOCK = Any()

    fun recording(context: Context) = prefs(context).getBoolean(RECORD, false)

    fun setRecording(context: Context, on: Boolean) = prefs(context).edit().putBoolean(RECORD, on).apply()

    /** Whether day pages' route map draws every place's range too (Settings › Places) */
    fun placesOnDayMap(context: Context) = prefs(context).getBoolean(DAY_PLACES, true)

    fun setPlacesOnDayMap(context: Context, on: Boolean) = prefs(context).edit().putBoolean(DAY_PLACES, on).apply()

    /** A fix Places got: kept if recording, fresh and newer than the last one kept */
    fun record(context: Context, location: Location?) {
        if (location == null) return
        runCatching {
            if (!recording(context)) return
            synchronized(LOCK) {
                val prefs = prefs(context)
                val now = System.currentTimeMillis()
                val fix = RouteMath.Fix(minOf(location.time, now), location.latitude, location.longitude, location.accuracy)
                if (!RouteMath.worthKeeping(fix, location.time, prefs.getLong(LAST, 0L), now)) return
                val file = file(context)
                file.parentFile?.mkdirs()
                file.appendText(RouteMath.line(fix) + "\n")
                prefs.edit().putLong(LAST, fix.time).apply()
                // Once a day, what's older than it keeps goes
                val today = LocalDate.now().toString()
                if (prefs.getString(TRIMMED, null) != today) {
                    val kept = RouteMath.keep(read(file), now)
                    file.writeText(kept.joinToString("") { RouteMath.line(it) + "\n" })
                    prefs.edit().putString(TRIMMED, today).apply()
                }
            }
        }
    }

    /** Every fix kept, oldest first; read again only when the file has changed (each day page asks) */
    fun fixes(context: Context): List<RouteMath.Fix> = synchronized(LOCK) {
        val file = file(context)
        ReadInputs.file(file)
        val stamp = file.lastModified() to file.length()
        if (stamp == readStamp) return cached
        runCatching { read(file) }.getOrDefault(emptyList()).also {
            cached = it
            readStamp = stamp
        }
    }

    fun fixes(context: Context, from: Long, until: Long): List<RouteMath.Fix> = synchronized(LOCK) {
        val file = file(context)
        ReadInputs.file(file)
        if (file.lastModified() to file.length() == readStamp) return cached.filter { it.time in from until until }
        runCatching { RouteMath.between(file, from, until) }.getOrDefault(emptyList())
    }

    private var cached: List<RouteMath.Fix> = emptyList()
    private var readStamp: Pair<Long, Long>? = null

    fun delete(context: Context) = synchronized(LOCK) {
        file(context).delete()
        readStamp = null
        prefs(context).edit().remove(LAST).apply()
    }

    private fun read(file: File) = if (file.exists()) file.readLines().mapNotNull(RouteMath::parse).sortedBy { it.time } else emptyList()

    private fun file(context: Context) = File(context.filesDir, FILE)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** The route log's sums, apart from Android */
object RouteMath {
    const val KEEP_DAYS = 400L
    /** A fix older than this when it arrives is a stale one handed on again */
    const val STALE_MS = 30 * 60_000L
    /** Fixes rougher than this are left out of a drawn route (they'd jump across the map) */
    const val ROUGH_M = 500f

    data class Fix(val time: Long, val lat: Double, val lon: Double, val accuracy: Float)

    fun line(fix: Fix) = String.format(Locale.US, "%d,%.6f,%.6f,%.0f", fix.time, fix.lat, fix.lon, fix.accuracy)

    fun parse(line: String): Fix? {
        val parts = line.trim().split(',')
        if (parts.size != 4) return null
        return Fix(parts[0].toLongOrNull() ?: return null, parts[1].toDoubleOrNull() ?: return null,
            parts[2].toDoubleOrNull() ?: return null, parts[3].toFloatOrNull() ?: return null)
    }

    fun between(file: File, from: Long, until: Long): List<Fix> {
        if (!file.exists()) return emptyList()
        java.io.RandomAccessFile(file, "r").use { f ->
            var low = 0L
            var high = f.length()
            while (high - low > CHUNK) {
                val middle = (low + high) / 2
                f.seek(middle)
                f.readLine()
                val at = f.readLine()?.let(::parse)?.time
                if (at != null && at < from) low = middle else high = middle
            }
            f.seek(low)
            if (low > 0) f.readLine()
            return java.io.FileInputStream(f.fd).bufferedReader().lineSequence().mapNotNull(::parse).takeWhile { it.time < until }.filter { it.time >= from }.toList()
        }
    }

    private const val CHUNK = 4_096L

    /** Whether [fix] (taken at [taken]) is new: not stale, not the same fix again, and somewhere real */
    fun worthKeeping(fix: Fix, taken: Long, last: Long, now: Long) =
        now - taken <= STALE_MS && fix.time > last && !(fix.lat == 0.0 && fix.lon == 0.0) &&
            fix.lat in -90.0..90.0 && fix.lon in -180.0..180.0

    /** [fixes] from the last [KEEP_DAYS] days */
    fun keep(fixes: List<Fix>, now: Long, days: Long = KEEP_DAYS) = fixes.filter { it.time >= now - days * 86_400_000L }

    /** [fixes] by the day they were taken on in [zone], each day's in time order */
    fun byDay(fixes: List<Fix>, zone: ZoneId): Map<LocalDate, List<Fix>> =
        fixes.sortedBy { it.time }.groupBy { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }.toSortedMap()

    /** A day's route, dot to dot in time order: rough fixes and repeats of the same spot left out */
    fun route(fixes: List<Fix>): List<Pair<Double, Double>> {
        val points = mutableListOf<Pair<Double, Double>>()
        fixes.sortedBy { it.time }.filter { it.accuracy <= ROUGH_M }.forEach { fix ->
            val point = fix.lat to fix.lon
            if (points.lastOrNull() != point) points.add(point)
        }
        return points
    }

    /** At most [max] of [points], evenly picked, keeping the first and last */
    fun thin(points: List<Pair<Double, Double>>, max: Int): List<Pair<Double, Double>> {
        if (points.size <= max || max < 2) return points
        return (0 until max).map { points[(it.toLong() * (points.size - 1) / (max - 1)).toInt()] }
    }

    /** How opaque the [rank]th newest of [count] days is on the "All" map: newest solid, oldest faint */
    fun fade(rank: Int, count: Int, faintest: Int = 50): Int =
        if (count <= 1) 255 else 255 - (255 - faintest) * rank.coerceIn(0, count - 1) / (count - 1)

    /** A day's colour on the "All" map, the same every time: one of [colors] by the date */
    fun colorOf(date: LocalDate, colors: List<Int>) = colors[Math.floorMod(date.toEpochDay(), colors.size.toLong()).toInt()]
}
