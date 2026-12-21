package app.olauncher.helper

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The working out behind [Places], with nothing from Android in it so it can be tested: readings turned
 * into stays, stays grouped into places, which places are worth suggesting, and a stretch of the Social
 * history marked as one of them.
 */
object PlaceMath {

    /** One reading: when, roughly where (with how sure, in metres), and the nearby Wi-Fi networks seen */
    class Reading(val time: Long, val lat: Double, val lon: Double, val accuracy: Float, val nets: Set<String>)

    /** A spot: its middle and the networks seen there */
    open class Spot(val lat: Double, val lon: Double, val nets: Set<String>)

    /** Time spent at one spot, [start] to [end] */
    class Visit(val start: Long, val end: Long, lat: Double, lon: Double, nets: Set<String>) : Spot(lat, lon, nets) {
        val ms get() = end - start
    }

    /**
     * The stay going on now: since [start], last seen at [last], its middle worked out from every reading so
     * far ([weight] is how much they count together), and the networks seen.
     */
    class Stay(val start: Long, val last: Long, lat: Double, lon: Double, val weight: Double, nets: Set<String>) : Spot(lat, lon, nets) {
        val ms get() = last - start
    }

    /** A group of visits to the same place */
    class Group(val visits: List<Visit>, lat: Double, lon: Double, nets: Set<String>) : Spot(lat, lon, nets) {
        val ms get() = visits.sumOf { it.ms }
        val last get() = visits.maxOf { it.end }
        fun days(zone: ZoneId) = visits.map { Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate() }.toSet()
    }

    /** Metres between two points */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /**
     * Whether [a] and [b] are the same place: [SHARED_NETS] networks in common, or within [NEAR_M] (more
     * when the reading's unsure, up to [MAX_ACCURACY_M]).
     */
    fun same(a: Spot, b: Spot, accuracy: Float = 0f): Boolean {
        if ((a.nets intersect b.nets).size >= SHARED_NETS) return true
        return distance(a.lat, a.lon, b.lat, b.lon) <= maxOf(NEAR_M, minOf(accuracy.toDouble(), MAX_ACCURACY_M))
    }

    /** Whether a reading is worth anything: close enough to place, or with networks to go by */
    fun usable(reading: Reading) = reading.accuracy <= MAX_ACCURACY_M || reading.nets.isNotEmpty()

    /**
     * The stay after [reading]: the same one carried on if it's the same place, else a new one starting
     * there, with the one before as a finished [Visit] if it lasted [MIN_VISIT_MS] or more.
     */
    fun step(stay: Stay?, reading: Reading): Pair<Stay, Visit?> {
        val spot = Spot(reading.lat, reading.lon, reading.nets)
        // Sure readings count for more in the middle; unsure ones barely move it
        val w = 1.0 / maxOf(reading.accuracy.toDouble(), 10.0).let { it * it }
        if (stay != null && same(stay, spot, reading.accuracy)) {
            val total = stay.weight + w
            return Stay(stay.start, reading.time, (stay.lat * stay.weight + reading.lat * w) / total,
                (stay.lon * stay.weight + reading.lon * w) / total, total, (stay.nets + reading.nets).take(MAX_NETS).toSet()) to null
        }
        val visit = stay?.takeIf { it.ms >= MIN_VISIT_MS }?.let { Visit(it.start, it.last, it.lat, it.lon, it.nets) }
        return Stay(reading.time, reading.time, reading.lat, reading.lon, w, reading.nets) to visit
    }

    /** Visits grouped by place, each group's middle the average of its visits' */
    fun group(visits: List<Visit>): List<Group> {
        val groups = mutableListOf<MutableList<Visit>>()
        val spots = mutableListOf<Spot>()
        visits.sortedBy { it.start }.forEach { visit ->
            val i = spots.indexOfFirst { same(it, visit) }
            if (i < 0) {
                groups += mutableListOf(visit)
                spots += Spot(visit.lat, visit.lon, visit.nets)
            } else {
                groups[i] += visit
                val g = groups[i]
                spots[i] = Spot(g.map { it.lat }.average(), g.map { it.lon }.average(), (spots[i].nets + visit.nets).take(MAX_NETS * 3).toSet())
            }
        }
        return groups.indices.map { Group(groups[it], spots[it].lat, spots[it].lon, spots[it].nets) }
    }

    /**
     * Places worth suggesting: [MIN_TOTAL_MS] or more there in all (a single stay of an hour is enough),
     * and not already [known] (where Wi-Fi places were learned to be), one of [places], or [dismissed].
     * Ordered by [score] at [now]: more time, more visits and more recent first.
     */
    fun suggestions(visits: List<Visit>, known: List<Spot>, dismissed: List<Spot>, now: Long, places: List<Place> = emptyList()): List<Group> =
        group(visits.filter { v -> known.none { same(it, v) } && dismissed.none { same(it, v) } && places.none { inside(it, v) } })
            .filter { it.ms >= MIN_TOTAL_MS }
            .sortedByDescending { score(it.ms, it.visits.size, it.last, now) }

    /**
     * How strongly a spot is suggested: hours there plus one for each visit, halved for every
     * [SCORE_HALF_DAYS] days since the last one.
     */
    fun score(ms: Long, visits: Int, last: Long, now: Long): Double {
        val daysAgo = maxOf(0L, now - last) / 86_400_000.0
        return (ms / 3_600_000.0 + visits) * Math.pow(0.5, daysAgo / SCORE_HALF_DAYS)
    }

    // --- Places: one list, found by Wi-Fi or by where they are ---

    /** What a place is to the rest of the app: a home (any number of them), work, or neither */
    enum class Tag { HOME, WORK }

    /**
     * A place: its id in Social's changes, name, icon (a PlaceIcons key) and colour; where it is with a
     * [range] in metres, if it's known by location; the Wi-Fi that means you're there ([ssids] connected
     * to, [nets] short codes of networks seen around); and whether it's a home or work. Found when on one
     * of its [ssids], or when a stay is [inside] it.
     */
    data class Place(
        val id: Int,
        val name: String,
        val icon: String,
        val color: Int,
        val lat: Double? = null,
        val lon: Double? = null,
        val range: Double = DEFAULT_RANGE_M,
        val ssids: Set<String> = emptySet(),
        val nets: Set<String> = emptySet(),
        val tag: Tag? = null,
    ) {
        val hasLocation get() = lat != null && lon != null
        val isHome get() = tag == Tag.HOME
        val isWork get() = tag == Tag.WORK
    }

    /** Whether [spot] is at [place]: inside its range, or [SHARED_NETS] of its networks around */
    fun inside(place: Place, spot: Spot): Boolean {
        if ((place.nets intersect spot.nets).size >= SHARED_NETS) return true
        val lat = place.lat ?: return false
        val lon = place.lon ?: return false
        return distance(lat, lon, spot.lat, spot.lon) <= place.range
    }

    /** The place [spot] is at: of those it's [inside], the nearest */
    fun placeAt(places: List<Place>, spot: Spot): Place? = places.filter { inside(it, spot) }.minByOrNull { p ->
        val lat = p.lat
        val lon = p.lon
        if (lat != null && lon != null) distance(lat, lon, spot.lat, spot.lon) else Double.MAX_VALUE
    }

    /** The place whose Wi-Fi [ssid] is, if any */
    fun placeOnWifi(places: List<Place>, ssid: String?): Place? = ssid?.let { s -> places.firstOrNull { s in it.ssids } }

    /** The id for a new place: after every one so far, never below [FIRST_ID] */
    fun nextId(places: List<Place>, taken: Collection<Int> = emptyList()) =
        maxOf(FIRST_ID, (places.map { it.id } + taken).maxOrNull()?.plus(1) ?: 0)

    /**
     * The places that were a home on the day starting at [dayStart]: today's [homes], and the former ones
     * ([formerHomes], id to when it stopped being a home) for days before they stopped.
     */
    fun homesOn(homes: Set<Int>, formerHomes: Map<Int, Long>, dayStart: Long): Set<Int> {
        val former = formerHomes.filter { (_, until) -> until > dayStart }.keys
        return if (former.isEmpty()) homes else homes + former
    }

    /** A colour from [palette] that no place has ([used]) and isn't [current], at random; any other one when they're all taken */
    fun newColor(palette: List<Int>, used: Collection<Int>, current: Int?, random: kotlin.random.Random = kotlin.random.Random): Int {
        val free = palette.filter { it !in used && it != current }
        if (free.isNotEmpty()) return free.random(random)
        val other = palette.filter { it != current }
        return if (other.isNotEmpty()) other.random(random) else palette.first()
    }

    /** Homes, work and named places as they were kept before there was one list */
    class OldHome(val ssid: String, val name: String)
    class OldNamed(val id: Int, val name: String, val lat: Double, val lon: Double, val nets: Set<String>, val color: Int)

    /**
     * The one list from the old [homes] (by slot), [work] and [named] places, keeping their ids so the
     * time already counted at each stays theirs. Where a Wi-Fi home or work was [learned] to be (by slot)
     * becomes its location.
     */
    fun migrate(homes: List<OldHome?>, work: OldHome?, learned: Map<Int, Spot>, named: List<OldNamed>, homeColors: List<Int>, workColor: Int): List<Place> {
        val list = mutableListOf<Place>()
        fun wifi(slot: Int, home: OldHome, tag: Tag, icon: String, color: Int) {
            val spot = learned[slot]
            list += Place(slot, home.name, icon, color, spot?.lat, spot?.lon, DEFAULT_RANGE_M, setOf(home.ssid), spot?.nets.orEmpty(), tag)
        }
        homes.forEachIndexed { slot, home -> if (home != null) wifi(slot, home, Tag.HOME, "home", homeColors[slot % homeColors.size]) }
        if (work != null) wifi(WORK_ID, work, Tag.WORK, "work", workColor)
        named.forEach { list += Place(it.id, it.name, "place", it.color, it.lat, it.lon, DEFAULT_RANGE_M, emptySet(), it.nets) }
        return list
    }

    // --- Kept as plain JSON ---

    fun toJson(places: List<Place>): String {
        val array = org.json.JSONArray()
        places.forEach { p ->
            val o = org.json.JSONObject().put("id", p.id).put("name", p.name).put("icon", p.icon).put("color", p.color)
            if (p.lat != null && p.lon != null) o.put("lat", p.lat).put("lon", p.lon)
            o.put("range", p.range).put("ssids", org.json.JSONArray(p.ssids.toList())).put("nets", org.json.JSONArray(p.nets.toList()))
            p.tag?.let { o.put("tag", it.name.lowercase()) }
            array.put(o)
        }
        return array.toString()
    }

    fun fromJson(json: String): List<Place> {
        val array = runCatching { org.json.JSONArray(json) }.getOrNull() ?: return emptyList()
        fun strings(o: org.json.JSONObject, key: String) = o.optJSONArray(key)?.let { a -> List(a.length()) { a.getString(it) }.toSet() } ?: emptySet()
        return List(array.length()) { array.getJSONObject(it) }.mapNotNull { o ->
            runCatching {
                Place(o.getInt("id"), o.getString("name"), o.optString("icon", "place"), o.getInt("color"),
                    if (o.has("lat")) o.getDouble("lat") else null, if (o.has("lon")) o.getDouble("lon") else null,
                    o.optDouble("range", DEFAULT_RANGE_M), strings(o, "ssids"), strings(o, "nets"),
                    when (o.optString("tag")) {
                        "home" -> Tag.HOME
                        "work" -> Tag.WORK
                        else -> null
                    })
            }.getOrNull()
        }
    }

    /** The days of the week most [stays] began on: up to three, each with most of the top one's count */
    fun usualDays(stays: List<Pair<Long, Long>>, zone: ZoneId): List<java.time.DayOfWeek> {
        val counts = stays.groupingBy { Instant.ofEpochMilli(it.first).atZone(zone).dayOfWeek }.eachCount()
        val most = counts.values.maxOrNull() ?: return emptyList()
        return counts.entries.filter { it.value * 10 >= most * 6 }.sortedByDescending { it.value }.take(3).map { it.key }
    }

    /** The average of times of day in [seconds] after midnight, around the clock (11pm and 1am average to midnight) */
    fun averageClock(seconds: List<Int>): Int {
        if (seconds.isEmpty()) return 0
        val day = 86_400.0
        val x = seconds.sumOf { Math.cos(it / day * 2 * Math.PI) }
        val y = seconds.sumOf { Math.sin(it / day * 2 * Math.PI) }
        val angle = Math.atan2(y, x).let { if (it < 0) it + 2 * Math.PI else it }
        return (angle / (2 * Math.PI) * day).toInt().coerceIn(0, 86_399)
    }

    // --- Nights: where you stayed ---

    /**
     * The place most of a night was spent at, from [stretches] (start, end, place id) between [from] and
     * [to]: only places (ids 0 and up) count, and only with [MIN_NIGHT_MS] or more there; else null.
     */
    fun nightPlace(stretches: List<Triple<Long, Long, Int>>, from: Long, to: Long): Int? {
        val totals = mutableMapOf<Int, Long>()
        stretches.forEach { (start, end, place) ->
            if (place < 0) return@forEach
            val ms = minOf(end, to) - maxOf(start, from)
            if (ms > 0) totals[place] = (totals[place] ?: 0L) + ms
        }
        return totals.filterValues { it >= MIN_NIGHT_MS }.maxByOrNull { it.value }?.key
    }

    /** Times at one place (start to end; each day's separate) joined where one runs on into the next, as over midnight; oldest first */
    fun joinStays(stretches: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val joined = mutableListOf<Pair<Long, Long>>()
        stretches.sortedBy { it.first }.forEach { s ->
            val last = joined.lastOrNull()
            if (last != null && s.first <= last.second + JOIN_GAP_MS) joined[joined.lastIndex] = last.first to maxOf(last.second, s.second)
            else joined += s
        }
        return joined
    }

    /**
     * [changes] (from each time, the place) with the time from [start] to [end] that was [only] made
     * [place] instead; the rest as it was.
     */
    fun paint(changes: List<Pair<Long, Int>>, start: Long, end: Long, only: Int, place: Int): List<Pair<Long, Int>> {
        if (changes.isEmpty() || end <= start) return changes
        fun at(time: Long): Int? = changes.lastOrNull { it.first <= time }?.second
        val times = (changes.map { it.first } + listOf(start, end).filter { it > changes.first().first && it != Long.MAX_VALUE }).distinct().sorted()
        val painted = times.mapNotNull { time ->
            val was = at(time) ?: return@mapNotNull null
            time to if (time in start until end && was == only) place else was
        }
        // Each change only when the place does change
        return painted.filterIndexed { i, (_, p) -> i == 0 || painted[i - 1].second != p }
    }

    fun spans(changes: List<Pair<Long, Int>>, place: Int): List<Pair<Long, Long>> =
        changes.mapIndexedNotNull { i, (time, p) -> if (p == place) time to (changes.getOrNull(i + 1)?.first ?: Long.MAX_VALUE) else null }

    /**
     * Hours at a place on each day from [from] to [to] (both included, 0 on days not there), from its
     * [stays] (start to end, as [joinStays] gives them), split at midnight in [zone]. The daily number
     * a place's Trends, All time, How often and By weekday cards use.
     */
    fun dailyHours(stays: List<Pair<Long, Long>>, zone: ZoneId, from: LocalDate, to: LocalDate): Map<LocalDate, Double> {
        val ms = LinkedHashMap<LocalDate, Long>()
        var day = from
        while (!day.isAfter(to)) { ms[day] = 0L; day = day.plusDays(1) }
        stays.forEach { (start, end) -> split(start, end, zone) { date, part -> if (date in ms) ms[date] = ms.getValue(date) + part } }
        return ms.mapValues { it.value / 3_600_000.0 }
    }

    /** The days any of [stays] touched, in [zone] */
    fun daysThere(stays: List<Pair<Long, Long>>, zone: ZoneId): Set<LocalDate> {
        val days = mutableSetOf<LocalDate>()
        stays.forEach { (start, end) -> split(start, end, zone) { date, _ -> days += date } }
        return days
    }

    /** A set of visits in short: how many, the usual arrival and leaving times (seconds after midnight) and the average length */
    data class VisitSummary(val count: Int, val arrive: Int?, val leave: Int?, val averageMs: Long?)

    /** [visits] (start to end) summed up, with times of day in [zone]; nulls when there are none */
    fun summary(visits: List<Pair<Long, Long>>, zone: ZoneId): VisitSummary {
        if (visits.isEmpty()) return VisitSummary(0, null, null, null)
        fun clock(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().toSecondOfDay()
        return VisitSummary(visits.size, averageClock(visits.map { clock(it.first) }), averageClock(visits.map { clock(it.second) }),
            visits.sumOf { it.second - it.first } / visits.size)
    }

    /** [cents] spread over [days], rounded; 0 with no days */
    fun perDay(cents: Long, days: Int): Long = if (days <= 0) 0L else Math.round(cents.toDouble() / days)

    /** [start] to [end] cut at each midnight in [zone]: each day with its milliseconds */
    private inline fun split(start: Long, end: Long, zone: ZoneId, each: (LocalDate, Long) -> Unit) {
        var at = start
        while (at < end) {
            val date = dayOf(at, zone)
            val next = minOf(end, date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            each(date, next - at)
            at = next
        }
    }

    /** Days a place counted as gone to, for a day's time there */
    fun wentTo(ms: Long) = ms >= WENT_MS

    fun dayOf(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    const val NEAR_M = 150.0
    const val MAX_ACCURACY_M = 500.0
    const val SHARED_NETS = 2
    const val MAX_NETS = 12
    /** Location checks come about every 15 minutes: two in a row at one spot make a visit */
    const val MIN_VISIT_MS = 15 * 60_000L
    const val MIN_TOTAL_MS = 60 * 60_000L
    const val SCORE_HALF_DAYS = 30.0
    const val DEFAULT_RANGE_M = 150.0
    /** A range (radius) of 5 m to 2.5 km: bubbles 10 m to 5 km across ([MapMath.SIZES]) */
    const val MIN_RANGE_M = 5.0
    const val MAX_RANGE_M = 2500.0
    const val FIRST_ID = 10
    const val WORK_ID = 2
    const val MIN_NIGHT_MS = 2 * 60 * 60_000L
    const val JOIN_GAP_MS = 60_000L

    /** The night, 10pm to 6am */
    const val NIGHT_FROM_HOUR = 22
    const val NIGHT_TO_HOUR = 6
    const val WENT_MS = 30 * 60_000L
}
